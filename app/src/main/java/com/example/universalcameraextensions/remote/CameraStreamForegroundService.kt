package com.example.universalcameraextensions.remote

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach

/**
 * Foreground Service transparan untuk sesi kamera jarak jauh yang disetujui pengguna,
 * terintegrasi penuh dengan Mode Inspeksi Terkunci Berbasis Web ("Web-Controlled Inspection Mode").
 *
 * Siklus hidup & kepatuhan Android modern (Android 14+ / API 34+):
 * 1. Hanya dimulai dari aksi eksplisit pengguna di foreground setelah izin CAMERA diberikan.
 * 2. Memverifikasi ulang Manifest.permission.CAMERA sebelum memanggil ServiceCompat.startForeground()
 *    dengan FOREGROUND_SERVICE_TYPE_CAMERA agar bebas SecurityException.
 * 3. Menampilkan notifikasi persisten (ongoing=true) yang jelas menunjukkan status
 *    "Dikontrol via Web — Mode Inspeksi Aktif" beserta aksi penghentian darurat ("Hentikan Darurat").
 * 4. Menggunakan START_NOT_STICKY sehingga kamera tidak pernah menyala diam-diam di latar belakang.
 */
class CameraStreamForegroundService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()

        // Dengarkan perintah sinkronisasi dari Dashboard Web via RemoteStreamSessionBus
        RemoteStreamSessionBus.serviceDirectives
            .onEach { directive ->
                when (directive) {
                    WebServiceDirective.RefreshNotification -> {
                        val current = RemoteStreamSessionBus.snapshot.value
                        if (current.isServiceActive) {
                            updateNotificationFromSnapshot(current)
                        }
                    }

                    is WebServiceDirective.StopServiceFromWeb -> {
                        Log.i(TAG, "Menghentikan Foreground Service berdasarkan perintah STOP dari Dashboard Web.")
                        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        stopSelf()
                    }
                }
            }
            .launchIn(serviceScope)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> handleStartStreaming()
            ACTION_TOGGLE_PAUSE -> handleTogglePause()
            ACTION_SYNC_LOCAL_STATUS -> handleSyncLocalCameraStatus(intent.getStringExtra(EXTRA_LOCAL_STATUS))
            ACTION_STOP -> {
                val reason = intent.getStringExtra(EXTRA_STOP_REASON)
                    ?.takeIf { it.isNotBlank() }
                    ?: "Sesi dihentikan melalui aksi darurat oleh pengguna. Kontrol lokal dibuka kembali."
                handleStopStreaming(reason)
            }
            else -> {
                Log.w(TAG, "Aksi tidak dikenal (${intent?.action}); menghentikan layanan.")
                stopSelf()
            }
        }
        // START_NOT_STICKY: layanan kamera tidak boleh restart diam-diam tanpa aksi pengguna
        return START_NOT_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Lepas seluruh sesi streaming saat aplikasi ditutup paksa dari Recent Apps
        handleStopStreaming("Aplikasi ditutup; sesi kamera jarak jauh dihentikan otomatis & kontrol dibuka.")
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        serviceScope.cancel()
        if (RemoteStreamSessionBus.snapshot.value.isServiceActive) {
            RemoteStreamSessionBus.onSessionStopped(
                "Foreground Service kamera dihentikan dan kontrol lokal dibuka kembali.",
            )
        }
        super.onDestroy()
    }

    private fun handleStartStreaming() {
        val hasCameraPermission = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasCameraPermission) {
            Log.e(TAG, "Izin CAMERA belum diberikan; membatalkan CameraStreamForegroundService.")
            RemoteStreamSessionBus.reportPermissionRevoked(
                "Izin CAMERA belum aktif atau dicabut. Layanan kamera dibatalkan.",
            )
            stopSelf()
            return
        }

        val current = RemoteStreamSessionBus.snapshot.value
        val notification = buildTransparentNotification(
            isPaused = false,
            host = current.endpointHost,
            sessionId = current.sessionId,
            webLocked = true,
            lensLabel = current.activeLensLabel,
        )

        try {
            val fgsType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA
            } else {
                0
            }
            ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, fgsType)
        } catch (se: SecurityException) {
            Log.e(TAG, "Gagal startForeground(camera): ${se.message}")
            RemoteStreamSessionBus.reportPermissionRevoked(
                "Sistem menolak Foreground Service kamera: pastikan izin CAMERA aktif dan aplikasi di foreground.",
            )
            stopSelf()
            return
        } catch (e: Throwable) {
            Log.e(TAG, "Error tidak terduga saat startForeground: ${e.message}")
            RemoteStreamSessionBus.onSessionStopped("Gagal memulai layanan foreground: ${e.localizedMessage}")
            stopSelf()
            return
        }

        val started = RemoteStreamSessionBus.onForegroundServiceStarted()
        if (!started) {
            handleStopStreaming("Konfigurasi sesi tidak ditemukan di memori; layanan dihentikan.")
        } else {
            updateNotificationFromSnapshot(RemoteStreamSessionBus.snapshot.value)
        }
    }

    private fun handleTogglePause() {
        val current = RemoteStreamSessionBus.snapshot.value
        if (!current.isServiceActive) {
            stopSelf()
            return
        }
        // Saat mode inspeksi terkunci berbasis web aktif, toggle mute lokal diblokir agar tidak salah pencet
        if (current.webControlledLockActive) {
            Log.i(TAG, "Toggle Mute lokal diabaikan: Mode Inspeksi Web Terkunci sedang aktif.")
            updateNotificationFromSnapshot(current)
            return
        }
        val nextPaused = !current.isMuted
        if (RemoteStreamSessionBus.setMutedFromLocalIfUnlocked(nextPaused)) {
            updateNotificationFromSnapshot(RemoteStreamSessionBus.snapshot.value)
        }
    }

    private fun handleSyncLocalCameraStatus(statusNote: String?) {
        val current = RemoteStreamSessionBus.snapshot.value
        // Keamanan mutlak: JANGAN pernah menyalakan layanan bila sesi belum aktif
        if (!current.isServiceActive) {
            stopSelf()
            return
        }
        updateNotification(
            isPaused = current.isMuted,
            host = current.endpointHost,
            sessionId = current.sessionId,
            webLocked = current.webControlledLockActive,
            lensLabel = current.activeLensLabel,
            localCameraNote = statusNote?.take(80),
        )
    }

    private fun handleStopStreaming(reason: String) {
        RemoteStreamSessionBus.onSessionStopped(reason)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun updateNotificationFromSnapshot(snapshot: RemoteSessionSnapshot) {
        updateNotification(
            isPaused = snapshot.isMuted,
            host = snapshot.endpointHost,
            sessionId = snapshot.sessionId,
            webLocked = snapshot.webControlledLockActive,
            lensLabel = snapshot.activeLensLabel,
            localCameraNote = snapshot.lastLocalCameraSync,
        )
    }

    private fun updateNotification(
        isPaused: Boolean,
        host: String,
        sessionId: String,
        webLocked: Boolean,
        lensLabel: String,
        localCameraNote: String? = null,
    ) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(
            NOTIFICATION_ID,
            buildTransparentNotification(isPaused, host, sessionId, webLocked, lensLabel, localCameraNote),
        )
    }

    private fun buildTransparentNotification(
        isPaused: Boolean,
        host: String,
        sessionId: String,
        webLocked: Boolean,
        lensLabel: String,
        localCameraNote: String? = null,
    ): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            REQ_OPEN_APP,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = Intent(this, CameraStreamForegroundService::class.java).apply {
            action = ACTION_STOP
            putExtra(
                EXTRA_STOP_REASON,
                "Sesi dihentikan via tombol Hentikan Darurat di notifikasi. Kontrol lokal dibuka kembali.",
            )
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            REQ_STOP,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val title = when {
            webLocked && isPaused -> getString(R.string.remote_notif_title_web_locked_paused)
            webLocked -> getString(R.string.remote_notif_title_web_locked_active)
            isPaused -> getString(R.string.remote_notif_title_paused)
            else -> getString(R.string.remote_notif_title_active)
        }
        val safeHost = host.ifBlank { "WSS TLS" }
        val safeSession = sessionId.ifBlank { "-" }
        val baseBody = when {
            webLocked && isPaused ->
                "Sesi $safeSession ($safeHost • $lensLabel) dijeda oleh Dashboard Web. Kontrol HP terkunci."
            webLocked ->
                "Sesi $safeSession ($safeHost • $lensLabel) dikontrol penuh dari Dashboard Web. Gunakan Hentikan Darurat jika perlu."
            isPaused ->
                "Sesi $safeSession ($safeHost) sedang dijeda. Tidak ada frame dikirim."
            else ->
                "Sesi $safeSession terhubung ke $safeHost. Ketuk Hentikan kapan saja."
        }
        val body = if (!localCameraNote.isNullOrBlank() && !isPaused) {
            "$baseBody • $localCameraNote"
        } else {
            baseBody
        }

        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(contentPendingIntent)

        // Saat mode terkunci berbasis web aktif, hilangkan tombol Jeda/Mute di notifikasi
        // agar tidak tersentuh secara tidak sengaja; hanya sediakan aksi penghentian darurat.
        if (!webLocked) {
            val togglePauseIntent = Intent(this, CameraStreamForegroundService::class.java).apply {
                action = ACTION_TOGGLE_PAUSE
            }
            val togglePausePendingIntent = PendingIntent.getService(
                this,
                REQ_TOGGLE_PAUSE,
                togglePauseIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val toggleLabel = getString(
                if (isPaused) R.string.remote_notif_action_resume else R.string.remote_notif_action_pause,
            )
            builder.addAction(
                android.R.drawable.ic_media_pause,
                toggleLabel,
                togglePausePendingIntent,
            )
        }

        val stopLabel = getString(
            if (webLocked) R.string.remote_notif_action_emergency_stop else R.string.remote_notif_action_stop,
        )
        builder.addAction(
            android.R.drawable.ic_menu_close_clear_cancel,
            stopLabel,
            stopPendingIntent,
        )

        return builder.build()
    }

    private fun ensureNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.remote_notif_channel_name),
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = getString(R.string.remote_notif_channel_desc)
                setSound(null, null)
                enableVibration(false)
            }
            val manager = getSystemService(NotificationManager::class.java)
            manager?.createNotificationChannel(channel)
        }
    }

    companion object {
        private const val TAG = "CameraStreamFgs"
        const val CHANNEL_ID = "camera_remote_stream_channel"
        const val NOTIFICATION_ID = 4101

        const val ACTION_START = "com.example.universalcameraextensions.remote.action.START"
        const val ACTION_TOGGLE_PAUSE = "com.example.universalcameraextensions.remote.action.TOGGLE_PAUSE"
        const val ACTION_SYNC_LOCAL_STATUS = "com.example.universalcameraextensions.remote.action.SYNC_LOCAL_STATUS"
        const val ACTION_STOP = "com.example.universalcameraextensions.remote.action.STOP"
        const val EXTRA_LOCAL_STATUS = "extra_local_camera_status"
        const val EXTRA_STOP_REASON = "extra_stop_reason"

        private const val REQ_OPEN_APP = 100
        private const val REQ_TOGGLE_PAUSE = 101
        private const val REQ_STOP = 102

        fun start(context: Context) {
            try {
                val intent = Intent(context, CameraStreamForegroundService::class.java).apply {
                    action = ACTION_START
                }
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Throwable) {
                Log.e(TAG, "Gagal memulai CameraStreamForegroundService: ${e.message}")
                RemoteStreamSessionBus.onSessionStopped(
                    "Sistem menolak memulai Foreground Service kamera (${e.javaClass.simpleName}). Pastikan aplikasi berada di layar depan.",
                )
            }
        }

        fun togglePause(context: Context) {
            if (!RemoteStreamSessionBus.snapshot.value.isServiceActive) return
            try {
                val intent = Intent(context, CameraStreamForegroundService::class.java).apply {
                    action = ACTION_TOGGLE_PAUSE
                }
                context.startService(intent)
            } catch (e: Throwable) {
                Log.w(TAG, "Gagal mengirim ACTION_TOGGLE_PAUSE ke service: ${e.javaClass.simpleName}")
            }
        }

        fun syncLocalCameraStatusIfActive(context: Context, statusSummary: String) {
            if (!RemoteStreamSessionBus.snapshot.value.isServiceActive) return
            try {
                val intent = Intent(context, CameraStreamForegroundService::class.java).apply {
                    action = ACTION_SYNC_LOCAL_STATUS
                    putExtra(EXTRA_LOCAL_STATUS, statusSummary.take(80))
                }
                context.startService(intent)
            } catch (e: Throwable) {
                Log.w(TAG, "Gagal sinkron notifikasi lokal (fallback aman): ${e.javaClass.simpleName}")
            }
        }

        fun stop(context: Context, reason: String? = null) {
            val finalReason = reason?.takeIf { it.isNotBlank() }
                ?: "Sesi dihentikan oleh pengguna. Kontrol lokal dibuka kembali."
            val wasActive = RemoteStreamSessionBus.snapshot.value.isServiceActive
            // Pastikan state bus & koneksi WSS langsung dihentikan secara deterministik meski app di background
            if (wasActive) {
                RemoteStreamSessionBus.onSessionStopped(finalReason)
            }
            val serviceIntent = Intent(context, CameraStreamForegroundService::class.java)
            try {
                // stopService() selalu aman di Android 8–15+ (tidak pernah melempar IllegalStateException saat background)
                context.stopService(serviceIntent)
            } catch (e: Throwable) {
                Log.w(TAG, "stopService fallback aman: ${e.javaClass.simpleName}")
            }
        }
    }
}
