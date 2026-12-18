package com.android.oemextensions;

import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Binder;
import android.os.IBinder;

public class ExtensionsService extends Service {

    private static final String REQUIRED_PERMISSION =
            "com.example.universalcameraextensions.permission.BIND_EXTENSIONS";

    @Override
    public IBinder onBind(Intent intent) {
        if (!isCallerAuthorized()) {
            throw new SecurityException("Pemanggil tidak memiliki izin untuk mengakses ExtensionsService");
        }
        // Return binder implementasi layanan Anda di sini
        return null;
    }

    private boolean isCallerAuthorized() {
        // 1. Selalu izinkan proses dari aplikasi sendiri (UID sama)
        if (Binder.getCallingUid() == android.os.Process.myUid()) {
            return true;
        }

        // 2. Cek izin kustom pada pemanggil eksternal
        int permissionCheck = checkCallingPermission(REQUIRED_PERMISSION);
        if (permissionCheck == PackageManager.PERMISSION_GRANTED) {
            return true;
        }

        return false;
    }
}