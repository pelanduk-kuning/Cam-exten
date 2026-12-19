package com.example

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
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
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Sensors
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.FactCheck
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.auth.GoogleRegistrationRepository
import com.example.auth.RegistrationUiState
import com.example.auth.RegistrationViewModel
import com.example.maps.GoogleMapsHelper
import com.example.maps.LocationTracker
import com.example.maps.MapPinsRepository
import com.example.maps.MapPinsViewModel
import com.example.ui.AccountProfileBottomSheet
import com.example.ui.AppTab
import com.example.ui.AuditReportScreen
import com.example.ui.AuthRegistrationScreen
import com.example.ui.CameraExtensionsViewModel
import com.example.ui.CameraWorkspaceScreen
import com.example.ui.GoogleMapScreen
import com.example.ui.PermissionSnapshot
import com.example.ui.RemoteSupportScreen
import com.example.ui.RemoteSupportViewModel
import com.example.ui.ServiceDiagnosticsScreen
import com.example.ui.theme.MyApplicationTheme
import com.example.universalcameraextensions.localcamera.IntegratedCaptureItem
import com.example.universalcameraextensions.localcamera.LocalCameraIntegrationHub
import com.example.universalcameraextensions.localcamera.LocalCameraIntentContract
import com.example.universalcameraextensions.localcamera.LocalCameraSystemObserver
import com.example.universalcameraextensions.localcamera.LocalCaptureSource
import com.example.universalcameraextensions.remote.CameraStreamForegroundService
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FirebaseFirestore
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * MainActivity modern berbasis Jetpack Compose, CameraX, Firebase Auth (Google Sign-In),
 * dan Cloud Firestore.
 *
 * - Menggerbang fitur utama di belakang autentikasi Google resmi (`FirebaseAuth.authStateFlow()`),
 *   lalu mengisolasi state dan listener Firestore per-UID menggunakan `key(user.uid)`.
 * - Menyinkronkan profil registrasi pengguna secara otomatis ke `/users/{uid}` di Cloud Firestore.
 */
class MainActivity : ComponentActivity() {

    private val cameraViewModel: CameraExtensionsViewModel by viewModels()
    private val remoteViewModel: RemoteSupportViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            MyApplicationTheme(darkTheme = true) {
                AppAuthGate(
                    cameraViewModel = cameraViewModel,
                    remoteViewModel = remoteViewModel,
                    onOpenSettings = { openApplicationSettings() },
                )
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

private fun FirebaseAuth.authStateFlow(): Flow<FirebaseUser?> = callbackFlow {
    val listener = FirebaseAuth.AuthStateListener { firebaseAuth ->
        trySend(firebaseAuth.currentUser)
    }
    addAuthStateListener(listener)
    awaitClose { removeAuthStateListener(listener) }
}

@Composable
private fun AppAuthGate(
    cameraViewModel: CameraExtensionsViewModel,
    remoteViewModel: RemoteSupportViewModel,
    onOpenSettings: () -> Unit,
) {
    val auth = remember { Firebase.auth }
    val currentUser by remember(auth) { auth.authStateFlow() }
        .collectAsStateWithLifecycle(initialValue = auth.currentUser)

    val user = currentUser
    if (user == null) {
        val unauthRegVm: RegistrationViewModel = viewModel(
            key = "unauthenticated_registration_vm",
            factory = viewModelFactory {
                initializer {
                    val app = checkNotNull(this[APPLICATION_KEY])
                    val db = FirebaseFirestore.getInstance(
                        app.getString(R.string.firestore_database_id),
                    )
                    RegistrationViewModel(
                        repository = GoogleRegistrationRepository(db),
                        scopedUserId = null,
                        autoSyncAfterInteractiveAuth = false,
                    )
                }
            },
        )
        val regState by unauthRegVm.uiState.collectAsStateWithLifecycle()
        val context = LocalContext.current

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            contentWindowInsets = WindowInsets.safeDrawing,
        ) { innerPadding ->
            AuthRegistrationScreen(
                uiState = regState,
                onGoogleSignInClick = { unauthRegVm.startGoogleRegistration(context) },
                onRetryClick = { unauthRegVm.startGoogleRegistration(context) },
                onSilentAuthSuccess = {},
                modifier = Modifier.padding(innerPadding),
            )
        }
    } else {
        val uid = user.uid
        // Key composition & RegistrationViewModel berdasarkan UID agar ganti akun / sign-out bersih
        key(uid) {
            val registrationViewModel: RegistrationViewModel = viewModel(
                key = uid,
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY])
                        val db = FirebaseFirestore.getInstance(
                            app.getString(R.string.firestore_database_id),
                        )
                        RegistrationViewModel(
                            repository = GoogleRegistrationRepository(db),
                            scopedUserId = uid,
                        )
                    }
                },
            )

            val mapPinsViewModel: MapPinsViewModel = viewModel(
                key = "map_pins_$uid",
                factory = viewModelFactory {
                    initializer {
                        val app = checkNotNull(this[APPLICATION_KEY])
                        val db = FirebaseFirestore.getInstance(
                            app.getString(R.string.firestore_database_id),
                        )
                        MapPinsViewModel(
                            repository = MapPinsRepository(db),
                            scopedUserId = uid,
                        )
                    }
                },
            )

            CamExtAppRoot(
                currentUserEmail = user.email.orEmpty(),
                registrationViewModel = registrationViewModel,
                mapPinsViewModel = mapPinsViewModel,
                cameraViewModel = cameraViewModel,
                remoteViewModel = remoteViewModel,
                onOpenSettings = onOpenSettings,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CamExtAppRoot(
    currentUserEmail: String,
    registrationViewModel: RegistrationViewModel,
    mapPinsViewModel: MapPinsViewModel,
    cameraViewModel: CameraExtensionsViewModel,
    remoteViewModel: RemoteSupportViewModel,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val uiState by cameraViewModel.uiState.collectAsStateWithLifecycle()
    val mapUiState by mapPinsViewModel.uiState.collectAsStateWithLifecycle()
    val remoteUiState by remoteViewModel.uiState.collectAsStateWithLifecycle()
    val registrationState by registrationViewModel.uiState.collectAsStateWithLifecycle()
    val isUpdatingProfile by registrationViewModel.isUpdatingProfile.collectAsStateWithLifecycle()
    val autoSyncEnabled by LocalCameraIntegrationHub.autoSyncEnabled.collectAsStateWithLifecycle()
    val hardwareState by LocalCameraIntegrationHub.hardwareState.collectAsStateWithLifecycle()
    val integratedCaptures by LocalCameraIntegrationHub.captures.collectAsStateWithLifecycle()
    val lastIntegrationEvent by LocalCameraIntegrationHub.lastIntegrationEvent.collectAsStateWithLifecycle()
    var showAccountSheet by remember { mutableStateOf(false) }
    var pendingNativeCapture by remember { mutableStateOf<Pair<Uri, File>?>(null) }
    var pendingBridgeCapture by remember { mutableStateOf<Pair<Uri, File>?>(null) }
    val geotaggedCaptureIds = remember { mutableSetOf<String>() }

    val localCameraObserver = remember(context) {
        LocalCameraSystemObserver(
            context = context,
            onAutoSyncLog = { msg -> cameraViewModel.appendLog("LocalCam", msg) },
        )
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grantMap ->
        cameraViewModel.onPermissionRequestResult(grantMap)
        remoteViewModel.refreshPermissions(context)
        localCameraObserver.triggerImmediateScanIfPermitted()
    }

    val remotePermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grantMap ->
        remoteViewModel.onPermissionResult(context, grantMap)
        cameraViewModel.refreshPermissions(context)
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            cameraViewModel.onPhotoCaptured("Gambar dipilih via Photo Picker: $uri")
        }
    }

    val nativeCameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { success ->
        val pending = pendingNativeCapture
        pendingNativeCapture = null
        if (success && pending != null) {
            val (captureUri, tempFile) = pending
            coroutineScope.launch {
                val (persistedUri, displayName) = withContext(Dispatchers.IO) {
                    LocalCameraIntegrationHub.persistJpegCopySafely(
                        context = context,
                        sourceFile = tempFile,
                        prefix = "NativeCam",
                    )
                }
                val finalUri = persistedUri ?: captureUri
                LocalCameraIntegrationHub.recordCapture(
                    IntegratedCaptureItem(
                        id = "native_${UUID.randomUUID()}",
                        uriString = finalUri.toString(),
                        displayName = displayName,
                        source = LocalCaptureSource.NATIVE_CAMERA_LAUNCH,
                        timestampMs = System.currentTimeMillis(),
                        relativePath = "Pictures/CamExtLab",
                        sizeBytes = tempFile.length(),
                    ),
                )
                if (persistedUri != null) tempFile.delete()
                cameraViewModel.onPhotoCaptured(
                    "Foto dari kamera lokal otomatis terintegrasi: $displayName",
                )
            }
        } else {
            pending?.second?.delete()
            cameraViewModel.appendLog("LocalCam", "Pemanggilan kamera bawaan dibatalkan.", isWarning = true)
        }
    }

    val bridgeTestLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val pending = pendingBridgeCapture
        pendingBridgeCapture = null
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val outSize = pending?.second?.length() ?: 0L
            pending?.second?.delete()
            cameraViewModel.onPhotoCaptured(
                "Intent ACTION_IMAGE_CAPTURE selesai (${outSize / 1024} KB) & otomatis terintegrasi.",
            )
        } else {
            pending?.second?.delete()
            cameraViewModel.appendLog("LocalCam", "Uji Intent Bridge dibatalkan.", isWarning = true)
        }
    }

    val locationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { grantMap ->
        mapPinsViewModel.onLocationPermissionResult(context, grantMap)
    }

    LaunchedEffect(Unit) {
        remoteViewModel.loadEnvironmentConfig(context)
        mapPinsViewModel.loadEnvironmentConfig(context)
        cameraViewModel.refreshPermissions(context)
        remoteViewModel.refreshPermissions(context)
        mapPinsViewModel.refreshLocationPermission(context)
        cameraViewModel.runSafeCompatibilityProbe(context)
    }

    // Geotag otomatis ke Google Maps + Firestore setiap kali ada foto baru masuk dari kamera lokal
    LaunchedEffect(integratedCaptures) {
        val newest = integratedCaptures.firstOrNull() ?: return@LaunchedEffect
        if (geotaggedCaptureIds.add(newest.id)) {
            mapPinsViewModel.autoGeotagCameraCapture(
                context = context,
                displayName = newest.displayName,
                captureUri = newest.uriString,
                sourceDescription = "${newest.source.badge} · ${newest.source.description}",
            )
        }
    }

    DisposableEffect(localCameraObserver) {
        localCameraObserver.start()
        onDispose { localCameraObserver.stop() }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                cameraViewModel.refreshPermissions(context)
                remoteViewModel.refreshPermissions(context)
                mapPinsViewModel.refreshLocationPermission(context)
                localCameraObserver.triggerImmediateScanIfPermitted()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    BackHandler(enabled = uiState.activeTab != AppTab.CAMERA) {
        cameraViewModel.selectTab(AppTab.CAMERA)
    }

    if (showAccountSheet) {
        AccountProfileBottomSheet(
            uiState = registrationState,
            isUpdatingProfile = isUpdatingProfile,
            onUpdateDisplayName = registrationViewModel::updateDisplayName,
            onRetrySync = registrationViewModel::retrySync,
            onSignOut = {
                showAccountSheet = false
                CameraStreamForegroundService.stop(
                    context = context,
                    reason = "Sesi inspeksi dihentikan otomatis karena pengguna keluar akun.",
                )
                LocalCameraIntegrationHub.clearCaptures()
                registrationViewModel.signOut(context)
            },
            onDismiss = { showAccountSheet = false },
        )
    }

    val navItems = listOf(
        Triple(AppTab.CAMERA, stringResource(R.string.nav_camera), Icons.Filled.CameraAlt to Icons.Outlined.CameraAlt),
        Triple(AppTab.MAP, stringResource(R.string.nav_map), Icons.Filled.Map to Icons.Outlined.Map),
        Triple(AppTab.REMOTE, stringResource(R.string.nav_remote), Icons.Filled.Sensors to Icons.Outlined.Sensors),
        Triple(AppTab.SERVICE, stringResource(R.string.nav_service), Icons.Filled.Security to Icons.Outlined.Security),
        Triple(AppTab.AUDIT, stringResource(R.string.nav_audit), Icons.Filled.FactCheck to Icons.Outlined.FactCheck),
    )

    val subtitleText = when (val reg = registrationState) {
        is RegistrationUiState.Success -> reg.profile.email.ifBlank { currentUserEmail }
        is RegistrationUiState.Loading -> "Menyinkronkan akun Google..."
        else -> currentUserEmail.ifBlank { stringResource(R.string.app_subtitle) }
    }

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
                                text = subtitleText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    },
                    actions = {
                        IconButton(
                            onClick = { showAccountSheet = true },
                            modifier = Modifier.testTag("open_account_profile_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.AccountCircle,
                                contentDescription = stringResource(R.string.account_profile_cd),
                                tint = MaterialTheme.colorScheme.primary,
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
                        autoSyncEnabled = autoSyncEnabled,
                        hardwareState = hardwareState,
                        integratedCaptures = integratedCaptures,
                        lastIntegrationEvent = lastIntegrationEvent,
                        onToggleAutoSync = { enabled ->
                            LocalCameraIntegrationHub.setAutoSyncEnabled(enabled)
                            cameraViewModel.appendLog(
                                "LocalCam",
                                if (enabled) "Sinkronisasi otomatis kamera lokal diaktifkan." else "Sinkronisasi otomatis dijeda.",
                            )
                            if (enabled) localCameraObserver.triggerImmediateScanIfPermitted()
                        },
                        onLaunchNativeCamera = {
                            if (!cameraViewModel.onLocalCameraInvoked(context, "NativeCamera.TakePicture")) {
                                cameraPermissionLauncher.launch(PermissionSnapshot.requiredPermissions())
                            } else {
                                try {
                                    val pair = LocalCameraIntentContract.createSecureCaptureUri(
                                        context = context,
                                        prefix = "NativeCam",
                                    )
                                    pendingNativeCapture = pair
                                    nativeCameraLauncher.launch(pair.first)
                                } catch (e: Throwable) {
                                    pendingNativeCapture?.second?.delete()
                                    pendingNativeCapture = null
                                    cameraViewModel.onPhotoCaptured(
                                        "Tidak dapat membuka kamera bawaan: ${e.localizedMessage ?: e.javaClass.simpleName}",
                                        isError = true,
                                    )
                                }
                            }
                        },
                        onTestCameraBridge = {
                            if (!cameraViewModel.onLocalCameraInvoked(context, "IntentBridge.IMAGE_CAPTURE")) {
                                cameraPermissionLauncher.launch(PermissionSnapshot.requiredPermissions())
                            } else {
                                try {
                                    val pair = LocalCameraIntentContract.createSecureCaptureUri(
                                        context = context,
                                        prefix = "BridgeTest",
                                    )
                                    pendingBridgeCapture = pair
                                    val bridgeIntent = LocalCameraIntentContract.createBridgeTestIntent(
                                        context = context,
                                        outputUri = pair.first,
                                    )
                                    bridgeTestLauncher.launch(bridgeIntent)
                                } catch (e: Throwable) {
                                    pendingBridgeCapture?.second?.delete()
                                    pendingBridgeCapture = null
                                    cameraViewModel.onPhotoCaptured(
                                        "Gagal menguji Intent Bridge: ${e.localizedMessage ?: e.javaClass.simpleName}",
                                        isError = true,
                                    )
                                }
                            }
                        },
                        onRemoveIntegratedCapture = { id ->
                            LocalCameraIntegrationHub.removeCapture(id)
                        },
                        onRequestPermissions = {
                            cameraPermissionLauncher.launch(PermissionSnapshot.requiredPermissions())
                        },
                        onOpenAppSettings = onOpenSettings,
                        onSelectExtensionMode = cameraViewModel::selectExtensionMode,
                        onToggleLens = cameraViewModel::toggleLensFacing,
                        onToggleLocalCameraPaused = {
                            cameraViewModel.toggleLocalCameraPaused(context)
                        },
                        onLocalCameraInvoked = { source ->
                            cameraViewModel.onLocalCameraInvoked(context, source)
                        },
                        onLocalCameraUnavailable = { reason ->
                            cameraViewModel.onLocalCameraUnavailable(context, reason)
                        },
                        onOpenGalleryPicker = {
                            photoPickerLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        onCameraBound = { activeMode, usedFallback, statusBanner, statuses ->
                            cameraViewModel.onCameraBound(
                                context = context,
                                activeMode = activeMode,
                                usedFallback = usedFallback,
                                statusBanner = statusBanner,
                                statuses = statuses,
                            )
                        },
                        onStartCapture = { cameraViewModel.setCapturing(true) },
                        onCaptureFinished = cameraViewModel::onPhotoCaptured,
                        modifier = Modifier.weight(1f),
                    )

                    AppTab.MAP -> GoogleMapScreen(
                        uiState = mapUiState,
                        onRequestLocationPermission = {
                            locationPermissionLauncher.launch(LocationTracker.requiredLocationPermissions())
                        },
                        onOpenSettings = onOpenSettings,
                        onLocateMe = { mapPinsViewModel.locateMe(context) },
                        onSelectRadarStyle = mapPinsViewModel::setRadarStyle,
                        onToggleAutoGeotag = mapPinsViewModel::setAutoGeotagCamera,
                        onSavePin = { title, note, lat, lng, acc ->
                            mapPinsViewModel.savePinAtCoordinates(
                                title = title,
                                note = note,
                                latitude = lat,
                                longitude = lng,
                                accuracyMeters = acc,
                            )
                        },
                        onSelectPin = mapPinsViewModel::selectPin,
                        onDeletePin = mapPinsViewModel::deletePin,
                        onOpenExternalGoogleMaps = { lat, lng, label ->
                            GoogleMapsHelper.openInGoogleMaps(context, lat, lng, label)
                        },
                        onProxyBaseUrlChange = mapPinsViewModel::updateProxyBaseUrl,
                        onSaveProxyBaseUrl = { mapPinsViewModel.saveProxyBaseUrlSetting(context) },
                        onResolveProxyAddress = mapPinsViewModel::resolveAddressViaBackendProxy,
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
                        onWebDashboardUrlChange = remoteViewModel::updateWebDashboardUrl,
                        onSaveEndpointSettings = { remoteViewModel.saveEndpointSettings(context) },
                        onResetEndpointSettings = { remoteViewModel.resetEndpointSettings(context) },
                        onCopyWebSyncJson = {
                            try {
                                val syncJson = remoteViewModel.buildWebDashboardSyncJson(context)
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                cm?.setPrimaryClip(ClipData.newPlainText("CamExt Web Dashboard Config", syncJson))
                                remoteViewModel.notifyWebSyncJsonCopied()
                            } catch (_: Throwable) {
                            }
                        },
                        onSessionIdChange = remoteViewModel::updateSessionId,
                        onBearerTokenChange = remoteViewModel::updateBearerToken,
                        onConsentChange = remoteViewModel::setUserConsent,
                        onStartSession = { remoteViewModel.startRemoteSession(context) },
                        onToggleMutePause = { remoteViewModel.toggleMutePause(context) },
                        onStopSession = { remoteViewModel.stopRemoteSession(context) },
                        onEmergencyHoldStop = { remoteViewModel.confirmEmergencyHoldStop(context) },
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
