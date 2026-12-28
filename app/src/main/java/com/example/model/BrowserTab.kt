package com.example.model

import com.example.engine.DetectedMedia
import java.util.UUID

enum class BrowserScreen {
    BROWSER,
    TABS,
    BOOKMARKS,
    HISTORY,
    DOWNLOADS,
    FILTERS,
    SETTINGS
}

data class BrowserTab(
    val id: String = UUID.randomUUID().toString(),
    val title: String = "Tab Baru",
    val url: String = HOME_URL,
    val isIncognito: Boolean = false,
    val isLoading: Boolean = false,
    val progress: Int = 0,
    val canGoBack: Boolean = false,
    val canGoForward: Boolean = false,
    val isDesktopMode: Boolean = false,
    val isSecure: Boolean = true,
    val blockedAdsCount: Int = 0,
    val detectedMedia: List<DetectedMedia> = emptyList(),
    val mediaBannerDismissedForUrl: String = ""
) {
    val isHome: Boolean get() = url.isBlank() || url == HOME_URL

    companion object {
        const val HOME_URL = "hedi://home"
    }
}

data class SpeedDialItem(
    val title: String,
    val url: String,
    val shortCode: String,
    val accentHex: Long
)

val DefaultSpeedDial = listOf(
    SpeedDialItem("Google", "https://www.google.com", "G", 0xFF4285F4),
    SpeedDialItem("YouTube", "https://m.youtube.com", "YT", 0xFFFF3344),
    SpeedDialItem("Wikipedia", "https://id.wikipedia.org", "W", 0xFF94A3B8),
    SpeedDialItem("Brave Search", "https://search.brave.com", "BR", 0xFFFB542B),
    SpeedDialItem("GitHub", "https://github.com", "GH", 0xFFCBD5E1),
    SpeedDialItem("Wikimedia", "https://commons.wikimedia.org", "WM", 0xFF00BFA6),
    SpeedDialItem("Pexels", "https://www.pexels.com", "PX", 0xFF05A081),
    SpeedDialItem("Archive.org", "https://archive.org", "IA", 0xFFD97706)
)
