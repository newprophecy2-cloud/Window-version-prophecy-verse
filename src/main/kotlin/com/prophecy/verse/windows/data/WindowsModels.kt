package com.prophecy.verse.windows.data

import kotlinx.serialization.Serializable

@Serializable
data class WindowsPackageMeta(
    val arch: String = "x64",
    val installerType: String = "msi",
    val downloadUrl: String = "",
    val sha256: String = "",
    val fileSize: String = "",
    val msiUrl: String = "",
    val msiSha256: String = "",
    val msiFileSize: String = "",
    val exeUrl: String = "",
    val exeSha256: String = "",
    val exeFileSize: String = "",
    val publisherThumbprint: String = "",
)

@Serializable
data class WindowsUpdateCheckResponse(
    val ok: Boolean = false,
    val currentVersion: String = "1.0.0",
    val updateAvailable: Boolean = false,
    val forceUpdate: Boolean = false,
    val mandatoryUpdate: Boolean = false,
    val latestVersion: String = "1.0.0",
    val latestVersionCode: Int = 1,
    val minSupportedVersion: String = "1.0.0",
    val releaseDate: String = "",
    val updateTitle: String = "ProphecyVerse Windows Update",
    val changelog: String = "",
    val whatsNew: List<String> = emptyList(),
    val `package`: WindowsPackageMeta = WindowsPackageMeta(),
)

@Serializable
data class WindowsMaintenance(
    val enabled: Boolean = false,
    val message: String = "",
    val allowAdminBypass: Boolean = true,
)

@Serializable
data class WindowsFeatures(
    val homeDiscovery: Boolean = true,
    val search: Boolean = true,
    val anime: Boolean = true,
    val movies: Boolean = true,
    val kdrama: Boolean = true,
    val streamingPlayer: Boolean = true,
    val subtitles: Boolean = true,
    val videoDownloads: Boolean = true,
    val manga: Boolean = true,
    val mangaDownloads: Boolean = true,
    val music: Boolean = true,
    val sports: Boolean = true,
    val originals: Boolean = true,
    val contentStudio: Boolean = true,
    val partners: Boolean = true,
    val npVipRedeem: Boolean = true,
    val pointsAndRewards: Boolean = true,
    val dailyClaim: Boolean = true,
    val watchToEarn: Boolean = true,
    val adsEnabled: Boolean = false,
)

@Serializable
data class WindowsPublicConfig(
    val ok: Boolean = false,
    val appName: String = "ProphecyVerse",
    val appId: String = "com.prophecy.verse.windows",
    val latestVersion: String = "1.0.0",
    val maintenance: WindowsMaintenance = WindowsMaintenance(),
    val features: WindowsFeatures = WindowsFeatures(),
)

@Serializable
data class WindowsNoticeItem(
    val id: String = "",
    val title: String = "",
    val message: String = "",
    val severity: String = "info",
    val createdAtMs: Long = 0L,
)

@Serializable
data class MediaCardItem(
    val subjectId: String = "",
    val title: String = "",
    val poster: String = "",
    val year: String = "",
    val genre: String = "",
    val category: String = "",
    val subjectType: Int = 0,
    val score: String = "",
)

@Serializable
data class HomeSection(
    val title: String = "",
    val items: List<MediaCardItem> = emptyList(),
)

@Serializable
data class EpisodeEntry(
    val season: Int = 1,
    val episode: Int = 1,
    val title: String = "",
)

@Serializable
data class TitleDetailData(
    val subjectId: String = "",
    val title: String = "",
    val description: String = "",
    val poster: String = "",
    val year: String = "",
    val genre: String = "",
    val category: String = "",
    val subjectType: Int = 0,
    val episodes: List<EpisodeEntry> = emptyList(),
)

@Serializable
data class StreamSourceItem(
    val id: String = "",
    val url: String = "",
    val quality: String = "",
    val format: String = "",
    val size: String = "",
    val headers: Map<String, String> = emptyMap(),
)

@Serializable
data class SubtitleItem(
    val id: String = "",
    val language: String = "",
    val label: String = "",
    val url: String = "",
    val source: String = "",
)

@Serializable
data class MangaSeriesItem(
    val id: String = "",
    val title: String = "",
    val coverUrl: String = "",
    val description: String = "",
    val status: String = "",
    val provider: String = "",
    val languages: List<String> = emptyList(),
)

@Serializable
data class MangaChapterItem(
    val id: String = "",
    val chapter: String = "",
    val title: String = "",
    val language: String = "en",
    val pagesCount: Int = 0,
    val readable: Boolean = true,
)

@Serializable
data class MusicTrackItem(
    val id: String = "",
    val title: String = "",
    val artist: String = "",
    val artworkUrl: String = "",
    val streamUrl: String = "",
    val durationSec: Int = 0,
    val category: String = "",
)

@Serializable
data class SportsMatchItem(
    val id: String = "",
    val title: String = "",
    val league: String = "",
    val status: String = "",
    val score: String = "",
    val kickoff: String = "",
    val streamUrl: String = "",
)

@Serializable
data class OriginalProductionItem(
    val id: String = "",
    val title: String = "",
    val description: String = "",
    val posterUrl: String = "",
    val studioName: String = "",
    val streamUrl: String = "",
    val category: String = "",
)

@Serializable
data class PartnerItem(
    val id: String = "",
    val name: String = "",
    val shortDescription: String = "",
    val logoUrl: String = "",
    val coverUrl: String = "",
    val websiteUrl: String = "",
)

@Serializable
data class MembershipStatus(
    val uid: String = "",
    val email: String? = null,
    val displayName: String? = null,
    val isGuest: Boolean = true,
    val tier: String = "NORMAL",
    val status: String = "ACTIVE",
    val pointsBalance: Long = 0L,
    val accountCode: String = "",
)

@Serializable
data class LocalDownloadItem(
    val id: String,
    val kind: String, // "video" | "manga"
    val title: String,
    val subtitle: String,
    val localPath: String,
    val bytes: Long,
    val sha256: String,
    val createdAtMs: Long,
)

@Serializable
data class WatchHistoryItem(
    val subjectId: String = "",
    val title: String = "",
    val poster: String = "",
    val episode: Int = 1,
    val season: Int = 1,
    val positionMs: Long = 0L,
    val updatedAtMs: Long = 0L,
)

@Serializable
data class WatchlistItem(
    val subjectId: String = "",
    val title: String = "",
    val poster: String = "",
    val year: String = "",
)

@Serializable
data class WindowsDeviceItem(
    val sessionId: String = "",
    val deviceId: String = "",
    val attestationStatus: String = "",
    val ip: String = "",
    val lastSeenMs: Long = 0L,
    val revokedAtMs: Long? = null,
)
