package com.prophecy.verse.windows.data

import com.prophecy.verse.windows.security.WindowsDpapiStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class WindowsDownloadManager(private val baseDir: File = WindowsDpapiStore.appDataDir()) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    private val downloadsRoot: File = File(baseDir, "Downloads").apply { mkdirs() }
    private val indexFile: File = File(downloadsRoot, "downloads_index.json")

    fun listDownloads(): List<LocalDownloadItem> {
        if (!indexFile.exists()) return emptyList()
        return runCatching {
            json.decodeFromString<List<LocalDownloadItem>>(indexFile.readText())
                .filter { File(it.localPath).exists() }
        }.getOrDefault(emptyList())
    }

    private fun saveIndex(items: List<LocalDownloadItem>) {
        indexFile.writeText(json.encodeToString(items))
    }

    suspend fun downloadVideo(
        id: String,
        title: String,
        subtitle: String,
        url: String,
        onProgress: (Float) -> Unit = {},
    ): LocalDownloadItem = withContext(Dispatchers.IO) {
        val safeName = "${id}_${title}".replace(Regex("[^A-Za-z0-9._-]"), "_").take(80)
        val videoDir = File(downloadsRoot, "Videos").apply { mkdirs() }
        val target = File(videoDir, "$safeName.mp4")
        val part = File(videoDir, "$safeName.mp4.part")

        downloadFile(url, part, onProgress)
        if (target.exists()) target.delete()
        if (!part.renameTo(target)) {
            part.copyTo(target, overwrite = true)
            part.delete()
        }

        val item = LocalDownloadItem(
            id = id,
            kind = "video",
            title = title,
            subtitle = subtitle,
            localPath = target.absolutePath,
            bytes = target.length(),
            sha256 = WindowsDpapiStore.sha256Hex(target),
            createdAtMs = System.currentTimeMillis(),
        )
        val updated = listDownloads().filterNot { it.id == id } + item
        saveIndex(updated)
        item
    }

    suspend fun downloadMangaChapter(
        chapterId: String,
        seriesTitle: String,
        chapterLabel: String,
        pageUrls: List<String>,
        onProgress: (Float) -> Unit = {},
    ): LocalDownloadItem = withContext(Dispatchers.IO) {
        if (pageUrls.isEmpty()) throw IllegalStateException("No readable pages available for download")
        val safeId = chapterId.replace(Regex("[^A-Za-z0-9._-]"), "_").take(64)
        val chapterDir = File(File(downloadsRoot, "Manga"), safeId).apply { mkdirs() }

        var totalBytes = 0L
        pageUrls.forEachIndexed { idx, pageUrl ->
            val ext = if (pageUrl.contains(".png", ignoreCase = true)) "png" else "jpg"
            val out = File(chapterDir, String.format("%04d.%s", idx + 1, ext))
            if (!out.exists() || out.length() == 0L) {
                val part = File(chapterDir, String.format("%04d.%s.part", idx + 1, ext))
                downloadFile(pageUrl, part)
                if (out.exists()) out.delete()
                if (!part.renameTo(out)) {
                    part.copyTo(out, overwrite = true)
                    part.delete()
                }
            }
            totalBytes += out.length()
            onProgress((idx + 1).toFloat() / pageUrls.size.toFloat())
        }

        val item = LocalDownloadItem(
            id = "manga_$safeId",
            kind = "manga",
            title = seriesTitle,
            subtitle = "$chapterLabel (${pageUrls.size} pages)",
            localPath = chapterDir.absolutePath,
            bytes = totalBytes,
            sha256 = "",
            createdAtMs = System.currentTimeMillis(),
        )
        val updated = listDownloads().filterNot { it.id == item.id } + item
        saveIndex(updated)
        item
    }

    fun deleteDownload(id: String) {
        val current = listDownloads()
        current.find { it.id == id }?.let { item ->
            val f = File(item.localPath)
            if (f.isDirectory) f.deleteRecursively() else f.delete()
        }
        saveIndex(current.filterNot { it.id == id })
    }

    companion object {
        fun downloadFile(urlStr: String, dest: File, onProgress: (Float) -> Unit = {}) {
            var lastErr: Throwable? = null
            for (attempt in 1..3) {
                try {
                    val existingLen = if (dest.exists()) dest.length() else 0L
                    val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                        connectTimeout = 15_000
                        readTimeout = 30_000
                        instanceFollowRedirects = true
                        setRequestProperty("User-Agent", "ProphecyVerse-Windows/1.0.0")
                        if (existingLen > 0L) setRequestProperty("Range", "bytes=$existingLen-")
                    }
                    conn.connect()
                    val code = conn.responseCode
                    if (code == 416 && existingLen > 0L) {
                        onProgress(1f)
                        return
                    }
                    if (code !in 200..299) {
                        throw IllegalStateException("Download HTTP $code")
                    }
                    val append = code == 206 && existingLen > 0L
                    val contentLen = conn.contentLengthLong
                    val total = if (append && contentLen > 0L) existingLen + contentLen else contentLen
                    conn.inputStream.use { input ->
                        java.io.FileOutputStream(dest, append).use { output ->
                            val buf = ByteArray(16_384)
                            var readTotal = if (append) existingLen else 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                output.write(buf, 0, n)
                                readTotal += n
                                if (total > 0L) {
                                    onProgress((readTotal.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                                }
                            }
                        }
                    }
                    return
                } catch (t: Throwable) {
                    lastErr = t
                    if (attempt < 3) Thread.sleep(600L * attempt)
                }
            }
            throw IllegalStateException(lastErr?.message ?: "Download failed after retries", lastErr)
        }
    }
}
