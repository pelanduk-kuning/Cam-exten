package com.example.ui

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.GpsFixed
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.maps.DeviceLocationFix
import com.example.maps.GeoPoint
import com.example.maps.MapInspectionPin
import com.example.maps.MapPinSource
import com.example.maps.MapScreenUiState
import com.example.maps.RadarOverlayStyle
import com.example.ui.theme.FallbackAmber
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OpticalCyan
import com.example.ui.theme.StrippedCoral
import com.example.ui.theme.StrippedCoralContainer
import com.example.ui.theme.VerifiedEmerald
import com.example.ui.theme.VerifiedEmeraldContainer
import java.util.Locale

private val DEFAULT_JAKARTA_POINT = GeoPoint(-6.2088, 106.8456)

@Composable
fun GoogleMapScreen(
    uiState: MapScreenUiState,
    onRequestLocationPermission: () -> Unit,
    onOpenSettings: () -> Unit,
    onLocateMe: () -> Unit,
    onSelectRadarStyle: (RadarOverlayStyle) -> Unit,
    onToggleAutoGeotag: (Boolean) -> Unit,
    onSavePin: (title: String, note: String, lat: Double, lng: Double, accuracy: Double) -> Unit,
    onSelectPin: (MapInspectionPin?) -> Unit,
    onDeletePin: (String) -> Unit,
    onOpenExternalGoogleMaps: (lat: Double, lng: Double, label: String) -> Unit,
    onProxyBaseUrlChange: (String) -> Unit,
    onSaveProxyBaseUrl: () -> Unit,
    onResolveProxyAddress: (lat: Double, lng: Double) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scrollState = rememberScrollState()
    var pendingPinDraft by remember { mutableStateOf<Triple<Double, Double, Double>?>(null) }
    var zoomScale by remember { mutableFloatStateOf(1.0f) }

    pendingPinDraft?.let { (draftLat, draftLng, draftAcc) ->
        AddMapPinDialog(
            latitude = draftLat,
            longitude = draftLng,
            isSaving = uiState.isSavingPin,
            onConfirm = { title, note ->
                onSavePin(title, note, draftLat, draftLng, draftAcc)
                pendingPinDraft = null
            },
            onDismiss = { pendingPinDraft = null },
        )
    }

    val focusPoint = remember(uiState.selectedPin, uiState.currentLocation, uiState.pins) {
        uiState.selectedPin?.let { GeoPoint(it.latitude, it.longitude) }
            ?: uiState.currentLocation?.let { GeoPoint(it.latitude, it.longitude) }
            ?: uiState.pins.firstOrNull()?.let { GeoPoint(it.latitude, it.longitude) }
            ?: DEFAULT_JAKARTA_POINT
    }
    val focusLabel = uiState.selectedPin?.title
        ?: if (uiState.currentLocation != null) "Lokasi GPS Saat Ini" else "Jakarta (Default)"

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
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = stringResource(R.string.map_title),
                    style = MaterialTheme.typography.headlineSmall,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = stringResource(R.string.map_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (!uiState.locationPermissionGranted) {
                LocationPermissionBannerCard(
                    onGrantLocation = onRequestLocationPermission,
                    onOpenSettings = onOpenSettings,
                )
            }

            ZeroKeyMapViewportCard(
                uiState = uiState,
                focusPoint = focusPoint,
                zoomScale = zoomScale,
                onZoomIn = { zoomScale = (zoomScale * 1.5f).coerceAtMost(8.0f) },
                onZoomOut = { zoomScale = (zoomScale / 1.5f).coerceAtLeast(0.25f) },
                onCanvasTapped = { tapped ->
                    pendingPinDraft = Triple(tapped.latitude, tapped.longitude, 0.0)
                },
                onOpenExternalGoogleMaps = {
                    onOpenExternalGoogleMaps(focusPoint.latitude, focusPoint.longitude, focusLabel)
                },
            )

            RadarStyleSelectorRow(
                selected = uiState.radarStyle,
                onSelect = onSelectRadarStyle,
            )

            GpsTelemetryAndActionsCard(
                uiState = uiState,
                focusPoint = focusPoint,
                focusLabel = focusLabel,
                onLocateMe = {
                    if (uiState.locationPermissionGranted) {
                        onLocateMe()
                    } else {
                        onRequestLocationPermission()
                    }
                },
                onDropCurrentPin = {
                    val loc = uiState.currentLocation
                    val lat = loc?.latitude ?: focusPoint.latitude
                    val lng = loc?.longitude ?: focusPoint.longitude
                    val acc = loc?.accuracyMeters?.toDouble() ?: 0.0
                    pendingPinDraft = Triple(lat, lng, acc)
                },
                onToggleAutoGeotag = onToggleAutoGeotag,
                onOpenExternalGoogleMaps = onOpenExternalGoogleMaps,
            )

            // Kartu komunikasi aman lewat Backend Proxy (autentikasi Firebase Auth ID Token, tanpa API key di APK)
            AuthenticatedProxyCard(
                environmentBadge = uiState.environment.badgeText,
                projectEnvId = uiState.projectEnvId,
                proxyBaseUrl = uiState.proxyBaseUrl,
                resolvedAddress = uiState.resolvedProxyAddress,
                isResolving = uiState.isResolvingAddress,
                onProxyBaseUrlChange = onProxyBaseUrlChange,
                onSaveProxyBaseUrl = onSaveProxyBaseUrl,
                onResolveAddress = {
                    onResolveProxyAddress(focusPoint.latitude, focusPoint.longitude)
                },
            )

            uiState.errorMessage?.let { err ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = StrippedCoralContainer,
                    border = BorderStroke(1.dp, StrippedCoral.copy(alpha = 0.5f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("map_error_banner"),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = StrippedCoral,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            uiState.statusMessage?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, OpticalCyan.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("map_status_banner"),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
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
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            SavedMapPinsSection(
                pins = uiState.pins,
                selectedPinId = uiState.selectedPin?.id,
                onSelectPin = onSelectPin,
                onNavigatePin = { pin ->
                    onOpenExternalGoogleMaps(pin.latitude, pin.longitude, pin.title)
                },
                onDeletePin = onDeletePin,
            )

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun LocationPermissionBannerCard(
    onGrantLocation: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, FallbackAmber.copy(alpha = 0.55f)),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("map_location_permission_card"),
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
                    imageVector = Icons.Filled.GpsFixed,
                    contentDescription = null,
                    tint = FallbackAmber,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    text = "Izin Lokasi Foreground Diperlukan",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Text(
                text = "Aktifkan akses lokasi saat aplikasi digunakan untuk menampilkan posisi GPS pada peta taktis dan menyematkan koordinat otomatis pada foto kamera.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = onGrantLocation,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("grant_location_permission_button"),
                ) {
                    Text(text = stringResource(R.string.map_grant_location_cta))
                }
                OutlinedButton(
                    onClick = onOpenSettings,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("map_open_settings_button"),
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

@Composable
private fun ZeroKeyMapViewportCard(
    uiState: MapScreenUiState,
    focusPoint: GeoPoint,
    zoomScale: Float,
    onZoomIn: () -> Unit,
    onZoomOut: () -> Unit,
    onCanvasTapped: (GeoPoint) -> Unit,
    onOpenExternalGoogleMaps: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF070B12)),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("google_map_viewport_card"),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .background(Color(0xFF070B12)),
            ) {
                TacticalCoordinateRadarCanvas(
                    currentLocation = uiState.currentLocation,
                    pins = uiState.pins,
                    selectedPinId = uiState.selectedPin?.id,
                    focusPoint = focusPoint,
                    radarStyle = uiState.radarStyle,
                    zoomScale = zoomScale,
                    onCanvasTapped = onCanvasTapped,
                )

                // Badge Zero-Secret di kiri atas
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0xCC0B0E14),
                    border = BorderStroke(1.dp, VerifiedEmerald),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp),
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
                                .background(VerifiedEmerald),
                        )
                        Text(
                            text = "ZERO-KEY GPS RADAR · ${String.format(Locale.US, "%.1fx", zoomScale)}",
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                        )
                    }
                }

                // Kontrol Zoom In / Zoom Out (target sentuh 48dp penuh)
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Color(0xCC0B0E14),
                        border = BorderStroke(1.dp, OpticalCyan.copy(alpha = 0.5f)),
                    ) {
                        IconButton(
                            onClick = onZoomIn,
                            modifier = Modifier.testTag("map_zoom_in_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = "Perbesar radar peta",
                                tint = Color.White,
                            )
                        }
                    }
                    Surface(
                        shape = CircleShape,
                        color = Color(0xCC0B0E14),
                        border = BorderStroke(1.dp, OpticalCyan.copy(alpha = 0.5f)),
                    ) {
                        IconButton(
                            onClick = onZoomOut,
                            modifier = Modifier.testTag("map_zoom_out_button"),
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Remove,
                                contentDescription = "Perkecil radar peta",
                                tint = Color.White,
                            )
                        }
                    }
                }

                // Koordinat fokus saat ini di kiri bawah
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color(0xCC0B0E14),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(12.dp),
                ) {
                    Text(
                        text = String.format(
                            Locale.US,
                            "%.5f, %.5f · Ketuk peta untuk pin",
                            focusPoint.latitude,
                            focusPoint.longitude,
                        ),
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = OpticalCyan,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(VerifiedEmeraldContainer.copy(alpha = 0.45f))
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.VerifiedUser,
                    contentDescription = null,
                    tint = VerifiedEmerald,
                    modifier = Modifier.size(20.dp),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.map_key_notice_title),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.map_key_notice_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = onOpenExternalGoogleMaps,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("map_fallback_open_external_button"),
                ) {
                    Text("Buka")
                }
            }
        }
    }
}

@Composable
private fun TacticalCoordinateRadarCanvas(
    currentLocation: DeviceLocationFix?,
    pins: List<MapInspectionPin>,
    selectedPinId: String?,
    focusPoint: GeoPoint,
    radarStyle: RadarOverlayStyle,
    zoomScale: Float,
    onCanvasTapped: (GeoPoint) -> Unit,
) {
    val bgBrush = when (radarStyle) {
        RadarOverlayStyle.TACTICAL -> Brush.radialGradient(
            colors = listOf(Color(0xFF0E1B2A), Color(0xFF060910)),
        )
        RadarOverlayStyle.GRID -> Brush.verticalGradient(
            colors = listOf(Color(0xFF0B1420), Color(0xFF091018)),
        )
        RadarOverlayStyle.HIGH_CONTRAST -> Brush.radialGradient(
            colors = listOf(Color(0xFF101820), Color(0xFF020408)),
        )
    }

    val pixelsPerDegree = 2200.0 * zoomScale

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(bgBrush)
            .pointerInput(focusPoint, zoomScale) {
                detectTapGestures { tapOffset ->
                    val centerX = size.width / 2f
                    val centerY = size.height / 2f
                    val deltaLng = (tapOffset.x - centerX) / pixelsPerDegree
                    val deltaLat = -(tapOffset.y - centerY) / pixelsPerDegree
                    val targetLat = (focusPoint.latitude + deltaLat).coerceIn(-85.0, 85.0)
                    val targetLng = (focusPoint.longitude + deltaLng).coerceIn(-180.0, 180.0)
                    onCanvasTapped(GeoPoint(targetLat, targetLng))
                }
            }
            .testTag("tactical_gps_radar_canvas"),
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val maxRadius = minOf(size.width, size.height) * 0.42f
            val gridAlpha = when (radarStyle) {
                RadarOverlayStyle.TACTICAL -> 0.14f
                RadarOverlayStyle.GRID -> 0.26f
                RadarOverlayStyle.HIGH_CONTRAST -> 0.34f
            }
            val gridColor = OpticalCyan.copy(alpha = gridAlpha)

            val cols = if (radarStyle == RadarOverlayStyle.GRID) 8 else 6
            val rows = if (radarStyle == RadarOverlayStyle.GRID) 6 else 4
            for (i in 1 until cols) {
                val x = size.width * i / cols
                drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
            }
            for (j in 1 until rows) {
                val y = size.height * j / rows
                drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            }

            if (radarStyle != RadarOverlayStyle.GRID) {
                listOf(0.33f, 0.66f, 1.0f).forEach { ratio ->
                    drawCircle(
                        color = OpticalCyan.copy(alpha = if (radarStyle == RadarOverlayStyle.HIGH_CONTRAST) 0.4f else 0.22f),
                        radius = maxRadius * ratio,
                        center = center,
                        style = Stroke(width = 1.5f),
                    )
                }
            }

            // Crosshair tengah
            drawLine(
                color = OpticalCyan.copy(alpha = 0.28f),
                start = Offset(center.x - 16f, center.y),
                end = Offset(center.x + 16f, center.y),
                strokeWidth = 1.5f,
            )
            drawLine(
                color = OpticalCyan.copy(alpha = 0.28f),
                start = Offset(center.x, center.y - 16f),
                end = Offset(center.x, center.y + 16f),
                strokeWidth = 1.5f,
            )

            // Plot pin tersimpan relatif terhadap titik fokus dan skala zoom
            pins.forEach { pin ->
                val dx = ((pin.longitude - focusPoint.longitude) * pixelsPerDegree).toFloat()
                    .coerceIn(-size.width * 0.46f, size.width * 0.46f)
                val dy = (-(pin.latitude - focusPoint.latitude) * pixelsPerDegree).toFloat()
                    .coerceIn(-size.height * 0.44f, size.height * 0.44f)
                val point = Offset(center.x + dx, center.y + dy)
                val isSelected = pin.id == selectedPinId
                val color = if (pin.parsedSource == MapPinSource.CAMERA_GEOTAG) VerifiedEmerald else FallbackAmber

                drawCircle(
                    color = color.copy(alpha = 0.28f),
                    radius = if (isSelected) 22f else 14f,
                    center = point,
                )
                drawCircle(
                    color = color,
                    radius = if (isSelected) 9f else 6f,
                    center = point,
                )
            }

            // Titik GPS perangkat saat ini di tengah
            val gpsColor = if (currentLocation != null) OpticalCyan else FallbackAmber
            drawCircle(color = gpsColor.copy(alpha = 0.25f), radius = 24f, center = center)
            drawCircle(color = gpsColor, radius = 8f, center = center)
        }
    }
}

@Composable
private fun RadarStyleSelectorRow(
    selected: RadarOverlayStyle,
    onSelect: (RadarOverlayStyle) -> Unit,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(RadarOverlayStyle.entries, key = { it.name }) { style ->
            val active = style == selected
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                border = BorderStroke(
                    1.dp,
                    if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                ),
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onSelect(style) }
                    .testTag("radar_style_${style.name.lowercase()}"),
            ) {
                Text(
                    text = style.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (active) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }
    }
}

@Composable
private fun GpsTelemetryAndActionsCard(
    uiState: MapScreenUiState,
    focusPoint: GeoPoint,
    focusLabel: String,
    onLocateMe: () -> Unit,
    onDropCurrentPin: () -> Unit,
    onToggleAutoGeotag: (Boolean) -> Unit,
    onOpenExternalGoogleMaps: (Double, Double, String) -> Unit,
) {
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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Geotag Otomatis Foto Kamera",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = uiState.currentLocation?.let {
                            "GPS: ${it.formattedCoordinates} (±${it.accuracyMeters.toInt()}m · ${it.provider})"
                        } ?: "Ketuk Lokasi Saya untuk mengambil titik GPS terkini.",
                        fontFamily = JetBrainsMonoFontFamily,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (uiState.currentLocation != null) VerifiedEmerald else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = uiState.autoGeotagCameraEnabled,
                    onCheckedChange = onToggleAutoGeotag,
                    modifier = Modifier.testTag("auto_geotag_camera_switch"),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onLocateMe,
                    enabled = !uiState.isLocating,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("locate_me_button"),
                ) {
                    if (uiState.isLocating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.MyLocation,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.map_my_location_cta),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Button(
                    onClick = onDropCurrentPin,
                    enabled = !uiState.isSavingPin,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("save_current_pin_button"),
                ) {
                    Icon(
                        imageVector = Icons.Filled.AddLocationAlt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.map_save_current_pin_cta),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            OutlinedButton(
                onClick = {
                    onOpenExternalGoogleMaps(focusPoint.latitude, focusPoint.longitude, focusLabel)
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("open_google_maps_app_button"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Navigation,
                    contentDescription = null,
                    tint = OpticalCyan,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(text = stringResource(R.string.map_open_google_maps_cta))
            }
        }
    }
}

@Composable
private fun AuthenticatedProxyCard(
    environmentBadge: String,
    projectEnvId: String,
    proxyBaseUrl: String,
    resolvedAddress: String?,
    isResolving: Boolean,
    onProxyBaseUrlChange: (String) -> Unit,
    onSaveProxyBaseUrl: () -> Unit,
    onResolveAddress: () -> Unit,
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("authenticated_proxy_card"),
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
                ) {
                    Icon(
                        imageVector = Icons.Filled.CloudDone,
                        contentDescription = null,
                        tint = OpticalCyan,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Backend Proxy Terautentikasi",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
                Text(
                    text = environmentBadge,
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = OpticalCyan,
                )
            }
            Text(
                text = "Lingkungan $projectEnvId: kirim koordinat ke backend HTTPS Anda menggunakan header Authorization: Bearer <Token Sesi Sementara> & X-Session-Id (tanpa login Gmail / API key di APK).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = proxyBaseUrl,
                onValueChange = onProxyBaseUrlChange,
                singleLine = true,
                label = { Text("URL Backend Proxy HTTPS") },
                placeholder = { Text("https://api.domain-anda.com") },
                supportingText = {
                    if (proxyBaseUrl.isBlank()) {
                        Text("Belum dikonfigurasi di build/pengaturan. Isi URL HTTPS backend untuk fitur reverse-geocode.")
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("proxy_base_url_input"),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = onSaveProxyBaseUrl,
                    enabled = !isResolving,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("save_proxy_base_url_button"),
                ) {
                    Text("Simpan URL")
                }

                OutlinedButton(
                    onClick = onResolveAddress,
                    enabled = !isResolving && proxyBaseUrl.isNotBlank(),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("resolve_proxy_address_button"),
                ) {
                    if (isResolving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text("Ambil Alamat via Proxy", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            if (!resolvedAddress.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = VerifiedEmeraldContainer.copy(alpha = 0.4f),
                    border = BorderStroke(1.dp, VerifiedEmerald.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = resolvedAddress,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SavedMapPinsSection(
    pins: List<MapInspectionPin>,
    selectedPinId: String?,
    onSelectPin: (MapInspectionPin) -> Unit,
    onNavigatePin: (MapInspectionPin) -> Unit,
    onDeletePin: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.map_saved_pins_title),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = "${pins.size} titik",
                fontFamily = JetBrainsMonoFontFamily,
                style = MaterialTheme.typography.labelSmall,
                color = OpticalCyan,
            )
        }

        if (pins.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = stringResource(R.string.map_empty_pins_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                pins.forEach { pin ->
                    val isSelected = pin.id == selectedPinId
                    val accent = when (pin.parsedSource) {
                        MapPinSource.CAMERA_GEOTAG -> VerifiedEmerald
                        MapPinSource.REMOTE_INSPECTION -> OpticalCyan
                        MapPinSource.MANUAL_PIN -> FallbackAmber
                    }

                    Card(
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (isSelected) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                        ),
                        border = BorderStroke(
                            if (isSelected) 1.5.dp else 1.dp,
                            if (isSelected) OpticalCyan else MaterialTheme.colorScheme.outlineVariant,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onSelectPin(pin) }
                            .testTag("map_pin_card_${pin.id}"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center,
                            ) {
                                if (!pin.captureUri.isNullOrBlank()) {
                                    AsyncImage(
                                        model = Uri.parse(pin.captureUri),
                                        contentDescription = pin.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (pin.parsedSource == MapPinSource.CAMERA_GEOTAG) {
                                            Icons.Filled.CameraAlt
                                        } else {
                                            Icons.Filled.LocationOn
                                        },
                                        contentDescription = null,
                                        tint = accent,
                                        modifier = Modifier.size(24.dp),
                                    )
                                }
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = pin.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${pin.parsedSource.badge} · ${pin.formattedCoordinates}",
                                    fontFamily = JetBrainsMonoFontFamily,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accent,
                                )
                                if (pin.note.isNotBlank()) {
                                    Text(
                                        text = pin.note,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }

                            IconButton(
                                onClick = { onNavigatePin(pin) },
                                modifier = Modifier.testTag("navigate_pin_${pin.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Navigation,
                                    contentDescription = "Buka titik ini di Google Maps",
                                    tint = OpticalCyan,
                                )
                            }

                            IconButton(
                                onClick = { onDeletePin(pin.id) },
                                modifier = Modifier.testTag("delete_pin_${pin.id}"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.DeleteOutline,
                                    contentDescription = "Hapus titik lokasi",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AddMapPinDialog(
    latitude: Double,
    longitude: Double,
    isSaving: Boolean,
    onConfirm: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tandai Titik di Peta") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = String.format(Locale.US, "Koordinat: %.5f, %.5f", latitude, longitude),
                    fontFamily = JetBrainsMonoFontFamily,
                    style = MaterialTheme.typography.labelSmall,
                    color = OpticalCyan,
                )
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(120) },
                    singleLine = true,
                    label = { Text("Nama Lokasi / Titik Inspeksi") },
                    placeholder = { Text("Misal: Panel Listrik Gedung B") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pin_title_input"),
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(300) },
                    maxLines = 3,
                    label = { Text("Catatan (Opsional)") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("pin_note_input"),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(title.ifBlank { "Titik Inspeksi" }, note) },
                enabled = !isSaving,
                modifier = Modifier.testTag("confirm_save_pin_button"),
            ) {
                Text("Simpan ke Peta")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        },
    )
}
