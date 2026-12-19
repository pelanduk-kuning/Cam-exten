package com.example.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.config.AppEnvironmentConfig
import com.example.config.AppEnvironmentValidator
import com.example.config.ResolvedAppConfig
import com.example.config.RuntimeEnvironment
import com.example.universalcameraextensions.remote.CameraStreamForegroundService
import com.example.universalcameraextensions.remote.EphemeralSessionManager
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
    val environment: RuntimeEnvironment = AppEnvironmentConfig.currentBuildEnvironment,
    val projectEnvId: String = AppEnvironmentConfig.currentBuildProjectEnvId,
    val cameraPermissionGranted: Boolean = false,
    val hasHardwareCamera: Boolean = true,
    val notificationPermissionGranted: Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU,
    val permissionDeniedOnce: Boolean = false,
    val showRationaleDialog: Boolean = false,
    val endpointUrl: String = AppEnvironmentConfig.currentBuildDefaultWssEndpoint,
    val webDashboardUrl: String = AppEnvironmentConfig.currentBuildDefaultWebDashboardUrl,
    val isEndpointOverriddenLocally: Boolean = false,
    val sessionId: String = "",
    val bearerToken: String = "",
    val userConsentChecked: Boolean = false,
    val validationError: String? = null,
    val configFeedback: String? = null,
    val session: RemoteSessionSnapshot = RemoteSessionSnapshot(),
) {
    val isEndpointEncrypted: Boolean
        get() = AppEnvironmentValidator.validateWssEndpoint(endpointUrl, environment).isSuccess

    val isLocalControlsLocked: Boolean
        get() = session.isServiceActive && session.webControlledLockActive

    val canStartSession: Boolean
        get() = cameraPermissionGranted &&
            hasHardwareCamera &&
            userConsentChecked &&
            !session.isServiceActive &&
            isEndpointEncrypted &&
            sessionId.trim().isNotBlank() &&
            bearerToken.trim().length >= 8
}

/**
 * ViewModel reaktif (StateFlow) untuk kontrol transparan kamera akses jarak jauh:
 * - Memisahkan konfigurasi endpoint & identifikasi proyek antar-lingkungan (Debug/Staging vs Release/Prod).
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

    fun loadEnvironmentConfig(context: Context) {
        val resolved = AppEnvironmentConfig.load(context)
        _uiState.update {
            it.copy(
                environment = resolved.environment,
                projectEnvId = resolved.projectEnvId,
                endpointUrl = resolved.wssEndpointUrl,
                webDashboardUrl = resolved.webDashboardUrl,
                isEndpointOverriddenLocally = resolved.isWssOverriddenLocally || resolved.isWebDashboardOverriddenLocally,
            )
        }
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
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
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
        _uiState.update { it.copy(endpointUrl = url.take(260), validationError = null, configFeedback = null) }
    }

    fun updateWebDashboardUrl(url: String) {
        _uiState.update { it.copy(webDashboardUrl = url.take(260), validationError = null, configFeedback = null) }
    }

    fun saveEndpointSettings(context: Context) {
        val state = _uiState.value
        val wssResult = AppEnvironmentConfig.saveWssEndpointOverride(
            context = context,
            rawWssUrl = state.endpointUrl,
            environment = state.environment,
        )
        if (wssResult.isFailure) {
            _uiState.update {
                it.copy(
                    validationError = wssResult.exceptionOrNull()?.message ?: "Endpoint WSS tidak valid.",
                    configFeedback = null,
                )
            }
            return
        }

        val dashResult = AppEnvironmentConfig.saveWebDashboardOverride(
            context = context,
            rawDashboardUrl = state.webDashboardUrl,
            environment = state.environment,
        )
        if (dashResult.isFailure) {
            _uiState.update {
                it.copy(
                    validationError = dashResult.exceptionOrNull()?.message ?: "URL Dashboard Web tidak valid.",
                    configFeedback = null,
                )
            }
            return
        }

        val updated = dashResult.getOrThrow()
        _uiState.update {
            it.copy(
                endpointUrl = updated.wssEndpointUrl,
                webDashboardUrl = updated.webDashboardUrl,
                isEndpointOverriddenLocally = updated.isWssOverriddenLocally || updated.isWebDashboardOverriddenLocally,
                validationError = null,
                configFeedback = "Pengaturan endpoint tersimpan untuk lingkungan ${updated.environment.badgeText} (tanpa secret).",
            )
        }
    }

    fun resetEndpointSettings(context: Context) {
        val reset = AppEnvironmentConfig.resetToBuildDefaults(context, _uiState.value.environment)
        _uiState.update {
            it.copy(
                environment = reset.environment,
                projectEnvId = reset.projectEnvId,
                endpointUrl = reset.wssEndpointUrl,
                webDashboardUrl = reset.webDashboardUrl,
                isEndpointOverriddenLocally = false,
                validationError = null,
                configFeedback = "Konfigurasi dikembalikan ke nilai build ${reset.environment.badgeText}.",
            )
        }
    }

    fun buildWebDashboardSyncJson(context: Context): String {
        val loaded = AppEnvironmentConfig.load(context, _uiState.value.environment)
        val current = ResolvedAppConfig(
            environment = _uiState.value.environment,
            projectEnvId = _uiState.value.projectEnvId,
            wssEndpointUrl = _uiState.value.endpointUrl.trim(),
            backendProxyUrl = loaded.backendProxyUrl,
            webDashboardUrl = _uiState.value.webDashboardUrl.trim(),
        )
        return AppEnvironmentConfig.exportWebDashboardSyncJson(current)
    }

    fun notifyWebSyncJsonCopied() {
        _uiState.update {
            it.copy(
                configFeedback = "JSON sinkronisasi lingkungan ${it.environment.badgeText} (tanpa token/secret) disalin ke clipboard untuk Dashboard Web.",
                validationError = null,
            )
        }
    }

    fun updateSessionId(sessionId: String) {
        _uiState.update { it.copy(sessionId = sessionId.take(64), validationError = null) }
    }

    fun updateBearerToken(token: String) {
        _uiState.update { it.copy(bearerToken = token, validationError = null) }
    }

    /**
     * Membuat kode sesi (Room ID) dan token sesi sementara acak 256-bit di RAM
     * sebagai pengganti login akun Google/Gmail untuk menghubungkan Android <-> Dashboard Web.
     */
    fun generateEphemeralSession() {
        if (_uiState.value.session.isServiceActive) return
        val creds = EphemeralSessionManager.generateSession(prefix = "INSP")
        _uiState.update {
            it.copy(
                sessionId = creds.sessionId,
                bearerToken = creds.sessionToken,
                validationError = null,
                configFeedback = "Kode sesi (${creds.sessionId}) & token acak 256-bit dibuat di RAM. Bagikan ke operator Dashboard Web hanya untuk sesi ini.",
            )
        }
    }

    fun buildEphemeralPairingJson(): Result<String> {
        val state = _uiState.value
        val validated = EphemeralSessionManager.validateCredentials(
            sessionId = state.sessionId,
            sessionToken = state.bearerToken,
        ).getOrElse { return Result.failure(it) }

        return Result.success(
            validated.toPairingJson(
                environment = state.environment.wireName,
                projectEnvId = state.projectEnvId,
                wssEndpoint = state.endpointUrl.trim(),
            ),
        )
    }

    fun notifyEphemeralPairingCopied() {
        _uiState.update {
            it.copy(
                configFeedback = "Kode sesi & token sementara (${it.sessionId}) disalin untuk pairing ke Dashboard Web. Token tidak disimpan ke disk.",
                validationError = null,
            )
        }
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
            environment = state.environment,
            projectEnvId = state.projectEnvId,
            webControlLockEnabled = true,
        )

        val validation = RemoteStreamSessionBus.preparePendingSession(config)
        validation.onFailure { error ->
            _uiState.update { it.copy(validationError = error.message) }
            return
        }

        _uiState.update { it.copy(validationError = null, configFeedback = null) }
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
