package com.example.engine

import android.net.Uri
import android.webkit.WebResourceResponse

/**
 * Facade uniting static utility helpers with the live Titanium + Brave FilterEngine.
 */
object ShieldsBlocker {

    @Volatile
    private var activeEngine: FilterEngine? = null

    fun attachEngine(engine: FilterEngine) {
        activeEngine = engine
    }

    fun extractHost(url: String): String {
        return try {
            (Uri.parse(url).host ?: "").lowercase().removePrefix("www.")
        } catch (_: Exception) {
            ""
        }
    }

    fun isAdOrTracker(url: String, pageHost: String, resourceType: String = ""): Boolean {
        val engine = activeEngine
        return if (engine != null) {
            engine.shouldBlock(url, pageHost, resourceType)
        } else {
            false
        }
    }

    fun isThirdPartyScript(url: String, pageHost: String): Boolean {
        val lower = url.lowercase()
        val host = extractHost(lower)
        if (host.isEmpty() || pageHost.isEmpty()) return false
        val sameSite = host == pageHost || host.endsWith(".$pageHost") || pageHost.endsWith(".$host")
        if (sameSite) return false
        return lower.substringBefore("?").endsWith(".js") || lower.contains("/js/")
    }

    fun cosmeticJsForHost(host: String): String {
        return activeEngine?.buildCosmeticJsForHost(host).orEmpty()
    }

    fun emptyBlockedResponse(): WebResourceResponse = FilterEngine.emptyBlockedResponse()
}
