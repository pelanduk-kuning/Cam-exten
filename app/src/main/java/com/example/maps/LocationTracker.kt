package com.example.maps

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Pelacak lokasi foreground lintas merek:
 * - Memakai Google Play Services FusedLocationProviderClient secara utama.
 * - Menyediakan fallback aman ke Android LocationManager apabila Play Services tidak tersedia.
 * - Hanya mengakses lokasi foreground (ACCESS_COARSE_LOCATION / ACCESS_FINE_LOCATION),
 *   tidak pernah meminta ACCESS_BACKGROUND_LOCATION.
 */
class LocationTracker(
    private val timeoutMs: Long = 6_000L,
) {

    fun hasLocationPermission(context: Context): Boolean {
        val fine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val coarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    fun hasFineLocationPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    suspend fun fetchCurrentLocationSafely(context: Context): Result<DeviceLocationFix> {
        val appContext = context.applicationContext
        if (!hasLocationPermission(appContext)) {
            return Result.failure(
                SecurityException("Izin lokasi foreground belum diberikan."),
            )
        }

        return withContext(Dispatchers.IO) {
            val priority = if (hasFineLocationPermission(appContext)) {
                Priority.PRIORITY_HIGH_ACCURACY
            } else {
                Priority.PRIORITY_BALANCED_POWER_ACCURACY
            }

            // 1. FusedLocationProviderClient (utama)
            val fusedLocation: Location? = try {
                val client = LocationServices.getFusedLocationProviderClient(appContext)
                val cts = CancellationTokenSource()
                try {
                    withTimeout(timeoutMs) {
                        client.getCurrentLocation(priority, cts.token).await()
                            ?: client.lastLocation.await()
                    }
                } catch (ce: CancellationException) {
                    cts.cancel()
                    if (ce is TimeoutCancellationException) {
                        try {
                            client.lastLocation.await()
                        } catch (_: Throwable) {
                            null
                        }
                    } else {
                        throw ce
                    }
                } finally {
                    cts.cancel()
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Throwable) {
                null
            }

            // 2. Fallback lintas merek ke Android LocationManager (jika Fused tidak mengembalikan fix)
            val resolved = fusedLocation ?: queryLocationManagerLastKnown(appContext)
            if (resolved != null && isValidCoordinate(resolved.latitude, resolved.longitude)) {
                Result.success(
                    DeviceLocationFix(
                        latitude = resolved.latitude,
                        longitude = resolved.longitude,
                        accuracyMeters = resolved.accuracy.coerceAtLeast(0f),
                        provider = resolved.provider ?: "fused",
                        timestampMs = System.currentTimeMillis(),
                    ),
                )
            } else {
                Result.failure(
                    IllegalStateException(
                        "Lokasi GPS belum tersedia. Pastikan GPS perangkat aktif atau coba lagi di ruang terbuka.",
                    ),
                )
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun queryLocationManagerLastKnown(context: Context): Location? {
        return try {
            val manager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
                ?: return null
            val providers = listOf(
                LocationManager.GPS_PROVIDER,
                LocationManager.NETWORK_PROVIDER,
                LocationManager.PASSIVE_PROVIDER,
            )
            providers
                .mapNotNull { provider ->
                    try {
                        manager.getLastKnownLocation(provider)
                    } catch (_: Throwable) {
                        null
                    }
                }
                .maxByOrNull { it.time }
        } catch (_: Throwable) {
            null
        }
    }

    private fun isValidCoordinate(lat: Double, lng: Double): Boolean =
        !lat.isNaN() && !lng.isNaN() && lat in -90.0..90.0 && lng in -180.0..180.0

    companion object {
        fun requiredLocationPermissions(): Array<String> = arrayOf(
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION,
        )
    }
}
