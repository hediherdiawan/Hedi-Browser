package com.example.engine

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import com.example.data.BrowserRepository
import com.example.data.local.DownloadEntity
import com.example.data.local.DownloadStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

data class LiveStreamStatus(
    val downloadId: String,
    val completedSegments: Int,
    val totalSegments: Int,
    val isEncryptedAes: Boolean,
    val label: String
)

/**
 * Parallel HLS (.m3u8) stream downloader with RFC 8216 AES-128 segment decryption,
 * #EXT-X-MAP init segment support, automatic segment merging, and MediaStore export
 * into Movies/HediBrowser (video) or Music/HediBrowser (audio).
 *
 * Honestly refuses hardware DRM schemes (Widevine / PlayReady / FairPlay) which
 * cannot be decrypted without a platform CDM license.
 */
class StreamDownloader(
    private val context: Context,
    private val repository: BrowserRepository,
    private val notifications: BrowserNotifications
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(40, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _liveMetrics = MutableStateFlow<Map<String, LiveDownloadMetrics>>(emptyMap())
    val liveMetrics: StateFlow<Map<String, LiveDownloadMetrics>> = _liveMetrics.asStateFlow()

    private val _streamStatus = MutableStateFlow<Map<String, LiveStreamStatus>>(emptyMap())
    val streamStatus: StateFlow<Map<String, LiveStreamStatus>> = _streamStatus.asStateFlow()

    private fun downloadDir(): File {
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "HediBrowser")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun tempDir(id: String): File {
        val dir = File(downloadDir(), ".hls_$id")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun resolveUniqueFile(fileName: String): File {
        val clean = fileName.replace(Regex("[/\\\\:*?\"<>|]"), "_").ifBlank { "stream_video.mp4" }
        val base = clean.substringBeforeLast('.', clean)
        val ext = if (clean.contains('.')) ".${clean.substringAfterLast('.')}" else ".ts"
        var candidate = File(downloadDir(), "$base$ext")
        var counter = 1
        while (candidate.exists()) {
            candidate = File(downloadDir(), "${base}_($counter)$ext")
            counter++
        }
        return candidate
    }

    fun enqueueHlsStream(
        playlistUrl: String,
        fileName: String,
        isAudioOnly: Boolean,
        referer: String = "",
        cookies: String = "",
        userAgent: String? = null,
        threadCount: Int = 4
    ): String {
        val id = UUID.randomUUID().toString()
        val safeThreads = threadCount.coerceIn(1, 8)
        val desiredExt = if (isAudioOnly) ".m4a" else ".ts"
        val cleanName = if (fileName.contains('.')) {
            val base = fileName.substringBeforeLast('.')
            "$base$desiredExt"
        } else {
            "${fileName.ifBlank { "hedi_stream" }}$desiredExt"
        }
        val mime = if (isAudioOnly) "audio/mp4" else "video/mp2t"
        val entity = DownloadEntity(
            id = id,
            fileName = cleanName,
            url = playlistUrl,
            mimeType = mime,
            threadCount = safeThreads,
            status = DownloadStatus.PROBING.name
        )

        val job = scope.launch {
            try {
                repository.upsertDownload(entity)
                val targetFile = resolveUniqueFile(cleanName)
                notifications.notifyDownloadStarted(id.hashCode(), targetFile.name)

                // 1. Fetch playlist; if it's a master playlist, pick best quality (or audio track)
                val rawContent = StreamManifestParser.fetchText(playlistUrl, referer, cookies, userAgent)
                val mediaPlaylistUrl: String
                val mediaPlaylistText: String
                if (rawContent.contains("#EXT-X-STREAM-INF:")) {
                    val probe = StreamManifestParser.probeMedia(
                        DetectedMedia(
                            url = playlistUrl,
                            title = cleanName,
                            kind = if (isAudioOnly) MediaKind.AUDIO else MediaKind.VIDEO,
                            mimeType = "application/vnd.apple.mpegurl",
                            streamType = StreamType.HLS_PLAYLIST,
                            referer = referer,
                            cookies = cookies
                        ),
                        userAgent
                    )
                    if (!probe.encryption.isDownloadable) {
                        error("Stream dilindungi ${probe.encryption.label} dan tidak dapat didekripsi.")
                    }
                    val chosen = if (isAudioOnly) {
                        probe.variants.firstOrNull { it.isAudioOnly } ?: probe.variants.firstOrNull()
                    } else {
                        probe.variants.firstOrNull { !it.isAudioOnly } ?: probe.variants.firstOrNull()
                    } ?: error("Tidak ada varian kualitas dalam playlist HLS")
                    mediaPlaylistUrl = chosen.url
                    mediaPlaylistText = StreamManifestParser.fetchText(mediaPlaylistUrl, referer, cookies, userAgent)
                } else {
                    mediaPlaylistUrl = playlistUrl
                    mediaPlaylistText = rawContent
                }

                // 2. Parse segments & encryption info
                val parsed = StreamManifestParser.parseHlsMediaPlaylist(mediaPlaylistUrl, mediaPlaylistText)
                if (!parsed.encryption.isDownloadable) {
                    error("Stream dilindungi ${parsed.encryption.label} (hardware DRM tidak dapat didekripsi).")
                }
                if (parsed.segments.isEmpty()) {
                    error("Playlist HLS tidak berisi segmen video/audio")
                }

                val isAes = parsed.encryption == EncryptionType.AES_128_HLS
                val totalSegs = parsed.segments.size
                val segDir = tempDir(id)
                val completedSegs = AtomicInteger(0)
                val totalBytesDownloaded = AtomicLong(0L)
                val startTime = System.currentTimeMillis()
                val keyCache = ConcurrentHashMap<String, ByteArray>()

                val finalExt = if (parsed.initMapUrl != null) {
                    if (isAudioOnly) ".m4a" else ".mp4"
                } else {
                    if (isAudioOnly) ".aac" else ".ts"
                }
                val finalMime = when (finalExt) {
                    ".mp4" -> "video/mp4"
                    ".m4a" -> "audio/mp4"
                    ".aac" -> "audio/aac"
                    else -> "video/mp2t"
                }
                val finalTarget = resolveUniqueFile(targetFile.name.substringBeforeLast('.') + finalExt)

                repository.upsertDownload(
                    entity.copy(
                        fileName = finalTarget.name,
                        mimeType = finalMime,
                        localPath = finalTarget.absolutePath,
                        supportsRange = true,
                        status = DownloadStatus.DOWNLOADING.name
                    )
                )

                suspend fun updateTelemetry() {
                    val done = completedSegs.get()
                    val bytes = totalBytesDownloaded.get()
                    val elapsedSec = ((System.currentTimeMillis() - startTime) / 1000.0).coerceAtLeast(0.5)
                    val speed = (bytes / elapsedSec).toLong()
                    val estimatedTotal = if (done > 0) (bytes * totalSegs) / done else -1L
                    val encLabel = if (isAes) " · Dekripsi AES-128" else ""
                    _streamStatus.update {
                        it + (id to LiveStreamStatus(id, done, totalSegs, isAes, "Segmen $done/$totalSegs$encLabel"))
                    }
                    _liveMetrics.update { map ->
                        val prev = map[id]?.speedHistory ?: emptyList()
                        map + (id to LiveDownloadMetrics(
                            downloadId = id,
                            downloadedBytes = bytes,
                            totalBytes = estimatedTotal,
                            speedBytesPerSec = speed,
                            threadProgress = List(safeThreads) { t ->
                                (done.toFloat() / totalSegs.coerceAtLeast(1)).coerceIn(0f, 1f)
                            },
                            speedHistory = (prev + speed).takeLast(20)
                        ))
                    }
                    repository.updateDownloadProgress(
                        id = id,
                        downloadedBytes = bytes,
                        totalBytes = estimatedTotal,
                        status = DownloadStatus.DOWNLOADING.name,
                        supportsRange = true,
                        localPath = finalTarget.absolutePath
                    )
                }

                // 3. Download init segment if fMP4 (#EXT-X-MAP)
                val initFile = parsed.initMapUrl?.let { mapUrl ->
                    val f = File(segDir, "init.mp4")
                    val bytes = downloadBytesWithRetry(mapUrl, referer, cookies, userAgent)
                    f.writeBytes(bytes)
                    totalBytesDownloaded.addAndGet(bytes.size.toLong())
                    f
                }

                // 4. Download & decrypt all segments in parallel
                val sem = Semaphore(safeThreads)
                val segmentFiles = Array(totalSegs) { idx -> File(segDir, String.format("seg_%05d.bin", idx)) }

                coroutineScope {
                    parsed.segments.mapIndexed { idx, segment ->
                        async(Dispatchers.IO) {
                            sem.withPermit {
                                if (!isActive) throw CancellationException()
                                val raw = downloadBytesWithRetry(segment.url, referer, cookies, userAgent)
                                val plain = if (segment.keyInfo != null && segment.keyInfo.method == "AES-128") {
                                    val keyBytes = keyCache.getOrPut(segment.keyInfo.uri) {
                                        downloadBytesWithRetry(segment.keyInfo.uri, referer, cookies, userAgent)
                                    }
                                    decryptAes128(raw, keyBytes, segment.keyInfo.ivHex, segment.sequence)
                                } else raw
                                segmentFiles[idx].writeBytes(plain)
                                totalBytesDownloaded.addAndGet(plain.size.toLong())
                                completedSegs.incrementAndGet()
                                updateTelemetry()
                            }
                        }
                    }.awaitAll()
                }

                // 5. Merge sequentially into final playable video/audio file
                withContext(Dispatchers.IO) {
                    FileOutputStream(finalTarget, false).use { out ->
                        val buffer = ByteArray(64 * 1024)
                        initFile?.let { init ->
                            FileInputStream(init).use { input ->
                                while (true) {
                                    val r = input.read(buffer)
                                    if (r == -1) break
                                    out.write(buffer, 0, r)
                                }
                            }
                        }
                        for (sf in segmentFiles) {
                            if (!sf.exists()) continue
                            FileInputStream(sf).use { input ->
                                while (true) {
                                    val r = input.read(buffer)
                                    if (r == -1) break
                                    out.write(buffer, 0, r)
                                }
                            }
                        }
                        out.flush()
                    }
                    segDir.deleteRecursively()
                }

                // Also export cleanly to public Movies/Music via MediaStore
                saveToPublicMediaStore(finalTarget, finalMime, isAudioOnly)

                val finalSize = finalTarget.length()
                repository.updateDownloadProgress(
                    id = id,
                    downloadedBytes = finalSize,
                    totalBytes = finalSize,
                    status = DownloadStatus.COMPLETED.name,
                    supportsRange = true,
                    localPath = finalTarget.absolutePath,
                    completedAt = System.currentTimeMillis()
                )
                _liveMetrics.update { it - id }
                _streamStatus.update { it - id }
                notifications.notifyDownloadCompleted(id.hashCode(), finalTarget.name)
            } catch (e: CancellationException) {
                repository.updateDownloadStatus(id, DownloadStatus.PAUSED.name, "Dihentikan")
                _liveMetrics.update { it - id }
                _streamStatus.update { it - id }
                throw e
            } catch (e: Exception) {
                Log.e("StreamDownloader", "HLS download failed for $playlistUrl", e)
                repository.updateDownloadStatus(
                    id,
                    DownloadStatus.FAILED.name,
                    e.localizedMessage ?: "Gagal mengunduh stream HLS"
                )
                _liveMetrics.update { it - id }
                _streamStatus.update { it - id }
                notifications.notifyDownloadFailed(id.hashCode(), cleanName)
            } finally {
                activeJobs.remove(id)
            }
        }
        activeJobs[id] = job
        return id
    }

    fun cancel(id: String) {
        activeJobs.remove(id)?.cancel()
    }

    fun isActiveStream(id: String): Boolean = activeJobs[id]?.isActive == true

    private suspend fun downloadBytesWithRetry(
        url: String,
        referer: String,
        cookies: String,
        userAgent: String?,
        attempts: Int = 3
    ): ByteArray = withContext(Dispatchers.IO) {
        var lastError: Throwable? = null
        repeat(attempts) { attempt ->
            try {
                val req = StreamManifestParser.buildRequest(url, referer, cookies, userAgent)
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code} untuk segmen")
                    return@withContext resp.body?.bytes() ?: error("Segmen kosong")
                }
            } catch (e: Exception) {
                lastError = e
                if (attempt < attempts - 1) kotlinx.coroutines.delay(450L * (attempt + 1))
            }
        }
        throw lastError ?: IllegalStateException("Gagal mengunduh segmen")
    }

    private fun decryptAes128(
        cipherBytes: ByteArray,
        keyBytes: ByteArray,
        ivHex: String,
        sequence: Long
    ): ByteArray {
        require(keyBytes.size == 16) { "Kunci AES-128 tidak valid (${keyBytes.size} byte)" }
        val ivBytes = if (ivHex.isNotBlank()) {
            parseHexIv(ivHex)
        } else {
            // RFC 8216 default IV: big-endian 128-bit media sequence number
            ByteBuffer.allocate(16).putLong(0L).putLong(sequence).array()
        }
        val secretKey = SecretKeySpec(keyBytes, "AES")
        val ivSpec = IvParameterSpec(ivBytes)
        return try {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey, ivSpec)
            cipher.doFinal(cipherBytes)
        } catch (_: Exception) {
            val cipher = Cipher.getInstance("AES/CBC/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey, ivSpec)
            cipher.doFinal(cipherBytes)
        }
    }

    private fun parseHexIv(raw: String): ByteArray {
        val hex = raw.removePrefix("0x").removePrefix("0X").padStart(32, '0').takeLast(32)
        return ByteArray(16) { i ->
            hex.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    private fun saveToPublicMediaStore(file: File, mimeType: String, isAudio: Boolean) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        runCatching {
            val (collection, relPath) = if (isAudio) {
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_MUSIC}/HediBrowser"
            } else {
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI to "${Environment.DIRECTORY_MOVIES}/HediBrowser"
            }
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
                put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
                put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
            }
            val uri = context.contentResolver.insert(collection, values) ?: return
            context.contentResolver.openOutputStream(uri)?.use { out ->
                FileInputStream(file).use { input -> input.copyTo(out) }
            }
        }
    }
}
