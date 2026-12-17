package com.prophecy.verse.windows.security

import com.sun.jna.platform.win32.Crypt32Util
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID

@Serializable
data class PersistedSession(
    val uid: String = "",
    val email: String? = null,
    val displayName: String? = null,
    val isGuest: Boolean = true,
    val authToken: String = "",
    val attestedAccessToken: String = "",
    val attestedRefreshToken: String = "",
    val attestedExpiresAtMs: Long = 0L,
    val sessionId: String = "",
    val deviceId: String = "",
)

data class AuthenticodeResult(
    val valid: Boolean,
    val status: String,
    val thumbprint: String = "",
)

object WindowsDpapiStore {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    val isWindows: Boolean
        get() = System.getProperty("os.name").orEmpty().lowercase().contains("win")

    val currentArch: String
        get() {
            val arch = System.getProperty("os.arch").orEmpty().lowercase()
            return if (arch.contains("aarch64") || arch.contains("arm64")) "arm64" else "x64"
        }

    fun appDataDir(overrideDir: File? = null): File {
        if (overrideDir != null) return overrideDir.apply { mkdirs() }
        val base = if (isWindows) {
            System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }
                ?: System.getProperty("user.home")
        } else {
            System.getProperty("user.home") + File.separator + ".local" + File.separator + "share"
        }
        return File(base, "ProphecyVerse").apply { mkdirs() }
    }

    private fun sessionFile(baseDir: File? = null): File {
        val dir = File(appDataDir(baseDir), "secure").apply { mkdirs() }
        return File(dir, if (isWindows) "session.dpapi" else "session.dat")
    }

    fun protectBytes(plain: ByteArray): ByteArray {
        return if (isWindows) {
            Crypt32Util.cryptProtectData(plain)
        } else {
            // Non-Windows fallback for Linux CI/unit tests only
            Base64.getEncoder().encode(plain)
        }
    }

    fun unprotectBytes(cipher: ByteArray): ByteArray {
        return if (isWindows) {
            Crypt32Util.cryptUnprotectData(cipher)
        } else {
            Base64.getDecoder().decode(cipher)
        }
    }

    fun saveSession(session: PersistedSession, baseDir: File? = null) {
        val raw = json.encodeToString(session).toByteArray(StandardCharsets.UTF_8)
        val encrypted = protectBytes(raw)
        sessionFile(baseDir).writeBytes(encrypted)
    }

    fun loadSession(baseDir: File? = null): PersistedSession {
        val file = sessionFile(baseDir)
        if (!file.exists()) {
            val fresh = PersistedSession(deviceId = "win_${UUID.randomUUID().toString().replace("-", "").take(16)}")
            saveSession(fresh, baseDir)
            return fresh
        }
        return runCatching {
            val plain = unprotectBytes(file.readBytes())
            val decoded = json.decodeFromString<PersistedSession>(String(plain, StandardCharsets.UTF_8))
            if (decoded.deviceId.isBlank()) {
                decoded.copy(deviceId = "win_${UUID.randomUUID().toString().replace("-", "").take(16)}")
            } else {
                decoded
            }
        }.getOrElse {
            PersistedSession(deviceId = "win_${UUID.randomUUID().toString().replace("-", "").take(16)}")
        }
    }

    fun clearAuth(baseDir: File? = null): PersistedSession {
        val cur = loadSession(baseDir)
        val cleared = PersistedSession(deviceId = cur.deviceId)
        saveSession(cleared, baseDir)
        return cleared
    }

    fun sha256Hex(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun verifyAuthenticodeSignature(file: File, expectedThumbprint: String = ""): AuthenticodeResult {
        if (!isWindows) {
            return AuthenticodeResult(valid = expectedThumbprint.isBlank(), status = "NON_WINDOWS_SKIPPED")
        }
        return runCatching {
            val escaped = file.absolutePath.replace("'", "''")
            val cmd = listOf(
                "powershell.exe",
                "-NoProfile",
                "-Command",
                "\$s = Get-AuthenticodeSignature -FilePath '$escaped'; Write-Output (\$s.Status.ToString() + '|' + \$s.SignerCertificate.Thumbprint)"
            )
            val proc = ProcessBuilder(cmd).redirectErrorStream(true).start()
            val out = proc.inputStream.bufferedReader().readText().trim()
            proc.waitFor()
            val parts = out.split("|")
            val status = parts.getOrNull(0)?.trim().orEmpty()
            val thumb = parts.getOrNull(1)?.trim().orEmpty().lowercase()
            val cleanExpected = expectedThumbprint.trim().lowercase()
            val sigOk = status.equals("Valid", ignoreCase = true)
            val thumbOk = cleanExpected.isBlank() || thumb == cleanExpected
            AuthenticodeResult(valid = sigOk && thumbOk, status = status.ifBlank { "UNKNOWN" }, thumbprint = thumb)
        }.getOrElse {
            AuthenticodeResult(valid = false, status = "CHECK_ERROR:${it.message}")
        }
    }
}
