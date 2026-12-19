import {
  AUTH_MODE_EPHEMERAL,
  buildAuthorizedControlCommand,
  generateEphemeralSession,
  loadWebDashboardConfig,
  parseAndroidPairingJson,
  validateEphemeralSession,
  verifyAndroidSessionAlignment,
} from './config.js';

const els = {
  envBadge: document.getElementById('envBadge'),
  projectBadge: document.getElementById('projectBadge'),
  tlsBadge: document.getElementById('tlsBadge'),
  connectionPill: document.getElementById('connectionPill'),
  lensPill: document.getElementById('lensPill'),
  framePill: document.getElementById('framePill'),
  lockStatusText: document.getElementById('lockStatusText'),
  cameraFrameImg: document.getElementById('cameraFrameImg'),
  cameraPlaceholder: document.getElementById('cameraPlaceholder'),
  placeholderTitle: document.getElementById('placeholderTitle'),
  placeholderHint: document.getElementById('placeholderHint'),
  activeWssDisplay: document.getElementById('activeWssDisplay'),
  activeProxyDisplay: document.getElementById('activeProxyDisplay'),
  btnCopyWss: document.getElementById('btnCopyWss'),
  btnCopyProxy: document.getElementById('btnCopyProxy'),
  pairingJsonInput: document.getElementById('pairingJsonInput'),
  btnApplyPairing: document.getElementById('btnApplyPairing'),
  btnGenerateSession: document.getElementById('btnGenerateSession'),
  sessionIdInput: document.getElementById('sessionIdInput'),
  sessionTokenInput: document.getElementById('sessionTokenInput'),
  btnConnect: document.getElementById('btnConnect'),
  btnDisconnect: document.getElementById('btnDisconnect'),
  pairingFeedback: document.getElementById('pairingFeedback'),
  btnMute: document.getElementById('btnMute'),
  btnUnmute: document.getElementById('btnUnmute'),
  btnLensBack: document.getElementById('btnLensBack'),
  btnLensFront: document.getElementById('btnLensFront'),
  btnStop: document.getElementById('btnStop'),
  btnClearLog: document.getElementById('btnClearLog'),
  eventLogList: document.getElementById('eventLogList'),
};

// State murni di memori JS (tidak pernah menulis token sesi ke localStorage/sessionStorage)
const state = {
  runtimeConfig: null,
  dashboardConfig: null,
  dashboardWsUrl: '',
  socket: null,
  isAuthenticated: false,
  androidConnected: false,
  isMuted: false,
  activeSessionId: '',
  frameCount: 0,
  lastObjectUrl: null,
  commandSeq: 0,
};

function appendLog(message, level = 'info') {
  const li = document.createElement('li');
  const now = new Date().toLocaleTimeString('id-ID', { hour12: false });
  li.textContent = `[${now}] ${message}`;
  if (level === 'ok') li.className = 'log-ok';
  else if (level === 'warn') li.className = 'log-warn';
  else if (level === 'error') li.className = 'log-error';

  els.eventLogList.prepend(li);
  while (els.eventLogList.children.length > 40) {
    els.eventLogList.removeChild(els.eventLogList.lastElementChild);
  }
}

function showFeedback(message, isError = false) {
  els.pairingFeedback.hidden = false;
  els.pairingFeedback.textContent = message;
  els.pairingFeedback.className = `feedback-banner ${isError ? 'feedback-error' : 'feedback-ok'}`;
}

function setPill(el, text, variant) {
  el.textContent = text;
  el.className = `pill pill-${variant}`;
}

function revokeFrameUrl() {
  if (state.lastObjectUrl) {
    URL.revokeObjectURL(state.lastObjectUrl);
    state.lastObjectUrl = null;
  }
}

function showPlaceholder(title, hint) {
  revokeFrameUrl();
  els.cameraFrameImg.hidden = true;
  els.cameraFrameImg.removeAttribute('src');
  els.cameraPlaceholder.hidden = false;
  els.placeholderTitle.textContent = title;
  els.placeholderHint.textContent = hint;
}

function updateControlsAvailability() {
  const connected = state.isAuthenticated && state.socket?.readyState === WebSocket.OPEN;
  const canControl = connected && state.androidConnected;

  els.btnConnect.disabled = Boolean(state.socket && state.socket.readyState <= WebSocket.OPEN);
  els.btnDisconnect.disabled = !state.socket;
  els.sessionIdInput.disabled = els.btnConnect.disabled;
  els.sessionTokenInput.disabled = els.btnConnect.disabled;
  els.btnGenerateSession.disabled = els.btnConnect.disabled;
  els.btnApplyPairing.disabled = els.btnConnect.disabled;

  els.btnMute.disabled = !canControl;
  els.btnUnmute.disabled = !canControl;
  els.btnLensBack.disabled = !canControl;
  els.btnLensFront.disabled = !canControl;
  els.btnStop.disabled = !canControl;

  if (!connected) {
    setPill(els.connectionPill, 'TERPUTUS', 'muted');
    els.lockStatusText.textContent = 'Belum terhubung ke ruang sesi';
  } else if (!state.androidConnected) {
    setPill(els.connectionPill, 'MENUNGGU ANDROID', 'amber');
    els.lockStatusText.textContent = `Room ${state.activeSessionId} siap — mulai sesi di HP Android`;
  } else if (state.isMuted) {
    setPill(els.connectionPill, 'DIJEDA (MUTE)', 'amber');
    els.lockStatusText.textContent = `Terkunci ke Web (${state.activeSessionId}) · Kamera dijeda`;
  } else {
    setPill(els.connectionPill, 'LIVE · TERKUNCI WEB', 'emerald');
    els.lockStatusText.textContent = `Terkunci ke Web (${state.activeSessionId}) · Kontrol aktif`;
  }
}

async function copyText(text, label) {
  if (!text) return;
  try {
    await navigator.clipboard.writeText(text);
    showFeedback(`${label} berhasil disalin ke clipboard.`, false);
  } catch {
    showFeedback(`Gagal menyalin otomatis. Salin manual dari kolom ${label}.`, true);
  }
}

async function loadServerConfig() {
  try {
    const res = await fetch('/config.json', { cache: 'no-store' });
    const data = await res.json();
    state.runtimeConfig = data;

    const loaded = loadWebDashboardConfig({}, data);
    state.dashboardConfig = loaded;

    const fallbackWsProto = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
    state.dashboardWsUrl = data.dashboardWsEndpoint || `${fallbackWsProto}//${window.location.host}/ws/dashboard`;

    const isProd = loaded.environment === 'production';
    setPill(els.envBadge, isProd ? 'RELEASE · PRODUCTION' : 'DEBUG · STAGING', isProd ? 'emerald' : 'amber');
    setPill(els.projectBadge, `ID: ${loaded.projectEnvId}`, 'cyan');

    const isHttps = window.location.protocol === 'https:';
    setPill(els.tlsBadge, isHttps ? 'TLS WSS AKTIF' : 'LOKAL / NON-TLS', isHttps ? 'emerald' : 'amber');

    els.activeWssDisplay.value = data.wssEndpoint || `${fallbackWsProto}//${window.location.host}/ws/camera`;
    els.activeProxyDisplay.value = data.backendProxyUrl || window.location.origin;

    if (!loaded.isReady && !isHttps) {
      appendLog(
        'Mode uji lokal terdeteksi (HTTP/WS). Saat di-deploy ke Railway, domain otomatis memakai HTTPS/WSS TLS.',
        'warn',
      );
    } else if (!loaded.isReady) {
      appendLog(`Peringatan konfigurasi: ${loaded.errors.join(' ')}`, 'warn');
    } else {
      appendLog(`Konfigurasi server aktif (${loaded.environment} / ${loaded.projectEnvId}) siap digunakan.`, 'ok');
    }
  } catch {
    appendLog('Gagal memuat /config.json dari server.', 'error');
  }
}

function disconnectSocket(reason = 'Diputuskan oleh operator.') {
  if (state.socket) {
    try {
      state.socket.close(1000, reason);
    } catch {
      // abaikan
    }
    state.socket = null;
  }
  state.isAuthenticated = false;
  state.androidConnected = false;
  state.isMuted = false;
  state.frameCount = 0;
  setPill(els.framePill, 'FRAMES: 0', 'muted');
  showPlaceholder(
    'Sesi Terputus',
    'Hubungkan kembali dengan kode sesi & token sementara yang sama di HP Android.',
  );
  updateControlsAvailability();
}

function handleIncomingServerMessage(msg) {
  switch (msg?.type) {
    case 'dashboard_ready': {
      state.isAuthenticated = true;
      state.androidConnected = Boolean(msg.androidConnected);
      appendLog(
        `Terhubung ke ruang sesi ${msg.sessionId} (${msg.environment}). Android: ${
          state.androidConnected ? 'TERHUBUNG' : 'menunggu'
        }.`,
        'ok',
      );
      if (state.androidConnected) {
        showPlaceholder('Android Terhubung', 'Menunggu frame pertama dari kamera perangkat...');
      } else {
        showPlaceholder(
          `Room ${msg.sessionId} Siap`,
          'Buka CamExt Lab di Android → Tab Remote → masukkan kode sesi & token yang sama lalu tekan Mulai Sesi.',
        );
      }
      updateControlsAvailability();
      break;
    }

    case 'auth_error':
    case 'error': {
      const errText = msg.error || 'Otorisasi sesi ditolak server.';
      showFeedback(errText, true);
      appendLog(`Ditolak: ${errText}`, 'error');
      break;
    }

    case 'android_connected': {
      state.androidConnected = true;
      state.isMuted = false;
      appendLog(`Perangkat Android terhubung ke sesi ${msg.sessionId}.`, 'ok');
      showPlaceholder('Perangkat Android Terhubung', 'Menunggu aliran frame terenkripsi...');
      updateControlsAvailability();
      break;
    }

    case 'session_started': {
      const alignment = verifyAndroidSessionAlignment(msg, state.dashboardConfig, state.activeSessionId);
      if (!alignment.aligned && state.dashboardConfig?.isReady) {
        appendLog(alignment.reason, 'warn');
      } else {
        appendLog(`Android memulai sesi (${msg.controlMode || 'web_locked'}). Kontrol lokal terkunci.`, 'ok');
      }
      state.androidConnected = true;
      updateControlsAvailability();
      break;
    }

    case 'android_disconnected':
    case 'stream_stopped': {
      state.androidConnected = false;
      state.isMuted = false;
      const reason = msg.reason || 'Perangkat Android mengakhiri sesi inspeksi.';
      appendLog(`Sesi Android berhenti: ${reason}`, 'warn');
      showPlaceholder('Sesi Android Dihentikan', reason);
      updateControlsAvailability();
      break;
    }

    case 'stream_paused': {
      state.isMuted = true;
      appendLog('Kamera Android dijeda (Mute) — 0 frame dikirim.', 'warn');
      showPlaceholder('Kamera Dijeda (Mute)', 'Tekan "Lanjutkan / Unmute" untuk mengaktifkan kembali kamera.');
      updateControlsAvailability();
      break;
    }

    case 'stream_resumed': {
      state.isMuted = false;
      appendLog('Streaming kamera Android dilanjutkan (Unmute).', 'ok');
      updateControlsAvailability();
      break;
    }

    case 'control_ack': {
      const ok = msg.status === 'applied';
      if (typeof msg.isMuted === 'boolean') state.isMuted = msg.isMuted;
      if (msg.lensFacing) {
        setPill(els.lensPill, `LENSA: ${String(msg.lensFacing).toUpperCase()}`, 'cyan');
      }
      if (msg.action === 'STOP' && ok) {
        state.androidConnected = false;
        showPlaceholder('Sesi Dihentikan via Web', msg.detail || 'Kontrol lokal Android dibuka kembali.');
      }
      appendLog(`ACK [${msg.action}] (${msg.status}): ${msg.detail || '-'}`, ok ? 'ok' : 'warn');
      updateControlsAvailability();
      break;
    }

    case 'command_rejected': {
      appendLog(`Perintah [${msg.action}] ditolak: ${msg.error || 'Perangkat offline.'}`, 'warn');
      break;
    }

    default: {
      if (msg?.type) {
        appendLog(`Event Android [${msg.type}]: ${msg.eventType || msg.sourceTag || 'sinkronisasi diterima'}`);
      }
      break;
    }
  }
}

function connectToSession() {
  const sessionCheck = validateEphemeralSession({
    sessionId: els.sessionIdInput.value,
    sessionToken: els.sessionTokenInput.value,
  });
  if (!sessionCheck.ok) {
    showFeedback(sessionCheck.error, true);
    return;
  }

  disconnectSocket('Reconnecting');
  state.activeSessionId = sessionCheck.sessionId;
  state.frameCount = 0;

  const ws = new WebSocket(state.dashboardWsUrl);
  ws.binaryType = 'blob';
  state.socket = ws;
  updateControlsAvailability();

  ws.addEventListener('open', () => {
    const authPayload = {
      type: 'dashboard_auth',
      authMode: AUTH_MODE_EPHEMERAL,
      sessionId: sessionCheck.sessionId,
      sessionToken: sessionCheck.sessionToken,
      environment: state.dashboardConfig?.environment || 'staging',
      projectEnvId: state.dashboardConfig?.projectEnvId || 'camext-staging',
    };
    ws.send(JSON.stringify(authPayload));
    showFeedback(`Mengautentikasi sesi ${sessionCheck.sessionId} di memori...`, false);
  });

  ws.addEventListener('message', (event) => {
    if (event.data instanceof Blob) {
      const nextUrl = URL.createObjectURL(event.data);
      revokeFrameUrl();
      state.lastObjectUrl = nextUrl;
      els.cameraFrameImg.src = nextUrl;
      els.cameraFrameImg.hidden = false;
      els.cameraPlaceholder.hidden = true;
      state.frameCount += 1;
      setPill(els.framePill, `FRAMES: ${state.frameCount}`, 'cyan');
      return;
    }

    try {
      const parsed = JSON.parse(String(event.data));
      handleIncomingServerMessage(parsed);
    } catch {
      // Abaikan payload non-JSON
    }
  });

  ws.addEventListener('close', (event) => {
    if (state.socket !== ws) return;
    state.socket = null;
    state.isAuthenticated = false;
    state.androidConnected = false;
    appendLog(`Koneksi WebSocket ditutup (kode ${event.code}${event.reason ? `: ${event.reason}` : ''}).`, 'warn');
    updateControlsAvailability();
  });

  ws.addEventListener('error', () => {
    if (state.socket !== ws) return;
    showFeedback('Gagal terhubung ke server WebSocket. Periksa koneksi jaringan Anda.', true);
    appendLog('Terjadi kesalahan koneksi WebSocket.', 'error');
  });
}

function sendControlCommand(action, targetLens = null) {
  if (!state.socket || state.socket.readyState !== WebSocket.OPEN || !state.isAuthenticated) {
    showFeedback('Belum terhubung ke ruang sesi aktif.', true);
    return;
  }

  state.commandSeq += 1;
  const commandId = `web-${Date.now().toString(36)}-${state.commandSeq}`;

  // Jika berjalan di localhost non-TLS saat dev lokal, bentuk payload setara dengan buildAuthorizedControlCommand
  let payload;
  if (state.dashboardConfig?.isReady) {
    payload = buildAuthorizedControlCommand({
      commandId,
      sessionId: state.activeSessionId,
      action,
      targetLens,
      dashboardConfig: state.dashboardConfig,
    });
  } else {
    payload = {
      type: 'control_command',
      authMode: AUTH_MODE_EPHEMERAL,
      commandId,
      sessionId: state.activeSessionId,
      environment: state.dashboardConfig?.environment || 'staging',
      projectEnvId: state.dashboardConfig?.projectEnvId || 'camext-staging',
      action,
      ...(action === 'SWITCH_CAMERA' && targetLens ? { targetLens } : {}),
    };
  }

  state.socket.send(JSON.stringify(payload));
  appendLog(`Mengirim perintah [${action}${targetLens ? ` -> ${targetLens}` : ''}] (${commandId})...`);
}

// Event listeners UI
els.btnCopyWss.addEventListener('click', () => copyText(els.activeWssDisplay.value, 'Endpoint WSS'));
els.btnCopyProxy.addEventListener('click', () => copyText(els.activeProxyDisplay.value, 'URL Dashboard/Proxy'));

els.btnApplyPairing.addEventListener('click', () => {
  const raw = els.pairingJsonInput.value.trim();
  if (!raw) {
    showFeedback('Tempel JSON hasil "Salin Pairing" dari aplikasi Android terlebih dahulu.', true);
    return;
  }
  const parsed = parseAndroidPairingJson(raw, state.dashboardConfig?.environment || null);
  if (!parsed.ok) {
    showFeedback(parsed.error, true);
    return;
  }
  els.sessionIdInput.value = parsed.sessionId;
  els.sessionTokenInput.value = parsed.sessionToken;
  els.pairingJsonInput.value = '';
  showFeedback(`Pairing sesi ${parsed.sessionId} dimuat ke memori. Klik "Hubungkan Sesi".`, false);
  appendLog(`Pairing JSON Android (${parsed.sessionId}) valid & siap dihubungkan.`, 'ok');
});

els.btnGenerateSession.addEventListener('click', () => {
  const creds = generateEphemeralSession('INSP');
  els.sessionIdInput.value = creds.sessionId;
  els.sessionTokenInput.value = creds.sessionToken;
  showFeedback(
    `Sesi acak dibuat (${creds.sessionId}). Masukkan Room ID & token yang sama di HP Android.`,
    false,
  );
  appendLog(`Kode sesi acak ${creds.sessionId} dibuat di memori browser.`, 'ok');
});

els.btnConnect.addEventListener('click', connectToSession);
els.btnDisconnect.addEventListener('click', () => disconnectSocket('Diputuskan manual oleh operator'));

els.btnMute.addEventListener('click', () => sendControlCommand('MUTE'));
els.btnUnmute.addEventListener('click', () => sendControlCommand('UNMUTE'));
els.btnLensBack.addEventListener('click', () => sendControlCommand('SWITCH_CAMERA', 'BACK'));
els.btnLensFront.addEventListener('click', () => sendControlCommand('SWITCH_CAMERA', 'FRONT'));
els.btnStop.addEventListener('click', () => sendControlCommand('STOP'));

els.btnClearLog.addEventListener('click', () => {
  els.eventLogList.textContent = '';
});

window.addEventListener('beforeunload', () => {
  revokeFrameUrl();
  if (state.socket) {
    try {
      state.socket.close(1000, 'Page unloading');
    } catch {
      // abaikan
    }
  }
});

updateControlsAvailability();
loadServerConfig();
