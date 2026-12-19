package com.example.auth

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

enum class RegistrationStatus {
    ACTIVE,
    COMPLETED;

    companion object {
        fun fromRaw(raw: String?): RegistrationStatus =
            entries.firstOrNull { it.name == raw } ?: ACTIVE
    }
}

/**
 * Model dokumen profil registrasi pengguna di Cloud Firestore (`/users/{userId}`).
 *
 * - Memakai @Keep dan @IgnoreExtraProperties agar aman terhadap R8/ProGuard dan perubahan skema.
 * - Memakai @DocumentId pada `id` (tidak pernah ditulis ke payload Map/rules).
 * - Timestamp bersifat nullable (`Timestamp?`) dengan @ServerTimestamp + ServerTimestampBehavior.ESTIMATE.
 */
@Keep
@IgnoreExtraProperties
data class UserRegistrationProfile(
    @DocumentId val id: String = "",
    val uid: String = "",
    val email: String = "",
    val displayName: String = "",
    val photoUrl: String? = null,
    val authProvider: String = "google.com",
    val registrationStatus: String = RegistrationStatus.ACTIVE.name,
    val loginCount: Long = 1L,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val lastLoginAt: Timestamp? = null,
) {
    val parsedStatus: RegistrationStatus
        get() = RegistrationStatus.fromRaw(registrationStatus)
}

data class RegistrationSyncResult(
    val profile: UserRegistrationProfile,
    val newlyRegistered: Boolean,
)
