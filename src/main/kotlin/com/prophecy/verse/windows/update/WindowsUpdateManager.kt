package com.prophecy.verse.windows.update

import com.prophecy.verse.windows.data.WindowsDownloadManager
import com.prophecy.verse.windows.data.WindowsPackageMeta
import com.prophecy.verse.windows.data.WindowsUpdateCheckResponse
import com.prophecy.verse.windows.security.WindowsDpapiStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object WindowsUpdateManager {
    fun isNewerVersion(remote: String, local: String): Boolean {
        val r = remote.removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
        val l = local.removePrefix("v").split(".").map { it.toIntOrNull() ?: 0 }
        val len = maxOf(r.size, l.size, 3)
        for (i in 0 until len) {
            val rv = r.getOrElse(i) { 0 }
            val lv = l.getOrElse(i) { 0 }
            if (rv > lv) return true
            if (rv < lv) return false
        }
        return false
    }

    fun resolvePackageDownload(pkg: WindowsPackageMeta): Triple<String, String, String> {
        val msi = pkg.msiUrl.trim()
        val exe = pkg.exeUrl.trim()
        val primary = pkg.downloadUrl.trim()
        return when {
            primary.isNotBlank() -> Triple(primary, pkg.sha256.trim().lowercase(), pkg.installerType.lowercase().ifBlank { "msi" })
            msi.isNotBlank() -> Triple(msi, pkg.msiSha256.ifBlank { pkg.sha256 }.trim().lowercase(), "msi")
            exe.isNotBlank() -> Triple(exe, pkg.exeSha256.ifBlank { pkg.sha256 }.trim().lowercase(), "exe")
            else -> Triple("", "", pkg.installerType.lowercase().ifBlank { "msi" })
        }
    }

    fun verifyFileIntegrity(file: File, expectedSha256: String, expectedThumbprint: String = "") {
        val cleanSha = expectedSha256.trim().lowercase()
        if (cleanSha.isNotBlank()) {
            val actualSha = WindowsDpapiStore.sha256Hex(file).lowercase()
            if (actualSha != cleanSha) {
                file.delete()
                throw SecurityException("Installer SHA-256 mismatch (expected $cleanSha, got $actualSha)")
            }
        }
        val cleanThumb = expectedThumbprint.trim().lowercase()
        if (cleanThumb.isNotBlank()) {
            val sig = WindowsDpapiStore.verifyAuthenticodeSignature(file, cleanThumb)
            if (!sig.valid) {
                file.delete()
                throw SecurityException("Installer Authenticode verification failed (${sig.status})")
            }
        }
    }

    suspend fun downloadAndVerifyInstaller(
        update: WindowsUpdateCheckResponse,
        onProgress: (Float) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val pkg = update.`package`
        val (url, expectedSha, ext) = resolvePackageDownload(pkg)
        if (url.isBlank()) throw IllegalStateException("No Windows installer URL configured for ${pkg.arch}")

        val updatesDir = File(WindowsDpapiStore.appDataDir(), "Updates").apply { mkdirs() }
        val part = File(updatesDir, "ProphecyVerse-${update.latestVersion}-${pkg.arch}.$ext.part")
        val target = File(updatesDir, "ProphecyVerse-${update.latestVersion}-${pkg.arch}.$ext")

        WindowsDownloadManager.downloadFile(url, part, onProgress)
        if (target.exists()) target.delete()
        if (!part.renameTo(target)) {
            part.copyTo(target, overwrite = true)
            part.delete()
        }

        verifyFileIntegrity(target, expectedSha, pkg.publisherThumbprint)
        target
    }

    fun launchInstallerAndExit(installer: File, exitApp: () -> Unit) {
        if (!WindowsDpapiStore.isWindows) {
            throw IllegalStateException("Windows installer execution is only supported on Windows OS")
        }
        val path = installer.absolutePath
        val cmd = when {
            path.endsWith(".msi", ignoreCase = true) -> listOf("msiexec.exe", "/i", path)
            else -> listOf(path)
        }
        ProcessBuilder(cmd).start()
        exitApp()
    }
}
