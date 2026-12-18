package com.example.universalcameraextensions

enum class AuditSeverity {
    REMOVED_VENDOR,
    SECURITY_HARDENED,
    REFACTORED_CAMERAX,
}

data class DecompiledFileAuditItem(
    val fileName: String,
    val originalRole: String,
    val vendorCoupling: String,
    val cleanReplacement: String,
    val severity: AuditSeverity,
)

/**
 * Katalog audit lengkap dari 10 berkas hasil decompile camera extension service.zip
 * untuk ditampilkan langsung pada tab Audit di dalam aplikasi.
 */
object DecompileAuditCatalog {
    val items: List<DecompiledFileAuditItem> = listOf(
        DecompiledFileAuditItem(
            fileName = "AndroidManifest.xml",
            originalRole = "Deklarasi izin, provider, library, dan komponen ExtensionsService.",
            vendorCoupling = "Izin MediaTek (ACCESS_APU_SYS), OPlus (OPLUS_COMPONENT_SAFE), provider com.oplus.statistics.provider, queries com.oplus.romupdate, SDK com.oplus.camera.unit.sdk, AppCode, usesNonSdkApi.",
            cleanReplacement = "Dibersihkan total; diganti izin standar CAMERA, READ_MEDIA_IMAGES, READ_EXTERNAL_STORAGE (maxSdk 32), hardware/library required=false, custom signature permission, dan service exported=false.",
            severity = AuditSeverity.SECURITY_HARDENED,
        ),
        DecompiledFileAuditItem(
            fileName = "ExtensionsService.java",
            originalRole = "Service binder utama yang mengekspose aksi VENDOR_ACTION untuk ekstensi kamera.",
            vendorCoupling = "Berpotensi diakses tanpa verifikasi pemanggil atau mengembalikan binder stub OPlus yang gagal di perangkat merek lain.",
            cleanReplacement = "ExtensionsService.kt dengan isCallerAuthorized() (Binder.getCallingUid() + checkCallingPermission()), proteksi exported=false, dan binder diagnostik universal.",
            severity = AuditSeverity.SECURITY_HARDENED,
        ),
        DecompiledFileAuditItem(
            fileName = "VendorUtil.java",
            originalRole = "Mengambil vendorId dari metadata internal CameraCharacteristics.",
            vendorCoupling = "Memanggil API tersembunyi (@hide) getNativeMetadata().getAllVendorKeys() dan Key.getVendorId() yang gagal compile di SDK publik serta rentan crash lintas OEM.",
            cleanReplacement = "SafeVendorBridge.kt menggunakan API publik Camera2 (CameraManager, CameraCharacteristics) + queryOptionalProviderSafely() berpelindung try-catch.",
            severity = AuditSeverity.REMOVED_VENDOR,
        ),
        DecompiledFileAuditItem(
            fileName = "AdvancedExtenderImplStub.java",
            originalRole = "Jembatan AIDL IAdvancedExtenderImpl ke delegasi ekstensi kamera tingkat lanjut.",
            vendorCoupling = "Tergantung penuh pada com.oplus.ocs.camera.extensions.ExtensionClient, UnitAdvancedExtenderImpl, CameraMetadataNative, dan stub internal androidx.camera.extensions.impl.service.",
            cleanReplacement = "UniversalExtensionController.kt memakai ExtensionsManager publik AndroidX CameraX dengan deteksi ketersediaan per mode dan fallback otomatis ke Standard.",
            severity = AuditSeverity.REFACTORED_CAMERAX,
        ),
        DecompiledFileAuditItem(
            fileName = "SessionProcessorStubImpl.java",
            originalRole = "Mengelola inisialisasi sesi kamera, output surface, parameter, dan trigger capture.",
            vendorCoupling = "Terikat erat ke UnitSessionProcessorImpl, UnitCamera2SessionConfigImpl, UnitOutputSurfaceImpl milik OPlus serta CameraMetadataNative.",
            cleanReplacement = "Disatukan ke pipeline sesi CameraX (ProcessCameraProvider + ExtensionsManager) agar kompatibel di semua merek Android.",
            severity = AuditSeverity.REFACTORED_CAMERAX,
        ),
        DecompiledFileAuditItem(
            fileName = "PreviewExtenderImplStub.java",
            originalRole = "Implementasi stub pratinjau yang mengubah CONTROL_AWB_MODE setiap 90 frame dan meneruskan ImageWriter.",
            vendorCoupling = "Mengimplementasikan AIDL internal IPreviewExtenderImpl.Stub dan CameraMetadataWrapper yang hanya ada di sistem OEM.",
            cleanReplacement = "UniversalPreviewAdapter.kt membangun CameraX Preview standar secara bersih tanpa manipulasi ImageWriter manual.",
            severity = AuditSeverity.REFACTORED_CAMERAX,
        ),
        DecompiledFileAuditItem(
            fileName = "ImageCaptureExtenderImplStub.java",
            originalRole = "Implementasi stub tangkapan foto dengan salinan buffer YUV manual via ImageWriter.",
            vendorCoupling = "Mengimplementasikan IImageCaptureExtenderImpl.Stub internal dan menyalin buffer YUV 3-plane secara raw yang rawan error stride antar chipset.",
            cleanReplacement = "UniversalImageCaptureAdapter.kt menggunakan CameraX ImageCapture + MediaStore standar untuk penyimpanan foto yang andal.",
            severity = AuditSeverity.REFACTORED_CAMERAX,
        ),
        DecompiledFileAuditItem(
            fileName = "UnitRequestProcessorImplAdapter.java",
            originalRole = "Mengadaptasi request capture tunggal/burst antara OPlus UnitRequestProcessorImpl dan AIDL IRequestProcessorImpl.",
            vendorCoupling = "100% adapter proprietary OPlus (UnitImageProcessorImpl, UnitImageReferenceImpl, CameraMetadataWrapper).",
            cleanReplacement = "Dihapus dan digantikan langsung oleh request lifecycle bawaan CameraX yang aman di semua HAL Camera2.",
            severity = AuditSeverity.REMOVED_VENDOR,
        ),
        DecompiledFileAuditItem(
            fileName = "IRequestCallbackStubImpl.java",
            originalRole = "Meneruskan callback capture AIDL ke UnitRequestProcessorImpl.Callback milik OPlus.",
            vendorCoupling = "Bergantung pada IRequestCallback.Stub internal dan callback interface proprietary OPlus.",
            cleanReplacement = "UniversalSessionCallback di UniversalExtensionAdapters.kt dengan event standar siap-pakai di Kotlin.",
            severity = AuditSeverity.REMOVED_VENDOR,
        ),
        DecompiledFileAuditItem(
            fileName = "R.java",
            originalRole = "Kelas indeks resource hasil decompile JADX (app_name = 0x7f010000).",
            vendorCoupling = "File hasil generasi kompilasi lama yang menyebabkan konflik resource ID jika dimasukkan manual ke source tree.",
            cleanReplacement = "Dihapus dari source; Gradle/AAPT2 menghasilkan kelas R secara otomatis dari res/values/strings.xml.",
            severity = AuditSeverity.REMOVED_VENDOR,
        ),
    )
}
