package com.example.maps

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.auth.mapFriendlyFirestoreError
import com.example.config.AppEnvironmentConfig
import com.example.config.RuntimeEnvironment
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MapScreenUiState(
    val environment: RuntimeEnvironment = AppEnvironmentConfig.currentBuildEnvironment,
    val projectEnvId: String = AppEnvironmentConfig.currentBuildProjectEnvId,
    val locationPermissionGranted: Boolean = false,
    val isLocating: Boolean = false,
    val isSavingPin: Boolean = false,
    val isResolvingAddress: Boolean = false,
    val currentLocation: DeviceLocationFix? = null,
    val pins: List<MapInspectionPin> = emptyList(),
    val selectedPin: MapInspectionPin? = null,
    val radarStyle: RadarOverlayStyle = RadarOverlayStyle.TACTICAL,
    val autoGeotagCameraEnabled: Boolean = true,
    val proxyBaseUrl: String = AppEnvironmentConfig.currentBuildDefaultBackendUrl,
    val resolvedProxyAddress: String? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

/**
 * ViewModel reaktif per-UID untuk peta GPS zero-key, penyimpanan pin inspeksi di Cloud Firestore,
 * geotag otomatis setiap foto kamera lokal, dan panggilan backend proxy terautentikasi Firebase Auth.
 */
class MapPinsViewModel(
    private val repository: MapPinsRepository,
    private val scopedUserId: String,
    private val locationTracker: LocationTracker = LocationTracker(),
    private val proxyClient: AuthenticatedBackendProxyClient = AuthenticatedBackendProxyClient(),
) : ViewModel() {

    private val _uiState = MutableStateFlow(MapScreenUiState())
    val uiState: StateFlow<MapScreenUiState> = _uiState.asStateFlow()

    init {
        repository.observeUserPins(scopedUserId)
            .onEach { pinList ->
                _uiState.update { state ->
                    val refreshedSelection = state.selectedPin?.let { selected ->
                        pinList.firstOrNull { it.id == selected.id }
                    }
                    state.copy(
                        pins = pinList,
                        selectedPin = refreshedSelection,
                    )
                }
            }
            .catch { throwable ->
                val unwrapped = throwable.cause ?: throwable
                _uiState.update {
                    it.copy(errorMessage = mapFriendlyFirestoreError(unwrapped))
                }
            }
            .launchIn(viewModelScope)
    }

    fun refreshLocationPermission(context: Context) {
        val granted = locationTracker.hasLocationPermission(context)
        _uiState.update { it.copy(locationPermissionGranted = granted) }
        if (granted && _uiState.value.currentLocation == null) {
            locateMe(context)
        }
    }

    fun onLocationPermissionResult(context: Context, grantMap: Map<String, Boolean>) {
        val granted = grantMap.values.any { it } || locationTracker.hasLocationPermission(context)
        _uiState.update {
            it.copy(
                locationPermissionGranted = granted,
                errorMessage = if (granted) null else "Izin lokasi ditolak. Aktifkan izin lokasi untuk melacak GPS & geotag otomatis.",
            )
        }
        if (granted) {
            locateMe(context)
        }
    }

    fun locateMe(context: Context) {
        if (_uiState.value.isLocating) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLocating = true, errorMessage = null) }
            val result = locationTracker.fetchCurrentLocationSafely(context)
            result.onSuccess { fix ->
                _uiState.update {
                    it.copy(
                        isLocating = false,
                        currentLocation = fix,
                        statusMessage = "GPS terdeteksi (${fix.formattedCoordinates}, ±${fix.accuracyMeters.toInt()}m).",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isLocating = false,
                        errorMessage = err.message ?: "Gagal mendeteksi lokasi perangkat.",
                    )
                }
            }
        }
    }

    fun setRadarStyle(style: RadarOverlayStyle) {
        _uiState.update { it.copy(radarStyle = style) }
    }

    fun loadEnvironmentConfig(context: Context) {
        val resolved = AppEnvironmentConfig.load(context)
        _uiState.update {
            it.copy(
                environment = resolved.environment,
                projectEnvId = resolved.projectEnvId,
                proxyBaseUrl = resolved.backendProxyUrl,
            )
        }
    }

    fun updateProxyBaseUrl(url: String) {
        _uiState.update { it.copy(proxyBaseUrl = url.take(240), errorMessage = null) }
    }

    fun saveProxyBaseUrlSetting(context: Context) {
        val currentUrl = _uiState.value.proxyBaseUrl
        AppEnvironmentConfig.saveBackendProxyOverride(context, currentUrl)
            .onSuccess { updated ->
                _uiState.update {
                    it.copy(
                        proxyBaseUrl = updated.backendProxyUrl,
                        errorMessage = null,
                        statusMessage = if (updated.backendProxyUrl.isBlank()) {
                            "Pengaturan Backend Proxy dikembalikan ke default lingkungan ${updated.environment.badgeText}."
                        } else {
                            "URL Backend Proxy tersimpan untuk lingkungan ${updated.environment.badgeText}."
                        },
                    )
                }
            }
            .onFailure { err ->
                _uiState.update {
                    it.copy(errorMessage = err.message ?: "URL Backend Proxy tidak valid.")
                }
            }
    }

    fun resolveAddressViaBackendProxy(latitude: Double, longitude: Double) {
        val baseUrl = _uiState.value.proxyBaseUrl.trim()
        if (_uiState.value.isResolvingAddress) return
        viewModelScope.launch {
            _uiState.update { it.copy(isResolvingAddress = true, errorMessage = null) }
            val result = proxyClient.reverseGeocodeViaProxy(
                proxyBaseUrl = baseUrl,
                latitude = latitude,
                longitude = longitude,
            )
            result.onSuccess { address ->
                _uiState.update {
                    it.copy(
                        isResolvingAddress = false,
                        resolvedProxyAddress = address,
                        statusMessage = "Alamat berhasil diverifikasi lewat backend proxy (Firebase ID Token).",
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isResolvingAddress = false,
                        errorMessage = err.message ?: "Gagal menghubungi backend proxy.",
                    )
                }
            }
        }
    }

    fun setAutoGeotagCamera(enabled: Boolean) {
        _uiState.update {
            it.copy(
                autoGeotagCameraEnabled = enabled,
                statusMessage = if (enabled) {
                    "Geotag Google Maps otomatis saat foto diambil AKTIF."
                } else {
                    "Geotag Google Maps otomatis dijeda."
                },
            )
        }
    }

    fun selectPin(pin: MapInspectionPin?) {
        _uiState.update { it.copy(selectedPin = pin) }
    }

    fun savePinAtCoordinates(
        title: String,
        note: String,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Double = 0.0,
        source: MapPinSource = MapPinSource.MANUAL_PIN,
        captureUri: String? = null,
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingPin = true, errorMessage = null) }
            try {
                repository.createPin(
                    uid = scopedUserId,
                    title = title,
                    note = note,
                    latitude = latitude,
                    longitude = longitude,
                    accuracyMeters = accuracyMeters,
                    source = source,
                    captureUri = captureUri,
                )
                _uiState.update {
                    it.copy(
                        isSavingPin = false,
                        statusMessage = "Titik '$title' tersimpan ke Cloud Firestore & peta.",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                val unwrapped = e.cause ?: e
                _uiState.update {
                    it.copy(
                        isSavingPin = false,
                        errorMessage = mapFriendlyFirestoreError(unwrapped),
                    )
                }
            }
        }
    }

    /**
     * Dipanggil otomatis ketika kamera lokal/CameraX menyimpan foto baru.
     * Bila izin lokasi aktif dan fitur auto-geotag menyala, langsung mencatat koordinat GPS ke peta & Firestore.
     */
    fun autoGeotagCameraCapture(
        context: Context,
        displayName: String,
        captureUri: String?,
        sourceDescription: String,
    ) {
        if (!_uiState.value.autoGeotagCameraEnabled) return
        if (!locationTracker.hasLocationPermission(context)) return

        viewModelScope.launch {
            try {
                val fix = _uiState.value.currentLocation
                    ?: locationTracker.fetchCurrentLocationSafely(context).getOrNull()
                    ?: return@launch

                _uiState.update { it.copy(currentLocation = fix) }
                repository.createPin(
                    uid = scopedUserId,
                    title = displayName.substringBeforeLast('.').ifBlank { "Foto Kamera" },
                    note = sourceDescription,
                    latitude = fix.latitude,
                    longitude = fix.longitude,
                    accuracyMeters = fix.accuracyMeters.toDouble(),
                    source = MapPinSource.CAMERA_GEOTAG,
                    captureUri = captureUri,
                )
                _uiState.update {
                    it.copy(statusMessage = "Foto '$displayName' otomatis ditandai di Google Maps (${fix.formattedCoordinates}).")
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Throwable) {
                Log.w(TAG, "Auto-geotag dilewati secara aman: ${e.javaClass.simpleName}")
            }
        }
    }

    fun deletePin(pinId: String) {
        viewModelScope.launch {
            try {
                repository.deletePin(scopedUserId, pinId)
                _uiState.update { state ->
                    state.copy(
                        selectedPin = if (state.selectedPin?.id == pinId) null else state.selectedPin,
                        statusMessage = "Titik lokasi dihapus.",
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                val unwrapped = e.cause ?: e
                _uiState.update {
                    it.copy(errorMessage = mapFriendlyFirestoreError(unwrapped))
                }
            }
        }
    }

    fun clearBannerMessages() {
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
    }

    companion object {
        private const val TAG = "MapPinsViewModel"
    }
}
