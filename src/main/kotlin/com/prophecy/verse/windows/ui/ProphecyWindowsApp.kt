package com.prophecy.verse.windows.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.prophecy.verse.windows.data.*
import com.prophecy.verse.windows.player.DesktopMediaController
import com.prophecy.verse.windows.player.VlcjPlayerSurface
import com.prophecy.verse.windows.security.WindowsDpapiStore
import com.prophecy.verse.windows.update.WindowsUpdateManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private val BgDark = Color(0xFF0F1015)
private val SurfaceDark = Color(0xFF161820)
private val CardDark = Color(0xFF1B1E28)
private val AccentGreen = Color(0xFF00E599)
private val AccentPurple = Color(0xFF6440A4)

enum class WinNavTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Default.Home),
    ANIME("Anime", Icons.Default.Tv),
    MOVIES("Movies", Icons.Default.Movie),
    KDRAMA("K-Drama", Icons.Default.LocalFireDepartment),
    SEARCH("Search", Icons.Default.Search),
    MANGA("Manga", Icons.Default.MenuBook),
    MUSIC("Music", Icons.Default.MusicNote),
    SPORTS("Sports", Icons.Default.EmojiEvents),
    ORIGINALS("Originals", Icons.Default.AutoAwesome),
    PARTNERS("Partners", Icons.Default.Groups),
    LIBRARY("Library & History", Icons.Default.Bookmarks),
    DOWNLOADS("Downloads", Icons.Default.Download),
    ACCOUNT("Account & VIP", Icons.Default.Person),
    NOTICES("Notifications", Icons.Default.Notifications),
    SETTINGS("Settings", Icons.Default.Settings),
}

@Composable
fun ProphecyWindowsApp(onExitApp: () -> Unit) {
    val scope = rememberCoroutineScope()
    val api = remember { ProphecyWindowsApi() }
    val downloader = remember { WindowsDownloadManager() }
    val mediaController = remember { DesktopMediaController() }
    val audioController = remember { DesktopMediaController() }

    DisposableEffect(Unit) {
        onDispose {
            mediaController.release()
            audioController.release()
        }
    }

    var activeTab by remember { mutableStateOf(WinNavTab.HOME) }
    var publicConfig by remember { mutableStateOf(WindowsPublicConfig()) }
    var updateInfo by remember { mutableStateOf<WindowsUpdateCheckResponse?>(null) }
    var showUpdateDialog by remember { mutableStateOf(false) }
    var updateProgress by remember { mutableStateOf<Float?>(null) }
    var updateError by remember { mutableStateOf<String?>(null) }

    var membership by remember { mutableStateOf(MembershipStatus()) }
    var notices by remember { mutableStateOf<List<WindowsNoticeItem>>(emptyList()) }
    var homeSections by remember { mutableStateOf<List<HomeSection>>(emptyList()) }
    var homeLoading by remember { mutableStateOf(true) }
    var statusBanner by remember { mutableStateOf<String?>(null) }

    // Detail & Player state
    var selectedTitle by remember { mutableStateOf<TitleDetailData?>(null) }
    var activeStreamUrl by remember { mutableStateOf<String?>(null) }
    var activeStreamTitle by remember { mutableStateOf("") }
    var activeSubtitles by remember { mutableStateOf<List<SubtitleItem>>(emptyList()) }
    var activeSources by remember { mutableStateOf<List<StreamSourceItem>>(emptyList()) }

    // Background Music mini-player state
    var currentMusicTrack by remember { mutableStateOf<MusicTrackItem?>(null) }

    // Manga reader state
    var selectedManga by remember { mutableStateOf<MangaSeriesItem?>(null) }
    var mangaChapters by remember { mutableStateOf<List<MangaChapterItem>>(emptyList()) }
    var readingChapterPages by remember { mutableStateOf<List<String>>(emptyList()) }
    var readingChapterTitle by remember { mutableStateOf("") }

    var topSearchQuery by remember { mutableStateOf("") }
    var searchResults by remember { mutableStateOf<List<MediaCardItem>>(emptyList()) }
    var localDownloads by remember { mutableStateOf(downloader.listDownloads()) }

    LaunchedEffect(Unit) {
        scope.launch {
            runCatching { api.ensureAttestedSession() }
            runCatching { publicConfig = api.fetchWindowsPublicConfig() }
            runCatching {
                val up = api.checkWindowsUpdate()
                updateInfo = up
                if (up.updateAvailable || up.forceUpdate) showUpdateDialog = true
            }
            runCatching { membership = api.fetchMembership() }
            runCatching { notices = api.fetchWindowsNotices() }
            runCatching { homeSections = api.fetchHomeTab(0) }
            homeLoading = false
        }
    }

    fun openSubject(card: MediaCardItem) {
        scope.launch {
            statusBanner = "Loading ${card.title}..."
            runCatching {
                val det = api.fetchTitleDetail(card.subjectId)
                selectedTitle = det
                statusBanner = null
            }.onFailure {
                statusBanner = "Failed to load details: ${it.message}"
            }
        }
    }

    fun playEpisode(detail: TitleDetailData, ep: EpisodeEntry) {
        scope.launch {
            statusBanner = "Resolving stream for ${detail.title}..."
            runCatching {
                val sources = api.fetchPlaySources(detail.subjectId, ep.season, ep.episode)
                activeSources = sources
                val first = sources.firstOrNull()
                if (first != null) {
                    activeStreamUrl = first.url
                    activeStreamTitle = "${detail.title} — ${ep.title}"
                    activeSubtitles = runCatching { api.searchSubtitles(detail.title) }.getOrDefault(emptyList())
                    statusBanner = null
                } else {
                    statusBanner = "No playable source found for ${ep.title}"
                }
            }.onFailure {
                statusBanner = "Stream error: ${it.message}"
            }
        }
    }

    // Maintenance Lock Screen
    if (publicConfig.maintenance.enabled) {
        Box(Modifier.fillMaxSize().background(BgDark), contentAlignment = Alignment.Center) {
            Column(
                modifier = Modifier.widthIn(max = 460.dp).clip(RoundedCornerShape(16.dp)).background(SurfaceDark)
                    .border(1.dp, Color(0xFF2B2F3C), RoundedCornerShape(16.dp)).padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Default.Build, contentDescription = null, tint = AccentGreen, modifier = Modifier.size(40.dp))
                Spacer(Modifier.height(12.dp))
                Text("ProphecyVerse Windows Maintenance", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Spacer(Modifier.height(8.dp))
                Text(publicConfig.maintenance.message, color = Color(0xFFB4B8C4), fontSize = 13.sp)
            }
        }
        return
    }

    MaterialTheme(colorScheme = darkColorScheme(background = BgDark, surface = SurfaceDark, primary = AccentGreen)) {
        Column(Modifier.fillMaxSize().background(BgDark)) {
            // Top Header Bar
            Row(
                modifier = Modifier.fillMaxWidth().height(58.dp).background(SurfaceDark)
                    .border(1.dp, Color(0xFF222530)).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Image(
                    painter = painterResource("logo.jpg"),
                    contentDescription = "ProphecyVerse",
                    modifier = Modifier.size(32.dp).clip(RoundedCornerShape(8.dp)),
                    contentScale = ContentScale.Crop,
                )
                Text("ProphecyVerse", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)

                OutlinedTextField(
                    value = topSearchQuery,
                    onValueChange = { topSearchQuery = it },
                    placeholder = { Text("Search anime, movies, k-dramas...", fontSize = 12.sp) },
                    singleLine = true,
                    modifier = Modifier.weight(1f).height(44.dp),
                    trailingIcon = {
                        IconButton(onClick = {
                            if (topSearchQuery.isNotBlank()) {
                                activeTab = WinNavTab.SEARCH
                                scope.launch {
                                    runCatching { searchResults = api.searchCatalog(topSearchQuery) }
                                }
                            }
                        }) {
                            Icon(Icons.Default.Search, contentDescription = "Search", tint = AccentGreen)
                        }
                    },
                )

                AssistChip(
                    onClick = { activeTab = WinNavTab.ACCOUNT },
                    label = {
                        Text(
                            "${membership.tier} · ${membership.pointsBalance} pts",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    },
                    leadingIcon = { Icon(Icons.Default.WorkspacePremium, null, Modifier.size(16.dp), tint = AccentGreen) },
                )

                IconButton(onClick = { activeTab = WinNavTab.NOTICES }) {
                    BadgedBox(badge = { if (notices.isNotEmpty()) Badge { Text("${notices.size}") } }) {
                        Icon(Icons.Default.Notifications, contentDescription = "Notices", tint = Color.White)
                    }
                }
            }

            if (statusBanner != null) {
                Row(
                    Modifier.fillMaxWidth().background(Color(0xFF1E222E)).padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(statusBanner!!, color = AccentGreen, fontSize = 12.sp)
                    TextButton(onClick = { statusBanner = null }) { Text("Dismiss", fontSize = 11.sp) }
                }
            }

            // Main Split Area (Left Navigation Rail + Content Canvas)
            Row(Modifier.weight(1f).fillMaxWidth()) {
                LazyColumn(
                    modifier = Modifier.width(205.dp).fillMaxHeight().background(SurfaceDark)
                        .border(1.dp, Color(0xFF20232E)).padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(WinNavTab.entries) { tab ->
                        val selected = activeTab == tab && selectedTitle == null && activeStreamUrl == null
                        Row(
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                                .background(if (selected) AccentGreen.copy(alpha = 0.16f) else Color.Transparent)
                                .clickable {
                                    selectedTitle = null
                                    activeStreamUrl = null
                                    readingChapterPages = emptyList()
                                    activeTab = tab
                                }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                tab.icon,
                                contentDescription = tab.label,
                                tint = if (selected) AccentGreen else Color(0xFF9CA3AF),
                                modifier = Modifier.size(18.dp),
                            )
                            Text(
                                tab.label,
                                color = if (selected) Color.White else Color(0xFFD1D5DB),
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }

                // Main Content Viewport
                Box(Modifier.weight(1f).fillMaxHeight().padding(18.dp)) {
                    when {
                        activeStreamUrl != null -> {
                            PlayerView(
                                title = activeStreamTitle,
                                streamUrl = activeStreamUrl!!,
                                sources = activeSources,
                                subtitles = activeSubtitles,
                                controller = mediaController,
                                onSelectSource = { activeStreamUrl = it.url },
                                onBack = { activeStreamUrl = null },
                            )
                        }
                        selectedTitle != null -> {
                            DetailView(
                                detail = selectedTitle!!,
                                onBack = { selectedTitle = null },
                                onPlay = { ep -> playEpisode(selectedTitle!!, ep) },
                                onDownload = { ep ->
                                    scope.launch {
                                        statusBanner = "Downloading ${selectedTitle!!.title} ${ep.title}..."
                                        runCatching {
                                            val srcs = api.fetchPlaySources(selectedTitle!!.subjectId, ep.season, ep.episode)
                                            val url = srcs.firstOrNull()?.url ?: error("No downloadable source")
                                            downloader.downloadVideo(
                                                id = "${selectedTitle!!.subjectId}_s${ep.season}_e${ep.episode}",
                                                title = selectedTitle!!.title,
                                                subtitle = ep.title,
                                                url = url,
                                            )
                                            localDownloads = downloader.listDownloads()
                                            statusBanner = "Downloaded ${selectedTitle!!.title} (${ep.title})"
                                        }.onFailure {
                                            statusBanner = "Download failed: ${it.message}"
                                        }
                                    }
                                },
                            )
                        }
                        readingChapterPages.isNotEmpty() -> {
                            MangaReaderView(
                                title = readingChapterTitle,
                                pages = readingChapterPages,
                                onBack = { readingChapterPages = emptyList() },
                            )
                        }
                        else -> {
                            when (activeTab) {
                                WinNavTab.HOME -> HomeTabView(homeLoading, homeSections, ::openSubject)
                                WinNavTab.ANIME -> CategoryTabView("Anime", tabId = 2, api = api, onOpen = ::openSubject)
                                WinNavTab.MOVIES -> CategoryTabView("Movies", tabId = 1, api = api, onOpen = ::openSubject)
                                WinNavTab.KDRAMA -> CategoryTabView("K-Drama", tabId = 3, api = api, onOpen = ::openSubject)
                                WinNavTab.SEARCH -> SearchTabView(topSearchQuery, searchResults, onQueryChange = { topSearchQuery = it }, onSearch = {
                                    scope.launch { runCatching { searchResults = api.searchCatalog(topSearchQuery) } }
                                }, onOpen = ::openSubject)
                                WinNavTab.MANGA -> MangaTabView(
                                    api = api,
                                    selected = selectedManga,
                                    chapters = mangaChapters,
                                    onSelectSeries = { s ->
                                        selectedManga = s
                                        scope.launch {
                                            runCatching { mangaChapters = api.fetchMangaChapters(s.id, s.languages.firstOrNull() ?: "en") }
                                                .onFailure { statusBanner = "Manga chapters: ${it.message}" }
                                        }
                                    },
                                    onClearSeries = { selectedManga = null; mangaChapters = emptyList() },
                                    onReadChapter = { ch ->
                                        scope.launch {
                                            runCatching {
                                                readingChapterPages = api.fetchMangaChapterPages(ch.id)
                                                readingChapterTitle = "${selectedManga?.title.orEmpty()} — Ch. ${ch.chapter}"
                                            }.onFailure { statusBanner = "Chapter pages: ${it.message}" }
                                        }
                                    },
                                    onDownloadChapter = { ch ->
                                        scope.launch {
                                            runCatching {
                                                val pages = api.fetchMangaChapterPages(ch.id)
                                                downloader.downloadMangaChapter(ch.id, selectedManga?.title.orEmpty(), "Ch. ${ch.chapter}", pages)
                                                localDownloads = downloader.listDownloads()
                                                statusBanner = "Saved Chapter ${ch.chapter} offline"
                                            }.onFailure { statusBanner = "Manga download: ${it.message}" }
                                        }
                                    },
                                )
                                WinNavTab.MUSIC -> MusicTabView(api = api, onPlayTrack = { trk ->
                                    currentMusicTrack = trk
                                    if (trk.streamUrl.isNotBlank()) audioController.play(trk.streamUrl)
                                })
                                WinNavTab.SPORTS -> SportsTabView(api = api, onWatchStream = { title, url ->
                                    activeStreamTitle = title
                                    activeStreamUrl = url
                                })
                                WinNavTab.ORIGINALS -> OriginalsTabView(api = api, onWatch = { item ->
                                    if (item.streamUrl.isNotBlank()) {
                                        activeStreamTitle = item.title
                                        activeStreamUrl = item.streamUrl
                                    }
                                })
                                WinNavTab.PARTNERS -> PartnersTabView(api = api)
                                WinNavTab.LIBRARY -> LibraryTabView(api = api, onOpenSubject = { sid, title ->
                                    openSubject(MediaCardItem(subjectId = sid, title = title))
                                })
                                WinNavTab.DOWNLOADS -> DownloadsTabView(
                                    items = localDownloads,
                                    onPlayOffline = { d ->
                                        if (d.kind == "video") {
                                            activeStreamTitle = d.title
                                            activeStreamUrl = File(d.localPath).toURI().toString()
                                        } else {
                                            val imgs = File(d.localPath).listFiles()?.sortedBy { it.name }?.map { it.toURI().toString() }.orEmpty()
                                            readingChapterTitle = "${d.title} — ${d.subtitle}"
                                            readingChapterPages = imgs
                                        }
                                    },
                                    onDelete = { d ->
                                        downloader.deleteDownload(d.id)
                                        localDownloads = downloader.listDownloads()
                                    },
                                )
                                WinNavTab.ACCOUNT -> AccountTabView(
                                    membership = membership,
                                    onLogin = { email, pass ->
                                        scope.launch {
                                            runCatching { membership = api.login(email, pass); statusBanner = "Signed in" }
                                                .onFailure { statusBanner = it.message }
                                        }
                                    },
                                    onRegister = { email, pass, name ->
                                        scope.launch {
                                            runCatching { membership = api.register(email, pass, name); statusBanner = "Account created" }
                                                .onFailure { statusBanner = it.message }
                                        }
                                    },
                                    onLogout = {
                                        scope.launch { api.logout(); membership = api.fetchMembership() }
                                    },
                                    onDailyClaim = {
                                        scope.launch {
                                            runCatching { statusBanner = api.claimDailyReward(); membership = api.fetchMembership() }
                                                .onFailure { statusBanner = it.message }
                                        }
                                    },
                                    onRedeem = { code ->
                                        scope.launch {
                                            runCatching { statusBanner = api.redeemNpVipCode(code); membership = api.fetchMembership() }
                                                .onFailure { statusBanner = it.message }
                                        }
                                    },
                                )
                                WinNavTab.NOTICES -> NoticesTabView(notices)
                                WinNavTab.SETTINGS -> SettingsTabView(
                                    api = api,
                                    onCheckUpdates = {
                                        scope.launch {
                                            runCatching {
                                                val up = api.checkWindowsUpdate()
                                                updateInfo = up
                                                if (up.updateAvailable || up.forceUpdate) showUpdateDialog = true
                                                else statusBanner = "ProphecyVerse Windows v${ProphecyWindowsApi.APP_VERSION} is up to date."
                                            }.onFailure { statusBanner = "Update check failed: ${it.message}" }
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }

            // Persistent Background Music Mini-Player Bar
            currentMusicTrack?.let { trk ->
                Row(
                    modifier = Modifier.fillMaxWidth().height(54.dp).background(CardDark)
                        .border(1.dp, Color(0xFF282C3A)).padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Default.MusicNote, null, tint = AccentGreen)
                        Column {
                            Text(trk.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Text(trk.artist, color = Color(0xFF9CA3AF), fontSize = 11.sp)
                        }
                    }
                    Row {
                        IconButton(onClick = { audioController.togglePause() }) {
                            Icon(Icons.Default.Pause, "Pause/Play", tint = Color.White)
                        }
                        IconButton(onClick = { audioController.stop(); currentMusicTrack = null }) {
                            Icon(Icons.Default.Close, "Stop", tint = Color(0xFF9CA3AF))
                        }
                    }
                }
            }
        }

        // Independent Windows Update Dialog
        if (showUpdateDialog && updateInfo != null) {
            val up = updateInfo!!
            AlertDialog(
                onDismissRequest = { if (!up.mandatoryUpdate && updateProgress == null) showUpdateDialog = false },
                title = { Text(up.updateTitle.ifBlank { "ProphecyVerse Update Available" }, fontWeight = FontWeight.Bold) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Current: v${up.currentVersion}  →  New: v${up.latestVersion}", color = AccentGreen, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        if (up.releaseDate.isNotBlank()) Text("Release Date: ${up.releaseDate}", fontSize = 12.sp, color = Color(0xFF9CA3AF))
                        if (up.changelog.isNotBlank()) Text(up.changelog, fontSize = 12.sp)
                        updateProgress?.let { p ->
                            LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                            Text("Downloading installer: ${(p * 100).toInt()}%", fontSize = 11.sp)
                        }
                        updateError?.let { Text(it, color = Color(0xFFF87171), fontSize = 12.sp) }
                    }
                },
                confirmButton = {
                    Button(
                        enabled = updateProgress == null,
                        onClick = {
                            scope.launch {
                                updateError = null
                                updateProgress = 0f
                                runCatching {
                                    val file = WindowsUpdateManager.downloadAndVerifyInstaller(up) { p -> updateProgress = p }
                                    WindowsUpdateManager.launchInstallerAndExit(file, onExitApp)
                                }.onFailure {
                                    updateProgress = null
                                    updateError = it.message ?: "Update failed"
                                }
                            }
                        },
                    ) { Text("Update Now") }
                },
                dismissButton = if (!up.mandatoryUpdate) {
                    { TextButton(enabled = updateProgress == null, onClick = { showUpdateDialog = false }) { Text("Later") } }
                } else null,
            )
        }
    }
}

@Composable
private fun HomeTabView(loading: Boolean, sections: List<HomeSection>, onOpen: (MediaCardItem) -> Unit) {
    if (loading && sections.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = AccentGreen) }
        return
    }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(20.dp)) {
        items(sections) { sec ->
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(sec.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(sec.items) { card -> PosterCard(card, onOpen) }
                }
            }
        }
    }
}

@Composable
private fun CategoryTabView(title: String, tabId: Int, api: ProphecyWindowsApi, onOpen: (MediaCardItem) -> Unit) {
    var sections by remember(tabId) { mutableStateOf<List<HomeSection>>(emptyList()) }
    LaunchedEffect(tabId) { runCatching { sections = api.fetchHomeTab(tabId) } }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
        HomeTabView(sections.isEmpty(), sections, onOpen)
    }
}

@Composable
private fun SearchTabView(query: String, results: List<MediaCardItem>, onQueryChange: (String) -> Unit, onSearch: () -> Unit, onOpen: (MediaCardItem) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(value = query, onValueChange = onQueryChange, label = { Text("Search catalog") }, modifier = Modifier.weight(1f), singleLine = true)
            Button(onClick = onSearch) { Text("Search") }
        }
        LazyVerticalGrid(columns = GridCells.Adaptive(150.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(results) { card -> PosterCard(card, onOpen) }
        }
    }
}

@Composable
private fun PosterCard(card: MediaCardItem, onOpen: (MediaCardItem) -> Unit) {
    Column(
        modifier = Modifier.width(148.dp).clip(RoundedCornerShape(10.dp)).background(CardDark)
            .clickable { onOpen(card) }.padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        AsyncImage(
            model = card.poster,
            contentDescription = card.title,
            modifier = Modifier.fillMaxWidth().height(198.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF232634)),
            contentScale = ContentScale.Crop,
        )
        Text(card.title, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (card.year.isNotBlank()) Text(card.year, color = Color(0xFF9CA3AF), fontSize = 10.sp)
    }
}

@Composable
private fun DetailView(detail: TitleDetailData, onBack: () -> Unit, onPlay: (EpisodeEntry) -> Unit, onDownload: (EpisodeEntry) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        TextButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
            Spacer(Modifier.width(6.dp))
            Text("Back")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            AsyncImage(
                model = detail.poster,
                contentDescription = detail.title,
                modifier = Modifier.width(180.dp).height(260.dp).clip(RoundedCornerShape(12.dp)),
                contentScale = ContentScale.Crop,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(detail.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                Text("${detail.year} · ${detail.genre}", color = AccentGreen, fontSize = 12.sp)
                Text(detail.description, color = Color(0xFFD1D5DB), fontSize = 13.sp, maxLines = 5, overflow = TextOverflow.Ellipsis)
            }
        }
        Text("Episodes", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(detail.episodes) { ep ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CardDark).padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(ep.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { onPlay(ep) }) { Text("Play") }
                        OutlinedButton(onClick = { onDownload(ep) }) { Text("Download") }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlayerView(
    title: String,
    streamUrl: String,
    sources: List<StreamSourceItem>,
    subtitles: List<SubtitleItem>,
    controller: DesktopMediaController,
    onSelectSource: (StreamSourceItem) -> Unit,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var audioTracks by remember(streamUrl) { mutableStateOf(controller.audioTracks()) }
    var subTracks by remember(streamUrl) { mutableStateOf(controller.subtitleTracks()) }
    var activeSubLabel by remember(streamUrl) { mutableStateOf("None") }
    var subStatus by remember(streamUrl) { mutableStateOf<String?>(null) }
    var posMs by remember(streamUrl) { mutableStateOf(0L) }
    var durMs by remember(streamUrl) { mutableStateOf(0L) }
    var volume by remember { mutableStateOf(100f) }

    LaunchedEffect(streamUrl) {
        while (true) {
            posMs = controller.positionMs()
            durMs = controller.durationMs()
            delay(1000L)
        }
    }

    fun fmtMs(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val m = totalSec / 60L
        val s = totalSec % 60L
        return "%02d:%02d".format(m, s)
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
                Text(title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                sources.forEach { src ->
                    OutlinedButton(onClick = { onSelectSource(src) }) { Text(src.quality.ifBlank { "Stream" }, fontSize = 11.sp) }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color.Black)) {
            VlcjPlayerSurface(mrl = streamUrl, controller = controller)
        }
        if (durMs > 0L) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(fmtMs(posMs), color = Color.White, fontSize = 11.sp)
                Slider(
                    value = (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f),
                    onValueChange = { frac ->
                        val target = (frac * durMs).toLong()
                        posMs = target
                        controller.seekTo(target)
                    },
                    modifier = Modifier.weight(1f),
                )
                Text(fmtMs(durMs), color = Color(0xFF9CA3AF), fontSize = 11.sp)
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(onClick = { controller.togglePause() }) { Text("Play / Pause") }
            OutlinedButton(onClick = { controller.stop(); onBack() }) { Text("Stop", fontSize = 11.sp) }
            OutlinedButton(onClick = {
                audioTracks = controller.audioTracks()
                subTracks = controller.subtitleTracks()
            }) { Text("Refresh Tracks", fontSize = 11.sp) }
            Text("Vol", color = Color(0xFF9CA3AF), fontSize = 11.sp)
            Slider(
                value = volume,
                onValueChange = { v -> volume = v; controller.setVolume(v.toInt()) },
                valueRange = 0f..150f,
                modifier = Modifier.width(120.dp),
            )
            Text("Audio: ${audioTracks.size} · Sub: $activeSubLabel (${subtitles.size} online)", color = Color(0xFF9CA3AF), fontSize = 12.sp)
        }
        subStatus?.let { Text(it, color = AccentGreen, fontSize = 11.sp) }
        if (audioTracks.isNotEmpty() || subTracks.isNotEmpty() || subtitles.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(audioTracks) { trk ->
                    FilterChip(
                        selected = false,
                        onClick = { controller.setAudioTrack(trk.id()) },
                        label = { Text("Audio: ${trk.description()}", fontSize = 11.sp) },
                    )
                }
                items(subTracks) { sub ->
                    FilterChip(
                        selected = false,
                        onClick = {
                            controller.setSubtitleTrack(sub.id())
                            activeSubLabel = sub.description()
                        },
                        label = { Text("Sub: ${sub.description()}", fontSize = 11.sp) },
                    )
                }
                items(subtitles.take(8)) { sub ->
                    FilterChip(
                        selected = activeSubLabel == sub.label,
                        onClick = {
                            if (sub.url.isNotBlank()) {
                                scope.launch {
                                    subStatus = "Loading subtitle ${sub.label}..."
                                    runCatching {
                                        val subFile = File(WindowsDpapiStore.appDataDir(), "sub_active_${sub.id.hashCode()}.srt")
                                        withContext(Dispatchers.IO) { WindowsDownloadManager.downloadFile(sub.url, subFile) }
                                        controller.play(streamUrl, subFile)
                                        activeSubLabel = sub.label
                                        subStatus = "Loaded subtitle: ${sub.label}"
                                    }.onFailure {
                                        subStatus = "Subtitle load failed: ${it.message}"
                                    }
                                }
                            }
                        },
                        label = { Text("${sub.language.uppercase()}: ${sub.label}", fontSize = 11.sp) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MangaTabView(
    api: ProphecyWindowsApi,
    selected: MangaSeriesItem?,
    chapters: List<MangaChapterItem>,
    onSelectSeries: (MangaSeriesItem) -> Unit,
    onClearSeries: () -> Unit,
    onReadChapter: (MangaChapterItem) -> Unit,
    onDownloadChapter: (MangaChapterItem) -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var items by remember { mutableStateOf<List<MangaSeriesItem>>(emptyList()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { runCatching { items = api.fetchMangaHome("en") } }

    if (selected != null) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TextButton(onClick = onClearSeries) { Text("← Back to Manga") }
            Text(selected.title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(chapters) { ch ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(CardDark).padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Ch. ${ch.chapter} (${ch.language}) — ${ch.title.ifBlank { "Readable" }}", color = Color.White, fontSize = 12.sp)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { onReadChapter(ch) }) { Text("Read") }
                            OutlinedButton(onClick = { onDownloadChapter(ch) }) { Text("Download") }
                        }
                    }
                }
            }
        }
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(value = query, onValueChange = { query = it }, label = { Text("Search Manga") }, modifier = Modifier.weight(1f), singleLine = true)
            Button(onClick = { scope.launch { runCatching { items = api.searchManga(query, "en") } } }) { Text("Search") }
        }
        LazyVerticalGrid(columns = GridCells.Adaptive(150.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(items) { m ->
                Column(Modifier.clip(RoundedCornerShape(10.dp)).background(CardDark).clickable { onSelectSeries(m) }.padding(8.dp)) {
                    AsyncImage(model = m.coverUrl, contentDescription = m.title, modifier = Modifier.fillMaxWidth().height(190.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                    Spacer(Modifier.height(6.dp))
                    Text(m.title, color = Color.White, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun MangaReaderView(title: String, pages: List<String>, onBack: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Color.White) }
            Text(title, color = Color.White, fontWeight = FontWeight.Bold)
        }
        LazyColumn(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            items(pages) { pageUrl ->
                AsyncImage(model = pageUrl, contentDescription = "Manga Page", modifier = Modifier.widthIn(max = 820.dp).fillMaxWidth(), contentScale = ContentScale.FillWidth)
            }
        }
    }
}

@Composable
private fun MusicTabView(api: ProphecyWindowsApi, onPlayTrack: (MusicTrackItem) -> Unit) {
    var tracks by remember { mutableStateOf<List<MusicTrackItem>>(emptyList()) }
    LaunchedEffect(Unit) { runCatching { tracks = api.fetchMusicTracks() } }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text("Music & Background Playback", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
        items(tracks) { trk ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CardDark).clickable { onPlayTrack(trk) }.padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Text(trk.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text(trk.artist, color = Color(0xFF9CA3AF), fontSize = 11.sp)
                }
                Icon(Icons.Default.PlayArrow, "Play", tint = AccentGreen)
            }
        }
    }
}

@Composable
private fun SportsTabView(api: ProphecyWindowsApi, onWatchStream: (String, String) -> Unit) {
    var matches by remember { mutableStateOf<List<SportsMatchItem>>(emptyList()) }
    LaunchedEffect(Unit) { runCatching { matches = api.fetchSportsMatches() } }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text("Live Sports", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
        items(matches) { m ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CardDark).padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(m.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("${m.league} · ${m.status} ${m.score}", color = AccentGreen, fontSize = 11.sp)
                }
                if (m.streamUrl.isNotBlank()) Button(onClick = { onWatchStream(m.title, m.streamUrl) }) { Text("Watch") }
            }
        }
    }
}

@Composable
private fun OriginalsTabView(api: ProphecyWindowsApi, onWatch: (OriginalProductionItem) -> Unit) {
    var items by remember { mutableStateOf<List<OriginalProductionItem>>(emptyList()) }
    LaunchedEffect(Unit) { runCatching { items = api.fetchOriginals() } }
    LazyVerticalGrid(columns = GridCells.Adaptive(180.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(items) { o ->
            Column(Modifier.clip(RoundedCornerShape(10.dp)).background(CardDark).clickable { onWatch(o) }.padding(10.dp)) {
                AsyncImage(model = o.posterUrl, contentDescription = o.title, modifier = Modifier.fillMaxWidth().height(200.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                Spacer(Modifier.height(6.dp))
                Text(o.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp, maxLines = 1)
                Text(o.studioName, color = AccentGreen, fontSize = 11.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun PartnersTabView(api: ProphecyWindowsApi) {
    var partners by remember { mutableStateOf<List<PartnerItem>>(emptyList()) }
    LaunchedEffect(Unit) { runCatching { partners = api.fetchPartners() } }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("Partners & Collaborations", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
        if (partners.isEmpty()) item { Text("No active partners configured.", color = Color(0xFF9CA3AF), fontSize = 13.sp) }
        items(partners) { p ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CardDark).padding(14.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AsyncImage(model = p.logoUrl, contentDescription = p.name, modifier = Modifier.size(48.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                Column {
                    Text(p.name, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(p.shortDescription, color = Color(0xFFD1D5DB), fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun DownloadsTabView(items: List<LocalDownloadItem>, onPlayOffline: (LocalDownloadItem) -> Unit, onDelete: (LocalDownloadItem) -> Unit) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("Offline Downloads", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
        if (items.isEmpty()) item { Text("No offline downloads saved yet.", color = Color(0xFF9CA3AF), fontSize = 13.sp) }
        items(items) { d ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CardDark).padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(d.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    Text("${d.kind.uppercase()} · ${d.subtitle}", color = AccentGreen, fontSize = 11.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onPlayOffline(d) }) { Text("Open") }
                    OutlinedButton(onClick = { onDelete(d) }) { Text("Delete") }
                }
            }
        }
    }
}

@Composable
private fun AccountTabView(
    membership: MembershipStatus,
    onLogin: (String, String) -> Unit,
    onRegister: (String, String, String) -> Unit,
    onLogout: () -> Unit,
    onDailyClaim: () -> Unit,
    onRedeem: (String) -> Unit,
) {
    var email by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var redeemCode by remember { mutableStateOf("") }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.widthIn(max = 540.dp)) {
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CardDark).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Account Status", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text("UID: ${membership.uid.ifBlank { "Guest" }} · Tier: ${membership.tier} · Points: ${membership.pointsBalance}", color = AccentGreen, fontSize = 13.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(onClick = onDailyClaim) { Text("Daily Claim") }
                    if (!membership.isGuest) OutlinedButton(onClick = onLogout) { Text("Sign Out") }
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CardDark).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("NP-VIP / Redeem Code", color = Color.White, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = redeemCode, onValueChange = { redeemCode = it }, label = { Text("Enter Code") }, modifier = Modifier.weight(1f), singleLine = true)
                    Button(onClick = { onRedeem(redeemCode) }) { Text("Redeem") }
                }
            }
        }
        if (membership.isGuest) {
            item {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(CardDark).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Sign In or Create Account", color = Color.White, fontWeight = FontWeight.Bold)
                    OutlinedTextField(value = email, onValueChange = { email = it }, label = { Text("Email") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = pass, onValueChange = { pass = it }, label = { Text("Password") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Display Name (for Register)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = { onLogin(email, pass) }) { Text("Sign In") }
                        OutlinedButton(onClick = { onRegister(email, pass, name) }) { Text("Register") }
                    }
                }
            }
        }
    }
}

@Composable
private fun NoticesTabView(notices: List<WindowsNoticeItem>) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("Windows Notifications", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold) }
        if (notices.isEmpty()) item { Text("No active Windows notifications.", color = Color(0xFF9CA3AF)) }
        items(notices) { n ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CardDark).padding(14.dp)) {
                Text("[${n.severity.uppercase()}] ${n.title}", color = AccentGreen, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Spacer(Modifier.height(4.dp))
                Text(n.message, color = Color.White, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun LibraryTabView(api: ProphecyWindowsApi, onOpenSubject: (String, String) -> Unit) {
    var watchlist by remember { mutableStateOf<List<WatchlistItem>>(emptyList()) }
    var history by remember { mutableStateOf<List<WatchHistoryItem>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        runCatching { watchlist = api.fetchWatchlist() }
        runCatching { history = api.fetchHistory() }
        loading = false
    }

    if (loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = AccentGreen) }
        return
    }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item { Text("Watchlist / Favorites (${watchlist.size})", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold) }
        if (watchlist.isEmpty()) item { Text("No saved titles in your watchlist yet.", color = Color(0xFF9CA3AF), fontSize = 12.sp) }
        items(watchlist) { w ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CardDark).padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("${w.title} ${w.year}", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onOpenSubject(w.subjectId, w.title) }) { Text("Open") }
                    OutlinedButton(onClick = {
                        scope.launch {
                            runCatching { api.removeFromWatchlist(w.subjectId); watchlist = api.fetchWatchlist() }
                        }
                    }) { Text("Remove") }
                }
            }
        }
        item {
            Spacer(Modifier.height(8.dp))
            Text("Watch History (${history.size})", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        }
        if (history.isEmpty()) item { Text("No watch history recorded yet.", color = Color(0xFF9CA3AF), fontSize = 12.sp) }
        items(history) { h ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CardDark).padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(h.title.ifBlank { h.subjectId }, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Text("Season ${h.season} · Episode ${h.episode}", color = AccentGreen, fontSize = 11.sp)
                }
                Button(onClick = { onOpenSubject(h.subjectId, h.title) }) { Text("Resume") }
            }
        }
    }
}

@Composable
private fun SettingsTabView(api: ProphecyWindowsApi, onCheckUpdates: () -> Unit) {
    var devices by remember { mutableStateOf<List<WindowsDeviceItem>>(emptyList()) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { runCatching { devices = api.fetchWindowsDevices() } }

    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("ProphecyVerse Windows Settings", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Version: v${ProphecyWindowsApi.APP_VERSION} (${WindowsDpapiStore.currentArch})", color = Color(0xFFD1D5DB), fontSize = 13.sp)
                Text("Secure Storage: ${if (WindowsDpapiStore.isWindows) "Windows DPAPI" else "Portable Local Store"}", color = AccentGreen, fontSize = 12.sp)
                Text("App Data Directory: ${WindowsDpapiStore.appDataDir().absolutePath}", color = Color(0xFF9CA3AF), fontSize = 12.sp)
                Button(onClick = onCheckUpdates) { Text("Check for Windows Updates") }
            }
        }
        item {
            Spacer(Modifier.height(8.dp))
            Text("Linked Windows Devices (${devices.size})", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        items(devices) { d ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(CardDark).padding(12.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(d.deviceId.ifBlank { d.sessionId }, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text("${d.attestationStatus} · IP: ${d.ip}", color = Color(0xFF9CA3AF), fontSize = 11.sp)
                }
                if (d.revokedAtMs == null) {
                    OutlinedButton(onClick = {
                        scope.launch {
                            runCatching { api.revokeWindowsDevice(d.sessionId); devices = api.fetchWindowsDevices() }
                        }
                    }) { Text("Revoke") }
                } else {
                    Text("Revoked", color = Color(0xFFF87171), fontSize = 11.sp)
                }
            }
        }
    }
}
