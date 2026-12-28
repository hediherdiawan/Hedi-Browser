package com.example.engine

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class NativeDownloadItem(
    val id: Long,
    val title: String,
    val uri: String,
    val mimeType: String,
    val bytesDownloaded: Long,
    val bytesTotal: Long,
    val status: Int,
    val reason: Int,
    val localUri: String
) {
    val isActive: Boolean
        get() = status == DownloadManager.STATUS_RUNNING ||
            status == DownloadManager.STATUS_PENDING ||
            status == DownloadManager.STATUS_PAUSED

    val isCompleted: Boolean get() = status == DownloadManager.STATUS_SUCCESSFUL
    val isFailed: Boolean get() = status == DownloadManager.STATUS_FAILED

    val statusLabel: String
        get() = when (status) {
            DownloadManager.STATUS_RUNNING -> "Mengunduh (Native)"
            DownloadManager.STATUS_PENDING -> "Menunggu antrean"
            DownloadManager.STATUS_PAUSED -> "Dijeda sistem"
            DownloadManager.STATUS_SUCCESSFUL -> "Selesai (Download/HediBrowser)"
            DownloadManager.STATUS_FAILED -> "Gagal (kode $reason)"
            else -> "Memproses"
        }
}

/**
 * Real Android native DownloadManager bridge (the closest OS-level equivalent
 * to Chromium's native download pipeline: persistent background queue, system
 * tray notifications, automatic retry across network changes, and direct save
 * to Download/HediBrowser without broad storage permissions).
 */
class NativeDownloadBridge(private val context: Context) {

    private val dm: DownloadManager? =
        context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _items = MutableStateFlow<List<NativeDownloadItem>>(emptyList())
    val items: StateFlow<List<NativeDownloadItem>> = _items.asStateFlow()

    init {
        scope.launch {
            while (isActive) {
                refresh()
                delay(1200L)
            }
        }
    }

    fun enqueue(
        url: String,
        fileName: String,
        mimeType: String = "application/octet-stream",
        userAgent: String? = null,
        referer: String? = null,
        cookies: String? = null
    ): Long? {
        val manager = dm ?: return null
        return runCatching {
            val cleanName = fileName.replace(Regex("[/\\\\:*?\"<>|]"), "_").ifBlank {
                MediaDetector.deriveFileName(url, mimeType = mimeType)
            }
            val destinationDir = when {
                mimeType.startsWith("audio/", true) -> Environment.DIRECTORY_MUSIC
                mimeType.startsWith("video/", true) -> Environment.DIRECTORY_MOVIES
                else -> Environment.DIRECTORY_DOWNLOADS
            }
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle(cleanName)
                setDescription("Diunduh via Hedi Browser (Native)")
                setMimeType(mimeType.ifBlank { null })
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(destinationDir, "HediBrowser/$cleanName")
                setAllowedOverMetered(true)
                setAllowedOverRoaming(true)
                if (!userAgent.isNullOrBlank()) {
                    addRequestHeader("User-Agent", userAgent)
                }
                if (!referer.isNullOrBlank() && referer.startsWith("http")) {
                    addRequestHeader("Referer", referer)
                    runCatching {
                        val u = Uri.parse(referer)
                        if (!u.scheme.isNullOrBlank() && !u.host.isNullOrBlank()) {
                            addRequestHeader("Origin", "${u.scheme}://${u.host}")
                        }
                    }
                }
                if (!cookies.isNullOrBlank()) {
                    addRequestHeader("Cookie", cookies)
                }
            }
            val id = manager.enqueue(request)
            refresh()
            id
        }.onFailure { err ->
            Log.e("NativeDownloadBridge", "Failed to enqueue $url", err)
        }.getOrNull()
    }

    fun refresh() {
        val manager = dm ?: return
        runCatching {
            val query = DownloadManager.Query()
            manager.query(query)?.use { cursor ->
                val list = ArrayList<NativeDownloadItem>()
                val idIdx = cursor.getColumnIndex(DownloadManager.COLUMN_ID)
                val titleIdx = cursor.getColumnIndex(DownloadManager.COLUMN_TITLE)
                val uriIdx = cursor.getColumnIndex(DownloadManager.COLUMN_URI)
                val mimeIdx = cursor.getColumnIndex(DownloadManager.COLUMN_MEDIA_TYPE)
                val dlIdx = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                val totalIdx = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                val statusIdx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                val reasonIdx = cursor.getColumnIndex(DownloadManager.COLUMN_REASON)
                val localIdx = cursor.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)
                val descIdx = cursor.getColumnIndex(DownloadManager.COLUMN_DESCRIPTION)

                while (cursor.moveToNext()) {
                    val desc = if (descIdx >= 0) cursor.getString(descIdx).orEmpty() else ""
                    // Only show downloads initiated by Hedi Browser
                    if (!desc.contains("Hedi Browser", ignoreCase = true)) continue
                    list.add(
                        NativeDownloadItem(
                            id = if (idIdx >= 0) cursor.getLong(idIdx) else -1L,
                            title = if (titleIdx >= 0) cursor.getString(titleIdx).orEmpty().ifBlank { "Unduhan" } else "Unduhan",
                            uri = if (uriIdx >= 0) cursor.getString(uriIdx).orEmpty() else "",
                            mimeType = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else "*/*",
                            bytesDownloaded = if (dlIdx >= 0) cursor.getLong(dlIdx) else 0L,
                            bytesTotal = if (totalIdx >= 0) cursor.getLong(totalIdx) else -1L,
                            status = if (statusIdx >= 0) cursor.getInt(statusIdx) else 0,
                            reason = if (reasonIdx >= 0) cursor.getInt(reasonIdx) else 0,
                            localUri = if (localIdx >= 0) cursor.getString(localIdx).orEmpty() else ""
                        )
                    )
                }
                _items.value = list.sortedByDescending { it.id }
            }
        }
    }

    fun remove(id: Long) {
        dm?.remove(id)
        refresh()
    }

    fun getOpenableUri(id: Long): Uri? {
        return runCatching { dm?.getUriForDownloadedFile(id) }.getOrNull()
    }
}
