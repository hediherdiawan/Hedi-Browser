package com.example.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.example.engine.DetectedMedia
import com.example.engine.EncryptionType
import com.example.engine.FilterEngine
import com.example.engine.MediaDetector
import com.example.engine.MediaKind
import com.example.engine.ShieldsBlocker
import com.example.engine.StreamType
import com.example.model.BrowserTab
import com.example.viewmodel.BrowserCommand
import com.example.viewmodel.BrowserViewModel
import org.json.JSONArray

private const val MOBILE_UA =
    "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
private const val DESKTOP_UA =
    "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

private class HediMediaJsBridge(
    private val tabId: String,
    private val pageUrlProvider: () -> String,
    private val onDetected: (String, List<DetectedMedia>) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())

    @JavascriptInterface
    fun onMediaDetected(jsonPayload: String) {
        try {
            val arr = JSONArray(jsonPayload)
            val pageUrl = pageUrlProvider()
            val list = buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val url = obj.optString("url").trim()
                    if (url.startsWith("http://") || url.startsWith("https://")) {
                        val kindRaw = obj.optString("kind", "IMAGE")
                        val kind = MediaKind.entries.firstOrNull { it.name == kindRaw } ?: MediaKind.IMAGE
                        val streamRaw = obj.optString("streamType", "DIRECT")
                        val streamType = StreamType.entries.firstOrNull { it.name == streamRaw } ?: StreamType.DIRECT
                        val encRaw = obj.optString("encryption", "NONE")
                        val enc = EncryptionType.entries.firstOrNull { it.name == encRaw } ?: EncryptionType.NONE
                        val title = obj.optString("title").ifBlank { url.substringAfterLast('/').substringBefore('?') }
                        val mime = obj.optString("mime").ifBlank {
                            when {
                                streamType == StreamType.HLS_PLAYLIST -> "application/vnd.apple.mpegurl"
                                streamType == StreamType.DASH_MANIFEST -> "application/dash+xml"
                                kind == MediaKind.VIDEO -> "video/mp4"
                                kind == MediaKind.AUDIO -> "audio/mpeg"
                                kind == MediaKind.IMAGE -> "image/jpeg"
                                else -> "application/octet-stream"
                            }
                        }
                        val res = obj.optString("res")
                        val source = obj.optString("source", "dom")
                        val cookies = runCatching { CookieManager.getInstance().getCookie(url).orEmpty() }.getOrDefault("")
                        add(
                            DetectedMedia(
                                url = url,
                                title = title,
                                kind = kind,
                                mimeType = mime,
                                resolution = res,
                                sourcePageUrl = pageUrl,
                                streamType = streamType,
                                encryptionType = enc,
                                referer = pageUrl,
                                cookies = cookies,
                                sourceTag = source
                            )
                        )
                    }
                }
            }
            if (list.isNotEmpty()) {
                mainHandler.post { onDetected(tabId, list) }
            }
        } catch (_: Exception) {
        }
    }

    @JavascriptInterface
    fun onDrmDetected(encryptionName: String, pageUrl: String, pageTitle: String) {
        val enc = EncryptionType.entries.firstOrNull { it.name == encryptionName } ?: EncryptionType.DRM_UNKNOWN
        if (enc == EncryptionType.NONE) return
        val safeUrl = pageUrl.ifBlank { pageUrlProvider() }
        val item = DetectedMedia(
            url = "drm://${safeUrl.hashCode()}/$encryptionName",
            title = "${pageTitle.ifBlank { "Video Halaman Ini" }} (${enc.label})",
            kind = MediaKind.VIDEO,
            mimeType = "video/mp4",
            resolution = enc.label,
            sourcePageUrl = safeUrl,
            streamType = StreamType.DRM_PROTECTED,
            encryptionType = enc,
            referer = safeUrl,
            sourceTag = "eme-drm"
        )
        mainHandler.post { onDetected(tabId, listOf(item)) }
    }
}

/**
 * Maintains a real pooled Android WebView per tabId so switching tabs preserves
 * page scroll position, JS state, and back/forward navigation stack.
 * Includes Vidmate-style early JS fetch/XHR/EME-DRM hooks and deep iframe/network sniffing.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BrowserWebViewHost(
    activeTab: BrowserTab,
    viewModel: BrowserViewModel,
    webViewPool: MutableMap<String, WebView>,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    fun obtainWebView(tab: BrowserTab): WebView {
        return webViewPool.getOrPut(tab.id) {
            WebView(context).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                settings.apply {
                    javaScriptEnabled = true
                    domStorageEnabled = !tab.isIncognito
                    databaseEnabled = !tab.isIncognito
                    useWideViewPort = true
                    loadWithOverviewMode = true
                    builtInZoomControls = true
                    displayZoomControls = false
                    mediaPlaybackRequiresUserGesture = true
                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                    userAgentString = if (tab.isDesktopMode) DESKTOP_UA else MOBILE_UA
                    cacheMode = if (tab.isIncognito) WebSettings.LOAD_NO_CACHE else WebSettings.LOAD_DEFAULT
                    setSupportZoom(true)
                    allowFileAccess = false
                }

                val cookieManager = CookieManager.getInstance()
                val shield = viewModel.getEffectiveShield(ShieldsBlocker.extractHost(tab.url))
                cookieManager.setAcceptCookie(!tab.isIncognito)
                cookieManager.setAcceptThirdPartyCookies(this, !tab.isIncognito && !shield.blockThirdPartyCookies)

                addJavascriptInterface(
                    HediMediaJsBridge(
                        tabId = tab.id,
                        pageUrlProvider = { this.url.orEmpty() },
                        onDetected = { tId, items -> viewModel.onMediaDetected(tId, items) }
                    ),
                    "HediMediaBridge"
                )

                setFindListener { activeMatchOrdinal, numberOfMatches, isDone ->
                    if (isDone) {
                        viewModel.updateFindMatches(activeMatchOrdinal, numberOfMatches)
                    }
                }

                setDownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
                    val guessed = android.webkit.URLUtil.guessFileName(url, contentDisposition, mimetype)
                    val cookies = runCatching { CookieManager.getInstance().getCookie(url).orEmpty() }.getOrDefault("")
                    viewModel.startDownload(
                        url = url,
                        fileName = guessed,
                        mimeType = mimetype.orEmpty().ifBlank { "application/octet-stream" },
                        userAgent = userAgent,
                        referer = this.url.orEmpty(),
                        cookies = cookies
                    )
                }

                webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                        if (url != null && url.startsWith("http")) {
                            viewModel.onPageStarted(tab.id, url)
                            view?.evaluateJavascript(MediaDetector.MEDIA_HOOK_JS, null)
                        }
                    }

                    override fun onPageFinished(view: WebView?, url: String?) {
                        if (view != null && url != null && url.startsWith("http")) {
                            viewModel.onPageFinished(
                                tabId = tab.id,
                                url = url,
                                title = view.title.orEmpty(),
                                canGoBack = view.canGoBack(),
                                canGoForward = view.canGoForward()
                            )
                            val pageHost = ShieldsBlocker.extractHost(url)
                            val effectiveShield = viewModel.getEffectiveShield(pageHost)
                            if (effectiveShield.shieldsEnabled && effectiveShield.blockAds) {
                                val cosmetic = ShieldsBlocker.cosmeticJsForHost(pageHost)
                                if (cosmetic.isNotBlank()) {
                                    view.evaluateJavascript(cosmetic, null)
                                }
                            }
                            if (viewModel.settings.value.titaniumAntiFingerprint) {
                                view.evaluateJavascript(FilterEngine.TITANIUM_PRIVACY_JS, null)
                            }
                            view.evaluateJavascript(MediaDetector.MEDIA_HOOK_JS, null)
                            view.evaluateJavascript(MediaDetector.MEDIA_SCAN_JS, null)
                            // Delayed scans catch late-loading SPA video/audio & iframe players
                            mainHandler.postDelayed({
                                view.evaluateJavascript(MediaDetector.MEDIA_SCAN_JS, null)
                            }, 1500L)
                            mainHandler.postDelayed({
                                view.evaluateJavascript(MediaDetector.MEDIA_SCAN_JS, null)
                            }, 4200L)
                        }
                    }

                    override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                        val target = request?.url?.toString() ?: return false
                        if (target.startsWith("http://")) {
                            val host = ShieldsBlocker.extractHost(target)
                            val effectiveShield = viewModel.getEffectiveShield(host)
                            if (effectiveShield.shieldsEnabled && effectiveShield.upgradeHttps && request.isForMainFrame) {
                                view?.loadUrl("https://" + target.removePrefix("http://"))
                                return true
                            }
                        }
                        return !target.startsWith("http://") && !target.startsWith("https://")
                    }

                    override fun shouldInterceptRequest(
                        view: WebView?,
                        request: WebResourceRequest?
                    ): WebResourceResponse? {
                        val reqUrl = request?.url?.toString() ?: return null
                        val pageUrl = request.requestHeaders?.get("Referer") ?: tab.url
                        val pageHost = ShieldsBlocker.extractHost(pageUrl)
                        val effectiveShield = viewModel.getEffectiveShield(pageHost)
                        val resType = if (reqUrl.substringBefore('?').endsWith(".js", true)) "script" else ""

                        if (effectiveShield.shieldsEnabled) {
                            if (effectiveShield.blockAds && ShieldsBlocker.isAdOrTracker(reqUrl, pageHost, resType)) {
                                mainHandler.post { viewModel.onAdBlocked(tab.id) }
                                return ShieldsBlocker.emptyBlockedResponse()
                            }
                            if (effectiveShield.blockScripts && ShieldsBlocker.isThirdPartyScript(reqUrl, pageHost)) {
                                mainHandler.post { viewModel.onAdBlocked(tab.id) }
                                return ShieldsBlocker.emptyBlockedResponse()
                            }
                        }

                        // Real-time deep network media sniffing (videos, audio, HLS, DASH, embeds)
                        if (request.isForMainFrame.not()) {
                            val cookies = runCatching { CookieManager.getInstance().getCookie(reqUrl).orEmpty() }.getOrDefault("")
                            val sniffed = MediaDetector.sniffUrl(
                                url = reqUrl,
                                pageTitle = tab.title,
                                pageUrl = pageUrl,
                                cookies = cookies,
                                sourceTag = "network"
                            )
                            if (sniffed != null && sniffed.kind != MediaKind.IMAGE) {
                                mainHandler.post { viewModel.onMediaDetected(tab.id, listOf(sniffed)) }
                            } else if (MediaDetector.isEmbedPlayerUrl(reqUrl)) {
                                val embed = DetectedMedia(
                                    url = reqUrl,
                                    title = "${tab.title.ifBlank { "Video" }} [Embed]",
                                    kind = MediaKind.VIDEO,
                                    mimeType = "text/html",
                                    resolution = "Iframe",
                                    sourcePageUrl = pageUrl,
                                    streamType = StreamType.EMBED_IFRAME,
                                    referer = pageUrl,
                                    cookies = cookies,
                                    sourceTag = "network-iframe"
                                )
                                mainHandler.post { viewModel.onMediaDetected(tab.id, listOf(embed)) }
                            }
                        }
                        return null
                    }
                }

                webChromeClient = object : WebChromeClient() {
                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                        if (view != null) {
                            viewModel.onProgressChanged(
                                tabId = tab.id,
                                progress = newProgress,
                                canGoBack = view.canGoBack(),
                                canGoForward = view.canGoForward()
                            )
                        }
                    }

                    override fun onReceivedTitle(view: WebView?, title: String?) {
                        if (!title.isNullOrBlank()) {
                            viewModel.onTitleReceived(tab.id, title)
                        }
                    }
                }

                if (!tab.isHome) {
                    loadUrl(tab.url)
                }
            }
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.commands.collect { cmd ->
            when (cmd) {
                is BrowserCommand.LoadUrl -> {
                    val wv = webViewPool[cmd.tabId] ?: return@collect
                    wv.loadUrl(cmd.url)
                }
                is BrowserCommand.GoBack -> {
                    val wv = webViewPool[cmd.tabId]
                    if (wv != null && wv.canGoBack()) {
                        wv.goBack()
                    } else if (cmd.tabId == activeTab.id) {
                        viewModel.goHome()
                    }
                }
                is BrowserCommand.GoForward -> {
                    webViewPool[cmd.tabId]?.takeIf { it.canGoForward() }?.goForward()
                }
                is BrowserCommand.Reload -> {
                    webViewPool[cmd.tabId]?.reload()
                }
                is BrowserCommand.Stop -> {
                    webViewPool[cmd.tabId]?.stopLoading()
                }
                is BrowserCommand.FindInPage -> {
                    webViewPool[cmd.tabId]?.findAllAsync(cmd.query)
                }
                is BrowserCommand.FindNext -> {
                    webViewPool[cmd.tabId]?.findNext(cmd.forward)
                }
                is BrowserCommand.ClearFind -> {
                    webViewPool[cmd.tabId]?.clearMatches()
                }
                is BrowserCommand.ScanMedia -> {
                    webViewPool[cmd.tabId]?.let { wv ->
                        wv.evaluateJavascript(MediaDetector.MEDIA_HOOK_JS, null)
                        wv.evaluateJavascript(MediaDetector.MEDIA_SCAN_JS, null)
                    }
                }
                is BrowserCommand.ApplyDesktopMode -> {
                    webViewPool[cmd.tabId]?.let { wv ->
                        wv.settings.userAgentString = if (cmd.desktop) DESKTOP_UA else MOBILE_UA
                        wv.reload()
                    }
                }
                is BrowserCommand.DestroyTab -> {
                    webViewPool.remove(cmd.tabId)?.let { wv ->
                        wv.stopLoading()
                        wv.clearHistory()
                        wv.clearCache(true)
                        wv.destroy()
                    }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            // Do not destroy on recomposition; MainActivity cleans up on finish
        }
    }

    AndroidView(
        factory = {
            obtainWebView(activeTab)
        },
        update = { containerView ->
            if (!activeTab.isHome && containerView.url.isNullOrBlank()) {
                containerView.loadUrl(activeTab.url)
            }
        },
        modifier = modifier.fillMaxSize()
    )
}
