package com.example.maps

import android.net.Uri
import android.util.Log
import com.example.config.AppEnvironmentConfig
import com.example.config.AppEnvironmentValidator
import com.example.config.RuntimeEnvironment
import com.example.universalcameraextensions.remote.EphemeralSessionCredentials
import com.example.universalcameraextensions.remote.EphemeralSessionManager
import com.example.universalcameraextensions.remote.RemoteStreamSessionBus
import java.io.IOException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Klien HTTPS untuk berkomunikasi dengan backend/proxy server tanpa menanamkan
 * API key pihak ketiga (seperti Google Maps Geocoding/Places API key) di dalam APK
 * dan tanpa mewajibkan login akun Google/Gmail.
 *
 * Alur aman:
 * 1. Endpoint divalidasi oleh [AppEnvironmentValidator] sesuai lingkungan aktif (debug/staging vs release/production).
 * 2. Klien Android memakai kredensial sesi sementara in-memory ([EphemeralSessionCredentials])
 *    dari sesi inspeksi aktif atau sesi ruang kerja acak per peluncuran.
 * 3. Klien mengirim request HTTPS + header `Authorization: Bearer <ephemeral-session-token>`,
 *    `X-Auth-Mode: ephemeral_session`, `X-Session-Id`, dan `X-App-Environment`.
 */
class AuthenticatedBackendProxyClient(
    private val httpClient: OkHttpClient = defaultSecureClient(),
    private val environment: RuntimeEnvironment = AppEnvironmentConfig.currentBuildEnvironment,
    private val projectEnvId: String = AppEnvironmentConfig.currentBuildProjectEnvId,
    private val sessionProvider: suspend () -> EphemeralSessionCredentials? = {
        RemoteStreamSessionBus.currentEphemeralCredentials()
    },
) {

    /**
     * Meminta informasi alamat / label lokasi dari backend proxy menggunakan token sesi sementara.
     * Contoh endpoint server yang diharapkan: `GET <proxyBaseUrl>/v1/geocode?lat=-6.2088&lng=106.8456`
     */
    suspend fun reverseGeocodeViaProxy(
        proxyBaseUrl: String,
        latitude: Double,
        longitude: Double,
    ): Result<String> {
        val validatedBase = validateProxyEndpoint(proxyBaseUrl, environment).getOrElse { return Result.failure(it) }
        if (!latitude.isFinite() || !longitude.isFinite() || latitude !in -90.0..90.0 || longitude !in -180.0..180.0) {
            return Result.failure(IllegalArgumentException("Koordinat GPS tidak valid."))
        }

        val rawSession = try {
            sessionProvider()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Throwable) {
            Log.w(TAG, "Gagal mengambil kredensial sesi sementara: ${e.javaClass.simpleName}")
            null
        }

        if (rawSession == null) {
            return Result.failure(
                IllegalStateException("Token sesi sementara belum tersedia. Buat kode sesi acak di tab Remote terlebih dahulu."),
            )
        }

        val validatedSession = EphemeralSessionManager.validateCredentials(
            sessionId = rawSession.sessionId,
            sessionToken = rawSession.sessionToken,
        ).getOrElse { err ->
            return Result.failure(IllegalStateException(err.message ?: "Kredensial sesi sementara tidak valid."))
        }

        val requestUrl = Uri.parse(validatedBase)
            .buildUpon()
            .appendPath("v1")
            .appendPath("geocode")
            .appendQueryParameter("lat", String.format(Locale.US, "%.6f", latitude))
            .appendQueryParameter("lng", String.format(Locale.US, "%.6f", longitude))
            .build()
            .toString()

        return withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder()
                    .url(requestUrl)
                    .get()
                    .header("Authorization", "Bearer ${validatedSession.sessionToken}")
                    .header("X-Auth-Mode", EphemeralSessionCredentials.AUTH_MODE_EPHEMERAL)
                    .header("X-Session-Id", validatedSession.sessionId)
                    .header("X-App-Environment", environment.wireName)
                    .header("X-Project-Env-Id", projectEnvId)
                    .header("Accept", "application/json")
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    val bodyText = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        return@withContext Result.failure(
                            IOException("Backend proxy menolak request (HTTP ${response.code}). Pastikan server menerima token sesi sementara & lingkungan ${environment.wireName}."),
                        )
                    }
                    val parsedAddress = parseAddressFromJson(bodyText)
                        ?: return@withContext Result.failure(
                            IOException("Respons backend proxy tidak memuat field formattedAddress/address."),
                        )
                    Result.success(parsedAddress)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Throwable) {
                Log.w(TAG, "Panggilan backend proxy gagal secara aman: ${e.javaClass.simpleName}")
                Result.failure(
                    IOException("Tidak dapat terhubung ke backend proxy: ${e.localizedMessage ?: e.javaClass.simpleName}", e),
                )
            }
        }
    }

    companion object {
        private const val TAG = "AuthBackendProxy"

        fun defaultSecureClient(): OkHttpClient = OkHttpClient.Builder()
            .connectionSpecs(listOf(ConnectionSpec.MODERN_TLS))
            .connectTimeout(6, TimeUnit.SECONDS)
            .readTimeout(6, TimeUnit.SECONDS)
            .writeTimeout(6, TimeUnit.SECONDS)
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

        /**
         * Memvalidasi endpoint backend proxy agar wajib HTTPS, domain publik, dan sesuai lingkungan aktif.
         */
        fun validateProxyEndpoint(
            rawUrl: String,
            environment: RuntimeEnvironment = AppEnvironmentConfig.currentBuildEnvironment,
        ): Result<String> = AppEnvironmentValidator.validateHttpsServiceUrl(
            rawUrl = rawUrl,
            fieldLabel = "Backend Proxy",
            environment = environment,
        )

        internal fun parseAddressFromJson(rawBody: String): String? {
            if (rawBody.isBlank()) return null
            return try {
                val json = JSONObject(rawBody)
                listOf("formattedAddress", "formatted_address", "address", "label")
                    .firstNotNullOfOrNull { key ->
                        json.optString(key, "").trim().takeIf { it.isNotEmpty() }
                    }
            } catch (_: Throwable) {
                null
            }
        }
    }
}
