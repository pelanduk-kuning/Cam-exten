package com.example.maps

import com.example.auth.OperationType
import com.example.auth.handleFirestoreError
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

/**
 * Repositori Cloud Firestore untuk menyimpan dan memantau titik lokasi / geotag foto
 * pada subkoleksi privat `/users/{uid}/map_pins/{pinId}`.
 *
 * Selalu menerima instance [FirebaseFirestore] bernama yang sudah dikonfigurasi dari `firestore_database_id`.
 */
class MapPinsRepository(
    private val firestore: FirebaseFirestore,
) {

    private fun userPinsCollection(uid: String) =
        firestore.collection(USERS_COLLECTION).document(uid).collection(MAP_PINS_COLLECTION)

    fun observeUserPins(uid: String): Flow<List<MapInspectionPin>> = callbackFlow {
        val path = "$USERS_COLLECTION/$uid/$MAP_PINS_COLLECTION"
        val registration = userPinsCollection(uid)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(MAX_PINS)
            .addSnapshotListener { snapshot, error ->
                if (error != null) {
                    close(IllegalStateException(handleFirestoreError(error, OperationType.LIST, path), error))
                    return@addSnapshotListener
                }
                val pins = snapshot?.documents?.mapNotNull { doc ->
                    try {
                        doc.toObject(
                            MapInspectionPin::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                        )
                    } catch (_: Throwable) {
                        null
                    }
                }.orEmpty()
                trySend(pins)
            }
        awaitClose { registration.remove() }
    }

    suspend fun createPin(
        uid: String,
        title: String,
        note: String,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Double,
        source: MapPinSource,
        captureUri: String? = null,
    ): String {
        val pinRef = userPinsCollection(uid).document()
        val path = "$USERS_COLLECTION/$uid/$MAP_PINS_COLLECTION/${pinRef.id}"
        val cleanTitle = title.trim().ifBlank { "Titik Lokasi" }.take(120)
        val cleanNote = note.trim().take(300)
        val clampedLat = latitude.coerceIn(-90.0, 90.0)
        val clampedLng = longitude.coerceIn(-180.0, 180.0)
        val clampedAccuracy = accuracyMeters.coerceIn(0.0, 100000.0)

        val payload = hashMapOf<String, Any>(
            "uid" to uid,
            "title" to cleanTitle,
            "note" to cleanNote,
            "latitude" to clampedLat,
            "longitude" to clampedLng,
            "accuracyMeters" to clampedAccuracy,
            "source" to source.wireValue,
            "createdAt" to FieldValue.serverTimestamp(),
        )
        captureUri?.trim()?.takeIf { it.isNotEmpty() }?.let { safeUri ->
            payload["captureUri"] = safeUri.take(1000)
        }

        try {
            pinRef.set(payload).await()
            return pinRef.id
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            throw IllegalStateException(handleFirestoreError(e, OperationType.CREATE, path), e)
        }
    }

    suspend fun deletePin(uid: String, pinId: String) {
        val path = "$USERS_COLLECTION/$uid/$MAP_PINS_COLLECTION/$pinId"
        try {
            userPinsCollection(uid).document(pinId).delete().await()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            throw IllegalStateException(handleFirestoreError(e, OperationType.DELETE, path), e)
        }
    }

    companion object {
        private const val USERS_COLLECTION = "users"
        private const val MAP_PINS_COLLECTION = "map_pins"
        private const val MAX_PINS = 50L
    }
}
