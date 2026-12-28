package com.example.engine

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.StringReader
import java.util.Locale
import java.util.concurrent.TimeUnit

data class HlsKeyInfo(
    val method: String,
    val uri: String,
    val ivHex: String = ""
)

data class HlsSegment(
    val url: String,
    val durationSec: Double,
    val sequence: Long,
    val keyInfo: HlsKeyInfo? = null
)

data class ParsedHlsMediaPlaylist(
    val playlistUrl: String,
    val initMapUrl: String? = null,
    val segments: List<HlsSegment>,
    val totalDurationSec: Double,
    val encryption: EncryptionType,
    val isLive: Boolean = false
)

data class ManifestProbeResult(
    val variants: List<StreamVariant>,
    val encryption: EncryptionType,
    val durationSec: Double = 0.0,
    val message: String = ""
)

/**
 * Real HLS (.m3u8) and DASH (.mpd) manifest parser for Vidmate-style
 * adaptive quality selection, audio-only track extraction, and honest
 * encryption/DRM classification (AES-128 downloadable vs Widevine/PlayReady/FairPlay DRM).
 */
object StreamManifestParser {

    private val client = OkHttpClient.Builder()
        .connectTimeout(18, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private const val DEFAULT_UA =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

    fun buildRequest(
        url: String,
        referer: String = "",
        cookies: String = "",
        userAgent: String? = null
    ): Request {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", userAgent?.ifBlank { null } ?: DEFAULT_UA)
            .header("Accept", "*/*")
        if (referer.startsWith("http")) {
            builder.header("Referer", referer)
            runCatching {
                val u = Uri.parse(referer)
                if (!u.scheme.isNullOrBlank() && !u.host.isNullOrBlank()) {
                    builder.header("Origin", "${u.scheme}://${u.host}")
                }
            }
        }
        if (cookies.isNotBlank()) {
            builder.header("Cookie", cookies)
        }
        return builder.build()
    }

    suspend fun fetchText(
        url: String,
        referer: String = "",
        cookies: String = "",
        userAgent: String? = null
    ): String = withContext(Dispatchers.IO) {
        val req = buildRequest(url, referer, cookies, userAgent)
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code} saat membaca manifest")
            resp.body?.string().orEmpty()
        }
    }

    suspend fun probeMedia(
        media: DetectedMedia,
        userAgent: String? = null
    ): ManifestProbeResult = withContext(Dispatchers.IO) {
        runCatching {
            val content = fetchText(media.url, media.referer, media.cookies, userAgent)
            val trimmed = content.trimStart()
            when {
                trimmed.startsWith("#EXTM3U") || media.streamType == StreamType.HLS_PLAYLIST ->
                    parseHlsMasterOrMedia(media.url, content, media.title, media.referer, media.cookies, userAgent)
                trimmed.contains("<MPD", ignoreCase = true) || media.streamType == StreamType.DASH_MANIFEST ->
                    parseDashManifest(media.url, content, media.title)
                else -> ManifestProbeResult(
                    variants = listOf(
                        StreamVariant(
                            url = media.url,
                            label = "Asli (${media.extensionBadge})",
                            resolution = media.resolution,
                            mimeType = media.mimeType,
                            isAudioOnly = media.kind == MediaKind.AUDIO,
                            encryption = media.encryptionType,
                            streamType = media.streamType
                        )
                    ),
                    encryption = media.encryptionType
                )
            }
        }.getOrElse { err ->
            ManifestProbeResult(
                variants = emptyList(),
                encryption = media.encryptionType,
                message = err.localizedMessage ?: "Gagal membaca daftar kualitas stream"
            )
        }
    }

    fun resolveUrl(baseUrl: String, ref: String): String {
        val clean = ref.trim()
        if (clean.startsWith("http://") || clean.startsWith("https://")) return clean
        return runCatching {
            java.net.URI(baseUrl).resolve(clean).toString()
        }.getOrDefault(clean)
    }

    private suspend fun parseHlsMasterOrMedia(
        baseUrl: String,
        content: String,
        title: String,
        referer: String,
        cookies: String,
        userAgent: String?
    ): ManifestProbeResult {
        val lines = content.lineSequence().map { it.trim() }.toList()
        val hasVariants = lines.any { it.startsWith("#EXT-X-STREAM-INF:") }

        val topEncryption = detectEncryptionInHls(lines)

        if (!hasVariants) {
            val parsed = parseHlsMediaPlaylist(baseUrl, content)
            val estSize = if (parsed.totalDurationSec > 0) -1L else -1L
            val label = if (parsed.encryption == EncryptionType.AES_128_HLS) {
                "HLS Asli (AES-128)"
            } else {
                "HLS Asli (${parsed.segments.size} segmen)"
            }
            return ManifestProbeResult(
                variants = listOf(
                    StreamVariant(
                        url = baseUrl,
                        label = label,
                        resolution = MediaDetector.formatDuration(parsed.totalDurationSec),
                        estimatedSizeBytes = estSize,
                        mimeType = "video/mp4",
                        encryption = parsed.encryption,
                        streamType = if (parsed.encryption.isDownloadable) StreamType.HLS_PLAYLIST else StreamType.DRM_PROTECTED,
                        durationSec = parsed.totalDurationSec
                    )
                ),
                encryption = parsed.encryption,
                durationSec = parsed.totalDurationSec,
                message = if (!parsed.encryption.isDownloadable) {
                    "Stream dilindungi ${parsed.encryption.label} dan tidak dapat didekripsi."
                } else ""
            )
        }

        // Parse master playlist video variants + audio-only renditions
        val variants = mutableListOf<StreamVariant>()
        var idx = 0
        var approxDuration = 0.0
        var firstVariantEnc = topEncryption

        while (idx < lines.size) {
            val line = lines[idx]
            if (line.startsWith("#EXT-X-MEDIA:") && line.contains("TYPE=AUDIO", ignoreCase = true)) {
                val uriAttr = extractAttr(line, "URI")
                val name = extractAttr(line, "NAME").ifBlank { "Audio Track" }
                val lang = extractAttr(line, "LANGUAGE")
                if (uriAttr.isNotBlank()) {
                    val audioUrl = resolveUrl(baseUrl, uriAttr)
                    variants.add(
                        StreamVariant(
                            url = audioUrl,
                            label = "Audio Saja · $name" + if (lang.isNotBlank()) " ($lang)" else "",
                            resolution = "M4A / AAC",
                            isAudioOnly = true,
                            mimeType = "audio/mp4",
                            encryption = topEncryption,
                            streamType = StreamType.HLS_PLAYLIST,
                            language = lang
                        )
                    )
                }
            } else if (line.startsWith("#EXT-X-STREAM-INF:")) {
                val bw = extractAttr(line, "AVERAGE-BANDWIDTH").toLongOrNull()
                    ?: extractAttr(line, "BANDWIDTH").toLongOrNull() ?: 0L
                val res = extractAttr(line, "RESOLUTION")
                val codecs = extractAttr(line, "CODECS")
                val height = res.substringAfter('x', "").toIntOrNull() ?: 0
                var nextIdx = idx + 1
                while (nextIdx < lines.size && (lines[nextIdx].isBlank() || lines[nextIdx].startsWith("#"))) {
                    nextIdx++
                }
                if (nextIdx < lines.size) {
                    val variantUrl = resolveUrl(baseUrl, lines[nextIdx])
                    val qualityLabel = when {
                        height >= 2160 -> "2160p 4K"
                        height >= 1440 -> "1440p 2K"
                        height >= 1080 -> "1080p Full HD"
                        height >= 720 -> "720p HD"
                        height >= 480 -> "480p SD"
                        height >= 360 -> "360p"
                        height > 0 -> "${height}p"
                        res.isNotBlank() -> res
                        bw > 0 -> "${bw / 1000L} kbps"
                        else -> "Kualitas Standar"
                    }
                    variants.add(
                        StreamVariant(
                            url = variantUrl,
                            label = qualityLabel,
                            resolution = res,
                            bandwidthBps = bw,
                            codecs = codecs,
                            isAudioOnly = codecs.isNotBlank() && !codecs.contains("avc") && !codecs.contains("hev") && !codecs.contains("hvc") && !codecs.contains("vp") && !codecs.contains("av01") && res.isBlank(),
                            mimeType = "video/mp4",
                            encryption = topEncryption,
                            streamType = StreamType.HLS_PLAYLIST
                        )
                    )
                    idx = nextIdx
                }
            }
            idx++
        }

        // Peek first variant briefly to compute duration, estimated sizes, and real encryption method
        val sampleVideo = variants.firstOrNull { !it.isAudioOnly } ?: variants.firstOrNull()
        if (sampleVideo != null) {
            runCatching {
                val sub = fetchText(sampleVideo.url, referer, cookies, userAgent)
                val parsed = parseHlsMediaPlaylist(sampleVideo.url, sub)
                approxDuration = parsed.totalDurationSec
                firstVariantEnc = parsed.encryption
            }
        }

        val enriched = variants.map { v ->
            val est = if (approxDuration > 0 && v.bandwidthBps > 0) {
                ((v.bandwidthBps / 8.0) * approxDuration).toLong()
            } else -1L
            v.copy(
                estimatedSizeBytes = est,
                durationSec = approxDuration,
                encryption = firstVariantEnc,
                streamType = if (firstVariantEnc.isDownloadable) StreamType.HLS_PLAYLIST else StreamType.DRM_PROTECTED
            )
        }.sortedWith(
            compareBy<StreamVariant> { it.isAudioOnly }
                .thenByDescending { it.resolution.substringAfter('x', "0").toIntOrNull() ?: 0 }
                .thenByDescending { it.bandwidthBps }
        )

        val msg = when (firstVariantEnc) {
            EncryptionType.AES_128_HLS -> "Terenkripsi HLS AES-128 (kunci tersedia — bisa didekripsi & diunduh)."
            EncryptionType.NONE -> if (approxDuration > 0) "Durasi ~${MediaDetector.formatDuration(approxDuration)} · ${enriched.size} opsi kualitas." else "${enriched.size} opsi kualitas ditemukan."
            else -> "Stream dilindungi ${firstVariantEnc.label} (hardware DRM tidak dapat didekripsi)."
        }

        return ManifestProbeResult(
            variants = enriched,
            encryption = firstVariantEnc,
            durationSec = approxDuration,
            message = msg
        )
    }

    fun parseHlsMediaPlaylist(playlistUrl: String, content: String): ParsedHlsMediaPlaylist {
        val lines = content.lineSequence().map { it.trim() }.toList()
        var seq = 0L
        var currentKey: HlsKeyInfo? = null
        var initMapUrl: String? = null
        var nextDuration = 0.0
        var totalDuration = 0.0
        var encryption = EncryptionType.NONE
        val segments = mutableListOf<HlsSegment>()
        val isVod = lines.any { it == "#EXT-X-ENDLIST" }

        for (line in lines) {
            when {
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                    seq = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                }
                line.startsWith("#EXT-X-KEY:") -> {
                    val method = extractAttr(line, "METHOD").uppercase(Locale.ROOT)
                    val keyFormat = extractAttr(line, "KEYFORMAT").lowercase(Locale.ROOT)
                    val uri = extractAttr(line, "URI")
                    val iv = extractAttr(line, "IV")
                    when {
                        method == "NONE" -> currentKey = null
                        keyFormat.contains("widevine") || uri.contains("widevine", true) -> {
                            encryption = EncryptionType.DRM_WIDEVINE
                            currentKey = null
                        }
                        keyFormat.contains("playready") || uri.contains("playready", true) -> {
                            encryption = EncryptionType.DRM_PLAYREADY
                            currentKey = null
                        }
                        keyFormat.contains("streamingkeydelivery") || uri.startsWith("skd://", true) -> {
                            encryption = EncryptionType.DRM_FAIRPLAY
                            currentKey = null
                        }
                        method == "AES-128" && uri.isNotBlank() -> {
                            if (encryption.isDownloadable) encryption = EncryptionType.AES_128_HLS
                            currentKey = HlsKeyInfo(
                                method = method,
                                uri = resolveUrl(playlistUrl, uri),
                                ivHex = iv
                            )
                        }
                        method.contains("SAMPLE-AES") -> {
                            encryption = if (encryption == EncryptionType.NONE) EncryptionType.DRM_UNKNOWN else encryption
                            currentKey = null
                        }
                    }
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    val mapUri = extractAttr(line, "URI")
                    if (mapUri.isNotBlank()) {
                        initMapUrl = resolveUrl(playlistUrl, mapUri)
                    }
                }
                line.startsWith("#EXTINF:") -> {
                    nextDuration = line.substringAfter(':').substringBefore(',').trim().toDoubleOrNull() ?: 0.0
                }
                line.isNotBlank() && !line.startsWith("#") -> {
                    segments.add(
                        HlsSegment(
                            url = resolveUrl(playlistUrl, line),
                            durationSec = nextDuration,
                            sequence = seq,
                            keyInfo = currentKey
                        )
                    )
                    totalDuration += nextDuration
                    nextDuration = 0.0
                    seq++
                }
            }
        }

        return ParsedHlsMediaPlaylist(
            playlistUrl = playlistUrl,
            initMapUrl = initMapUrl,
            segments = segments,
            totalDurationSec = totalDuration,
            encryption = encryption,
            isLive = !isVod && segments.isNotEmpty()
        )
    }

    private fun detectEncryptionInHls(lines: List<String>): EncryptionType {
        for (line in lines) {
            if (line.startsWith("#EXT-X-KEY:") || line.startsWith("#EXT-X-SESSION-KEY:")) {
                val method = extractAttr(line, "METHOD").uppercase(Locale.ROOT)
                val kf = extractAttr(line, "KEYFORMAT").lowercase(Locale.ROOT)
                val uri = extractAttr(line, "URI").lowercase(Locale.ROOT)
                when {
                    kf.contains("widevine") || uri.contains("widevine") -> return EncryptionType.DRM_WIDEVINE
                    kf.contains("playready") || uri.contains("playready") -> return EncryptionType.DRM_PLAYREADY
                    kf.contains("streamingkeydelivery") || uri.startsWith("skd://") -> return EncryptionType.DRM_FAIRPLAY
                    method == "SAMPLE-AES" || method == "SAMPLE-AES-CTR" -> return EncryptionType.DRM_UNKNOWN
                    method == "AES-128" -> return EncryptionType.AES_128_HLS
                }
            }
        }
        return EncryptionType.NONE
    }

    private fun parseDashManifest(
        baseUrl: String,
        xml: String,
        title: String
    ): ManifestProbeResult {
        var encryption = EncryptionType.NONE
        val lowerXml = xml.lowercase(Locale.ROOT)
        if (lowerXml.contains("contentprotection")) {
            encryption = when {
                lowerXml.contains("edef8ba9-79d6-4ace-a3c8-27dcd51d21ed") || lowerXml.contains("widevine") ->
                    EncryptionType.DRM_WIDEVINE
                lowerXml.contains("9a04f079-9840-4286-ab92-e65be0885f95") || lowerXml.contains("playready") ->
                    EncryptionType.DRM_PLAYREADY
                lowerXml.contains("94ce86fb-07ff-4f43-adb8-93d2fa968ca2") || lowerXml.contains("fairplay") ->
                    EncryptionType.DRM_FAIRPLAY
                else -> EncryptionType.DRM_UNKNOWN
            }
        }

        val variants = mutableListOf<StreamVariant>()
        var mpdDurationSec = 0.0
        runCatching {
            val factory = XmlPullParserFactory.newInstance().apply { isNamespaceAware = false }
            val parser = factory.newPullParser()
            parser.setInput(StringReader(xml))

            var currentAdaptationMime = ""
            var currentAdaptationContentType = ""
            var currentLang = ""
            var currentRepId = ""
            var currentRepWidth = 0
            var currentRepHeight = 0
            var currentRepBandwidth = 0L
            var currentRepCodecs = ""
            var currentBaseUrl = ""
            var inRep = false
            var inBaseUrl = false

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> when (parser.name.lowercase(Locale.ROOT)) {
                        "mpd" -> {
                            val dur = parser.getAttributeValue(null, "mediaPresentationDuration").orEmpty()
                            mpdDurationSec = parseIsoDuration(dur)
                        }
                        "adaptationset" -> {
                            currentAdaptationMime = parser.getAttributeValue(null, "mimeType").orEmpty()
                            currentAdaptationContentType = parser.getAttributeValue(null, "contentType").orEmpty()
                            currentLang = parser.getAttributeValue(null, "lang").orEmpty()
                        }
                        "representation" -> {
                            inRep = true
                            currentRepId = parser.getAttributeValue(null, "id").orEmpty()
                            currentRepWidth = parser.getAttributeValue(null, "width")?.toIntOrNull() ?: 0
                            currentRepHeight = parser.getAttributeValue(null, "height")?.toIntOrNull() ?: 0
                            currentRepBandwidth = parser.getAttributeValue(null, "bandwidth")?.toLongOrNull() ?: 0L
                            currentRepCodecs = parser.getAttributeValue(null, "codecs").orEmpty()
                            val repMime = parser.getAttributeValue(null, "mimeType")
                            if (!repMime.isNullOrBlank()) currentAdaptationMime = repMime
                            currentBaseUrl = ""
                        }
                        "baseurl" -> inBaseUrl = true
                    }
                    XmlPullParser.TEXT -> {
                        if (inBaseUrl && inRep) {
                            currentBaseUrl = parser.text.trim()
                        }
                    }
                    XmlPullParser.END_TAG -> when (parser.name.lowercase(Locale.ROOT)) {
                        "baseurl" -> inBaseUrl = false
                        "representation" -> {
                            val isAudio = currentAdaptationContentType.equals("audio", true) ||
                                currentAdaptationMime.startsWith("audio/", true)
                            val targetUrl = if (currentBaseUrl.isNotBlank()) {
                                resolveUrl(baseUrl, currentBaseUrl)
                            } else baseUrl
                            val label = when {
                                isAudio -> "Audio Saja" + (if (currentLang.isNotBlank()) " ($currentLang)" else "") +
                                    (if (currentRepBandwidth > 0) " · ${currentRepBandwidth / 1000}k" else "")
                                currentRepHeight >= 2160 -> "2160p 4K"
                                currentRepHeight >= 1080 -> "1080p Full HD"
                                currentRepHeight >= 720 -> "720p HD"
                                currentRepHeight >= 480 -> "480p SD"
                                currentRepHeight > 0 -> "${currentRepHeight}p"
                                currentRepId.isNotBlank() -> "Stream $currentRepId"
                                else -> "Video DASH"
                            }
                            val est = if (mpdDurationSec > 0 && currentRepBandwidth > 0) {
                                ((currentRepBandwidth / 8.0) * mpdDurationSec).toLong()
                            } else -1L
                            variants.add(
                                StreamVariant(
                                    url = targetUrl,
                                    label = label,
                                    resolution = if (currentRepWidth > 0 && currentRepHeight > 0) "${currentRepWidth}×$currentRepHeight" else "",
                                    bandwidthBps = currentRepBandwidth,
                                    estimatedSizeBytes = est,
                                    isAudioOnly = isAudio,
                                    codecs = currentRepCodecs,
                                    mimeType = currentAdaptationMime.ifBlank { if (isAudio) "audio/mp4" else "video/mp4" },
                                    encryption = encryption,
                                    streamType = if (encryption.isDownloadable) StreamType.DASH_MANIFEST else StreamType.DRM_PROTECTED,
                                    durationSec = mpdDurationSec,
                                    language = currentLang,
                                    isDash = true
                                )
                            )
                            inRep = false
                        }
                    }
                }
                eventType = parser.next()
            }
        }

        val sorted = variants.sortedWith(
            compareBy<StreamVariant> { it.isAudioOnly }
                .thenByDescending { it.resolution.substringAfter('×', "0").toIntOrNull() ?: 0 }
                .thenByDescending { it.bandwidthBps }
        )

        val msg = if (!encryption.isDownloadable) {
            "Stream DASH dilindungi ${encryption.label}. DRM hardware tidak dapat didekripsi."
        } else if (sorted.isEmpty()) {
            "Manifest DASH terdeteksi ($title), tetapi tidak ada BaseURL langsung."
        } else {
            "${sorted.size} opsi kualitas DASH ditemukan."
        }

        return ManifestProbeResult(
            variants = sorted,
            encryption = encryption,
            durationSec = mpdDurationSec,
            message = msg
        )
    }

    private fun parseIsoDuration(iso: String): Double {
        if (!iso.startsWith("PT", true) && !iso.startsWith("P", true)) return 0.0
        val h = Regex("(\\d+(?:\\.\\d+)?)H").find(iso)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
        val m = Regex("(\\d+(?:\\.\\d+)?)M").find(iso)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
        val s = Regex("(\\d+(?:\\.\\d+)?)S").find(iso)?.groupValues?.get(1)?.toDoubleOrNull() ?: 0.0
        return h * 3600 + m * 60 + s
    }

    private fun extractAttr(line: String, attrName: String): String {
        val afterColon = line.substringAfter(':', "")
        val quoted = Regex("""(?:^|,)\s*$attrName="([^"]*)"""", RegexOption.IGNORE_CASE)
            .find(afterColon)
        if (quoted != null) return quoted.groupValues[1]
        val unquoted = Regex("""(?:^|,)\s*$attrName=([^,\s]+)""", RegexOption.IGNORE_CASE)
            .find(afterColon)
        return unquoted?.groupValues?.get(1).orEmpty()
    }
}
