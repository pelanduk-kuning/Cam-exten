package com.example.maps

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import java.util.Locale

data class GeoPoint(
    val latitude: Double,
    val longitude: Double,
)

enum class RadarOverlayStyle(val label: String) {
    TACTICAL("Radar"),
    GRID("Grid"),
    HIGH_CONTRAST("Kontras"),
}

enum class MapPinSource(val wireValue: String, val badge: String) {
    CAMERA_GEOTAG("CAMERA_GEOTAG", "Geotag Kamera"),
    MANUAL_PIN("MANUAL_PIN", "Pin Manual"),
    REMOTE_INSPECTION("REMOTE_INSPECTION", "Inspeksi Remote");

    companion object {
        fun fromRaw(raw: String?): MapPinSource =
            entries.firstOrNull { it.wireValue.equals(raw, ignoreCase = true) } ?: MANUAL_PIN
    }
}

@Keep
@IgnoreExtraProperties
data class MapInspectionPin(
    @DocumentId
    val id: String = "",
    val uid: String = "",
    val title: String = "",
    val note: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
    val accuracyMeters: Double = 0.0,
    val source: String = MapPinSource.MANUAL_PIN.wireValue,
    val captureUri: String? = null,
    @ServerTimestamp
    val createdAt: Timestamp? = null,
) {
    val parsedSource: MapPinSource get() = MapPinSource.fromRaw(source)

    val formattedCoordinates: String
        get() = String.format(Locale.US, "%.5f, %.5f", latitude, longitude)
}

data class DeviceLocationFix(
    val latitude: Double,
    val longitude: Double,
    val accuracyMeters: Float,
    val provider: String,
    val timestampMs: Long = System.currentTimeMillis(),
) {
    val formattedCoordinates: String
        get() = String.format(Locale.US, "%.5f, %.5f", latitude, longitude)
}

/**
 * Helper zero-key untuk meluncurkan Google Maps eksternal (skema geo: atau fallback HTTPS)
 * tanpa memerlukan API key Google Maps yang ditanam di dalam APK.
 */
object GoogleMapsHelper {

    private const val GOOGLE_MAPS_PACKAGE = "com.google.android.apps.maps"

    fun buildGeoIntent(latitude: Double, longitude: Double, label: String): Intent {
        val encodedLabel = Uri.encode(label.ifBlank { "Lokasi CamExt Lab" })
        val geoUri = Uri.parse(
            String.format(Locale.US, "geo:%.6f,%.6f?q=%.6f,%.6f(%s)", latitude, longitude, latitude, longitude, encodedLabel),
        )
        return Intent(Intent.ACTION_VIEW, geoUri)
    }

    fun buildWebFallbackIntent(latitude: Double, longitude: Double): Intent {
        val webUri = Uri.parse(
            String.format(Locale.US, "https://www.google.com/maps/search/?api=1&query=%.6f,%.6f", latitude, longitude),
        )
        return Intent(Intent.ACTION_VIEW, webUri)
    }

    fun openInGoogleMaps(
        context: Context,
        latitude: Double,
        longitude: Double,
        label: String,
    ): Boolean {
        return try {
            val mapsIntent = buildGeoIntent(latitude, longitude, label).apply {
                setPackage(GOOGLE_MAPS_PACKAGE)
            }
            if (mapsIntent.resolveActivity(context.packageManager) != null) {
                context.startActivity(mapsIntent)
                return true
            }

            val genericGeoIntent = buildGeoIntent(latitude, longitude, label)
            if (genericGeoIntent.resolveActivity(context.packageManager) != null) {
                context.startActivity(genericGeoIntent)
                return true
            }

            context.startActivity(buildWebFallbackIntent(latitude, longitude))
            true
        } catch (_: Throwable) {
            false
        }
    }
}
