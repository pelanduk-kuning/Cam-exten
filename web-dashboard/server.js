import crypto from 'node:crypto';
import fs from 'node:fs/promises';
import http from 'node:http';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { WebSocket, WebSocketServer } from 'ws';
import { AUTH_MODE_EPHEMERAL, normalizeEnvironment, validateEphemeralSession } from './config.js';

const __dirname = path.dirname(fileURLToPath(import.meta.url));

const MAX_WS_PAYLOAD_BYTES = 512 * 1024; // 512 KB selaras dengan batas backpressure Android
const AUTH_HANDSHAKE_TIMEOUT_MS = 10_000;
const HEARTBEAT_INTERVAL_MS = 25_000;
const ROOM_IDLE_TTL_MS = 15 * 60 * 1000;
const ALLOWED_WEB_ACTIONS = new Set(['STOP', 'MUTE', 'UNMUTE', 'SWITCH_CAMERA']);

// Daftar ketat file statis yang diizinkan (mencegah path traversal)
const STATIC_FILES = new Map([
  ['/', { file: 'index.html', contentType: 'text/html; charset=utf-8' }],
  ['/index.html', { file: 'index.html', contentType: 'text/html; charset=utf-8' }],
  ['/app.js', { file: 'app.js', contentType: 'application/javascript; charset=utf-8' }],
  ['/config.js', { file: 'config.js', contentType: 'application/javascript; charset=utf-8' }],
  ['/styles.css', { file: 'styles.css', contentType: 'text/css; charset=utf-8' }],
]);

function hashToken(token) {
  return crypto.createHash('sha256').update(String(token)).digest();
}

function tokensMatch(tokenHashA, tokenHashB) {
  if (!Buffer.isBuffer(tokenHashA) || !Buffer.isBuffer(tokenHashB)) return false;
  if (tokenHashA.length !== tokenHashB.length) return false;
  return crypto.timingSafeEqual(tokenHashA, tokenHashB);
}

function extractBearerToken(authHeader) {
  const raw = String(authHeader ?? '').trim();
  if (!raw.toLowerCase().startsWith('bearer ')) return '';
  return raw.slice(7).trim();
}

function applySecurityHeaders(res) {
  res.setHeader('X-Content-Type-Options', 'nosniff');
  res.setHeader('X-Frame-Options', 'DENY');
  res.setHeader('Referrer-Policy', 'no-referrer');
  res.setHeader(
    'Content-Security-Policy',
    "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' blob: data:; connect-src 'self' wss: ws:; frame-ancestors 'none'; base-uri 'self'",
  );
}

function sendJson(res, statusCode, payload) {
  applySecurityHeaders(res);
  res.writeHead(statusCode, {
    'Content-Type': 'application/json; charset=utf-8',
    'Cache-Control': 'no-store',
  });
  res.end(JSON.stringify(payload));
}

function resolvePublicOrigin(req) {
  const rawProto = String(req.headers['x-forwarded-proto'] ?? '').split(',')[0].trim().toLowerCase();
  const proto = rawProto === 'https' ? 'https' : 'http';
  const rawHost = String(req.headers['x-forwarded-host'] ?? req.headers.host ?? '')
    .split(',')[0]
    .trim();
  const safeHost = /^[A-Za-z0-9.:-]+$/.test(rawHost) ? rawHost : '';
  return { proto, host: safeHost };
}

export function createCamExtServer(options = {}) {
  const environment = normalizeEnvironment(options.environment ?? process.env.CAMEXT_ENV ?? 'staging');
  const projectEnvId = String(
    options.projectEnvId ??
      process.env.CAMEXT_PROJECT_ENV_ID ??
      (environment === 'production' ? 'camext-production' : 'camext-staging'),
  ).trim();
  const maxRooms = Math.max(1, Number(options.maxRooms ?? process.env.CAMEXT_MAX_ROOMS ?? 50) || 50);
  const geocodeApiKey = String(options.geocodeApiKey ?? process.env.GEOCODE_UPSTREAM_API_KEY ?? '').trim();

  /**
   * Map<sessionId, {
   *   sessionId: string,
   *   tokenHash: Buffer,
   *   environment: string,
   *   projectEnvId: string,
   *   androidSocket: WebSocket | null,
   *   dashboards: Set<WebSocket>,
   *   lastActivityMs: number,
   *   lastAndroidState: object | null
   * }>
   */
  const rooms = new Map();

  function cleanupRoomIfEmpty(sessionId) {
    const room = rooms.get(sessionId);
    if (!room) return;
    if (!room.androidSocket && room.dashboards.size === 0) {
      rooms.delete(sessionId);
    }
  }

  function safeSendJson(socket, payload) {
    if (!socket || socket.readyState !== WebSocket.OPEN) return false;
    try {
      socket.send(JSON.stringify(payload));
      return true;
    } catch {
      return false;
    }
  }

  function broadcastToDashboards(room, data, isBinary = false) {
    for (const dash of room.dashboards) {
      if (dash.readyState !== WebSocket.OPEN) continue;
      if (dash.bufferedAmount > MAX_WS_PAYLOAD_BYTES) continue;
      try {
        dash.send(data, { binary: isBinary });
      } catch {
        // Abaikan socket yang sedang menutup
      }
    }
  }

  function getOrVerifyRoom({ sessionId, sessionToken, reqEnvironment, reqProjectEnvId }) {
    const tokenHash = hashToken(sessionToken);
    const existing = rooms.get(sessionId);
    if (existing) {
      if (existing.environment !== reqEnvironment) {
        return {
          ok: false,
          code: 403,
          error: `Ketidakcocokan lingkungan untuk sesi ${sessionId}.`,
        };
      }
      if (!tokensMatch(existing.tokenHash, tokenHash)) {
        return {
          ok: false,
          code: 403,
          error: 'Token sesi sementara tidak cocok dengan sesi aktif.',
        };
      }
      existing.lastActivityMs = Date.now();
      return { ok: true, room: existing };
    }

    if (rooms.size >= maxRooms) {
      return { ok: false, code: 503, error: 'Kapasitas ruang inspeksi sementara penuh.' };
    }

    const created = {
      sessionId,
      tokenHash,
      environment: reqEnvironment,
      projectEnvId: reqProjectEnvId || projectEnvId,
      androidSocket: null,
      dashboards: new Set(),
      lastActivityMs: Date.now(),
      lastAndroidState: null,
    };
    rooms.set(sessionId, created);
    return { ok: true, room: created };
  }

  async function handleGeocodeProxy(req, res, parsedUrl) {
    const token = extractBearerToken(req.headers.authorization);
    const sessionId = String(req.headers['x-session-id'] ?? '').trim();
    const reqEnv = normalizeEnvironment(req.headers['x-app-environment'] ?? environment);

    if (reqEnv !== environment) {
      return sendJson(res, 403, {
        error: `Lingkungan request (${reqEnv}) tidak sesuai dengan server (${environment}).`,
      });
    }

    const sessionCheck = validateEphemeralSession({ sessionId, sessionToken: token });
    if (!sessionCheck.ok) {
      return sendJson(res, 401, { error: sessionCheck.error });
    }

    // Jika sesi sudah terdaftar sebagai room aktif, verifikasi kecocokan tokennya
    const existingRoom = rooms.get(sessionCheck.sessionId);
    if (existingRoom && !tokensMatch(existingRoom.tokenHash, hashToken(sessionCheck.sessionToken))) {
      return sendJson(res, 403, { error: 'Token sesi sementara tidak terotorisasi untuk sesi ini.' });
    }

    const lat = Number(parsedUrl.searchParams.get('lat'));
    const lng = Number(parsedUrl.searchParams.get('lng'));
    if (!Number.isFinite(lat) || !Number.isFinite(lng) || lat < -90 || lat > 90 || lng < -180 || lng > 180) {
      return sendJson(res, 400, { error: 'Parameter lat/lng tidak valid.' });
    }

    if (geocodeApiKey) {
      try {
        const upstreamUrl = new URL('https://maps.googleapis.com/maps/api/geocode/json');
        upstreamUrl.searchParams.set('latlng', `${lat.toFixed(6)},${lng.toFixed(6)}`);
        upstreamUrl.searchParams.set('key', geocodeApiKey);
        const upstreamRes = await fetch(upstreamUrl, { signal: AbortSignal.timeout(5000) });
        if (upstreamRes.ok) {
          const data = await upstreamRes.json();
          const formatted = data?.results?.[0]?.formatted_address;
          if (typeof formatted === 'string' && formatted.trim()) {
            return sendJson(res, 200, {
              formattedAddress: formatted.trim(),
              source: 'server_geocode_proxy',
              environment,
            });
          }
        }
      } catch {
        // Fallback aman ke koordinat terverifikasi jika upstream tidak merespons
      }
    }

    return sendJson(res, 200, {
      formattedAddress: `Koordinat Terverifikasi Server (${lat.toFixed(5)}, ${lng.toFixed(5)}) · ${environment.toUpperCase()}`,
      source: 'ephemeral_session_proxy',
      environment,
    });
  }

  const httpServer = http.createServer(async (req, res) => {
    try {
      const parsedUrl = new URL(req.url ?? '/', 'http://localhost');
      const pathname = parsedUrl.pathname;

      if (req.method === 'GET' && pathname === '/health') {
        return sendJson(res, 200, {
          ok: true,
          service: 'camext-web-dashboard-relay',
          authMode: AUTH_MODE_EPHEMERAL,
          environment,
          projectEnvId,
          activeRooms: rooms.size,
        });
      }

      if (req.method === 'GET' && pathname === '/config.json') {
        const { proto, host } = resolvePublicOrigin(req);
        const wsProto = proto === 'https' ? 'wss' : 'ws';
        return sendJson(res, 200, {
          authMode: AUTH_MODE_EPHEMERAL,
          requiresGoogleSignIn: false,
          environment,
          projectEnvId,
          wssEndpoint: host ? `${wsProto}://${host}/ws/camera` : '',
          dashboardWsEndpoint: host ? `${wsProto}://${host}/ws/dashboard` : '',
          backendProxyUrl: host ? `${proto}://${host}` : '',
          webDashboardUrl: host ? `${proto}://${host}` : '',
        });
      }

      if (req.method === 'GET' && pathname === '/v1/geocode') {
        return await handleGeocodeProxy(req, res, parsedUrl);
      }

      if (req.method === 'GET' && STATIC_FILES.has(pathname)) {
        const entry = STATIC_FILES.get(pathname);
        const filePath = path.resolve(__dirname, entry.file);
        if (!filePath.startsWith(__dirname + path.sep)) {
          return sendJson(res, 403, { error: 'Forbidden' });
        }
        const content = await fs.readFile(filePath);
        applySecurityHeaders(res);
        res.writeHead(200, {
          'Content-Type': entry.contentType,
          'Cache-Control': 'no-cache',
        });
        res.end(content);
        return;
      }

      sendJson(res, 404, { error: 'Endpoint tidak ditemukan.' });
    } catch {
      sendJson(res, 500, { error: 'Kesalahan internal server.' });
    }
  });

  const androidWss = new WebSocketServer({
    noServer: true,
    maxPayload: MAX_WS_PAYLOAD_BYTES,
  });

  const dashboardWss = new WebSocketServer({
    noServer: true,
    maxPayload: 32 * 1024,
  });

  httpServer.on('upgrade', (req, socket, head) => {
    let parsedUrl;
    try {
      parsedUrl = new URL(req.url ?? '/', 'http://localhost');
    } catch {
      socket.write('HTTP/1.1 400 Bad Request\r\n\r\n');
      socket.destroy();
      return;
    }

    if (parsedUrl.pathname === '/ws/camera') {
      const token = extractBearerToken(req.headers.authorization);
      const sessionId = String(req.headers['x-session-id'] ?? '').trim();
      const reqEnv = normalizeEnvironment(req.headers['x-app-environment'] ?? environment);
      const reqProjectId = String(req.headers['x-project-env-id'] ?? projectEnvId).trim();

      if (reqEnv !== environment) {
        socket.write('HTTP/1.1 403 Forbidden\r\n\r\n');
        socket.destroy();
        return;
      }

      const validation = validateEphemeralSession({ sessionId, sessionToken: token });
      if (!validation.ok) {
        socket.write('HTTP/1.1 401 Unauthorized\r\n\r\n');
        socket.destroy();
        return;
      }

      const roomResult = getOrVerifyRoom({
        sessionId: validation.sessionId,
        sessionToken: validation.sessionToken,
        reqEnvironment: reqEnv,
        reqProjectEnvId: reqProjectId,
      });
      if (!roomResult.ok) {
        socket.write(`HTTP/1.1 ${roomResult.code} Rejected\r\n\r\n`);
        socket.destroy();
        return;
      }

      androidWss.handleUpgrade(req, socket, head, (ws) => {
        androidWss.emit('connection', ws, roomResult.room);
      });
      return;
    }

    if (parsedUrl.pathname === '/ws/dashboard') {
      dashboardWss.handleUpgrade(req, socket, head, (ws) => {
        dashboardWss.emit('connection', ws, req);
      });
      return;
    }

    socket.write('HTTP/1.1 404 Not Found\r\n\r\n');
    socket.destroy();
  });

  // Handler koneksi perangkat Android (/ws/camera)
  androidWss.on('connection', (ws, room) => {
    ws.isAlive = true;
    ws.on('pong', () => {
      ws.isAlive = true;
    });

    // Tutup koneksi Android lama pada room yang sama jika melakukan reconnect
    if (room.androidSocket && room.androidSocket !== ws) {
      try {
        room.androidSocket.close(1000, 'Replaced by newer Android session');
      } catch {
        // abaikan
      }
    }
    room.androidSocket = ws;
    room.lastActivityMs = Date.now();

    broadcastToDashboards(room, JSON.stringify({
      type: 'android_connected',
      sessionId: room.sessionId,
      environment: room.environment,
      projectEnvId: room.projectEnvId,
      timestampMs: Date.now(),
    }));

    ws.on('message', (data, isBinary) => {
      room.lastActivityMs = Date.now();
      if (isBinary) {
        broadcastToDashboards(room, data, true);
        return;
      }

      const text = data.toString('utf8');
      try {
        const parsed = JSON.parse(text);
        if (parsed?.type === 'session_started') {
          room.lastAndroidState = parsed;
        }
      } catch {
        // Tetap teruskan jika JSON tidak standar, atau abaikan jika rusak
        return;
      }
      broadcastToDashboards(room, text, false);
    });

    ws.on('close', () => {
      if (room.androidSocket === ws) {
        room.androidSocket = null;
        room.lastAndroidState = null;
        broadcastToDashboards(room, JSON.stringify({
          type: 'android_disconnected',
          sessionId: room.sessionId,
          environment: room.environment,
          timestampMs: Date.now(),
        }));
      }
      cleanupRoomIfEmpty(room.sessionId);
    });

    ws.on('error', () => {
      // Ditangani saat event close
    });
  });

  // Handler koneksi operator Dashboard Web (/ws/dashboard)
  dashboardWss.on('connection', (ws) => {
    ws.isAlive = true;
    ws.on('pong', () => {
      ws.isAlive = true;
    });

    let boundRoom = null;
    const authTimer = setTimeout(() => {
      if (!boundRoom && ws.readyState === WebSocket.OPEN) {
        safeSendJson(ws, {
          type: 'auth_error',
          error: 'Timeout autentikasi sesi sementara. Kirim dashboard_auth segera setelah terhubung.',
        });
        ws.close(4001, 'Auth timeout');
      }
    }, AUTH_HANDSHAKE_TIMEOUT_MS);

    ws.on('message', (data, isBinary) => {
      if (isBinary) return;

      let msg;
      try {
        msg = JSON.parse(data.toString('utf8'));
      } catch {
        safeSendJson(ws, { type: 'error', error: 'Format pesan JSON tidak valid.' });
        return;
      }

      if (!boundRoom) {
        if (msg?.type !== 'dashboard_auth') {
          safeSendJson(ws, {
            type: 'auth_error',
            error: 'Koneksi belum terautentikasi. Kirim pesan dashboard_auth terlebih dahulu.',
          });
          ws.close(4002, 'Unauthenticated');
          return;
        }

        const reqEnv = normalizeEnvironment(msg.environment ?? environment);
        if (reqEnv !== environment) {
          safeSendJson(ws, {
            type: 'auth_error',
            error: `Ketidakcocokan lingkungan: Dashboard (${reqEnv}) != Server (${environment}).`,
          });
          ws.close(4003, 'Environment mismatch');
          return;
        }

        const validation = validateEphemeralSession({
          sessionId: msg.sessionId,
          sessionToken: msg.sessionToken,
        });
        if (!validation.ok) {
          safeSendJson(ws, { type: 'auth_error', error: validation.error });
          ws.close(4003, 'Invalid credentials');
          return;
        }

        const roomResult = getOrVerifyRoom({
          sessionId: validation.sessionId,
          sessionToken: validation.sessionToken,
          reqEnvironment: reqEnv,
          reqProjectEnvId: String(msg.projectEnvId ?? projectEnvId).trim(),
        });
        if (!roomResult.ok) {
          safeSendJson(ws, { type: 'auth_error', error: roomResult.error });
          ws.close(4003, 'Rejected');
          return;
        }

        clearTimeout(authTimer);
        boundRoom = roomResult.room;
        boundRoom.dashboards.add(ws);

        safeSendJson(ws, {
          type: 'dashboard_ready',
          authMode: AUTH_MODE_EPHEMERAL,
          sessionId: boundRoom.sessionId,
          environment: boundRoom.environment,
          projectEnvId: boundRoom.projectEnvId,
          androidConnected: Boolean(
            boundRoom.androidSocket && boundRoom.androidSocket.readyState === WebSocket.OPEN,
          ),
          lastAndroidState: boundRoom.lastAndroidState,
        });
        return;
      }

      // Sudah terautentikasi: validasi & teruskan perintah kontrol ke perangkat Android
      boundRoom.lastActivityMs = Date.now();
      if (msg?.type === 'control_command') {
        const action = String(msg.action ?? '').trim().toUpperCase();
        if (!ALLOWED_WEB_ACTIONS.has(action)) {
          safeSendJson(ws, { type: 'error', error: `Aksi tidak dikenal: ${action}` });
          return;
        }
        if (String(msg.sessionId ?? '').trim() !== boundRoom.sessionId) {
          safeSendJson(ws, { type: 'error', error: 'Session ID perintah tidak cocok dengan sesi aktif.' });
          return;
        }
        if (!boundRoom.androidSocket || boundRoom.androidSocket.readyState !== WebSocket.OPEN) {
          safeSendJson(ws, {
            type: 'command_rejected',
            commandId: String(msg.commandId ?? ''),
            action,
            error: 'Perangkat Android belum terhubung ke ruang sesi ini.',
          });
          return;
        }

        const cleanCommand = {
          type: 'control_command',
          authMode: AUTH_MODE_EPHEMERAL,
          commandId: String(msg.commandId ?? `web-${crypto.randomUUID().slice(0, 8)}`).trim().slice(0, 64),
          sessionId: boundRoom.sessionId,
          environment: boundRoom.environment,
          projectEnvId: boundRoom.projectEnvId,
          action,
          issuedBy: 'web_dashboard',
        };
        if (action === 'SWITCH_CAMERA' && msg.targetLens) {
          const lens = String(msg.targetLens).trim().toUpperCase();
          if (lens === 'FRONT' || lens === 'BACK' || lens === 'REAR') {
            cleanCommand.targetLens = lens;
          }
        }
        safeSendJson(boundRoom.androidSocket, cleanCommand);
      }
    });

    ws.on('close', () => {
      clearTimeout(authTimer);
      if (boundRoom) {
        boundRoom.dashboards.delete(ws);
        cleanupRoomIfEmpty(boundRoom.sessionId);
      }
    });

    ws.on('error', () => {
      clearTimeout(authTimer);
    });
  });

  // Heartbeat & pembersihan room tidak aktif
  const heartbeatInterval = setInterval(() => {
    const now = Date.now();
    for (const client of [...androidWss.clients, ...dashboardWss.clients]) {
      if (client.isAlive === false) {
        client.terminate();
        continue;
      }
      client.isAlive = false;
      try {
        client.ping();
      } catch {
        // abaikan
      }
    }
    for (const [sid, room] of rooms.entries()) {
      if (now - room.lastActivityMs > ROOM_IDLE_TTL_MS && !room.androidSocket && room.dashboards.size === 0) {
        rooms.delete(sid);
      }
    }
  }, HEARTBEAT_INTERVAL_MS);
  heartbeatInterval.unref();

  httpServer.on('close', () => {
    clearInterval(heartbeatInterval);
    androidWss.close();
    dashboardWss.close();
  });

  return {
    httpServer,
    androidWss,
    dashboardWss,
    rooms,
    environment,
    projectEnvId,
  };
}

// Jalankan server langsung ketika dipanggil sebagai entrypoint (`node server.js` / `npm start`)
const isDirectRun =
  process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url);

if (isDirectRun) {
  const port = Number(process.env.PORT ?? 8080);
  const { httpServer, environment, projectEnvId } = createCamExtServer();
  httpServer.listen(port, '0.0.0.0', () => {
    console.log(
      `[CamExt Relay] Listening on http://0.0.0.0:${port} (env=${environment}, projectEnvId=${projectEnvId})`,
    );
  });
}
