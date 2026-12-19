package com.example.universalcameraextensions.localcamera

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class LocalCaptureSource(
    val badge: String,
    val description: String,
) {
    IN_APP_CAMERAX(
        badge = "CameraX",
        description = "Diambil langsung lewat CameraX Extensions di dalam aplikasi",
    ),
    LOCAL_INTENT_BRIDGE(
        badge = "Intent Bridge",
        description = "Ditangani otomatis via intent kamera standar Android (ACTION_IMAGE_CAPTURE)",
    ),
    NATIVE_CAMERA_LAUNCH(
        badge = "Kamera HP",
        description = "Diambil via kamera bawaan perangkat dan diimpor otomatis melalui FileProvider",
    ),
    AUTO_MEDIA_SYNC(
        badge = "Auto DCIM",
        description = "Terdeteksi otomatis oleh observer MediaStore saat kamera lokal menyimpan foto",
    ),
}

data class IntegratedCaptureItem(
    val id: String,
    val uriString: String,
    val displayName: String,
    val source: LocalCaptureSource,
    val timestampMs: Long = System.currentTimeMillis(),
    val callerPackage: String? = null,
    val relativePath: String? = null,
    val sizeBytes: Long = 0L,
)

data class LocalCameraHardwareState(
    val totalCameraCount: Int = 0,
    val busyCameraIds: Set<String> = emptySet(),
    val lastEventSummary: String = "Memantau kamera lokal via Android CameraManager...",
    val isMonitoring: Boolean = false,
    val isRegisteredAsCameraHandler: Boolean = false,
) {
    val isAnyCameraBusy: Boolean get() = busyCameraIds.isNotEmpty()
}

data class ParsedCameraIntent(
    val action: String,
    val callerPackage: String,
    val isExternalCaller: Boolean,
    val outputUri: Uri?,
    val rejectedUnsafeOutputUri: Boolean,
    val expectsResult: Boolean,
)

/**
 * Kontrak aman untuk menangani pemanggilan kamera lokal (ACTION_IMAGE_CAPTURE / STILL_IMAGE_CAMERA)
 * serta berbagi URI FileProvider tanpa ketergantungan OEM dan tanpa skema file:// yang rentan.
 */
object LocalCameraIntentContract {

    const val FILE_PROVIDER_AUTHORITY_SUFFIX = ".fileprovider"
    private const val LOCAL_CAMERA_CACHE_DIR = "local_camera"

    fun parseIncomingIntent(
        intent: Intent?,
        callingPackage: String?,
        referrerHost: String?,
        ownPackageName: String,
    ): ParsedCameraIntent {
        val action = intent?.action ?: MediaStore.ACTION_IMAGE_CAPTURE
        val resolvedCaller = callingPackage?.takeIf { it.isNotBlank() }
            ?: referrerHost?.takeIf { it.isNotBlank() }
            ?: ownPackageName
        val isExternal = resolvedCaller != ownPackageName

        val rawOutputUri: Uri? = intent?.let { incoming ->
            IntentCompat.getParcelableExtra(incoming, MediaStore.EXTRA_OUTPUT, Uri::class.java)
                ?: incoming.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        }

        // Validasi ketat: hanya izinkan skema content:// agar tidak terjadi path traversal atau FileUriExposedException
        val isSafeContentUri = rawOutputUri != null &&
            rawOutputUri.scheme.equals("content", ignoreCase = true) &&
            !rawOutputUri.authority.isNullOrBlank()

        val safeOutputUri = if (isSafeContentUri) rawOutputUri else null
        val rejectedUnsafe = rawOutputUri != null && !isSafeContentUri

        val expectsResult = action == MediaStore.ACTION_IMAGE_CAPTURE ||
            action == MediaStore.ACTION_IMAGE_CAPTURE_SECURE

        return ParsedCameraIntent(
            action = action,
            callerPackage = resolvedCaller,
            isExternalCaller = isExternal,
            outputUri = safeOutputUri,
            rejectedUnsafeOutputUri = rejectedUnsafe,
            expectsResult = expectsResult,
        )
    }

    fun createSecureCaptureUri(
        context: Context,
        prefix: String = "LocalCam",
    ): Pair<Uri, File> {
        val dir = File(context.cacheDir, LOCAL_CAMERA_CACHE_DIR).apply {
            if (!exists()) mkdirs()
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val file = File(dir, "${prefix}_${stamp}.jpg")
        val authority = "${context.packageName}$FILE_PROVIDER_AUTHORITY_SUFFIX"
        val uri = FileProvider.getUriForFile(context, authority, file)
        return uri to file
    }

    fun createBridgeTestIntent(
        context: Context,
        outputUri: Uri,
    ): Intent {
        return Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
            setClass(context, LocalCameraBridgeActivity::class.java)
            putExtra(MediaStore.EXTRA_OUTPUT, outputUri)
            clipData = ClipData.newRawUri("camera_output", outputUri)
            addFlags(
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                    Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
    }

    fun isRegisteredAsSystemCameraHandler(context: Context): Boolean {
        return try {
            val pm = context.packageManager
            val probeIntent = Intent(MediaStore.ACTION_IMAGE_CAPTURE)
            val resolved = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                pm.queryIntentActivities(
                    probeIntent,
                    PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                pm.queryIntentActivities(probeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            }
            resolved.any { it.activityInfo?.packageName == context.packageName }
        } catch (_: Throwable) {
            false
        }
    }
}
