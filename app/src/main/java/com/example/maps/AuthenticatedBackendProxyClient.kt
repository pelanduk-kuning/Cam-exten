package com.example.maps

import android.net.Uri
import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import java.io.IOException
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.ConnectionSpec
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/**
 * Klien HTTPS untuk berkomunikasi dengan backend/proxy server tanpa menanamkan
 * API key pihak ketiga (seperti Google Maps Geocoding/Places API key) di dalam APK.
 *
 * Alur aman:
 * 1. Klien Android memperoleh Firebase Auth ID Token jangka pendek di RAM untuk pengguna yang login.
 * 2. Klien mengirim request HTTPS + header `Authorization: Bearer <firebase-id-token>` ke backend proxy.
 * 3. Server backend memverifikasi ID Token lewat Firebase Admin SDK, lalu memanggil layanan eksternal
 *    menggunakan API key yang tersimpan aman di environment server (tidak pernah menyentuh APK).
 */
class AuthenticatedBackendProxyClient(
    private val httpClient: OkHttpClient = defaultSecureClient(),
    private val idTokenProvider: suspend () -> String? = {
        Firebase.auth.currentUser?.getIdToken(false)?.await()?.token
    },
) {

    /**
     * Meminta informasi alamat / label lokasi dari backend proxy terautentikasi.
     * Contoh endpoint server yang diharapkan: `GET <proxyBaseUrl>/v1/geocode?lat=-6.2088&lng=106.8456`
     */
    suspend fun reverseGeocodeViaProxy(
        proxyBaseUrl: String,
        latitude: Double,
        longitude: Double,
    ): Result<String> {
        val validatedBase = validateProxyEndpoint(proxyBaseUrl).getOrElse { return Result.failure(it) }
        if (!latitude.isFinite() || !longitude.isFinite() || latitude !in -90.0..90.0 || longitude !in -180.0..180.0) {
            return Result.failure(IllegalArgumentException("Koordinat GPS tidak valid."))
        }

        val firebaseIdToken = try {
            idTokenProvider()?.trim()
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Throwable) {
            Log.w(TAG, "Gagal mengambil Firebase ID Token: ${e.javaClass.simpleName}")
            null
        }

        if (firebaseIdToken.isNullOrBlank()) {
            return Result.failure(
                IllegalStateException("Sesi Firebase Auth tidak tersedia. Silakan masuk ulang dengan akun Google."),
            )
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
                    .header("Authorization", "Bearer $firebaseIdToken")
                    .header("Accept", "application/json")
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    val bodyText = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        return@withContext Result.failure(
                            IOException("Backend proxy menolak request (HTTP ${response.code}). Pastikan server memverifikasi Firebase ID Token."),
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
         * Memvalidasi endpoint backend proxy agar wajib HTTPS dan tidak mengarah ke host internal/loopback.
         */
        fun validateProxyEndpoint(rawUrl: String): Result<String> {
            val trimmed = rawUrl.trim().trimEnd('/')
            if (trimmed.isBlank()) {
                return Result.failure(IllegalArgumentException("URL backend proxy belum diisi."))
            }
            if (trimmed.any { it.isWhitespace() || it.code < 0x20 }) {
                return Result.failure(IllegalArgumentException("URL backend proxy mengandung karakter tidak valid."))
            }
            val uri = try {
                URI(trimmed)
            } catch (_: Throwable) {
                return Result.failure(IllegalArgumentException("Format URL backend proxy tidak valid."))
            }
            if (!"https".equals(uri.scheme, ignoreCase = true)) {
                return Result.failure(IllegalArgumentException("Backend proxy wajib menggunakan protokol HTTPS (TLS)."))
            }
            val host = uri.host?.lowercase(Locale.US)?.trim().orEmpty()
            if (host.isBlank() || isPrivateOrLocalHost(host)) {
                return Result.failure(IllegalArgumentException("Host backend proxy harus berupa domain publik HTTPS yang sah."))
            }
            if (!uri.userInfo.isNullOrBlank()) {
                return Result.failure(IllegalArgumentException("URL backend proxy tidak boleh menyertakan kredensial userinfo."))
            }
            return Result.success(trimmed)
        }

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

        private fun isPrivateOrLocalHost(host: String): Boolean {
            if (host == "localhost" || host == "::1" || host == "[::1]" || host == "0.0.0.0") return true
            if (host.endsWith(".local") || host.endsWith(".internal") || host.endsWith(".localhost")) return true

            val ipv4Parts = host.split('.')
            if (ipv4Parts.size == 4 && ipv4Parts.all { it.toIntOrNull() in 0..255 }) {
                val a = ipv4Parts[0].toInt()
                val b = ipv4Parts[1].toInt()
                return when {
                    a == 127 -> true
                    a == 10 -> true
                    a == 0 -> true
                    a == 169 && b == 254 -> true
                    a == 192 && b == 168 -> true
                    a == 172 && b in 16..31 -> true
                    else -> false
                }
            }
            return false
        }
    }
}
