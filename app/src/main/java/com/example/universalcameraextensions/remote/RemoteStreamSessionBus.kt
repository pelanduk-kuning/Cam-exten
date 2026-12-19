package com.example.universalcameraextensions.remote

import androidx.camera.core.CameraSelector
import com.example.config.AppEnvironmentConfig
import com.example.config.RuntimeEnvironment
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update

/**
 * Perintah sinkronisasi internal dari [RemoteStreamSessionBus] ke [CameraStreamForegroundService]
 * ketika Dashboard Web mengubah status Mute/Unmute, Switch Camera, atau menghentikan sesi.
 */
sealed interface WebServiceDirective {
    data object RefreshNotification : WebServiceDirective
    data class StopServiceFromWeb(val reason: String) : WebServiceDirective
}

/**
 * Snapshot state bersama antara [CameraStreamForegroundService], Dashboard Web (WSS),
 * dan UI / ViewModel agar status kamera, kunci kontrol web, lingkungan, lensa, mute, serta koneksi selalu sinkron.
 *
 * Token autentikasi TIDAK disimpan dalam snapshot ini agar tidak pernah terpapar ke UI/log.
 */
data class RemoteSessionSnapshot(
    val isServiceActive: Boolean = false,
    val webControlledLockActive: Boolean = false,
    val isMuted: Boolean = false,
    val activeLensFacing: Int = CameraSelector.LENS_FACING_BACK,
    val environment: RuntimeEnvironment = AppEnvironmentConfig.currentBuildEnvironment,
    val projectEnvId: String = AppEnvironmentConfig.currentBuildProjectEnvId,
    val endpointHost: String = "",
    val sessionId: String = "",
    val connectionState: StreamConnectionState = StreamConnectionState.Idle,
    val framesTransmitted: Long = 0L,
    val statusNotice: String = "Siap memulai sesi inspeksi jarak jauh atas persetujuan Anda.",
    val lastLocalCameraSync: String? = null,
    val lastWebCommandReceipt: WebCommandReceipt? = null,
) {
    val activeLensLabel: String
        get() = if (activeLensFacing == CameraSelector.LENS_FACING_BACK) "REAR" else "FRONT"
}

/**
 * Koordinator in-memory (tanpa menyimpan token ke Intent atau disk) untuk mengelola siklus hidup
 * sesi streaming jarak jauh, Mode Inspeksi Terkunci Berbasis Web, dan validasi perintah dari web.
 */
object RemoteStreamSessionBus {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val streamClient: StreamClient = EncryptedWebSocketStreamClient()

    // Token hanya berada sesaat di RAM hingga service memanggil onForegroundServiceStarted()
    private val pendingConfig = AtomicReference<StreamSessionConfig?>(null)
    // Kredensial sesi sementara aktif (hanya di RAM, tidak pernah masuk ke snapshot UI/log/disk)
    private val activeSessionCredentials = AtomicReference<EphemeralSessionCredentials?>(null)

    private val _snapshot = MutableStateFlow(RemoteSessionSnapshot())
    val snapshot: StateFlow<RemoteSessionSnapshot> = _snapshot.asStateFlow()

    private val _serviceDirectives = MutableSharedFlow<WebServiceDirective>(extraBufferCapacity = 16)
    val serviceDirectives: SharedFlow<WebServiceDirective> = _serviceDirectives.asSharedFlow()

    init {
        combine(
            streamClient.connectionState,
            streamClient.framesTransmitted,
        ) { connState, frames ->
            connState to frames
        }.onEach { (connState, frames) ->
            _snapshot.update { current ->
                if (!current.isServiceActive) {
                    return@update current
                }
                val notice = when (connState) {
                    is StreamConnectionState.Idle -> current.statusNotice
                    is StreamConnectionState.Connecting -> "Menghubungkan TLS (WSS) ke ${connState.host}..."
                    is StreamConnectionState.Connected -> if (current.webControlledLockActive) {
                        "Dikontrol via Web — Mode Inspeksi Aktif (${connState.host}, sesi ${connState.sessionId})."
                    } else {
                        "Terhubung terenkripsi ke ${connState.host} (sesi ${connState.sessionId})."
                    }
                    is StreamConnectionState.Paused -> if (current.webControlledLockActive) {
                        "Dikontrol via Web — Streaming Dijeda (Mute) oleh Dashboard Web."
                    } else {
                        "Streaming dijeda (Mute) — 0 frame dikirim ke jaringan."
                    }
                    is StreamConnectionState.Error -> connState.message
                }
                current.copy(
                    connectionState = connState,
                    framesTransmitted = frames,
                    statusNotice = notice,
                )
            }
        }.launchIn(scope)

        // Tangani seluruh perintah kontrol terautentikasi yang masuk dari Dashboard Web via WSS
        streamClient.incomingCommands
            .onEach { command ->
                handleAuthorizedWebCommand(command)
            }
            .launchIn(scope)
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
                    environment = config.environment,
                    projectEnvId = config.projectEnvId.trim(),
                    endpointHost = validated.host,
                    sessionId = config.sessionId.trim(),
                    statusNotice = "Konfigurasi [${config.environment.badgeText}] tervalidasi (WSS/TLS). Memulai Foreground Service...",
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
        activeSessionCredentials.set(
            EphemeralSessionCredentials(
                sessionId = config.sessionId.trim(),
                sessionToken = config.bearerToken.trim(),
            ),
        )
        _snapshot.update {
            it.copy(
                isServiceActive = true,
                webControlledLockActive = config.webControlLockEnabled,
                isMuted = false,
                activeLensFacing = CameraSelector.LENS_FACING_BACK,
                environment = config.environment,
                projectEnvId = config.projectEnvId.trim(),
                endpointHost = validated.host,
                sessionId = config.sessionId.trim(),
                lastWebCommandReceipt = null,
                statusNotice = if (config.webControlLockEnabled) {
                    "Dikontrol via Web [${config.environment.badgeText}] — Mode Inspeksi Aktif. Kontrol UI lokal dikunci."
                } else {
                    "Foreground Service kamera aktif. Membuka koneksi WSS..."
                },
            )
        }
        streamClient.connect(config)
        return true
    }

    /**
     * Mengembalikan kredensial sesi sementara yang sedang aktif (atau sesi ruang kerja in-memory)
     * agar [com.example.maps.AuthenticatedBackendProxyClient] dapat mengautentikasi request HTTPS
     * tanpa memerlukan login Google/Gmail.
     */
    fun currentEphemeralCredentials(): EphemeralSessionCredentials =
        activeSessionCredentials.get() ?: EphemeralSessionManager.getOrCreateWorkspaceSession()

    /**
     * Memvalidasi dan mengeksekusi perintah kontrol dari Dashboard Web (STOP, MUTE, UNMUTE, SWITCH_CAMERA).
     * Perintah ditolak jika sesi tidak aktif, kunci kontrol web tidak aktif, lingkungan tidak cocok, atau sessionId salah.
     */
    fun handleAuthorizedWebCommand(command: IncomingWebControlCommand): WebCommandReceipt {
        val current = _snapshot.value
        val activeSession = current.sessionId.trim()

        if (!current.isServiceActive || !current.webControlledLockActive) {
            val rejected = WebCommandReceipt(
                commandId = command.commandId,
                action = command.action,
                accepted = false,
                detail = "Perintah ditolak: tidak ada sesi inspeksi berbasis web yang aktif.",
            )
            _snapshot.update { it.copy(lastWebCommandReceipt = rejected) }
            return rejected
        }

        val cmdEnv = command.environment?.trim()?.lowercase()
        if (!cmdEnv.isNullOrEmpty() && cmdEnv != current.environment.wireName) {
            val rejected = WebCommandReceipt(
                commandId = command.commandId,
                action = command.action,
                accepted = false,
                detail = "Perintah ditolak: lingkungan web ('$cmdEnv') tidak cocok dengan aplikasi ('${current.environment.wireName}').",
            )
            streamClient.sendCommandAck(
                commandId = command.commandId,
                sessionId = activeSession,
                action = command.action.wireName,
                status = "rejected",
                detail = rejected.detail,
                isMuted = current.isMuted,
                lensFacing = current.activeLensLabel,
                localControlsLocked = current.webControlledLockActive,
            )
            _snapshot.update { it.copy(lastWebCommandReceipt = rejected) }
            return rejected
        }

        if (activeSession.isEmpty() || command.sessionId.trim() != activeSession) {
            val rejected = WebCommandReceipt(
                commandId = command.commandId,
                action = command.action,
                accepted = false,
                detail = "Perintah ditolak: sessionId '${command.sessionId}' tidak terotorisasi untuk sesi aktif.",
            )
            streamClient.sendCommandAck(
                commandId = command.commandId,
                sessionId = activeSession,
                action = command.action.wireName,
                status = "rejected",
                detail = rejected.detail,
                isMuted = current.isMuted,
                lensFacing = current.activeLensLabel,
                localControlsLocked = current.webControlledLockActive,
            )
            _snapshot.update { it.copy(lastWebCommandReceipt = rejected) }
            return rejected
        }

        return when (command.action) {
            WebCommandAction.MUTE -> {
                streamClient.setPaused(true)
                val receipt = WebCommandReceipt(
                    commandId = command.commandId,
                    action = WebCommandAction.MUTE,
                    accepted = true,
                    detail = "Kamera dijeda (Mute) oleh Dashboard Web (${command.issuedBy}).",
                )
                _snapshot.update {
                    it.copy(
                        isMuted = true,
                        statusNotice = receipt.detail,
                        lastWebCommandReceipt = receipt,
                    )
                }
                streamClient.sendCommandAck(
                    commandId = command.commandId,
                    sessionId = activeSession,
                    action = command.action.wireName,
                    status = "applied",
                    detail = receipt.detail,
                    isMuted = true,
                    lensFacing = _snapshot.value.activeLensLabel,
                    localControlsLocked = true,
                )
                _serviceDirectives.tryEmit(WebServiceDirective.RefreshNotification)
                receipt
            }

            WebCommandAction.UNMUTE -> {
                streamClient.setPaused(false)
                val receipt = WebCommandReceipt(
                    commandId = command.commandId,
                    action = WebCommandAction.UNMUTE,
                    accepted = true,
                    detail = "Streaming dilanjutkan (Unmute) oleh Dashboard Web (${command.issuedBy}).",
                )
                _snapshot.update {
                    it.copy(
                        isMuted = false,
                        statusNotice = receipt.detail,
                        lastWebCommandReceipt = receipt,
                    )
                }
                streamClient.sendCommandAck(
                    commandId = command.commandId,
                    sessionId = activeSession,
                    action = command.action.wireName,
                    status = "applied",
                    detail = receipt.detail,
                    isMuted = false,
                    lensFacing = _snapshot.value.activeLensLabel,
                    localControlsLocked = true,
                )
                _serviceDirectives.tryEmit(WebServiceDirective.RefreshNotification)
                receipt
            }

            WebCommandAction.SWITCH_CAMERA -> {
                val nextLens = when (command.targetLens?.uppercase()) {
                    "FRONT" -> CameraSelector.LENS_FACING_FRONT
                    "BACK", "REAR" -> CameraSelector.LENS_FACING_BACK
                    else -> if (current.activeLensFacing == CameraSelector.LENS_FACING_BACK) {
                        CameraSelector.LENS_FACING_FRONT
                    } else {
                        CameraSelector.LENS_FACING_BACK
                    }
                }
                val lensLabel = if (nextLens == CameraSelector.LENS_FACING_BACK) "REAR" else "FRONT"
                val lensIdText = if (nextLens == CameraSelector.LENS_FACING_BACK) "Belakang" else "Depan"
                val receipt = WebCommandReceipt(
                    commandId = command.commandId,
                    action = WebCommandAction.SWITCH_CAMERA,
                    accepted = true,
                    detail = "Lensa dialihkan ke Kamera $lensIdText ($lensLabel) oleh Dashboard Web.",
                )
                _snapshot.update {
                    it.copy(
                        activeLensFacing = nextLens,
                        statusNotice = receipt.detail,
                        lastWebCommandReceipt = receipt,
                    )
                }
                streamClient.sendCommandAck(
                    commandId = command.commandId,
                    sessionId = activeSession,
                    action = command.action.wireName,
                    status = "applied",
                    detail = receipt.detail,
                    isMuted = _snapshot.value.isMuted,
                    lensFacing = lensLabel,
                    localControlsLocked = true,
                )
                _serviceDirectives.tryEmit(WebServiceDirective.RefreshNotification)
                receipt
            }

            WebCommandAction.STOP -> {
                val stopDetail = "Sesi inspeksi dihentikan dari Dashboard Web (${command.issuedBy}). Kontrol lokal dibuka kembali."
                val receipt = WebCommandReceipt(
                    commandId = command.commandId,
                    action = WebCommandAction.STOP,
                    accepted = true,
                    detail = stopDetail,
                )
                // Kirim ACK sebelum koneksi WSS ditutup agar dashboard web menerima konfirmasi stop
                streamClient.sendCommandAck(
                    commandId = command.commandId,
                    sessionId = activeSession,
                    action = command.action.wireName,
                    status = "applied",
                    detail = stopDetail,
                    isMuted = false,
                    lensFacing = current.activeLensLabel,
                    localControlsLocked = false,
                )
                // Putus koneksi, buka kembali kontrol lokal, lalu arahkan Foreground Service untuk stopSelf()
                onSessionStopped(stopDetail, finalReceipt = receipt)
                _serviceDirectives.tryEmit(WebServiceDirective.StopServiceFromWeb(stopDetail))
                receipt
            }
        }
    }

    /**
     * Toggle mute dari aksi lokal hanya diperbolehkan jika mode kunci kontrol web TIDAK aktif.
     */
    internal fun setMutedFromLocalIfUnlocked(muted: Boolean): Boolean {
        val current = _snapshot.value
        if (!current.isServiceActive || current.webControlledLockActive) {
            return false
        }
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
        return true
    }

    fun transmitCameraFrameIfActive(jpegBytes: ByteArray, timestampMs: Long): Boolean {
        val state = _snapshot.value
        if (!state.isServiceActive || state.isMuted) return false
        return streamClient.sendEncryptedFrame(jpegBytes, timestampMs)
    }

    /**
     * Mengirim event status kamera lokal (dipanggil/diikat/dilepas) ke koneksi WSS aktif.
     * Ditolak segera bila sesi tidak aktif atau sedang Mute/Jeda.
     */
    fun syncLocalCameraEventIfActive(eventSummary: String, jsonPayload: String): Boolean {
        val state = _snapshot.value
        if (!state.isServiceActive || state.isMuted) return false
        val sent = streamClient.sendControlEvent(jsonPayload)
        if (sent) {
            _snapshot.update { it.copy(lastLocalCameraSync = eventSummary) }
        }
        return sent
    }

    internal fun onSessionStopped(
        reason: String,
        finalReceipt: WebCommandReceipt? = null,
    ) {
        pendingConfig.set(null)
        activeSessionCredentials.set(null)
        _snapshot.update {
            it.copy(
                isServiceActive = false,
                webControlledLockActive = false,
                isMuted = false,
                activeLensFacing = CameraSelector.LENS_FACING_BACK,
                connectionState = StreamConnectionState.Idle,
                framesTransmitted = 0L,
                statusNotice = reason,
                lastLocalCameraSync = null,
                lastWebCommandReceipt = finalReceipt,
            )
        }
        streamClient.disconnect(reason)
    }

    fun reportPermissionRevoked(reason: String) {
        onSessionStopped(reason)
    }
}
