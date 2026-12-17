package com.prophecy.verse.windows.data

import com.prophecy.verse.windows.security.PersistedSession
import com.prophecy.verse.windows.security.WindowsDpapiStore
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.delete
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.net.URLEncoder

class ProphecyWindowsApi {
    companion object {
        const val APP_VERSION = "1.0.0"
        const val APP_VERSION_CODE = 1
        const val WINDOWS_APP_ID = "com.prophecy.verse.windows"
        const val WINDOWS_ROUTE_PREFIX = "/v1/Windows/"
        val API_BASES = listOf(
            "https://apiv1.prophecyverse.tech",
            "https://prophecy-verse-cloud-api.newprophecy4.workers.dev",
        )
    }

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val authMutex = Mutex()

    private val client = HttpClient(CIO) {
        install(ContentNegotiation) { json(json) }
        install(HttpTimeout) {
            requestTimeoutMillis = 20_000
            connectTimeoutMillis = 12_000
        }
    }

    @Volatile
    var session: PersistedSession = WindowsDpapiStore.loadSession()
        private set

    private suspend fun requestRaw(
        method: String,
        path: String,
        body: JsonObject? = null,
        tokenOverride: String? = null,
    ): JsonObject {
        var lastError: Throwable? = null
        val tok = tokenOverride ?: session.attestedAccessToken.ifBlank { session.authToken }
        for (base in API_BASES) {
            try {
                val url = "$base$path"
                val resp = when (method) {
                    "POST" -> client.post(url) {
                        if (tok.isNotBlank()) header("Authorization", "Bearer $tok")
                        if (session.sessionId.isNotBlank()) header("X-PV-Session", session.sessionId)
                        header("X-PV-Platform", "WINDOWS")
                        contentType(ContentType.Application.Json)
                        setBody(body?.toString() ?: "{}")
                    }
                    "DELETE" -> client.delete(url) {
                        if (tok.isNotBlank()) header("Authorization", "Bearer $tok")
                        if (session.sessionId.isNotBlank()) header("X-PV-Session", session.sessionId)
                        header("X-PV-Platform", "WINDOWS")
                    }
                    else -> client.get(url) {
                        if (tok.isNotBlank()) header("Authorization", "Bearer $tok")
                        if (session.sessionId.isNotBlank()) header("X-PV-Session", session.sessionId)
                        header("X-PV-Platform", "WINDOWS")
                    }
                }
                val text = resp.bodyAsText()
                return json.parseToJsonElement(text).jsonObject
            } catch (t: Throwable) {
                lastError = t
            }
        }
        throw IllegalStateException(lastError?.message ?: "Network request failed for $path")
    }

    private fun save(next: PersistedSession) {
        session = next
        WindowsDpapiStore.saveSession(next)
    }

    suspend fun ensureAttestedSession(): PersistedSession = authMutex.withLock {
        val now = System.currentTimeMillis()
        if (session.attestedAccessToken.isNotBlank() && now + 60_000L < session.attestedExpiresAtMs) {
            return@withLock session
        }

        // Try refresh token rotation first
        if (session.attestedRefreshToken.isNotBlank()) {
            val ref = runCatching {
                requestRaw(
                    "POST",
                    "/v1/auth/refresh",
                    buildJsonObject { put("refreshToken", session.attestedRefreshToken) },
                    tokenOverride = "",
                )
            }.getOrNull()
            val nextTok = ref?.str("accessToken").orEmpty()
            if (ref?.bool("ok") == true && nextTok.isNotBlank()) {
                val expSec = ref.long("expiresInSec") ?: 21600L
                val updated = session.copy(
                    attestedAccessToken = nextTok,
                    attestedRefreshToken = ref.str("refreshToken").ifBlank { session.attestedRefreshToken },
                    attestedExpiresAtMs = now + expSec * 1000L,
                )
                save(updated)
                return@withLock updated
            }
        }

        // Ensure guest session if no UID yet
        if (session.uid.isBlank()) {
            val g = requestRaw("POST", "/v1/auth/guest", buildJsonObject { put("deviceId", session.deviceId) }, tokenOverride = "")
            if (g.bool("ok") == true) {
                save(
                    session.copy(
                        uid = g.str("uid"),
                        authToken = g.str("token"),
                        isGuest = true,
                    )
                )
            }
        }

        // Windows Challenge-Response Attestation (/v1/Windows/auth/attest/*)
        val ch = requestRaw("POST", "/v1/Windows/auth/attest/challenge", buildJsonObject {}, tokenOverride = "")
        val nonce = ch.str("nonce")
        if (nonce.isNotBlank()) {
            val ver = requestRaw(
                "POST",
                "/v1/Windows/auth/attest/verify",
                buildJsonObject {
                    put("nonce", nonce)
                    put("appId", WINDOWS_APP_ID)
                    put("appVersion", APP_VERSION)
                    put("arch", WindowsDpapiStore.currentArch)
                    put("deviceId", session.deviceId)
                    put("uid", session.uid)
                },
                tokenOverride = session.authToken,
            )
            val access = ver.str("accessToken")
            if (ver.bool("ok") == true && access.isNotBlank()) {
                val expSec = ver.long("expiresInSec") ?: 21600L
                save(
                    session.copy(
                        attestedAccessToken = access,
                        attestedRefreshToken = ver.str("refreshToken"),
                        sessionId = ver.str("sessionId"),
                        attestedExpiresAtMs = now + expSec * 1000L,
                    )
                )
                runCatching {
                    requestRaw(
                        "POST",
                        "/v1/Windows/devices/register",
                        buildJsonObject {
                            put("deviceId", session.deviceId)
                            put("osVersion", System.getProperty("os.name").orEmpty())
                            put("arch", WindowsDpapiStore.currentArch)
                            put("appVersion", APP_VERSION)
                        },
                    )
                }
            }
        }
        session
    }

    suspend fun checkWindowsUpdate(): WindowsUpdateCheckResponse {
        val raw = requestRaw(
            "GET",
            "/v1/Windows/updates/check?version=$APP_VERSION&versionCode=$APP_VERSION_CODE&arch=${WindowsDpapiStore.currentArch}",
        )
        return json.decodeFromJsonElement(WindowsUpdateCheckResponse.serializer(), raw)
    }

    suspend fun fetchWindowsPublicConfig(): WindowsPublicConfig {
        val raw = requestRaw("GET", "/v1/Windows/config/public")
        return json.decodeFromJsonElement(WindowsPublicConfig.serializer(), raw)
    }

    suspend fun fetchWindowsNotices(): List<WindowsNoticeItem> {
        val raw = requestRaw("GET", "/v1/Windows/notices")
        val arr = raw["notices"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { runCatching { json.decodeFromJsonElement(WindowsNoticeItem.serializer(), it) }.getOrNull() }
    }

    suspend fun login(email: String, password: String): MembershipStatus {
        val res = requestRaw(
            "POST",
            "/v1/auth/login",
            buildJsonObject {
                put("email", email.trim())
                put("password", password)
                put("deviceId", session.deviceId)
            },
            tokenOverride = "",
        )
        if (res.bool("ok") != true) throw IllegalStateException(res.str("error").ifBlank { "Login failed" })
        save(
            session.copy(
                uid = res.str("uid"),
                email = res.str("email").ifBlank { email },
                displayName = res.str("displayName").ifBlank { null },
                isGuest = false,
                authToken = res.str("token"),
                attestedAccessToken = "",
                attestedRefreshToken = "",
                attestedExpiresAtMs = 0L,
            )
        )
        ensureAttestedSession()
        return fetchMembership()
    }

    suspend fun register(email: String, password: String, displayName: String): MembershipStatus {
        val res = requestRaw(
            "POST",
            "/v1/auth/register",
            buildJsonObject {
                put("email", email.trim())
                put("password", password)
                put("displayName", displayName.trim())
                put("deviceId", session.deviceId)
            },
            tokenOverride = "",
        )
        if (res.bool("ok") != true) throw IllegalStateException(res.str("error").ifBlank { "Registration failed" })
        save(
            session.copy(
                uid = res.str("uid"),
                email = res.str("email").ifBlank { email },
                displayName = displayName.trim().ifBlank { null },
                isGuest = false,
                authToken = res.str("token"),
                attestedAccessToken = "",
                attestedRefreshToken = "",
                attestedExpiresAtMs = 0L,
            )
        )
        ensureAttestedSession()
        return fetchMembership()
    }

    suspend fun logout() {
        runCatching { requestRaw("POST", "/v1/auth/logout", buildJsonObject {}) }
        session = WindowsDpapiStore.clearAuth()
    }

    suspend fun fetchMembership(): MembershipStatus {
        ensureAttestedSession()
        val m = requestRaw("GET", "/v1/membership/me")
        val w = runCatching { requestRaw("GET", "/v1/wallet/me") }.getOrNull()
        val user = m["user"] as? JsonObject ?: m
        return MembershipStatus(
            uid = user.str("uid").ifBlank { session.uid },
            email = user.str("email").ifBlank { session.email },
            displayName = user.str("displayName").ifBlank { session.displayName },
            isGuest = user.bool("isGuest") ?: session.isGuest,
            tier = user.str("tier").ifBlank { "NORMAL" },
            status = user.str("status").ifBlank { "ACTIVE" },
            pointsBalance = w?.long("balance") ?: w?.obj("wallet")?.long("balance") ?: 0L,
            accountCode = user.str("accountCode"),
        )
    }

    suspend fun claimDailyReward(): String {
        ensureAttestedSession()
        val res = requestRaw("POST", "/v1/rewards/daily/claim", buildJsonObject {})
        if (res.bool("ok") != true) throw IllegalStateException(res.str("error").ifBlank { "Daily claim unavailable" })
        return res.str("message").ifBlank { "Daily reward claimed!" }
    }

    suspend fun redeemNpVipCode(code: String): String {
        ensureAttestedSession()
        val res = requestRaw("POST", "/v1/redeem/code", buildJsonObject { put("code", code.trim()) })
        if (res.bool("ok") != true) throw IllegalStateException(res.str("error").ifBlank { "Invalid or expired code" })
        return res.str("message").ifBlank { "Code redeemed successfully!" }
    }

    suspend fun fetchHomeTab(tabId: Int = 0): List<HomeSection> {
        ensureAttestedSession()
        val res = requestRaw("GET", "/v1/mb/wefeed-mobile-bff/tab-operating?tabId=$tabId")
        val data = res.obj("data") ?: res
        val items = (data["items"] ?: data["operatingList"]) as? JsonArray ?: return emptyList()
        val sections = mutableListOf<HomeSection>()
        for (el in items) {
            val obj = el as? JsonObject ?: continue
            val title = obj.str("title").ifBlank { obj.str("name") }
            val subjects = (obj["subjects"] ?: obj["banner"]?.objOrNull()?.get("items")) as? JsonArray
            if (subjects != null && subjects.isNotEmpty()) {
                sections += HomeSection(title = title.ifBlank { "Featured" }, items = subjects.mapNotNull(::parseMediaCard))
            }
        }
        return sections
    }

    suspend fun searchCatalog(query: String): List<MediaCardItem> {
        ensureAttestedSession()
        val res = requestRaw(
            "POST",
            "/v1/mb/wefeed-mobile-bff/subject-api/search/v2",
            buildJsonObject {
                put("keyword", query.trim())
                put("page", 1)
                put("perPage", 30)
                put("subjectType", 0)
            },
        )
        val data = res.obj("data") ?: res
        val items = data["items"] as? JsonArray ?: return emptyList()
        return items.mapNotNull(::parseMediaCard)
    }

    suspend fun fetchTitleDetail(subjectId: String): TitleDetailData {
        ensureAttestedSession()
        val q = URLEncoder.encode(subjectId, "UTF-8")
        val res = requestRaw("GET", "/v1/mb/wefeed-mobile-bff/detail?subjectId=$q")
        val data = res.obj("data") ?: res
        val subject = data.obj("subject") ?: data
        val resource = data.obj("resource")
        val seasons = resource?.get("seasons") as? JsonArray
        val episodes = mutableListOf<EpisodeEntry>()
        if (seasons != null && seasons.isNotEmpty()) {
            for (s in seasons) {
                val sObj = s as? JsonObject ?: continue
                val sNum = sObj.int("se") ?: 1
                val maxEp = sObj.int("maxEp") ?: 1
                for (ep in 1..maxEp.coerceAtMost(200)) {
                    episodes += EpisodeEntry(season = sNum, episode = ep, title = "Season $sNum · Episode $ep")
                }
            }
        }
        if (episodes.isEmpty()) {
            episodes += EpisodeEntry(season = 1, episode = 1, title = "Full Title / Episode 1")
        }
        return TitleDetailData(
            subjectId = subject.str("subjectId").ifBlank { subjectId },
            title = subject.str("title"),
            description = subject.str("description"),
            poster = subject.obj("cover")?.str("url").orEmpty().ifBlank { subject.str("coverUrl") },
            year = subject.str("releaseDate").take(4),
            genre = subject.str("genre"),
            subjectType = subject.int("subjectType") ?: 1,
            episodes = episodes,
        )
    }

    suspend fun fetchPlaySources(subjectId: String, season: Int, episode: Int): List<StreamSourceItem> {
        ensureAttestedSession()
        val q = URLEncoder.encode(subjectId, "UTF-8")
        val res = requestRaw("GET", "/v1/mb/wefeed-mobile-bff/subject-api/play-info?subjectId=$q&se=$season&ep=$episode")
        val data = res.obj("data") ?: res
        val streams = (data["streams"] ?: data["downloads"]) as? JsonArray ?: return emptyList()
        return streams.mapIndexedNotNull { idx, el ->
            val o = el as? JsonObject ?: return@mapIndexedNotNull null
            val u = o.str("url")
            if (u.isBlank()) return@mapIndexedNotNull null
            StreamSourceItem(
                id = o.str("id").ifBlank { "src_$idx" },
                url = u,
                quality = o.str("resolutions").ifBlank { o.str("quality").ifBlank { "HD" } },
                format = o.str("format"),
                size = o.str("size"),
            )
        }
    }

    suspend fun searchSubtitles(title: String, language: String = ""): List<SubtitleItem> {
        ensureAttestedSession()
        val res = requestRaw(
            "POST",
            "/v1/subtitles/search",
            buildJsonObject {
                put("query", title)
                if (language.isNotBlank()) put("language", language)
            },
        )
        val arr = (res["results"] ?: res["subtitles"]) as? JsonArray ?: return emptyList()
        return arr.mapIndexedNotNull { i, el ->
            val o = el as? JsonObject ?: return@mapIndexedNotNull null
            SubtitleItem(
                id = o.str("id").ifBlank { "sub_$i" },
                language = o.str("language").ifBlank { "en" },
                label = o.str("label").ifBlank { o.str("title").ifBlank { o.str("language") } },
                url = o.str("url"),
                source = o.str("source"),
            )
        }
    }

    suspend fun fetchMangaHome(language: String = "en"): List<MangaSeriesItem> {
        ensureAttestedSession()
        val res = requestRaw("GET", "/v1/manga/home?lang=${URLEncoder.encode(language, "UTF-8")}")
        val arr = (res["items"] ?: res["trending"] ?: res["results"]) as? JsonArray ?: return emptyList()
        return arr.mapNotNull(::parseMangaSeries)
    }

    suspend fun searchManga(query: String, language: String = "en"): List<MangaSeriesItem> {
        ensureAttestedSession()
        val q = URLEncoder.encode(query, "UTF-8")
        val l = URLEncoder.encode(language, "UTF-8")
        val res = requestRaw("GET", "/v1/manga/search?q=$q&lang=$l")
        val arr = (res["items"] ?: res["results"]) as? JsonArray ?: return emptyList()
        return arr.mapNotNull(::parseMangaSeries)
    }

    suspend fun fetchMangaChapters(seriesId: String, language: String = "en"): List<MangaChapterItem> {
        ensureAttestedSession()
        val id = URLEncoder.encode(seriesId, "UTF-8")
        val res = requestRaw("GET", "/v1/manga/series/$id/chapters?lang=$language&limit=100")
        val arr = (res["chapters"] ?: res["items"]) as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            MangaChapterItem(
                id = o.str("id"),
                chapter = o.str("chapter").ifBlank { "?" },
                title = o.str("title"),
                language = o.str("language").ifBlank { language },
                pagesCount = o.int("pagesCount") ?: 0,
                readable = o.bool("readable") ?: true,
            )
        }
    }

    suspend fun fetchMangaChapterPages(chapterId: String): List<String> {
        ensureAttestedSession()
        val id = URLEncoder.encode(chapterId, "UTF-8")
        val res = requestRaw("GET", "/v1/manga/chapter/$id/pages")
        val arr = (res["pages"] ?: res["urls"]) as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            when (el) {
                is JsonPrimitive -> el.contentOrNull
                is JsonObject -> el.str("url").ifBlank { null }
                else -> null
            }
        }
    }

    suspend fun fetchMusicTracks(query: String = ""): List<MusicTrackItem> {
        ensureAttestedSession()
        val path = if (query.isBlank()) "/v1/music/home" else "/v1/music/search?q=${URLEncoder.encode(query, "UTF-8")}"
        val res = requestRaw("GET", path)
        val arr = (res["tracks"] ?: res["items"] ?: res["results"]) as? JsonArray ?: return emptyList()
        return arr.mapIndexedNotNull { idx, el ->
            val o = el as? JsonObject ?: return@mapIndexedNotNull null
            MusicTrackItem(
                id = o.str("id").ifBlank { "trk_$idx" },
                title = o.str("title").ifBlank { o.str("name") },
                artist = o.str("artist").ifBlank { o.str("artists") },
                artworkUrl = o.str("artworkUrl").ifBlank { o.str("coverUrl") },
                streamUrl = o.str("streamUrl").ifBlank { o.str("url") },
                durationSec = o.int("durationSec") ?: 0,
            )
        }
    }

    suspend fun fetchSportsMatches(): List<SportsMatchItem> {
        ensureAttestedSession()
        val res = requestRaw("GET", "/v1/sports/matches")
        val arr = (res["matches"] ?: res["live"] ?: res["items"]) as? JsonArray ?: return emptyList()
        return arr.mapIndexedNotNull { idx, el ->
            val o = el as? JsonObject ?: return@mapIndexedNotNull null
            SportsMatchItem(
                id = o.str("id").ifBlank { "sp_$idx" },
                title = o.str("title").ifBlank { "${o.str("homeTeam")} vs ${o.str("awayTeam")}".trim() },
                league = o.str("league"),
                status = o.str("status"),
                score = o.str("score"),
                kickoff = o.str("kickoff"),
                streamUrl = o.str("streamUrl"),
            )
        }
    }

    suspend fun fetchOriginals(): List<OriginalProductionItem> {
        ensureAttestedSession()
        val res = requestRaw("GET", "/v1/originals/home")
        val arr = (res["productions"] ?: res["items"]) as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            OriginalProductionItem(
                id = o.str("id"),
                title = o.str("title"),
                description = o.str("description"),
                posterUrl = o.str("posterUrl").ifBlank { o.str("coverUrl") },
                studioName = o.str("studioName"),
                streamUrl = o.str("streamUrl"),
                category = o.str("category"),
            )
        }
    }

    suspend fun fetchPartners(): List<PartnerItem> {
        ensureAttestedSession()
        val res = requestRaw("GET", "/v1/partners")
        val arr = res["partners"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            PartnerItem(
                id = o.str("id"),
                name = o.str("name"),
                shortDescription = o.str("shortDescription"),
                logoUrl = o.str("logoUrl"),
                coverUrl = o.str("coverUrl"),
                websiteUrl = o.str("websiteUrl"),
            )
        }
    }

    suspend fun fetchWindowsDevices(): List<WindowsDeviceItem> {
        ensureAttestedSession()
        val res = requestRaw("GET", "/v1/Windows/devices")
        val arr = res["devices"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            WindowsDeviceItem(
                sessionId = o.str("session_id").ifBlank { o.str("sessionId") },
                deviceId = o.str("device_id").ifBlank { o.str("deviceId") },
                attestationStatus = o.str("attestation_status"),
                ip = o.str("ip"),
                lastSeenMs = o.long("last_seen_ms") ?: 0L,
                revokedAtMs = o.long("revoked_at_ms"),
            )
        }
    }

    suspend fun revokeWindowsDevice(sessionId: String) {
        ensureAttestedSession()
        requestRaw("DELETE", "/v1/Windows/devices/${URLEncoder.encode(sessionId, "UTF-8")}")
    }

    suspend fun fetchHistory(): List<WatchHistoryItem> {
        ensureAttestedSession()
        val res = requestRaw("GET", "/v1/history")
        val arr = (res["history"] ?: res["items"]) as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            WatchHistoryItem(
                subjectId = o.str("subjectId").ifBlank { o.str("content_id") },
                title = o.str("title"),
                poster = o.str("poster"),
                episode = o.int("episode") ?: 1,
                season = o.int("season") ?: 1,
                positionMs = o.long("positionMs") ?: 0L,
                updatedAtMs = o.long("updated_at_ms") ?: 0L,
            )
        }
    }

    suspend fun upsertHistory(subjectId: String, title: String, poster: String, season: Int, episode: Int) {
        ensureAttestedSession()
        runCatching {
            requestRaw(
                "POST",
                "/v1/history",
                buildJsonObject {
                    put("subjectId", subjectId)
                    put("title", title)
                    put("poster", poster)
                    put("season", season)
                    put("episode", episode)
                },
            )
        }
    }

    suspend fun fetchWatchlist(): List<WatchlistItem> {
        ensureAttestedSession()
        val res = requestRaw("GET", "/v1/watchlist")
        val arr = (res["watchlist"] ?: res["items"]) as? JsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val o = el as? JsonObject ?: return@mapNotNull null
            WatchlistItem(
                subjectId = o.str("subjectId").ifBlank { o.str("content_id") },
                title = o.str("title"),
                poster = o.str("poster"),
                year = o.str("year"),
            )
        }
    }

    suspend fun addToWatchlist(subjectId: String, title: String, poster: String, year: String) {
        ensureAttestedSession()
        requestRaw(
            "POST",
            "/v1/watchlist",
            buildJsonObject {
                put("subjectId", subjectId)
                put("title", title)
                put("poster", poster)
                put("year", year)
            },
        )
    }

    suspend fun removeFromWatchlist(subjectId: String) {
        ensureAttestedSession()
        requestRaw("DELETE", "/v1/watchlist?subjectId=${URLEncoder.encode(subjectId, "UTF-8")}")
    }

    suspend fun requestAiSubtitle(title: String, streamUrl: String, language: String = "en"): String {
        ensureAttestedSession()
        val res = requestRaw(
            "POST",
            "/v1/subtitles/request",
            buildJsonObject {
                put("title", title)
                put("mediaUrl", streamUrl)
                put("language", language)
            },
        )
        if (res.bool("ok") != true) {
            throw IllegalStateException(res.str("error").ifBlank { "AI subtitle request failed" })
        }
        return res.str("jobId").ifBlank { res.str("status").ifBlank { "Requested" } }
    }

    private fun parseMediaCard(el: JsonElement): MediaCardItem? {
        val o = el as? JsonObject ?: return null
        val sid = o.str("subjectId").ifBlank { o.str("id") }
        val title = o.str("title")
        if (sid.isBlank() || title.isBlank()) return null
        return MediaCardItem(
            subjectId = sid,
            title = title,
            poster = o.obj("cover")?.str("url").orEmpty().ifBlank { o.str("coverUrl").ifBlank { o.str("poster") } },
            year = o.str("releaseDate").take(4),
            genre = o.str("genre"),
            subjectType = o.int("subjectType") ?: 1,
            score = o.str("imdbRatingValue"),
        )
    }

    private fun parseMangaSeries(el: JsonElement): MangaSeriesItem? {
        val o = el as? JsonObject ?: return null
        val id = o.str("id")
        val title = o.str("title")
        if (id.isBlank() || title.isBlank()) return null
        val langs = (o["languages"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList()
        return MangaSeriesItem(
            id = id,
            title = title,
            coverUrl = o.str("coverUrl").ifBlank { o.str("cover") },
            description = o.str("description"),
            status = o.str("status"),
            provider = o.str("provider"),
            languages = langs,
        )
    }
}

private fun JsonElement.objOrNull(): JsonObject? = this as? JsonObject
private fun JsonObject.obj(key: String): JsonObject? = this[key] as? JsonObject
private fun JsonObject.str(key: String): String = (this[key] as? JsonPrimitive)?.contentOrNull.orEmpty()
private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull
private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.longOrNull
private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull
