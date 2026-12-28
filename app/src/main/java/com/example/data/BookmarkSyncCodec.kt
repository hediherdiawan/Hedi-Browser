package com.example.data

import android.util.Base64
import com.example.data.local.BookmarkEntity
import org.json.JSONArray
import org.json.JSONObject

/**
 * Portable bookmark sync encoder/decoder supporting JSON, Base64 sync codes,
 * and standard Netscape HTML bookmark files (compatible with Chrome and Brave).
 */
object BookmarkSyncCodec {

    fun exportToJson(bookmarks: List<BookmarkEntity>): String {
        val array = JSONArray()
        bookmarks.forEach { bm ->
            array.put(
                JSONObject().apply {
                    put("title", bm.title)
                    put("url", bm.url)
                    put("folder", bm.folder)
                    put("createdAt", bm.createdAt)
                }
            )
        }
        val root = JSONObject().apply {
            put("app", "Hedi Browser")
            put("version", 1)
            put("exportedAt", System.currentTimeMillis())
            put("bookmarks", array)
        }
        return root.toString(2)
    }

    fun exportToSyncCode(bookmarks: List<BookmarkEntity>): String {
        val compact = JSONArray()
        bookmarks.forEach { bm ->
            compact.put(
                JSONObject().apply {
                    put("t", bm.title)
                    put("u", bm.url)
                    put("f", bm.folder)
                }
            )
        }
        val bytes = compact.toString().toByteArray(Charsets.UTF_8)
        return "HEDI1:" + Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    fun exportToHtml(bookmarks: List<BookmarkEntity>): String {
        val sb = StringBuilder()
        sb.appendLine("<!DOCTYPE NETSCAPE-Bookmark-file-1>")
        sb.appendLine("<META HTTP-EQUIV=\"Content-Type\" CONTENT=\"text/html; charset=UTF-8\">")
        sb.appendLine("<TITLE>Hedi Browser Bookmarks</TITLE>")
        sb.appendLine("<H1>Bookmarks</H1>")
        sb.appendLine("<DL><p>")
        bookmarks.forEach { bm ->
            val safeTitle = bm.title.replace("<", "&lt;").replace(">", "&gt;")
            val addDate = bm.createdAt / 1000L
            sb.appendLine("    <DT><A HREF=\"${bm.url}\" ADD_DATE=\"$addDate\">$safeTitle</A>")
        }
        sb.appendLine("</DL><p>")
        return sb.toString()
    }

    fun importFromAny(raw: String): Result<List<BookmarkEntity>> = runCatching {
        val trimmed = raw.trim()
        require(trimmed.isNotEmpty()) { "Data sinkronisasi kosong" }
        when {
            trimmed.startsWith("HEDI1:") -> {
                val payload = trimmed.removePrefix("HEDI1:")
                val decoded = String(Base64.decode(payload, Base64.DEFAULT), Charsets.UTF_8)
                val arr = JSONArray(decoded)
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val url = obj.optString("u").trim()
                        if (url.startsWith("http://") || url.startsWith("https://")) {
                            add(
                                BookmarkEntity(
                                    title = obj.optString("t").ifBlank { url },
                                    url = url,
                                    folder = obj.optString("f").ifBlank { "Sinkron" },
                                    createdAt = System.currentTimeMillis()
                                )
                            )
                        }
                    }
                }
            }
            trimmed.startsWith("{") -> {
                val root = JSONObject(trimmed)
                val arr = root.getJSONArray("bookmarks")
                buildList {
                    for (i in 0 until arr.length()) {
                        val obj = arr.getJSONObject(i)
                        val url = obj.optString("url").trim()
                        if (url.startsWith("http://") || url.startsWith("https://")) {
                            add(
                                BookmarkEntity(
                                    title = obj.optString("title").ifBlank { url },
                                    url = url,
                                    folder = obj.optString("folder").ifBlank { "Umum" },
                                    createdAt = obj.optLong("createdAt", System.currentTimeMillis())
                                )
                            )
                        }
                    }
                }
            }
            trimmed.contains("HREF=", ignoreCase = true) -> {
                val regex = Regex("""<A\s+[^>]*HREF="([^"]+)"[^>]*>([^<]*)</A>""", RegexOption.IGNORE_CASE)
                regex.findAll(trimmed).mapNotNull { match ->
                    val url = match.groupValues[1].trim()
                    val title = match.groupValues[2].trim().ifBlank { url }
                    if (url.startsWith("http://") || url.startsWith("https://")) {
                        BookmarkEntity(title = title, url = url, folder = "Impor Chrome/Brave")
                    } else null
                }.toList()
            }
            else -> error("Format tidak dikenali. Gunakan Kode HEDI1, JSON, atau file HTML Chrome/Brave.")
        }
    }
}
