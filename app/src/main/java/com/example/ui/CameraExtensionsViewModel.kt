package com.example.ui

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.IBinder
import androidx.camera.core.CameraSelector
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.universalcameraextensions.AuditSeverity
import com.example.universalcameraextensions.DecompileAuditCatalog
import com.example.universalcameraextensions.DecompiledFileAuditItem
import com.example.universalcameraextensions.ExtensionModeStatus
import com.example.universalcameraextensions.ExtensionsService
import com.example.universalcameraextensions.SafeVendorBridge
import com.example.universalcameraextensions.UniversalExtensionMode
import com.example.universalcameraextensions.localcamera.LocalCameraAutoIntegrator
import com.example.universalcameraextensions.localcamera.LocalCameraEventType
import com.example.universalcameraextensions.localcamera.LocalCameraIntegrationHub
import com.example.universalcameraextensions.localcamera.LocalCameraInvocationEvent
import com.example.universalcameraextensions.localcamera.LocalIntegrationSyncStatus
import com.example.universalcameraextensions.remote.RemoteStreamSessionBus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class AppTab {
    CAMERA,
    MAP,
    REMOTE,
    SERVICE,
    AUDIT,
}

data class PermissionSnapshot(
    val cameraGranted: Boolean = false,
    val mediaGranted: Boolean = false,
    val mediaPermissionName: String = requiredMediaPermission(),
) {
    val allRequiredGranted: Boolean get() = cameraGranted && mediaGranted

    companion object {
        fun requiredMediaPermission(): String =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Manifest.permission.READ_MEDIA_IMAGES
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }

        fun requiredPermissions(): Array<String> = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE -> arrayOf(
                Manifest.permission.CAMERA,
                Manifest.permission.READ_MEDIA_IMAGES,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            )
            else -> arrayOf(
                Manifest.permission.CAMERA,
                requiredMediaPermission(),
            )
        }

        fun hasMediaAccess(context: Context): Boolean {
            val fullGranted = ContextCompat.checkSelfPermission(
                context,
                requiredMediaPermission(),
            ) == PackageManager.PERMISSION_GRANTED
            if (fullGranted) return true
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                return ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
                ) == PackageManager.PERMISSION_GRANTED
            }
            return false
        }
    }
}

data class DiagnosticLogEntry(
    val timestamp: String,
    val tag: String,
    val message: String,
    val isWarning: Boolean = false,
)

data class CamExtUiState(
    val activeTab: AppTab = AppTab.CAMERA,
    val permissions: PermissionSnapshot = PermissionSnapshot(),
    val hasHardwareCamera: Boolean = true,
    val isLocalCameraPaused: Boolean = false,
    val lensFacing: Int = CameraSelector.LENS_FACING_BACK,
    val requestedMode: UniversalExtensionMode = UniversalExtensionMode.STANDARD,
    val activeMode: UniversalExtensionMode = UniversalExtensionMode.STANDARD,
    val extensionFallbackActive: Boolean = false,
    val cameraStatusBanner: String = "Menyiapkan CameraX universal...",
    val autoIntegrationStatus: LocalIntegrationSyncStatus = LocalIntegrationSyncStatus.Idle,
    val modeStatuses: List<ExtensionModeStatus> = UniversalExtensionMode.entries.map {
        ExtensionModeStatus(
            mode = it,
            isSupported = it == UniversalExtensionMode.STANDARD,
            fallbackActive = it != UniversalExtensionMode.STANDARD,
            summary = if (it == UniversalExtensionMode.STANDARD) "Mode inti CameraX" else "Menunggu probe kamera...",
        )
    },
    val lastCapturedInfo: String? = null,
    val isCapturing: Boolean = false,
    val isServiceBound: Boolean = false,
    val authReport: ExtensionsService.AuthorizationReport? = null,
    val compatibilityReport: SafeVendorBridge.CompatibilityReport? = null,
    val diagnosticLogs: List<DiagnosticLogEntry> = emptyList(),
    val selectedAuditFilter: AuditSeverity? = null,
    val auditItems: List<DecompiledFileAuditItem> = DecompileAuditCatalog.items,
    val isWebInspectionLocked: Boolean = false,
    val webInspectionSessionId: String = "",
    val webInspectionMuted: Boolean = false,
    val webInspectionNotice: String? = null,
)

class CameraExtensionsViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(CamExtUiState())
    val uiState: StateFlow<CamExtUiState> = _uiState.asStateFlow()

    private val autoIntegrator = LocalCameraAutoIntegrator()
    private var syncJob: Job? = null
    private var boundBinder: ExtensionsService.ExtensionsBinder? = null
    private var boundAppContext: Context? = null

    init {
        RemoteStreamSessionBus.snapshot
            .onEach { remote ->
                val wasLocked = _uiState.value.isWebInspectionLocked
                val nowLocked = remote.isServiceActive && remote.webControlledLockActive
                _uiState.update { state ->
                    state.copy(
                        isWebInspectionLocked = nowLocked,
                        webInspectionSessionId = if (nowLocked) remote.sessionId else "",
                        webInspectionMuted = if (nowLocked) remote.isMuted else false,
                        webInspectionNotice = if (nowLocked) remote.statusNotice else null,
                        lensFacing = if (nowLocked) remote.activeLensFacing else state.lensFacing,
                    )
                }
                if (!wasLocked && nowLocked) {
                    appendLog(
                        tag = "WebLock",
                        message = "Mode Inspeksi Web aktif (sesi ${remote.sessionId}). Kontrol kamera lokal dikunci.",
                    )
                } else if (wasLocked && !nowLocked) {
                    appendLog(
                        tag = "WebLock",
                        message = "Sesi Inspeksi Web berakhir. Kontrol kamera lokal dibuka kembali secara otomatis.",
                    )
                }
            }
            .launchIn(viewModelScope)
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? ExtensionsService.ExtensionsBinder
            boundBinder = binder
            if (binder == null) {
                appendLog("Service", "Binder tidak sesuai tipe ExtensionsBinder.", isWarning = true)
                return
            }
            try {
                val auth = binder.verifyCaller()
                val report = binder.runCompatibilityProbe()
                _uiState.update {
                    it.copy(
                        isServiceBound = true,
                        authReport = auth,
                        compatibilityReport = report,
                    )
                }
                appendLog(
                    tag = "Security",
                    message = "Bind berhasil: UID=${auth.callingUid} terverifikasi (${auth.requiredPermission}).",
                )
                appendLog(
                    tag = "Probe",
                    message = "Perangkat ${report.deviceLabel} (API ${report.androidSdkInt}), kamera terdeteksi: ${report.cameraCapabilities.size}.",
                )
            } catch (se: SecurityException) {
                appendLog("Security", "Bind ditolak oleh isCallerAuthorized(): ${se.message}", isWarning = true)
            } catch (e: Throwable) {
                appendLog("Service", "Gagal menjalankan probe service: ${e.message}", isWarning = true)
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            boundBinder = null
            _uiState.update { it.copy(isServiceBound = false) }
            appendLog("Service", "Koneksi ExtensionsService terputus.", isWarning = true)
        }
    }

    fun selectTab(tab: AppTab) {
        _uiState.update { it.copy(activeTab = tab) }
    }

    fun selectAuditFilter(filter: AuditSeverity?) {
        _uiState.update { it.copy(selectedAuditFilter = filter) }
    }

    fun refreshPermissions(context: Context) {
        val mediaPerm = PermissionSnapshot.requiredMediaPermission()
        val precheck = autoIntegrator.precheckBeforeInvocation(context)
        val mediaGranted = PermissionSnapshot.hasMediaAccess(context)

        _uiState.update {
            it.copy(
                hasHardwareCamera = precheck.hasHardwareCameraFeature,
                permissions = PermissionSnapshot(
                    cameraGranted = precheck.cameraPermissionGranted,
                    mediaGranted = mediaGranted,
                    mediaPermissionName = mediaPerm,
                ),
            )
        }
    }

    fun onPermissionRequestResult(results: Map<String, Boolean>) {
        val mediaPerm = PermissionSnapshot.requiredMediaPermission()
        val cam = results[Manifest.permission.CAMERA] ?: _uiState.value.permissions.cameraGranted
        val fullMedia = results[mediaPerm] == true
        val partialMedia = Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
            results[Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED] == true
        val media = when {
            fullMedia || partialMedia -> true
            results.containsKey(mediaPerm) ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                    results.containsKey(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)) -> false
            else -> _uiState.value.permissions.mediaGranted
        }
        _uiState.update {
            it.copy(
                permissions = PermissionSnapshot(
                    cameraGranted = cam,
                    mediaGranted = media,
                    mediaPermissionName = mediaPerm,
                ),
            )
        }
        appendLog(
            tag = "Permission",
            message = "CAMERA=${if (cam) "GRANTED" else "DENIED"}, MEDIA=${if (media) "GRANTED" else "DENIED"}",
            isWarning = !cam,
        )
    }

    fun toggleLensFacing() {
        if (_uiState.value.isWebInspectionLocked) {
            appendLog(
                tag = "WebLock",
                message = "Ganti lensa lokal diblokir: kamera sedang dikontrol via Dashboard Web.",
                isWarning = true,
            )
            return
        }
        _uiState.update { state ->
            val nextLens = if (state.lensFacing == CameraSelector.LENS_FACING_BACK) {
                CameraSelector.LENS_FACING_FRONT
            } else {
                CameraSelector.LENS_FACING_BACK
            }
            state.copy(lensFacing = nextLens)
        }
        appendLog(
            tag = "CameraX",
            message = "Beralih lensa ke ${if (_uiState.value.lensFacing == CameraSelector.LENS_FACING_BACK) "Belakang" else "Depan"}.",
        )
    }

    fun selectExtensionMode(mode: UniversalExtensionMode) {
        if (_uiState.value.isWebInspectionLocked) {
            appendLog(
                tag = "WebLock",
                message = "Perubahan mode ekstensi lokal diblokir selama Mode Inspeksi Web aktif.",
                isWarning = true,
            )
            return
        }
        _uiState.update { it.copy(requestedMode = mode) }
        appendLog("CameraX", "Meminta mode ekstensi: ${mode.label} (${mode.shortCode}).")
    }

    /**
     * Hook otomatis ketika kamera lokal dipanggil (pratinjau CameraX, Kamera Bawaan, atau Intent Bridge).
     * Mengecek izin CAMERA & ketersediaan kamera hardware terlebih dahulu, memperbarui StateFlow,
     * mencatat log diagnostik, lalu menyinkronkan status secara asinkron dengan timeout & fallback lokal.
     */
    fun onLocalCameraInvoked(
        context: Context,
        sourceTag: String,
    ): Boolean {
        if (_uiState.value.isWebInspectionLocked) {
            appendLog(
                tag = "WebLock",
                message = "Pemanggilan kamera lokal ($sourceTag) diblokir selama Mode Inspeksi Web aktif.",
                isWarning = true,
            )
            return false
        }
        val precheck = autoIntegrator.precheckBeforeInvocation(context)
        if (!precheck.canInvokeCamera) {
            _uiState.update {
                it.copy(
                    hasHardwareCamera = precheck.hasHardwareCameraFeature,
                    cameraStatusBanner = precheck.reason,
                    autoIntegrationStatus = LocalIntegrationSyncStatus.GuardBlocked(
                        message = precheck.reason,
                        timestamp = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date()),
                    ),
                )
            }
            appendLog("AutoIntegrate", precheck.reason, isWarning = true)
            return false
        }

        val state = _uiState.value
        val lensLabel = if (state.lensFacing == CameraSelector.LENS_FACING_BACK) "REAR" else "FRONT"
        dispatchAutoIntegrationAsync(
            context = context,
            event = LocalCameraInvocationEvent(
                eventType = LocalCameraEventType.INVOKED,
                lensLabel = lensLabel,
                modeCode = state.requestedMode.shortCode,
                usedFallback = state.extensionFallbackActive,
                sourceTag = sourceTag,
            ),
        )
        return true
    }

    /**
     * Hook otomatis saat CameraX selesai mengikat (bindToLifecycle) ke sensor kamera lokal.
     */
    fun onCameraBound(
        context: Context,
        activeMode: UniversalExtensionMode,
        usedFallback: Boolean,
        statusBanner: String,
        statuses: List<ExtensionModeStatus>,
    ) {
        updateCameraBindingResult(activeMode, usedFallback, statusBanner, statuses)
        val lensLabel = if (_uiState.value.lensFacing == CameraSelector.LENS_FACING_BACK) "REAR" else "FRONT"
        dispatchAutoIntegrationAsync(
            context = context,
            event = LocalCameraInvocationEvent(
                eventType = LocalCameraEventType.BOUND,
                lensLabel = lensLabel,
                modeCode = activeMode.shortCode,
                usedFallback = usedFallback,
                sourceTag = "CameraX.bindToLifecycle",
            ),
        )
    }

    fun onLocalCameraUnavailable(
        context: Context,
        reason: String,
    ) {
        _uiState.update {
            it.copy(
                cameraStatusBanner = reason,
                extensionFallbackActive = true,
            )
        }
        val lensLabel = if (_uiState.value.lensFacing == CameraSelector.LENS_FACING_BACK) "REAR" else "FRONT"
        dispatchAutoIntegrationAsync(
            context = context,
            event = LocalCameraInvocationEvent(
                eventType = LocalCameraEventType.UNAVAILABLE,
                lensLabel = lensLabel,
                modeCode = _uiState.value.requestedMode.shortCode,
                usedFallback = true,
                sourceTag = reason.take(40),
            ),
        )
    }

    /**
     * Kontrol eksplisit Jeda/Hentikan (Pause/Mute) kamera lokal:
     * segera melepas binding ProcessCameraProvider dan mengirim status RELEASED secara aman.
     */
    fun toggleLocalCameraPaused(context: Context) {
        if (_uiState.value.isWebInspectionLocked) {
            appendLog(
                tag = "WebLock",
                message = "Jeda/Lanjutkan kamera lokal diblokir: dikontrol via Dashboard Web.",
                isWarning = true,
            )
            return
        }
        val nextPaused = !_uiState.value.isLocalCameraPaused
        _uiState.update {
            it.copy(
                isLocalCameraPaused = nextPaused,
                cameraStatusBanner = if (nextPaused) {
                    "Kamera lokal dijeda (Mute/Stop) — sensor kamera dilepas."
                } else {
                    "Mengaktifkan kembali pratinjau CameraX universal..."
                },
            )
        }
        val lensLabel = if (_uiState.value.lensFacing == CameraSelector.LENS_FACING_BACK) "REAR" else "FRONT"
        if (nextPaused) {
            appendLog("CameraX", "Kamera lokal dijeda/dilepas oleh pengguna.", isWarning = false)
            dispatchAutoIntegrationAsync(
                context = context,
                event = LocalCameraInvocationEvent(
                    eventType = LocalCameraEventType.RELEASED,
                    lensLabel = lensLabel,
                    modeCode = _uiState.value.activeMode.shortCode,
                    usedFallback = _uiState.value.extensionFallbackActive,
                    sourceTag = "UserPauseStop",
                ),
            )
        } else {
            appendLog("CameraX", "Pengguna melanjutkan kamera lokal.")
        }
    }

    fun updateCameraBindingResult(
        activeMode: UniversalExtensionMode,
        usedFallback: Boolean,
        statusBanner: String,
        statuses: List<ExtensionModeStatus>,
    ) {
        _uiState.update {
            it.copy(
                activeMode = activeMode,
                extensionFallbackActive = usedFallback,
                cameraStatusBanner = statusBanner,
                modeStatuses = statuses,
            )
        }
        appendLog(
            tag = "CameraX",
            message = statusBanner,
            isWarning = usedFallback,
        )
    }

    private fun dispatchAutoIntegrationAsync(
        context: Context,
        event: LocalCameraInvocationEvent,
    ) {
        val appContext = context.applicationContext
        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    autoIntegrationStatus = LocalIntegrationSyncStatus.Syncing(
                        "Menjalankan integrasi otomatis (${event.eventType.label})...",
                    ),
                )
            }
            val result = autoIntegrator.dispatchIntegrationEvent(
                context = appContext,
                event = event,
                autoSyncEnabled = LocalCameraIntegrationHub.autoSyncEnabled.value,
            )
            _uiState.update { it.copy(autoIntegrationStatus = result) }
            val (msg, warn) = when (result) {
                is LocalIntegrationSyncStatus.SyncedRemote -> result.message to false
                is LocalIntegrationSyncStatus.LocalFallback -> result.message to false
                is LocalIntegrationSyncStatus.GuardBlocked -> result.message to true
                is LocalIntegrationSyncStatus.Syncing -> result.message to false
                LocalIntegrationSyncStatus.Idle -> "Integrasi siaga" to false
            }
            appendLog("AutoIntegrate", msg, isWarning = warn)
        }
    }

    fun setCapturing(capturing: Boolean) {
        _uiState.update { it.copy(isCapturing = capturing) }
    }

    fun onPhotoCaptured(info: String, isError: Boolean = false) {
        _uiState.update {
            it.copy(
                isCapturing = false,
                lastCapturedInfo = info,
            )
        }
        appendLog("Capture", info, isWarning = isError)
    }

    fun bindExtensionsService(context: Context) {
        val appContext = context.applicationContext
        if (_uiState.value.isServiceBound && boundBinder != null) {
            runSafeCompatibilityProbe(appContext)
            return
        }
        boundAppContext = appContext
        try {
            val intent = Intent(appContext, ExtensionsService::class.java)
            val ok = appContext.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
            if (!ok) {
                appendLog("Service", "bindService() mengembalikan false.", isWarning = true)
            }
        } catch (e: Throwable) {
            appendLog("Service", "Gagal bind ExtensionsService: ${e.message}", isWarning = true)
        }
    }

    fun unbindExtensionsService() {
        val ctx = boundAppContext
        if (ctx != null && _uiState.value.isServiceBound) {
            try {
                ctx.unbindService(serviceConnection)
            } catch (_: Throwable) {
            }
        }
        boundBinder = null
        _uiState.update { it.copy(isServiceBound = false) }
        appendLog("Service", "ExtensionsService di-unbind secara bersih.")
    }

    fun runSafeCompatibilityProbe(context: Context) {
        val report = try {
            boundBinder?.runCompatibilityProbe()
                ?: SafeVendorBridge.buildCompatibilityReport(context.applicationContext)
        } catch (e: Throwable) {
            appendLog("Probe", "Probe gagal: ${e.message}", isWarning = true)
            return
        }
        _uiState.update { it.copy(compatibilityReport = report) }
        appendLog(
            tag = "Probe",
            message = "Probe selesai: ${report.providerProbes.count { it.fallbackApplied }}/${report.providerProbes.size} provider OEM fallback aman, ${report.oemVendorServicesFound.size} service VENDOR_ACTION ditemukan.",
        )
    }

    fun appendLog(tag: String, message: String, isWarning: Boolean = false) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val entry = DiagnosticLogEntry(time, tag, message, isWarning)
        _uiState.update { state ->
            state.copy(diagnosticLogs = (listOf(entry) + state.diagnosticLogs).take(40))
        }
    }

    override fun onCleared() {
        unbindExtensionsService()
        super.onCleared()
    }
}
