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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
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
import com.example.ui.theme.StrippedCoralContainer
import com.example.ui.theme.VerifiedEmerald
import com.example.ui.theme.VerifiedEmeraldContainer
import com.example.universalcameraextensions.remote.RemoteStreamSessionBus
import com.example.universalcameraextensions.remote.StreamConnectionState
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

@Composable
fun RemoteSupportScreen(
    uiState: RemoteSupportUiState,
    onOpenRationale: () -> Unit,
    onDismissRationale: () -> Unit,
    onConfirmPermissionRequest: () -> Unit,
    onOpenSettings: () -> Unit,
    onEndpointChange: (String) -> Unit,
    onSessionIdChange: (String) -> Unit,
    onBearerTokenChange: (String) -> Unit,
    onConsentChange: (Boolean) -> Unit,
    onStartSession: () -> Unit,
    onToggleMutePause: () -> Unit,
    onStopSession: () -> Unit,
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

            // 1. Status izin eksplisit & penolakan / pencabutan
            RemotePermissionCard(
                uiState = uiState,
                onOpenRationale = onOpenRationale,
                onOpenSettings = onOpenSettings,
            )

            // 2. Viewfinder & Indikator Sesi Langsung (hanya bind kamera saat aktif & tidak mute)
            RemoteCameraMonitorCard(
                shouldBindCamera = shouldBindCamera,
                uiState = uiState,
            )

            // 3. Kontrol Start / Mute-Pause / Stop instan
            RemoteControlActionBar(
                uiState = uiState,
                onStartSession = onStartSession,
                onToggleMutePause = onToggleMutePause,
                onStopSession = onStopSession,
            )

            // 4. Konfigurasi Endpoint WSS & Token Ephemeral (tidak pernah hardcoded)
            EncryptedSessionConfigCard(
                uiState = uiState,
                onEndpointChange = onEndpointChange,
                onSessionIdChange = onSessionIdChange,
                onBearerTokenChange = onBearerTokenChange,
                onConsentChange = onConsentChange,
            )

            Spacer(modifier = Modifier.height(12.dp))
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
    // Saat Stop atau Mute, unbindAll() langsung dijalankan untuk melepas sensor kamera fisik!
    LaunchedEffect(shouldBindCamera) {
        hardwareError = null
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener(
            {
                try {
                    val provider = providerFuture.get()
                    provider.unbindAll()

                    if (!shouldBindCamera) {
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

                    provider.bindToLifecycle(
                        lifecycleOwner,
                        CameraSelector.DEFAULT_BACK_CAMERA,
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
                ProcessCameraProvider.getInstance(context).get().unbindAll()
            } catch (_: Throwable) {
            }
            analysisExecutor.shutdown()
        }
    }

    val (badgeText, badgeColor) = when {
        session.isServiceActive && session.isMuted -> "DIJEDA (MUTE) · 0 FPS" to FallbackAmber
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
                            text = "Saat sesi dimulai, indikator notifikasi persisten akan selalu muncul di bilah status.",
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

            // Status notice footer
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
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
        }
    }
}

@Composable
private fun RemoteControlActionBar(
    uiState: RemoteSupportUiState,
    onStartSession: () -> Unit,
    onToggleMutePause: () -> Unit,
    onStopSession: () -> Unit,
) {
    val active = uiState.session.isServiceActive
    val muted = uiState.session.isMuted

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

@Composable
private fun EncryptedSessionConfigCard(
    uiState: RemoteSupportUiState,
    onEndpointChange: (String) -> Unit,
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
                        text = "Konfigurasi Streaming Terenkripsi",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (uiState.isEndpointEncrypted) VerifiedEmeraldContainer else StrippedCoralContainer,
                ) {
                    Text(
                        text = if (uiState.isEndpointEncrypted) "TLS WSS" else "WAJIB WSS://",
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
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("remote_endpoint_input"),
            )

            OutlinedTextField(
                value = uiState.sessionId,
                onValueChange = onSessionIdChange,
                enabled = !locked,
                singleLine = true,
                label = { Text("ID Sesi Inspeksi / Tiket Support") },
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
                    Text("Token tidak ditanam di kode sumber dan hanya disimpan di RAM selama sesi aktif.")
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
                    text = "Saya menyetujui akses kamera jarak jauh secara transparan disertai notifikasi aktif.",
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
                        text = "Catatan Keamanan: Gunakan token JWT/OAuth berumur pendek dari backend autentikasi Anda. Koneksi non-TLS (ws:// / http://) ditolak oleh klien maupun AndroidManifest (usesCleartextTraffic=false).",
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
