package com.example.universalcameraextensions.localcamera

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Pusat sinkronisasi lintas komponen untuk menyatukan seluruh hasil pemanggilan kamera lokal:
 * 1. CameraX Extensions di dalam aplikasi
 * 2. Intent kamera sistem (LocalCameraBridgeActivity / ACTION_IMAGE_CAPTURE)
 * 3. Peluncuran kamera bawaan HP (TakePicture via FileProvider)
 * 4. Observer otomatis MediaStore + CameraManager.AvailabilityCallback
 */
object LocalCameraIntegrationHub {

    private const val MAX_ITEMS = 25

    private val _autoSyncEnabled = MutableStateFlow(true)
    val autoSyncEnabled: StateFlow<Boolean> = _autoSyncEnabled.asStateFlow()

    private val _captures = MutableStateFlow<List<IntegratedCaptureItem>>(emptyList())
    val captures: StateFlow<List<IntegratedCaptureItem>> = _captures.asStateFlow()

    private val _hardwareState = MutableStateFlow(LocalCameraHardwareState())
    val hardwareState: StateFlow<LocalCameraHardwareState> = _hardwareState.asStateFlow()

    private val _lastIntegrationEvent = MutableStateFlow<String?>(null)
    val lastIntegrationEvent: StateFlow<String?> = _lastIntegrationEvent.asStateFlow()

    fun setAutoSyncEnabled(enabled: Boolean) {
        _autoSyncEnabled.value = enabled
        _lastIntegrationEvent.value = if (enabled) {
            "Integrasi otomatis kamera lokal AKTIF."
        } else {
            "Integrasi otomatis kamera lokal dijeda oleh pengguna."
        }
    }

    fun recordCapture(item: IntegratedCaptureItem) {
        _captures.update { current ->
            val withoutDuplicate = current.filterNot { it.uriString == item.uriString }
            (listOf(item) + withoutDuplicate).take(MAX_ITEMS)
        }
        _lastIntegrationEvent.value =
            "[${item.source.badge}] ${item.displayName} terintegrasi otomatis ke aplikasi."
    }

    fun removeCapture(id: String) {
        _captures.update { list -> list.filterNot { it.id == id } }
    }

    fun clearCaptures() {
        _captures.value = emptyList()
    }

    fun updateHardwareState(transform: (LocalCameraHardwareState) -> LocalCameraHardwareState) {
        _hardwareState.update(transform)
    }

    fun reportIntegrationEvent(message: String) {
        _lastIntegrationEvent.value = message
    }

    /**
     * Menyimpan salinan JPEG ke MediaStore (API 29+) atau direktori Pictures milik aplikasi (API 24-28)
     * tanpa memerlukan izin WRITE_EXTERNAL_STORAGE.
     */
    fun persistJpegCopySafely(
        context: Context,
        sourceFile: File,
        prefix: String = "CamExtBridge",
    ): Pair<Uri?, String> {
        val fileName = "${prefix}_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.jpg"
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
                    put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/CamExtLab")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val insertedUri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                if (insertedUri != null) {
                    resolver.openOutputStream(insertedUri)?.use { out ->
                        sourceFile.inputStream().use { input -> input.copyTo(out) }
                    }
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(insertedUri, values, null, null)
                }
                insertedUri to fileName
            } else {
                val targetDir = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.filesDir
                if (!targetDir.exists()) targetDir.mkdirs()
                val destFile = File(targetDir, fileName)
                sourceFile.copyTo(destFile, overwrite = true)
                val uri = FileProvider.getUriForFile(
                    context,
                    "${context.packageName}${LocalCameraIntentContract.FILE_PROVIDER_AUTHORITY_SUFFIX}",
                    destFile,
                )
                uri to fileName
            }
        } catch (_: Throwable) {
            null to fileName
        }
    }
}
