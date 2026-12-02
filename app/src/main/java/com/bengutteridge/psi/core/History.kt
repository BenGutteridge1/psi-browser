package com.bengutteridge.psi.core

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableStateListOf
import com.bengutteridge.psi.tabs.Tab
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/** Browsing history (normal tabs only) and bookmarks. Small JSON files, written in the background. */
class History(context: Context) {
    data class Entry(val url: String, var title: String?, var visits: Int, var last: Long)

    private val entries = LinkedHashMap<String, Entry>()
    val bookmarks = mutableStateListOf<Entry>()
    private val file = File(context.filesDir, "history.json")
    private val bookmarkFile = File(context.filesDir, "bookmarks.json")
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var pending = false

    fun load() {
        read(file).forEach { entries[it.url] = it }
        bookmarks.addAll(read(bookmarkFile))
    }

    fun visit(url: String, title: String?) {
        if (!url.startsWith("http")) return
        val e = entries.getOrPut(url) { Entry(url, title, 0, 0) }
        e.visits++; e.last = System.currentTimeMillis()
        if (!title.isNullOrBlank()) e.title = title
        if (entries.size > MAX) entries.values.minByOrNull { it.last }?.let { entries.remove(it.url) }
        schedule()
    }

    fun title(url: String, title: String) {
        entries[url]?.let { it.title = title; schedule() }
    }

    fun all(): List<Entry> = entries.values.sortedByDescending { it.last }

    fun remove(url: String) { entries.remove(url); schedule() }

    fun clear() { entries.clear(); schedule() }

    /** Most visited sites for the new tab page, one per host. */
    fun topSites(n: Int): List<Entry> = entries.values
        .groupBy { Tab.hostOf(it.url) }
        .map { (_, list) -> list.maxBy { it.visits }.copy(visits = list.sumOf { it.visits }) }
        .filter { !it.url.contains("?q=") }
        .sortedByDescending { it.visits }
        .take(n)

    fun search(text: String, limit: Int): List<Entry> = Suggest.rank(text, entries.values, limit)

    fun complete(typed: String): String? = Suggest.completeHost(typed, entries.values)

    fun isBookmarked(url: String?) = url != null && bookmarks.any { it.url == url }

    fun toggleBookmark(url: String, title: String?) {
        val i = bookmarks.indexOfFirst { it.url == url }
        if (i >= 0) bookmarks.removeAt(i) else bookmarks.add(0, Entry(url, title, 0, System.currentTimeMillis()))
        val copy = bookmarks.toList()
        io.execute { write(bookmarkFile, copy) }
    }

    private fun schedule() {
        if (pending) return
        pending = true
        main.postDelayed({
            pending = false
            val copy = entries.values.map { it.copy() }
            io.execute { write(file, copy) }
        }, 1500)
    }

    private fun write(f: File, list: List<Entry>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("u", it.url).put("t", it.title ?: "").put("v", it.visits).put("l", it.last)) }
        val tmp = File(f.parentFile, f.name + ".tmp")
        tmp.writeText(arr.toString()); tmp.renameTo(f)
    }

    private fun read(f: File): List<Entry> = try {
        if (!f.exists()) emptyList() else JSONArray(f.readText()).let { arr ->
            (0 until arr.length()).map { i ->
                arr.getJSONObject(i).let { Entry(it.getString("u"), it.optString("t").ifEmpty { null }, it.optInt("v"), it.optLong("l")) }
            }
        }
    } catch (_: Exception) { emptyList() }

    companion object { const val MAX = 5000 }
}

/** Pure ranking and autocomplete, unit tested. */
object Suggest {
    private fun bare(url: String) = url.substringAfter("://").removePrefix("www.")

    /** Completes a typed host prefix to the most visited matching host, or null. */
    fun completeHost(typed: String, entries: Collection<History.Entry>): String? {
        val t = typed.lowercase().removePrefix("https://").removePrefix("http://").removePrefix("www.")
        if (t.isEmpty() || t.contains(' ') || t.contains('/')) return null
        return entries.asSequence()
            .map { Tab.hostOf(it.url) to it.visits }
            .filter { (h, _) -> h.startsWith(t) && h.length > t.length }
            .groupBy({ it.first }, { it.second }).mapValues { it.value.sum() }
            .maxByOrNull { it.value }?.key
    }

    fun rank(text: String, entries: Collection<History.Entry>, limit: Int): List<History.Entry> {
        val q = text.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        return entries.asSequence().mapNotNull { e ->
            val u = bare(e.url).lowercase()
            val title = e.title?.lowercase() ?: ""
            val base = when {
                u.startsWith(q) -> 3.0
                u.contains(q) -> 2.0
                title.contains(q) -> 1.5
                else -> return@mapNotNull null
            }
            e to base + kotlin.math.ln(1.0 + e.visits) * 0.5
        }.sortedByDescending { it.second }.take(limit).map { it.first }.toList()
    }
}

/** Turns what was typed in the address bar into a URL: an address, or a search. */
object UrlInput {
    private val scheme = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")
    private val hostLike = Regex("^(localhost|[\\w-]+(\\.[\\w-]+)+|\\d{1,3}(\\.\\d{1,3}){3}|\\[[0-9a-fA-F:]+])(:\\d+)?([/?#].*)?$")

    fun toUrl(text: String, searchTemplate: String): String {
        val t = text.trim()
        if (scheme.containsMatchIn(t) && (t.startsWith("http") || t.startsWith("about:") || t.startsWith("data:") || t.startsWith("view-source:"))) return t
        if (!t.contains(' ') && hostLike.matches(t)) return if (t.startsWith("localhost") || t.matches(Regex("^\\d.*"))) "http://$t" else "https://$t"
        return searchTemplate.replace("%s", java.net.URLEncoder.encode(t, "UTF-8"))
    }
}
