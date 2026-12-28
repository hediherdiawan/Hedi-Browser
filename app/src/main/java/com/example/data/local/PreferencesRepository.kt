package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.engine.FilterEngine
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.hediPrefsDataStore: DataStore<Preferences> by preferencesDataStore(name = "hedi_settings")

enum class SearchEngine(val label: String, val queryUrl: String) {
    GOOGLE("Google", "https://www.google.com/search?q="),
    BRAVE("Brave", "https://search.brave.com/search?q="),
    DUCKDUCKGO("DuckDuckGo", "https://duckduckgo.com/?q="),
    BING("Bing", "https://www.bing.com/search?q=")
}

enum class ThemeMode(val label: String) {
    DARK("Gelap Obsidian"),
    LIGHT("Terang Bersih"),
    SYSTEM("Ikuti Sistem")
}

enum class DownloadEngineMode(val label: String, val shortLabel: String) {
    NATIVE_SYSTEM("Native Sistem (DownloadManager)", "Native"),
    MULTI_THREAD_ACCELERATOR("Akselerator OkHttp (1x–8x)", "Akselerator")
}

data class BrowserSettings(
    val searchEngine: SearchEngine = SearchEngine.GOOGLE,
    val themeMode: ThemeMode = ThemeMode.DARK,
    val downloadEngineMode: DownloadEngineMode = DownloadEngineMode.NATIVE_SYSTEM,
    val defaultThreads: Int = 4,
    val globalBlockAds: Boolean = true,
    val globalUpgradeHttps: Boolean = true,
    val globalBlockScripts: Boolean = false,
    val globalBlockThirdPartyCookies: Boolean = true,
    val titaniumAntiFingerprint: Boolean = true,
    val filterEnabledMap: Map<String, Boolean> = mapOf(
        FilterEngine.ID_TITANIUM_CORE to true,
        FilterEngine.ID_BRAVE_EASYLIST to true,
        FilterEngine.ID_BRAVE_EASYPRIVACY to true,
        FilterEngine.ID_BRAVE_ANNOYANCES to true,
        FilterEngine.ID_ABP_INDO to true
    ),
    val customFilterRules: String = "",
    val mediaAutoNotify: Boolean = true,
    val totalAdsBlocked: Long = 0L,
    val totalBytesSaved: Long = 0L,
    val lastBookmarkSyncAt: Long = 0L,
    val syncProfileLabel: String = "Lokal & Kode Sinkronisasi"
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val SEARCH_ENGINE = stringPreferencesKey("search_engine")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DOWNLOAD_ENGINE = stringPreferencesKey("download_engine_mode")
        val DEFAULT_THREADS = intPreferencesKey("default_threads")
        val GLOBAL_BLOCK_ADS = booleanPreferencesKey("global_block_ads")
        val GLOBAL_UPGRADE_HTTPS = booleanPreferencesKey("global_upgrade_https")
        val GLOBAL_BLOCK_SCRIPTS = booleanPreferencesKey("global_block_scripts")
        val GLOBAL_BLOCK_3P_COOKIES = booleanPreferencesKey("global_block_3p_cookies")
        val TITANIUM_ANTI_FP = booleanPreferencesKey("titanium_anti_fp")
        val FILTER_TITANIUM_CORE = booleanPreferencesKey("filter_titanium_core")
        val FILTER_BRAVE_EASYLIST = booleanPreferencesKey("filter_brave_easylist")
        val FILTER_BRAVE_EASYPRIVACY = booleanPreferencesKey("filter_brave_easyprivacy")
        val FILTER_BRAVE_ANNOYANCES = booleanPreferencesKey("filter_brave_annoyances")
        val FILTER_ABP_INDO = booleanPreferencesKey("filter_abp_indo")
        val CUSTOM_FILTER_RULES = stringPreferencesKey("custom_filter_rules")
        val MEDIA_AUTO_NOTIFY = booleanPreferencesKey("media_auto_notify")
        val TOTAL_ADS_BLOCKED = longPreferencesKey("total_ads_blocked")
        val TOTAL_BYTES_SAVED = longPreferencesKey("total_bytes_saved")
        val LAST_SYNC_AT = longPreferencesKey("last_sync_at")
    }

    val settingsFlow: Flow<BrowserSettings> = context.hediPrefsDataStore.data.map { prefs ->
        val engineName = prefs[Keys.SEARCH_ENGINE] ?: SearchEngine.GOOGLE.name
        val themeName = prefs[Keys.THEME_MODE] ?: ThemeMode.DARK.name
        val dlModeName = prefs[Keys.DOWNLOAD_ENGINE] ?: DownloadEngineMode.NATIVE_SYSTEM.name
        BrowserSettings(
            searchEngine = SearchEngine.entries.firstOrNull { it.name == engineName } ?: SearchEngine.GOOGLE,
            themeMode = ThemeMode.entries.firstOrNull { it.name == themeName } ?: ThemeMode.DARK,
            downloadEngineMode = DownloadEngineMode.entries.firstOrNull { it.name == dlModeName }
                ?: DownloadEngineMode.NATIVE_SYSTEM,
            defaultThreads = (prefs[Keys.DEFAULT_THREADS] ?: 4).coerceIn(1, 8),
            globalBlockAds = prefs[Keys.GLOBAL_BLOCK_ADS] ?: true,
            globalUpgradeHttps = prefs[Keys.GLOBAL_UPGRADE_HTTPS] ?: true,
            globalBlockScripts = prefs[Keys.GLOBAL_BLOCK_SCRIPTS] ?: false,
            globalBlockThirdPartyCookies = prefs[Keys.GLOBAL_BLOCK_3P_COOKIES] ?: true,
            titaniumAntiFingerprint = prefs[Keys.TITANIUM_ANTI_FP] ?: true,
            filterEnabledMap = mapOf(
                FilterEngine.ID_TITANIUM_CORE to (prefs[Keys.FILTER_TITANIUM_CORE] ?: true),
                FilterEngine.ID_BRAVE_EASYLIST to (prefs[Keys.FILTER_BRAVE_EASYLIST] ?: true),
                FilterEngine.ID_BRAVE_EASYPRIVACY to (prefs[Keys.FILTER_BRAVE_EASYPRIVACY] ?: true),
                FilterEngine.ID_BRAVE_ANNOYANCES to (prefs[Keys.FILTER_BRAVE_ANNOYANCES] ?: true),
                FilterEngine.ID_ABP_INDO to (prefs[Keys.FILTER_ABP_INDO] ?: true)
            ),
            customFilterRules = prefs[Keys.CUSTOM_FILTER_RULES].orEmpty(),
            mediaAutoNotify = prefs[Keys.MEDIA_AUTO_NOTIFY] ?: true,
            totalAdsBlocked = prefs[Keys.TOTAL_ADS_BLOCKED] ?: 0L,
            totalBytesSaved = prefs[Keys.TOTAL_BYTES_SAVED] ?: 0L,
            lastBookmarkSyncAt = prefs[Keys.LAST_SYNC_AT] ?: 0L
        )
    }

    suspend fun setSearchEngine(engine: SearchEngine) {
        context.hediPrefsDataStore.edit { it[Keys.SEARCH_ENGINE] = engine.name }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.hediPrefsDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDownloadEngineMode(mode: DownloadEngineMode) {
        context.hediPrefsDataStore.edit { it[Keys.DOWNLOAD_ENGINE] = mode.name }
    }

    suspend fun setDefaultThreads(threads: Int) {
        context.hediPrefsDataStore.edit { it[Keys.DEFAULT_THREADS] = threads.coerceIn(1, 8) }
    }

    suspend fun setGlobalBlockAds(enabled: Boolean) {
        context.hediPrefsDataStore.edit { it[Keys.GLOBAL_BLOCK_ADS] = enabled }
    }

    suspend fun setGlobalUpgradeHttps(enabled: Boolean) {
        context.hediPrefsDataStore.edit { it[Keys.GLOBAL_UPGRADE_HTTPS] = enabled }
    }

    suspend fun setGlobalBlockScripts(enabled: Boolean) {
        context.hediPrefsDataStore.edit { it[Keys.GLOBAL_BLOCK_SCRIPTS] = enabled }
    }

    suspend fun setGlobalBlockThirdPartyCookies(enabled: Boolean) {
        context.hediPrefsDataStore.edit { it[Keys.GLOBAL_BLOCK_3P_COOKIES] = enabled }
    }

    suspend fun setTitaniumAntiFingerprint(enabled: Boolean) {
        context.hediPrefsDataStore.edit { it[Keys.TITANIUM_ANTI_FP] = enabled }
    }

    suspend fun setFilterSubscriptionEnabled(id: String, enabled: Boolean) {
        val key = when (id) {
            FilterEngine.ID_TITANIUM_CORE -> Keys.FILTER_TITANIUM_CORE
            FilterEngine.ID_BRAVE_EASYLIST -> Keys.FILTER_BRAVE_EASYLIST
            FilterEngine.ID_BRAVE_EASYPRIVACY -> Keys.FILTER_BRAVE_EASYPRIVACY
            FilterEngine.ID_BRAVE_ANNOYANCES -> Keys.FILTER_BRAVE_ANNOYANCES
            FilterEngine.ID_ABP_INDO -> Keys.FILTER_ABP_INDO
            else -> return
        }
        context.hediPrefsDataStore.edit { it[key] = enabled }
    }

    suspend fun setCustomFilterRules(rules: String) {
        context.hediPrefsDataStore.edit { it[Keys.CUSTOM_FILTER_RULES] = rules }
    }

    suspend fun setMediaAutoNotify(enabled: Boolean) {
        context.hediPrefsDataStore.edit { it[Keys.MEDIA_AUTO_NOTIFY] = enabled }
    }

    suspend fun incrementBlockedStats(count: Long = 1L, estimatedBytes: Long = 48_000L) {
        context.hediPrefsDataStore.edit { prefs ->
            prefs[Keys.TOTAL_ADS_BLOCKED] = (prefs[Keys.TOTAL_ADS_BLOCKED] ?: 0L) + count
            prefs[Keys.TOTAL_BYTES_SAVED] = (prefs[Keys.TOTAL_BYTES_SAVED] ?: 0L) + estimatedBytes
        }
    }

    suspend fun markBookmarkSynced() {
        context.hediPrefsDataStore.edit { it[Keys.LAST_SYNC_AT] = System.currentTimeMillis() }
    }
}
