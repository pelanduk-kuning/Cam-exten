package com.example.auth

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.MainActivity
import com.example.R
import com.example.ui.AuthRegistrationScreen
import com.example.ui.theme.MyApplicationTheme
import com.google.firebase.firestore.FirebaseFirestore

/**
 * Activity registrasi mandiri berbasis akun Google (Firebase Auth + Credential Manager + Firestore).
 *
 * Dapat digunakan langsung sebagai layar onboarding/registrasi terpisah atau dipanggil lewat Intent
 * dari modul lain. Saat registrasi/sinkronisasi profil berhasil, otomatis mengarahkan ke MainActivity.
 */
class RegistrationActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            MyApplicationTheme(darkTheme = true) {
                val registrationViewModel: RegistrationViewModel = viewModel(
                    key = "standalone_registration",
                    factory = viewModelFactory {
                        initializer {
                            val app = checkNotNull(this[APPLICATION_KEY])
                            val dbId = app.getString(R.string.firestore_database_id)
                            val db = FirebaseFirestore.getInstance(dbId)
                            RegistrationViewModel(GoogleRegistrationRepository(db))
                        }
                    },
                )

                val uiState by registrationViewModel.uiState.collectAsStateWithLifecycle()

                LaunchedEffect(uiState) {
                    if (uiState is RegistrationUiState.Success) {
                        startActivity(
                            Intent(this@RegistrationActivity, MainActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                            },
                        )
                        finish()
                    }
                }

                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    contentWindowInsets = WindowInsets.safeDrawing,
                ) { innerPadding ->
                    AuthRegistrationScreen(
                        uiState = uiState,
                        onGoogleSignInClick = {
                            registrationViewModel.startGoogleRegistration(this@RegistrationActivity)
                        },
                        onRetryClick = {
                            registrationViewModel.startGoogleRegistration(this@RegistrationActivity)
                        },
                        onSilentAuthSuccess = { uid ->
                            registrationViewModel.syncAuthenticatedUser(uid)
                        },
                        modifier = Modifier.padding(innerPadding),
                    )
                }
            }
        }
    }
}
