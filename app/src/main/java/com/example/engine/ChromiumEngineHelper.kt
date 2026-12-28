package com.example.engine

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.webkit.WebView
import androidx.browser.customtabs.CustomTabColorSchemeParams
import androidx.browser.customtabs.CustomTabsIntent

data class InstalledChromiumInfo(
    val webViewPackage: String,
    val webViewVersion: String,
    val availableBrowsers: List<String>
) {
    val shortEngineLabel: String
        get() = when {
            webViewVersion.isNotBlank() -> "Chromium $webViewVersion"
            else -> "Chromium Sistem"
        }
}

/**
 * Inspects the real installed Chromium/WebView runtime honestly and provides
 * Chromium Custom Tabs launching so users can open any page directly in
 * Chrome, Brave, Titanium, or other installed Chromium browsers.
 */
object ChromiumEngineHelper {

    private val knownChromiumPackages = listOf(
        "jqssun.titanium" to "Titanium Browser",
        "com.brave.browser" to "Brave Browser",
        "com.android.chrome" to "Google Chrome",
        "org.chromium.chrome" to "Chromium",
        "com.microsoft.emmx" to "Edge",
        "com.kiwibrowser.browser" to "Kiwi Browser"
    )

    fun inspectRuntime(context: Context): InstalledChromiumInfo {
        val pkgInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { WebView.getCurrentWebViewPackage() }.getOrNull()
        } else null

        val pm = context.packageManager
        val installed = knownChromiumPackages.mapNotNull { (pkg, name) ->
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
                } else {
                    @Suppress("DEPRECATION")
                    pm.getPackageInfo(pkg, 0)
                }
                name
            }.getOrNull()
        }

        return InstalledChromiumInfo(
            webViewPackage = pkgInfo?.packageName ?: "android.webkit.WebView",
            webViewVersion = pkgInfo?.versionName.orEmpty(),
            availableBrowsers = installed
        )
    }

    /**
     * Launches a URL inside a real Chromium Custom Tab (Chrome/Brave/Titanium)
     * preserving Hedi Browser's color scheme, or falls back to system VIEW intent.
     */
    fun openInChromiumCustomTab(context: Context, url: String, toolbarColorArgb: Int): Boolean {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return false
        return runCatching {
            val colors = CustomTabColorSchemeParams.Builder()
                .setToolbarColor(toolbarColorArgb)
                .build()
            val customTabsIntent = CustomTabsIntent.Builder()
                .setDefaultColorSchemeParams(colors)
                .setShowTitle(true)
                .setShareState(CustomTabsIntent.SHARE_STATE_ON)
                .build()
            customTabsIntent.launchUrl(context, Uri.parse(url))
            true
        }.getOrElse {
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                true
            }.getOrDefault(false)
        }
    }
}
