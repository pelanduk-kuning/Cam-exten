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
import com.example.universalcameraextensions.AuditSeverity
import com.example.universalcameraextensions.DecompileAuditCatalog
import com.example.universalcameraextensions.DecompiledFileAuditItem
import com.example.universalcameraextensions.ExtensionModeStatus
import com.example.universalcameraextensions.ExtensionsService
import com.example.universalcameraextensions.SafeVendorBridge
import com.example.universalcameraextensions.UniversalExtensionMode
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class AppTab {
    CAMERA,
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

        fun requiredPermissions(): Array<String> = arrayOf(
            Manifest.permission.CAMERA,
            requiredMediaPermission(),
        )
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
    val lensFacing: Int = CameraSelector.LENS_FACING_BACK,
    val requestedMode: UniversalExtensionMode = UniversalExtensionMode.STANDARD,
    val activeMode: UniversalExtensionMode = UniversalExtensionMode.STANDARD,
    val extensionFallbackActive: Boolean = false,
    val cameraStatusBanner: String = "Menyiapkan CameraX universal...",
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
)

class CameraExtensionsViewModel : ViewModel() {

    private val _uiState = MutableStateFlow(CamExtUiState())
    val uiState: StateFlow<CamExtUiState> = _uiState.asStateFlow()

    private var boundBinder: ExtensionsService.ExtensionsBinder? = null
    private var boundAppContext: Context? = null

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
        val cameraGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED
        val mediaGranted = ContextCompat.checkSelfPermission(
            context,
            mediaPerm,
        ) == PackageManager.PERMISSION_GRANTED

        _uiState.update {
            it.copy(
                permissions = PermissionSnapshot(
                    cameraGranted = cameraGranted,
                    mediaGranted = mediaGranted,
                    mediaPermissionName = mediaPerm,
                ),
            )
        }
    }

    fun onPermissionRequestResult(results: Map<String, Boolean>) {
        val mediaPerm = PermissionSnapshot.requiredMediaPermission()
        val cam = results[Manifest.permission.CAMERA] ?: _uiState.value.permissions.cameraGranted
        val media = results[mediaPerm] ?: _uiState.value.permissions.mediaGranted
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
            message = "CAMERA=${if (cam) "GRANTED" else "DENIED"}, ${mediaPerm.substringAfterLast('.')}=${if (media) "GRANTED" else "DENIED"}",
            isWarning = !cam,
        )
    }

    fun toggleLensFacing() {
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
        _uiState.update { it.copy(requestedMode = mode) }
        appendLog("CameraX", "Meminta mode ekstensi: ${mode.label} (${mode.shortCode}).")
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
