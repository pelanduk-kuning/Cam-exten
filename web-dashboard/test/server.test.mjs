import assert from 'node:assert/strict';
import test from 'node:test';
import { WebSocket } from 'ws';
import {
  AUTH_MODE_EPHEMERAL,
  buildAuthorizedControlCommand,
  generateEphemeralSession,
  loadWebDashboardConfig,
  parseAndroidPairingJson,
  validateEphemeralSession,
  verifyAndroidSessionAlignment,
} from '../config.js';
import { createCamExtServer } from '../server.js';

function nextJsonMessage(ws, timeoutMs = 3000) {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error('Timed out waiting for WS JSON message')), timeoutMs);
    ws.once('message', (data, isBinary) => {
      clearTimeout(timer);
      if (isBinary) {
        reject(new Error('Expected JSON message but received binary frame'));
        return;
      }
      resolve(JSON.parse(data.toString('utf8')));
    });
  });
}

function nextBinaryMessage(ws, timeoutMs = 3000) {
  return new Promise((resolve, reject) => {
    const timer = setTimeout(() => reject(new Error('Timed out waiting for WS binary frame')), timeoutMs);
    ws.once('message', (data, isBinary) => {
      clearTimeout(timer);
      if (!isBinary) {
        reject(new Error(`Expected binary frame but received text: ${data.toString('utf8')}`));
        return;
      }
      resolve(Buffer.from(data));
    });
  });
}

test('config.js generates and validates ephemeral sessions without Gmail', () => {
  const session = generateEphemeralSession('INSP');
  assert.equal(session.authMode, AUTH_MODE_EPHEMERAL);
  assert.match(session.sessionId, /^INSP-[A-Z0-9]{4}-[A-Z0-9]{4}$/);
  assert.ok(session.sessionToken.length >= 32);

  assert.equal(validateEphemeralSession(session).ok, true);
  assert.equal(validateEphemeralSession({ sessionId: 'BAD ID', sessionToken: session.sessionToken }).ok, false);
  assert.equal(validateEphemeralSession({ sessionId: 'INSP-1234', sessionToken: 'short' }).ok, false);

  const cfg = loadWebDashboardConfig({
    VITE_CAMEXT_ENV: 'production',
    VITE_CAMEXT_PROJECT_ENV_ID: 'camext-production',
    VITE_CAMEXT_WSS_ENDPOINT: 'wss://camext-relay.up.railway.app/ws/camera',
  });
  assert.equal(cfg.isReady, true);
  assert.equal(cfg.requiresGoogleSignIn, false);

  const pairing = parseAndroidPairingJson(
    JSON.stringify({
      authMode: AUTH_MODE_EPHEMERAL,
      environment: 'production',
      projectEnvId: 'camext-production',
      wssEndpoint: 'wss://camext-relay.up.railway.app/ws/camera',
      sessionId: session.sessionId,
      sessionToken: session.sessionToken,
    }),
    'production',
  );
  assert.equal(pairing.ok, true);

  const aligned = verifyAndroidSessionAlignment(
    { environment: 'production', projectEnvId: 'camext-production', sessionId: session.sessionId },
    cfg,
    session.sessionId,
  );
  assert.equal(aligned.aligned, true);

  const cmd = buildAuthorizedControlCommand({
    commandId: 'cmd-1',
    sessionId: session.sessionId,
    action: 'SWITCH_CAMERA',
    targetLens: 'FRONT',
    dashboardConfig: cfg,
  });
  assert.equal(cmd.action, 'SWITCH_CAMERA');
  assert.equal(cmd.targetLens, 'FRONT');
  assert.equal(cmd.authMode, AUTH_MODE_EPHEMERAL);
});

test('server.js serves health, dynamic config, blocks server source access, and relays Android <-> Dashboard', async () => {
  const { httpServer } = createCamExtServer({
    environment: 'staging',
    projectEnvId: 'camext-staging',
  });

  await new Promise((resolve) => httpServer.listen(0, '127.0.0.1', resolve));
  const { port } = httpServer.address();
  const baseHttp = `http://127.0.0.1:${port}`;
  const baseWs = `ws://127.0.0.1:${port}`;

  try {
    // 1. Health check
    const healthRes = await fetch(`${baseHttp}/health`);
    assert.equal(healthRes.status, 200);
    const healthJson = await healthRes.json();
    assert.equal(healthJson.ok, true);
    assert.equal(healthJson.environment, 'staging');

    // 2. Dynamic /config.json reflects forwarded HTTPS/WSS host
    const cfgRes = await fetch(`${baseHttp}/config.json`, {
      headers: {
        'x-forwarded-proto': 'https',
        'x-forwarded-host': 'camext-staging.up.railway.app',
      },
    });
    assert.equal(cfgRes.status, 200);
    const cfgJson = await cfgRes.json();
    assert.equal(cfgJson.wssEndpoint, 'wss://camext-staging.up.railway.app/ws/camera');
    assert.equal(cfgJson.dashboardWsEndpoint, 'wss://camext-staging.up.railway.app/ws/dashboard');
    assert.equal(cfgJson.requiresGoogleSignIn, false);

    // 3. Path traversal & server.js source download blocked
    const forbiddenRes = await fetch(`${baseHttp}/server.js`);
    assert.equal(forbiddenRes.status, 404);
    const indexRes = await fetch(`${baseHttp}/`);
    assert.equal(indexRes.status, 200);

    // 4. Geocode proxy requires valid ephemeral session token
    const session = generateEphemeralSession('INSP');
    const unauthGeo = await fetch(`${baseHttp}/v1/geocode?lat=-6.2&lng=106.8`);
    assert.equal(unauthGeo.status, 401);

    const authGeo = await fetch(`${baseHttp}/v1/geocode?lat=-6.2088&lng=106.8456`, {
      headers: {
        Authorization: `Bearer ${session.sessionToken}`,
        'X-Session-Id': session.sessionId,
        'X-App-Environment': 'staging',
      },
    });
    assert.equal(authGeo.status, 200);
    const geoJson = await authGeo.json();
    assert.ok(geoJson.formattedAddress.includes('-6.20880'));

    // 5. Android connects to /ws/camera with ephemeral Bearer token
    const androidWs = new WebSocket(`${baseWs}/ws/camera`, {
      headers: {
        Authorization: `Bearer ${session.sessionToken}`,
        'X-Auth-Mode': AUTH_MODE_EPHEMERAL,
        'X-Session-Id': session.sessionId,
        'X-App-Environment': 'staging',
        'X-Project-Env-Id': 'camext-staging',
      },
    });
    await new Promise((resolve, reject) => {
      androidWs.once('open', resolve);
      androidWs.once('error', reject);
    });

    // 6. Unauthorized dashboard with wrong token is rejected
    const badDashWs = new WebSocket(`${baseWs}/ws/dashboard`);
    await new Promise((resolve) => badDashWs.once('open', resolve));
    const badAuthMsgPromise = nextJsonMessage(badDashWs);
    badDashWs.send(
      JSON.stringify({
        type: 'dashboard_auth',
        sessionId: session.sessionId,
        sessionToken: 'wrong-token-1234567890',
        environment: 'staging',
      }),
    );
    const badAuthReply = await badAuthMsgPromise;
    assert.equal(badAuthReply.type, 'auth_error');
    badDashWs.close();

    // 7. Authorized dashboard connects & pairs with Android
    const dashWs = new WebSocket(`${baseWs}/ws/dashboard`);
    await new Promise((resolve) => dashWs.once('open', resolve));
    const readyPromise = nextJsonMessage(dashWs);
    dashWs.send(
      JSON.stringify({
        type: 'dashboard_auth',
        sessionId: session.sessionId,
        sessionToken: session.sessionToken,
        environment: 'staging',
        projectEnvId: 'camext-staging',
      }),
    );
    const readyMsg = await readyPromise;
    assert.equal(readyMsg.type, 'dashboard_ready');
    assert.equal(readyMsg.androidConnected, true);

    // 8. Android sends binary JPEG frame -> Dashboard receives identical bytes
    const sampleFrame = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0x11, 0x22, 0xff, 0xd9]);
    const framePromise = nextBinaryMessage(dashWs);
    androidWs.send(sampleFrame, { binary: true });
    const receivedFrame = await framePromise;
    assert.deepEqual(receivedFrame, sampleFrame);

    // 9. Dashboard sends MUTE command -> Android receives command -> Android sends ACK -> Dashboard receives ACK
    const cmdOnAndroidPromise = nextJsonMessage(androidWs);
    dashWs.send(
      JSON.stringify({
        type: 'control_command',
        commandId: 'cmd-99',
        sessionId: session.sessionId,
        environment: 'staging',
        action: 'MUTE',
      }),
    );
    const receivedCmd = await cmdOnAndroidPromise;
    assert.equal(receivedCmd.action, 'MUTE');
    assert.equal(receivedCmd.sessionId, session.sessionId);

    const ackOnDashPromise = nextJsonMessage(dashWs);
    androidWs.send(
      JSON.stringify({
        type: 'control_ack',
        commandId: 'cmd-99',
        sessionId: session.sessionId,
        action: 'MUTE',
        status: 'applied',
        detail: 'Kamera dijeda.',
        isMuted: true,
        lensFacing: 'REAR',
        localControlsLocked: true,
      }),
    );
    const receivedAck = await ackOnDashPromise;
    assert.equal(receivedAck.type, 'control_ack');
    assert.equal(receivedAck.status, 'applied');
    assert.equal(receivedAck.isMuted, true);

    dashWs.close();
    androidWs.close();
  } finally {
    await new Promise((resolve) => httpServer.close(resolve));
  }
});
