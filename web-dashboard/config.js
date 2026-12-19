/**
 * CamExt Lab — Environment-Separated Configuration & Ephemeral Session Loader untuk Dashboard Web.
 *
 * File ini berada di luar folder `app/` sehingga TIDAK pernah ikut ter-bundle ke APK Android.
 * Aturan keamanan:
 * 1. Tidak mewajibkan login Google/Gmail — otorisasi Android <-> Dashboard Web menggunakan
 *    kode sesi sementara (Room ID) + token acak 256-bit yang hanya disimpan di memori JS.
 * 2. Tidak ada URL privat, API key, token sesi, atau secret yang di-hardcode di sini.
 *    Token sesi sementara JANGAN disimpan ke localStorage atau sessionStorage.
 * 3. Konfigurasi non-rahasia dibaca dari environment build (`VITE_CAMEXT_*`) atau konfigurasi
 *    runtime (`window.__CAMEXT_CONFIG__` / JSON sinkronisasi dari aplikasi Android).
 * 4. Memvalidasi skema terenkripsi (`wss://` / `https://`) dan menolak host staging/dev/localhost
 *    saat berjalan pada lingkungan `production`.
 * 5. Memverifikasi keselarasan `environment`, `projectEnvId`, dan `sessionId` antara Android
 *    dan Dashboard Web sebelum mengirim perintah `STOP`, `MUTE`, `UNMUTE`, atau `SWITCH_CAMERA`.
 */

export const AUTH_MODE_EPHEMERAL = 'ephemeral_session';

const STAGING_HOST_TOKENS = new Set(['staging', 'stage', 'dev', 'sandbox', 'test', 'qa', 'uat']);
const PLACEHOLDER_DOMAINS = ['example.com', 'example.org', 'example.net'];
const SESSION_ID_REGEX = /^[A-Za-z0-9_-]{4,64}$/;
const ROOM_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';

export function normalizeEnvironment(raw) {
  const val = String(raw ?? '').trim().toLowerCase();
  return val === 'production' || val === 'prod' || val === 'release' ? 'production' : 'staging';
}

export function isPrivateOrLocalHost(host) {
  const h = String(host ?? '').trim().toLowerCase();
  if (!h) return true;
  if (h === 'localhost' || h === '::1' || h === '[::1]' || h === '0.0.0.0') return true;
  if (h.endsWith('.local') || h.endsWith('.internal') || h.endsWith('.localhost')) return true;

  const parts = h.split('.');
  if (parts.length === 4 && parts.every((p) => /^\d+$/.test(p) && Number(p) >= 0 && Number(p) <= 255)) {
    const [a, b] = parts.map(Number);
    if (a === 127 || a === 10 || a === 0) return true;
    if (a === 169 && b === 254) return true;
    if (a === 192 && b === 168) return true;
    if (a === 172 && b >= 16 && b <= 31) return true;
  }
  return false;
}

export function validateEndpointUrl(rawUrl, expectedProtocol, environment) {
  const trimmed = String(rawUrl ?? '').trim();
  if (!trimmed) {
    return {
      ok: false,
      error: `Endpoint (${expectedProtocol}//) belum dikonfigurasi untuk lingkungan ${environment}.`,
    };
  }
  let parsed;
  try {
    parsed = new URL(trimmed);
  } catch {
    return { ok: false, error: 'Format URL endpoint tidak valid.' };
  }

  if (parsed.protocol !== `${expectedProtocol}:`) {
    return {
      ok: false,
      error: `Protokol tidak terenkripsi ditolak (${parsed.protocol}). Wajib menggunakan ${expectedProtocol}://.`,
    };
  }
  if (parsed.username || parsed.password) {
    return { ok: false, error: 'URL endpoint tidak boleh menyertakan kredensial userinfo.' };
  }

  const host = parsed.hostname.toLowerCase();
  if (isPrivateOrLocalHost(host)) {
    return { ok: false, error: `Host '${host}' ditolak. Gunakan domain publik TLS yang sah.` };
  }

  if (environment === 'production') {
    const tokens = host.split(/[.-]+/).filter(Boolean);
    if (tokens.some((token) => STAGING_HOST_TOKENS.has(token))) {
      return {
        ok: false,
        error: `Endpoint staging/dev ('${host}') dilarang pada lingkungan production.`,
      };
    }
    if (PLACEHOLDER_DOMAINS.some((d) => host === d || host.endsWith(`.${d}`))) {
      return {
        ok: false,
        error: `Domain placeholder ('${host}') dilarang pada lingkungan production.`,
      };
    }
  }

  return { ok: true, normalizedUrl: trimmed.replace(/\/+$/, ''), host };
}

/**
 * Memvalidasi kode sesi (Room ID) dan token sesi sementara in-memory tanpa memerlukan akun Gmail.
 */
export function validateEphemeralSession({ sessionId, sessionToken }) {
  const cleanId = String(sessionId ?? '').trim();
  if (!SESSION_ID_REGEX.test(cleanId)) {
    return {
      ok: false,
      error: 'Kode sesi (Room ID) harus 4-64 karakter (huruf, angka, "-" atau "_").',
    };
  }
  const cleanToken = String(sessionToken ?? '').trim();
  if (cleanToken.length < 8) {
    return {
      ok: false,
      error: 'Token sesi sementara minimal 8 karakter dan tidak boleh kosong.',
    };
  }
  if (/\s/.test(cleanToken)) {
    return {
      ok: false,
      error: 'Token sesi sementara tidak boleh mengandung spasi atau baris baru.',
    };
  }
  return {
    ok: true,
    sessionId: cleanId,
    sessionToken: cleanToken,
    authMode: AUTH_MODE_EPHEMERAL,
  };
}

/**
 * Membuat kode sesi (Room ID) dan token sesi sementara 256-bit menggunakan Web Crypto API
 * (disimpan hanya di memori JS, tidak pernah di localStorage/sessionStorage).
 */
export function generateEphemeralSession(prefix = 'INSP') {
  const cryptoApi = globalThis.crypto;
  if (!cryptoApi || typeof cryptoApi.getRandomValues !== 'function') {
    throw new Error('Web Crypto API tidak tersedia untuk membuat token sesi acak yang aman.');
  }

  const cleanPrefix =
    String(prefix ?? 'INSP')
      .trim()
      .toUpperCase()
      .replace(/[^A-Z0-9]/g, '')
      .slice(0, 8) || 'INSP';

  const roomRandom = new Uint8Array(8);
  cryptoApi.getRandomValues(roomRandom);
  const blockA = Array.from(roomRandom.slice(0, 4), (b) => ROOM_ALPHABET[b % ROOM_ALPHABET.length]).join('');
  const blockB = Array.from(roomRandom.slice(4, 8), (b) => ROOM_ALPHABET[b % ROOM_ALPHABET.length]).join('');

  const tokenBytes = new Uint8Array(32);
  cryptoApi.getRandomValues(tokenBytes);
  const binary = Array.from(tokenBytes, (b) => String.fromCharCode(b)).join('');
  const sessionToken = btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/g, '');

  return {
    authMode: AUTH_MODE_EPHEMERAL,
    sessionId: `${cleanPrefix}-${blockA}-${blockB}`,
    sessionToken,
  };
}

/**
 * Memuat konfigurasi Dashboard Web dari variabel lingkungan (build/CI) atau runtime override non-rahasia.
 * Tidak memerlukan login Gmail/Google OAuth.
 */
export function loadWebDashboardConfig(envSource = {}, runtimeOverride = null) {
  const globalCfg =
    runtimeOverride ??
    (typeof window !== 'undefined' && window.__CAMEXT_CONFIG__ ? window.__CAMEXT_CONFIG__ : {});

  const environment = normalizeEnvironment(
    globalCfg.environment ?? envSource.VITE_CAMEXT_ENV ?? 'staging',
  );
  const projectEnvId = String(
    globalCfg.projectEnvId ??
      envSource.VITE_CAMEXT_PROJECT_ENV_ID ??
      (environment === 'production' ? 'camext-production' : 'camext-staging'),
  ).trim();

  const rawWss = String(globalCfg.wssEndpoint ?? envSource.VITE_CAMEXT_WSS_ENDPOINT ?? '').trim();
  const rawBackend = String(
    globalCfg.backendProxyUrl ?? envSource.VITE_CAMEXT_BACKEND_URL ?? '',
  ).trim();

  const wssCheck = validateEndpointUrl(rawWss, 'wss', environment);
  const backendCheck = rawBackend
    ? validateEndpointUrl(rawBackend, 'https', environment)
    : { ok: true, normalizedUrl: '' };

  return {
    authMode: AUTH_MODE_EPHEMERAL,
    requiresGoogleSignIn: false,
    environment,
    projectEnvId,
    wssEndpoint: wssCheck.ok ? wssCheck.normalizedUrl : '',
    backendProxyUrl: backendCheck.ok ? backendCheck.normalizedUrl : '',
    isReady: wssCheck.ok && backendCheck.ok,
    errors: [
      ...(wssCheck.ok ? [] : [wssCheck.error]),
      ...(backendCheck.ok ? [] : [backendCheck.error]),
    ],
  };
}

/**
 * Mengimpor paket pairing sementara (Room ID + Token Sesi + Endpoint WSS) dari tombol
 * "Salin Pairing" di aplikasi Android ke memori Dashboard Web tanpa akun Google.
 */
export function parseAndroidPairingJson(rawJson, expectedEnvironment = null) {
  let parsed;
  try {
    parsed = typeof rawJson === 'string' ? JSON.parse(rawJson) : rawJson;
  } catch {
    return { ok: false, error: 'Format JSON pairing sesi tidak valid.' };
  }

  const environment = normalizeEnvironment(parsed?.environment ?? expectedEnvironment ?? 'staging');
  if (expectedEnvironment && environment !== normalizeEnvironment(expectedEnvironment)) {
    return {
      ok: false,
      error: `Lingkungan pairing (${environment}) tidak cocok dengan Dashboard Web (${normalizeEnvironment(expectedEnvironment)}).`,
    };
  }

  const sessionCheck = validateEphemeralSession({
    sessionId: parsed?.sessionId,
    sessionToken: parsed?.sessionToken,
  });
  if (!sessionCheck.ok) {
    return sessionCheck;
  }

  const wssCheck = parsed?.wssEndpoint
    ? validateEndpointUrl(parsed.wssEndpoint, 'wss', environment)
    : { ok: true, normalizedUrl: '' };
  if (!wssCheck.ok) {
    return wssCheck;
  }

  return {
    ok: true,
    authMode: AUTH_MODE_EPHEMERAL,
    environment,
    projectEnvId: String(parsed?.projectEnvId ?? '').trim(),
    wssEndpoint: wssCheck.normalizedUrl,
    sessionId: sessionCheck.sessionId,
    sessionToken: sessionCheck.sessionToken,
  };
}

/**
 * Memastikan sesi dari perangkat Android berjalan di lingkungan, proyek, dan Room ID yang sama
 * sebelum Dashboard Web mengizinkan pengiriman perintah kontrol (STOP/MUTE/UNMUTE/SWITCH_CAMERA).
 */
export function verifyAndroidSessionAlignment(
  handshakePayload,
  dashboardConfig,
  expectedSessionId = null,
) {
  const androidEnv = normalizeEnvironment(handshakePayload?.environment);
  const androidProjectId = String(handshakePayload?.projectEnvId ?? '').trim();
  const androidSessionId = String(handshakePayload?.sessionId ?? '').trim();

  if (!dashboardConfig?.isReady) {
    return {
      aligned: false,
      reason: `Konfigurasi Dashboard Web belum siap: ${(dashboardConfig?.errors ?? []).join(' ')}`,
    };
  }
  if (androidEnv !== dashboardConfig.environment) {
    return {
      aligned: false,
      reason: `Ketidakcocokan lingkungan: Android (${androidEnv}) != Dashboard Web (${dashboardConfig.environment}). Perintah diblokir.`,
    };
  }
  if (androidProjectId && androidProjectId !== dashboardConfig.projectEnvId) {
    return {
      aligned: false,
      reason: `Ketidakcocokan Project Env ID: Android (${androidProjectId}) != Dashboard Web (${dashboardConfig.projectEnvId}).`,
    };
  }
  if (expectedSessionId && androidSessionId && androidSessionId !== String(expectedSessionId).trim()) {
    return {
      aligned: false,
      reason: `Ketidakcocokan Kode Sesi (Room ID): Android (${androidSessionId}) != Dashboard Web (${expectedSessionId}).`,
    };
  }
  return { aligned: true, reason: 'Sesi sementara Android & Dashboard Web selaras.' };
}

/**
 * Membentuk payload perintah kontrol tervalidasi yang menyertakan `authMode` & `environment`
 * agar sisi Android (`EncryptedWebSocketStreamClient` & `RemoteStreamSessionBus`) memverifikasi keselarasan.
 */
export function buildAuthorizedControlCommand({
  commandId,
  sessionId,
  action,
  targetLens = null,
  dashboardConfig,
}) {
  const allowedActions = ['STOP', 'MUTE', 'UNMUTE', 'SWITCH_CAMERA'];
  const upperAction = String(action ?? '').trim().toUpperCase();
  if (!allowedActions.includes(upperAction)) {
    throw new Error(`Aksi kontrol tidak dikenali: ${action}`);
  }
  if (!dashboardConfig?.isReady) {
    throw new Error('Konfigurasi Dashboard Web belum valid.');
  }
  const cleanSessionId = String(sessionId ?? '').trim();
  if (!SESSION_ID_REGEX.test(cleanSessionId)) {
    throw new Error('Session ID tidak valid.');
  }
  const payload = {
    type: 'control_command',
    authMode: AUTH_MODE_EPHEMERAL,
    commandId: String(commandId).trim(),
    sessionId: cleanSessionId,
    environment: dashboardConfig.environment,
    projectEnvId: dashboardConfig.projectEnvId,
    action: upperAction,
  };
  if (upperAction === 'SWITCH_CAMERA' && targetLens) {
    payload.targetLens = String(targetLens).trim().toUpperCase();
  }
  return payload;
}
