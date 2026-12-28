package com.example.engine

import android.content.Context
import android.net.Uri
import android.webkit.WebResourceResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

enum class FilterCategory(val label: String) {
    TITANIUM("Titanium"),
    BRAVE("Brave"),
    REGIONAL("Indonesia")
}

data class FilterListSubscription(
    val id: String,
    val name: String,
    val description: String,
    val category: FilterCategory,
    val sourceUrl: String,
    val enabled: Boolean = true,
    val networkRuleCount: Int = 0,
    val cosmeticRuleCount: Int = 0,
    val lastUpdatedAt: Long = 0L,
    val isUpdating: Boolean = false,
    val lastError: String = ""
)

data class CompiledFilterSet(
    val blockedHosts: Set<String> = emptySet(),
    val thirdPartyOnlyHosts: Set<String> = emptySet(),
    val scriptOnlyHosts: Set<String> = emptySet(),
    val allowHosts: Set<String> = emptySet(),
    val pathPatterns: List<String> = emptyList(),
    val globalCosmeticSelectors: List<String> = emptyList(),
    val domainCosmeticSelectors: Map<String, List<String>> = emptyMap(),
    val activeTotalRules: Int = 0
)

/**
 * ABP / uBlock / Brave-compatible filter list engine combining curated
 * Titanium privacy hardening rules with updatable Brave/EasyList subscriptions.
 */
class FilterEngine(private val context: Context) {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val filterDir: File by lazy {
        File(context.filesDir, "hedi_filters").apply { if (!exists()) mkdirs() }
    }

    private val compiledRef = AtomicReference(CompiledFilterSet())

    private val _subscriptions = MutableStateFlow(defaultSubscriptions())
    val subscriptions: StateFlow<List<FilterListSubscription>> = _subscriptions.asStateFlow()

    private val _totalActiveRules = MutableStateFlow(0)
    val totalActiveRules: StateFlow<Int> = _totalActiveRules.asStateFlow()

    private var customRulesText: String = ""
    private var enabledMap: Map<String, Boolean> = defaultSubscriptions().associate { it.id to it.enabled }

    init {
        rebuildCompiledRules()
    }

    fun applyConfig(enabledById: Map<String, Boolean>, customRules: String) {
        enabledMap = enabledById
        customRulesText = customRules
        _subscriptions.update { list ->
            list.map { sub -> sub.copy(enabled = enabledById[sub.id] ?: sub.enabled) }
        }
        rebuildCompiledRules()
    }

    fun setSubscriptionEnabled(id: String, enabled: Boolean) {
        enabledMap = enabledMap + (id to enabled)
        _subscriptions.update { list ->
            list.map { if (it.id == id) it.copy(enabled = enabled) else it }
        }
        rebuildCompiledRules()
    }

    fun getCompiled(): CompiledFilterSet = compiledRef.get()

    fun shouldBlock(
        url: String,
        pageHost: String,
        resourceType: String = ""
    ): Boolean {
        val lower = url.lowercase()
        if (lower.startsWith("data:") || lower.startsWith("blob:") || lower.startsWith("about:")) {
            return false
        }
        val host = extractHost(lower)
        if (host.isEmpty()) return false

        val set = compiledRef.get()
        // Exception rules (@@||domain^) always win first
        if (matchesHostSet(host, set.allowHosts)) return false

        val isThirdParty = pageHost.isNotEmpty() &&
            host != pageHost && !host.endsWith(".$pageHost") && !pageHost.endsWith(".$host")

        if (matchesHostSet(host, set.blockedHosts)) {
            return true
        }
        if (isThirdParty && matchesHostSet(host, set.thirdPartyOnlyHosts)) {
            return true
        }
        if (isThirdParty && (resourceType == "script" || lower.substringBefore('?').endsWith(".js")) &&
            matchesHostSet(host, set.scriptOnlyHosts)
        ) {
            return true
        }
        if (isThirdParty && (host.startsWith("ads.") || host.startsWith("adserver.") ||
                host.startsWith("analytics.") || host.startsWith("tracker.") ||
                host.startsWith("telemetry."))
        ) {
            return true
        }
        return set.pathPatterns.any { lower.contains(it) }
    }

    fun buildCosmeticJsForHost(host: String): String {
        val set = compiledRef.get()
        val selectors = ArrayList<String>(set.globalCosmeticSelectors.size + 16)
        selectors.addAll(set.globalCosmeticSelectors)
        val cleanHost = host.lowercase().removePrefix("www.")
        set.domainCosmeticSelectors[cleanHost]?.let { selectors.addAll(it) }
        val unique = selectors.distinct().take(180)
        if (unique.isEmpty()) return ""
        val joined = unique.joinToString(",") { it.replace("'", "\\'") }
        return """
            (function() {
                try {
                    var existing = document.getElementById('hedi-titanium-cosmetic');
                    if (existing) existing.remove();
                    var style = document.createElement('style');
                    style.id = 'hedi-titanium-cosmetic';
                    style.textContent = '$joined { display: none !important; visibility: hidden !important; height: 0 !important; min-height: 0 !important; }';
                    (document.head || document.documentElement).appendChild(style);
                } catch(e) {}
            })();
        """.trimIndent()
    }

    suspend fun updateAllEnabledSubscriptions(): Pair<Int, Int> = withContext(Dispatchers.IO) {
        var successCount = 0
        var failCount = 0
        val current = _subscriptions.value
        for (sub in current) {
            if (!sub.enabled || sub.sourceUrl.isBlank()) continue
            val ok = updateSingleSubscription(sub.id)
            if (ok) successCount++ else failCount++
        }
        rebuildCompiledRules()
        successCount to failCount
    }

    suspend fun updateSingleSubscription(id: String): Boolean = withContext(Dispatchers.IO) {
        val sub = _subscriptions.value.firstOrNull { it.id == id } ?: return@withContext false
        if (sub.sourceUrl.isBlank()) return@withContext true

        _subscriptions.update { list ->
            list.map { if (it.id == id) it.copy(isUpdating = true, lastError = "") else it }
        }
        val result = runCatching {
            val req = Request.Builder()
                .url(sub.sourceUrl)
                .header("User-Agent", "HediBrowser/2.0 (Titanium+Brave Filter Engine)")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("HTTP ${resp.code}")
                val body = resp.body?.string() ?: error("Respon kosong")
                require(body.length > 100) { "File filter terlalu pendek" }
                val dest = File(filterDir, "$id.txt")
                dest.writeText(body)
                dest.lastModified()
            }
        }
        result.fold(
            onSuccess = { ts ->
                _subscriptions.update { list ->
                    list.map { if (it.id == id) it.copy(isUpdating = false, lastUpdatedAt = ts, lastError = "") else it }
                }
                rebuildCompiledRules()
                true
            },
            onFailure = { err ->
                _subscriptions.update { list ->
                    list.map {
                        if (it.id == id) it.copy(isUpdating = false, lastError = err.localizedMessage ?: "Gagal memuat")
                        else it
                    }
                }
                false
            }
        )
    }

    private fun rebuildCompiledRules() {
        val blocked = HashSet<String>(4096)
        val thirdParty = HashSet<String>(1024)
        val scriptOnly = HashSet<String>(512)
        val allow = HashSet<String>(256)
        val paths = ArrayList<String>(128)
        val globalCosmetic = ArrayList<String>(128)
        val domainCosmetic = HashMap<String, MutableList<String>>()

        val updatedSubs = _subscriptions.value.map { sub ->
            val rawText = buildString {
                appendLine(builtInRulesFor(sub.id))
                val cached = File(filterDir, "${sub.id}.txt")
                if (cached.exists()) {
                    runCatching {
                        cached.useLines { seq ->
                            seq.take(MAX_REMOTE_LINES_PER_LIST).forEach { appendLine(it) }
                        }
                    }
                }
            }
            val counts = parseRulesInto(
                raw = rawText,
                active = sub.enabled,
                blocked = blocked,
                thirdParty = thirdParty,
                scriptOnly = scriptOnly,
                allow = allow,
                paths = paths,
                globalCosmetic = globalCosmetic,
                domainCosmetic = domainCosmetic
            )
            val cachedFile = File(filterDir, "${sub.id}.txt")
            sub.copy(
                networkRuleCount = counts.first,
                cosmeticRuleCount = counts.second,
                lastUpdatedAt = if (cachedFile.exists()) cachedFile.lastModified() else sub.lastUpdatedAt
            )
        }

        if (customRulesText.isNotBlank()) {
            parseRulesInto(
                raw = customRulesText,
                active = true,
                blocked = blocked,
                thirdParty = thirdParty,
                scriptOnly = scriptOnly,
                allow = allow,
                paths = paths,
                globalCosmetic = globalCosmetic,
                domainCosmetic = domainCosmetic
            )
        }

        val total = blocked.size + thirdParty.size + scriptOnly.size + paths.size + globalCosmetic.size +
            domainCosmetic.values.sumOf { it.size }
        compiledRef.set(
            CompiledFilterSet(
                blockedHosts = blocked,
                thirdPartyOnlyHosts = thirdParty,
                scriptOnlyHosts = scriptOnly,
                allowHosts = allow,
                pathPatterns = paths.distinct(),
                globalCosmeticSelectors = globalCosmetic.distinct(),
                domainCosmeticSelectors = domainCosmetic,
                activeTotalRules = total
            )
        )
        _subscriptions.value = updatedSubs
        _totalActiveRules.value = total
    }

    private fun parseRulesInto(
        raw: String,
        active: Boolean,
        blocked: MutableSet<String>,
        thirdParty: MutableSet<String>,
        scriptOnly: MutableSet<String>,
        allow: MutableSet<String>,
        paths: MutableList<String>,
        globalCosmetic: MutableList<String>,
        domainCosmetic: MutableMap<String, MutableList<String>>
    ): Pair<Int, Int> {
        var netCount = 0
        var cosCount = 0
        raw.lineSequence().forEach { lineRaw ->
            val line = lineRaw.trim()
            if (line.isEmpty() || line.startsWith("!") || line.startsWith("[")) return@forEach

            // Cosmetic hiding rule: ##selector or domain1,domain2##selector
            val cosIdx = line.indexOf("##")
            if (cosIdx >= 0 && !line.contains("#@#") && !line.contains("#?#")) {
                val selector = line.substring(cosIdx + 2).trim()
                if (selector.isNotEmpty() && selector.length <= 160) {
                    cosCount++
                    if (active) {
                        if (cosIdx == 0) {
                            globalCosmetic.add(selector)
                        } else {
                            val domainsPart = line.substring(0, cosIdx)
                            domainsPart.split(',').forEach { dom ->
                                val cleanDom = dom.trim().lowercase().removePrefix("www.")
                                if (cleanDom.isNotEmpty() && !cleanDom.startsWith("~")) {
                                    domainCosmetic.getOrPut(cleanDom) { ArrayList() }.add(selector)
                                }
                            }
                        }
                    }
                }
                return@forEach
            }

            // Exception allowlist rule: @@||domain.com^
            if (line.startsWith("@@||")) {
                val dom = cleanDomainRule(line.removePrefix("@@||"))
                if (dom != null) {
                    netCount++
                    if (active) allow.add(dom)
                }
                return@forEach
            }

            // Host block rule: ||domain.com^[$modifiers]
            if (line.startsWith("||")) {
                val parts = line.removePrefix("||").split('$', limit = 2)
                val hostPart = parts[0]
                val mods = parts.getOrNull(1)?.lowercase().orEmpty()
                val dom = cleanDomainRule(hostPart)
                if (dom != null) {
                    netCount++
                    if (active) {
                        when {
                            mods.contains("script") && mods.contains("third-party") -> scriptOnly.add(dom)
                            mods.contains("third-party") -> thirdParty.add(dom)
                            else -> blocked.add(dom)
                        }
                    }
                }
                return@forEach
            }

            // Simple path rule like /pagead/
            if (line.startsWith("/") && line.length in 5..64 && !line.contains("*")) {
                netCount++
                if (active) paths.add(line.lowercase())
            }
        }
        return netCount to cosCount
    }

    private fun cleanDomainRule(raw: String): String? {
        val cut = raw.substringBefore('^').substringBefore('/').substringBefore('*').trim().lowercase()
        if (cut.length < 4 || !cut.contains('.') || cut.contains(' ') || cut.contains(':')) return null
        return cut.removePrefix("www.")
    }

    private fun matchesHostSet(host: String, set: Set<String>): Boolean {
        if (set.isEmpty()) return false
        var current = host
        while (true) {
            if (set.contains(current)) return true
            val dot = current.indexOf('.')
            if (dot == -1) return false
            current = current.substring(dot + 1)
        }
    }

    companion object {
        private const val MAX_REMOTE_LINES_PER_LIST = 24000

        const val ID_TITANIUM_CORE = "titanium_core"
        const val ID_BRAVE_EASYLIST = "brave_easylist"
        const val ID_BRAVE_EASYPRIVACY = "brave_easyprivacy"
        const val ID_BRAVE_ANNOYANCES = "brave_annoyances"
        const val ID_ABP_INDO = "abp_indo"

        fun extractHost(url: String): String {
            return try {
                (Uri.parse(url).host ?: "").lowercase().removePrefix("www.")
            } catch (_: Exception) {
                ""
            }
        }

        fun emptyBlockedResponse(): WebResourceResponse =
            WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))

        /**
         * Lightweight Titanium/Vanadium-inspired privacy hardening script
         * that limits common passive browser telemetry surfaces without breaking sites.
         */
        const val TITANIUM_PRIVACY_JS: String = """
            (function() {
                try {
                    if (navigator.doNotTrack !== '1') {
                        Object.defineProperty(navigator, 'doNotTrack', { get: function() { return '1'; } });
                    }
                    if ('globalPrivacyControl' in navigator === false) {
                        Object.defineProperty(navigator, 'globalPrivacyControl', { get: function() { return true; } });
                    }
                    if (window.navigator && window.navigator.sendBeacon) {
                        var _origBeacon = window.navigator.sendBeacon.bind(window.navigator);
                        window.navigator.sendBeacon = function(url, data) {
                            var u = String(url || '').toLowerCase();
                            if (u.indexOf('analytics') !== -1 || u.indexOf('telemetry') !== -1 ||
                                u.indexOf('doubleclick') !== -1 || u.indexOf('pixel') !== -1 ||
                                u.indexOf('collect?') !== -1) {
                                return true;
                            }
                            return _origBeacon(url, data);
                        };
                    }
                } catch(e) {}
            })();
        """

        fun defaultSubscriptions(): List<FilterListSubscription> = listOf(
            FilterListSubscription(
                id = ID_TITANIUM_CORE,
                name = "Titanium Privacy Core",
                description = "Aturan privasi ketat terinspirasi Titanium/Vanadium: anti-telemetri, cryptominer, & beacon.",
                category = FilterCategory.TITANIUM,
                sourceUrl = "",
                enabled = true
            ),
            FilterListSubscription(
                id = ID_BRAVE_EASYLIST,
                name = "EasyList (Daftar Brave)",
                description = "Daftar blokir iklan utama yang digunakan Brave Shields di seluruh web.",
                category = FilterCategory.BRAVE,
                sourceUrl = "https://easylist.to/easylist/easylist.txt",
                enabled = true
            ),
            FilterListSubscription(
                id = ID_BRAVE_EASYPRIVACY,
                name = "EasyPrivacy (Pelacak Brave)",
                description = "Blokir skrip analitik, pixel pelacak, dan pengumpul data lintas situs.",
                category = FilterCategory.BRAVE,
                sourceUrl = "https://easylist.to/easylist/easyprivacy.txt",
                enabled = true
            ),
            FilterListSubscription(
                id = ID_BRAVE_ANNOYANCES,
                name = "Brave Cookie & Annoyances",
                description = "Sembunyikan banner cookie, pop-up langganan, dan widget yang mengganggu.",
                category = FilterCategory.BRAVE,
                sourceUrl = "https://secure.fanboy.co.nz/fanboy-cookiemonster.txt",
                enabled = true
            ),
            FilterListSubscription(
                id = ID_ABP_INDO,
                name = "ABPindo (Iklan Indonesia)",
                description = "Daftar pilihan jaringan iklan & pop-up situs berita/streaming Indonesia.",
                category = FilterCategory.REGIONAL,
                sourceUrl = "https://raw.githubusercontent.com/ABPindo/indonesianadblockrules/master/subscriptions/abpindo.txt",
                enabled = true
            )
        )

        private fun builtInRulesFor(id: String): String = when (id) {
            ID_TITANIUM_CORE -> """
                ! Titanium Privacy Core Rules
                ||coinhive.com^
                ||coin-hive.com^
                ||jsecoin.com^
                ||cryptoloot.pro^
                ||minero.cc^
                ||telemetry.mozilla.org^
                ||browser-intake-datadoghq.com^
                ||sentry.io^${'$'}third-party
                ||bugsnag.com^${'$'}third-party
                ||clarity.ms^
                ||hotjar.com^
                ||fullstory.com^
                ||mouseflow.com^
                ||smartlook.com^
                ||logrocket.io^
                ||fingerprintjs.com^
                ||fpjs.io^
                ||demdex.net^
                ||krxd.net^
                ||tapad.com^
                ||rlcdn.com^
                ||bluekai.com^
                ||exelator.com^
                ||adnxs.com^
                ||scorecardresearch.com^
                ||quantserve.com^
                ||chartbeat.com^
                ||omtrdc.net^
                ||mixpanel.com^${'$'}third-party
                ||amplitude.com^${'$'}third-party
                ||segment.io^${'$'}third-party
                ||branch.io^${'$'}third-party
                ||adjust.com^${'$'}third-party
                ||appsflyer.com^${'$'}third-party
                /beacon.js
                /track.js
                /popunder
            """.trimIndent()
            ID_BRAVE_EASYLIST -> """
                ! Brave EasyList Core (offline fallback + live sync)
                ||doubleclick.net^
                ||googlesyndication.com^
                ||googleadservices.com^
                ||adservice.google.com^
                ||pagead2.googlesyndication.com^
                ||2mdn.net^
                ||adsrvr.org^
                ||advertising.com^
                ||adform.net^
                ||adcolony.com^
                ||admob.com^
                ||adsafeprotected.com^
                ||amazon-adsystem.com^
                ||applovin.com^
                ||bidswitch.net^
                ||casalemedia.com^
                ||criteo.com^
                ||criteo.net^
                ||exoclick.com^
                ||media.net^
                ||mgid.com^
                ||moatads.com^
                ||openx.net^
                ||outbrain.com^
                ||popads.net^
                ||popcash.net^
                ||propellerads.com^
                ||pubmatic.com^
                ||revcontent.com^
                ||rubiconproject.com^
                ||serving-sys.com^
                ||smartadserver.com^
                ||taboola.com^
                ||teads.tv^
                ||tribalfusion.com^
                ||turn.com^
                ||unityads.unity3d.com^
                ||vungle.com^
                ||yieldmo.com^
                ||adroll.com^
                ||zedo.com^
                /pagead/
                /ads/ga-audiences
                /ad_status.js
                /prebid
                /adsbygoogle
                ##ins.adsbygoogle
                ##.adsbygoogle
                ##[id^="div-gpt-ad"]
                ##.ad-banner
                ##.ad-container
                ##.ad-slot
                ##.advertisement
                ##.sponsored-ad
                ##.taboola-container
                ##.outbrain-widget
                ##[data-ad-slot]
                ##iframe[src*="doubleclick.net"]
                ##iframe[src*="googlesyndication"]
            """.trimIndent()
            ID_BRAVE_EASYPRIVACY -> """
                ! Brave EasyPrivacy Core
                ||google-analytics.com^
                ||googletagmanager.com^${'$'}third-party
                ||connect.facebook.net^${'$'}third-party
                ||facebook.net^${'$'}script,third-party
                ||mc.yandex.ru^
                ||an.yandex.ru^
                ||histats.com^
                ||statcounter.com^
                ||newrelic.com^${'$'}third-party
                ||nr-data.net^
                ||heapanalytics.com^
                ||kissmetrics.com^
                ||matomo.cloud^${'$'}third-party
                ||sc-static.net^${'$'}third-party
                ||ads-twitter.com^
                ||analytics.tiktok.com^
                ||pixel.wp.com^
                /analytics.js
                /fbevents.js
                /pixel.gif
                /collect?v=
            """.trimIndent()
            ID_BRAVE_ANNOYANCES -> """
                ! Brave Cookie & Annoyances Core
                ##.cookie-banner
                ##.cookie-consent
                ##.cookie-notice
                ##.cookie-popup
                ##.cc-window
                ##.onetrust-consent-sdk
                ###onetrust-banner-sdk
                ###CybotCookiebotDialog
                ##.fc-consent-root
                ##.gdpr-banner
                ##.newsletter-popup
                ##.modal-backdrop-ad
                ##.sticky-bottom-ad
                ##.floating-ad
            """.trimIndent()
            ID_ABP_INDO -> """
                ! ABPindo Regional Core
                ||dable.io^
                ||adplus.co.id^
                ||ambientdigital.co.id^
                ||innity.com^
                ||innity.net^
                ||kiosad.com^
                ||adstars.co.id^
                ||popup.id^
                ||klikads.com^
                ||adbro.me^
                ||popmyads.com^
                ||propellerclick.com^
                ||juicyads.com^
                ||trafficjunky.com^
                ##.ads-box
                ##.iklan-atas
                ##.iklan-bawah
                ##.iklan-tengah
                ##.banner-iklan
                ##.ads-parallax
                ##.overlay-iklan
            """.trimIndent()
            else -> ""
        }
    }
}
