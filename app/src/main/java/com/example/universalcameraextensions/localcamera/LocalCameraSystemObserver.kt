package com.example.universalcameraextensions.localcamera

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import java.util.Collections
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Observer standar Android (tanpa API OEM) yang memantau dua sinyal sekaligus:
 * 1. [CameraManager.AvailabilityCallback] untuk mengetahui secara real-time saat kamera lokal
 *    sedang dipakai atau selesai digunakan oleh aplikasi kamera perangkat.
 * 2. [ContentObserver] pada [MediaStore.Images.Media.EXTERNAL_CONTENT_URI] untuk mengimpor
 *    otomatis foto baru yang diambil kamera lokal (DCIM/Camera atau Pictures/CamExtLab).
 */
class LocalCameraSystemObserver(
    context: Context,
    private val onAutoSyncLog: (String) -> Unit = {},
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private var observerScope: CoroutineScope? = null

    private var cameraManager: CameraManager? = null
    @Volatile
    private var isStarted = false
    private var scanJob: Job? = null
    private val sessionStartEpochSeconds: Long = System.currentTimeMillis() / 1000L
    private val knownMediaIds = Collections.synchronizedSet(LinkedHashSet<Long>())

    private val availabilityCallback = object : CameraManager.AvailabilityCallback() {
        override fun onCameraUnavailable(cameraId: String) {
            LocalCameraIntegrationHub.updateHardwareState { state ->
                val nextBusy = state.busyCameraIds + cameraId
                state.copy(
                    busyCameraIds = nextBusy,
                    lastEventSummary = "Kamera lokal #$cameraId sedang aktif digunakan.",
                )
            }
            onAutoSyncLog("CameraManager: kamera lokal #$cameraId aktif/digunakan.")
        }

        override fun onCameraAvailable(cameraId: String) {
            val wasBusy = LocalCameraIntegrationHub.hardwareState.value.busyCameraIds.contains(cameraId)
            LocalCameraIntegrationHub.updateHardwareState { state ->
                val nextBusy = state.busyCameraIds - cameraId
                state.copy(
                    busyCameraIds = nextBusy,
                    lastEventSummary = if (nextBusy.isEmpty()) {
                        "Semua kamera lokal siap (${state.totalCameraCount} sensor terdeteksi)."
                    } else {
                        "Kamera lokal #${nextBusy.joinToString()} masih digunakan."
                    },
                )
            }
            if (wasBusy && LocalCameraIntegrationHub.autoSyncEnabled.value) {
                onAutoSyncLog("CameraManager: kamera lokal #$cameraId selesai, memeriksa foto terbaru...")
                scheduleMediaStoreScan(delayMs = 650L)
            }
        }
    }

    private val mediaObserver = object : ContentObserver(mainHandler) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            if (!LocalCameraIntegrationHub.autoSyncEnabled.value) return
            scheduleMediaStoreScan(delayMs = 400L)
        }
    }

    fun start() {
        if (isStarted) return
        isStarted = true
        observerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        val isRegistered = LocalCameraIntentContract.isRegisteredAsSystemCameraHandler(appContext)
        var detectedCount = 0

        try {
            val manager = appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            cameraManager = manager
            detectedCount = manager?.cameraIdList?.size ?: 0
            manager?.registerAvailabilityCallback(availabilityCallback, mainHandler)
        } catch (e: Throwable) {
            onAutoSyncLog("CameraManager fallback aman: ${e.javaClass.simpleName}")
        }

        try {
            appContext.contentResolver.registerContentObserver(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                true,
                mediaObserver,
            )
        } catch (e: Throwable) {
            onAutoSyncLog("MediaStore observer fallback aman: ${e.javaClass.simpleName}")
        }

        LocalCameraIntegrationHub.updateHardwareState { state ->
            state.copy(
                totalCameraCount = detectedCount,
                isMonitoring = true,
                isRegisteredAsCameraHandler = isRegistered,
                lastEventSummary = if (detectedCount > 0) {
                    "Pemantau aktif ($detectedCount sensor kamera lokal terdeteksi)."
                } else {
                    "Pemantau aktif (menunggu kamera perangkat tersedia)."
                },
            )
        }
    }

    fun stop() {
        if (!isStarted) return
        isStarted = false
        scanJob?.cancel()

        try {
            cameraManager?.unregisterAvailabilityCallback(availabilityCallback)
        } catch (_: Throwable) {
        }
        try {
            appContext.contentResolver.unregisterContentObserver(mediaObserver)
        } catch (_: Throwable) {
        }

        LocalCameraIntegrationHub.updateHardwareState { state ->
            state.copy(isMonitoring = false)
        }
        observerScope?.cancel()
        observerScope = null
    }

    fun triggerImmediateScanIfPermitted() {
        if (!LocalCameraIntegrationHub.autoSyncEnabled.value) return
        scheduleMediaStoreScan(delayMs = 150L)
    }

    private fun scheduleMediaStoreScan(delayMs: Long) {
        val activeScope = observerScope ?: return
        scanJob?.cancel()
        scanJob = activeScope.launch {
            delay(delayMs)
            scanLatestLocalCameraMedia()
        }
    }

    private fun hasMediaReadPermission(): Boolean {
        val perm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_IMAGES
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
        if (ContextCompat.checkSelfPermission(appContext, perm) == PackageManager.PERMISSION_GRANTED) {
            return true
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            return ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
            ) == PackageManager.PERMISSION_GRANTED
        }
        return false
    }

    private fun scanLatestLocalCameraMedia() {
        if (!hasMediaReadPermission()) return
        try {
            val projection = buildList {
                add(MediaStore.Images.Media._ID)
                add(MediaStore.Images.Media.DISPLAY_NAME)
                add(MediaStore.Images.Media.DATE_ADDED)
                add(MediaStore.Images.Media.SIZE)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    add(MediaStore.Images.Media.RELATIVE_PATH)
                }
            }.toTypedArray()

            val selection = "${MediaStore.Images.Media.DATE_ADDED} >= ?"
            val selectionArgs = arrayOf((sessionStartEpochSeconds - 2L).toString())
            val sortOrder = "${MediaStore.Images.Media.DATE_ADDED} DESC"

            appContext.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                sortOrder,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_ADDED)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.SIZE)
                val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Images.Media.RELATIVE_PATH)
                } else {
                    -1
                }

                var imported = 0
                while (cursor.moveToNext() && imported < 5) {
                    val mediaId = cursor.getLong(idCol)
                    if (!knownMediaIds.add(mediaId)) continue

                    val displayName = cursor.getString(nameCol) ?: "IMG_$mediaId.jpg"
                    val dateAddedSec = cursor.getLong(dateCol)
                    val sizeBytes = cursor.getLong(sizeCol)
                    val relativePath = if (relPathCol >= 0) cursor.getString(relPathCol) else null

                    // Filter foto kamera lokal (DCIM/Camera atau folder CamExtLab) agar screenshot/download tidak memenuhi feed
                    val isCameraFolder = relativePath == null ||
                        relativePath.contains("DCIM", ignoreCase = true) ||
                        relativePath.contains("Camera", ignoreCase = true) ||
                        relativePath.contains("CamExtLab", ignoreCase = true)
                    if (!isCameraFolder || sizeBytes <= 0L) continue

                    val contentUri = ContentUris.withAppendedId(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                        mediaId,
                    )

                    val alreadyTracked = LocalCameraIntegrationHub.captures.value.any {
                        it.uriString == contentUri.toString()
                    }
                    if (!alreadyTracked) {
                        LocalCameraIntegrationHub.recordCapture(
                            IntegratedCaptureItem(
                                id = "media_$mediaId",
                                uriString = contentUri.toString(),
                                displayName = displayName,
                                source = LocalCaptureSource.AUTO_MEDIA_SYNC,
                                timestampMs = dateAddedSec * 1000L,
                                relativePath = relativePath,
                                sizeBytes = sizeBytes,
                            ),
                        )
                        onAutoSyncLog("Auto-Sync: foto kamera lokal terdeteksi ($displayName).")
                        imported++
                    }
                }
            }
        } catch (e: Throwable) {
            onAutoSyncLog("Scan MediaStore dilewati secara aman: ${e.javaClass.simpleName}")
        }
    }
}
