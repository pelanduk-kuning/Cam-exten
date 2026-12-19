package com.example.universalcameraextensions.remote

import android.util.Log
import com.example.config.AppEnvironmentConfig
import com.example.config.RuntimeEnvironment
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import org.json.JSONObject

/**
 * Implementasi [StreamClient] berbasis OkHttp WebSocket terenkripsi (WSS / TLS Modern).
 *
 * Fitur keamanan & keandalan:
 * - Hanya mengizinkan TLS modern (ConnectionSpec.MODERN_TLS) dan skema wss://.
 * - Mengirim header Authorization: Bearer <ephemeral-token> dan X-Session-Id secara aman.
 * - Menerima perintah kontrol dari Dashboard Web (STOP, MUTE, UNMUTE, SWITCH_CAMERA),
 *   memvalidasi kesesuaian sessionId, lalu mengirimkan ACK konfirmasi status secara instan.
 * - Saat dijeda (mute), seluruh frame kamera langsung dibuang di sisi klien (0 byte dikirim),
 *   sementara kanal ACK perintah tetap aktif agar dashboard web dapat mengirim UNMUTE / STOP.
 */
class EncryptedWebSocketStreamClient : StreamClient {

    private val _connectionState = MutableStateFlow<StreamConnectionState>(StreamConnectionState.Idle)
    override val connectionState: StateFlow<StreamConnectionState> = _connectionState.asStateFlow()

    private val _framesTransmitted = MutableStateFlow(0L)
    override val framesTransmitted: StateFlow<Long> = _framesTransmitted.asStateFlow()

    private val _incomingCommands = MutableSharedFlow<IncomingWebControlCommand>(
        extraBufferCapacity = 16,
    )
    override val incomingCommands: SharedFlow<IncomingWebControlCommand> = _incomingCommands.asSharedFlow()

    private val pausedFlag = AtomicBoolean(false)
    private val closingIntentionally = AtomicBoolean(false)

    @Volatile
    private var activeClient: OkHttpClient? = null

    @Volatile
    private var activeSocket: WebSocket? = null

    @Volatile
    private var currentHost: String = ""

    @Volatile
    private var currentSessionId: String = ""

    @Volatile
    private var currentWebLockEnabled: Boolean = true

    @Volatile
    private var currentEnvironment: RuntimeEnvironment = AppEnvironmentConfig.currentBuildEnvironment

    @Volatile
    private var currentProjectEnvId: String = AppEnvironmentConfig.currentBuildProjectEnvId

    override fun connect(config: StreamSessionConfig) {
        val validated = config.validate().getOrElse { error ->
            _connectionState.value = StreamConnectionState.Error(
                message = error.message ?: "Konfigurasi streaming tidak valid.",
                recoverable = true,
            )
            return
        }

        // Bersihkan sesi lama sebelum membuka koneksi baru
        closeResourcesQuietly(code = NORMAL_CLOSURE_CODE, reason = "Reconnecting")

        closingIntentionally.set(false)
        pausedFlag.set(false)
        currentHost = validated.host
        currentSessionId = config.sessionId.trim()
        currentWebLockEnabled = config.webControlLockEnabled
        currentEnvironment = config.environment
        currentProjectEnvId = config.projectEnvId.trim()
        _framesTransmitted.value = 0L
        _connectionState.value = StreamConnectionState.Connecting(validated.host)

        val okHttpClient = OkHttpClient.Builder()
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
            .connectTimeout(config.connectTimeoutSeconds, TimeUnit.SECONDS)
            .readTimeout(config.readTimeoutSeconds, TimeUnit.SECONDS)
            .writeTimeout(config.writeTimeoutSeconds, TimeUnit.SECONDS)
            .pingInterval(PING_INTERVAL_SECONDS, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()

        val request = Request.Builder()
            .url(validated.normalizedUrl)
            .header("Authorization", "Bearer ${config.bearerToken.trim()}")
            .header("X-Auth-Mode", EphemeralSessionCredentials.AUTH_MODE_EPHEMERAL)
            .header("X-Session-Id", currentSessionId)
            .header("X-App-Environment", currentEnvironment.wireName)
            .header("X-Project-Env-Id", currentProjectEnvId)
            .header("X-Stream-Consent", "foreground-user-approved")
            .header("X-Control-Mode", if (currentWebLockEnabled) "web_locked" else "local_and_web")
            .build()

        activeClient = okHttpClient
        activeSocket = okHttpClient.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    if (webSocket !== activeSocket) return
                    Log.i(TAG, "Koneksi WSS terenkripsi terbuka ke $currentHost (env=${currentEnvironment.wireName}, session=$currentSessionId)")
                    _connectionState.value = if (pausedFlag.get()) {
                        StreamConnectionState.Paused(currentHost, currentSessionId)
                    } else {
                        StreamConnectionState.Connected(currentHost, currentSessionId)
                    }
                    val startedPayload = JSONObject().apply {
                        put("type", "session_started")
                        put("authMode", EphemeralSessionCredentials.AUTH_MODE_EPHEMERAL)
                        put("sessionId", currentSessionId)
                        put("environment", currentEnvironment.wireName)
                        put("projectEnvId", currentProjectEnvId)
                        put("consent", "foreground")
                        put("controlMode", if (currentWebLockEnabled) "web_locked" else "local_and_web")
                        put("localControlsLocked", currentWebLockEnabled)
                    }
                    webSocket.send(startedPayload.toString())
                }

                override fun onMessage(webSocket: WebSocket, text: String) {
                    if (webSocket !== activeSocket) return
                    val parsed = parseWebControlCommand(
                        rawJson = text,
                        expectedSessionId = currentSessionId,
                        expectedEnvironment = currentEnvironment,
                    )
                    parsed.onSuccess { command ->
                        _incomingCommands.tryEmit(command)
                    }.onFailure { err ->
                        Log.w(TAG, "Pesan WebSocket non-perintah / ditolak: ${err.message}")
                    }
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(NORMAL_CLOSURE_CODE, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                    if (webSocket !== activeSocket) return
                    if (!closingIntentionally.get()) {
                        _connectionState.value = StreamConnectionState.Error(
                            message = "Koneksi ditutup server (kode $code${if (reason.isNotBlank()) ": $reason" else ""}).",
                            recoverable = true,
                        )
                    } else {
                        _connectionState.value = StreamConnectionState.Idle
                    }
                }

                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    if (webSocket !== activeSocket) return
                    if (closingIntentionally.get()) {
                        _connectionState.value = StreamConnectionState.Idle
                        return
                    }
                    val readableError = mapNetworkError(t, response?.code)
                    Log.w(TAG, "Kegagalan koneksi WSS ke $currentHost: $readableError")
                    _connectionState.value = StreamConnectionState.Error(
                        message = readableError,
                        recoverable = true,
                    )
                }
            },
        )
    }

    override fun sendEncryptedFrame(jpegBytes: ByteArray, timestampMs: Long): Boolean {
        if (pausedFlag.get()) return false
        val socket = activeSocket ?: return false
        val state = _connectionState.value
        if (state !is StreamConnectionState.Connected) return false

        // Hindari penumpukan memori jika koneksi lambat (backpressure guard)
        if (socket.queueSize() > MAX_QUEUE_BYTES) {
            return false
        }

        val queued = try {
            socket.send(ByteString.of(*jpegBytes))
        } catch (_: Throwable) {
            false
        }

        if (queued) {
            _framesTransmitted.update { it + 1L }
        }
        return queued
    }

    override fun sendControlEvent(jsonPayload: String): Boolean {
        if (pausedFlag.get()) return false
        val socket = activeSocket ?: return false
        val state = _connectionState.value
        if (state !is StreamConnectionState.Connected) return false
        if (socket.queueSize() > MAX_QUEUE_BYTES) return false

        return try {
            socket.send(jsonPayload)
        } catch (_: Throwable) {
            false
        }
    }

    /**
     * Mengirim ACK konfirmasi perintah kembali ke Dashboard Web.
     * Tetap diizinkan saat status Paused (Mute) agar konfirmasi MUTE/UNMUTE/STOP selalu tersinkron.
     */
    override fun sendCommandAck(
        commandId: String,
        sessionId: String,
        action: String,
        status: String,
        detail: String,
        isMuted: Boolean,
        lensFacing: String,
        localControlsLocked: Boolean,
    ): Boolean {
        val socket = activeSocket ?: return false
        val state = _connectionState.value
        if (state !is StreamConnectionState.Connected && state !is StreamConnectionState.Paused) {
            return false
        }
        if (socket.queueSize() > MAX_QUEUE_BYTES) return false

        val payload = JSONObject().apply {
            put("type", "control_ack")
            put("commandId", commandId)
            put("sessionId", sessionId)
            put("environment", currentEnvironment.wireName)
            put("projectEnvId", currentProjectEnvId)
            put("action", action)
            put("status", status)
            put("detail", detail)
            put("isMuted", isMuted)
            put("lensFacing", lensFacing)
            put("localControlsLocked", localControlsLocked)
            put("timestampMs", System.currentTimeMillis())
        }
        return try {
            socket.send(payload.toString())
        } catch (_: Throwable) {
            false
        }
    }

    override fun setPaused(paused: Boolean) {
        pausedFlag.set(paused)
        val socket = activeSocket
        val state = _connectionState.value

        if (paused && state is StreamConnectionState.Connected) {
            _connectionState.value = StreamConnectionState.Paused(currentHost, currentSessionId)
            try {
                val payload = JSONObject().apply {
                    put("type", "stream_paused")
                    put("sessionId", currentSessionId)
                }
                socket?.send(payload.toString())
            } catch (_: Throwable) {
            }
        } else if (!paused && state is StreamConnectionState.Paused) {
            _connectionState.value = StreamConnectionState.Connected(currentHost, currentSessionId)
            try {
                val payload = JSONObject().apply {
                    put("type", "stream_resumed")
                    put("sessionId", currentSessionId)
                }
                socket?.send(payload.toString())
            } catch (_: Throwable) {
            }
        }
    }

    override fun disconnect(reason: String) {
        closingIntentionally.set(true)
        pausedFlag.set(true)
        try {
            val payload = JSONObject().apply {
                put("type", "stream_stopped")
                put("sessionId", currentSessionId)
                put("localControlsLocked", false)
                put("reason", reason.take(120))
            }
            activeSocket?.send(payload.toString())
        } catch (_: Throwable) {
        }
        closeResourcesQuietly(NORMAL_CLOSURE_CODE, reason.take(100))
        _connectionState.value = StreamConnectionState.Idle
        _framesTransmitted.value = 0L
    }

    private fun closeResourcesQuietly(code: Int, reason: String) {
        try {
            activeSocket?.close(code, reason)
        } catch (_: Throwable) {
        } finally {
            activeSocket = null
        }

        try {
            activeClient?.dispatcher?.executorService?.shutdown()
            activeClient?.connectionPool?.evictAll()
        } catch (_: Throwable) {
        } finally {
            activeClient = null
        }
    }

    private fun mapNetworkError(t: Throwable, httpCode: Int?): String {
        if (httpCode == 401 || httpCode == 403) {
            return "Autentikasi sesi ditolak server (HTTP $httpCode). Periksa token sesi Anda."
        }
        if (httpCode != null) {
            return "Server menolak koneksi WebSocket (HTTP $httpCode)."
        }
        return when (t) {
            is SocketTimeoutException -> "Koneksi timeout ke $currentHost. Periksa jaringan atau endpoint server."
            is UnknownHostException -> "Host '$currentHost' tidak ditemukan (DNS gagal). Pastikan perangkat online."
            is SSLHandshakeException -> "Verifikasi sertifikat TLS/SSL gagal. Pastikan server memakai sertifikat HTTPS/WSS valid."
            is ConnectException -> "Tidak dapat terhubung ke server $currentHost."
            is IOException -> "Gangguan jaringan: ${t.localizedMessage ?: "koneksi terputus"}."
            else -> "Kesalahan streaming: ${t.javaClass.simpleName}."
        }
    }

    companion object {
        private const val TAG = "EncryptedWssClient"
        private const val NORMAL_CLOSURE_CODE = 1000
        private const val PING_INTERVAL_SECONDS = 20L
        private const val MAX_QUEUE_BYTES = 512L * 1024L // 512 KB backpressure limit
        private const val MAX_COMMAND_PAYLOAD_CHARS = 4096

        /**
         * Mem-parsing & memvalidasi pesan JSON perintah kontrol dari Dashboard Web.
         * Format yang didukung:
         * `{"type":"control_command","commandId":"cmd-1","sessionId":"INSPECT-001","action":"MUTE"}`
         * atau dengan `"targetLens":"FRONT"|"BACK"` untuk `SWITCH_CAMERA`.
         */
        fun parseWebControlCommand(
            rawJson: String,
            expectedSessionId: String,
            expectedEnvironment: RuntimeEnvironment = AppEnvironmentConfig.currentBuildEnvironment,
        ): Result<IncomingWebControlCommand> {
            val trimmed = rawJson.trim()
            if (trimmed.isEmpty() || trimmed.length > MAX_COMMAND_PAYLOAD_CHARS) {
                return Result.failure(IllegalArgumentException("Payload perintah web kosong atau melebihi batas."))
            }
            val json = try {
                JSONObject(trimmed)
            } catch (_: Throwable) {
                return Result.failure(IllegalArgumentException("Format JSON perintah web tidak valid."))
            }

            val msgType = json.optString("type", "").trim()
            if (msgType.isNotEmpty() && !msgType.equals("control_command", ignoreCase = true) && !msgType.equals("command", ignoreCase = true)) {
                return Result.failure(IllegalArgumentException("Tipe pesan '$msgType' bukan perintah kontrol."))
            }

            val incomingEnv = json.optString("environment", "").trim().lowercase()
            if (incomingEnv.isNotEmpty() && incomingEnv != expectedEnvironment.wireName) {
                return Result.failure(
                    SecurityException("Lingkungan perintah web ('$incomingEnv') tidak sesuai dengan build aktif ('${expectedEnvironment.wireName}')."),
                )
            }

            val incomingSessionId = json.optString("sessionId", "").trim()
            if (incomingSessionId.isEmpty() || expectedSessionId.isBlank() || incomingSessionId != expectedSessionId.trim()) {
                return Result.failure(SecurityException("Session ID perintah web tidak cocok dengan sesi aktif."))
            }

            val rawAction = json.optString("action", "").ifBlank {
                json.optString("command", "")
            }
            val action = WebCommandAction.fromWireName(rawAction)
                ?: return Result.failure(IllegalArgumentException("Aksi perintah web tidak dikenal: '$rawAction'."))

            val commandId = json.optString("commandId", "")
                .trim()
                .take(64)
                .ifBlank { "web-${UUID.randomUUID().toString().take(8)}" }

            val targetLens = json.optString("targetLens", "")
                .trim()
                .uppercase()
                .takeIf { it == "FRONT" || it == "BACK" || it == "REAR" }

            val issuedBy = json.optString("issuedBy", "web_dashboard")
                .trim()
                .take(64)
                .ifBlank { "web_dashboard" }

            return Result.success(
                IncomingWebControlCommand(
                    commandId = commandId,
                    sessionId = incomingSessionId,
                    action = action,
                    targetLens = targetLens,
                    issuedBy = issuedBy,
                    environment = incomingEnv.ifBlank { expectedEnvironment.wireName },
                ),
            )
        }
    }
}
