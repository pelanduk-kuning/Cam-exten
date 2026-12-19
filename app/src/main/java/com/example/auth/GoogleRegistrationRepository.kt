package com.example.auth

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

/**
 * Repositori Cloud Firestore untuk registrasi & profil pengguna akun Google (`/users/{uid}`).
 *
 * - WAJIB menggunakan named database `R.string.firestore_database_id` (bukan `(default)`).
 * - Memvalidasi konsistensi `uid` terhadap `Firebase.auth.currentUser?.uid` pada setiap operasi
 *   agar sesi lintas akun tidak pernah tertukar.
 * - Menggunakan `FieldValue.serverTimestamp()` dan `ServerTimestampBehavior.ESTIMATE`.
 * - Menangani seluruh error Firestore via `handleFirestoreError()` dan mengembalikan `Result<T>`.
 */
class GoogleRegistrationRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth,
) {
    constructor(context: Context) : this(
        db = FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id),
        ),
    )

    private fun requireAuthenticatedUser(): FirebaseUser {
        val user = auth.currentUser
            ?: throw IllegalStateException("Pengguna harus masuk dengan akun Google terlebih dahulu.")
        check(user.uid.isNotBlank()) { "UID autentikasi tidak valid." }
        return user
    }

    /**
     * Sinkronisasi profil setelah Google Sign-In:
     * - Jika dokumen `/users/{uid}` belum ada -> otomatis membuat profil registrasi baru.
     * - Jika dokumen sudah ada -> memperbarui `lastLoginAt`, `loginCount`, dan info profil terbaru
     *   tanpa mengubah field imutabel (`uid`, `authProvider`, `createdAt`).
     */
    suspend fun syncOrRegisterGoogleUser(expectedUid: String): Result<RegistrationSyncResult> {
        val currentUser = try {
            requireAuthenticatedUser()
        } catch (e: Exception) {
            return Result.failure(e)
        }

        if (currentUser.uid != expectedUid) {
            return Result.failure(
                IllegalStateException("Ketidaksesuaian UID sesi terdeteksi. Silakan masuk ulang."),
            )
        }

        val uid = currentUser.uid
        val docRef = db.collection(COLLECTION_USERS).document(uid)
        val docPath = docRef.path

        val email = currentUser.email?.trim().orEmpty()
        if (email.length !in 3..320) {
            return Result.failure(
                IllegalArgumentException("Akun Google tidak menyertakan alamat email yang valid."),
            )
        }
        val safeDisplayName = currentUser.displayName?.trim().orEmpty().take(120)
        val safePhotoUrl = currentUser.photoUrl?.toString()?.trim()?.takeIf { it.isNotBlank() && it.length <= 1000 }

        var operation = OperationType.GET
        return try {
            val existingSnapshot = docRef.get().await()

            if (!existingSnapshot.exists()) {
                operation = OperationType.CREATE
                val createPayload = mutableMapOf<String, Any>(
                    "uid" to uid,
                    "email" to email,
                    "displayName" to safeDisplayName,
                    "authProvider" to "google.com",
                    "registrationStatus" to RegistrationStatus.ACTIVE.name,
                    "loginCount" to 1L,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "lastLoginAt" to FieldValue.serverTimestamp(),
                )
                if (safePhotoUrl != null) {
                    createPayload["photoUrl"] = safePhotoUrl
                }
                docRef.set(createPayload).await()

                val createdProfile = docRef.get().await().toObject(
                    UserRegistrationProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                ) ?: UserRegistrationProfile(
                    id = uid,
                    uid = uid,
                    email = email,
                    displayName = safeDisplayName,
                    photoUrl = safePhotoUrl,
                    authProvider = "google.com",
                    registrationStatus = RegistrationStatus.ACTIVE.name,
                    loginCount = 1L,
                )

                Result.success(
                    RegistrationSyncResult(
                        profile = createdProfile,
                        newlyRegistered = true,
                    ),
                )
            } else {
                operation = OperationType.UPDATE
                val updatePayload = mutableMapOf<String, Any>(
                    "email" to email,
                    "lastLoginAt" to FieldValue.serverTimestamp(),
                    "loginCount" to FieldValue.increment(1L),
                )
                if (safeDisplayName.isNotBlank()) {
                    val existingName = existingSnapshot.getString("displayName").orEmpty()
                    if (existingName.isBlank()) {
                        updatePayload["displayName"] = safeDisplayName
                    }
                }
                if (safePhotoUrl != null) {
                    updatePayload["photoUrl"] = safePhotoUrl
                }
                docRef.update(updatePayload).await()

                val updatedProfile = docRef.get().await().toObject(
                    UserRegistrationProfile::class.java,
                    DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                ) ?: UserRegistrationProfile(
                    id = uid,
                    uid = uid,
                    email = email,
                    displayName = safeDisplayName,
                    photoUrl = safePhotoUrl,
                )

                Result.success(
                    RegistrationSyncResult(
                        profile = updatedProfile,
                        newlyRegistered = false,
                    ),
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, operation, docPath)
            Result.failure(e)
        }
    }

    /**
     * Observasi profil pengguna secara real-time dari `/users/{userId}` dengan estimasi server timestamp.
     */
    fun observeUserProfile(userId: String): Flow<UserRegistrationProfile?> = flow {
        val currentUser = requireAuthenticatedUser()
        check(currentUser.uid == userId) { "Akses lintas UID ditolak." }
        val docRef = db.collection(COLLECTION_USERS).document(userId)
        val path = docRef.path

        emitAll(
            docRef.snapshots()
                .map { snapshot ->
                    if (snapshot.exists()) {
                        snapshot.toObject(
                            UserRegistrationProfile::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE,
                        )
                    } else {
                        null
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                },
        )
    }

    /**
     * Memperbarui nama tampilan & menandai status registrasi sebagai COMPLETED secara parsial.
     */
    suspend fun updateDisplayName(userId: String, newDisplayName: String): Result<Unit> {
        val cleanName = newDisplayName.trim()
        if (cleanName.isBlank() || cleanName.length > 120) {
            return Result.failure(
                IllegalArgumentException("Nama tampilan harus terdiri dari 1 hingga 120 karakter."),
            )
        }

        val docPath = "$COLLECTION_USERS/$userId"
        return try {
            val currentUser = requireAuthenticatedUser()
            check(currentUser.uid == userId) { "Sesi pengguna berubah; pembaruan lintas akun ditolak." }

            db.collection(COLLECTION_USERS)
                .document(userId)
                .update(
                    mapOf(
                        "displayName" to cleanName,
                        "registrationStatus" to RegistrationStatus.COMPLETED.name,
                        "lastLoginAt" to FieldValue.serverTimestamp(),
                    ),
                )
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    companion object {
        const val COLLECTION_USERS = "users"
    }
}
