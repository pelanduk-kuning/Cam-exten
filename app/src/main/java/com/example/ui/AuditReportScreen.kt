package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BuildCircle
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.OpticalCyanContainer
import com.example.ui.theme.StrippedCoral
import com.example.ui.theme.StrippedCoralContainer
import com.example.ui.theme.VerifiedEmerald
import com.example.ui.theme.VerifiedEmeraldContainer
import com.example.universalcameraextensions.AuditSeverity
import com.example.universalcameraextensions.DecompiledFileAuditItem

@Composable
fun AuditReportScreen(
    uiState: CamExtUiState,
    onSelectFilter: (AuditSeverity?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val filtered = if (uiState.selectedAuditFilter == null) {
        uiState.auditItems
    } else {
        uiState.auditItems.filter { it.severity == uiState.selectedAuditFilter }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.audit_header_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = stringResource(R.string.audit_header_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        FilterChip(
                            selected = uiState.selectedAuditFilter == null,
                            onClick = { onSelectFilter(null) },
                            label = { Text("Semua (${uiState.auditItems.size})") },
                            modifier = Modifier.testTag("audit_filter_all"),
                        )
                    }
                    item {
                        FilterChip(
                            selected = uiState.selectedAuditFilter == AuditSeverity.SECURITY_HARDENED,
                            onClick = { onSelectFilter(AuditSeverity.SECURITY_HARDENED) },
                            label = { Text("Keamanan") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = VerifiedEmeraldContainer,
                                selectedLabelColor = VerifiedEmerald,
                            ),
                            modifier = Modifier.testTag("audit_filter_security"),
                        )
                    }
                    item {
                        FilterChip(
                            selected = uiState.selectedAuditFilter == AuditSeverity.REMOVED_VENDOR,
                            onClick = { onSelectFilter(AuditSeverity.REMOVED_VENDOR) },
                            label = { Text("Hapus OEM") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = StrippedCoralContainer,
                                selectedLabelColor = StrippedCoral,
                            ),
                            modifier = Modifier.testTag("audit_filter_vendor"),
                        )
                    }
                    item {
                        FilterChip(
                            selected = uiState.selectedAuditFilter == AuditSeverity.REFACTORED_CAMERAX,
                            onClick = { onSelectFilter(AuditSeverity.REFACTORED_CAMERAX) },
                            label = { Text("CameraX") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = OpticalCyanContainer,
                                selectedLabelColor = OpticalCyan,
                            ),
                            modifier = Modifier.testTag("audit_filter_camerax"),
                        )
                    }
                }
            }
        }

        items(filtered, key = { it.fileName }) { item ->
            AuditFileCard(
                item = item,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
            )
        }

        item { Spacer(modifier = Modifier.height(16.dp)) }
    }
}

@Composable
private fun AuditFileCard(
    item: DecompiledFileAuditItem,
    modifier: Modifier = Modifier,
) {
    val (badgeLabel, badgeColor, badgeBg, icon) = when (item.severity) {
        AuditSeverity.SECURITY_HARDENED -> Quad(
            "DIAMANKAN",
            VerifiedEmerald,
            VerifiedEmeraldContainer,
            Icons.Filled.VerifiedUser,
        )
        AuditSeverity.REMOVED_VENDOR -> Quad(
            "OEM DIHAPUS",
            StrippedCoral,
            StrippedCoralContainer,
            Icons.Filled.DeleteSweep,
        )
        AuditSeverity.REFACTORED_CAMERAX -> Quad(
            "CAMERAX",
            OpticalCyan,
            OpticalCyanContainer,
            Icons.Filled.BuildCircle,
        )
    }

    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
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
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = badgeColor,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = item.fileName,
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = badgeBg,
                ) {
                    Text(
                        text = badgeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeColor,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                    )
                }
            }

            AuditDetailBlock(title = "Fungsi Awal", body = item.originalRole)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            AuditDetailBlock(
                title = "Ketergantungan Vendor / Risiko",
                body = item.vendorCoupling,
                titleColor = StrippedCoral,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            AuditDetailBlock(
                title = "Solusi Bersih & Universal",
                body = item.cleanReplacement,
                titleColor = VerifiedEmerald,
            )
        }
    }
}

@Composable
private fun AuditDetailBlock(
    title: String,
    body: String,
    titleColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.primary,
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelMedium,
            color = titleColor,
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}

private data class Quad<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D,
)
