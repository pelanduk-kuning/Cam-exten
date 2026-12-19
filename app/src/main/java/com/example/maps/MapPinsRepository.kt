package com.example.maps

import android.content.Context
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Repositori lokal privat perangkat (SharedPreferences `MODE_PRIVATE`) untuk menyimpan
 * titik lokasi & geotag foto kamera secara langsung tanpa memerlukan login akun Google/Gmail.
 */
class MapPinsRepository(
    context: Context,
) {
    private val prefs = context.applicationContext.getSharedPreferences(
        PREFS_NAME,
        Context.MODE_PRIVATE,
    )

    private val lock = Any()
    private val _pins = MutableStateFlow(loadPinsFromDisk())

    fun observePins(): Flow<List<MapInspectionPin>> = _pins.asStateFlow()

    suspend fun createPin(
        title: String,
        note: String,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Double,
        source: MapPinSource,
        captureUri: String? = null,
    ): String = withContext(Dispatchers.IO) {
        val pinId = "pin_${UUID.randomUUID().toString().take(12)}"
        val cleanTitle = title.trim().ifBlank { "Titik Lokasi" }.take(120)
        val cleanNote = note.trim().take(300)
        val clampedLat = latitude.coerceIn(-90.0, 90.0)
        val clampedLng = longitude.coerceIn(-180.0, 180.0)
        val clampedAccuracy = accuracyMeters.coerceIn(0.0, 100000.0)
        val safeUri = captureUri?.trim()?.takeIf { it.isNotEmpty() }?.take(1000)

        val newPin = MapInspectionPin(
            id = pinId,
            title = cleanTitle,
            note = cleanNote,
            latitude = clampedLat,
            longitude = clampedLng,
            accuracyMeters = clampedAccuracy,
            source = source.wireValue,
            captureUri = safeUri,
            createdAtMs = System.currentTimeMillis(),
        )

        synchronized(lock) {
            val updated = (listOf(newPin) + _pins.value).take(MAX_PINS)
            persistPinsToDisk(updated)
            _pins.value = updated
        }
        pinId
    }

    suspend fun deletePin(pinId: String) = withContext(Dispatchers.IO) {
        synchronized(lock) {
            val updated = _pins.value.filterNot { it.id == pinId }
            persistPinsToDisk(updated)
            _pins.value = updated
        }
    }

    suspend fun clearAllPins() = withContext(Dispatchers.IO) {
        synchronized(lock) {
            prefs.edit().remove(KEY_PINS_JSON).apply()
            _pins.value = emptyList()
        }
    }

    private fun loadPinsFromDisk(): List<MapInspectionPin> {
        val raw = prefs.getString(KEY_PINS_JSON, null)?.trim().orEmpty()
        if (raw.isEmpty()) return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").trim()
                    if (id.isEmpty()) continue
                    add(
                        MapInspectionPin(
                            id = id,
                            title = obj.optString("title", "Titik Lokasi"),
                            note = obj.optString("note", ""),
                            latitude = obj.optDouble("latitude", 0.0),
                            longitude = obj.optDouble("longitude", 0.0),
                            accuracyMeters = obj.optDouble("accuracyMeters", 0.0),
                            source = obj.optString("source", MapPinSource.MANUAL_PIN.wireValue),
                            captureUri = obj.optString("captureUri", "").takeIf { it.isNotBlank() },
                            createdAtMs = obj.optLong("createdAtMs", 0L),
                        ),
                    )
                }
            }.sortedByDescending { it.createdAtMs }.take(MAX_PINS)
        } catch (_: Throwable) {
            emptyList()
        }
    }

    private fun persistPinsToDisk(pins: List<MapInspectionPin>) {
        val array = JSONArray()
        pins.forEach { pin ->
            val obj = JSONObject().apply {
                put("id", pin.id)
                put("title", pin.title)
                put("note", pin.note)
                put("latitude", pin.latitude)
                put("longitude", pin.longitude)
                put("accuracyMeters", pin.accuracyMeters)
                put("source", pin.source)
                if (!pin.captureUri.isNullOrBlank()) {
                    put("captureUri", pin.captureUri)
                }
                put("createdAtMs", pin.createdAtMs)
            }
            array.put(obj)
        }
        prefs.edit().putString(KEY_PINS_JSON, array.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "camext_local_map_pins"
        private const val KEY_PINS_JSON = "pins_json"
        private const val MAX_PINS = 50
    }
}
