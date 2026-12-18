package com.example.universalcameraextensions

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Build
import android.util.Log

/**
 * Pengganti aman untuk VendorUtil.java dan seluruh akses provider/SDK khusus OEM (OPlus/MediaTek).
 *
 * Prinsip kerja:
 * 1. Tidak menggunakan API tersembunyi (@hide) seperti CameraCharacteristics.getNativeMetadata()
 *    atau CameraMetadataNative.
 * 2. Setiap akses ContentProvider / library / service OEM opsional dicek ketersediaannya lebih
 *    dahulu dan dibungkus try-catch agar selalu fallback secara aman di semua merek HP.
 */
object SafeVendorBridge {

    private const val TAG = "SafeVendorBridge"
    const val VENDOR_EXTENSION_ACTION = "androidx.camera.extensions.action.VENDOR_ACTION"

    sealed interface OptionalFeatureResult<out T> {
        data class Available<T>(val value: T, val source: String) : OptionalFeatureResult<T>
        data class Unavailable<T>(val fallback: T, val reason: String) : OptionalFeatureResult<T>
        data class Blocked<T>(val fallback: T, val reason: String) : OptionalFeatureResult<T>
    }

    data class CameraDeviceCapability(
        val cameraId: String,
        val lensFacingLabel: String,
        val hardwareLevelLabel: String,
        val supportsAutoFocus: Boolean,
        val supportsFlash: Boolean,
        val supportsYuv420: Boolean,
        val maxJpegResolution: String,
    )

    data class ProviderProbeReport(
        val authority: String,
        val statusLabel: String,
        val fallbackApplied: Boolean,
        val detail: String,
    )

    data class CompatibilityReport(
        val deviceLabel: String,
        val androidSdkInt: Int,
        val oemVendorServicesFound: List<String>,
        val hasOemExtensionsLibrary: Boolean,
        val hasLegacyOplusClientClass: Boolean,
        val providerProbes: List<ProviderProbeReport>,
        val cameraCapabilities: List<CameraDeviceCapability>,
    )

    /**
     * Helper universal untuk membaca ContentProvider opsional milik vendor tanpa risiko crash.
     * Jika provider tidak terpasang atau izinnya ditolak, nilai [fallback] langsung dikembalikan.
     */
    fun <T> queryOptionalProviderSafely(
        context: Context,
        authority: String,
        uriPath: String = "",
        projection: Array<String>? = null,
        selection: String? = null,
        selectionArgs: Array<String>? = null,
        fallback: T,
        parser: (Cursor) -> T,
    ): OptionalFeatureResult<T> {
        if (authority.isBlank() || authority.contains("..") || authority.contains("/")) {
            return OptionalFeatureResult.Blocked(
                fallback = fallback,
                reason = "Authority provider tidak valid",
            )
        }

        val pm = context.packageManager
        val providerInfo = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.resolveContentProvider(authority, PackageManager.ComponentInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.resolveContentProvider(authority, 0)
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Gagal mengecek provider $authority: ${e.message}")
            null
        }

        if (providerInfo == null) {
            return OptionalFeatureResult.Unavailable(
                fallback = fallback,
                reason = "Provider '$authority' tidak tersedia di perangkat ini; fallback lokal digunakan.",
            )
        }

        val uri = Uri.Builder()
            .scheme("content")
            .authority(authority)
            .apply {
                if (uriPath.isNotBlank()) {
                    appendEncodedPath(uriPath.trimStart('/'))
                }
            }
            .build()

        return try {
            context.contentResolver.query(uri, projection, selection, selectionArgs, null)?.use { cursor ->
                OptionalFeatureResult.Available(
                    value = parser(cursor),
                    source = authority,
                )
            } ?: OptionalFeatureResult.Unavailable(
                fallback = fallback,
                reason = "Cursor kosong dari '$authority'; fallback lokal digunakan.",
            )
        } catch (se: SecurityException) {
            Log.w(TAG, "Akses provider '$authority' ditolak oleh sistem: ${se.message}")
            OptionalFeatureResult.Blocked(
                fallback = fallback,
                reason = "Akses '$authority' dilindungi izin OEM; fallback lokal aktif.",
            )
        } catch (e: Throwable) {
            Log.w(TAG, "Gagal membaca provider '$authority': ${e.message}")
            OptionalFeatureResult.Unavailable(
                fallback = fallback,
                reason = "Error saat query '$authority' (${e.javaClass.simpleName}); fallback lokal aktif.",
            )
        }
    }

    /**
     * Memeriksa keberadaan kelas opsional (mis. library OEM) secara aman tanpa crash ClassNotFoundError.
     */
    fun isOptionalClassAvailable(className: String): Boolean = try {
        Class.forName(className)
        true
    } catch (_: Throwable) {
        false
    }

    /**
     * Memeriksa apakah perangkat memiliki service VENDOR_ACTION standar AndroidX CameraX Extensions.
     */
    fun probeOemExtensionServices(context: Context): List<String> {
        return try {
            val intent = Intent(VENDOR_EXTENSION_ACTION)
            val pm = context.packageManager
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentServices(intent, PackageManager.ResolveInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentServices(intent, 0)
            }
            resolved.mapNotNull { info ->
                info.serviceInfo?.let { "${it.packageName}/${it.name}" }
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Gagal memindai service VENDOR_ACTION: ${e.message}")
            emptyList()
        }
    }

    /**
     * Mengambil ringkasan kapabilitas Camera2 secara publik & aman (pengganti VendorUtil.getVendorId
     * dan isAfAutoSupported yang sebelumnya menyentuh API internal CameraMetadataNative).
     */
    fun inspectCameraHardwareSafely(context: Context): List<CameraDeviceCapability> {
        val manager = context.getSystemService(CameraManager::class.java) ?: return emptyList()
        return try {
            manager.cameraIdList.mapNotNull { cameraId ->
                try {
                    val chars = manager.getCameraCharacteristics(cameraId)
                    val facing = when (chars.get(CameraCharacteristics.LENS_FACING)) {
                        CameraCharacteristics.LENS_FACING_BACK -> "Belakang"
                        CameraCharacteristics.LENS_FACING_FRONT -> "Depan"
                        CameraCharacteristics.LENS_FACING_EXTERNAL -> "Eksternal"
                        else -> "Tidak diketahui"
                    }
                    val hwLevel = when (chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
                        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
                        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
                        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
                        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LEGACY -> "LEGACY"
                        CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
                        else -> "UNKNOWN"
                    }
                    val afModes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
                    val supportsAfAuto = afModes?.any {
                        it == CameraCharacteristics.CONTROL_AF_MODE_AUTO ||
                            it == CameraCharacteristics.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                    } ?: false
                    val supportsFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                    val configMap = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                    val supportsYuv = configMap?.outputFormats?.contains(ImageFormat.YUV_420_888) == true
                    val maxJpeg = configMap?.getOutputSizes(ImageFormat.JPEG)
                        ?.maxByOrNull { it.width.toLong() * it.height.toLong() }
                        ?.let { "${it.width}×${it.height}" }
                        ?: "N/A"

                    CameraDeviceCapability(
                        cameraId = cameraId,
                        lensFacingLabel = facing,
                        hardwareLevelLabel = hwLevel,
                        supportsAutoFocus = supportsAfAuto,
                        supportsFlash = supportsFlash,
                        supportsYuv420 = supportsYuv,
                        maxJpegResolution = maxJpeg,
                    )
                } catch (e: Throwable) {
                    Log.w(TAG, "Gagal membaca karakteristik kamera $cameraId: ${e.message}")
                    null
                }
            }
        } catch (e: Throwable) {
            Log.w(TAG, "CameraManager tidak dapat diakses: ${e.message}")
            emptyList()
        }
    }

    /**
     * Menjalankan audit kompatibilitas lengkap secara aman pada perangkat saat ini.
     */
    fun buildCompatibilityReport(context: Context): CompatibilityReport {
        val legacyAuthorities = listOf(
            "com.oplus.statistics.provider",
            "com.oplus.romupdate.provider.db",
        )

        val probes = legacyAuthorities.map { authority ->
            when (
                val res = queryOptionalProviderSafely(
                    context = context,
                    authority = authority,
                    fallback = "LOCAL_FALLBACK",
                    parser = { cursor -> "rows=${cursor.count}" },
                )
            ) {
                is OptionalFeatureResult.Available -> ProviderProbeReport(
                    authority = authority,
                    statusLabel = "Tersedia (${res.value})",
                    fallbackApplied = false,
                    detail = "Provider terdeteksi secara opsional.",
                )

                is OptionalFeatureResult.Unavailable -> ProviderProbeReport(
                    authority = authority,
                    statusLabel = "Fallback Aman",
                    fallbackApplied = true,
                    detail = res.reason,
                )

                is OptionalFeatureResult.Blocked -> ProviderProbeReport(
                    authority = authority,
                    statusLabel = "Diblokir / Fallback Aman",
                    fallbackApplied = true,
                    detail = res.reason,
                )
            }
        }

        return CompatibilityReport(
            deviceLabel = "${Build.MANUFACTURER} ${Build.MODEL}",
            androidSdkInt = Build.VERSION.SDK_INT,
            oemVendorServicesFound = probeOemExtensionServices(context),
            hasOemExtensionsLibrary = isOptionalClassAvailable("androidx.camera.extensions.impl.ExtensionVersionImpl"),
            hasLegacyOplusClientClass = isOptionalClassAvailable("com.oplus.ocs.camera.extensions.ExtensionClient"),
            providerProbes = probes,
            cameraCapabilities = inspectCameraHardwareSafely(context),
        )
    }
}
