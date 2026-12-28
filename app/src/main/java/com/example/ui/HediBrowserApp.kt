package com.example.ui

import android.Manifest
import android.content.Intent
import android.os.Build
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.FindInPage
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.ui.graphics.toArgb
import com.example.engine.ChromiumEngineHelper
import com.example.ui.screens.FilterListsScreen
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.R
import com.example.data.local.DownloadStatus
import com.example.data.local.ThemeMode
import com.example.engine.ShieldsBlocker
import com.example.model.BrowserScreen
import com.example.ui.components.DetectedMediaSheet
import com.example.ui.components.FloatingMediaNotification
import com.example.ui.components.HediBrandLoader
import com.example.ui.components.HediProgressRibbon
import com.example.ui.components.HediSplashOverlay
import com.example.ui.components.MediaRadarPulse
import com.example.ui.components.ShieldsBottomSheet
import com.example.ui.screens.BookmarksScreen
import com.example.ui.screens.BrowserWebViewHost
import com.example.ui.screens.DownloadsScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.NewTabHomeScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TabsSwitcherScreen
import com.example.ui.theme.HediBrowserTheme
import com.example.viewmodel.BrowserViewModel
import kotlinx.coroutines.delay

@Composable
fun HediBrowserApp(viewModel: BrowserViewModel) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current

    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val tabs by viewModel.tabs.collectAsStateWithLifecycle()
    val activeTabId by viewModel.activeTabId.collectAsStateWithLifecycle()
    val currentScreen by viewModel.currentScreen.collectAsStateWithLifecycle()
    val bookmarks by viewModel.bookmarks.collectAsStateWithLifecycle()
    val history by viewModel.history.collectAsStateWithLifecycle()
    val downloads by viewModel.downloads.collectAsStateWithLifecycle()
    val nativeDownloads by viewModel.nativeDownloads.collectAsStateWithLifecycle()
    val filterSubscriptions by viewModel.filterSubscriptions.collectAsStateWithLifecycle()
    val totalActiveFilterRules by viewModel.totalActiveFilterRules.collectAsStateWithLifecycle()
    val isUpdatingFilters by viewModel.isUpdatingFilters.collectAsStateWithLifecycle()
    val liveMetrics by viewModel.liveDownloadMetrics.collectAsStateWithLifecycle()
    val streamStatuses by viewModel.streamStatuses.collectAsStateWithLifecycle()
    val aggregateSpeed by viewModel.aggregateSpeed.collectAsStateWithLifecycle()
    val speedSparkline by viewModel.speedSparkline.collectAsStateWithLifecycle()
    val probedVariants by viewModel.probedVariants.collectAsStateWithLifecycle()
    val probingUrls by viewModel.probingUrls.collectAsStateWithLifecycle()
    val findActive by viewModel.findInPageActive.collectAsStateWithLifecycle()
    val findMatchesText by viewModel.findMatchesText.collectAsStateWithLifecycle()
    val showMediaSheet by viewModel.showMediaSheet.collectAsStateWithLifecycle()
    val showShieldsSheet by viewModel.showShieldsSheet.collectAsStateWithLifecycle()

    val activeTab = tabs.firstOrNull { it.id == activeTabId } ?: tabs.first()
    val isDark = when (settings.themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    val webViewPool = remember { mutableStateMapOf<String, WebView>() }
    val snackbarHostState = remember { SnackbarHostState() }
    val omniboxFocus = remember { FocusRequester() }
    var omniboxText by remember { mutableStateOf("") }
    var isEditingOmnibox by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showSplash by remember { mutableStateOf(true) }

    val notifLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* handled gracefully */ }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        delay(1050L)
        showSplash = false
    }

    LaunchedEffect(viewModel) {
        viewModel.toastMessage.collect { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    LaunchedEffect(activeTab.url, isEditingOmnibox) {
        if (!isEditingOmnibox) {
            omniboxText = if (activeTab.isHome) "" else activeTab.url
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewPool.values.forEach { runCatching { it.destroy() } }
            webViewPool.clear()
        }
    }

    val activeDownloadsCount = remember(downloads, nativeDownloads) {
        downloads.count {
            it.status == DownloadStatus.DOWNLOADING.name ||
                it.status == DownloadStatus.PROBING.name ||
                it.status == DownloadStatus.QUEUED.name
        } + nativeDownloads.count { it.isActive }
    }
    val isCurrentBookmarked = remember(bookmarks, activeTab.url) {
        !activeTab.isHome && bookmarks.any { it.url == activeTab.url }
    }

    HediBrowserTheme(darkTheme = isDark, isIncognito = activeTab.isIncognito) {
        Box(modifier = Modifier.fillMaxSize()) {
            when (currentScreen) {
                BrowserScreen.TABS -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .statusBarsPadding()
                            .navigationBarsPadding()
                    ) {
                        TabsSwitcherScreen(
                            tabs = tabs,
                            activeTabId = activeTab.id,
                            onSelectTab = { viewModel.selectTab(it) },
                            onCloseTab = { viewModel.closeTab(it) },
                            onNewTab = { incognito -> viewModel.newTab(isIncognito = incognito) },
                            onCloseAll = { incognito -> viewModel.closeAllTabs(incognito) },
                            onBack = { viewModel.navigateToScreen(BrowserScreen.BROWSER) }
                        )
                    }
                }
                BrowserScreen.BOOKMARKS -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .statusBarsPadding()
                            .navigationBarsPadding()
                    ) {
                        BookmarksScreen(
                            bookmarks = bookmarks,
                            lastSyncAt = settings.lastBookmarkSyncAt,
                            onOpenUrl = { url -> viewModel.submitOmnibox(url) },
                            onAddBookmark = { t, u, f -> viewModel.addManualBookmark(t, u, f) },
                            onDeleteBookmark = { viewModel.deleteBookmark(it) },
                            onExportJson = { viewModel.exportBookmarksJson() },
                            onExportHtml = { viewModel.exportBookmarksHtml() },
                            onGenerateSyncCode = { viewModel.generateSyncCode() },
                            onImportRaw = { viewModel.importBookmarksRaw(it) },
                            onShowMessage = { msg -> viewModel.showToast(msg) },
                            onBack = { viewModel.navigateToScreen(BrowserScreen.BROWSER) }
                        )
                    }
                }
                BrowserScreen.HISTORY -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .statusBarsPadding()
                            .navigationBarsPadding()
                    ) {
                        HistoryScreen(
                            history = history,
                            onOpenUrl = { url -> viewModel.submitOmnibox(url) },
                            onDeleteItem = { viewModel.deleteHistoryItem(it) },
                            onClearAll = { viewModel.clearHistory() },
                            onBack = { viewModel.navigateToScreen(BrowserScreen.BROWSER) }
                        )
                    }
                }
                BrowserScreen.DOWNLOADS -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .statusBarsPadding()
                            .navigationBarsPadding()
                    ) {
                        DownloadsScreen(
                            downloads = downloads,
                            nativeDownloads = nativeDownloads,
                            liveMetrics = liveMetrics,
                            streamStatuses = streamStatuses,
                            aggregateSpeed = aggregateSpeed,
                            speedSparkline = speedSparkline,
                            defaultThreads = settings.defaultThreads,
                            defaultEngineMode = settings.downloadEngineMode,
                            onAddManualDownload = { url, name, threads, engineMode ->
                                viewModel.startDownload(url, name.ifBlank { null }, threadCount = threads, engineModeOverride = engineMode)
                            },
                            onPause = { viewModel.pauseDownload(it) },
                            onResume = { viewModel.resumeDownload(it) },
                            onDelete = { viewModel.deleteDownload(it) },
                            onRemoveNative = { viewModel.removeNativeDownload(it) },
                            onGetNativeUri = { viewModel.nativeDownloader.getOpenableUri(it) },
                            onClearCompleted = { viewModel.clearCompletedDownloads() },
                            onExportPublic = { viewModel.exportToPublicDownloads(it) },
                            onShowMessage = { msg -> viewModel.showToast(msg) },
                            onBack = { viewModel.navigateToScreen(BrowserScreen.BROWSER) }
                        )
                    }
                }
                BrowserScreen.FILTERS -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .statusBarsPadding()
                            .navigationBarsPadding()
                    ) {
                        FilterListsScreen(
                            subscriptions = filterSubscriptions,
                            totalActiveRules = totalActiveFilterRules,
                            customRules = settings.customFilterRules,
                            isUpdatingAll = isUpdatingFilters,
                            onToggleSubscription = { id, enabled -> viewModel.toggleFilterSubscription(id, enabled) },
                            onUpdateAll = { viewModel.updateAllFilters() },
                            onUpdateOne = { viewModel.updateSingleFilter(it) },
                            onSaveCustomRules = { viewModel.saveCustomFilterRules(it) },
                            onBack = { viewModel.navigateToScreen(BrowserScreen.BROWSER) }
                        )
                    }
                }
                BrowserScreen.SETTINGS -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .statusBarsPadding()
                            .navigationBarsPadding()
                    ) {
                        SettingsScreen(
                            settings = settings,
                            chromiumInfo = viewModel.chromiumInfo,
                            totalActiveFilterRules = totalActiveFilterRules,
                            onSearchEngineChange = { viewModel.setSearchEngine(it) },
                            onThemeModeChange = { viewModel.setThemeMode(it) },
                            onDownloadEngineModeChange = { viewModel.setDownloadEngineMode(it) },
                            onDefaultThreadsChange = { viewModel.setDefaultThreads(it) },
                            onGlobalBlockAdsChange = { viewModel.setGlobalBlockAds(it) },
                            onGlobalUpgradeHttpsChange = { viewModel.setGlobalUpgradeHttps(it) },
                            onGlobalBlockScriptsChange = { viewModel.setGlobalBlockScripts(it) },
                            onGlobalBlock3pCookiesChange = { viewModel.setGlobalBlockThirdPartyCookies(it) },
                            onTitaniumAntiFingerprintChange = { viewModel.setTitaniumAntiFingerprint(it) },
                            onMediaAutoNotifyChange = { viewModel.setMediaAutoNotify(it) },
                            onOpenFilterManager = { viewModel.navigateToScreen(BrowserScreen.FILTERS) },
                            onClearCache = { viewModel.clearAllBrowsingCache { webViewPool[activeTab.id] } },
                            onBack = { viewModel.navigateToScreen(BrowserScreen.BROWSER) }
                        )
                    }
                }
                BrowserScreen.BROWSER -> {
                    BackHandler(enabled = !activeTab.isHome || findActive) {
                        if (findActive) viewModel.setFindInPageActive(false)
                        else viewModel.goBack()
                    }

                    Scaffold(
                        containerColor = MaterialTheme.colorScheme.background,
                        contentWindowInsets = WindowInsets(0, 0, 0, 0),
                        topBar = {
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                tonalElevation = 4.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.statusBarsPadding()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 6.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        // Omnibox Pill
                                        Surface(
                                            shape = RoundedCornerShape(26.dp),
                                            color = MaterialTheme.colorScheme.surfaceVariant,
                                            border = BorderStroke(
                                                1.dp,
                                                if (isEditingOmnibox) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.outlineVariant
                                            ),
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(46.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .padding(start = 12.dp, end = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    imageVector = when {
                                                        activeTab.isIncognito -> Icons.Rounded.VisibilityOff
                                                        activeTab.isHome -> Icons.Rounded.Search
                                                        activeTab.isSecure -> Icons.Rounded.Lock
                                                        else -> Icons.Rounded.Public
                                                    },
                                                    contentDescription = null,
                                                    tint = when {
                                                        activeTab.isIncognito -> MaterialTheme.colorScheme.primary
                                                        activeTab.isSecure && !activeTab.isHome -> MaterialTheme.colorScheme.primary
                                                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                                                    },
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Spacer(modifier = Modifier.width(8.dp))
                                                Box(
                                                    modifier = Modifier.weight(1f),
                                                    contentAlignment = Alignment.CenterStart
                                                ) {
                                                    if (omniboxText.isEmpty()) {
                                                        Text(
                                                            text = "Cari atau ketik URL...",
                                                            style = MaterialTheme.typography.bodyMedium,
                                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                            maxLines = 1
                                                        )
                                                    }
                                                    BasicTextField(
                                                        value = omniboxText,
                                                        onValueChange = { omniboxText = it },
                                                        singleLine = true,
                                                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                                                            color = MaterialTheme.colorScheme.onBackground
                                                        ),
                                                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                                                        keyboardActions = KeyboardActions(
                                                            onGo = {
                                                                val q = omniboxText
                                                                isEditingOmnibox = false
                                                                focusManager.clearFocus()
                                                                viewModel.submitOmnibox(q)
                                                            }
                                                        ),
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .focusRequester(omniboxFocus)
                                                            .onFocusChanged { state ->
                                                                isEditingOmnibox = state.isFocused
                                                                if (state.isFocused && !activeTab.isHome) {
                                                                    omniboxText = activeTab.url
                                                                }
                                                            }
                                                            .testTag("omnibox_input")
                                                    )
                                                }
                                                if (isEditingOmnibox && omniboxText.isNotEmpty()) {
                                                    IconButton(onClick = { omniboxText = "" }) {
                                                        Icon(Icons.Rounded.Close, stringResource(R.string.cd_clear), Modifier.size(18.dp))
                                                    }
                                                } else if (!activeTab.isHome) {
                                                    IconButton(onClick = { viewModel.reloadOrStop() }) {
                                                        Icon(
                                                            imageVector = if (activeTab.isLoading) Icons.Rounded.Close else Icons.Rounded.Refresh,
                                                            contentDescription = stringResource(if (activeTab.isLoading) R.string.cd_stop else R.string.cd_reload),
                                                            modifier = Modifier.size(18.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        // Brave-style Shields badge button
                                        Box(contentAlignment = Alignment.Center) {
                                            IconButton(
                                                onClick = { viewModel.openShieldsSheet(true) },
                                                modifier = Modifier.testTag("shields_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.Shield,
                                                    contentDescription = stringResource(R.string.cd_shields),
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            }
                                            if (activeTab.blockedAdsCount > 0) {
                                                Box(
                                                    modifier = Modifier
                                                        .align(Alignment.TopEnd)
                                                        .offset(x = (-4).dp, y = 4.dp)
                                                        .clip(CircleShape)
                                                        .background(MaterialTheme.colorScheme.error)
                                                        .padding(horizontal = 4.dp, vertical = 1.dp)
                                                ) {
                                                    Text(
                                                        text = activeTab.blockedAdsCount.coerceAtMost(99).toString(),
                                                        color = MaterialTheme.colorScheme.onError,
                                                        fontSize = 9.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                            }
                                        }

                                        // Dedicated Media Download Quick Button with radar pulse!
                                        if (!activeTab.isHome) {
                                            val hasMedia = activeTab.detectedMedia.isNotEmpty()
                                            Box(contentAlignment = Alignment.Center) {
                                                MediaRadarPulse(
                                                    active = hasMedia,
                                                    modifier = Modifier.size(44.dp)
                                                )
                                                IconButton(
                                                    onClick = {
                                                        if (hasMedia) viewModel.openMediaSheet(true)
                                                        else viewModel.triggerMediaRescan()
                                                    },
                                                    modifier = Modifier.testTag("media_detect_button")
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Download,
                                                        contentDescription = stringResource(R.string.cd_media_download),
                                                        tint = if (hasMedia) MaterialTheme.colorScheme.primary
                                                        else MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.size(22.dp)
                                                    )
                                                }
                                                if (hasMedia) {
                                                    Box(
                                                        modifier = Modifier
                                                            .align(Alignment.TopEnd)
                                                            .offset(x = (-4).dp, y = 4.dp)
                                                            .clip(CircleShape)
                                                            .background(MaterialTheme.colorScheme.primary)
                                                            .padding(horizontal = 4.dp, vertical = 1.dp)
                                                    ) {
                                                        Text(
                                                            text = activeTab.detectedMedia.size.coerceAtMost(99).toString(),
                                                            color = MaterialTheme.colorScheme.onPrimary,
                                                            fontSize = 9.sp,
                                                            fontWeight = FontWeight.Bold
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    // Find in page strip
                                    AnimatedVisibility(visible = findActive) {
                                        var findQuery by remember { mutableStateOf("") }
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            OutlinedTextField(
                                                value = findQuery,
                                                onValueChange = {
                                                    findQuery = it
                                                    viewModel.findInPage(it)
                                                },
                                                placeholder = { Text("Cari di halaman...") },
                                                singleLine = true,
                                                modifier = Modifier.weight(1f)
                                            )
                                            if (findMatchesText.isNotEmpty()) {
                                                Text(
                                                    text = findMatchesText,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    modifier = Modifier.padding(horizontal = 6.dp)
                                                )
                                            }
                                            IconButton(onClick = { viewModel.findNext(false) }) {
                                                Icon(Icons.Rounded.KeyboardArrowUp, "Sebelumnya")
                                            }
                                            IconButton(onClick = { viewModel.findNext(true) }) {
                                                Icon(Icons.Rounded.KeyboardArrowDown, "Berikutnya")
                                            }
                                            IconButton(onClick = { viewModel.setFindInPageActive(false) }) {
                                                Icon(Icons.Rounded.Close, "Tutup pencarian")
                                            }
                                        }
                                    }

                                    // Silky animated loading ribbon
                                    HediProgressRibbon(
                                        progress = activeTab.progress,
                                        visible = activeTab.isLoading
                                    )
                                }
                            }
                        },
                        bottomBar = {
                            Surface(
                                color = MaterialTheme.colorScheme.surface,
                                tonalElevation = 6.dp,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .navigationBarsPadding()
                                        .height(58.dp)
                                        .padding(horizontal = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(
                                        onClick = { viewModel.goBack() },
                                        enabled = activeTab.canGoBack || !activeTab.isHome,
                                        modifier = Modifier.testTag("nav_back")
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.cd_back))
                                    }
                                    IconButton(
                                        onClick = { viewModel.goForward() },
                                        enabled = activeTab.canGoForward,
                                        modifier = Modifier.testTag("nav_forward")
                                    ) {
                                        Icon(Icons.AutoMirrored.Rounded.ArrowForward, stringResource(R.string.cd_forward))
                                    }
                                    IconButton(
                                        onClick = { viewModel.goHome() },
                                        modifier = Modifier.testTag("nav_home")
                                    ) {
                                        Icon(Icons.Rounded.Home, stringResource(R.string.cd_home))
                                    }

                                    // Chrome-style Tab Count Badge Button
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .clickable { viewModel.navigateToScreen(BrowserScreen.TABS) }
                                            .testTag("nav_tabs"),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(24.dp)
                                                .border(
                                                    width = 1.8.dp,
                                                    color = MaterialTheme.colorScheme.onSurface,
                                                    shape = RoundedCornerShape(6.dp)
                                                ),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = if (tabs.size > 99) "∞" else tabs.size.toString(),
                                                style = MaterialTheme.typography.labelMedium.copy(
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 11.sp
                                                ),
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }

                                    // Downloads Accelerator button with active badge
                                    Box(contentAlignment = Alignment.Center) {
                                        IconButton(
                                            onClick = { viewModel.navigateToScreen(BrowserScreen.DOWNLOADS) },
                                            modifier = Modifier.testTag("nav_downloads")
                                        ) {
                                            Icon(
                                                imageVector = if (activeDownloadsCount > 0) Icons.Rounded.Downloading
                                                else Icons.Rounded.Download,
                                                contentDescription = stringResource(R.string.cd_downloads),
                                                tint = if (activeDownloadsCount > 0) MaterialTheme.colorScheme.primary
                                                else MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                        if (activeDownloadsCount > 0) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.TopEnd)
                                                    .offset(x = (-6).dp, y = 6.dp)
                                                    .clip(CircleShape)
                                                    .background(MaterialTheme.colorScheme.primary)
                                                    .padding(horizontal = 4.dp, vertical = 1.dp)
                                            ) {
                                                Text(
                                                    text = activeDownloadsCount.toString(),
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    fontSize = 9.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }

                                    // Overflow Menu
                                    Box {
                                        IconButton(
                                            onClick = { showMoreMenu = true },
                                            modifier = Modifier.testTag("nav_menu")
                                        ) {
                                            Icon(Icons.Rounded.MoreVert, stringResource(R.string.cd_menu))
                                        }
                                        DropdownMenu(
                                            expanded = showMoreMenu,
                                            onDismissRequest = { showMoreMenu = false }
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text("Tab Baru") },
                                                leadingIcon = { Icon(Icons.Rounded.Add, null) },
                                                onClick = {
                                                    showMoreMenu = false
                                                    viewModel.newTab(isIncognito = false)
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Tab Penyamaran Baru") },
                                                leadingIcon = { Icon(Icons.Rounded.VisibilityOff, null) },
                                                onClick = {
                                                    showMoreMenu = false
                                                    viewModel.newTab(isIncognito = true)
                                                }
                                            )
                                            HorizontalDivider()
                                            DropdownMenuItem(
                                                text = { Text(if (isCurrentBookmarked) "Hapus Bookmark" else "Simpan Bookmark") },
                                                leadingIcon = {
                                                    Icon(
                                                        if (isCurrentBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                                        null
                                                    )
                                                },
                                                onClick = {
                                                    showMoreMenu = false
                                                    viewModel.toggleBookmarkForActiveTab()
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Bookmark & Sinkronisasi") },
                                                leadingIcon = { Icon(Icons.Rounded.Bookmark, null) },
                                                onClick = {
                                                    showMoreMenu = false
                                                    viewModel.navigateToScreen(BrowserScreen.BOOKMARKS)
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Riwayat") },
                                                leadingIcon = { Icon(Icons.Rounded.History, null) },
                                                onClick = {
                                                    showMoreMenu = false
                                                    viewModel.navigateToScreen(BrowserScreen.HISTORY)
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Pengelola Unduhan") },
                                                leadingIcon = { Icon(Icons.Rounded.Downloading, null) },
                                                onClick = {
                                                    showMoreMenu = false
                                                    viewModel.navigateToScreen(BrowserScreen.DOWNLOADS)
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Filter Titanium + Brave") },
                                                leadingIcon = { Icon(Icons.Rounded.FilterList, null) },
                                                onClick = {
                                                    showMoreMenu = false
                                                    viewModel.navigateToScreen(BrowserScreen.FILTERS)
                                                }
                                            )
                                            if (!activeTab.isHome) {
                                                val toolbarColorArgb = MaterialTheme.colorScheme.surface.toArgb()
                                                HorizontalDivider()
                                                DropdownMenuItem(
                                                    text = { Text("Buka di Chromium (Custom Tab)") },
                                                    leadingIcon = { Icon(Icons.Rounded.OpenInBrowser, null) },
                                                    onClick = {
                                                        showMoreMenu = false
                                                        ChromiumEngineHelper.openInChromiumCustomTab(
                                                            context,
                                                            activeTab.url,
                                                            toolbarColorArgb
                                                        )
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Pindai Media di Layar") },
                                                    leadingIcon = { Icon(Icons.Rounded.Download, null) },
                                                    onClick = {
                                                        showMoreMenu = false
                                                        viewModel.triggerMediaRescan()
                                                        if (activeTab.detectedMedia.isNotEmpty()) {
                                                            viewModel.openMediaSheet(true)
                                                        }
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Cari di Halaman") },
                                                    leadingIcon = { Icon(Icons.Rounded.FindInPage, null) },
                                                    onClick = {
                                                        showMoreMenu = false
                                                        viewModel.setFindInPageActive(true)
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text(if (activeTab.isDesktopMode) "Matikan Situs Desktop" else "Situs Desktop") },
                                                    leadingIcon = { Icon(Icons.Rounded.DesktopWindows, null) },
                                                    onClick = {
                                                        showMoreMenu = false
                                                        viewModel.toggleDesktopMode()
                                                    }
                                                )
                                                DropdownMenuItem(
                                                    text = { Text("Bagikan Tautan") },
                                                    leadingIcon = { Icon(Icons.Rounded.Share, null) },
                                                    onClick = {
                                                        showMoreMenu = false
                                                        val send = Intent(Intent.ACTION_SEND).apply {
                                                            type = "text/plain"
                                                            putExtra(Intent.EXTRA_TEXT, activeTab.url)
                                                        }
                                                        context.startActivity(Intent.createChooser(send, "Bagikan tautan"))
                                                    }
                                                )
                                            }
                                            HorizontalDivider()
                                            DropdownMenuItem(
                                                text = { Text("Pengaturan") },
                                                leadingIcon = { Icon(Icons.Rounded.Settings, null) },
                                                onClick = {
                                                    showMoreMenu = false
                                                    viewModel.navigateToScreen(BrowserScreen.SETTINGS)
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    ) { innerPadding ->
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                        ) {
                            if (activeTab.isHome) {
                                NewTabHomeScreen(
                                    isIncognito = activeTab.isIncognito,
                                    settings = settings,
                                    onSearchTap = {
                                        isEditingOmnibox = true
                                        omniboxFocus.requestFocus()
                                    },
                                    onNavigateUrl = { url -> viewModel.submitOmnibox(url) },
                                    onOpenScreen = { screen -> viewModel.navigateToScreen(screen) },
                                    onNewIncognitoTab = { viewModel.newTab(isIncognito = true) }
                                )
                            } else {
                                key(activeTab.id) {
                                    BrowserWebViewHost(
                                        activeTab = activeTab,
                                        viewModel = viewModel,
                                        webViewPool = webViewPool
                                    )
                                }
                            }

                            // Signature 3-bar wave loader card during initial page load
                            AnimatedVisibility(
                                visible = !activeTab.isHome && activeTab.isLoading && activeTab.progress in 1..28,
                                enter = fadeIn(),
                                exit = fadeOut(),
                                modifier = Modifier.align(Alignment.Center)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(24.dp),
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    tonalElevation = 10.dp
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 28.dp, vertical = 20.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        HediBrandLoader(size = 64.dp)
                                        Spacer(modifier = Modifier.height(8.dp))
                                        Text(
                                            text = "Memuat halaman...",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onBackground,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            // Floating Vidmate-style Media Detection Notification Pill
                            val vidCount = activeTab.detectedMedia.count { it.kind == com.example.engine.MediaKind.VIDEO && it.isDownloadable }
                            val audCount = activeTab.detectedMedia.count { it.kind == com.example.engine.MediaKind.AUDIO }
                            val streamCount = activeTab.detectedMedia.count { it.isPlaylistOrManifest }
                            val drmCount = activeTab.detectedMedia.count { !it.isDownloadable }
                            val summaryParts = buildList {
                                if (vidCount > 0) add("$vidCount Video")
                                if (streamCount > 0) add("$streamCount Stream")
                                if (audCount > 0) add("$audCount Audio")
                                if (drmCount > 0) add("$drmCount DRM")
                            }
                            FloatingMediaNotification(
                                visible = !activeTab.isHome &&
                                    activeTab.detectedMedia.isNotEmpty() &&
                                    activeTab.mediaBannerDismissedForUrl != activeTab.url,
                                mediaCount = activeTab.detectedMedia.size,
                                summaryText = if (summaryParts.isNotEmpty()) {
                                    summaryParts.joinToString(" · ") + " siap dicek"
                                } else "Siap diunduh (pilih kualitas)",
                                onQuickDownloadClick = { viewModel.openMediaSheet(true) },
                                onDismiss = { viewModel.dismissMediaBannerForCurrentTab() },
                                modifier = Modifier.align(Alignment.BottomCenter)
                            )
                        }
                    }

                    // Modals
                    if (showMediaSheet) {
                        DetectedMediaSheet(
                            items = activeTab.detectedMedia,
                            probedVariants = probedVariants,
                            probingUrls = probingUrls,
                            defaultThreads = settings.defaultThreads,
                            defaultEngineMode = settings.downloadEngineMode,
                            onDismiss = { viewModel.openMediaSheet(false) },
                            onRescan = { viewModel.triggerMediaRescan() },
                            onProbeVariants = { media -> viewModel.probeMediaVariants(media) },
                            onAddManualUrl = { url -> viewModel.inspectManualMediaUrl(url) },
                            onOpenEmbedTab = { embedUrl ->
                                viewModel.openMediaSheet(false)
                                viewModel.newTab(embedUrl, isIncognito = activeTab.isIncognito)
                            },
                            onDownloadOne = { media, threads, engineMode ->
                                viewModel.startDownload(
                                    url = media.url,
                                    fileName = media.fileName,
                                    mimeType = media.mimeType,
                                    threadCount = threads,
                                    referer = media.referer,
                                    cookies = media.cookies,
                                    engineModeOverride = engineMode
                                )
                            },
                            onDownloadVariant = { parent, variant, threads, engineMode ->
                                viewModel.startVariantDownload(parent, variant, threads, engineMode)
                            },
                            onDownloadAll = { items, threads, engineMode ->
                                viewModel.startDownloadAllDetected(items, threads, engineMode)
                            },
                            onShowMessage = { msg -> viewModel.showToast(msg) }
                        )
                    }

                    if (showShieldsSheet) {
                        val host = if (activeTab.isHome) "" else ShieldsBlocker.extractHost(activeTab.url)
                        val effectiveShield = viewModel.getEffectiveShield(host)
                        ShieldsBottomSheet(
                            host = host,
                            blockedOnPage = activeTab.blockedAdsCount,
                            totalActiveRules = totalActiveFilterRules,
                            shield = effectiveShield,
                            onUpdate = { viewModel.updateSiteShield(it) },
                            onOpenFilterManager = { viewModel.navigateToScreen(BrowserScreen.FILTERS) },
                            onDismiss = { viewModel.openShieldsSheet(false) }
                        )
                    }
                }
            }

            // Global snackbar feedback visible across all screens
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = if (currentScreen == BrowserScreen.BROWSER) 68.dp else 16.dp)
            )

            // Brief brand splash animation on cold launch
            AnimatedVisibility(
                visible = showSplash,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                HediSplashOverlay()
            }
        }
    }
}
