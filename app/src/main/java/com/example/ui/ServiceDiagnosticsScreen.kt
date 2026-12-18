package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraRear
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.FallbackAmber
import com.example.ui.theme.FallbackAmberContainer
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.StrippedCoral
import com.example.ui.theme.VerifiedEmerald
import com.example.ui.theme.VerifiedEmeraldContainer
import com.example.universalcameraextensions.ExtensionsService
import com.example.universalcameraextensions.SafeVendorBridge

@Composable
fun ServiceDiagnosticsScreen(
    uiState: CamExtUiState,
    onBindService: () -> Unit,
    onUnbindService: () -> Unit,
    onRunProbe: () -> Unit,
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
                .widthIn(max = 680.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ServiceSecurityCard(
                isBound = uiState.isServiceBound,
                authReport = uiState.authReport,
                onBindService = onBindService,
                onUnbindService = onUnbindService,
                onRunProbe = onRunProbe,
            )

            uiState.compatibilityReport?.let { report ->
                CrossOemCompatibilityCard(report = report)
                CameraHardwareSummaryCard(capabilities = report.cameraCapabilities)
            }

            RuntimeLogsConsoleCard(logs = uiState.diagnosticLogs)

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun ServiceSecurityCard(
    isBound: Boolean,
    authReport: ExtensionsService.AuthorizationReport?,
    onBindService: () -> Unit,
    onUnbindService: () -> Unit,
    onRunProbe: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Security,
                        contentDescription = null,
                        tint = OpticalCyan,
                        modifier = Modifier.size(22.dp),
                    )
                    Column {
                        Text(
                            text = "ExtensionsService Security",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = "exported=\"false\" · protectionLevel=\"signature\"",
                            style = MaterialTheme.typography.labelSmall,
                            color = VerifiedEmerald,
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (isBound) VerifiedEmeraldContainer else MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(
                        text = if (isBound) "BOUND" else "IDLE",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (isBound) VerifiedEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }
            }

            if (authReport != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TelemetryRow("Status Validasi", if (authReport.isAuthorized) "AUTHORIZED" else "DENIED", VerifiedEmerald)
                        TelemetryRow("Binder.getCallingUid()", authReport.callingUid.toString())
                        TelemetryRow("Process.myUid()", authReport.myUid.toString())
                        TelemetryRow("Custom Permission", authReport.requiredPermission)
                        Text(
                            text = authReport.reason,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                Text(
                    text = "Tekan Bind untuk menguji langsung isCallerAuthorized() dan verifikasi signature permission pada ExtensionsService.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = if (isBound) onUnbindService else onBindService,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("toggle_bind_service_button"),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(
                        imageVector = if (isBound) Icons.Filled.LinkOff else Icons.Filled.Link,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.size(8.dp))
                    Text(
                        text = if (isBound) {
                            stringResource(R.string.service_unbind_action)
                        } else {
                            stringResource(R.string.service_bind_action)
                        },
                    )
                }

                OutlinedButton(
                    onClick = onRunProbe,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("run_compatibility_probe_button"),
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Radar,
                        contentDescription = stringResource(R.string.service_probe_action),
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CrossOemCompatibilityCard(report: SafeVendorBridge.CompatibilityReport) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "Probe Kompatibilitas Lintas Merek",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )

            TelemetryRow("Perangkat", "${report.deviceLabel} (API ${report.androidSdkInt})")
            TelemetryRow(
                "Library androidx.camera.extensions.impl",
                if (report.hasOemExtensionsLibrary) "Tersedia (OEM)" else "Opsional / Tidak Ada (Aman)",
                if (report.hasOemExtensionsLibrary) VerifiedEmerald else FallbackAmber,
            )
            TelemetryRow(
                "Legacy OPlus ExtensionClient",
                if (report.hasLegacyOplusClientClass) "Terdeteksi" else "Tidak Ada (Dibersihkan)",
                VerifiedEmerald,
            )
            TelemetryRow(
                "VENDOR_ACTION Services",
                if (report.oemVendorServicesFound.isEmpty()) {
                    "0 (Gunakan CameraX Core)"
                } else {
                    "${report.oemVendorServicesFound.size} terdeteksi"
                },
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Text(
                text = "Uji queryOptionalProviderSafely() (Anti Force-Close)",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )

            report.providerProbes.forEach { probe ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (probe.fallbackApplied) {
                        FallbackAmberContainer.copy(alpha = 0.45f)
                    } else {
                        VerifiedEmeraldContainer.copy(alpha = 0.45f)
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = probe.authority,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = probe.statusLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (probe.fallbackApplied) FallbackAmber else VerifiedEmerald,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        Text(
                            text = probe.detail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CameraHardwareSummaryCard(
    capabilities: List<SafeVendorBridge.CameraDeviceCapability>,
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.CameraRear,
                    contentDescription = null,
                    tint = OpticalCyan,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "Inspeksi Camera2 Publik (Pengganti VendorUtil)",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            if (capabilities.isEmpty()) {
                Text(
                    text = "Tidak ada perangkat kamera Camera2 yang dapat dibaca pada environment saat ini.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                capabilities.forEach { cam ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Camera ID #${cam.cameraId} · ${cam.lensFacingLabel}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = cam.hardwareLevelLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = OpticalCyan,
                                )
                            }
                            Text(
                                text = "Max JPEG: ${cam.maxJpegResolution} · AF Auto: ${
                                    if (cam.supportsAutoFocus) "Ya" else "Tidak"
                                } · YUV_420_888: ${
                                    if (cam.supportsYuv420) "Ya" else "Tidak"
                                } · Flash: ${if (cam.supportsFlash) "Ya" else "Tidak"}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RuntimeLogsConsoleCard(logs: List<DiagnosticLogEntry>) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Terminal,
                    contentDescription = null,
                    tint = OpticalCyan,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = stringResource(R.string.service_logs_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            if (logs.isEmpty()) {
                Text(
                    text = "Belum ada log. Jalankan Bind Service atau Probe untuk melihat hasil verifikasi.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    logs.take(12).forEach { entry ->
                        Row(
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 6.dp)
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(if (entry.isWarning) FallbackAmber else VerifiedEmerald),
                            )
                            Text(
                                text = "[${entry.timestamp}] [${entry.tag}] ${entry.message}",
                                fontFamily = JetBrainsMonoFontFamily,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (entry.isWarning) FallbackAmber else MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TelemetryRow(
    label: String,
    value: String,
    valueColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.45f),
        )
        Text(
            text = value,
            fontFamily = JetBrainsMonoFontFamily,
            style = MaterialTheme.typography.labelSmall,
            color = valueColor,
            modifier = Modifier.weight(0.55f),
        )
    }
}
