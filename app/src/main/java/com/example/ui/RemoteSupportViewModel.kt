package com.example.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.universalcameraextensions.remote.CameraStreamForegroundService
import com.example.universalcameraextensions.remote.RemoteSessionSnapshot
import com.example.universalcameraextensions.remote.RemoteStreamSessionBus
import com.example.universalcameraextensions.remote.StreamSessionConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update

data class RemoteSupportUiState(
    val cameraPermissionGranted: Boolean = false,
    val hasHardwareCamera: Boolean = true,
    val notificationPermissionGranted: Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU,
    val permissionDeniedOnce: Boolean = false,
    val showRationaleDialog: Boolean = false,
    val endpointUrl: String = "wss://inspect.example.com/ws/camera",
    val sessionId: String = "INSPECT-001",
    val bearerToken: String = "",
    val userConsentChecked: Boolean = false,
    val validationError: String? = null,
    val session: RemoteSessionSnapshot = RemoteSessionSnapshot(),
) {
    val isEndpointEncrypted: Boolean
        get() = endpointUrl.trim().lowercase().startsWith("wss://")

    val isLocalControlsLocked: Boolean
        get() = session.isServiceActive && session.webControlledLockActive

    val canStartSession: Boolean
        get() = cameraPermissionGranted &&
            hasHardwareCamera &&
            userConsentChecked &&
            !session.isServiceActive &&
            isEndpointEncrypted &&
            sessionId.isNotBlank() &&
            bearerToken.trim().length >= 8
}

/**
 * ViewModel reaktif (StateFlow) untuk kontrol transparan kamera akses jarak jauh:
 * - Mengelola izin CAMERA + POST_NOTIFICATIONS beserta rationale & deteksi pencabutan izin.
 * - Menyinkronkan state UI dengan CameraStreamForegroundService (tombol Jeda/Hentikan di notifikasi).
 * - Tidak menyimpan token sesi ke disk; token hanya dipakai di memori saat sesi dimulai lalu dibersihkan.
 */
class RemoteSupportViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(RemoteSupportUiState())
    val uiState: StateFlow<RemoteSupportUiState> = _uiState.asStateFlow()

    init {
        RemoteStreamSessionBus.snapshot
            .onEach { snapshot ->
                _uiState.update { it.copy(session = snapshot) }
            }
            .launchIn(viewModelScope)
    }

    fun refreshPermissions(context: Context) {
        val camGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED

        val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val hasCameraFeature = try {
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) ||
                context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA)
        } catch (_: Throwable) {
            false
        }

        // Jika izin CAMERA dicabut pengguna di Pengaturan saat sesi sedang berjalan, hentikan segera!
        if (!camGranted && _uiState.value.session.isServiceActive) {
            CameraStreamForegroundService.stop(context)
            RemoteStreamSessionBus.reportPermissionRevoked(
                "Izin CAMERA dicabut pengguna. Sesi kamera jarak jauh langsung dihentikan.",
            )
        }

        _uiState.update {
            it.copy(
                cameraPermissionGranted = camGranted,
                hasHardwareCamera = hasCameraFeature,
                notificationPermissionGranted = notifGranted,
            )
        }
    }

    fun openRationaleDialog() {
        _uiState.update { it.copy(showRationaleDialog = true) }
    }

    fun dismissRationaleDialog() {
        _uiState.update { it.copy(showRationaleDialog = false) }
    }

    fun onPermissionResult(context: Context, results: Map<String, Boolean>) {
        val cam = results[Manifest.permission.CAMERA] ?: _uiState.value.cameraPermissionGranted
        val notif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            results[Manifest.permission.POST_NOTIFICATIONS] ?: _uiState.value.notificationPermissionGranted
        } else {
            true
        }

        if (!cam && _uiState.value.session.isServiceActive) {
            CameraStreamForegroundService.stop(context)
        }

        _uiState.update {
            it.copy(
                cameraPermissionGranted = cam,
                notificationPermissionGranted = notif,
                permissionDeniedOnce = !cam,
                showRationaleDialog = false,
            )
        }
    }

    fun updateEndpointUrl(url: String) {
        _uiState.update { it.copy(endpointUrl = url, validationError = null) }
    }

    fun updateSessionId(sessionId: String) {
        _uiState.update { it.copy(sessionId = sessionId, validationError = null) }
    }

    fun updateBearerToken(token: String) {
        _uiState.update { it.copy(bearerToken = token, validationError = null) }
    }

    fun setUserConsent(checked: Boolean) {
        _uiState.update { it.copy(userConsentChecked = checked, validationError = null) }
    }

    fun startRemoteSession(context: Context) {
        val state = _uiState.value
        if (!state.hasHardwareCamera) {
            _uiState.update {
                it.copy(validationError = "Perangkat ini tidak memiliki modul kamera hardware yang tersedia.")
            }
            return
        }
        if (!state.cameraPermissionGranted) {
            _uiState.update {
                it.copy(
                    showRationaleDialog = true,
                    validationError = "Izin CAMERA wajib diberikan sebelum memulai sesi jarak jauh.",
                )
            }
            return
        }
        if (!state.userConsentChecked) {
            _uiState.update {
                it.copy(validationError = "Centang persetujuan akses kamera transparan terlebih dahulu.")
            }
            return
        }

        val config = StreamSessionConfig(
            endpointUrl = state.endpointUrl,
            sessionId = state.sessionId,
            bearerToken = state.bearerToken,
            webControlLockEnabled = true,
        )

        val validation = RemoteStreamSessionBus.preparePendingSession(config)
        validation.onFailure { error ->
            _uiState.update { it.copy(validationError = error.message) }
            return
        }

        _uiState.update { it.copy(validationError = null) }
        CameraStreamForegroundService.start(context)
    }

    fun toggleMutePause(context: Context) {
        val state = _uiState.value
        if (!state.session.isServiceActive) return
        if (state.isLocalControlsLocked) {
            _uiState.update {
                it.copy(
                    validationError = "Kontrol Mute/Unmute dikunci selama Mode Inspeksi Web aktif. Gunakan Dashboard Web.",
                )
            }
            return
        }
        CameraStreamForegroundService.togglePause(context)
    }

    fun confirmEmergencyHoldStop(context: Context) {
        stopRemoteSession(
            context = context,
            reason = "Sesi dihentikan melalui pengaman darurat lokal (tahan 3 detik). Kontrol UI lokal dibuka kembali.",
        )
    }

    fun stopRemoteSession(
        context: Context,
        reason: String? = null,
    ) {
        CameraStreamForegroundService.stop(context, reason)
        _uiState.update { it.copy(validationError = null) }
    }

    companion object {
        fun requiredRemotePermissions(): Array<String> =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                arrayOf(
                    Manifest.permission.CAMERA,
                    Manifest.permission.POST_NOTIFICATIONS,
                )
            } else {
                arrayOf(Manifest.permission.CAMERA)
            }
    }
}
