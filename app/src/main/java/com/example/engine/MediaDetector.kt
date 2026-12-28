package com.example.engine

import android.net.Uri
import android.webkit.MimeTypeMap
import java.util.Locale

enum class MediaKind(val label: String) {
    VIDEO("Video"),
    AUDIO("Audio"),
    IMAGE("Gambar"),
    DOCUMENT("Dokumen")
}

enum class StreamType(val badge: String) {
    DIRECT("FILE"),
    HLS_PLAYLIST("HLS"),
    DASH_MANIFEST("DASH"),
    EMBED_IFRAME("EMBED"),
    AUDIO_STREAM("AUDIO"),
    DRM_PROTECTED("DRM")
}

enum class EncryptionType(val label: String, val isDownloadable: Boolean) {
    NONE("", true),
    AES_128_HLS("AES-128", true),
    DRM_WIDEVINE("Widevine DRM", false),
    DRM_PLAYREADY("PlayReady DRM", false),
    DRM_FAIRPLAY("FairPlay DRM", false),
    DRM_UNKNOWN("DRM", false)
}

data class StreamVariant(
    val url: String,
    val label: String,
    val resolution: String = "",
    val bandwidthBps: Long = 0L,
    val estimatedSizeBytes: Long = -1L,
    val isAudioOnly: Boolean = false,
    val codecs: String = "",
    val mimeType: String = if (isAudioOnly) "audio/mp4" else "video/mp4",
    val encryption: EncryptionType = EncryptionType.NONE,
    val streamType: StreamType = StreamType.HLS_PLAYLIST,
    val durationSec: Double = 0.0,
    val language: String = "",
    val isDash: Boolean = false
) {
    val bitrateLabel: String
        get() = when {
            bandwidthBps >= 1_000_000L -> String.format(Locale.US, "%.1f Mbps", bandwidthBps / 1_000_000.0)
            bandwidthBps >= 1_000L -> "${bandwidthBps / 1000L} kbps"
            else -> ""
        }
}

data class DetectedMedia(
    val url: String,
    val title: String,
    val kind: MediaKind,
    val mimeType: String,
    val resolution: String = "",
    val sizeHint: Long = -1L,
    val sourcePageUrl: String = "",
    val streamType: StreamType = StreamType.DIRECT,
    val encryptionType: EncryptionType = EncryptionType.NONE,
    val referer: String = sourcePageUrl,
    val cookies: String = "",
    val durationSec: Double = 0.0,
    val sourceTag: String = ""
) {
    val isPlaylistOrManifest: Boolean
        get() = streamType == StreamType.HLS_PLAYLIST || streamType == StreamType.DASH_MANIFEST

    val isEncrypted: Boolean
        get() = encryptionType != EncryptionType.NONE

    val isDownloadable: Boolean
        get() = encryptionType.isDownloadable && streamType != StreamType.DRM_PROTECTED

    val fileName: String
        get() = MediaDetector.deriveFileName(url, title, mimeType)

    val extensionBadge: String
        get() = when (streamType) {
            StreamType.HLS_PLAYLIST -> "HLS"
            StreamType.DASH_MANIFEST -> "DASH"
            StreamType.DRM_PROTECTED -> "DRM"
            StreamType.EMBED_IFRAME -> "EMBED"
            else -> {
                val ext = url.substringBefore("?").substringBefore("#")
                    .substringAfterLast('.', "")
                    .uppercase(Locale.ROOT)
                if (ext.length in 2..5 && ext.all { it.isLetterOrDigit() }) ext else kind.name
            }
        }
}

object MediaDetector {

    private val videoExts = setOf("mp4", "webm", "mov", "m4v", "mkv", "avi", "flv", "3gp", "3g2", "ogv", "mpeg", "mpg", "wmv", "asf")
    private val hlsExts = setOf("m3u8", "m3u")
    private val dashExts = setOf("mpd")
    private val segmentExts = setOf("ts", "m4s", "m4f", "f4f")
    private val audioExts = setOf("mp3", "m4a", "wav", "ogg", "oga", "flac", "aac", "opus", "weba", "wma", "amr", "mid", "midi")
    private val imageExts = setOf("jpg", "jpeg", "png", "webp", "gif", "avif", "bmp")
    private val docExts = setOf("pdf", "zip", "rar", "7z", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "apk", "epub", "txt", "csv")

    private val embedPlayerHosts = listOf(
        "player.vimeo.com",
        "dailymotion.com/embed",
        "geo.dailymotion.com/player",
        "streamtape.com/e/",
        "dood.",
        "mixdrop.",
        "filemoon.",
        "vidplay.",
        "vidcloud.",
        "jwplatform.com",
        "players.brightcove.net",
        "fast.wistia.net",
        "embed.",
        "/embed/"
    )

    private val skipNoiseTokens = listOf(
        "favicon", "pixel", "sprite", "1x1", "spacer", "avatar_small",
        "emoji", "badge", "doubleclick", "googlesyndication", "google-analytics",
        "googletagmanager", "facebook.net/signals", "scorecardresearch", "adservice",
        "blank.mp4", "empty.mp4", "silent.mp3"
    )

    fun isLikelyMediaCandidate(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) return false
        if (skipNoiseTokens.any { lower.contains(it) }) return false
        return lower.contains("video") || lower.contains("audio") || lower.contains("stream") ||
            lower.contains("media") || lower.contains("play") || lower.contains("hls") ||
            lower.contains("dash") || lower.contains("manifest") || lower.contains("master") ||
            lower.contains("playlist") || lower.contains("chunk") || lower.contains("cdn")
    }

    fun isSegmentNoise(url: String): Boolean {
        val cleanPath = url.lowercase(Locale.ROOT).substringBefore("?").substringBefore("#")
        val ext = cleanPath.substringAfterLast('.', "")
        if (ext in segmentExts) return true
        // Skip tiny sequential segment patterns like seg_1.m4s, chunk-002.ts
        if (Regex("(seg|chunk|frag|part)[_\\-]?\\d+\\.(ts|m4s|mp4|aac)").containsMatchIn(cleanPath)) return true
        return false
    }

    fun sniffUrl(
        url: String,
        pageTitle: String = "",
        pageUrl: String = "",
        cookies: String = "",
        sourceTag: String = "network"
    ): DetectedMedia? {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null
        val lower = url.lowercase(Locale.ROOT)
        if (skipNoiseTokens.any { lower.contains(it) }) return null

        val cleanPath = lower.substringBefore("?").substringBefore("#")
        val ext = cleanPath.substringAfterLast('.', "")

        // Detect HLS / DASH manifests first (highest priority for Vidmate-style picker)
        if (ext in hlsExts || lower.contains(".m3u8") || lower.contains("format=m3u8") ||
            lower.contains("application/vnd.apple.mpegurl") || lower.contains("application/x-mpegurl")
        ) {
            return DetectedMedia(
                url = url,
                title = pageTitle.ifBlank { "Stream HLS" },
                kind = MediaKind.VIDEO,
                mimeType = "application/vnd.apple.mpegurl",
                resolution = "Adaptive",
                sourcePageUrl = pageUrl,
                streamType = StreamType.HLS_PLAYLIST,
                referer = pageUrl,
                cookies = cookies,
                sourceTag = sourceTag
            )
        }

        if (ext in dashExts || lower.contains(".mpd") || lower.contains("/manifest.mpd") ||
            lower.contains("format=mpd") || lower.contains("application/dash+xml")
        ) {
            return DetectedMedia(
                url = url,
                title = pageTitle.ifBlank { "Stream DASH" },
                kind = MediaKind.VIDEO,
                mimeType = "application/dash+xml",
                resolution = "Adaptive",
                sourcePageUrl = pageUrl,
                streamType = StreamType.DASH_MANIFEST,
                referer = pageUrl,
                cookies = cookies,
                sourceTag = sourceTag
            )
        }

        // Skip individual HLS/DASH tiny segment chunks so list stays clean
        if (isSegmentNoise(url)) return null

        // Check direct video/audio/doc/image extensions & query params
        val isVideoQuery = lower.contains("mime=video") || lower.contains("mime%3dvideo") ||
            lower.contains("videoplayback") || lower.contains("content_type=video") ||
            lower.contains("type=video")
        val isAudioQuery = lower.contains("mime=audio") || lower.contains("mime%3daudio") ||
            lower.contains("content_type=audio") || lower.contains("type=audio")

        val kind: MediaKind
        val streamType: StreamType
        when {
            ext in videoExts || isVideoQuery -> {
                kind = MediaKind.VIDEO
                streamType = StreamType.DIRECT
            }
            ext in audioExts || isAudioQuery -> {
                kind = MediaKind.AUDIO
                streamType = StreamType.AUDIO_STREAM
            }
            ext in docExts -> {
                kind = MediaKind.DOCUMENT
                streamType = StreamType.DIRECT
            }
            ext in imageExts -> {
                kind = MediaKind.IMAGE
                streamType = StreamType.DIRECT
            }
            else -> return null
        }

        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: when (kind) {
            MediaKind.VIDEO -> "video/mp4"
            MediaKind.AUDIO -> "audio/mpeg"
            MediaKind.IMAGE -> "image/jpeg"
            MediaKind.DOCUMENT -> "application/octet-stream"
        }

        val name = deriveFileName(url, pageTitle, mime)
        return DetectedMedia(
            url = url,
            title = name,
            kind = kind,
            mimeType = mime,
            sourcePageUrl = pageUrl,
            streamType = streamType,
            referer = pageUrl,
            cookies = cookies,
            sourceTag = sourceTag
        )
    }

    fun isEmbedPlayerUrl(url: String): Boolean {
        val lower = url.lowercase(Locale.ROOT)
        return embedPlayerHosts.any { lower.contains(it) }
    }

    fun sniffFromContentType(
        url: String,
        contentType: String,
        contentLength: Long = -1L,
        pageTitle: String = "",
        pageUrl: String = "",
        cookies: String = ""
    ): DetectedMedia? {
        val ct = contentType.lowercase(Locale.ROOT).substringBefore(';').trim()
        if (ct.isBlank()) return null

        val (kind, streamType, defaultMime) = when {
            ct == "application/vnd.apple.mpegurl" || ct == "application/x-mpegurl" || ct == "audio/mpegurl" ->
                Triple(MediaKind.VIDEO, StreamType.HLS_PLAYLIST, "application/vnd.apple.mpegurl")
            ct == "application/dash+xml" ->
                Triple(MediaKind.VIDEO, StreamType.DASH_MANIFEST, "application/dash+xml")
            ct.startsWith("video/") -> {
                if (contentLength in 1..40_000L && !url.contains("m3u8", true)) return null
                Triple(MediaKind.VIDEO, StreamType.DIRECT, ct)
            }
            ct.startsWith("audio/") -> {
                if (contentLength in 1..15_000L) return null
                Triple(MediaKind.AUDIO, StreamType.AUDIO_STREAM, ct)
            }
            else -> return null
        }
        return DetectedMedia(
            url = url,
            title = deriveFileName(url, pageTitle, defaultMime),
            kind = kind,
            mimeType = defaultMime,
            sizeHint = contentLength,
            sourcePageUrl = pageUrl,
            streamType = streamType,
            referer = pageUrl,
            cookies = cookies,
            sourceTag = "header-probe"
        )
    }

    fun deriveFileName(url: String, fallbackTitle: String = "", mimeType: String = ""): String {
        val rawSegment = try {
            Uri.parse(url).lastPathSegment?.substringBefore("?")?.substringBefore("#")
        } catch (_: Exception) {
            null
        }
        val cleanBaseTitle = fallbackTitle
            .replace(Regex("[^a-zA-Z0-9_\\- ]"), "_")
            .trim()
            .replace(Regex("\\s+"), " ")
            .take(44)
        val extFromMime = MimeTypeMap.getSingleton().getExtensionFromMimeType(mimeType) ?: when {
            mimeType.contains("mpegurl") -> "mp4"
            mimeType.contains("dash+xml") -> "mp4"
            mimeType.startsWith("video/") -> "mp4"
            mimeType.contains("audio/mp4") || mimeType.contains("aac") -> "m4a"
            mimeType.startsWith("audio/") -> "mp3"
            mimeType.startsWith("image/") -> "jpg"
            mimeType.contains("pdf") -> "pdf"
            else -> "bin"
        }
        val sanitized = rawSegment
            ?.replace(Regex("[^a-zA-Z0-9._\\- ]"), "_")
            ?.trim()
            ?.take(72)
            .orEmpty()
        // For master.m3u8 / playlist.m3u8 / manifest.mpd / videoplayback, prefer readable page title
        val genericNames = setOf("master.m3u8", "playlist.m3u8", "index.m3u8", "manifest.mpd", "videoplayback", "stream.mp4", "video.mp4")
        if (sanitized.length >= 4 && sanitized.contains('.') && sanitized.lowercase(Locale.ROOT) !in genericNames) {
            val out = if (sanitized.endsWith(".m3u8", true) || sanitized.endsWith(".mpd", true)) {
                sanitized.substringBeforeLast('.') + ".mp4"
            } else sanitized
            return out
        }
        val base = cleanBaseTitle.ifBlank { "hedi_media_${System.currentTimeMillis() % 100000}" }
        return if (base.endsWith(".$extFromMime", ignoreCase = true)) base else "$base.$extFromMime"
    }

    fun formatDuration(seconds: Double): String {
        if (seconds <= 0.5) return ""
        val total = seconds.toLong()
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.US, "%02d:%02d", m, s)
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 0) return "—"
        if (bytes < 1024) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024) return String.format(Locale.US, "%.2f MB", mb)
        return String.format(Locale.US, "%.2f GB", mb / 1024.0)
    }

    fun formatSpeed(bytesPerSec: Long): String {
        if (bytesPerSec <= 0L) return "0 KB/s"
        return "${formatBytes(bytesPerSec)}/s"
    }

    fun formatEta(remainingBytes: Long, bytesPerSec: Long): String {
        if (remainingBytes <= 0 || bytesPerSec <= 0) return "—"
        val secs = (remainingBytes / bytesPerSec).coerceAtLeast(1)
        val min = secs / 60
        val rem = secs % 60
        return when {
            min >= 60 -> "${min / 60}j ${min % 60}m"
            min > 0 -> "${min}m ${rem}d"
            else -> "${rem}d"
        }
    }

    /**
     * Early page hook injected in onPageStarted to intercept JS fetch/XHR media playlists,
     * HTML5 play() events, blob/MSE streams, and EME/DRM key system negotiation (Widevine/PlayReady/FairPlay).
     */
    const val MEDIA_HOOK_JS: String = """
        (function() {
            if (window.__hediMediaHooked) return;
            window.__hediMediaHooked = true;

            function reportOne(url, kind, mime, res, streamType, enc) {
                try {
                    if (typeof HediMediaBridge === 'undefined') return;
                    if (!url || typeof url !== 'string') return;
                    if (url.startsWith('//')) url = window.location.protocol + url;
                    if (!url.startsWith('http://') && !url.startsWith('https://')) return;
                    HediMediaBridge.onMediaDetected(JSON.stringify([{
                        url: url,
                        title: (document.title || 'Media').substring(0, 80),
                        kind: kind || 'VIDEO',
                        mime: mime || 'video/mp4',
                        res: res || '',
                        streamType: streamType || 'DIRECT',
                        encryption: enc || 'NONE',
                        source: 'js-hook'
                    }]));
                } catch(e) {}
            }

            function classifyAndReport(rawUrl, contentType) {
                try {
                    if (!rawUrl || typeof rawUrl !== 'string') return;
                    var u = rawUrl;
                    if (u.startsWith('//')) u = window.location.protocol + u;
                    if (!u.startsWith('http://') && !u.startsWith('https://')) return;
                    var low = u.toLowerCase();
                    var ct = (contentType || '').toLowerCase();
                    if (/\.m3u8(\?|$|#)/.test(low) || ct.includes('mpegurl')) {
                        reportOne(u, 'VIDEO', 'application/vnd.apple.mpegurl', 'Adaptive', 'HLS_PLAYLIST', 'NONE');
                    } else if (/\.mpd(\?|$|#)/.test(low) || ct.includes('dash+xml')) {
                        reportOne(u, 'VIDEO', 'application/dash+xml', 'Adaptive', 'DASH_MANIFEST', 'NONE');
                    } else if (/\.(mp4|webm|mkv|mov|m4v|flv|3gp)(\?|$|#)/.test(low) || ct.startsWith('video/')) {
                        reportOne(u, 'VIDEO', ct || 'video/mp4', '', 'DIRECT', 'NONE');
                    } else if (/\.(mp3|m4a|aac|ogg|oga|opus|wav|flac|weba)(\?|$|#)/.test(low) || ct.startsWith('audio/')) {
                        reportOne(u, 'AUDIO', ct || 'audio/mpeg', '', 'AUDIO_STREAM', 'NONE');
                    }
                } catch(e) {}
            }

            // 1. Hook fetch()
            try {
                var origFetch = window.fetch;
                if (origFetch) {
                    window.fetch = function() {
                        var input = arguments[0];
                        var url = (typeof input === 'string') ? input : (input && input.url ? input.url : '');
                        classifyAndReport(url, '');
                        var p = origFetch.apply(this, arguments);
                        if (p && p.then) {
                            p.then(function(resp) {
                                try {
                                    var ct = resp && resp.headers ? (resp.headers.get('content-type') || '') : '';
                                    classifyAndReport(resp.url || url, ct);
                                } catch(e) {}
                            }).catch(function(){});
                        }
                        return p;
                    };
                }
            } catch(e) {}

            // 2. Hook XMLHttpRequest
            try {
                var origOpen = XMLHttpRequest.prototype.open;
                var origSend = XMLHttpRequest.prototype.send;
                XMLHttpRequest.prototype.open = function(method, url) {
                    this.__hediUrl = (typeof url === 'string') ? url : '';
                    classifyAndReport(this.__hediUrl, '');
                    return origOpen.apply(this, arguments);
                };
                XMLHttpRequest.prototype.send = function() {
                    var self = this;
                    this.addEventListener('readystatechange', function() {
                        if (self.readyState === 2 || self.readyState === 4) {
                            try {
                                var ct = self.getResponseHeader('content-type') || '';
                                classifyAndReport(self.responseURL || self.__hediUrl, ct);
                            } catch(e) {}
                        }
                    });
                    return origSend.apply(this, arguments);
                };
            } catch(e) {}

            // 3. Hook HTMLMediaElement.play() to catch late-bound players
            try {
                var origPlay = HTMLMediaElement.prototype.play;
                HTMLMediaElement.prototype.play = function() {
                    try {
                        var src = this.currentSrc || this.src || '';
                        var isAudio = this.tagName && this.tagName.toLowerCase() === 'audio';
                        var res = (!isAudio && this.videoWidth > 0) ? (this.videoWidth + '×' + this.videoHeight) : '';
                        if (src && (src.startsWith('http://') || src.startsWith('https://'))) {
                            reportOne(src, isAudio ? 'AUDIO' : 'VIDEO', isAudio ? 'audio/mpeg' : 'video/mp4', res, isAudio ? 'AUDIO_STREAM' : 'DIRECT', 'NONE');
                        }
                    } catch(e) {}
                    return origPlay.apply(this, arguments);
                };
            } catch(e) {}

            // 4. Detect EME / DRM Key Systems honestly (Widevine, PlayReady, FairPlay)
            try {
                if (navigator.requestMediaKeySystemAccess) {
                    var origDrm = navigator.requestMediaKeySystemAccess.bind(navigator);
                    navigator.requestMediaKeySystemAccess = function(keySystem, configs) {
                        try {
                            var enc = 'DRM_UNKNOWN';
                            var ks = (keySystem || '').toLowerCase();
                            if (ks.includes('widevine')) enc = 'DRM_WIDEVINE';
                            else if (ks.includes('playready')) enc = 'DRM_PLAYREADY';
                            else if (ks.includes('fairplay') || ks.includes('fps')) enc = 'DRM_FAIRPLAY';
                            if (typeof HediMediaBridge !== 'undefined') {
                                HediMediaBridge.onDrmDetected(enc, window.location.href, document.title || '');
                            }
                        } catch(e) {}
                        return origDrm(keySystem, configs);
                    };
                }
            } catch(e) {}
        })();
    """

    /**
     * Deep DOM + Performance Resource + JSON-LD + Embed Iframe + Inline Script scanner.
     */
    const val MEDIA_SCAN_JS: String = """
        (function() {
            try {
                if (typeof HediMediaBridge === 'undefined') return;
                var results = [];
                var seen = {};
                function addItem(url, title, kind, mime, res, streamType, enc, source) {
                    if (!url || typeof url !== 'string') return;
                    url = url.trim().replace(/\\\//g, '/');
                    if (url.startsWith('//')) url = window.location.protocol + url;
                    if (!url.startsWith('http://') && !url.startsWith('https://')) return;
                    if (seen[url]) return;
                    var low = url.toLowerCase();
                    if (/favicon|doubleclick|googlesyndication|google-analytics|pixel\.gif|spacer|1x1/.test(low)) return;
                    seen[url] = true;
                    var st = streamType || 'DIRECT';
                    if (/\.m3u8(\?|$|#)/.test(low)) st = 'HLS_PLAYLIST';
                    else if (/\.mpd(\?|$|#)/.test(low)) st = 'DASH_MANIFEST';
                    else if (kind === 'AUDIO' && st === 'DIRECT') st = 'AUDIO_STREAM';
                    results.push({
                        url: url,
                        title: (title || document.title || 'Media').substring(0, 80),
                        kind: kind,
                        mime: st === 'HLS_PLAYLIST' ? 'application/vnd.apple.mpegurl' :
                              st === 'DASH_MANIFEST' ? 'application/dash+xml' : (mime || 'video/mp4'),
                        res: res || (st === 'HLS_PLAYLIST' || st === 'DASH_MANIFEST' ? 'Adaptive' : ''),
                        streamType: st,
                        encryption: enc || 'NONE',
                        source: source || 'dom'
                    });
                }

                function scanDoc(doc, prefix) {
                    if (!doc) return;
                    // 1. Videos & sources
                    doc.querySelectorAll('video').forEach(function(v, idx) {
                        var res = (v.videoWidth > 0 && v.videoHeight > 0) ? (v.videoWidth + '×' + v.videoHeight) : '';
                        var name = (doc.title || document.title || 'Video') + (prefix ? ' (' + prefix + ')' : ' ' + (idx + 1));
                        if (v.currentSrc) addItem(v.currentSrc, name, 'VIDEO', 'video/mp4', res, 'DIRECT', 'NONE', 'video-tag');
                        if (v.src) addItem(v.src, name, 'VIDEO', 'video/mp4', res, 'DIRECT', 'NONE', 'video-tag');
                        v.querySelectorAll('source').forEach(function(s) {
                            addItem(s.src, name, 'VIDEO', s.type || 'video/mp4', res, 'DIRECT', 'NONE', 'video-source');
                        });
                        if (v.dataset && v.dataset.src) addItem(v.dataset.src, name, 'VIDEO', 'video/mp4', res, 'DIRECT', 'NONE', 'data-src');
                    });

                    // 2. Audios & sources
                    doc.querySelectorAll('audio').forEach(function(a, idx) {
                        var name = (doc.title || document.title || 'Audio') + ' Audio ' + (idx + 1);
                        if (a.currentSrc) addItem(a.currentSrc, name, 'AUDIO', 'audio/mpeg', '', 'AUDIO_STREAM', 'NONE', 'audio-tag');
                        if (a.src) addItem(a.src, name, 'AUDIO', 'audio/mpeg', '', 'AUDIO_STREAM', 'NONE', 'audio-tag');
                        a.querySelectorAll('source').forEach(function(s) {
                            addItem(s.src, name, 'AUDIO', s.type || 'audio/mpeg', '', 'AUDIO_STREAM', 'NONE', 'audio-source');
                        });
                    });

                    // 3. Embedded iframes & same-origin deep scan
                    doc.querySelectorAll('iframe').forEach(function(f, idx) {
                        try {
                            if (f.contentDocument) {
                                scanDoc(f.contentDocument, 'Embed ' + (idx + 1));
                            }
                        } catch(crossOriginErr) {}
                        var src = f.src || (f.dataset ? (f.dataset.src || f.dataset.lazySrc || '') : '');
                        if (src && /player\.vimeo|dailymotion|streamtape|dood|mixdrop|filemoon|vidplay|vidcloud|jwplatform|brightcove|wistia|embed/i.test(src)) {
                            addItem(src, (doc.title || document.title || 'Video') + ' [Embed]', 'VIDEO', 'text/html', 'Iframe', 'EMBED_IFRAME', 'NONE', 'iframe');
                        }
                    });

                    // 4. <embed> and <object>
                    doc.querySelectorAll('embed[src], object[data]').forEach(function(el) {
                        var u = el.src || el.data || '';
                        if (/\.(mp4|webm|m3u8|mpd|mp3|m4a|flv)/i.test(u)) {
                            addItem(u, doc.title || document.title, 'VIDEO', 'video/mp4', 'Embed', 'DIRECT', 'NONE', 'embed-tag');
                        }
                    });

                    // 5. OpenGraph & Twitter player meta tags
                    doc.querySelectorAll('meta[property="og:video"], meta[property="og:video:url"], meta[property="og:video:secure_url"], meta[name="twitter:player:stream"]').forEach(function(m) {
                        if (m.content) addItem(m.content, doc.title || document.title, 'VIDEO', 'video/mp4', 'OG', 'DIRECT', 'NONE', 'meta-og');
                    });
                    doc.querySelectorAll('meta[property="og:audio"], meta[property="og:audio:secure_url"]').forEach(function(m) {
                        if (m.content) addItem(m.content, (doc.title || document.title) + ' Audio', 'AUDIO', 'audio/mpeg', 'OG', 'AUDIO_STREAM', 'NONE', 'meta-og');
                    });
                    var ogImg = doc.querySelector('meta[property="og:image"]');
                    if (ogImg && ogImg.content) {
                        addItem(ogImg.content, (doc.title || document.title) + ' Cover', 'IMAGE', 'image/jpeg', 'HD', 'DIRECT', 'NONE', 'meta-og');
                    }

                    // 6. JSON-LD structured data (contentUrl / embedUrl)
                    doc.querySelectorAll('script[type="application/ld+json"]').forEach(function(sc) {
                        try {
                            var txt = sc.textContent || '';
                            var matches = txt.match(/https?:\\?\/\\?\/[^"'\s<>]+\.(?:m3u8|mpd|mp4|webm|mkv|mov|mp3|m4a|aac|ogg|opus)(?:\?[^"'\s<>]*)?/gi);
                            if (matches) {
                                matches.forEach(function(u) {
                                    var clean = u.replace(/\\\//g, '/');
                                    var isAud = /\.(mp3|m4a|aac|ogg|opus)(\?|$)/i.test(clean);
                                    addItem(clean, doc.title || document.title, isAud ? 'AUDIO' : 'VIDEO', isAud ? 'audio/mpeg' : 'video/mp4', '', isAud ? 'AUDIO_STREAM' : 'DIRECT', 'NONE', 'json-ld');
                                });
                            }
                        } catch(e) {}
                    });

                    // 7. Inline script scan for hidden/obfuscated m3u8 / mpd / mp4 / audio URLs
                    doc.querySelectorAll('script:not([src])').forEach(function(sc) {
                        try {
                            var txt = sc.textContent || '';
                            if (txt.length > 180000) txt = txt.substring(0, 180000);
                            var re = /https?:\\?\/\\?\/[^"'`\\s<>(){}\[\]]+?\.(?:m3u8|mpd|mp4|webm|mkv|m4a|mp3|aac|opus|ogg)(?:\?[^"'`\\s<>(){}\[\]]*)?/gi;
                            var m;
                            var cap = 0;
                            while ((m = re.exec(txt)) !== null && cap < 15) {
                                cap++;
                                var clean = m[0].replace(/\\\//g, '/');
                                if (/seg[_-]?\d|chunk[_-]?\d/i.test(clean)) continue;
                                var isAud = /\.(mp3|m4a|aac|opus|ogg)(\?|$)/i.test(clean);
                                addItem(clean, doc.title || document.title, isAud ? 'AUDIO' : 'VIDEO', isAud ? 'audio/mpeg' : 'video/mp4', '', isAud ? 'AUDIO_STREAM' : 'DIRECT', 'NONE', 'script-scan');
                            }
                        } catch(e) {}
                    });
                }

                scanDoc(document, '');

                // 8. Performance Resource Timing API catches pre-fetched manifests & media
                try {
                    if (window.performance && window.performance.getEntriesByType) {
                        window.performance.getEntriesByType('resource').forEach(function(entry) {
                            var name = entry.name || '';
                            var low = name.toLowerCase();
                            if (/\.m3u8(\?|$|#)/.test(low)) {
                                addItem(name, document.title, 'VIDEO', 'application/vnd.apple.mpegurl', 'Adaptive', 'HLS_PLAYLIST', 'NONE', 'perf');
                            } else if (/\.mpd(\?|$|#)/.test(low)) {
                                addItem(name, document.title, 'VIDEO', 'application/dash+xml', 'Adaptive', 'DASH_MANIFEST', 'NONE', 'perf');
                            } else if (/\.(mp4|webm|mkv|mov|m4v|flv|3gp)(\?|$|#)/.test(low) && !/seg[_-]?\d|chunk[_-]?\d/i.test(low)) {
                                addItem(name, document.title, 'VIDEO', 'video/mp4', '', 'DIRECT', 'NONE', 'perf');
                            } else if (/\.(mp3|m4a|aac|ogg|oga|opus|wav|flac)(\?|$|#)/.test(low)) {
                                addItem(name, document.title, 'AUDIO', 'audio/mpeg', '', 'AUDIO_STREAM', 'NONE', 'perf');
                            }
                        });
                    }
                } catch(e) {}

                // 9. High-res content images (capped so videos/audios stand out)
                var imgCount = 0;
                document.querySelectorAll('img').forEach(function(img) {
                    if (imgCount >= 12) return;
                    var w = img.naturalWidth || img.width || 0;
                    var h = img.naturalHeight || img.height || 0;
                    if (w >= 400 && h >= 240) {
                        var src = img.currentSrc || img.src;
                        if (src && !src.includes('data:')) {
                            imgCount++;
                            addItem(src, img.alt || document.title, 'IMAGE', 'image/jpeg', w + '×' + h, 'DIRECT', 'NONE', 'img');
                        }
                    }
                });

                // 10. Direct media & document links
                var docRegex = /\.(mp4|webm|mkv|mov|mp3|m4a|aac|ogg|opus|wav|flac|m3u8|mpd|pdf|zip|rar|7z|epub|docx|xlsx|pptx)(\?|$)/i;
                document.querySelectorAll('a[href]').forEach(function(a) {
                    if (docRegex.test(a.href)) {
                        var lower = a.href.toLowerCase();
                        var kind = /\.(mp4|webm|mkv|mov|m3u8|mpd)(\?|$)/.test(lower) ? 'VIDEO' :
                                   /\.(mp3|m4a|aac|ogg|opus|wav|flac)(\?|$)/.test(lower) ? 'AUDIO' : 'DOCUMENT';
                        var mime = kind === 'VIDEO' ? 'video/mp4' : kind === 'AUDIO' ? 'audio/mpeg' : 'application/octet-stream';
                        addItem(a.href, (a.innerText || a.download || 'File').trim(), kind, mime, '', 'DIRECT', 'NONE', 'link');
                    }
                });

                if (results.length > 0) {
                    HediMediaBridge.onMediaDetected(JSON.stringify(results.slice(0, 60)));
                }
            } catch(e) {}
        })();
    """
}
