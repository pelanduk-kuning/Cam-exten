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

/**
 * Foreground Service transparan untuk sesi kamera jarak jauh yang disetujui pengguna.
 *
 * Siklus hidup & kepatuhan Android modern (Android 14+ / API 34+):
 * 1. Hanya dimulai dari aksi eksplisit pengguna di foreground setelah izin CAMERA diberikan.
 * 2. Memverifikasi ulang Manifest.permission.CAMERA sebelum memanggil ServiceCompat.startForeground()
 *    dengan FOREGROUND_SERVICE_TYPE_CAMERA agar bebas SecurityException.
 * 3. Menampilkan notifikasi persisten (ongoing=true) berisi status aktif/jeda serta dua tombol
 *    aksi instan: Jeda/Lanjutkan (Mute) dan Hentikan (Stop).
 * 4. Menggunakan START_NOT_STICKY sehingga jika proses dimatikan sistem, kamera TIDAK akan pernah
 *    menyala kembali secara diam-diam di latar belakang tanpa persetujuan ulang pengguna.
 */
class CameraStreamForegroundService : Service() {

    override fun onCreate() {
        super.onCreate()
        ensureNotificationChannel()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> handleStartStreaming()
            ACTION_TOGGLE_PAUSE -> handleTogglePause()
            ACTION_STOP -> handleStopStreaming("Sesi dihentikan oleh pengguna.")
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
        handleStopStreaming("Aplikasi ditutup; sesi kamera jarak jauh dihentikan otomatis.")
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        RemoteStreamSessionBus.onSessionStopped("Foreground Service kamera dihentikan dan sumber daya dilepas.")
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
        }
    }

    private fun handleTogglePause() {
        val current = RemoteStreamSessionBus.snapshot.value
        if (!current.isServiceActive) {
            stopSelf()
            return
        }
        val nextPaused = !current.isMuted
        RemoteStreamSessionBus.setMuted(nextPaused)
        updateNotification(
            isPaused = nextPaused,
            host = current.endpointHost,
            sessionId = current.sessionId,
        )
    }

    private fun handleStopStreaming(reason: String) {
        RemoteStreamSessionBus.onSessionStopped(reason)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun updateNotification(isPaused: Boolean, host: String, sessionId: String) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        manager.notify(NOTIFICATION_ID, buildTransparentNotification(isPaused, host, sessionId))
    }

    private fun buildTransparentNotification(
        isPaused: Boolean,
        host: String,
        sessionId: String,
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

        val togglePauseIntent = Intent(this, CameraStreamForegroundService::class.java).apply {
            action = ACTION_TOGGLE_PAUSE
        }
        val togglePausePendingIntent = PendingIntent.getService(
            this,
            REQ_TOGGLE_PAUSE,
            togglePauseIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val stopIntent = Intent(this, CameraStreamForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            REQ_STOP,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val title = getString(
            if (isPaused) R.string.remote_notif_title_paused else R.string.remote_notif_title_active,
        )
        val safeHost = host.ifBlank { "WSS TLS" }
        val safeSession = sessionId.ifBlank { "-" }
        val body = if (isPaused) {
            "Sesi $safeSession ($safeHost) sedang dijeda. Tidak ada frame dikirim."
        } else {
            "Sesi $safeSession terhubung ke $safeHost. Ketuk Hentikan kapan saja."
        }

        val toggleLabel = getString(
            if (isPaused) R.string.remote_notif_action_resume else R.string.remote_notif_action_pause,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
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
            .addAction(
                android.R.drawable.ic_media_pause,
                toggleLabel,
                togglePausePendingIntent,
            )
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                getString(R.string.remote_notif_action_stop),
                stopPendingIntent,
            )
            .build()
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
        const val ACTION_STOP = "com.example.universalcameraextensions.remote.action.STOP"

        private const val REQ_OPEN_APP = 100
        private const val REQ_TOGGLE_PAUSE = 101
        private const val REQ_STOP = 102

        fun start(context: Context) {
            val intent = Intent(context, CameraStreamForegroundService::class.java).apply {
                action = ACTION_START
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun togglePause(context: Context) {
            val intent = Intent(context, CameraStreamForegroundService::class.java).apply {
                action = ACTION_TOGGLE_PAUSE
            }
            context.startService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, CameraStreamForegroundService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }
    }
}
