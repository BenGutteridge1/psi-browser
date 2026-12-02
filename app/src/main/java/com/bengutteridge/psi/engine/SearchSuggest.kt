package com.bengutteridge.psi.engine

import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/**
 * Search suggestions from your search engine, only when you turn them on (Settings → Search) and only
 * in normal tabs. What you type is sent to that engine as you type, so it's off by default.
 */
class SearchSuggest {
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "psi-suggest").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var latest = 0

    /** OpenSearch suggestion addresses, in the same order as Settings.searchEngines. */
    private val endpoints = listOf<String?>(
        "https://duckduckgo.com/ac/?type=list&q=%s",
        "https://www.startpage.com/osuggestions?q=%s",
        null, // Brave Search refuses suggestion requests that don't come from a browser page

        "https://suggestqueries.google.com/complete/search?client=firefox&q=%s",
    )

    fun available(engine: Int) = endpoints.getOrNull(engine) != null

    fun fetch(engine: Int, q: String, done: (List<String>) -> Unit) {
        val id = ++latest
        val url = endpoints.getOrNull(engine) ?: return done(emptyList())
        io.execute {
            Thread.sleep(180) // typing quickly sends only the last few letters' worth
            if (id != latest) return@execute
            val out = runCatching {
                val c = URL(url.format(URLEncoder.encode(q, "UTF-8"))).openConnection() as HttpURLConnection
                c.connectTimeout = 4000; c.readTimeout = 4000
                c.setRequestProperty("Accept", "application/x-suggestions+json, application/json")
                val a = JSONArray(c.inputStream.bufferedReader().readText()).getJSONArray(1)
                (0 until a.length()).map { a.getString(it) }.filter { !it.equals(q, true) }.take(4)
            }.getOrDefault(emptyList())
            main.post { if (id == latest) done(out) }
        }
    }
}
