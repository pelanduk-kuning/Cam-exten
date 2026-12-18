package com.example.universalcameraextensions

import android.content.Context
import android.util.Log
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.Preview
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider

/**
 * Representasi mode CameraX Extensions standar AndroidX yang bebas ketergantungan vendor.
 * Menggantikan konstanta integer mentah pada AdvancedExtenderImplStub & PreviewExtenderImplStub.
 */
enum class UniversalExtensionMode(
    val extensionMode: Int,
    val label: String,
    val shortCode: String,
    val description: String,
) {
    STANDARD(
        extensionMode = ExtensionMode.NONE,
        label = "Standard",
        shortCode = "STD",
        description = "Pipeline CameraX standar tanpa ekstensi vendor (100% kompatibel lintas merek).",
    ),
    AUTO(
        extensionMode = ExtensionMode.AUTO,
        label = "Auto",
        shortCode = "AUTO",
        description = "Memilih ekstensi optimal otomatis sesuai pencahayaan bila didukung perangkat.",
    ),
    BOKEH(
        extensionMode = ExtensionMode.BOKEH,
        label = "Bokeh",
        shortCode = "BKH",
        description = "Efek kedalaman bidang (portrait blur) menggunakan CameraX Extensions.",
    ),
    HDR(
        extensionMode = ExtensionMode.HDR,
        label = "HDR",
        shortCode = "HDR",
        description = "Rentang dinamis tinggi untuk kontras cahaya terang dan bayangan.",
    ),
    NIGHT(
        extensionMode = ExtensionMode.NIGHT,
        label = "Night",
        shortCode = "NGT",
        description = "Peningkatan foto minim cahaya berbasis multi-frame CameraX.",
    ),
    FACE_RETOUCH(
        extensionMode = ExtensionMode.FACE_RETOUCH,
        label = "Retouch",
        shortCode = "FCR",
        description = "Penghalusan potret wajah melalui implementasi ekstensi perangkat.",
    ),
}

data class ExtensionModeStatus(
    val mode: UniversalExtensionMode,
    val isSupported: Boolean,
    val fallbackActive: Boolean,
    val summary: String,
)

/**
 * Callback bersih pengganti IRequestCallbackStubImpl.java.
 * Tidak lagi mengimpor interface privat UnitRequestProcessorImpl milik OPlus.
 */
interface UniversalSessionCallback {
    fun onSessionReady(mode: UniversalExtensionMode, usingFallback: Boolean)
    fun onCaptureSuccess(savedLocation: String)
    fun onSessionError(message: String, cause: Throwable? = null)
}

/**
 * Adapter pratinjau pengganti PreviewExtenderImplStub.java (bebas ImageWriter manual & AIDL privat).
 */
object UniversalPreviewAdapter {
    fun buildPreview(): Preview = Preview.Builder().build()
}

/**
 * Adapter pengambilan gambar pengganti ImageCaptureExtenderImplStub.java.
 * Menggunakan pipeline CameraX ImageCapture standar menggantikan penyalinan plane YUV manual.
 */
object UniversalImageCaptureAdapter {
    fun buildImageCapture(captureMode: Int = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY): ImageCapture =
        ImageCapture.Builder()
            .setCaptureMode(captureMode)
            .build()
}

/**
 * Pengganti terpadu untuk AdvancedExtenderImplStub, SessionProcessorStubImpl,
 * dan UnitRequestProcessorImplAdapter menggunakan API publik Jetpack CameraX Extensions.
 *
 * Jika perangkat (mis. non-OPlus atau emulator) tidak mendukung mode ekstensi tertentu,
 * controller otomatis melakukan fallback aman ke CameraSelector standar tanpa crash.
 */
class UniversalExtensionController {

    companion object {
        private const val TAG = "UniversalExtController"
    }

    data class ResolvedSelector(
        val cameraSelector: CameraSelector,
        val requestedMode: UniversalExtensionMode,
        val activeMode: UniversalExtensionMode,
        val usedFallback: Boolean,
        val statusMessage: String,
    )

    fun probeSupportedModes(
        extensionsManager: ExtensionsManager?,
        baseSelector: CameraSelector,
    ): List<ExtensionModeStatus> {
        return UniversalExtensionMode.entries.map { mode ->
            if (mode == UniversalExtensionMode.STANDARD) {
                ExtensionModeStatus(
                    mode = mode,
                    isSupported = true,
                    fallbackActive = false,
                    summary = "Selalu tersedia di semua perangkat CameraX",
                )
            } else if (extensionsManager == null) {
                ExtensionModeStatus(
                    mode = mode,
                    isSupported = false,
                    fallbackActive = true,
                    summary = "ExtensionsManager belum tersedia; fallback ke Standard",
                )
            } else {
                val supported = try {
                    extensionsManager.isExtensionAvailable(baseSelector, mode.extensionMode)
                } catch (e: Throwable) {
                    Log.w(TAG, "Gagal mengecek mode ${mode.label}: ${e.message}")
                    false
                }
                ExtensionModeStatus(
                    mode = mode,
                    isSupported = supported,
                    fallbackActive = !supported,
                    summary = if (supported) {
                        "Didukung oleh implementasi CameraX perangkat"
                    } else {
                        "Tidak tersedia di perangkat ini; aman fallback ke Standard"
                    },
                )
            }
        }
    }

    fun resolveCameraSelectorSafely(
        extensionsManager: ExtensionsManager?,
        baseSelector: CameraSelector,
        requestedMode: UniversalExtensionMode,
    ): ResolvedSelector {
        if (requestedMode == UniversalExtensionMode.STANDARD || extensionsManager == null) {
            return ResolvedSelector(
                cameraSelector = baseSelector,
                requestedMode = requestedMode,
                activeMode = UniversalExtensionMode.STANDARD,
                usedFallback = requestedMode != UniversalExtensionMode.STANDARD,
                statusMessage = if (requestedMode == UniversalExtensionMode.STANDARD) {
                    "Mode Standard aktif (CameraX inti)."
                } else {
                    "ExtensionsManager tidak tersedia; fallback otomatis ke Standard."
                },
            )
        }

        return try {
            if (extensionsManager.isExtensionAvailable(baseSelector, requestedMode.extensionMode)) {
                val extSelector = extensionsManager.getExtensionEnabledCameraSelector(
                    baseSelector,
                    requestedMode.extensionMode,
                )
                ResolvedSelector(
                    cameraSelector = extSelector,
                    requestedMode = requestedMode,
                    activeMode = requestedMode,
                    usedFallback = false,
                    statusMessage = "Mode ${requestedMode.label} aktif melalui CameraX Extensions.",
                )
            } else {
                ResolvedSelector(
                    cameraSelector = baseSelector,
                    requestedMode = requestedMode,
                    activeMode = UniversalExtensionMode.STANDARD,
                    usedFallback = true,
                    statusMessage = "Mode ${requestedMode.label} tidak didukung perangkat; fallback aman ke Standard.",
                )
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Fallback dari ${requestedMode.label} ke Standard karena: ${e.message}")
            ResolvedSelector(
                cameraSelector = baseSelector,
                requestedMode = requestedMode,
                activeMode = UniversalExtensionMode.STANDARD,
                usedFallback = true,
                statusMessage = "Terjadi kendala ekstensi (${e.javaClass.simpleName}); fallback aman ke Standard.",
            )
        }
    }

    fun getExtensionsManagerSafely(
        context: Context,
        cameraProvider: ProcessCameraProvider,
        onReady: (ExtensionsManager?) -> Unit,
    ) {
        try {
            val future = ExtensionsManager.getInstanceAsync(context, cameraProvider)
            future.addListener(
                {
                    val manager = try {
                        future.get()
                    } catch (e: Throwable) {
                        Log.w(TAG, "ExtensionsManager tidak tersedia: ${e.message}")
                        null
                    }
                    onReady(manager)
                },
                androidx.core.content.ContextCompat.getMainExecutor(context),
            )
        } catch (e: Throwable) {
            Log.w(TAG, "Gagal inisialisasi ExtensionsManager: ${e.message}")
            onReady(null)
        }
    }
}
