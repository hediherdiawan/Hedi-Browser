package com.example.data

import com.example.data.local.BookmarkEntity
import com.example.data.local.DownloadEntity
import com.example.data.local.HediDatabase
import com.example.data.local.HistoryEntity
import com.example.data.local.PreferencesRepository
import com.example.data.local.SiteShieldEntity
import kotlinx.coroutines.flow.Flow

class BrowserRepository(
    private val db: HediDatabase,
    val preferences: PreferencesRepository
) {
    private val bookmarkDao = db.bookmarkDao()
    private val historyDao = db.historyDao()
    private val downloadDao = db.downloadDao()
    private val shieldDao = db.siteShieldDao()

    val bookmarks: Flow<List<BookmarkEntity>> = bookmarkDao.observeAll()
    val history: Flow<List<HistoryEntity>> = historyDao.observeRecent()
    val downloads: Flow<List<DownloadEntity>> = downloadDao.observeAll()
    val siteShields: Flow<List<SiteShieldEntity>> = shieldDao.observeAll()

    suspend fun getAllBookmarks(): List<BookmarkEntity> = bookmarkDao.getAll()

    suspend fun isBookmarked(url: String): Boolean = bookmarkDao.findByUrl(url) != null

    suspend fun toggleBookmark(title: String, url: String, folder: String = "Umum"): Boolean {
        val existing = bookmarkDao.findByUrl(url)
        return if (existing != null) {
            bookmarkDao.deleteById(existing.id)
            false
        } else {
            bookmarkDao.upsert(BookmarkEntity(title = title.ifBlank { url }, url = url, folder = folder))
            true
        }
    }

    suspend fun saveBookmark(bookmark: BookmarkEntity) {
        bookmarkDao.upsert(bookmark)
    }

    suspend fun importBookmarks(list: List<BookmarkEntity>) {
        bookmarkDao.insertAllIgnore(list)
        preferences.markBookmarkSynced()
    }

    suspend fun deleteBookmark(id: Long) {
        bookmarkDao.deleteById(id)
    }

    suspend fun recordHistory(title: String, url: String) {
        if (url.startsWith("http://") || url.startsWith("https://")) {
            historyDao.insert(HistoryEntity(title = title.ifBlank { url }, url = url))
        }
    }

    suspend fun deleteHistoryItem(id: Long) {
        historyDao.deleteById(id)
    }

    suspend fun clearHistory() {
        historyDao.clearAll()
    }

    suspend fun upsertDownload(download: DownloadEntity) {
        downloadDao.upsert(download)
    }

    suspend fun updateDownloadProgress(
        id: String,
        downloadedBytes: Long,
        totalBytes: Long,
        status: String,
        supportsRange: Boolean,
        errorMessage: String = "",
        localPath: String = "",
        completedAt: Long = 0L
    ) {
        downloadDao.updateProgress(
            id = id,
            downloadedBytes = downloadedBytes,
            totalBytes = totalBytes,
            status = status,
            supportsRange = supportsRange,
            errorMessage = errorMessage,
            localPath = localPath,
            completedAt = completedAt
        )
    }

    suspend fun updateDownloadStatus(id: String, status: String, errorMessage: String = "") {
        downloadDao.updateStatus(id, status, errorMessage)
    }

    suspend fun findDownload(id: String): DownloadEntity? = downloadDao.findById(id)

    suspend fun deleteDownload(download: DownloadEntity) {
        downloadDao.delete(download)
    }

    suspend fun clearCompletedDownloads() {
        downloadDao.clearCompleted()
    }

    suspend fun saveSiteShield(shield: SiteShieldEntity) {
        shieldDao.upsert(shield)
    }
}
