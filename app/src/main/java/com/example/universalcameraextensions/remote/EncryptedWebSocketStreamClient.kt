package com.example.universalcameraextensions.remote

import android.util.Log
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.SSLHandshakeException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString

/**
 * Implementasi [StreamClient] berbasis OkHttp WebSocket terenkripsi (WSS / TLS Modern).
 *
 * Fitur keamanan & keandalan:
 * - Hanya mengizinkan TLS modern (ConnectionSpec.MODERN_TLS) dan skema wss://.
 * - Mengirim header Authorization: Bearer <ephemeral-token> dan X-Session-Id secara aman.
 * - Timeout eksplisit (connect/read/write) + ping heartbeat 20 detik untuk mendeteksi putus jaringan.
 * - Saat dijeda (mute), seluruh frame kamera langsung dibuang di sisi klien (0 byte dikirim).
 * - Membatasi antrean byte keluar (backpressure) agar memori stabil pada jaringan lambat.
 */
class EncryptedWebSocketStreamClient : StreamClient {

    private val _connectionState = MutableStateFlow<StreamConnectionState>(StreamConnectionState.Idle)
    override val connectionState: StateFlow<StreamConnectionState> = _connectionState.asStateFlow()

    private val _framesTransmitted = MutableStateFlow(0L)
    override val framesTransmitted: StateFlow<Long> = _framesTransmitted.asStateFlow()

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
            .header("X-Session-Id", currentSessionId)
            .header("X-Stream-Consent", "foreground-user-approved")
            .build()

        activeClient = okHttpClient
        activeSocket = okHttpClient.newWebSocket(
            request,
            object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    Log.i(TAG, "Koneksi WSS terenkripsi terbuka ke $currentHost (session=$currentSessionId)")
                    _connectionState.value = if (pausedFlag.get()) {
                        StreamConnectionState.Paused(currentHost, currentSessionId)
                    } else {
                        StreamConnectionState.Connected(currentHost, currentSessionId)
                    }
                    webSocket.send(
                        """{"type":"session_started","sessionId":"$currentSessionId","consent":"foreground"}""",
                    )
                }

                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                    webSocket.close(NORMAL_CLOSURE_CODE, null)
                }

                override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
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
            _framesTransmitted.value = _framesTransmitted.value + 1L
        }
        return queued
    }

    override fun setPaused(paused: Boolean) {
        pausedFlag.set(paused)
        val socket = activeSocket
        val state = _connectionState.value

        if (paused && state is StreamConnectionState.Connected) {
            _connectionState.value = StreamConnectionState.Paused(currentHost, currentSessionId)
            try {
                socket?.send("""{"type":"stream_paused","sessionId":"$currentSessionId"}""")
            } catch (_: Throwable) {
            }
        } else if (!paused && state is StreamConnectionState.Paused) {
            _connectionState.value = StreamConnectionState.Connected(currentHost, currentSessionId)
            try {
                socket?.send("""{"type":"stream_resumed","sessionId":"$currentSessionId"}""")
            } catch (_: Throwable) {
            }
        }
    }

    override fun disconnect(reason: String) {
        closingIntentionally.set(true)
        pausedFlag.set(true)
        try {
            activeSocket?.send("""{"type":"stream_stopped","sessionId":"$currentSessionId"}""")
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
    }
}
