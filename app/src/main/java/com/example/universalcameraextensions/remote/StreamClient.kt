package com.example.universalcameraextensions.remote

import android.net.Uri
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Status siklus hidup koneksi streaming terenkripsi.
 */
sealed interface StreamConnectionState {
    data object Idle : StreamConnectionState
    data class Connecting(val host: String) : StreamConnectionState
    data class Connected(val host: String, val sessionId: String) : StreamConnectionState
    data class Paused(val host: String, val sessionId: String) : StreamConnectionState
    data class Error(val message: String, val recoverable: Boolean = true) : StreamConnectionState
}

/**
 * Daftar perintah operasional yang sah dari Dashboard Web terotorisasi
 * saat Mode Inspeksi Terkunci Berbasis Web aktif.
 */
enum class WebCommandAction(val wireName: String, val displayLabel: String) {
    STOP("STOP", "Hentikan Sesi"),
    MUTE("MUTE", "Jeda / Mute Kamera"),
    UNMUTE("UNMUTE", "Lanjutkan / Unmute Kamera"),
    SWITCH_CAMERA("SWITCH_CAMERA", "Ganti Lensa Kamera");

    companion object {
        fun fromWireName(raw: String?): WebCommandAction? {
            val normalized = raw?.trim()?.uppercase()?.replace('-', '_') ?: return null
            return when (normalized) {
                "STOP", "STOP_SESSION", "END" -> STOP
                "MUTE", "PAUSE", "MUTE_CAMERA" -> MUTE
                "UNMUTE", "RESUME", "UNMUTE_CAMERA" -> UNMUTE
                "SWITCH_CAMERA", "TOGGLE_CAMERA", "FLIP_CAMERA" -> SWITCH_CAMERA
                else -> null
            }
        }
    }
}

/**
 * Perintah kontrol terstruktur yang diterima melalui kanal WebSocket terenkripsi (WSS)
 * dari dashboard web untuk sesi inspeksi yang sedang berlangsung.
 */
data class IncomingWebControlCommand(
    val commandId: String,
    val sessionId: String,
    val action: WebCommandAction,
    val targetLens: String? = null,
    val issuedBy: String = "web_dashboard",
)

/**
 * Bukti konfirmasi (receipt) atas setiap perintah web yang diproses atau ditolak oleh klien Android.
 */
data class WebCommandReceipt(
    val commandId: String,
    val action: WebCommandAction,
    val accepted: Boolean,
    val detail: String,
    val timestampMs: Long = System.currentTimeMillis(),
)

/**
 * Konfigurasi sesi streaming jarak jauh.
 *
 * CATATAN KEAMANAN KREDENSIAL:
 * - JANGAN PERNAH menanam (hardcode) bearerToken atau API secret permanen di kode sumber,
 *   BuildConfig, atau resource XML.
 * - Token sesi harus berumur pendek (short-lived JWT / OAuth / session token) yang diperoleh
 *   secara dinamis dari backend terautentikasi atau dimasukkan pengguna khusus untuk satu sesi,
 *   hanya disimpan di memori (RAM), dan tidak pernah ditulis ke log.
 */
data class StreamSessionConfig(
    val endpointUrl: String,
    val sessionId: String,
    val bearerToken: String,
    val webControlLockEnabled: Boolean = true,
    val connectTimeoutSeconds: Long = 10L,
    val readTimeoutSeconds: Long = 15L,
    val writeTimeoutSeconds: Long = 10L,
) {
    data class ValidatedEndpoint(
        val normalizedUrl: String,
        val host: String,
    )

    fun validate(): Result<ValidatedEndpoint> {
        val trimmedUrl = endpointUrl.trim()
        if (trimmedUrl.isBlank()) {
            return Result.failure(IllegalArgumentException("Endpoint WSS wajib diisi."))
        }

        val parsed = try {
            Uri.parse(trimmedUrl)
        } catch (_: Throwable) {
            null
        } ?: return Result.failure(IllegalArgumentException("Format URL endpoint tidak valid."))

        val scheme = parsed.scheme?.lowercase().orEmpty()
        if (scheme != "wss") {
            return Result.failure(
                IllegalArgumentException(
                    "Koneksi tidak terenkripsi ditolak ('$scheme'). Gunakan protokol terenkripsi wss://.",
                ),
            )
        }

        val host = parsed.host?.trim().orEmpty()
        if (host.isBlank() || host.contains(" ")) {
            return Result.failure(IllegalArgumentException("Host endpoint WSS tidak valid."))
        }

        val cleanSession = sessionId.trim()
        if (cleanSession.length !in 4..64 || !SESSION_ID_REGEX.matches(cleanSession)) {
            return Result.failure(
                IllegalArgumentException("Session ID harus 4-64 karakter (huruf, angka, '-' atau '_')."),
            )
        }

        val cleanToken = bearerToken.trim()
        if (cleanToken.length < 8) {
            return Result.failure(
                IllegalArgumentException("Token autentikasi sesi minimal 8 karakter dan tidak boleh kosong."),
            )
        }
        if (cleanToken.contains('\r') || cleanToken.contains('\n')) {
            return Result.failure(IllegalArgumentException("Token mengandung karakter header tidak valid."))
        }

        if (connectTimeoutSeconds !in 3L..30L || writeTimeoutSeconds !in 3L..30L) {
            return Result.failure(IllegalArgumentException("Timeout koneksi harus berada di antara 3 hingga 30 detik."))
        }

        return Result.success(
            ValidatedEndpoint(
                normalizedUrl = trimmedUrl,
                host = host,
            ),
        )
    }

    /**
     * Redaksi token otomatis agar kredensial tidak pernah bocor ke Logcat / crash report.
     */
    override fun toString(): String =
        "StreamSessionConfig(endpointUrl='$endpointUrl', sessionId='$sessionId', webControlLockEnabled=$webControlLockEnabled, bearerToken='***REDACTED***')"

    companion object {
        private val SESSION_ID_REGEX = Regex("^[A-Za-z0-9_-]+$")
    }
}

/**
 * Kontrak klien streaming/signaling terenkripsi (dapat diimplementasikan via WSS OkHttp,
 * WebRTC DataChannel/MediaStream, atau HTTPS chunked upload).
 */
interface StreamClient {
    val connectionState: StateFlow<StreamConnectionState>
    val framesTransmitted: StateFlow<Long>
    val incomingCommands: SharedFlow<IncomingWebControlCommand>

    fun connect(config: StreamSessionConfig)
    fun sendEncryptedFrame(jpegBytes: ByteArray, timestampMs: Long): Boolean
    fun sendControlEvent(jsonPayload: String): Boolean
    fun sendCommandAck(
        commandId: String,
        sessionId: String,
        action: String,
        status: String,
        detail: String,
        isMuted: Boolean,
        lensFacing: String,
        localControlsLocked: Boolean,
    ): Boolean
    fun setPaused(paused: Boolean)
    fun disconnect(reason: String = "Dihentikan oleh pengguna")
}
