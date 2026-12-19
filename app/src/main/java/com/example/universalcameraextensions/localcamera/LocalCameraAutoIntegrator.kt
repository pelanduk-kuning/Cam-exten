package com.example.universalcameraextensions.localcamera

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import androidx.core.content.ContextCompat
import com.example.universalcameraextensions.remote.CameraStreamForegroundService
import com.example.universalcameraextensions.remote.RemoteStreamSessionBus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Jenis peristiwa siklus hidup kamera lokal yang memicu integrasi otomatis.
 */
enum class LocalCameraEventType(val wireName: String, val label: String) {
    INVOKED("local_camera_invoked", "Kamera Dipanggil"),
    BOUND("local_camera_bound", "Kamera Terikat"),
    RELEASED("local_camera_released", "Kamera Dilepas"),
    UNAVAILABLE("local_camera_unavailable", "Kamera Tidak Tersedia"),
}

/**
 * Payload terstruktur saat kamera lokal dipanggil/diikat/dilepas.
 * Tidak memuat kredensial, token, atau data sensitif.
 */
data class LocalCameraInvocationEvent(
    val eventType: LocalCameraEventType,
    val lensLabel: String,
    val modeCode: String,
    val usedFallback: Boolean,
    val sourceTag: String,
    val timestampMs: Long = System.currentTimeMillis(),
) {
    fun toSafeJson(sessionId: String): String {
        val safeLens = sanitize(lensLabel)
        val safeMode = sanitize(modeCode)
        val safeSource = sanitize(sourceTag)
        val safeSession = sanitize(sessionId)
        return """{"type":"${eventType.wireName}","sessionId":"$safeSession","lens":"$safeLens","mode":"$safeMode","fallback":$usedFallback,"source":"$safeSource","ts":$timestampMs}"""
    }

    private fun sanitize(value: String): String =
        value.replace("\"", "").replace("\\", "").replace("\n", "").replace("\r", "").take(64)
}

/**
 * Hasil eksekusi integrasi otomatis yang ramah UI & aman terhadap kegagalan jaringan/layanan.
 */
sealed interface LocalIntegrationSyncStatus {
    data object Idle : LocalIntegrationSyncStatus
    data class Syncing(val message: String) : LocalIntegrationSyncStatus
    data class SyncedRemote(val message: String, val timestamp: String) : LocalIntegrationSyncStatus
    data class LocalFallback(val message: String, val timestamp: String) : LocalIntegrationSyncStatus
    data class GuardBlocked(val message: String, val timestamp: String) : LocalIntegrationSyncStatus
}

data class CameraCapabilityPrecheck(
    val cameraPermissionGranted: Boolean,
    val hasHardwareCameraFeature: Boolean,
    val canInvokeCamera: Boolean,
    val reason: String,
)

/**
 * Koordinator lintas merek (tanpa API OEM) yang otomatis dijalankan ketika kamera lokal dipanggil
 * (`onLocalCameraInvoked`) atau berhasil diikat (`onCameraBound`).
 *
 * Alur aman:
 * 1. Pre-check izin runtime `CAMERA` dan ketersediaan fitur kamera perangkat (`FEATURE_CAMERA_ANY`).
 * 2. Menulis jejak audit/diagnostik ke Logcat dengan tag `CamExtAutoIntegrate` (tanpa secret).
 * 3. Jika ada sesi remote aktif & tidak di-mute, mengirim event JSON terenkripsi secara asinkron
 *    dengan timeout tegas (`SYNC_TIMEOUT_MS`) dan `try-catch`.
 * 4. Jika jaringan offline, timeout, sesi remote idle/mute, atau layanan tidak tersedia, langsung
 *    melakukan fallback lokal yang bersih tanpa memblokir pratinjau kamera maupun force close.
 */
class LocalCameraAutoIntegrator(
    private val syncTimeoutMs: Long = DEFAULT_SYNC_TIMEOUT_MS,
) {

    fun precheckBeforeInvocation(context: Context): CameraCapabilityPrecheck {
        val appContext = context.applicationContext
        val permissionGranted = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED

        val hasCameraFeature = try {
            appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY) ||
                appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA)
        } catch (_: Throwable) {
            false
        }

        val canInvoke = permissionGranted && hasCameraFeature
        val reason = when {
            !permissionGranted -> "Izin CAMERA belum diberikan; pemanggilan kamera lokal dibatalkan aman."
            !hasCameraFeature -> "Perangkat ini tidak melaporkan fitur kamera hardware; fallback aman aktif."
            else -> "Izin CAMERA aktif & hardware kamera terdeteksi."
        }
        return CameraCapabilityPrecheck(
            cameraPermissionGranted = permissionGranted,
            hasHardwareCameraFeature = hasCameraFeature,
            canInvokeCamera = canInvoke,
            reason = reason,
        )
    }

    suspend fun dispatchIntegrationEvent(
        context: Context,
        event: LocalCameraInvocationEvent,
        autoSyncEnabled: Boolean,
    ): LocalIntegrationSyncStatus {
        val stamp = formatTime(event.timestampMs)
        val appContext = context.applicationContext

        // Untuk INVOKED / BOUND, pastikan izin CAMERA masih sah (cegah akses diam-diam saat izin dicabut)
        if (event.eventType == LocalCameraEventType.INVOKED || event.eventType == LocalCameraEventType.BOUND) {
            val check = precheckBeforeInvocation(appContext)
            if (!check.canInvokeCamera) {
                Log.w(TAG, "[GUARD] ${event.eventType.wireName} diblokir: ${check.reason}")
                return LocalIntegrationSyncStatus.GuardBlocked(check.reason, stamp)
            }
        }

        Log.i(
            TAG,
            "[AUTO] event=${event.eventType.wireName} lens=${event.lensLabel} mode=${event.modeCode} fallback=${event.usedFallback} src=${event.sourceTag}",
        )

        if (!autoSyncEnabled) {
            val msg = "Mode lokal aktif (sinkronisasi otomatis dijeda) · ${event.eventType.label} (${event.lensLabel}/${event.modeCode})."
            return LocalIntegrationSyncStatus.LocalFallback(msg, stamp)
        }

        val remoteSnapshot = RemoteStreamSessionBus.snapshot.value
        if (!remoteSnapshot.isServiceActive) {
            val msg = "Fallback lokal: sesi remote belum aktif · ${event.eventType.label} (${event.lensLabel}/${event.modeCode}) dicatat lokal."
            LocalCameraIntegrationHub.reportIntegrationEvent(msg)
            return LocalIntegrationSyncStatus.LocalFallback(msg, stamp)
        }

        if (remoteSnapshot.isMuted) {
            val msg = "Sesi remote sedang Mute/Jeda · event ${event.eventType.label} tidak dikirim ke jaringan (disimpan lokal)."
            LocalCameraIntegrationHub.reportIntegrationEvent(msg)
            return LocalIntegrationSyncStatus.LocalFallback(msg, stamp)
        }

        if (!isNetworkConnectedSafely(appContext)) {
            val msg = "Jaringan tidak tersedia · fallback lokal untuk ${event.eventType.label} (${event.lensLabel})."
            Log.w(TAG, "[FALLBACK] $msg")
            LocalCameraIntegrationHub.reportIntegrationEvent(msg)
            return LocalIntegrationSyncStatus.LocalFallback(msg, stamp)
        }

        return try {
            val sent = withTimeout(syncTimeoutMs) {
                withContext(Dispatchers.IO) {
                    val payload = event.toSafeJson(remoteSnapshot.sessionId)
                    RemoteStreamSessionBus.syncLocalCameraEventIfActive(
                        eventSummary = "${event.eventType.label}: ${event.lensLabel} (${event.modeCode})",
                        jsonPayload = payload,
                    )
                }
            }

            if (sent) {
                // Sinkronkan juga status ringkas pada notifikasi Foreground Service yang SUDAH aktif
                CameraStreamForegroundService.syncLocalCameraStatusIfActive(
                    context = appContext,
                    statusSummary = "${event.eventType.label} (${event.lensLabel}/${event.modeCode})",
                )
                val msg = "Tersinkron ke sesi remote ${remoteSnapshot.sessionId} (${remoteSnapshot.endpointHost}) · ${event.eventType.label}."
                Log.i(TAG, "[SYNC_OK] $msg")
                LocalCameraIntegrationHub.reportIntegrationEvent(msg)
                LocalIntegrationSyncStatus.SyncedRemote(msg, stamp)
            } else {
                val msg = "Koneksi WSS belum siap · fallback lokal aktif untuk ${event.eventType.label}."
                Log.w(TAG, "[FALLBACK] $msg")
                LocalCameraIntegrationHub.reportIntegrationEvent(msg)
                LocalIntegrationSyncStatus.LocalFallback(msg, stamp)
            }
        } catch (ce: CancellationException) {
            if (ce is TimeoutCancellationException) {
                val msg = "Sinkronisasi remote timeout (${syncTimeoutMs} ms) · fallback lokal diterapkan aman."
                Log.w(TAG, "[TIMEOUT] $msg")
                LocalCameraIntegrationHub.reportIntegrationEvent(msg)
                LocalIntegrationSyncStatus.LocalFallback(msg, stamp)
            } else {
                throw ce
            }
        } catch (t: Throwable) {
            val msg = "Layanan remote gagal (${t.javaClass.simpleName}) · fallback lokal aman."
            Log.w(TAG, "[ERROR_FALLBACK] $msg")
            LocalCameraIntegrationHub.reportIntegrationEvent(msg)
            LocalIntegrationSyncStatus.LocalFallback(msg, stamp)
        }
    }

    private fun isNetworkConnectedSafely(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val activeNetwork = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Throwable) {
            false
        }
    }

    private fun formatTime(timestampMs: Long): String =
        SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(timestampMs))

    companion object {
        const val TAG = "CamExtAutoIntegrate"
        const val DEFAULT_SYNC_TIMEOUT_MS = 2_500L
    }
}
