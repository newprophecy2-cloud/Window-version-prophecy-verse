package com.prophecy.verse.windows

import com.prophecy.verse.windows.data.*
import com.prophecy.verse.windows.security.PersistedSession
import com.prophecy.verse.windows.security.WindowsDpapiStore
import com.prophecy.verse.windows.update.WindowsUpdateManager
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import java.io.File
import java.nio.file.Files
import kotlin.test.*

class WindowsCoreTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun `windows API namespace preserves uppercase W and constants`() {
        assertEquals("/v1/Windows/", ProphecyWindowsApi.WINDOWS_ROUTE_PREFIX)
        assertTrue(ProphecyWindowsApi.WINDOWS_ROUTE_PREFIX.startsWith("/v1/Windows/"))
        assertEquals("1.0.0", ProphecyWindowsApi.APP_VERSION)
        assertEquals("com.prophecy.verse.windows", ProphecyWindowsApi.WINDOWS_APP_ID)
        assertTrue(ProphecyWindowsApi.API_BASES.isNotEmpty())
    }

    @Test
    fun `semver comparison detects newer and mandatory updates accurately`() {
        assertTrue(WindowsUpdateManager.isNewerVersion("1.0.1", "1.0.0"))
        assertTrue(WindowsUpdateManager.isNewerVersion("1.1.0", "1.0.9"))
        assertTrue(WindowsUpdateManager.isNewerVersion("v2.0.0", "1.9.9"))
        assertFalse(WindowsUpdateManager.isNewerVersion("1.0.0", "1.0.0"))
        assertFalse(WindowsUpdateManager.isNewerVersion("0.9.9", "1.0.0"))
    }

    @Test
    fun `dpapi session store round-trips guest and real accounts and recovers from corrupt file`() {
        val tempDir: File = Files.createTempDirectory("pv_win_auth_test").toFile()
        try {
            val saved = PersistedSession(
                uid = "usr_123",
                email = "win@prophecyverse.tech",
                isGuest = false,
                authToken = "jwt_abc",
                attestedAccessToken = "att_xyz",
                attestedRefreshToken = "pv_ref_999",
                sessionId = "wses_001",
                deviceId = "win_dev_1",
            )
            WindowsDpapiStore.saveSession(saved, tempDir)
            val loaded = WindowsDpapiStore.loadSession(tempDir)
            assertEquals("usr_123", loaded.uid)
            assertEquals("att_xyz", loaded.attestedAccessToken)
            assertEquals("pv_ref_999", loaded.attestedRefreshToken)
            assertFalse(loaded.isGuest)

            val cleared = WindowsDpapiStore.clearAuth(tempDir)
            assertEquals("", cleared.uid)
            assertEquals("", cleared.attestedAccessToken)
            assertEquals("win_dev_1", cleared.deviceId)

            // Corrupt session file recovery
            File(tempDir, "secure/session.dat").writeText("CORRUPTED_BYTES")
            val recovered = WindowsDpapiStore.loadSession(tempDir)
            assertTrue(recovered.deviceId.startsWith("win_"))
            assertTrue(recovered.isGuest)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `public config and update metadata JSON parse accurately`() {
        val cfgRaw = """
            {
              "ok": true,
              "appName": "ProphecyVerse",
              "appId": "com.prophecy.verse.windows",
              "latestVersion": "1.0.0",
              "maintenance": { "enabled": false, "message": "OK", "allowAdminBypass": true },
              "features": { "anime": true, "movies": true, "adsEnabled": false }
            }
        """.trimIndent()
        val cfg = json.decodeFromString<WindowsPublicConfig>(cfgRaw)
        assertTrue(cfg.ok)
        assertFalse(cfg.maintenance.enabled)
        assertTrue(cfg.features.anime)
        assertFalse(cfg.features.adsEnabled)

        val updRaw = """
            {
              "ok": true,
              "currentVersion": "1.0.0",
              "updateAvailable": true,
              "mandatoryUpdate": true,
              "latestVersion": "1.0.1",
              "latestVersionCode": 2,
              "changelog": "Bug fixes",
              "package": {
                "arch": "x64",
                "installerType": "msi",
                "msiUrl": "https://github.com/newprophecy2-cloud/ProphecyVerse-Windows/releases/download/v1.0.1/ProphecyVerse-1.0.1-windows-x64.msi",
                "msiSha256": "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
                "exeUrl": "https://github.com/newprophecy2-cloud/ProphecyVerse-Windows/releases/download/v1.0.1/ProphecyVerse-1.0.1-windows-x64.exe"
              }
            }
        """.trimIndent()
        val upd = json.decodeFromString<WindowsUpdateCheckResponse>(updRaw)
        assertTrue(upd.updateAvailable)
        assertTrue(upd.mandatoryUpdate)
        val (url, sha, ext) = WindowsUpdateManager.resolvePackageDownload(upd.`package`)
        assertTrue(url.endsWith(".msi"))
        assertEquals("msi", ext)
        assertEquals(64, sha.length)
    }

    @Test
    fun `sha256 verification accepts valid file and rejects tampered file`() {
        val tempFile = Files.createTempFile("pv_sha_test", ".msi").toFile()
        try {
            tempFile.writeText("ProphecyVerse-Windows-1.0.0")
            val hash = WindowsDpapiStore.sha256Hex(tempFile)
            assertEquals(64, hash.length)

            // Valid hash passes
            WindowsUpdateManager.verifyFileIntegrity(tempFile, hash)
            assertTrue(tempFile.exists())

            // Mismatched hash throws SecurityException and deletes corrupt installer
            assertFailsWith<SecurityException> {
                WindowsUpdateManager.verifyFileIntegrity(tempFile, "0".repeat(64))
            }
            assertFalse(tempFile.exists())
        } finally {
            if (tempFile.exists()) tempFile.delete()
        }
    }

    @Test
    fun `download manager guards empty manga chapter pages`() = runTest {
        val tempDir: File = Files.createTempDirectory("pv_dl_test").toFile()
        try {
            val dm = WindowsDownloadManager(tempDir)
            assertTrue(dm.listDownloads().isEmpty())
            assertFailsWith<IllegalStateException> {
                dm.downloadMangaChapter("ch_1", "Naruto", "Ch. 1", emptyList())
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `history watchlist and windows device models deserialize cleanly`() {
        val h = json.decodeFromString<WatchHistoryItem>("""{"subjectId":"sub_1","title":"One Piece","season":1,"episode":12}""")
        assertEquals("sub_1", h.subjectId)
        assertEquals(12, h.episode)

        val w = json.decodeFromString<WatchlistItem>("""{"subjectId":"sub_2","title":"Inception","year":"2010"}""")
        assertEquals("Inception", w.title)

        val d = json.decodeFromString<WindowsDeviceItem>("""{"sessionId":"wses_1","deviceId":"win_pc_1","attestationStatus":"WIN_UNPINNED_BUILD"}""")
        assertEquals("wses_1", d.sessionId)
        assertNull(d.revokedAtMs)
    }
}
