package com.bengutteridge.psi.engine

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/** Tracker categories Gecko reports (ContentBlocking.AntiTracking bits), named for people. */
object TrackerKinds {
    private val names = linkedMapOf(
        org.mozilla.geckoview.ContentBlocking.AntiTracking.ANALYTIC to "analytics",
        org.mozilla.geckoview.ContentBlocking.AntiTracking.AD to "ads",
        org.mozilla.geckoview.ContentBlocking.AntiTracking.SOCIAL to "social",
        org.mozilla.geckoview.ContentBlocking.AntiTracking.FINGERPRINTING to "fingerprinting",
        org.mozilla.geckoview.ContentBlocking.AntiTracking.CRYPTOMINING to "cryptomining",
        // Gecko's "email" list also covers ad trackers such as DoubleClick, so it isn't named as email.
        org.mozilla.geckoview.ContentBlocking.AntiTracking.EMAIL to "trackers",
        org.mozilla.geckoview.ContentBlocking.AntiTracking.CONTENT to "content",
    )
    fun of(category: Int): String = names.entries.firstOrNull { category and it.key != 0 }?.value ?: "other"
    /** "9 analytics, 4 ads, 1 fingerprinting" */
    fun summary(counts: Map<String, Int>): String =
        counts.entries.sortedByDescending { it.value }.joinToString(", ") { "${it.value} ${it.key}" }
}

/**
 * Whether a site publishes an ECH key (in its DNS HTTPS record). With one, Psi's connection hides the
 * site's name from your network; without, the name is visible in the connection's first message.
 * Looked up through the same encrypted DNS Psi uses for pages; never for private tabs.
 */
class EchLookup {
    private val io = Executors.newSingleThreadExecutor { r -> Thread(r, "psi-ech").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())
    private val cache = HashMap<String, Boolean?>()

    fun check(hostAndPort: String, done: (Boolean?) -> Unit) {
        val host = hostAndPort.substringBefore(':')
        if (host.isEmpty() || host == "localhost" || host.first().isDigit() || host.startsWith("[")) { done(null); return }
        if (cache.containsKey(host)) { done(cache[host]); return }
        io.execute {
            val r = runCatching {
                val c = URL("https://mozilla.cloudflare-dns.com/dns-query?name=${URLEncoder.encode(host, "UTF-8")}&type=HTTPS")
                    .openConnection() as HttpURLConnection
                c.setRequestProperty("Accept", "application/dns-json"); c.connectTimeout = 8000; c.readTimeout = 8000
                val json = JSONObject(c.inputStream.bufferedReader().readText())
                val ans = json.optJSONArray("Answer")
                (0 until (ans?.length() ?: 0)).any { i -> ans!!.getJSONObject(i).let { it.optInt("type") == 65 && it.optString("data").contains("ech=") } }
            }.getOrNull()
            main.post { cache[host] = r; done(r) }
        }
    }
}
