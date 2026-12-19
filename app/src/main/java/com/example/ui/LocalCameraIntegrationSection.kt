package com.example.ui

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraEnhance
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.outlined.BrokenImage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.ui.theme.FallbackAmber
import com.example.ui.theme.FallbackAmberContainer
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.VerifiedEmerald
import com.example.ui.theme.VerifiedEmeraldContainer
import com.example.universalcameraextensions.localcamera.IntegratedCaptureItem
import com.example.universalcameraextensions.localcamera.LocalCameraHardwareState
import com.example.universalcameraextensions.localcamera.LocalCaptureSource
import com.example.universalcameraextensions.localcamera.LocalIntegrationSyncStatus
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LocalCameraIntegrationSection(
    autoSyncEnabled: Boolean,
    hardwareState: LocalCameraHardwareState,
    autoIntegrationStatus: LocalIntegrationSyncStatus,
    integratedCaptures: List<IntegratedCaptureItem>,
    lastIntegrationEvent: String?,
    onToggleAutoSync: (Boolean) -> Unit,
    onLaunchNativeCamera: () -> Unit,
    onTestCameraBridge: () -> Unit,
    onRemoveCapture: (String) -> Unit,
    locked: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var inspectedItem by remember { mutableStateOf<IntegratedCaptureItem?>(null) }

    inspectedItem?.let { item ->
        CaptureInspectionDialog(
            item = item,
            onRemove = {
                onRemoveCapture(item.id)
                inspectedItem = null
            },
            onDismiss = { inspectedItem = null },
        )
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("local_camera_integration_card"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Header + Switch sinkronisasi otomatis
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Sync,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column {
                        Text(
                            text = stringResource(R.string.local_camera_section_title),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            text = if (locked) {
                                "Terkunci selama Mode Inspeksi Web"
                            } else {
                                stringResource(R.string.local_camera_auto_sync_label)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (locked) {
                                FallbackAmber
                            } else if (autoSyncEnabled) {
                                VerifiedEmerald
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }

                Switch(
                    checked = autoSyncEnabled,
                    onCheckedChange = onToggleAutoSync,
                    enabled = !locked,
                    modifier = Modifier.testTag("auto_sync_camera_switch"),
                )
            }

            Text(
                text = stringResource(R.string.local_camera_section_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            // Status real-time CameraManager & Handler Intent Sistem
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val hwColor = when {
                    hardwareState.isAnyCameraBusy -> FallbackAmber
                    hardwareState.isMonitoring && autoSyncEnabled -> VerifiedEmerald
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                val hwBg = when {
                    hardwareState.isAnyCameraBusy -> FallbackAmberContainer
                    hardwareState.isMonitoring && autoSyncEnabled -> VerifiedEmeraldContainer
                    else -> MaterialTheme.colorScheme.surfaceVariant
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = hwBg.copy(alpha = 0.7f),
                    border = BorderStroke(1.dp, hwColor.copy(alpha = 0.45f)),
                    modifier = Modifier.weight(1f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(hwColor),
                        )
                        Text(
                            text = when {
                                hardwareState.isAnyCameraBusy -> "Kamera Lokal Sibuk"
                                hardwareState.totalCameraCount > 0 -> "${hardwareState.totalCameraCount} Sensor Siaga"
                                else -> "Observer Aktif"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                val intentColor = if (hardwareState.isRegisteredAsCameraHandler) OpticalCyan else FallbackAmber
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, intentColor.copy(alpha = 0.45f)),
                    modifier = Modifier.weight(1f),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Link,
                            contentDescription = null,
                            tint = intentColor,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = if (hardwareState.isRegisteredAsCameraHandler) {
                                "IMAGE_CAPTURE Aktif"
                            } else {
                                "Intent Terdaftar"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Event log ringkas & status hasil hook integrasi otomatis
            val (syncLabel, syncColor) = when (autoIntegrationStatus) {
                is LocalIntegrationSyncStatus.SyncedRemote ->
                    "[SYNC REMOTE ${autoIntegrationStatus.timestamp}] ${autoIntegrationStatus.message}" to VerifiedEmerald
                is LocalIntegrationSyncStatus.LocalFallback ->
                    "[FALLBACK LOKAL ${autoIntegrationStatus.timestamp}] ${autoIntegrationStatus.message}" to OpticalCyan
                is LocalIntegrationSyncStatus.GuardBlocked ->
                    "[GUARD ${autoIntegrationStatus.timestamp}] ${autoIntegrationStatus.message}" to FallbackAmber
                is LocalIntegrationSyncStatus.Syncing ->
                    "[SINKRONISASI] ${autoIntegrationStatus.message}" to OpticalCyan
                LocalIntegrationSyncStatus.Idle ->
                    (lastIntegrationEvent ?: hardwareState.lastEventSummary) to MaterialTheme.colorScheme.onSurfaceVariant
            }
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                border = BorderStroke(1.dp, syncColor.copy(alpha = 0.35f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("auto_integration_status_strip"),
            ) {
                Text(
                    text = syncLabel,
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                )
            }

            // Tombol aksi pemanggilan kamera lokal & uji Intent Bridge
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onLaunchNativeCamera,
                    enabled = !locked,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("launch_native_camera_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.PhotoCamera,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.local_camera_launch_native_cta),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                OutlinedButton(
                    onClick = onTestCameraBridge,
                    enabled = !locked,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("test_camera_bridge_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.CameraEnhance,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.local_camera_test_bridge_cta),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            // Daftar foto terintegrasi otomatis
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.local_camera_recent_title),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = "${integratedCaptures.size} item",
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = OpticalCyan,
                    )
                }

                if (integratedCaptures.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.background.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = stringResource(R.string.local_camera_empty_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                } else {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.testTag("integrated_captures_row"),
                    ) {
                        items(integratedCaptures, key = { it.id }) { item ->
                            IntegratedCaptureThumbnailCard(
                                item = item,
                                onClick = { inspectedItem = item },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IntegratedCaptureThumbnailCard(
    item: IntegratedCaptureItem,
    onClick: () -> Unit,
) {
    val badgeColor = when (item.source) {
        LocalCaptureSource.LOCAL_INTENT_BRIDGE -> OpticalCyan
        LocalCaptureSource.NATIVE_CAMERA_LAUNCH -> VerifiedEmerald
        LocalCaptureSource.AUTO_MEDIA_SYNC -> FallbackAmber
        LocalCaptureSource.IN_APP_CAMERAX -> MaterialTheme.colorScheme.primary
    }

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.5f)),
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .width(122.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .testTag("integrated_capture_item_${item.id}"),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp)
                    .background(Color(0xFF0A0E16)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.BrokenImage,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.size(24.dp),
                )
                AsyncImage(
                    model = Uri.parse(item.uriString),
                    contentDescription = item.displayName,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = Color(0xCC0B0E14),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp),
                ) {
                    Text(
                        text = item.source.badge,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeColor,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }

            Column(
                modifier = Modifier.padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = item.displayName,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(item.timestampMs)),
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun CaptureInspectionDialog(
    item: IntegratedCaptureItem,
    onRemove: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = item.displayName,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(4f / 3f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color.Black)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    AsyncImage(
                        model = Uri.parse(item.uriString),
                        contentDescription = item.displayName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Text(
                    text = "Sumber: ${item.source.badge} — ${item.source.description}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                item.callerPackage?.let { caller ->
                    Text(
                        text = "Pemanggil: $caller",
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = OpticalCyan,
                    )
                }
                Text(
                    text = "URI: ${item.uriString}",
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Tutup")
            }
        },
        dismissButton = {
            TextButton(onClick = onRemove) {
                Icon(
                    imageVector = Icons.Filled.DeleteOutline,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Hapus dari Feed")
            }
        },
    )
}
