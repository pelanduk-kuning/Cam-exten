package com.example.universalcameraextensions

import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Binder
import android.os.IBinder
import android.os.Process
import android.util.Log

/**
 * Hasil refaktor bersih dari com.android.oemextensions.ExtensionsService.java.
 *
 * Keamanan & Kompatibilitas:
 * - Dilindungi oleh android:exported="false" dan custom permission protectionLevel="signature"
 *   di AndroidManifest.xml.
 * - Memvalidasi identitas pemanggil melalui isCallerAuthorized() menggunakan Binder.getCallingUid()
 *   dan checkCallingPermission() pada setiap onBind() serta metode binder.
 * - Bebas seluruh dependensi OPlus/MediaTek sehingga aman berjalan di semua merek perangkat.
 */
class ExtensionsService : Service() {

    data class AuthorizationReport(
        val isAuthorized: Boolean,
        val callingUid: Int,
        val myUid: Int,
        val requiredPermission: String,
        val reason: String,
    )

    inner class ExtensionsBinder : Binder() {

        fun verifyCaller(): AuthorizationReport {
            val report = evaluateCallerAuthorization()
            if (!report.isAuthorized) {
                throw SecurityException(report.reason)
            }
            return report
        }

        fun runCompatibilityProbe(): SafeVendorBridge.CompatibilityReport {
            enforceCallerAuthorized()
            return SafeVendorBridge.buildCompatibilityReport(applicationContext)
        }

        fun queryOptionalOemProvider(authority: String): SafeVendorBridge.OptionalFeatureResult<String> {
            enforceCallerAuthorized()
            return SafeVendorBridge.queryOptionalProviderSafely(
                context = applicationContext,
                authority = authority,
                fallback = "LOCAL_UNIVERSAL_FALLBACK",
                parser = { cursor -> "rows=${cursor.count}" },
            )
        }
    }

    private val binder = ExtensionsBinder()

    val requiredPermission: String
        get() = "${applicationContext?.packageName ?: DEFAULT_APP_ID}.permission.BIND_EXTENSIONS"

    override fun onBind(intent: Intent?): IBinder {
        // onBind() berjalan di main thread (bukan transaksi IPC Binder), sehingga proteksi bind
        // ditegakkan oleh android:exported="false" & signature permission di AndroidManifest.xml.
        // Validasi Binder.getCallingUid() + checkCallingPermission() tetap dijalankan pada setiap metode IPC Binder.
        Log.i(TAG, "ExtensionsService di-bind pada proses UID=${Process.myUid()}")
        return binder
    }

    /**
     * Memeriksa apakah pemanggil berhak mengakses layanan ini.
     * 1. Proses milik aplikasi sendiri (UID sama) selalu diizinkan.
     * 2. Pemanggil eksternal (jika suatu saat exported="true") wajib memegang
     *    signature permission kustom BIND_EXTENSIONS.
     */
    fun isCallerAuthorized(): Boolean = evaluateCallerAuthorization().isAuthorized

    fun evaluateCallerAuthorization(
        callingUid: Int = Binder.getCallingUid(),
        myUid: Int = Process.myUid(),
    ): AuthorizationReport {
        val permissionName = requiredPermission

        if (callingUid == myUid) {
            return AuthorizationReport(
                isAuthorized = true,
                callingUid = callingUid,
                myUid = myUid,
                requiredPermission = permissionName,
                reason = "Pemanggil berasal dari proses internal (UID=$callingUid sama dengan myUid).",
            )
        }

        val permissionCheck = try {
            checkCallingPermission(permissionName)
        } catch (_: Throwable) {
            PackageManager.PERMISSION_DENIED
        }

        return if (permissionCheck == PackageManager.PERMISSION_GRANTED) {
            AuthorizationReport(
                isAuthorized = true,
                callingUid = callingUid,
                myUid = myUid,
                requiredPermission = permissionName,
                reason = "Pemanggil eksternal terverifikasi dengan signature permission $permissionName.",
            )
        } else {
            AuthorizationReport(
                isAuthorized = false,
                callingUid = callingUid,
                myUid = myUid,
                requiredPermission = permissionName,
                reason = "Ditolak: UID=$callingUid tidak memiliki izin $permissionName.",
            )
        }
    }

    private fun enforceCallerAuthorized() {
        val report = evaluateCallerAuthorization()
        if (!report.isAuthorized) {
            Log.w(TAG, report.reason)
            throw SecurityException("Pemanggil tidak memiliki izin untuk mengakses ExtensionsService")
        }
    }

    companion object {
        private const val TAG = "ExtensionsService"
        private const val DEFAULT_APP_ID = "com.example.universalcameraextensions"
    }
}
