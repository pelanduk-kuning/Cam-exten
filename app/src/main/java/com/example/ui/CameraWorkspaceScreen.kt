package com.example.ui

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.ui.theme.FallbackAmber
import com.example.ui.theme.FallbackAmberContainer
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.StrippedCoral
import com.example.ui.theme.VerifiedEmerald
import com.example.ui.theme.VerifiedEmeraldContainer
import com.example.universalcameraextensions.ExtensionModeStatus
import com.example.universalcameraextensions.UniversalExtensionController
import com.example.universalcameraextensions.UniversalExtensionMode
import com.example.universalcameraextensions.UniversalImageCaptureAdapter
import com.example.universalcameraextensions.UniversalPreviewAdapter
import com.example.universalcameraextensions.localcamera.IntegratedCaptureItem
import com.example.universalcameraextensions.localcamera.LocalCameraHardwareState
import com.example.universalcameraextensions.localcamera.LocalCameraIntegrationHub
import com.example.universalcameraextensions.localcamera.LocalCaptureSource
import com.example.universalcameraextensions.remote.RemoteStreamSessionBus
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.isActive

@Composable
fun CameraWorkspaceScreen(
    uiState: CamExtUiState,
    autoSyncEnabled: Boolean,
    hardwareState: LocalCameraHardwareState,
    integratedCaptures: List<IntegratedCaptureItem>,
    lastIntegrationEvent: String?,
    onToggleAutoSync: (Boolean) -> Unit,
    onLaunchNativeCamera: () -> Unit,
    onTestCameraBridge: () -> Unit,
    onRemoveIntegratedCapture: (String) -> Unit,
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onSelectExtensionMode: (UniversalExtensionMode) -> Unit,
    onToggleLens: () -> Unit,
    onToggleLocalCameraPaused: () -> Unit,
    onLocalCameraInvoked: (String) -> Boolean,
    onLocalCameraUnavailable: (String) -> Unit,
    onOpenGalleryPicker: () -> Unit,
    onCameraBound: (UniversalExtensionMode, Boolean, String, List<ExtensionModeStatus>) -> Unit,
    onStartCapture: () -> Unit,
    onCaptureFinished: (String, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (uiState.isWebInspectionLocked) {
                WebInspectionCameraLockBanner(
                    sessionId = uiState.webInspectionSessionId,
                    isMuted = uiState.webInspectionMuted,
                    lensFacing = uiState.lensFacing,
                    notice = uiState.webInspectionNotice,
                )
            }

            PermissionStatusStrip(
                permissions = uiState.permissions,
                onRequestPermissions = onRequestPermissions,
            )

            if (!uiState.permissions.cameraGranted) {
                PermissionGateCard(
                    permissions = uiState.permissions,
                    onRequestPermissions = onRequestPermissions,
                    onOpenAppSettings = onOpenAppSettings,
                )
            } else {
                CameraPreviewCard(
                    uiState = uiState,
                    onToggleLens = onToggleLens,
                    onToggleLocalCameraPaused = onToggleLocalCameraPaused,
                    onLocalCameraInvoked = onLocalCameraInvoked,
                    onLocalCameraUnavailable = onLocalCameraUnavailable,
                    onOpenGalleryPicker = onOpenGalleryPicker,
                    onCameraBound = onCameraBound,
                    onStartCapture = onStartCapture,
                    onCaptureFinished = onCaptureFinished,
                )
            }

            ExtensionModeSelectorSection(
                requestedMode = uiState.requestedMode,
                activeMode = uiState.activeMode,
                modeStatuses = uiState.modeStatuses,
                locked = uiState.isWebInspectionLocked,
                onSelectMode = onSelectExtensionMode,
            )

            LocalCameraIntegrationSection(
                autoSyncEnabled = autoSyncEnabled,
                hardwareState = hardwareState,
                autoIntegrationStatus = uiState.autoIntegrationStatus,
                integratedCaptures = integratedCaptures,
                lastIntegrationEvent = lastIntegrationEvent,
                onToggleAutoSync = onToggleAutoSync,
                onLaunchNativeCamera = onLaunchNativeCamera,
                onTestCameraBridge = onTestCameraBridge,
                onRemoveCapture = onRemoveIntegratedCapture,
                locked = uiState.isWebInspectionLocked,
            )

            uiState.lastCapturedInfo?.let { capturedMsg ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("capture_status_banner"),
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = capturedMsg,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun PermissionStatusStrip(
    permissions: PermissionSnapshot,
    onRequestPermissions: () -> Unit,
) {
    val mediaLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        stringResource(R.string.perm_media_label_api33)
    } else {
        stringResource(R.string.perm_media_label_legacy)
    }

    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Shield,
                        contentDescription = null,
                        tint = if (permissions.allRequiredGranted) VerifiedEmerald else FallbackAmber,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Runtime Permissions (API ${Build.VERSION.SDK_INT})",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                if (!permissions.allRequiredGranted) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(onClick = onRequestPermissions)
                            .testTag("quick_grant_permissions_chip"),
                    ) {
                        Text(
                            text = "Minta Izin",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PermissionPill(
                    label = "CAMERA",
                    granted = permissions.cameraGranted,
                    modifier = Modifier.weight(1f),
                )
                PermissionPill(
                    label = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        "READ_MEDIA_IMAGES"
                    } else {
                        "READ_EXT_STORAGE"
                    },
                    granted = permissions.mediaGranted,
                    modifier = Modifier.weight(1f),
                    semanticLabel = mediaLabel,
                )
            }
        }
    }
}

@Composable
private fun PermissionPill(
    label: String,
    granted: Boolean,
    modifier: Modifier = Modifier,
    semanticLabel: String = label,
) {
    val accent = if (granted) VerifiedEmerald else StrippedCoral
    val bg = if (granted) VerifiedEmeraldContainer else MaterialTheme.colorScheme.errorContainer

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, accent.copy(alpha = 0.4f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            imageVector = if (granted) Icons.Filled.CheckCircle else Icons.Outlined.ErrorOutline,
            contentDescription = semanticLabel,
            tint = accent,
            modifier = Modifier.size(15.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PermissionGateCard(
    permissions: PermissionSnapshot,
    onRequestPermissions: () -> Unit,
    onOpenAppSettings: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("permission_gate_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f),
                            MaterialTheme.colorScheme.surface,
                        ),
                    ),
                )
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.CameraAlt,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(30.dp),
                )
            }

            Text(
                text = stringResource(R.string.perm_title),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Text(
                text = stringResource(R.string.perm_rationale),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onRequestPermissions,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("grant_permissions_button"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Text(text = stringResource(R.string.perm_grant_cta))
                }

                OutlinedButton(
                    onClick = onOpenAppSettings,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("open_settings_button"),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = stringResource(R.string.perm_open_settings),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            if (permissions.mediaGranted && !permissions.cameraGranted) {
                Text(
                    text = "Izin media sudah aktif. Tinggal izinkan Kamera untuk menyalakan pratinjau.",
                    style = MaterialTheme.typography.bodySmall,
                    color = FallbackAmber,
                )
            }
        }
    }
}

@Composable
private fun CameraPreviewCard(
    uiState: CamExtUiState,
    onToggleLens: () -> Unit,
    onToggleLocalCameraPaused: () -> Unit,
    onLocalCameraInvoked: (String) -> Boolean,
    onLocalCameraUnavailable: (String) -> Unit,
    onOpenGalleryPicker: () -> Unit,
    onCameraBound: (UniversalExtensionMode, Boolean, String, List<ExtensionModeStatus>) -> Unit,
    onStartCapture: () -> Unit,
    onCaptureFinished: (String, Boolean) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val controller = remember { UniversalExtensionController() }
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var bindError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(
        uiState.lensFacing,
        uiState.requestedMode,
        uiState.isLocalCameraPaused,
        uiState.isWebInspectionLocked,
    ) {
        bindError = null
        val providerFuture = ProcessCameraProvider.getInstance(context)

        // Jika Mode Inspeksi Web aktif atau kamera dijeda, lepas preview tab Kamera agar
        // tidak berebut sensor dengan sesi inspeksi jarak jauh dan cegah sentuhan lokal
        if (uiState.isLocalCameraPaused || uiState.isWebInspectionLocked) {
            imageCapture = null
            providerFuture.addListener(
                {
                    try {
                        if (!uiState.isWebInspectionLocked) {
                            providerFuture.get().unbindAll()
                        }
                    } catch (_: Throwable) {
                    }
                },
                ContextCompat.getMainExecutor(context),
            )
            return@LaunchedEffect
        }

        // Hook otomatis sebelum pemanggilan kamera: validasi izin CAMERA & ketersediaan hardware
        if (!onLocalCameraInvoked("CameraX.Preview")) {
            bindError = "Kamera tidak diaktifkan: izin CAMERA belum tersedia atau perangkat tanpa kamera."
            return@LaunchedEffect
        }

        providerFuture.addListener(
            {
                if (!isActive || uiState.isLocalCameraPaused || uiState.isWebInspectionLocked) {
                    return@addListener
                }
                try {
                    val cameraProvider = providerFuture.get()
                    val preferredSelector = CameraSelector.Builder()
                        .requireLensFacing(uiState.lensFacing)
                        .build()
                    val alternateSelector = if (uiState.lensFacing == CameraSelector.LENS_FACING_BACK) {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    } else {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    }

                    // Pemeriksaan ketersediaan lensa standar CameraX lintas merek (hasCamera)
                    val baseSelector = when {
                        cameraProvider.hasCamera(preferredSelector) -> preferredSelector
                        cameraProvider.hasCamera(alternateSelector) -> alternateSelector
                        else -> {
                            val msg = "Tidak ada sensor kamera lokal yang tersedia pada perangkat ini."
                            bindError = msg
                            imageCapture = null
                            cameraProvider.unbindAll()
                            onLocalCameraUnavailable(msg)
                            return@addListener
                        }
                    }

                    controller.getExtensionsManagerSafely(context, cameraProvider) { extManager ->
                        if (!isActive || uiState.isLocalCameraPaused || uiState.isWebInspectionLocked) {
                            return@getExtensionsManagerSafely
                        }
                        try {
                            val statuses = controller.probeSupportedModes(extManager, baseSelector)
                            val resolved = controller.resolveCameraSelectorSafely(
                                extensionsManager = extManager,
                                baseSelector = baseSelector,
                                requestedMode = uiState.requestedMode,
                            )

                            val preview = UniversalPreviewAdapter.buildPreview().also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }
                            val capture = UniversalImageCaptureAdapter.buildImageCapture()

                            cameraProvider.unbindAll()
                            cameraProvider.bindToLifecycle(
                                lifecycleOwner,
                                resolved.cameraSelector,
                                preview,
                                capture,
                            )
                            imageCapture = capture
                            onCameraBound(
                                resolved.activeMode,
                                resolved.usedFallback,
                                resolved.statusMessage,
                                statuses,
                            )
                        } catch (e: Throwable) {
                            val errMsg = "Kamera tidak dapat diikat pada lensa ini: ${e.localizedMessage ?: e.javaClass.simpleName}"
                            bindError = errMsg
                            onLocalCameraUnavailable(errMsg)
                        }
                    }
                } catch (e: Throwable) {
                    val errMsg = "ProcessCameraProvider gagal dimulai: ${e.localizedMessage ?: e.javaClass.simpleName}"
                    bindError = errMsg
                    onLocalCameraUnavailable(errMsg)
                }
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            // Jangan melepas binding kamera bila sesi Remote Inspection sedang berjalan di tab Remote
            if (!RemoteStreamSessionBus.snapshot.value.isServiceActive) {
                try {
                    val future = ProcessCameraProvider.getInstance(context)
                    if (future.isDone) {
                        future.get().unbindAll()
                    }
                } catch (_: Throwable) {
                }
            }
        }
    }

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Black),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(3f / 4f)
                    .background(Color(0xFF06080D)),
            ) {
                when {
                    uiState.isWebInspectionLocked -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(60.dp)
                                    .clip(CircleShape)
                                    .background(FallbackAmberContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Lock,
                                    contentDescription = null,
                                    tint = FallbackAmber,
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = stringResource(R.string.web_lock_banner_title),
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "Kontrol kamera lokal dinonaktifkan sementara untuk mencegah salah pencet. Beralih ke tab Remote untuk memantau sesi ${uiState.webInspectionSessionId}.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF94A3B8),
                            )
                        }
                    }

                    uiState.isLocalCameraPaused -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(58.dp)
                                    .clip(CircleShape)
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.VideocamOff,
                                    contentDescription = null,
                                    tint = FallbackAmber,
                                    modifier = Modifier.size(28.dp),
                                )
                            }
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "Kamera Lokal Dijeda — Sensor Dilepas",
                                style = MaterialTheme.typography.titleSmall,
                                color = Color.White,
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "ProcessCameraProvider.unbindAll() sudah dijalankan. Kamera tidak aktif di latar belakang.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFF94A3B8),
                            )
                            Spacer(modifier = Modifier.height(14.dp))
                            Button(
                                onClick = onToggleLocalCameraPaused,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("resume_local_camera_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.PlayArrow,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Aktifkan Kamera")
                            }
                        }
                    }

                    bindError == null -> {
                        AndroidView(
                            factory = { previewView },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    else -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ErrorOutline,
                                contentDescription = null,
                                tint = FallbackAmber,
                                modifier = Modifier.size(40.dp),
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Text(
                                text = bindError ?: "",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.White,
                            )
                        }
                    }
                }

                // Optical viewfinder corner brackets
                Canvas(modifier = Modifier.fillMaxSize().padding(18.dp)) {
                    val bracketLen = 22.dp.toPx()
                    val stroke = 2.dp.toPx()
                    val color = OpticalCyan.copy(alpha = 0.65f)
                    // Top-left
                    drawLine(color, Offset(0f, 0f), Offset(bracketLen, 0f), stroke, StrokeCap.Round)
                    drawLine(color, Offset(0f, 0f), Offset(0f, bracketLen), stroke, StrokeCap.Round)
                    // Top-right
                    drawLine(color, Offset(size.width, 0f), Offset(size.width - bracketLen, 0f), stroke, StrokeCap.Round)
                    drawLine(color, Offset(size.width, 0f), Offset(size.width, bracketLen), stroke, StrokeCap.Round)
                    // Bottom-left
                    drawLine(color, Offset(0f, size.height), Offset(bracketLen, size.height), stroke, StrokeCap.Round)
                    drawLine(color, Offset(0f, size.height), Offset(0f, size.height - bracketLen), stroke, StrokeCap.Round)
                    // Bottom-right
                    drawLine(color, Offset(size.width, size.height), Offset(size.width - bracketLen, size.height), stroke, StrokeCap.Round)
                    drawLine(color, Offset(size.width, size.height), Offset(size.width, size.height - bracketLen), stroke, StrokeCap.Round)
                }

                // Top optical HUD overlay
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0xCC0B0E14),
                        border = BorderStroke(
                            1.dp,
                            if (uiState.extensionFallbackActive) FallbackAmber else OpticalCyan,
                        ),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (uiState.extensionFallbackActive) FallbackAmber else VerifiedEmerald,
                                    ),
                            )
                            Text(
                                text = "${uiState.activeMode.shortCode} · ${
                                    if (uiState.extensionFallbackActive) "FALLBACK" else "ACTIVE"
                                }",
                                style = MaterialTheme.typography.labelMedium,
                                color = Color.White,
                            )
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0xCC0B0E14),
                    ) {
                        Text(
                            text = if (uiState.lensFacing == CameraSelector.LENS_FACING_BACK) "REAR" else "FRONT",
                            style = MaterialTheme.typography.labelMedium,
                            color = OpticalCyan,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                        )
                    }
                }

                // Bottom HUD status strip
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xCC0B0E14),
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                ) {
                    Text(
                        text = uiState.cameraStatusBanner,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFFE2E8F0),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    )
                }
            }

            val localLocked = uiState.isWebInspectionLocked
            // Shutter & Pause/Release control bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 18.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalIconButton(
                    onClick = onOpenGalleryPicker,
                    enabled = !localLocked,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                    modifier = Modifier.testTag("gallery_picker_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.PhotoLibrary,
                        contentDescription = stringResource(R.string.camera_gallery_picker_cd),
                        modifier = Modifier.size(22.dp),
                    )
                }

                FilledTonalIconButton(
                    onClick = onToggleLocalCameraPaused,
                    enabled = !localLocked,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = if (uiState.isLocalCameraPaused) {
                            VerifiedEmeraldContainer
                        } else {
                            FallbackAmberContainer
                        },
                    ),
                    modifier = Modifier.testTag("pause_local_camera_button"),
                ) {
                    Icon(
                        imageVector = if (uiState.isLocalCameraPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                        contentDescription = if (uiState.isLocalCameraPaused) {
                            "Aktifkan kembali kamera lokal"
                        } else {
                            "Jeda dan lepas sensor kamera lokal"
                        },
                        tint = if (uiState.isLocalCameraPaused) VerifiedEmerald else FallbackAmber,
                        modifier = Modifier.size(22.dp),
                    )
                }

                Button(
                    onClick = {
                        val captureUseCase = imageCapture
                        if (localLocked || uiState.isLocalCameraPaused || captureUseCase == null) {
                            onCaptureFinished("Kamera sedang dikunci/dijeda atau belum siap untuk mengambil foto.", true)
                            return@Button
                        }
                        onStartCapture()
                        capturePhotoSafely(
                            context = context,
                            imageCapture = captureUseCase,
                            onSuccess = { path -> onCaptureFinished(path, false) },
                            onError = { err -> onCaptureFinished(err, true) },
                        )
                    },
                    enabled = !localLocked && !uiState.isCapturing && !uiState.isLocalCameraPaused,
                    shape = CircleShape,
                    contentPadding = PaddingValues(0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary,
                    ),
                    modifier = Modifier
                        .size(64.dp)
                        .border(3.dp, MaterialTheme.colorScheme.primaryContainer, CircleShape)
                        .testTag("capture_photo_button"),
                ) {
                    if (uiState.isCapturing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 2.5.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Icon(
                            imageVector = if (localLocked) Icons.Filled.Lock else Icons.Filled.CameraAlt,
                            contentDescription = stringResource(R.string.camera_capture_cd),
                            modifier = Modifier.size(26.dp),
                        )
                    }
                }

                FilledTonalIconButton(
                    onClick = onToggleLens,
                    enabled = !localLocked && !uiState.isLocalCameraPaused,
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    ),
                    modifier = Modifier.testTag("switch_lens_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Cameraswitch,
                        contentDescription = stringResource(R.string.camera_switch_lens_cd),
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun WebInspectionCameraLockBanner(
    sessionId: String,
    isMuted: Boolean,
    lensFacing: Int,
    notice: String?,
) {
    val lensLabel = if (lensFacing == CameraSelector.LENS_FACING_BACK) "REAR" else "FRONT"
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = FallbackAmberContainer.copy(alpha = 0.35f)),
        border = BorderStroke(1.5.dp, FallbackAmber),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("camera_web_lock_banner"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = null,
                    tint = FallbackAmber,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.web_lock_banner_title),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = "Sesi $sessionId · Lensa $lensLabel · ${if (isMuted) "DIJEDA (MUTE)" else "LIVE"} — tombol kamera lokal dikunci (read-only).",
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.labelSmall,
                color = FallbackAmber,
            )
            if (!notice.isNullOrBlank()) {
                Text(
                    text = notice,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ExtensionModeSelectorSection(
    requestedMode: UniversalExtensionMode,
    activeMode: UniversalExtensionMode,
    modeStatuses: List<ExtensionModeStatus>,
    locked: Boolean,
    onSelectMode: (UniversalExtensionMode) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.camera_mode_section),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
            if (locked) {
                Text(
                    text = "TERKUNCI (MODE WEB)",
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = FallbackAmber,
                )
            }
        }

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(modeStatuses, key = { it.mode.name }) { status ->
                val isSelected = status.mode == requestedMode
                val borderColor = when {
                    isSelected -> MaterialTheme.colorScheme.primary
                    status.isSupported -> VerifiedEmerald.copy(alpha = 0.45f)
                    else -> MaterialTheme.colorScheme.outlineVariant
                }
                val containerColor = when {
                    isSelected -> MaterialTheme.colorScheme.primaryContainer
                    else -> MaterialTheme.colorScheme.surface
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = if (locked) containerColor.copy(alpha = 0.55f) else containerColor,
                    border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, borderColor),
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(enabled = !locked) { onSelectMode(status.mode) }
                        .testTag("extension_mode_${status.mode.name.lowercase()}"),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = status.mode.label,
                                style = MaterialTheme.typography.labelLarge,
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.onPrimaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onSurface
                                },
                            )
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (status.isSupported) VerifiedEmerald else FallbackAmber,
                                    ),
                            )
                        }
                        Text(
                            text = when {
                                status.mode == activeMode && !status.fallbackActive -> "Aktif"
                                status.isSupported -> "Didukung"
                                else -> "Fallback STD"
                            },
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (status.isSupported) VerifiedEmerald else FallbackAmber,
                        )
                    }
                }
            }
        }

        val currentStatus = modeStatuses.firstOrNull { it.mode == requestedMode }
        if (currentStatus != null) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (currentStatus.isSupported) {
                    VerifiedEmeraldContainer.copy(alpha = 0.6f)
                } else {
                    FallbackAmberContainer.copy(alpha = 0.6f)
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = "${currentStatus.mode.label}: ${currentStatus.summary}",
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                )
            }
        }
    }
}

private fun capturePhotoSafely(
    context: Context,
    imageCapture: ImageCapture,
    onSuccess: (String) -> Unit,
    onError: (String) -> Unit,
) {
    val fileName = "CamExt_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.jpg"
    val outputOptions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val contentValues = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/CamExtLab")
        }
        ImageCapture.OutputFileOptions.Builder(
            context.contentResolver,
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            contentValues,
        ).build()
    } else {
        val dir = (context.getExternalFilesDir(Environment.DIRECTORY_PICTURES) ?: context.filesDir).apply {
            if (!exists()) mkdirs()
        }
        val file = File(dir, fileName)
        ImageCapture.OutputFileOptions.Builder(file).build()
    }

    imageCapture.takePicture(
        outputOptions,
        ContextCompat.getMainExecutor(context),
        object : ImageCapture.OnImageSavedCallback {
            override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                val savedUri = outputFileResults.savedUri
                val uriText = savedUri?.toString() ?: fileName
                if (savedUri != null) {
                    LocalCameraIntegrationHub.recordCapture(
                        IntegratedCaptureItem(
                            id = "camerax_${UUID.randomUUID()}",
                            uriString = savedUri.toString(),
                            displayName = fileName,
                            source = LocalCaptureSource.IN_APP_CAMERAX,
                            timestampMs = System.currentTimeMillis(),
                            relativePath = "${Environment.DIRECTORY_PICTURES}/CamExtLab",
                        ),
                    )
                }
                onSuccess("Foto tersimpan aman: $uriText")
            }

            override fun onError(exception: ImageCaptureException) {
                onError("Gagal mengambil foto (${exception.imageCaptureError}): ${exception.message}")
            }
        },
    )
}
