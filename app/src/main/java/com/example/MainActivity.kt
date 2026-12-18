package com.example

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialException
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import com.example.ui.AppTab
import com.example.ui.AuditReportScreen
import com.example.ui.CameraExtensionsViewModel
import com.example.ui.CameraWorkspaceScreen
import com.example.ui.PermissionSnapshot
import com.example.ui.RemoteSupportScreen
import com.example.ui.RemoteSupportViewModel
import com.example.ui.ServiceDiagnosticsScreen
import com.example.ui.theme.MyApplicationTheme
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

/**
 * MainActivity modern berbasis Jetpack Compose & CameraX.
 *
 * - Meminta runtime permission CAMERA + READ_MEDIA_IMAGES/READ_EXTERNAL_STORAGE untuk tab Kamera,
 *   serta CAMERA + POST_NOTIFICATIONS dengan rationale eksplisit untuk tab Remote Support.
 * - Mendukung kontrol Start, Mute/Pause, dan Stop langsung yang tersinkronisasi dengan
 *   CameraStreamForegroundService.
 * - Mendukung registrasi/login akun Google (Credential Manager + Firebase Auth).
 * - Responsif untuk ponsel (NavigationBar) maupun tablet/foldable (NavigationRail).
 */
class MainActivity : ComponentActivity() {

    private val cameraViewModel: CameraExtensionsViewModel by viewModels()
    private val remoteViewModel: RemoteSupportViewModel by viewModels()

    private val auth: FirebaseAuth by lazy { FirebaseAuth.getInstance() }
    private val credentialManager: CredentialManager by lazy { CredentialManager.create(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            MyApplicationTheme(darkTheme = true) {
                CamExtAppRoot(
                    cameraViewModel = cameraViewModel,
                    remoteViewModel = remoteViewModel,
                    onOpenSettings = { openApplicationSettings() },
                    onSignInWithGoogle = { webClientId, onSuccess ->
                        signInWithGoogle(webClientId = webClientId, onSuccess = onSuccess)
                    },
                )
            }
        }
    }

    /**
     * Memicu dialog pemilihan akun Google lalu melakukan sign-in / registrasi ke Firebase Auth.
     * Ganti webClientId dengan Web Client ID dari Firebase / Google Cloud Console proyek Anda.
     */
    fun signInWithGoogle(
        webClientId: String,
        onSuccess: (uid: String, email: String?) -> Unit = { _, _ -> },
    ) {
        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(false) // false agar akun Gmail baru juga bisa mendaftar
            .setServerClientId(webClientId)
            .setAutoSelectEnabled(false)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        lifecycleScope.launch {
            try {
                val result = credentialManager.getCredential(
                    context = this@MainActivity,
                    request = request,
                )
                val credential = result.credential
                if (credential is GoogleIdTokenCredential) {
                    val firebaseCredential = GoogleAuthProvider.getCredential(credential.idToken, null)
                    val authResult = auth.signInWithCredential(firebaseCredential).await()
                    val user = authResult.user

                    if (user != null) {
                        Toast.makeText(
                            this@MainActivity,
                            "Terhubung: ${user.email ?: user.uid}",
                            Toast.LENGTH_SHORT,
                        ).show()
                        onSuccess(user.uid, user.email)
                    } else {
                        Toast.makeText(
                            this@MainActivity,
                            "Autentikasi berhasil tetapi data pengguna kosong.",
                            Toast.LENGTH_LONG,
                        ).show()
                    }
                } else {
                    Toast.makeText(
                        this@MainActivity,
                        "Kredensial Google tidak dikenali.",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            } catch (e: GetCredentialException) {
                Toast.makeText(
                    this@MainActivity,
                    "Login/registrasi Google dibatalkan atau gagal: ${e.localizedMessage}",
                    Toast.LENGTH_LONG,
                ).show()
            } catch (e: Exception) {
                Toast.makeText(
                    this@MainActivity,
                    "Gagal masuk ke Firebase Auth: ${e.localizedMessage}",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    private fun openApplicationSettings() {
        val intent = Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", packageName, null),
        )
        startActivity(intent)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CamExtAppRoot(
    cameraViewModel: CameraExtensionsViewModel,
    remoteViewModel: RemoteSupportViewModel,
    onOpenSettings: () -> Unit,
    onSignInWithGoogle: (webClientId: String, onSuccess: (uid: String, email: String?) -> Unit) -> Unit = { _, _ -> },
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by cameraViewModel.uiState.collectAsStateWithLifecycle()
    val remoteUiState by remoteViewModel.uiState.collectAsStateWithLifecycle()

    // Launcher runtime permission untuk tab Kamera Extensions
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grantMap ->
        cameraViewModel.onPermissionRequestResult(grantMap)
        remoteViewModel.refreshPermissions(context)
    }

    // Launcher runtime permission eksplisit untuk tab Remote Support (CAMERA + POST_NOTIFICATIONS)
    val remotePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grantMap ->
        remoteViewModel.onPermissionResult(context, grantMap)
        cameraViewModel.refreshPermissions(context)
    }

    // Zero-permission Android Photo Picker untuk melihat/memilih foto dari galeri sistem
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            cameraViewModel.onPhotoCaptured("Gambar dipilih via Photo Picker: $uri")
        }
    }

    LaunchedEffect(Unit) {
        cameraViewModel.refreshPermissions(context)
        remoteViewModel.refreshPermissions(context)
        cameraViewModel.runSafeCompatibilityProbe(context)
    }

    // Sinkronkan ulang izin saat kembali dari Pengaturan sistem (termasuk deteksi pencabutan izin)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                cameraViewModel.refreshPermissions(context)
                remoteViewModel.refreshPermissions(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler(enabled = uiState.activeTab != AppTab.CAMERA) {
        cameraViewModel.selectTab(AppTab.CAMERA)
    }

    val navItems = listOf(
        Triple(AppTab.CAMERA, stringResource(R.string.nav_camera), Icons.Filled.CameraAlt to Icons.Outlined.CameraAlt),
        Triple(AppTab.REMOTE, stringResource(R.string.nav_remote), Icons.Filled.Sensors to Icons.Outlined.Sensors),
        Triple(AppTab.SERVICE, stringResource(R.string.nav_service), Icons.Filled.Security to Icons.Outlined.Security),
        Triple(AppTab.AUDIT, stringResource(R.string.nav_audit), Icons.Filled.FactCheck to Icons.Outlined.FactCheck),
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets.safeDrawing,
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge,
                            )
                            Text(
                                text = stringResource(R.string.app_subtitle),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onBackground,
                    ),
                )
            },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        navItems.forEach { (tab, label, icons) ->
                            val selected = uiState.activeTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { cameraViewModel.selectTab(tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) icons.first else icons.second,
                                        contentDescription = label,
                                    )
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}"),
                            )
                        }
                    }
                }
            },
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
            ) {
                if (useRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surface,
                    ) {
                        navItems.forEach { (tab, label, icons) ->
                            val selected = uiState.activeTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { cameraViewModel.selectTab(tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) icons.first else icons.second,
                                        contentDescription = label,
                                    )
                                },
                                label = { Text(label) },
                                modifier = Modifier.testTag("rail_${tab.name.lowercase()}"),
                            )
                        }
                    }
                }

                when (uiState.activeTab) {
                    AppTab.CAMERA -> CameraWorkspaceScreen(
                        uiState = uiState,
                        onRequestPermissions = {
                            cameraPermissionLauncher.launch(PermissionSnapshot.requiredPermissions())
                        },
                        onOpenAppSettings = onOpenSettings,
                        onSelectExtensionMode = cameraViewModel::selectExtensionMode,
                        onToggleLens = cameraViewModel::toggleLensFacing,
                        onOpenGalleryPicker = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        onCameraBound = cameraViewModel::updateCameraBindingResult,
                        onStartCapture = { cameraViewModel.setCapturing(true) },
                        onCaptureFinished = cameraViewModel::onPhotoCaptured,
                        modifier = Modifier.weight(1f),
                    )

                    AppTab.REMOTE -> RemoteSupportScreen(
                        uiState = remoteUiState,
                        onOpenRationale = remoteViewModel::openRationaleDialog,
                        onDismissRationale = remoteViewModel::dismissRationaleDialog,
                        onConfirmPermissionRequest = {
                            remoteViewModel.dismissRationaleDialog()
                            remotePermissionLauncher.launch(RemoteSupportViewModel.requiredRemotePermissions())
                        },
                        onOpenSettings = onOpenSettings,
                        onEndpointChange = remoteViewModel::updateEndpointUrl,
                        onSessionIdChange = remoteViewModel::updateSessionId,
                        onBearerTokenChange = remoteViewModel::updateBearerToken,
                        onConsentChange = remoteViewModel::setUserConsent,
                        onStartSession = { remoteViewModel.startRemoteSession(context) },
                        onToggleMutePause = { remoteViewModel.toggleMutePause(context) },
                        onStopSession = { remoteViewModel.stopRemoteSession(context) },
                        modifier = Modifier.weight(1f),
                    )

                    AppTab.SERVICE -> ServiceDiagnosticsScreen(
                        uiState = uiState,
                        onBindService = { cameraViewModel.bindExtensionsService(context) },
                        onUnbindService = cameraViewModel::unbindExtensionsService,
                        onRunProbe = { cameraViewModel.runSafeCompatibilityProbe(context) },
                        modifier = Modifier.weight(1f),
                    )

                    AppTab.AUDIT -> AuditReportScreen(
                        uiState = uiState,
                        onSelectFilter = cameraViewModel::selectAuditFilter,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
