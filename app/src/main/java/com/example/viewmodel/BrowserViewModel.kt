package com.example.viewmodel

import android.app.Application
import android.webkit.CookieManager
import android.webkit.WebStorage
import android.webkit.WebView
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.BookmarkSyncCodec
import com.example.data.BrowserRepository
import com.example.data.local.BookmarkEntity
import com.example.data.local.BrowserSettings
import com.example.data.local.DownloadEntity
import com.example.data.local.DownloadEngineMode
import com.example.data.local.HediDatabase
import com.example.data.local.HistoryEntity
import com.example.data.local.PreferencesRepository
import com.example.data.local.SearchEngine
import com.example.data.local.SiteShieldEntity
import com.example.data.local.ThemeMode
import com.example.engine.BrowserNotifications
import com.example.engine.ChromiumEngineHelper
import com.example.engine.DetectedMedia
import com.example.engine.DownloadAccelerator
import com.example.engine.FilterEngine
import com.example.engine.FilterListSubscription
import com.example.engine.InstalledChromiumInfo
import com.example.engine.LiveDownloadMetrics
import com.example.engine.LiveStreamStatus
import com.example.engine.ManifestProbeResult
import com.example.engine.MediaDetector
import com.example.engine.MediaKind
import com.example.engine.NativeDownloadBridge
import com.example.engine.NativeDownloadItem
import com.example.engine.ShieldsBlocker
import com.example.engine.StreamDownloader
import com.example.engine.StreamType
import com.example.engine.StreamVariant
import com.example.model.BrowserScreen
import com.example.model.BrowserTab
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.net.URLEncoder
import java.util.UUID

sealed interface BrowserCommand {
    data class LoadUrl(val tabId: String, val url: String) : BrowserCommand
    data class GoBack(val tabId: String) : BrowserCommand
    data class GoForward(val tabId: String) : BrowserCommand
    data class Reload(val tabId: String) : BrowserCommand
    data class Stop(val tabId: String) : BrowserCommand
    data class FindInPage(val tabId: String, val query: String) : BrowserCommand
    data class FindNext(val tabId: String, val forward: Boolean) : BrowserCommand
    data class ClearFind(val tabId: String) : BrowserCommand
    data class ScanMedia(val tabId: String) : BrowserCommand
    data class DestroyTab(val tabId: String) : BrowserCommand
    data class ApplyDesktopMode(val tabId: String, val desktop: Boolean) : BrowserCommand
}

class BrowserViewModel @JvmOverloads constructor(
    application: Application
) : AndroidViewModel(application) {

    private val db = HediDatabase.getInstance(application)
    private val prefs = PreferencesRepository(application)
    val repository = BrowserRepository(db, prefs)
    val notifications = BrowserNotifications(application)
    val accelerator = DownloadAccelerator(application, repository, notifications)
    val streamDownloader = StreamDownloader(application, repository, notifications)
    val nativeDownloader = NativeDownloadBridge(application)
    val filterEngine = FilterEngine(application)
    val chromiumInfo: InstalledChromiumInfo = ChromiumEngineHelper.inspectRuntime(application)

    val settings: StateFlow<BrowserSettings> = prefs.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), BrowserSettings())

    val bookmarks: StateFlow<List<BookmarkEntity>> = repository.bookmarks
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val history: StateFlow<List<HistoryEntity>> = repository.history
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val downloads: StateFlow<List<DownloadEntity>> = repository.downloads
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val nativeDownloads: StateFlow<List<NativeDownloadItem>> = nativeDownloader.items

    val siteShields: StateFlow<List<SiteShieldEntity>> = repository.siteShields
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyList())

    val filterSubscriptions: StateFlow<List<FilterListSubscription>> = filterEngine.subscriptions
    val totalActiveFilterRules: StateFlow<Int> = filterEngine.totalActiveRules

    private val _isUpdatingFilters = MutableStateFlow(false)
    val isUpdatingFilters: StateFlow<Boolean> = _isUpdatingFilters.asStateFlow()

    val liveDownloadMetrics: StateFlow<Map<String, LiveDownloadMetrics>> =
        combine(accelerator.liveMetrics, streamDownloader.liveMetrics) { a, s -> a + s }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), emptyMap())

    val streamStatuses: StateFlow<Map<String, LiveStreamStatus>> = streamDownloader.streamStatus

    val aggregateSpeed: StateFlow<Long> = combine(
        accelerator.aggregateSpeed,
        streamDownloader.liveMetrics
    ) { accelSpd, streamMap ->
        accelSpd + streamMap.values.sumOf { it.speedBytesPerSec }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000L), 0L)

    val speedSparkline: StateFlow<List<Long>> = accelerator.speedSparkline

    private val _probedVariants = MutableStateFlow<Map<String, ManifestProbeResult>>(emptyMap())
    val probedVariants: StateFlow<Map<String, ManifestProbeResult>> = _probedVariants.asStateFlow()

    private val _probingUrls = MutableStateFlow<Set<String>>(emptySet())
    val probingUrls: StateFlow<Set<String>> = _probingUrls.asStateFlow()

    init {
        ShieldsBlocker.attachEngine(filterEngine)
        viewModelScope.launch {
            prefs.settingsFlow.collect { s ->
                filterEngine.applyConfig(s.filterEnabledMap, s.customFilterRules)
            }
        }
    }

    private val initialTab = BrowserTab()
    private val _tabs = MutableStateFlow(listOf(initialTab))
    val tabs: StateFlow<List<BrowserTab>> = _tabs.asStateFlow()

    private val _activeTabId = MutableStateFlow(initialTab.id)
    val activeTabId: StateFlow<String> = _activeTabId.asStateFlow()

    private val _currentScreen = MutableStateFlow(BrowserScreen.BROWSER)
    val currentScreen: StateFlow<BrowserScreen> = _currentScreen.asStateFlow()

    private val _commands = MutableSharedFlow<BrowserCommand>(extraBufferCapacity = 32)
    val commands: SharedFlow<BrowserCommand> = _commands.asSharedFlow()

    private val _toastMessage = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val toastMessage: SharedFlow<String> = _toastMessage.asSharedFlow()

    private val _findInPageActive = MutableStateFlow(false)
    val findInPageActive: StateFlow<Boolean> = _findInPageActive.asStateFlow()

    private val _findMatchesText = MutableStateFlow("")
    val findMatchesText: StateFlow<String> = _findMatchesText.asStateFlow()

    private val _showMediaSheet = MutableStateFlow(false)
    val showMediaSheet: StateFlow<Boolean> = _showMediaSheet.asStateFlow()

    private val _showShieldsSheet = MutableStateFlow(false)
    val showShieldsSheet: StateFlow<Boolean> = _showShieldsSheet.asStateFlow()

    private var lastMediaNotifiedKey = ""

    fun activeTab(): BrowserTab {
        val currentList = _tabs.value
        return currentList.firstOrNull { it.id == _activeTabId.value } ?: currentList.first()
    }

    fun navigateToScreen(screen: BrowserScreen) {
        _currentScreen.value = screen
    }

    fun openMediaSheet(show: Boolean) {
        _showMediaSheet.value = show
    }

    fun openShieldsSheet(show: Boolean) {
        _showShieldsSheet.value = show
    }

    fun showToast(message: String) {
        if (message.isNotBlank()) _toastMessage.tryEmit(message)
    }

    fun setFindInPageActive(active: Boolean) {
        _findInPageActive.value = active
        if (!active) {
            _findMatchesText.value = ""
            _commands.tryEmit(BrowserCommand.ClearFind(_activeTabId.value))
        }
    }

    fun updateFindMatches(activeOrdinal: Int, count: Int) {
        _findMatchesText.value = if (count <= 0) "0/0" else "${activeOrdinal + 1}/$count"
    }

    fun findInPage(query: String) {
        if (query.isBlank()) {
            _findMatchesText.value = ""
            _commands.tryEmit(BrowserCommand.ClearFind(_activeTabId.value))
        } else {
            _commands.tryEmit(BrowserCommand.FindInPage(_activeTabId.value, query))
        }
    }

    fun findNext(forward: Boolean) {
        _commands.tryEmit(BrowserCommand.FindNext(_activeTabId.value, forward))
    }

    fun newTab(url: String = BrowserTab.HOME_URL, isIncognito: Boolean = false) {
        val tab = BrowserTab(
            id = UUID.randomUUID().toString(),
            title = if (isIncognito) "Tab Penyamaran" else "Tab Baru",
            url = url,
            isIncognito = isIncognito
        )
        _tabs.update { it + tab }
        _activeTabId.value = tab.id
        _currentScreen.value = BrowserScreen.BROWSER
        if (url != BrowserTab.HOME_URL) {
            _commands.tryEmit(BrowserCommand.LoadUrl(tab.id, url))
        }
    }

    fun selectTab(tabId: String) {
        if (_tabs.value.any { it.id == tabId }) {
            _activeTabId.value = tabId
            _currentScreen.value = BrowserScreen.BROWSER
        }
    }

    fun closeTab(tabId: String) {
        val target = _tabs.value.firstOrNull { it.id == tabId } ?: return
        _commands.tryEmit(BrowserCommand.DestroyTab(tabId))
        val remaining = _tabs.value.filterNot { it.id == tabId }
        if (remaining.isEmpty()) {
            val fresh = BrowserTab(isIncognito = false)
            _tabs.value = listOf(fresh)
            _activeTabId.value = fresh.id
        } else {
            _tabs.value = remaining
            if (_activeTabId.value == tabId) {
                val fallback = remaining.lastOrNull { it.isIncognito == target.isIncognito } ?: remaining.last()
                _activeTabId.value = fallback.id
            }
        }
        if (target.isIncognito && _tabs.value.none { it.isIncognito }) {
            clearIncognitoData()
        }
    }

    fun closeAllTabs(incognitoOnly: Boolean) {
        val toClose = _tabs.value.filter { it.isIncognito == incognitoOnly }
        toClose.forEach { _commands.tryEmit(BrowserCommand.DestroyTab(it.id)) }
        val remaining = _tabs.value.filterNot { it.isIncognito == incognitoOnly }
        if (remaining.isEmpty()) {
            val fresh = BrowserTab()
            _tabs.value = listOf(fresh)
            _activeTabId.value = fresh.id
        } else {
            _tabs.value = remaining
            if (remaining.none { it.id == _activeTabId.value }) {
                _activeTabId.value = remaining.last().id
            }
        }
        if (incognitoOnly) clearIncognitoData()
    }

    private fun clearIncognitoData() {
        runCatching {
            CookieManager.getInstance().flush()
            WebStorage.getInstance().deleteAllData()
        }
        _toastMessage.tryEmit("Data sesi penyamaran dibersihkan")
    }

    fun submitOmnibox(input: String, tabId: String = _activeTabId.value) {
        val resolved = resolveUrlOrSearch(input, settings.value.searchEngine)
        if (resolved == BrowserTab.HOME_URL) {
            updateTab(tabId) {
                it.copy(url = BrowserTab.HOME_URL, title = if (it.isIncognito) "Tab Penyamaran" else "Tab Baru", isLoading = false, progress = 0, detectedMedia = emptyList())
            }
            return
        }
        val upgraded = maybeUpgradeHttps(resolved)
        updateTab(tabId) {
            it.copy(
                url = upgraded,
                isLoading = true,
                progress = 10,
                isSecure = upgraded.startsWith("https://"),
                blockedAdsCount = 0,
                detectedMedia = emptyList(),
                mediaBannerDismissedForUrl = ""
            )
        }
        _currentScreen.value = BrowserScreen.BROWSER
        _commands.tryEmit(BrowserCommand.LoadUrl(tabId, upgraded))
    }

    private fun resolveUrlOrSearch(raw: String, engine: SearchEngine): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == BrowserTab.HOME_URL) return BrowserTab.HOME_URL
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
        val looksLikeDomain = !trimmed.contains(" ") && trimmed.contains(".") && trimmed.length >= 4
        return if (looksLikeDomain) {
            "https://$trimmed"
        } else {
            engine.queryUrl + URLEncoder.encode(trimmed, "UTF-8")
        }
    }

    private fun maybeUpgradeHttps(url: String): String {
        if (!url.startsWith("http://")) return url
        val host = ShieldsBlocker.extractHost(url)
        val shield = getEffectiveShield(host)
        return if (shield.shieldsEnabled && shield.upgradeHttps) {
            "https://" + url.removePrefix("http://")
        } else url
    }

    fun goHome() {
        val tabId = _activeTabId.value
        updateTab(tabId) {
            it.copy(
                url = BrowserTab.HOME_URL,
                title = if (it.isIncognito) "Tab Penyamaran" else "Tab Baru",
                isLoading = false,
                progress = 0,
                blockedAdsCount = 0,
                detectedMedia = emptyList(),
                mediaBannerDismissedForUrl = ""
            )
        }
        _currentScreen.value = BrowserScreen.BROWSER
    }

    fun goBack() {
        _commands.tryEmit(BrowserCommand.GoBack(_activeTabId.value))
    }

    fun goForward() {
        _commands.tryEmit(BrowserCommand.GoForward(_activeTabId.value))
    }

    fun reloadOrStop() {
        val tab = activeTab()
        if (tab.isLoading) {
            _commands.tryEmit(BrowserCommand.Stop(tab.id))
        } else if (!tab.isHome) {
            updateTab(tab.id) { it.copy(isLoading = true, progress = 12, detectedMedia = emptyList(), mediaBannerDismissedForUrl = "") }
            _commands.tryEmit(BrowserCommand.Reload(tab.id))
        }
    }

    fun toggleDesktopMode() {
        val tab = activeTab()
        val next = !tab.isDesktopMode
        updateTab(tab.id) { it.copy(isDesktopMode = next) }
        _commands.tryEmit(BrowserCommand.ApplyDesktopMode(tab.id, next))
        _toastMessage.tryEmit(if (next) "Mode situs desktop aktif" else "Mode seluler aktif")
    }

    fun triggerMediaRescan() {
        val tab = activeTab()
        if (!tab.isHome) {
            _commands.tryEmit(BrowserCommand.ScanMedia(tab.id))
            _toastMessage.tryEmit("Memindai media di halaman...")
        }
    }

    fun dismissMediaBannerForCurrentTab() {
        val tab = activeTab()
        updateTab(tab.id) { it.copy(mediaBannerDismissedForUrl = it.url) }
    }

    fun onPageStarted(tabId: String, url: String) {
        updateTab(tabId) {
            it.copy(
                url = url,
                isLoading = true,
                progress = 12,
                isSecure = url.startsWith("https://"),
                detectedMedia = if (it.url != url) emptyList() else it.detectedMedia
            )
        }
    }

    fun onPageFinished(tabId: String, url: String, title: String, canGoBack: Boolean, canGoForward: Boolean) {
        val tab = _tabs.value.firstOrNull { it.id == tabId } ?: return
        val safeTitle = title.ifBlank { ShieldsBlocker.extractHost(url).ifBlank { url } }
        updateTab(tabId) {
            it.copy(
                url = url,
                title = safeTitle,
                isLoading = false,
                progress = 100,
                canGoBack = canGoBack,
                canGoForward = canGoForward,
                isSecure = url.startsWith("https://")
            )
        }
        if (!tab.isIncognito && (url.startsWith("http://") || url.startsWith("https://"))) {
            viewModelScope.launch { repository.recordHistory(safeTitle, url) }
        }
    }

    fun onProgressChanged(tabId: String, progress: Int, canGoBack: Boolean, canGoForward: Boolean) {
        updateTab(tabId) {
            it.copy(
                progress = progress,
                isLoading = progress in 1..99,
                canGoBack = canGoBack,
                canGoForward = canGoForward
            )
        }
    }

    fun onTitleReceived(tabId: String, title: String) {
        if (title.isNotBlank()) {
            updateTab(tabId) { it.copy(title = title) }
        }
    }

    fun onAdBlocked(tabId: String) {
        updateTab(tabId) { it.copy(blockedAdsCount = it.blockedAdsCount + 1) }
        viewModelScope.launch { prefs.incrementBlockedStats(1L, 46_000L) }
    }

    fun onMediaDetected(tabId: String, items: List<DetectedMedia>) {
        if (items.isEmpty()) return
        var newlyAddedCount = 0
        var tabUrl = ""
        var tabTitle = ""
        updateTab(tabId) { tab ->
            tabUrl = tab.url
            tabTitle = tab.title
            val map = tab.detectedMedia.associateBy { it.url }.toMutableMap()
            items.forEach { incoming ->
                val existing = map[incoming.url]
                if (existing == null) {
                    map[incoming.url] = incoming
                    newlyAddedCount++
                } else {
                    // Upgrade metadata if incoming item carries richer resolution/encryption/streamType info
                    map[incoming.url] = existing.copy(
                        resolution = existing.resolution.ifBlank { incoming.resolution },
                        streamType = if (existing.streamType == StreamType.DIRECT) incoming.streamType else existing.streamType,
                        encryptionType = if (existing.encryptionType == com.example.engine.EncryptionType.NONE) incoming.encryptionType else existing.encryptionType,
                        cookies = existing.cookies.ifBlank { incoming.cookies },
                        referer = existing.referer.ifBlank { incoming.referer }
                    )
                }
            }
            if (newlyAddedCount == 0 && items.all { map[it.url] == tab.detectedMedia.firstOrNull { e -> e.url == it.url } }) {
                tab
            } else {
                // Prioritize DRM warnings, HLS/DASH streams, Videos, Audios, Embeds, Documents, Images
                val sorted = map.values.sortedWith(
                    compareBy<DetectedMedia> {
                        when {
                            it.streamType == StreamType.DRM_PROTECTED -> 0
                            it.streamType == StreamType.HLS_PLAYLIST -> 1
                            it.streamType == StreamType.DASH_MANIFEST -> 1
                            it.kind == MediaKind.VIDEO && it.streamType == StreamType.DIRECT -> 2
                            it.kind == MediaKind.AUDIO -> 3
                            it.streamType == StreamType.EMBED_IFRAME -> 4
                            it.kind == MediaKind.DOCUMENT -> 5
                            else -> 6
                        }
                    }
                ).take(60)
                tab.copy(detectedMedia = sorted)
            }
        }
        if (newlyAddedCount > 0 && tabId == _activeTabId.value && settings.value.mediaAutoNotify) {
            val currentMedia = _tabs.value.firstOrNull { it.id == tabId }?.detectedMedia.orEmpty()
            val notifyKey = "$tabUrl:${currentMedia.size}"
            if (notifyKey != lastMediaNotifiedKey) {
                lastMediaNotifiedKey = notifyKey
                val videoAudioCount = currentMedia.count { it.kind == MediaKind.VIDEO || it.kind == MediaKind.AUDIO }
                if (videoAudioCount > 0) {
                    notifications.notifyMediaDetected(videoAudioCount, tabTitle)
                } else {
                    notifications.notifyMediaDetected(currentMedia.size, tabTitle)
                }
            }
        }
    }

    fun probeMediaVariants(media: DetectedMedia) {
        if (media.url in _probingUrls.value) return
        viewModelScope.launch {
            _probingUrls.update { it + media.url }
            val result = com.example.engine.StreamManifestParser.probeMedia(media)
            _probedVariants.update { it + (media.url to result) }
            _probingUrls.update { it - media.url }
            // Update encryption badge on the tab item immediately if detected
            if (result.encryption != com.example.engine.EncryptionType.NONE) {
                updateTab(_activeTabId.value) { tab ->
                    tab.copy(
                        detectedMedia = tab.detectedMedia.map {
                            if (it.url == media.url) {
                                it.copy(
                                    encryptionType = result.encryption,
                                    durationSec = if (result.durationSec > 0) result.durationSec else it.durationSec,
                                    streamType = if (!result.encryption.isDownloadable) StreamType.DRM_PROTECTED else it.streamType
                                )
                            } else it
                        }
                    )
                }
            }
            if (result.message.isNotBlank() && result.variants.isEmpty()) {
                _toastMessage.tryEmit(result.message)
            }
        }
    }

    fun inspectManualMediaUrl(rawUrl: String) {
        val url = rawUrl.trim()
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            _toastMessage.tryEmit("Masukkan URL media yang valid (http/https)")
            return
        }
        val tab = activeTab()
        val cookies = runCatching { CookieManager.getInstance().getCookie(url).orEmpty() }.getOrDefault("")
        val detected = MediaDetector.sniffUrl(
            url = url,
            pageTitle = tab.title.ifBlank { "Media Kustom" },
            pageUrl = tab.url.takeIf { it.startsWith("http") }.orEmpty(),
            cookies = cookies,
            sourceTag = "manual"
        ) ?: DetectedMedia(
            url = url,
            title = MediaDetector.deriveFileName(url, "Media Kustom", "video/mp4"),
            kind = MediaKind.VIDEO,
            mimeType = "video/mp4",
            sourcePageUrl = tab.url,
            streamType = StreamType.DIRECT,
            referer = tab.url.takeIf { it.startsWith("http") }.orEmpty(),
            cookies = cookies,
            sourceTag = "manual"
        )
        onMediaDetected(tab.id, listOf(detected))
        if (detected.isPlaylistOrManifest) {
            probeMediaVariants(detected)
        }
        _toastMessage.tryEmit("Media ditambahkan ke daftar")
    }

    fun getEffectiveShield(host: String): SiteShieldEntity {
        val global = settings.value
        val custom = siteShields.value.firstOrNull { it.host.equals(host, ignoreCase = true) }
        return custom ?: SiteShieldEntity(
            host = host,
            shieldsEnabled = true,
            blockAds = global.globalBlockAds,
            upgradeHttps = global.globalUpgradeHttps,
            blockScripts = global.globalBlockScripts,
            blockThirdPartyCookies = global.globalBlockThirdPartyCookies
        )
    }

    fun updateSiteShield(updated: SiteShieldEntity) {
        viewModelScope.launch {
            repository.saveSiteShield(updated.copy(updatedAt = System.currentTimeMillis()))
            _commands.tryEmit(BrowserCommand.Reload(_activeTabId.value))
        }
    }

    fun toggleBookmarkForActiveTab() {
        val tab = activeTab()
        if (tab.isHome) {
            _toastMessage.tryEmit("Buka halaman web terlebih dahulu untuk disimpan")
            return
        }
        viewModelScope.launch {
            val added = repository.toggleBookmark(tab.title, tab.url)
            _toastMessage.tryEmit(if (added) "Disimpan ke Bookmark" else "Dihapus dari Bookmark")
        }
    }

    fun addManualBookmark(title: String, url: String, folder: String) {
        val normalized = if (url.startsWith("http://") || url.startsWith("https://")) url else "https://$url"
        viewModelScope.launch {
            repository.saveBookmark(BookmarkEntity(title = title.ifBlank { normalized }, url = normalized, folder = folder.ifBlank { "Umum" }))
            _toastMessage.tryEmit("Bookmark ditambahkan")
        }
    }

    fun deleteBookmark(id: Long) {
        viewModelScope.launch { repository.deleteBookmark(id) }
    }

    suspend fun exportBookmarksJson(): String {
        val list = repository.getAllBookmarks()
        prefs.markBookmarkSynced()
        return BookmarkSyncCodec.exportToJson(list)
    }

    suspend fun exportBookmarksHtml(): String {
        val list = repository.getAllBookmarks()
        prefs.markBookmarkSynced()
        return BookmarkSyncCodec.exportToHtml(list)
    }

    suspend fun generateSyncCode(): String {
        val list = repository.getAllBookmarks()
        prefs.markBookmarkSynced()
        return BookmarkSyncCodec.exportToSyncCode(list)
    }

    fun importBookmarksRaw(raw: String) {
        viewModelScope.launch {
            BookmarkSyncCodec.importFromAny(raw)
                .onSuccess { list ->
                    repository.importBookmarks(list)
                    _toastMessage.tryEmit("Sinkronisasi berhasil: ${list.size} bookmark diproses")
                }
                .onFailure { err ->
                    _toastMessage.tryEmit(err.message ?: "Gagal mengimpor bookmark")
                }
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            repository.clearHistory()
            _toastMessage.tryEmit("Riwayat penjelajahan dibersihkan")
        }
    }

    fun deleteHistoryItem(id: Long) {
        viewModelScope.launch { repository.deleteHistoryItem(id) }
    }

    fun startDownload(
        url: String,
        fileName: String? = null,
        mimeType: String = "application/octet-stream",
        threadCount: Int? = null,
        userAgent: String? = null,
        referer: String? = null,
        cookies: String? = null,
        engineModeOverride: DownloadEngineMode? = null
    ) {
        if (url.startsWith("drm://")) {
            _toastMessage.tryEmit("Video dilindungi DRM hardware dan tidak dapat diunduh")
            return
        }
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            _toastMessage.tryEmit("URL unduhan harus dimulai dengan http:// atau https://")
            return
        }
        val finalName = fileName?.ifBlank { null } ?: MediaDetector.deriveFileName(url, mimeType = mimeType)
        val safeReferer = referer?.ifBlank { null } ?: activeTab().url.takeIf { it.startsWith("http") }
        val safeCookies = cookies?.ifBlank { null }
            ?: runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()
        val threads = threadCount ?: settings.value.defaultThreads

        // Route HLS (.m3u8) playlists automatically through our AES-128 capable parallel StreamDownloader
        val lower = url.lowercase()
        val isHls = lower.contains(".m3u8") || mimeType.contains("mpegurl", ignoreCase = true)
        if (isHls) {
            val isAudio = mimeType.startsWith("audio/", true)
            streamDownloader.enqueueHlsStream(
                playlistUrl = url,
                fileName = finalName,
                isAudioOnly = isAudio,
                referer = safeReferer.orEmpty(),
                cookies = safeCookies.orEmpty(),
                userAgent = userAgent,
                threadCount = threads
            )
            _toastMessage.tryEmit("Mengunduh stream HLS ($threads thread + dukungan AES-128)...")
            return
        }

        val mode = engineModeOverride ?: settings.value.downloadEngineMode
        if (mode == DownloadEngineMode.NATIVE_SYSTEM) {
            val id = nativeDownloader.enqueue(
                url = url,
                fileName = finalName,
                mimeType = mimeType,
                userAgent = userAgent,
                referer = safeReferer,
                cookies = safeCookies
            )
            if (id != null) {
                _toastMessage.tryEmit("Mengunduh $finalName via Native DownloadManager")
            } else {
                accelerator.enqueue(url, finalName, mimeType, threads, userAgent, safeReferer, safeCookies)
                _toastMessage.tryEmit("Dialihkan ke Akselerator ($threads thread)")
            }
        } else {
            accelerator.enqueue(url, finalName, mimeType, threads, userAgent, safeReferer, safeCookies)
            _toastMessage.tryEmit("Mengunduh $finalName (${threads}x akselerator)")
        }
    }

    fun startVariantDownload(
        parent: DetectedMedia,
        variant: StreamVariant,
        threadCount: Int,
        engineMode: DownloadEngineMode
    ) {
        if (!variant.encryption.isDownloadable) {
            _toastMessage.tryEmit("Stream dilindungi ${variant.encryption.label} dan tidak dapat didekripsi")
            return
        }
        val safeBase = parent.fileName.substringBeforeLast('.')
        val suffix = variant.label.replace(Regex("[^a-zA-Z0-9]+"), "_").trim('_').take(24)
        val ext = when {
            variant.isAudioOnly -> if (variant.streamType == StreamType.HLS_PLAYLIST) "m4a" else "mp3"
            variant.streamType == StreamType.HLS_PLAYLIST -> "ts"
            else -> "mp4"
        }
        val name = "${safeBase}_${suffix}.$ext"
        if (variant.streamType == StreamType.HLS_PLAYLIST) {
            streamDownloader.enqueueHlsStream(
                playlistUrl = variant.url,
                fileName = name,
                isAudioOnly = variant.isAudioOnly,
                referer = parent.referer,
                cookies = parent.cookies,
                threadCount = threadCount
            )
            val encNote = if (variant.encryption == com.example.engine.EncryptionType.AES_128_HLS) " + dekripsi AES-128" else ""
            _toastMessage.tryEmit("Mengunduh ${variant.label}$encNote...")
        } else if (variant.isDash && variant.url == parent.url) {
            _toastMessage.tryEmit("Manifest DASH ini memakai segmen terpisah tanpa BaseURL langsung")
        } else {
            startDownload(
                url = variant.url,
                fileName = name,
                mimeType = variant.mimeType,
                threadCount = threadCount,
                referer = parent.referer,
                cookies = parent.cookies,
                engineModeOverride = engineMode
            )
        }
    }

    fun startDownloadAllDetected(
        items: List<DetectedMedia>,
        threadCount: Int,
        engineMode: DownloadEngineMode = settings.value.downloadEngineMode
    ) {
        val downloadable = items.filter { it.isDownloadable && it.streamType != StreamType.EMBED_IFRAME }
        if (downloadable.isEmpty()) {
            _toastMessage.tryEmit("Tidak ada media langsung yang dapat diunduh")
            return
        }
        downloadable.forEach { media ->
            startDownload(
                url = media.url,
                fileName = media.fileName,
                mimeType = media.mimeType,
                threadCount = threadCount,
                referer = media.referer,
                cookies = media.cookies,
                engineModeOverride = engineMode
            )
        }
        _showMediaSheet.value = false
        _toastMessage.tryEmit("${downloadable.size} media dikirim ke pengelola unduhan")
    }

    fun removeNativeDownload(id: Long) {
        nativeDownloader.remove(id)
        _toastMessage.tryEmit("Unduhan native dihapus")
    }

    fun refreshNativeDownloads() = nativeDownloader.refresh()

    fun pauseDownload(id: String) {
        if (streamDownloader.isActiveStream(id)) {
            streamDownloader.cancel(id)
        } else {
            accelerator.pause(id)
        }
    }

    fun resumeDownload(entity: DownloadEntity) {
        if (entity.url.contains(".m3u8", ignoreCase = true) || entity.mimeType.contains("mpegurl", ignoreCase = true)) {
            streamDownloader.enqueueHlsStream(
                playlistUrl = entity.url,
                fileName = entity.fileName,
                isAudioOnly = entity.mimeType.startsWith("audio/", true),
                threadCount = entity.threadCount
            )
        } else {
            accelerator.resume(entity)
        }
    }

    fun deleteDownload(entity: DownloadEntity, deleteFile: Boolean = true) {
        streamDownloader.cancel(entity.id)
        accelerator.delete(entity, deleteFile)
    }
    fun clearCompletedDownloads() {
        viewModelScope.launch {
            repository.clearCompletedDownloads()
            _toastMessage.tryEmit("Daftar unduhan selesai dibersihkan")
        }
    }

    fun exportToPublicDownloads(entity: DownloadEntity) {
        viewModelScope.launch {
            accelerator.exportToPublicDownloads(entity)
                .onSuccess { path -> _toastMessage.tryEmit("Tersimpan di $path") }
                .onFailure { err -> _toastMessage.tryEmit(err.message ?: "Gagal menyimpan file") }
        }
    }

    fun toggleFilterSubscription(id: String, enabled: Boolean) {
        viewModelScope.launch {
            prefs.setFilterSubscriptionEnabled(id, enabled)
            filterEngine.setSubscriptionEnabled(id, enabled)
            _toastMessage.tryEmit(if (enabled) "Daftar filter diaktifkan" else "Daftar filter dinonaktifkan")
        }
    }

    fun saveCustomFilterRules(rules: String) {
        viewModelScope.launch {
            prefs.setCustomFilterRules(rules)
            _toastMessage.tryEmit("Aturan filter kustom diterapkan")
        }
    }

    fun updateAllFilters() {
        if (_isUpdatingFilters.value) return
        viewModelScope.launch {
            _isUpdatingFilters.value = true
            val (ok, fail) = filterEngine.updateAllEnabledSubscriptions()
            _isUpdatingFilters.value = false
            _toastMessage.tryEmit(
                if (fail == 0) "Berhasil memperbarui $ok daftar filter Titanium/Brave"
                else "Selesai: $ok berhasil, $fail gagal (aturan bawaan tetap aktif)"
            )
        }
    }

    fun updateSingleFilter(id: String) {
        viewModelScope.launch {
            val ok = filterEngine.updateSingleSubscription(id)
            _toastMessage.tryEmit(
                if (ok) "Daftar filter diperbarui" else "Gagal memperbarui (memakai aturan bawaan)"
            )
        }
    }

    fun setSearchEngine(engine: SearchEngine) = viewModelScope.launch { prefs.setSearchEngine(engine) }
    fun setThemeMode(mode: ThemeMode) = viewModelScope.launch { prefs.setThemeMode(mode) }
    fun setDownloadEngineMode(mode: DownloadEngineMode) = viewModelScope.launch { prefs.setDownloadEngineMode(mode) }
    fun setDefaultThreads(threads: Int) = viewModelScope.launch { prefs.setDefaultThreads(threads) }
    fun setGlobalBlockAds(enabled: Boolean) = viewModelScope.launch { prefs.setGlobalBlockAds(enabled) }
    fun setGlobalUpgradeHttps(enabled: Boolean) = viewModelScope.launch { prefs.setGlobalUpgradeHttps(enabled) }
    fun setGlobalBlockScripts(enabled: Boolean) = viewModelScope.launch { prefs.setGlobalBlockScripts(enabled) }
    fun setGlobalBlockThirdPartyCookies(enabled: Boolean) = viewModelScope.launch { prefs.setGlobalBlockThirdPartyCookies(enabled) }
    fun setTitaniumAntiFingerprint(enabled: Boolean) = viewModelScope.launch { prefs.setTitaniumAntiFingerprint(enabled) }
    fun setMediaAutoNotify(enabled: Boolean) = viewModelScope.launch { prefs.setMediaAutoNotify(enabled) }

    fun clearAllBrowsingCache(webViewProvider: () -> WebView?) {
        runCatching {
            webViewProvider()?.clearCache(true)
            CookieManager.getInstance().removeAllCookies(null)
            WebStorage.getInstance().deleteAllData()
        }
        _toastMessage.tryEmit("Cache, cookie, dan penyimpanan web dibersihkan")
    }

    private fun updateTab(tabId: String, transform: (BrowserTab) -> BrowserTab) {
        _tabs.update { list ->
            list.map { if (it.id == tabId) transform(it) else it }
        }
    }
}
