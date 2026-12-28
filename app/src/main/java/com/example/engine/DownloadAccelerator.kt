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
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

data class LiveDownloadMetrics(
    val downloadId: String,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val speedBytesPerSec: Long = 0L,
    val threadProgress: List<Float> = emptyList(),
    val speedHistory: List<Long> = emptyList()
)

/**
 * Multi-threaded HTTP Range download accelerator powered by OkHttp.
 * Supports dynamic 1–8 parallel segment threads, pause/resume from existing
 * segment files, live per-thread progress telemetry, and automatic fallback
 * to single-stream download if the server does not advertise byte ranges.
 */
class DownloadAccelerator(
    private val context: Context,
    private val repository: BrowserRepository,
    private val notifications: BrowserNotifications
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _liveMetrics = MutableStateFlow<Map<String, LiveDownloadMetrics>>(emptyMap())
    val liveMetrics: StateFlow<Map<String, LiveDownloadMetrics>> = _liveMetrics.asStateFlow()

    private val _aggregateSpeed = MutableStateFlow(0L)
    val aggregateSpeed: StateFlow<Long> = _aggregateSpeed.asStateFlow()

    private val _speedSparkline = MutableStateFlow<List<Long>>(List(24) { 0L })
    val speedSparkline: StateFlow<List<Long>> = _speedSparkline.asStateFlow()

    init {
        scope.launch {
            while (isActive) {
                delay(700L)
                val totalSpeed = _liveMetrics.value.values.sumOf { it.speedBytesPerSec }
                _aggregateSpeed.value = totalSpeed
                _speedSparkline.update { current ->
                    (current.drop(1) + totalSpeed)
                }
            }
        }
    }

    private fun downloadDir(): File {
        val dir = File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "HediBrowser")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun tempDir(id: String): File {
        val dir = File(downloadDir(), ".parts_$id")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    private fun resolveUniqueFile(fileName: String): File {
        val clean = fileName.replace(Regex("[/\\\\:*?\"<>|]"), "_").ifBlank { "download.bin" }
        val base = clean.substringBeforeLast('.', clean)
        val ext = if (clean.contains('.')) ".${clean.substringAfterLast('.')}" else ""
        var candidate = File(downloadDir(), clean)
        var counter = 1
        while (candidate.exists()) {
            candidate = File(downloadDir(), "${base}_($counter)$ext")
            counter++
        }
        return candidate
    }

    fun enqueue(
        url: String,
        fileName: String,
        mimeType: String = "application/octet-stream",
        threadCount: Int = 4,
        userAgent: String? = null,
        referer: String? = null,
        cookies: String? = null
    ): String {
        val id = UUID.randomUUID().toString()
        val safeThreads = threadCount.coerceIn(1, 8)
        val entity = DownloadEntity(
            id = id,
            fileName = fileName.ifBlank { MediaDetector.deriveFileName(url, mimeType = mimeType) },
            url = url,
            mimeType = mimeType,
            threadCount = safeThreads,
            status = DownloadStatus.QUEUED.name
        )
        scope.launch {
            repository.upsertDownload(entity)
            startJob(entity, userAgent, referer, cookies)
        }
        return id
    }

    fun resume(entity: DownloadEntity, userAgent: String? = null, referer: String? = null, cookies: String? = null) {
        if (activeJobs[entity.id]?.isActive == true) return
        scope.launch {
            repository.updateDownloadStatus(entity.id, DownloadStatus.PROBING.name)
            startJob(entity, userAgent, referer, cookies)
        }
    }

    fun pause(id: String) {
        activeJobs.remove(id)?.cancel()
        scope.launch {
            repository.updateDownloadStatus(id, DownloadStatus.PAUSED.name)
            _liveMetrics.update { it - id }
        }
    }

    fun delete(entity: DownloadEntity, deleteFile: Boolean = true) {
        activeJobs.remove(entity.id)?.cancel()
        scope.launch {
            _liveMetrics.update { it - entity.id }
            tempDir(entity.id).deleteRecursively()
            if (deleteFile && entity.localPath.isNotBlank()) {
                runCatching { File(entity.localPath).delete() }
            }
            repository.deleteDownload(entity)
        }
    }

    private fun startJob(entity: DownloadEntity, userAgent: String?, referer: String?, cookies: String?) {
        val job = scope.launch {
            val id = entity.id
            try {
                repository.updateDownloadStatus(id, DownloadStatus.PROBING.name)
                val probe = probeServer(entity.url, userAgent, referer, cookies)
                val totalBytes = probe.contentLength
                val supportsRange = probe.acceptRanges && totalBytes >= MIN_MULTI_THREAD_BYTES && entity.threadCount > 1
                val activeThreads = if (supportsRange) entity.threadCount else 1

                val targetFile = if (entity.localPath.isNotBlank() && File(entity.localPath).parentFile == downloadDir()) {
                    File(entity.localPath)
                } else {
                    resolveUniqueFile(entity.fileName)
                }
                val finalMime = probe.contentType.ifBlank { entity.mimeType }
                val updated = entity.copy(
                    fileName = targetFile.name,
                    mimeType = finalMime,
                    totalBytes = totalBytes,
                    supportsRange = supportsRange,
                    localPath = targetFile.absolutePath,
                    status = DownloadStatus.DOWNLOADING.name,
                    errorMessage = ""
                )
                repository.upsertDownload(updated)
                notifications.notifyDownloadStarted(id.hashCode(), updated.fileName)

                val downloadedCounter = AtomicLong(0L)
                val threadProgress = FloatArray(activeThreads) { 0f }

                val monitorJob = launch {
                    var lastBytes = 0L
                    var lastTime = System.currentTimeMillis()
                    while (isActive) {
                        delay(500L)
                        val now = System.currentTimeMillis()
                        val currentBytes = downloadedCounter.get()
                        val elapsed = (now - lastTime).coerceAtLeast(1L)
                        val speed = ((currentBytes - lastBytes).coerceAtLeast(0L) * 1000L) / elapsed
                        lastBytes = currentBytes
                        lastTime = now

                        _liveMetrics.update { map ->
                            val prevHistory = map[id]?.speedHistory ?: emptyList()
                            map + (id to LiveDownloadMetrics(
                                downloadId = id,
                                downloadedBytes = currentBytes,
                                totalBytes = totalBytes,
                                speedBytesPerSec = speed,
                                threadProgress = threadProgress.toList(),
                                speedHistory = (prevHistory + speed).takeLast(20)
                            ))
                        }

                        repository.updateDownloadProgress(
                            id = id,
                            downloadedBytes = currentBytes,
                            totalBytes = totalBytes,
                            status = DownloadStatus.DOWNLOADING.name,
                            supportsRange = supportsRange,
                            localPath = targetFile.absolutePath
                        )
                    }
                }

                try {
                    if (supportsRange) {
                        downloadMultiThreaded(
                            id = id,
                            url = entity.url,
                            targetFile = targetFile,
                            totalBytes = totalBytes,
                            threadCount = activeThreads,
                            userAgent = userAgent,
                            referer = referer,
                            cookies = cookies,
                            downloadedCounter = downloadedCounter,
                            threadProgress = threadProgress
                        )
                    } else {
                        downloadSingleStream(
                            url = entity.url,
                            targetFile = targetFile,
                            totalBytes = totalBytes,
                            userAgent = userAgent,
                            referer = referer,
                            cookies = cookies,
                            downloadedCounter = downloadedCounter,
                            threadProgress = threadProgress
                        )
                    }
                } finally {
                    monitorJob.cancel()
                }

                val finalSize = targetFile.length()
                repository.updateDownloadProgress(
                    id = id,
                    downloadedBytes = finalSize,
                    totalBytes = if (totalBytes > 0) totalBytes else finalSize,
                    status = DownloadStatus.COMPLETED.name,
                    supportsRange = supportsRange,
                    localPath = targetFile.absolutePath,
                    completedAt = System.currentTimeMillis()
                )
                _liveMetrics.update { it - id }
                notifications.notifyDownloadCompleted(id.hashCode(), targetFile.name)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("DownloadAccelerator", "Download failed for ${entity.url}", e)
                repository.updateDownloadStatus(
                    id,
                    DownloadStatus.FAILED.name,
                    e.localizedMessage ?: "Gagal mengunduh file"
                )
                _liveMetrics.update { it - id }
                notifications.notifyDownloadFailed(id.hashCode(), entity.fileName)
            } finally {
                activeJobs.remove(id)
            }
        }
        activeJobs[entity.id] = job
    }

    private data class ProbeResult(
        val contentLength: Long,
        val acceptRanges: Boolean,
        val contentType: String
    )

    private fun applyHeaders(builder: Request.Builder, userAgent: String?, referer: String?, cookies: String?): Request.Builder {
        builder.header("User-Agent", userAgent?.ifBlank { null } ?: DEFAULT_UA)
        if (!referer.isNullOrBlank() && referer.startsWith("http")) {
            builder.header("Referer", referer)
            runCatching {
                val u = android.net.Uri.parse(referer)
                if (!u.scheme.isNullOrBlank() && !u.host.isNullOrBlank()) {
                    builder.header("Origin", "${u.scheme}://${u.host}")
                }
            }
        }
        if (!cookies.isNullOrBlank()) {
            builder.header("Cookie", cookies)
        }
        return builder
    }

    private fun probeServer(url: String, userAgent: String?, referer: String?, cookies: String?): ProbeResult {
        // First try HEAD
        runCatching {
            val req = applyHeaders(Request.Builder().url(url).head(), userAgent, referer, cookies).build()
            client.newCall(req).execute().use { resp ->
                if (resp.isSuccessful) {
                    val len = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                    val ranges = resp.header("Accept-Ranges")?.equals("bytes", ignoreCase = true) == true
                    val ct = resp.header("Content-Type")?.substringBefore(';')?.trim().orEmpty()
                    if (len > 0) return ProbeResult(len, ranges, ct)
                }
            }
        }
        // Fallback: tiny byte range GET probe
        runCatching {
            val req = applyHeaders(
                Request.Builder().url(url).header("Range", "bytes=0-0"),
                userAgent,
                referer,
                cookies
            ).build()
            client.newCall(req).execute().use { resp ->
                val contentRange = resp.header("Content-Range")
                val ct = resp.header("Content-Type")?.substringBefore(';')?.trim().orEmpty()
                if (resp.code == 206 && contentRange != null && contentRange.contains('/')) {
                    val total = contentRange.substringAfter('/').toLongOrNull() ?: -1L
                    return ProbeResult(total, true, ct)
                }
                val len = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                return ProbeResult(len, false, ct)
            }
        }
        return ProbeResult(-1L, false, "")
    }

    private suspend fun downloadMultiThreaded(
        id: String,
        url: String,
        targetFile: File,
        totalBytes: Long,
        threadCount: Int,
        userAgent: String?,
        referer: String?,
        cookies: String?,
        downloadedCounter: AtomicLong,
        threadProgress: FloatArray
    ) = coroutineScope {
        val partsFolder = tempDir(id)
        val chunkSize = totalBytes / threadCount
        val partFiles = Array(threadCount) { idx -> File(partsFolder, "part_$idx.tmp") }

        // Pre-seed already downloaded bytes for seamless Resume
        val initialSum = partFiles.indices.sumOf { idx ->
            val len = if (partFiles[idx].exists()) partFiles[idx].length() else 0L
            val expectedEnd = if (idx == threadCount - 1) totalBytes - 1 else (idx + 1) * chunkSize - 1
            val expectedLen = (expectedEnd - idx * chunkSize) + 1
            threadProgress[idx] = (len.toFloat() / expectedLen.coerceAtLeast(1L)).coerceIn(0f, 1f)
            len
        }
        downloadedCounter.set(initialSum)

        val tasks = (0 until threadCount).map { idx ->
            async(Dispatchers.IO) {
                val start = idx * chunkSize
                val end = if (idx == threadCount - 1) totalBytes - 1 else (idx + 1) * chunkSize - 1
                val partLen = (end - start) + 1
                val partFile = partFiles[idx]
                val existing = if (partFile.exists()) partFile.length() else 0L
                if (existing >= partLen) {
                    threadProgress[idx] = 1f
                    return@async
                }

                val resumeStart = start + existing
                val req = applyHeaders(
                    Request.Builder().url(url).header("Range", "bytes=$resumeStart-$end"),
                    userAgent,
                    referer,
                    cookies
                ).build()

                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful && resp.code != 206) {
                        error("HTTP ${resp.code} pada thread ${idx + 1}")
                    }
                    val body = resp.body ?: error("Body kosong")
                    body.byteStream().use { input ->
                        FileOutputStream(partFile, existing > 0).use { output ->
                            val buffer = ByteArray(16 * 1024)
                            var writtenInPart = existing
                            while (isActive) {
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                writtenInPart += read
                                downloadedCounter.addAndGet(read.toLong())
                                threadProgress[idx] = (writtenInPart.toFloat() / partLen.coerceAtLeast(1L)).coerceIn(0f, 1f)
                            }
                            output.flush()
                        }
                    }
                }
            }
        }
        tasks.awaitAll()

        // Merge parts sequentially into final target file
        FileOutputStream(targetFile, false).use { out ->
            val buffer = ByteArray(64 * 1024)
            for (part in partFiles) {
                FileInputStream(part).use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        out.write(buffer, 0, read)
                    }
                }
            }
            out.flush()
        }
        partsFolder.deleteRecursively()
    }

    private suspend fun downloadSingleStream(
        url: String,
        targetFile: File,
        totalBytes: Long,
        userAgent: String?,
        referer: String?,
        cookies: String?,
        downloadedCounter: AtomicLong,
        threadProgress: FloatArray
    ) = withContext(Dispatchers.IO) {
        val req = applyHeaders(Request.Builder().url(url), userAgent, referer, cookies).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            val body = resp.body ?: error("Body kosong")
            val effectiveTotal = if (totalBytes > 0) totalBytes else body.contentLength()
            body.byteStream().use { input ->
                FileOutputStream(targetFile, false).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var written = 0L
                    while (isActive) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        written += read
                        downloadedCounter.set(written)
                        if (effectiveTotal > 0) {
                            threadProgress[0] = (written.toFloat() / effectiveTotal).coerceIn(0f, 1f)
                        }
                    }
                    output.flush()
                    threadProgress[0] = 1f
                }
            }
        }
    }

    /**
     * Copies a completed file from app-scoped storage into the public Downloads collection
     * using zero-permission MediaStore (API 29+).
     */
    suspend fun exportToPublicDownloads(entity: DownloadEntity): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val src = File(entity.localPath)
            require(src.exists()) { "File lokal tidak ditemukan" }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, entity.fileName)
                    put(MediaStore.Downloads.MIME_TYPE, entity.mimeType.ifBlank { "application/octet-stream" })
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/HediBrowser")
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: error("Gagal membuat entri MediaStore")
                resolver.openOutputStream(uri)?.use { out ->
                    FileInputStream(src).use { input -> input.copyTo(out) }
                } ?: error("Gagal membuka aliran tulis MediaStore")
                "Download/HediBrowser/${entity.fileName}"
            } else {
                src.absolutePath
            }
        }
    }

    companion object {
        private const val MIN_MULTI_THREAD_BYTES = 256L * 1024L
        private const val DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"
    }
}
