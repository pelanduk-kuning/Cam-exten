/**
 * CamExt Lab — Environment-Separated Configuration Loader untuk Dashboard Web.
 *
 * File ini berada di luar folder `app/` sehingga TIDAK pernah ikut ter-bundle ke APK Android.
 * Aturan keamanan:
 * 1. Tidak ada URL privat, token sesi, atau secret yang di-hardcode di sini.
 * 2. Konfigurasi dibaca dari environment build (`VITE_CAMEXT_*`) atau konfigurasi runtime
 *    non-rahasia (`window.__CAMEXT_CONFIG__` / JSON sinkronisasi dari aplikasi Android).
 * 3. Memvalidasi skema terenkripsi (`wss://` / `https://`) dan menolak host staging/dev/localhost
 *    saat berjalan pada lingkungan `production`.
 * 4. Memverifikasi keselarasan `environment` & `projectEnvId` antara Android dan Dashboard Web
 *    sebelum mengirim perintah `STOP`, `MUTE`, `UNMUTE`, atau `SWITCH_CAMERA`.
 */

const STAGING_HOST_TOKENS = new Set(['staging', 'stage', 'dev', 'sandbox', 'test', 'qa', 'uat']);

const PLACEHOLDER_DOMAINS = ['example.com', 'example.org', 'example.net'];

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
    return { ok: false, error: `Format URL endpoint tidak valid.` };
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
 * Memuat konfigurasi Dashboard Web dari variabel lingkungan (build/CI) atau runtime override non-rahasia.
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
 * Memastikan sesi dari perangkat Android berjalan di lingkungan & proyek yang sama
 * sebelum Dashboard Web mengizinkan pengiriman perintah kontrol (STOP/MUTE/UNMUTE/SWITCH_CAMERA).
 */
export function verifyAndroidSessionAlignment(handshakePayload, dashboardConfig) {
  const androidEnv = normalizeEnvironment(handshakePayload?.environment);
  const androidProjectId = String(handshakePayload?.projectEnvId ?? '').trim();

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
  return { aligned: true, reason: 'Lingkungan Android & Dashboard Web selaras.' };
}

/**
 * Membentuk payload perintah kontrol tervalidasi yang menyertakan `environment`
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
  const payload = {
    type: 'control_command',
    commandId: String(commandId).trim(),
    sessionId: String(sessionId).trim(),
    environment: dashboardConfig.environment,
    projectEnvId: dashboardConfig.projectEnvId,
    action: upperAction,
  };
  if (upperAction === 'SWITCH_CAMERA' && targetLens) {
    payload.targetLens = String(targetLens).trim().toUpperCase();
  }
  return payload;
}
