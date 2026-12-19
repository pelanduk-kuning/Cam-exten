package com.example.ui

import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.R
import com.example.config.RuntimeEnvironment
import com.example.ui.theme.FallbackAmber
import com.example.ui.theme.FallbackAmberContainer
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.StrippedCoral
import com.example.ui.theme.StrippedCoralContainer
import com.example.ui.theme.VerifiedEmerald
import com.example.ui.theme.VerifiedEmeraldContainer
import com.example.universalcameraextensions.remote.RemoteStreamSessionBus
import com.example.universalcameraextensions.remote.StreamConnectionState
import com.example.universalcameraextensions.remote.WebCommandReceipt
import java.io.ByteArrayOutputStream
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private const val EMERGENCY_HOLD_DURATION_MS = 3000L

@Composable
fun RemoteSupportScreen(
    uiState: RemoteSupportUiState,
    onOpenRationale: () -> Unit,
    onDismissRationale: () -> Unit,
    onConfirmPermissionRequest: () -> Unit,
    onOpenSettings: () -> Unit,
    onEndpointChange: (String) -> Unit,
    onWebDashboardUrlChange: (String) -> Unit,
    onSaveEndpointSettings: () -> Unit,
    onResetEndpointSettings: () -> Unit,
    onCopyWebSyncJson: () -> Unit,
    onGenerateEphemeralSession: () -> Unit,
    onCopyEphemeralPairingJson: () -> Unit,
    onSessionIdChange: (String) -> Unit,
    onBearerTokenChange: (String) -> Unit,
    onConsentChange: (Boolean) -> Unit,
    onStartSession: () -> Unit,
    onToggleMutePause: () -> Unit,
    onStopSession: () -> Unit,
    onEmergencyHoldStop: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    val session = uiState.session
    val shouldBindCamera = uiState.cameraPermissionGranted && session.isServiceActive && !session.isMuted

    if (uiState.showRationaleDialog) {
        AlertDialog(
            onDismissRequest = onDismissRationale,
            icon = {
                Icon(
                    imageVector = Icons.Filled.NotificationsActive,
                    contentDescription = null,
                    tint = OpticalCyan,
                )
            },
            title = {
                Text(text = stringResource(R.string.remote_rationale_title))
            },
            text = {
                Text(
                    text = stringResource(R.string.remote_rationale_body),
                    style = MaterialTheme.typography.bodyMedium,
                )
            },
            confirmButton = {
                Button(
                    onClick = onConfirmPermissionRequest,
                    modifier = Modifier.testTag("confirm_remote_rationale_button"),
                ) {
                    Text(text = stringResource(R.string.remote_grant_camera_cta))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onDismissRationale,
                    modifier = Modifier.testTag("dismiss_remote_rationale_button"),
                ) {
                    Text("Batal")
                }
            },
        )
    }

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
                .widthIn(max = 680.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Header transparan
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.remote_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = stringResource(R.string.remote_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            // 0. Identitas Lingkungan Aktif (Debug/Staging vs Release/Prod) & Sinkronisasi Dashboard Web
            EnvironmentAndSyncCard(
                uiState = uiState,
                onCopyWebSyncJson = onCopyWebSyncJson,
            )

            // Banner Mode Inspeksi Terkunci Berbasis Web saat sesi aktif
            if (uiState.isLocalControlsLocked) {
                WebControlledLockBannerCard(
                    sessionId = session.sessionId,
                    host = session.endpointHost,
                    lensLabel = session.activeLensLabel,
                    isMuted = session.isMuted,
                    lastReceipt = session.lastWebCommandReceipt,
                )
            }

            // 1. Status izin eksplisit & penolakan / pencabutan
            RemotePermissionCard(
                uiState = uiState,
                onOpenRationale = onOpenRationale,
                onOpenSettings = onOpenSettings,
            )

            // 2. Viewfinder & Indikator Sesi Langsung (lensa ikut sinkron dengan perintah SWITCH_CAMERA dari web)
            RemoteCameraMonitorCard(
                shouldBindCamera = shouldBindCamera,
                uiState = uiState,
            )

            // 3. Kontrol Start / Read-Only Locked Controls + Pengaman Darurat Tahan 3 Detik
            RemoteControlActionBar(
                uiState = uiState,
                onStartSession = onStartSession,
                onToggleMutePause = onToggleMutePause,
                onStopSession = onStopSession,
                onEmergencyHoldStop = onEmergencyHoldStop,
            )

            // 4. Konfigurasi Endpoint WSS & Token Ephemeral (terpisah per lingkungan, tanpa login Gmail)
            EncryptedSessionConfigCard(
                uiState = uiState,
                onEndpointChange = onEndpointChange,
                onWebDashboardUrlChange = onWebDashboardUrlChange,
                onSaveEndpointSettings = onSaveEndpointSettings,
                onResetEndpointSettings = onResetEndpointSettings,
                onGenerateEphemeralSession = onGenerateEphemeralSession,
                onCopyEphemeralPairingJson = onCopyEphemeralPairingJson,
                onSessionIdChange = onSessionIdChange,
                onBearerTokenChange = onBearerTokenChange,
                onConsentChange = onConsentChange,
            )

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun EnvironmentAndSyncCard(
    uiState: RemoteSupportUiState,
    onCopyWebSyncJson: () -> Unit,
) {
    val isProd = uiState.environment == RuntimeEnvironment.PRODUCTION
    val envAccent = if (isProd) VerifiedEmerald else FallbackAmber
    val envBg = if (isProd) VerifiedEmeraldContainer.copy(alpha = 0.45f) else FallbackAmberContainer.copy(alpha = 0.35f)

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, envAccent.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("remote_environment_card"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = envBg,
                    border = BorderStroke(1.dp, envAccent.copy(alpha = 0.7f)),
                ) {
                    Text(
                        text = uiState.environment.badgeText,
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = envAccent,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }

                Text(
                    text = "ID: ${uiState.projectEnvId}",
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = OpticalCyan,
                )
            }

            Text(
                text = if (uiState.isEndpointEncrypted) {
                    "Endpoint WSS tervalidasi untuk ${uiState.environment.displayLabel}" +
                        if (uiState.isEndpointOverriddenLocally) " (pengaturan aplikasi lokal)." else " (dari variabel build)."
                } else {
                    "Endpoint WSS belum dikonfigurasi untuk ${uiState.environment.displayLabel}. Atur di kartu Konfigurasi di bawah atau melalui variabel build CI."
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (uiState.isEndpointEncrypted) MaterialTheme.colorScheme.onSurfaceVariant else FallbackAmber,
            )

            OutlinedButton(
                onClick = onCopyWebSyncJson,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("copy_web_sync_json_button"),
            ) {
                Icon(
                    imageVector = Icons.Filled.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Salin JSON Sinkronisasi Dashboard Web (Zero-Secret)")
            }
        }
    }
}

@Composable
private fun WebControlledLockBannerCard(
    sessionId: String,
    host: String,
    lensLabel: String,
    isMuted: Boolean,
    lastReceipt: WebCommandReceipt?,
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = FallbackAmberContainer.copy(alpha = 0.35f)),
        border = BorderStroke(1.5.dp, FallbackAmber),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("web_controlled_lock_banner"),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(FallbackAmber.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        tint = FallbackAmber,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.web_lock_banner_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "SESI $sessionId · ${host.ifBlank { "WSS TLS" }}",
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = FallbackAmber,
                    )
                }
                Icon(
                    imageVector = Icons.Filled.Language,
                    contentDescription = null,
                    tint = OpticalCyan,
                    modifier = Modifier.size(20.dp),
                )
            }

            Text(
                text = stringResource(R.string.web_lock_banner_body),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusChip(
                    label = "LENSA: $lensLabel",
                    ok = true,
                    modifier = Modifier.weight(1f),
                )
                StatusChip(
                    label = if (isMuted) "STATUS: MUTE (WEB)" else "STATUS: LIVE (WEB)",
                    ok = !isMuted,
                    modifier = Modifier.weight(1f),
                )
            }

            lastReceipt?.let { receipt ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (receipt.accepted) {
                        VerifiedEmeraldContainer.copy(alpha = 0.5f)
                    } else {
                        StrippedCoralContainer.copy(alpha = 0.6f)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("last_web_command_receipt"),
                ) {
                    Text(
                        text = "Perintah Web [${receipt.action.wireName}]: ${receipt.detail}",
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun RemotePermissionCard(
    uiState: RemoteSupportUiState,
    onOpenRationale: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val allOk = uiState.cameraPermissionGranted && uiState.notificationPermissionGranted
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            1.dp,
            if (uiState.cameraPermissionGranted) VerifiedEmerald.copy(alpha = 0.45f) else FallbackAmber.copy(alpha = 0.6f),
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (allOk) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                    contentDescription = null,
                    tint = if (allOk) VerifiedEmerald else FallbackAmber,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "Izin Eksplisit & Transparansi Notifikasi",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatusChip(
                    label = "CAMERA: ${if (uiState.cameraPermissionGranted) "AKTIF" else "DITOLAK"}",
                    ok = uiState.cameraPermissionGranted,
                    modifier = Modifier.weight(1f),
                )
                StatusChip(
                    label = "NOTIFIKASI: ${if (uiState.notificationPermissionGranted) "AKTIF" else "OPSIONAL"}",
                    ok = uiState.notificationPermissionGranted,
                    modifier = Modifier.weight(1f),
                )
            }

            if (!uiState.cameraPermissionGranted) {
                Text(
                    text = if (uiState.permissionDeniedOnce) {
                        "Izin kamera ditolak atau dicabut. Kamera tetap terkunci aman hingga Anda mengizinkannya kembali."
                    } else {
                        "Kamera tidak akan dibuka sebelum Anda membaca penjelasan izin dan menyetujui akses."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Button(
                        onClick = onOpenRationale,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("request_remote_permissions_button"),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Text(text = stringResource(R.string.remote_grant_camera_cta))
                    }
                    OutlinedButton(
                        onClick = onOpenSettings,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("remote_open_settings_button"),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = stringResource(R.string.perm_open_settings),
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RemoteCameraMonitorCard(
    shouldBindCamera: Boolean,
    uiState: RemoteSupportUiState,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val session = uiState.session
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val lastFrameTimestamp = remember { AtomicLong(0L) }
    var hardwareError by remember { mutableStateOf<String?>(null) }

    // Bind kamera HANYA ketika izin aktif + Foreground Service aktif + tidak sedang mute.
    // Otomatis re-bind ketika Dashboard Web mengirim perintah SWITCH_CAMERA (activeLensFacing berubah).
    LaunchedEffect(shouldBindCamera, session.activeLensFacing) {
        hardwareError = null
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener(
            {
                if (!isActive) return@addListener
                try {
                    val provider = providerFuture.get()
                    provider.unbindAll()

                    if (!shouldBindCamera || analysisExecutor.isShutdown) {
                        return@addListener
                    }

                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }

                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                        .also { imageAnalysis ->
                            imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                try {
                                    val now = System.currentTimeMillis()
                                    // Batasi laju pengiriman frame ke ~2 FPS untuk kestabilan jaringan inspeksi
                                    if (now - lastFrameTimestamp.get() >= 500L) {
                                        lastFrameTimestamp.set(now)
                                        val jpeg = imageProxyToJpeg(imageProxy)
                                        if (jpeg != null) {
                                            RemoteStreamSessionBus.transmitCameraFrameIfActive(jpeg, now)
                                        }
                                    }
                                } finally {
                                    imageProxy.close()
                                }
                            }
                        }

                    val preferredSelector = CameraSelector.Builder()
                        .requireLensFacing(session.activeLensFacing)
                        .build()
                    val alternateSelector = if (session.activeLensFacing == CameraSelector.LENS_FACING_BACK) {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    } else {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    }

                    val selector = when {
                        provider.hasCamera(preferredSelector) -> preferredSelector
                        provider.hasCamera(alternateSelector) -> alternateSelector
                        else -> {
                            hardwareError = "Tidak ada sensor kamera yang tersedia di perangkat ini."
                            return@addListener
                        }
                    }

                    provider.bindToLifecycle(
                        lifecycleOwner,
                        selector,
                        preview,
                        analysis,
                    )
                } catch (e: Throwable) {
                    hardwareError = "Kamera tidak dapat diikat: ${e.localizedMessage ?: e.javaClass.simpleName}"
                }
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            try {
                val future = ProcessCameraProvider.getInstance(context)
                if (future.isDone) {
                    future.get().unbindAll()
                }
            } catch (_: Throwable) {
            }
            analysisExecutor.shutdown()
        }
    }

    val (badgeText, badgeColor) = when {
        session.isServiceActive && session.isMuted -> "DIJEDA (MUTE) · 0 FPS" to FallbackAmber
        session.isServiceActive && session.webControlledLockActive -> "WEB LOCKED · ${session.activeLensLabel}" to VerifiedEmerald
        session.connectionState is StreamConnectionState.Connected -> "LIVE · TLS WSS" to VerifiedEmerald
        session.connectionState is StreamConnectionState.Connecting -> "MENGHUBUNGKAN WSS..." to OpticalCyan
        session.connectionState is StreamConnectionState.Error -> "ERROR JARINGAN" to StrippedCoral
        else -> "IDLE · KAMERA DILEPAS" to MaterialTheme.colorScheme.onSurfaceVariant
    }

    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF070A10)),
        border = BorderStroke(
            1.5.dp,
            if (session.isServiceActive && !session.isMuted) OpticalCyan else MaterialTheme.colorScheme.outline,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 10f)
                    .background(Color(0xFF070A10)),
                contentAlignment = Alignment.Center,
            ) {
                if (shouldBindCamera && hardwareError == null) {
                    AndroidView(
                        factory = { previewView },
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(20.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceVariant),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (session.isMuted) Icons.Filled.VideocamOff else Icons.Filled.Videocam,
                                contentDescription = null,
                                tint = if (session.isMuted) FallbackAmber else OpticalCyan,
                                modifier = Modifier.size(26.dp),
                            )
                        }
                        Text(
                            text = when {
                                hardwareError != null -> hardwareError ?: ""
                                session.isMuted -> "Kamera Dijeda (Mute) — Sensor Dilepas"
                                else -> "Kamera Nonaktif & Sumber Daya Dilepas"
                            },
                            style = MaterialTheme.typography.titleSmall,
                            color = Color.White,
                        )
                        Text(
                            text = "Saat sesi dimulai, layar masuk mode read-only terkunci ke Dashboard Web dengan notifikasi persisten aktif.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF94A3B8),
                        )
                    }
                }

                // HUD Status pill
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .align(Alignment.TopCenter)
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0xCC0B0E14),
                        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.7f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(badgeColor),
                            )
                            Text(
                                text = badgeText,
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                            )
                        }
                    }

                    if (session.isServiceActive) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0xCC0B0E14),
                        ) {
                            Text(
                                text = "FRAMES: ${session.framesTransmitted}",
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = OpticalCyan,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            )
                        }
                    }
                }
            }

            // Status notice footer (+ sinkronisasi event kamera lokal jika aktif)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = OpticalCyan,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = session.statusNotice,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("remote_status_notice"),
                    )
                }
                session.lastLocalCameraSync?.let { syncInfo ->
                    Text(
                        text = "Sinkron kamera lokal: $syncInfo",
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = VerifiedEmerald,
                        modifier = Modifier.padding(start = 26.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun RemoteControlActionBar(
    uiState: RemoteSupportUiState,
    onStartSession: () -> Unit,
    onToggleMutePause: () -> Unit,
    onStopSession: () -> Unit,
    onEmergencyHoldStop: () -> Unit,
) {
    val active = uiState.session.isServiceActive
    val muted = uiState.session.isMuted
    val webLocked = uiState.isLocalControlsLocked

    if (!active) {
        Button(
            onClick = onStartSession,
            enabled = uiState.canStartSession,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .testTag("start_remote_session_button"),
        ) {
            Icon(
                imageVector = Icons.Filled.Videocam,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.remote_start_cta),
                style = MaterialTheme.typography.labelLarge,
            )
        }
    } else if (webLocked) {
        // MODE KONTROL TERKUNCI BERBASIS WEB:
        // Tombol operasional (Mute/Unmute & Switch Camera) dinonaktifkan (read-only),
        // dan penghentian darurat lokal membutuhkan tekan-tahan sengaja 3 detik.
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onToggleMutePause,
                    enabled = false,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .testTag("locked_mute_remote_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (muted) "Mute (Web)" else "Live (Web)",
                        maxLines = 1,
                    )
                }

                OutlinedButton(
                    onClick = {},
                    enabled = false,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .testTag("locked_switch_camera_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Cameraswitch,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Lensa: ${uiState.session.activeLensLabel}",
                        maxLines = 1,
                    )
                }
            }

            HoldToEmergencyStopButton(
                onConfirmedStop = onEmergencyHoldStop,
            )
        }
    } else {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onToggleMutePause,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.5.dp, if (muted) VerifiedEmerald else FallbackAmber),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
                    .testTag("toggle_mute_remote_button"),
            ) {
                Icon(
                    imageVector = if (muted) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                    contentDescription = null,
                    tint = if (muted) VerifiedEmerald else FallbackAmber,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(if (muted) R.string.remote_resume_cta else R.string.remote_pause_cta),
                    color = if (muted) VerifiedEmerald else FallbackAmber,
                )
            }

            Button(
                onClick = onStopSession,
                shape = RoundedCornerShape(14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = StrippedCoral,
                    contentColor = Color.White,
                ),
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 52.dp)
                    .testTag("stop_remote_session_button"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Stop,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = stringResource(R.string.remote_stop_cta))
            }
        }
    }
}

/**
 * Tombol pengaman darurat lokal dengan mekanisme tekan-tahan sengaja selama 3 detik.
 * Sentuhan singkat / tidak sengaja akan diabaikan sehingga sesi inspeksi tidak terputus.
 */
@Composable
private fun HoldToEmergencyStopButton(
    onConfirmedStop: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var holdProgress by remember { mutableFloatStateOf(0f) }
    var isHolding by remember { mutableStateOf(false) }
    var shortTapNotice by remember { mutableStateOf(false) }
    val idleLabel = stringResource(R.string.web_lock_hold_stop_idle)

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(StrippedCoralContainer)
                .border(1.5.dp, StrippedCoral, RoundedCornerShape(14.dp))
                .semantics {
                    contentDescription = idleLabel
                }
                .pointerInput(onConfirmedStop) {
                    detectTapGestures(
                        onPress = {
                            shortTapNotice = false
                            isHolding = true
                            holdProgress = 0f
                            val startMs = System.currentTimeMillis()
                            var completed = false

                            val timerJob = scope.launch {
                                try {
                                    while (true) {
                                        val elapsed = System.currentTimeMillis() - startMs
                                        val fraction = (elapsed.toFloat() / EMERGENCY_HOLD_DURATION_MS.toFloat())
                                            .coerceIn(0f, 1f)
                                        holdProgress = fraction
                                        if (elapsed >= EMERGENCY_HOLD_DURATION_MS) {
                                            completed = true
                                            onConfirmedStop()
                                            break
                                        }
                                        delay(40L)
                                    }
                                } catch (_: CancellationException) {
                                }
                            }

                            tryAwaitRelease()
                            timerJob.cancel()
                            isHolding = false
                            if (!completed) {
                                holdProgress = 0f
                                shortTapNotice = true
                            }
                        },
                    )
                }
                .testTag("emergency_hold_stop_button"),
            contentAlignment = Alignment.Center,
        ) {
            // Indikator progres pengisian saat pengguna menahan tombol
            if (holdProgress > 0f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxWidth(holdProgress)
                        .fillMaxHeight()
                        .background(StrippedCoral.copy(alpha = 0.78f)),
                )
            }

            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Stop,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(20.dp),
                )
                val remainingSec = ((1f - holdProgress) * (EMERGENCY_HOLD_DURATION_MS / 1000f))
                    .coerceAtLeast(0f)
                Text(
                    text = if (isHolding) {
                        String.format(Locale.US, "Tahan terus... %.1f dtk", remainingSec)
                    } else {
                        idleLabel
                    },
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                )
            }
        }

        Text(
            text = if (shortTapNotice) {
                "Sentuhan singkat diabaikan agar inspeksi tidak terputus. Tahan 3 detik penuh untuk menghentikan darurat."
            } else {
                stringResource(R.string.web_lock_hold_stop_hint)
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (shortTapNotice) FallbackAmber else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("emergency_hold_stop_hint"),
        )
    }
}

@Composable
private fun EncryptedSessionConfigCard(
    uiState: RemoteSupportUiState,
    onEndpointChange: (String) -> Unit,
    onWebDashboardUrlChange: (String) -> Unit,
    onSaveEndpointSettings: () -> Unit,
    onResetEndpointSettings: () -> Unit,
    onGenerateEphemeralSession: () -> Unit,
    onCopyEphemeralPairingJson: () -> Unit,
    onSessionIdChange: (String) -> Unit,
    onBearerTokenChange: (String) -> Unit,
    onConsentChange: (Boolean) -> Unit,
) {
    val locked = uiState.session.isServiceActive

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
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
                        imageVector = Icons.Filled.Lock,
                        contentDescription = null,
                        tint = OpticalCyan,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = "Konfigurasi Endpoint & Sesi (${uiState.environment.wireName.uppercase()})",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (uiState.isEndpointEncrypted) VerifiedEmeraldContainer else StrippedCoralContainer,
                ) {
                    Text(
                        text = if (uiState.isEndpointEncrypted) "TLS WSS" else "BELUM VALID",
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (uiState.isEndpointEncrypted) VerifiedEmerald else StrippedCoral,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            OutlinedTextField(
                value = uiState.endpointUrl,
                onValueChange = onEndpointChange,
                enabled = !locked,
                singleLine = true,
                label = { Text("Endpoint WebSocket Terenkripsi (wss://)") },
                placeholder = { Text("wss://relay-anda.domain.com/ws/camera") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("remote_endpoint_input"),
            )

            OutlinedTextField(
                value = uiState.webDashboardUrl,
                onValueChange = onWebDashboardUrlChange,
                enabled = !locked,
                singleLine = true,
                label = { Text("URL Dashboard Web (https://, Opsional)") },
                placeholder = { Text("https://dashboard.domain.com") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("remote_web_dashboard_input"),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onSaveEndpointSettings,
                    enabled = !locked,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("save_endpoint_settings_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Save,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Simpan Endpoint")
                }

                OutlinedButton(
                    onClick = onResetEndpointSettings,
                    enabled = !locked,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("reset_endpoint_settings_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "Reset ke konfigurasi default build",
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Reset")
                }
            }

            uiState.configFeedback?.let { feedback ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = VerifiedEmeraldContainer.copy(alpha = 0.45f),
                    border = BorderStroke(1.dp, VerifiedEmerald.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("remote_config_feedback"),
                ) {
                    Text(
                        text = feedback,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onGenerateEphemeralSession,
                    enabled = !locked,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("generate_ephemeral_session_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.VpnKey,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Buat Sesi Acak")
                }

                OutlinedButton(
                    onClick = onCopyEphemeralPairingJson,
                    enabled = uiState.sessionId.trim().length >= 4 && uiState.bearerToken.trim().length >= 8,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("copy_ephemeral_pairing_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.ContentCopy,
                        contentDescription = "Salin pairing kode sesi & token sementara",
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Salin Pairing")
                }
            }

            OutlinedTextField(
                value = uiState.sessionId,
                onValueChange = onSessionIdChange,
                enabled = !locked,
                singleLine = true,
                label = { Text("Kode Sesi / Room ID Sementara") },
                placeholder = { Text("Ketuk 'Buat Sesi Acak' atau isi Room ID") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("remote_session_id_input"),
            )

            OutlinedTextField(
                value = uiState.bearerToken,
                onValueChange = onBearerTokenChange,
                enabled = !locked,
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                label = { Text("Token Sesi Sementara (Bearer, min. 8 karakter)") },
                supportingText = {
                    Text("Tanpa login Gmail: kode ruang & token acak dibuat per sesi, hanya berada di RAM, dan tidak pernah disimpan ke disk.")
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("remote_token_input"),
            )

            // Persetujuan eksplisit pengguna
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Checkbox(
                    checked = uiState.userConsentChecked,
                    onCheckedChange = onConsentChange,
                    enabled = !locked,
                    modifier = Modifier.testTag("remote_consent_checkbox"),
                )
                Text(
                    text = "Saya menyetujui akses kamera jarak jauh transparan & penguncian kontrol lokal ke Dashboard Web selama inspeksi aktif.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(end = 8.dp),
                )
            }

            uiState.validationError?.let { err ->
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = StrippedCoralContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = StrippedCoral,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = FallbackAmberContainer.copy(alpha = 0.4f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Shield,
                        contentDescription = null,
                        tint = FallbackAmber,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = "Catatan Keamanan: Konfigurasi Debug/Staging dan Release/Production dipisahkan otomatis via BuildConfig & penyimpanan lokal terisolasi. Build Production menolak endpoint staging/dev/localhost dan koneksi non-TLS.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun StatusChip(
    label: String,
    ok: Boolean,
    modifier: Modifier = Modifier,
) {
    val accent = if (ok) VerifiedEmerald else StrippedCoral
    val bg = if (ok) VerifiedEmeraldContainer else StrippedCoralContainer
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontFamily = JetBrainsMonoFontFamily,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
        )
    }
}

private fun imageProxyToJpeg(image: ImageProxy): ByteArray? {
    if (image.format != ImageFormat.YUV_420_888) return null
    return try {
        val yBuffer = image.planes[0].buffer
        val uBuffer = image.planes[1].buffer
        val vBuffer = image.planes[2].buffer

        val ySize = yBuffer.remaining()
        val uSize = uBuffer.remaining()
        val vSize = vBuffer.remaining()

        val nv21 = ByteArray(ySize + uSize + vSize)
        yBuffer.get(nv21, 0, ySize)
        vBuffer.get(nv21, ySize, vSize)
        uBuffer.get(nv21, ySize + vSize, uSize)

        val yuvImage = YuvImage(nv21, ImageFormat.NV21, image.width, image.height, null)
        ByteArrayOutputStream().use { out ->
            yuvImage.compressToJpeg(Rect(0, 0, image.width, image.height), 60, out)
            out.toByteArray()
        }
    } catch (_: Throwable) {
        null
    }
}
