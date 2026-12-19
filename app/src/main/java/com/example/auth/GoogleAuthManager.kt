package com.example.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

sealed interface GoogleSignInOutcome {
    data class Authenticated(val user: FirebaseUser) : GoogleSignInOutcome
    data object Cancelled : GoogleSignInOutcome
    data class NoGoogleAccount(val message: String) : GoogleSignInOutcome
    data class Failed(val message: String) : GoogleSignInOutcome
}

/**
 * Helper autentikasi akun Google resmi berbasis Jetpack Credential Manager + Firebase Auth.
 *
 * Prinsip keamanan & kompatibilitas API 36:
 * - Hanya memakai satu opsi kredensial per GetCredentialRequest:
 *   - `GetSignInWithGoogleOption` untuk tombol registrasi/login interaktif.
 *   - `GetGoogleIdOption` khusus untuk auto sign-in senyap saat aplikasi dibuka.
 * - Tidak pernah meminta/menyimpan password Gmail pengguna.
 * - Mengambil Web Client ID otomatis dari `R.string.default_web_client_id` (generated oleh
 *   Google Services Plugin dari `app/google-services.json`).
 */
object GoogleAuthManager {

    private const val TAG = "Auth"

    private tailrec fun Context?.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    /**
     * Auto sign-in senyap saat startup untuk akun Google yang sudah pernah diotorisasi.
     * Jika tidak ada akun tersimpan, tidak menampilkan error dan pengguna tetap dapat menekan
     * tombol interaktif "Daftar / Masuk dengan Google".
     */
    suspend fun attemptSilentAutoSignIn(context: Context): FirebaseUser? {
        Firebase.auth.currentUser?.let { return it }
        val activity = context.findActivity() ?: return null
        val webClientId = resolveWebClientId(context) ?: return null

        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(webClientId)
            .setAutoSelectEnabled(true)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        return try {
            val credentialManager = CredentialManager.create(activity)
            val result = credentialManager.getCredential(activity, request)
            signInFirebaseWithCredential(result.credential)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Alur interaktif pemilihan akun Google (mendukung akun Gmail baru maupun yang sudah terdaftar).
     */
    suspend fun signInInteractive(context: Context): GoogleSignInOutcome {
        val activity = context.findActivity()
            ?: return GoogleSignInOutcome.Failed("Konteks Activity tidak ditemukan untuk membuka dialog Google.")

        val webClientId = resolveWebClientId(context)
            ?: return GoogleSignInOutcome.Failed(
                "Konfigurasi Google Sign-In belum lengkap (default_web_client_id tidak ditemukan di google-services.json).",
            )

        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = webClientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        return try {
            val credentialManager = CredentialManager.create(activity)
            val response = credentialManager.getCredential(activity, request)
            val user = signInFirebaseWithCredential(response.credential)
            if (user != null) {
                GoogleSignInOutcome.Authenticated(user)
            } else {
                GoogleSignInOutcome.Failed("Token ID Google tidak valid atau tidak dikenali.")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w(TAG, "Google Sign-In flow cancelled or dismissed: ${e.message}", e)
            GoogleSignInOutcome.Cancelled
        } catch (e: NoCredentialException) {
            Log.w(TAG, "Tidak ada akun Google tersedia di perangkat: ${e.message}", e)
            GoogleSignInOutcome.NoGoogleAccount(
                "Belum ada akun Google yang aktif di perangkat ini. Tambahkan akun Google di Pengaturan perangkat terlebih dahulu.",
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: GetCredentialException) {
            Log.e(TAG, "Google Sign-In Credential Manager gagal", e)
            GoogleSignInOutcome.Failed(
                e.localizedMessage ?: "Gagal mengambil kredensial akun Google.",
            )
        } catch (e: Exception) {
            Log.e(TAG, "Google Sign-In ke Firebase Auth gagal", e)
            GoogleSignInOutcome.Failed(
                e.localizedMessage ?: "Autentikasi ke Firebase Auth gagal. Periksa koneksi internet Anda.",
            )
        }
    }

    /**
     * Keluar dari sesi secara aman (membersihkan Credential Manager state sebelum Firebase signOut)
     * di dalam NonCancellable agar perpindahan UI tidak memutus proses pembersihan sesi.
     */
    suspend fun signOut(context: Context) {
        withContext(NonCancellable) {
            try {
                val credentialManager = CredentialManager.create(context.applicationContext)
                credentialManager.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w(TAG, "Gagal membersihkan state Credential Manager: ${e.message}")
            } finally {
                Firebase.auth.signOut()
            }
        }
    }

    private suspend fun signInFirebaseWithCredential(
        credential: androidx.credentials.Credential,
    ): FirebaseUser? {
        if (credential is CustomCredential &&
            credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
        ) {
            val googleIdToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
            val firebaseCredential = GoogleAuthProvider.getCredential(googleIdToken, null)
            val authResult = Firebase.auth.signInWithCredential(firebaseCredential).await()
            return authResult.user
        }
        return null
    }

    private fun resolveWebClientId(context: Context): String? = try {
        context.getString(R.string.default_web_client_id).takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }
}
