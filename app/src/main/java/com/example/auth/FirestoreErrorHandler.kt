package com.example.auth

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

/**
 * Pencatat error Cloud Firestore terstruktur (JSON) untuk diagnostik aturan keamanan
 * dan pesan error yang aman serta ramah pengguna.
 */
fun handleFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?,
): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val currentUser = try {
        Firebase.auth.currentUser
    } catch (_: Throwable) {
        null
    }

    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", provider.email)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("email", currentUser?.email)
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}

/**
 * Mengubah exception teknis Firestore/jaringan menjadi pesan yang mudah dipahami pengguna.
 */
fun mapFriendlyFirestoreError(exception: Throwable): String {
    val firestoreException = generateSequence(exception) { it.cause }
        .filterIsInstance<FirebaseFirestoreException>()
        .firstOrNull()

    return when (firestoreException?.code) {
        FirebaseFirestoreException.Code.PERMISSION_DENIED ->
            "Akses ditolak (PERMISSION_DENIED). Pastikan akun Google Anda aktif dan aturan Firestore mengizinkan pemilik UID ini."
        FirebaseFirestoreException.Code.UNAVAILABLE ->
            "Layanan Cloud Firestore tidak dapat dijangkau. Periksa koneksi internet Anda lalu coba lagi."
        FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ->
            "Waktu koneksi ke server habis. Silakan coba beberapa saat lagi."
        FirebaseFirestoreException.Code.UNAUTHENTICATED ->
            "Sesi autentikasi Google telah berakhir. Silakan masuk ulang."
        FirebaseFirestoreException.Code.RESOURCE_EXHAUSTED ->
            "Kuota harian Firestore telah tercapai. Kuota akan direset keesokan harinya."
        else -> exception.localizedMessage?.takeIf { it.isNotBlank() }
            ?: "Terjadi kesalahan saat menyinkronkan profil pengguna."
    }
}
