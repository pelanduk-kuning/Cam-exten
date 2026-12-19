package com.example.config

import android.content.Context
import com.example.BuildConfig
import java.net.URI
import java.util.Locale
import org.json.JSONObject

/**
 * Pemisahan lingkungan eksekusi aplikasi Android (Pengujian/Debug vs Rilis/Release)
 * yang ditentukan otomatis dari `BuildConfig.APP_ENVIRONMENT` saat build tanpa mengubah kode inti.
 */
enum class RuntimeEnvironment(
    val wireName: String,
    val displayLabel: String,
    val badgeText: String,
) {
    STAGING(
        wireName = "staging",
        displayLabel = "Pengujian (Debug / Staging)",
        badgeText = "DEBUG · STAGING",
    ),
    PRODUCTION(
        wireName = "production",
        displayLabel = "Rilis (Production)",
        badgeText = "RELEASE · PROD",
    );

    companion object {
        fun fromBuildValue(raw: String?): RuntimeEnvironment {
            val normalized = raw?.trim()?.lowercase(Locale.US).orEmpty()
            return if (normalized == "production" || normalized == "prod" || normalized == "release") {
                PRODUCTION
            } else {
                STAGING
            }
        }
    }
}

data class ValidatedWssEndpoint(
    val normalizedUrl: String,
    val host: String,
)

/**
 * Snapshot konfigurasi NON-RAHASIA yang aktif saat runtime.
 * Menggabungkan nilai default build (`BuildConfig`) dengan pengaturan lokal tervalidasi (jika ada).
 * Token autentikasi / secret TIDAK PERNAH disimpan di sini.
 */
data class ResolvedAppConfig(
    val environment: RuntimeEnvironment,
    val projectEnvId: String,
    val wssEndpointUrl: String,
    val backendProxyUrl: String,
    val webDashboardUrl: String,
    val isWssOverriddenLocally: Boolean = false,
    val isBackendOverriddenLocally: Boolean = false,
    val isWebDashboardOverriddenLocally: Boolean = false,
) {
    val isWssConfigured: Boolean
        get() = AppEnvironmentValidator.validateWssEndpoint(wssEndpointUrl, environment).isSuccess

    val isBackendConfigured: Boolean
        get() = AppEnvironmentValidator.validateHttpsServiceUrl(
            rawUrl = backendProxyUrl,
            fieldLabel = "Backend Proxy",
            environment = environment,
        ).isSuccess

    val isWebDashboardConfigured: Boolean
        get() = AppEnvironmentValidator.validateHttpsServiceUrl(
            rawUrl = webDashboardUrl,
            fieldLabel = "Dashboard Web",
            environment = environment,
        ).isSuccess
}

/**
 * Validator pusat untuk memastikan seluruh endpoint WebSocket (`wss://`), relay/backend (`https://`),
 * dan parameter identifikasi proyek aman, terenkripsi, serta sesuai dengan lingkungan aktif
 * (mencegah endpoint pengujian/staging bocor ke build rilis).
 */
object AppEnvironmentValidator {

    private val PROJECT_ENV_ID_REGEX = Regex("^[A-Za-z0-9_-]{3,48}$")
    private val STAGING_HOST_TOKENS = setOf("staging", "stage", "dev", "sandbox", "test", "qa", "uat")
    private val PLACEHOLDER_DOMAINS = setOf("example.com", "example.org", "example.net")

    fun validateProjectEnvId(rawId: String): Result<String> {
        val clean = rawId.trim()
        if (!PROJECT_ENV_ID_REGEX.matches(clean)) {
            return Result.failure(
                IllegalArgumentException("Project Env ID harus 3-48 karakter (huruf, angka, '-' atau '_')."),
            )
        }
        return Result.success(clean)
    }

    fun validateWssEndpoint(
        rawUrl: String,
        environment: RuntimeEnvironment = AppEnvironmentConfig.currentBuildEnvironment,
    ): Result<ValidatedWssEndpoint> {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) {
            return Result.failure(
                IllegalArgumentException(
                    "Endpoint WebSocket (wss://) belum dikonfigurasi untuk lingkungan ${environment.displayLabel}. Atur melalui variabel build atau Pengaturan Endpoint.",
                ),
            )
        }
        if (trimmed.any { it.isWhitespace() || it.code < 0x20 }) {
            return Result.failure(IllegalArgumentException("Endpoint WSS mengandung spasi atau karakter kontrol tidak valid."))
        }

        val uri = try {
            URI(trimmed)
        } catch (_: Throwable) {
            return Result.failure(IllegalArgumentException("Format URL endpoint WSS tidak valid."))
        }

        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
        if (scheme != "wss") {
            return Result.failure(
                IllegalArgumentException(
                    "Koneksi tidak terenkripsi ditolak ('$scheme'). Gunakan protokol terenkripsi wss://.",
                ),
            )
        }
        if (!uri.userInfo.isNullOrBlank()) {
            return Result.failure(
                IllegalArgumentException("Endpoint WSS tidak boleh menyertakan kredensial userinfo di URL."),
            )
        }

        val host = uri.host?.lowercase(Locale.US)?.trim().orEmpty()
        if (host.isBlank()) {
            return Result.failure(IllegalArgumentException("Host endpoint WSS tidak valid."))
        }
        if (isPrivateOrLocalHost(host)) {
            return Result.failure(
                IllegalArgumentException("Host endpoint WSS harus berupa domain publik TLS yang sah (bukan localhost/IP privat)."),
            )
        }

        if (environment == RuntimeEnvironment.PRODUCTION) {
            if (isStagingOrDevHost(host)) {
                return Result.failure(
                    SecurityException("Endpoint pengujian/staging ('$host') ditolak pada build Rilis (Production)."),
                )
            }
            if (isPlaceholderDomain(host)) {
                return Result.failure(
                    SecurityException("Domain contoh/placeholder ('$host') tidak diizinkan pada build Rilis (Production)."),
                )
            }
        }

        return Result.success(
            ValidatedWssEndpoint(
                normalizedUrl = trimmed,
                host = host,
            ),
        )
    }

    fun validateHttpsServiceUrl(
        rawUrl: String,
        fieldLabel: String = "Backend Proxy",
        environment: RuntimeEnvironment = AppEnvironmentConfig.currentBuildEnvironment,
    ): Result<String> {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isBlank()) {
            return Result.failure(
                IllegalArgumentException("URL $fieldLabel belum dikonfigurasi untuk lingkungan ${environment.displayLabel}."),
            )
        }
        if (trimmed.any { it.isWhitespace() || it.code < 0x20 }) {
            return Result.failure(IllegalArgumentException("URL $fieldLabel mengandung karakter tidak valid."))
        }

        val uri = try {
            URI(trimmed)
        } catch (_: Throwable) {
            return Result.failure(IllegalArgumentException("Format URL $fieldLabel tidak valid."))
        }

        if (!"https".equals(uri.scheme, ignoreCase = true)) {
            return Result.failure(
                IllegalArgumentException("$fieldLabel wajib menggunakan protokol terenkripsi HTTPS (TLS)."),
            )
        }
        if (!uri.userInfo.isNullOrBlank()) {
            return Result.failure(
                IllegalArgumentException("URL $fieldLabel tidak boleh menyertakan kredensial userinfo."),
            )
        }

        val host = uri.host?.lowercase(Locale.US)?.trim().orEmpty()
        if (host.isBlank() || isPrivateOrLocalHost(host)) {
            return Result.failure(
                IllegalArgumentException("Host $fieldLabel harus berupa domain publik HTTPS yang sah."),
            )
        }

        if (environment == RuntimeEnvironment.PRODUCTION) {
            if (isStagingOrDevHost(host)) {
                return Result.failure(
                    SecurityException("URL pengujian/staging ('$host') untuk $fieldLabel ditolak pada build Rilis (Production)."),
                )
            }
            if (isPlaceholderDomain(host)) {
                return Result.failure(
                    SecurityException("Domain contoh/placeholder ('$host') untuk $fieldLabel ditolak pada build Rilis."),
                )
            }
        }

        return Result.success(trimmed)
    }

    internal fun isStagingOrDevHost(host: String): Boolean {
        val tokens = host.lowercase(Locale.US)
            .split('.', '-')
            .filter { it.isNotBlank() }
        return tokens.any { it in STAGING_HOST_TOKENS }
    }

    internal fun isPlaceholderDomain(host: String): Boolean {
        val lower = host.lowercase(Locale.US)
        return PLACEHOLDER_DOMAINS.any { domain ->
            lower == domain || lower.endsWith(".$domain")
        }
    }

    internal fun isPrivateOrLocalHost(host: String): Boolean {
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

/**
 * Titik akses terpusat untuk membaca konfigurasi build (`BuildConfig`) dan mengelola
 * pengaturan endpoint per-lingkungan secara terisolasi (pengujian vs rilis) tanpa menyimpan secret.
 */
object AppEnvironmentConfig {

    private const val KEY_WSS_ENDPOINT = "wss_endpoint"
    private const val KEY_BACKEND_PROXY_URL = "backend_proxy_url"
    private const val KEY_WEB_DASHBOARD_URL = "web_dashboard_url"
    private const val KEY_PROJECT_ENV_ID = "project_env_id"

    val currentBuildEnvironment: RuntimeEnvironment
        get() = RuntimeEnvironment.fromBuildValue(BuildConfig.APP_ENVIRONMENT)

    val currentBuildProjectEnvId: String
        get() = BuildConfig.PROJECT_ENV_ID.trim().ifBlank {
            if (currentBuildEnvironment == RuntimeEnvironment.PRODUCTION) "camext-production" else "camext-staging"
        }

    val currentBuildDefaultWssEndpoint: String
        get() = BuildConfig.DEFAULT_WSS_ENDPOINT.trim()

    val currentBuildDefaultBackendUrl: String
        get() = BuildConfig.DEFAULT_BACKEND_PROXY_URL.trim()

    val currentBuildDefaultWebDashboardUrl: String
        get() = BuildConfig.DEFAULT_WEB_DASHBOARD_URL.trim()

    private fun prefsName(environment: RuntimeEnvironment): String =
        "camext_env_settings_${environment.wireName}"

    fun load(
        context: Context,
        environment: RuntimeEnvironment = currentBuildEnvironment,
    ): ResolvedAppConfig {
        val prefs = context.applicationContext.getSharedPreferences(prefsName(environment), Context.MODE_PRIVATE)
        val savedProjectId = prefs.getString(KEY_PROJECT_ENV_ID, null)?.trim().orEmpty()
        val savedWss = prefs.getString(KEY_WSS_ENDPOINT, null)?.trim().orEmpty()
        val savedBackend = prefs.getString(KEY_BACKEND_PROXY_URL, null)?.trim().orEmpty()
        val savedDashboard = prefs.getString(KEY_WEB_DASHBOARD_URL, null)?.trim().orEmpty()

        val resolvedProjectId = savedProjectId.ifBlank { currentBuildProjectEnvId }
        val resolvedWss = savedWss.ifBlank { currentBuildDefaultWssEndpoint }
        val resolvedBackend = savedBackend.ifBlank { currentBuildDefaultBackendUrl }
        val resolvedDashboard = savedDashboard.ifBlank { currentBuildDefaultWebDashboardUrl }

        return ResolvedAppConfig(
            environment = environment,
            projectEnvId = resolvedProjectId,
            wssEndpointUrl = resolvedWss,
            backendProxyUrl = resolvedBackend,
            webDashboardUrl = resolvedDashboard,
            isWssOverriddenLocally = savedWss.isNotBlank(),
            isBackendOverriddenLocally = savedBackend.isNotBlank(),
            isWebDashboardOverriddenLocally = savedDashboard.isNotBlank(),
        )
    }

    /**
     * Menyimpan pengaturan endpoint WSS (non-rahasia) untuk lingkungan aktif setelah lolos validasi.
     */
    fun saveWssEndpointOverride(
        context: Context,
        rawWssUrl: String,
        environment: RuntimeEnvironment = currentBuildEnvironment,
    ): Result<ResolvedAppConfig> {
        val clean = rawWssUrl.trim()
        if (clean.isNotEmpty()) {
            AppEnvironmentValidator.validateWssEndpoint(clean, environment).onFailure {
                return Result.failure(it)
            }
        }
        val prefs = context.applicationContext.getSharedPreferences(prefsName(environment), Context.MODE_PRIVATE)
        prefs.edit().apply {
            if (clean.isEmpty()) remove(KEY_WSS_ENDPOINT) else putString(KEY_WSS_ENDPOINT, clean)
        }.apply()
        return Result.success(load(context, environment))
    }

    /**
     * Menyimpan pengaturan endpoint Backend Proxy HTTPS (non-rahasia) untuk lingkungan aktif setelah validasi.
     */
    fun saveBackendProxyOverride(
        context: Context,
        rawBackendUrl: String,
        environment: RuntimeEnvironment = currentBuildEnvironment,
    ): Result<ResolvedAppConfig> {
        val clean = rawBackendUrl.trim().trimEnd('/')
        if (clean.isNotEmpty()) {
            AppEnvironmentValidator.validateHttpsServiceUrl(
                rawUrl = clean,
                fieldLabel = "Backend Proxy",
                environment = environment,
            ).onFailure { return Result.failure(it) }
        }
        val prefs = context.applicationContext.getSharedPreferences(prefsName(environment), Context.MODE_PRIVATE)
        prefs.edit().apply {
            if (clean.isEmpty()) remove(KEY_BACKEND_PROXY_URL) else putString(KEY_BACKEND_PROXY_URL, clean)
        }.apply()
        return Result.success(load(context, environment))
    }

    fun saveWebDashboardOverride(
        context: Context,
        rawDashboardUrl: String,
        environment: RuntimeEnvironment = currentBuildEnvironment,
    ): Result<ResolvedAppConfig> {
        val clean = rawDashboardUrl.trim().trimEnd('/')
        if (clean.isNotEmpty()) {
            AppEnvironmentValidator.validateHttpsServiceUrl(
                rawUrl = clean,
                fieldLabel = "Dashboard Web",
                environment = environment,
            ).onFailure { return Result.failure(it) }
        }
        val prefs = context.applicationContext.getSharedPreferences(prefsName(environment), Context.MODE_PRIVATE)
        prefs.edit().apply {
            if (clean.isEmpty()) remove(KEY_WEB_DASHBOARD_URL) else putString(KEY_WEB_DASHBOARD_URL, clean)
        }.apply()
        return Result.success(load(context, environment))
    }

    fun resetToBuildDefaults(
        context: Context,
        environment: RuntimeEnvironment = currentBuildEnvironment,
    ): ResolvedAppConfig {
        context.applicationContext
            .getSharedPreferences(prefsName(environment), Context.MODE_PRIVATE)
            .edit()
            .clear()
            .apply()
        return load(context, environment)
    }

    /**
     * Menghasilkan potongan JSON konfigurasi sinkronisasi (tanpa token/secret)
     * agar Dashboard Web dapat memakai lingkungan dan endpoint yang identik dengan aplikasi Android.
     */
    fun exportWebDashboardSyncJson(config: ResolvedAppConfig): String = JSONObject().apply {
        put("environment", config.environment.wireName)
        put("projectEnvId", config.projectEnvId)
        put("wssEndpoint", config.wssEndpointUrl)
        put("backendProxyUrl", config.backendProxyUrl)
        put("webDashboardUrl", config.webDashboardUrl)
    }.toString(2)
}
