package com.example.auth

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch

/**
 * State UI terstruktur untuk proses registrasi & login akun Google.
 */
sealed interface RegistrationUiState {
    data object Idle : RegistrationUiState

    data class Loading(
        val message: String = "Menghubungkan akun Google & menyinkronkan profil...",
    ) : RegistrationUiState

    data class Success(
        val profile: UserRegistrationProfile,
        val newlyRegistered: Boolean,
        val statusMessage: String,
    ) : RegistrationUiState

    data class Error(
        val message: String,
        val canRetry: Boolean = true,
    ) : RegistrationUiState
}

/**
 * ViewModel registrasi pengguna berbasis akun Google + Cloud Firestore.
 *
 * - Dikonstruksi via `viewModelFactory` (dengan `key = uid` saat pengguna masuk) agar
 *   peralihan akun selalu membuat state bersih tanpa kebocoran listener.
 * - Mengelola transisi `Idle`, `Loading`, `Success`, dan `Error` tanpa memblokir main thread.
 */
class RegistrationViewModel(
    private val repository: GoogleRegistrationRepository,
    private val scopedUserId: String? = null,
    private val autoSyncAfterInteractiveAuth: Boolean = true,
) : ViewModel() {

    private val _uiState = MutableStateFlow<RegistrationUiState>(RegistrationUiState.Idle)
    val uiState: StateFlow<RegistrationUiState> = _uiState.asStateFlow()

    private val _isUpdatingProfile = MutableStateFlow(false)
    val isUpdatingProfile: StateFlow<Boolean> = _isUpdatingProfile.asStateFlow()

    private var profileObserveJob: Job? = null
    private var syncJob: Job? = null
    private var syncInFlightUid: String? = null
    private var lastNewlyRegisteredFlag: Boolean = false

    init {
        if (!scopedUserId.isNullOrBlank()) {
            syncAuthenticatedUser(scopedUserId)
        }
    }

    /**
     * Memulai alur registrasi/login interaktif Google via Credential Manager, lalu menyinkronkan
     * dokumen profil pengguna ke Cloud Firestore.
     */
    fun startGoogleRegistration(context: Context) {
        if (_uiState.value is RegistrationUiState.Loading) return

        viewModelScope.launch {
            _uiState.value = RegistrationUiState.Loading("Membuka dialog pemilihan akun Google...")
            when (val outcome = GoogleAuthManager.signInInteractive(context)) {
                is GoogleSignInOutcome.Authenticated -> {
                    if (autoSyncAfterInteractiveAuth) {
                        syncAuthenticatedUser(outcome.user.uid)
                    } else {
                        _uiState.value = RegistrationUiState.Loading(
                            "Akun Google terverifikasi. Memuat profil & ruang kerja...",
                        )
                    }
                }

                is GoogleSignInOutcome.Cancelled -> {
                    _uiState.value = RegistrationUiState.Idle
                }

                is GoogleSignInOutcome.NoGoogleAccount -> {
                    _uiState.value = RegistrationUiState.Error(
                        message = outcome.message,
                        canRetry = true,
                    )
                }

                is GoogleSignInOutcome.Failed -> {
                    _uiState.value = RegistrationUiState.Error(
                        message = outcome.message,
                        canRetry = true,
                    )
                }
            }
        }
    }

    /**
     * Menyinkronkan profil pengguna terautentikasi ke Firestore (`/users/{uid}`):
     * otomatis mendaftarkan profil baru bila belum ada, atau memperbarui `lastLoginAt` bila sudah ada.
     */
    fun syncAuthenticatedUser(uid: String) {
        if (uid.isBlank()) {
            _uiState.value = RegistrationUiState.Error("UID akun Google tidak valid.", canRetry = true)
            return
        }
        if (syncJob?.isActive == true && syncInFlightUid == uid) {
            return
        }

        syncJob?.cancel()
        syncInFlightUid = uid
        syncJob = viewModelScope.launch {
            try {
                _uiState.value = RegistrationUiState.Loading("Menyinkronkan profil registrasi di Cloud Firestore...")
                val result = repository.syncOrRegisterGoogleUser(uid)
                result.onSuccess { syncResult ->
                    lastNewlyRegisteredFlag = syncResult.newlyRegistered
                    val msg = if (syncResult.newlyRegistered) {
                        "Registrasi akun Google berhasil! Profil baru tersimpan di Cloud Firestore."
                    } else {
                        "Selamat datang kembali! Profil terverifikasi dimuat dari Cloud Firestore."
                    }
                    _uiState.value = RegistrationUiState.Success(
                        profile = syncResult.profile,
                        newlyRegistered = syncResult.newlyRegistered,
                        statusMessage = msg,
                    )
                    observeProfileRealtime(uid)
                }.onFailure { err ->
                    _uiState.value = RegistrationUiState.Error(
                        message = mapFriendlyFirestoreError(err),
                        canRetry = true,
                    )
                }
            } finally {
                if (syncInFlightUid == uid) {
                    syncInFlightUid = null
                }
            }
        }
    }

    /**
     * Memperbarui nama tampilan profil dan menandai status registrasi sebagai COMPLETED.
     */
    fun updateDisplayName(newName: String) {
        val uid = scopedUserId ?: Firebase.auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            _uiState.value = RegistrationUiState.Error("Sesi pengguna tidak ditemukan. Silakan masuk ulang.")
            return
        }

        viewModelScope.launch {
            _isUpdatingProfile.value = true
            val result = repository.updateDisplayName(uid, newName)
            _isUpdatingProfile.value = false
            result.onFailure { err ->
                _uiState.value = RegistrationUiState.Error(
                    message = mapFriendlyFirestoreError(err),
                    canRetry = true,
                )
            }
        }
    }

    /**
     * Mencoba ulang sinkronisasi Firestore jika terjadi error jaringan/izin sementara.
     */
    fun retrySync() {
        val uid = scopedUserId ?: Firebase.auth.currentUser?.uid
        if (!uid.isNullOrBlank()) {
            syncAuthenticatedUser(uid)
        } else {
            _uiState.value = RegistrationUiState.Idle
        }
    }

    /**
     * Keluar dari sesi secara aman: hentikan listener Firestore sebelum `clearCredentialState` & `signOut`.
     */
    fun signOut(context: Context, onSignedOut: () -> Unit = {}) {
        stopProfileObserver()
        viewModelScope.launch {
            GoogleAuthManager.signOut(context)
            _uiState.value = RegistrationUiState.Idle
            onSignedOut()
        }
    }

    private fun observeProfileRealtime(uid: String) {
        stopProfileObserver()
        profileObserveJob = viewModelScope.launch {
            repository.observeUserProfile(uid)
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val rootError = firestoreError ?: error
                    Log.w(TAG, "Gagal mengamati profil real-time", rootError)
                    _uiState.value = RegistrationUiState.Error(
                        message = mapFriendlyFirestoreError(rootError),
                        canRetry = true,
                    )
                }
                .collect { profile ->
                    if (profile != null) {
                        val currentMsg = (_uiState.value as? RegistrationUiState.Success)?.statusMessage
                            ?: "Profil tersinkronisasi dengan Cloud Firestore."
                        _uiState.value = RegistrationUiState.Success(
                            profile = profile,
                            newlyRegistered = lastNewlyRegisteredFlag,
                            statusMessage = currentMsg,
                        )
                    }
                }
        }
    }

    private fun stopProfileObserver() {
        syncJob?.cancel()
        syncJob = null
        syncInFlightUid = null
        profileObserveJob?.cancel()
        profileObserveJob = null
    }

    override fun onCleared() {
        stopProfileObserver()
        super.onCleared()
    }

    companion object {
        private const val TAG = "RegistrationVM"
    }
}
