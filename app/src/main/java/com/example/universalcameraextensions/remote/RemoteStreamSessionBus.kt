package com.example.universalcameraextensions.remote

import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update

/**
 * Snapshot state bersama antara [CameraStreamForegroundService] (aksi notifikasi)
 * dan UI / ViewModel agar status kamera, mute, serta koneksi jarak jauh selalu sinkron.
 *
 * Token autentikasi TIDAK disimpan dalam snapshot ini agar tidak pernah terpapar ke UI/log.
 */
data class RemoteSessionSnapshot(
    val isServiceActive: Boolean = false,
    val isMuted: Boolean = false,
    val endpointHost: String = "",
    val sessionId: String = "",
    val connectionState: StreamConnectionState = StreamConnectionState.Idle,
    val framesTransmitted: Long = 0L,
    val statusNotice: String = "Siap memulai sesi inspeksi jarak jauh atas persetujuan Anda.",
)

/**
 * Koordinator in-memory (tanpa menyimpan token ke Intent atau disk) untuk mengelola siklus hidup
 * sesi streaming jarak jauh antara UI dan Foreground Service.
 */
object RemoteStreamSessionBus {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val streamClient: StreamClient = EncryptedWebSocketStreamClient()

    // Token hanya berada sesaat di RAM hingga service memanggil consumePendingConfig()
    private val pendingConfig = AtomicReference<StreamSessionConfig?>(null)

    private val _snapshot = MutableStateFlow(RemoteSessionSnapshot())
    val snapshot: StateFlow<RemoteSessionSnapshot> = _snapshot.asStateFlow()

    init {
        combine(
            streamClient.connectionState,
            streamClient.framesTransmitted,
        ) { connState, frames ->
            connState to frames
        }.onEach { (connState, frames) ->
            _snapshot.update { current ->
                val notice = when (connState) {
                    is StreamConnectionState.Idle -> if (current.isServiceActive) {
                        "Sesi dihentikan."
                    } else {
                        current.statusNotice
                    }
                    is StreamConnectionState.Connecting -> "Menghubungkan TLS (WSS) ke ${connState.host}..."
                    is StreamConnectionState.Connected -> "Terhubung terenkripsi ke ${connState.host} (sesi ${connState.sessionId})."
                    is StreamConnectionState.Paused -> "Streaming dijeda (Mute) — 0 frame dikirim ke jaringan."
                    is StreamConnectionState.Error -> connState.message
                }
                current.copy(
                    connectionState = connState,
                    framesTransmitted = frames,
                    statusNotice = notice,
                )
            }
        }.launchIn(scope)
    }

    /**
     * Menyimpan konfigurasi sesi sementara di RAM sebelum memulai Foreground Service,
     * sehingga bearerToken tidak perlu dimasukkan ke Android Intent extras.
     */
    fun preparePendingSession(config: StreamSessionConfig): Result<StreamSessionConfig.ValidatedEndpoint> {
        val validation = config.validate()
        validation.onSuccess { validated ->
            pendingConfig.set(config)
            _snapshot.update {
                it.copy(
                    endpointHost = validated.host,
                    sessionId = config.sessionId.trim(),
                    statusNotice = "Konfigurasi tervalidasi (WSS/TLS). Memulai Foreground Service...",
                )
            }
        }.onFailure { err ->
            _snapshot.update {
                it.copy(statusNotice = err.message ?: "Konfigurasi sesi tidak valid.")
            }
        }
        return validation
    }

    internal fun onForegroundServiceStarted(): Boolean {
        val config = pendingConfig.getAndSet(null) ?: return false
        val validated = config.validate().getOrNull() ?: return false
        _snapshot.update {
            it.copy(
                isServiceActive = true,
                isMuted = false,
                endpointHost = validated.host,
                sessionId = config.sessionId.trim(),
                statusNotice = "Foreground Service kamera aktif. Membuka koneksi WSS...",
            )
        }
        streamClient.connect(config)
        return true
    }

    internal fun setMuted(muted: Boolean) {
        streamClient.setPaused(muted)
        _snapshot.update {
            it.copy(
                isMuted = muted,
                statusNotice = if (muted) {
                    "Kamera dijeda (Mute). Pengiriman frame dihentikan sementara."
                } else {
                    "Streaming dilanjutkan dengan notifikasi aktif."
                },
            )
        }
    }

    fun transmitCameraFrameIfActive(jpegBytes: ByteArray, timestampMs: Long): Boolean {
        val state = _snapshot.value
        if (!state.isServiceActive || state.isMuted) return false
        return streamClient.sendEncryptedFrame(jpegBytes, timestampMs)
    }

    internal fun onSessionStopped(reason: String) {
        pendingConfig.set(null)
        streamClient.disconnect(reason)
        _snapshot.update {
            it.copy(
                isServiceActive = false,
                isMuted = false,
                connectionState = StreamConnectionState.Idle,
                framesTransmitted = 0L,
                statusNotice = reason,
            )
        }
    }

    fun reportPermissionRevoked(reason: String) {
        onSessionStopped(reason)
    }
}
