package com.example.universalcameraextensions.remote

import android.util.Base64
import java.security.SecureRandom
import java.util.concurrent.atomic.AtomicReference
import org.json.JSONObject

/**
 * Kredensial sesi sementara (in-memory only) untuk menghubungkan Android <-> Dashboard Web
 * serta Backend Proxy HTTPS tanpa memerlukan registrasi atau login akun Google/Gmail.
 *
 * - [sessionId]: Kode ruang / Room ID unik per sesi (mis. `INSP-4K8P-9X2M`).
 * - [sessionToken]: Token acak kriptografis 256-bit (URL-safe Base64) yang hanya berada di RAM.
 * - Tidak pernah disimpan ke disk, SharedPreferences, BuildConfig, atau Logcat.
 */
data class EphemeralSessionCredentials(
    val sessionId: String,
    val sessionToken: String,
    val createdAtMs: Long = System.currentTimeMillis(),
) {
    /**
     * Selalu menyamarkan [sessionToken] agar tidak pernah bocor ke Logcat atau laporan crash.
     */
    override fun toString(): String =
        "EphemeralSessionCredentials(sessionId='$sessionId', sessionToken='***REDACTED***', createdAtMs=$createdAtMs)"

    /**
     * Menghasilkan potongan JSON pairing non-permanen (tanpa API key) agar operator dapat
     * menempelkan kode sesi sementara langsung ke memori Dashboard Web.
     */
    fun toPairingJson(
        environment: String,
        projectEnvId: String,
        wssEndpoint: String,
    ): String = JSONObject().apply {
        put("authMode", AUTH_MODE_EPHEMERAL)
        put("environment", environment)
        put("projectEnvId", projectEnvId)
        put("wssEndpoint", wssEndpoint)
        put("sessionId", sessionId)
        put("sessionToken", sessionToken)
    }.toString(2)

    companion object {
        const val AUTH_MODE_EPHEMERAL = "ephemeral_session"
    }
}

/**
 * Generator & pengelola sesi sementara berbasis [SecureRandom].
 * Menggantikan kewajiban identitas akun Google (Gmail) dengan kode sesi + token acak per sesi.
 */
object EphemeralSessionManager {

    private const val ROOM_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
    private const val TOKEN_BYTES = 32 // 256-bit entropy
    private val SESSION_ID_REGEX = Regex("^[A-Za-z0-9_-]{4,64}$")

    private val secureRandom = SecureRandom()
    private val workspaceSessionRef = AtomicReference<EphemeralSessionCredentials?>(null)

    /**
     * Menghasilkan pasangan baru Room ID + Token Sesi acak (256-bit) secara kriptografis.
     */
    fun generateSession(prefix: String = "INSP"): EphemeralSessionCredentials {
        val cleanPrefix = prefix.trim()
            .uppercase()
            .filter { it in 'A'..'Z' || it in '0'..'9' }
            .take(8)
            .ifBlank { "INSP" }

        val blockA = randomRoomBlock(4)
        val blockB = randomRoomBlock(4)
        val roomId = "$cleanPrefix-$blockA-$blockB"

        val tokenBytes = ByteArray(TOKEN_BYTES)
        secureRandom.nextBytes(tokenBytes)
        val token = Base64.encodeToString(
            tokenBytes,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING,
        )

        return EphemeralSessionCredentials(
            sessionId = roomId,
            sessionToken = token,
        )
    }

    /**
     * Mengembalikan sesi sementara aktif di ruang kerja (membuat baru otomatis di RAM jika belum ada).
     */
    fun getOrCreateWorkspaceSession(): EphemeralSessionCredentials {
        workspaceSessionRef.get()?.let { return it }
        val generated = generateSession(prefix = "CAMEXT")
        return if (workspaceSessionRef.compareAndSet(null, generated)) {
            generated
        } else {
            workspaceSessionRef.get() ?: generated
        }
    }

    /**
     * Memutar (rotate) token & kode sesi ruang kerja saat pengguna ingin membuat sesi baru yang bersih.
     */
    fun rotateWorkspaceSession(prefix: String = "CAMEXT"): EphemeralSessionCredentials {
        val fresh = generateSession(prefix = prefix)
        workspaceSessionRef.set(fresh)
        return fresh
    }

    /**
     * Memvalidasi kode sesi & token sesi sementara sebelum dipakai untuk WSS atau HTTPS Backend Proxy.
     */
    fun validateCredentials(sessionId: String, sessionToken: String): Result<EphemeralSessionCredentials> {
        val cleanId = sessionId.trim()
        if (!SESSION_ID_REGEX.matches(cleanId)) {
            return Result.failure(
                IllegalArgumentException("Kode sesi (Room ID) harus 4-64 karakter (huruf, angka, '-' atau '_')."),
            )
        }
        val cleanToken = sessionToken.trim()
        if (cleanToken.length < 8) {
            return Result.failure(
                IllegalArgumentException("Token sesi sementara minimal 8 karakter dan tidak boleh kosong."),
            )
        }
        if (cleanToken.any { it.isWhitespace() || it == '\r' || it == '\n' }) {
            return Result.failure(
                IllegalArgumentException("Token sesi mengandung spasi atau karakter header tidak valid."),
            )
        }
        return Result.success(EphemeralSessionCredentials(cleanId, cleanToken))
    }

    private fun randomRoomBlock(length: Int): String = buildString(length) {
        repeat(length) {
            append(ROOM_ALPHABET[secureRandom.nextInt(ROOM_ALPHABET.length)])
        }
    }
}
