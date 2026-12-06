package com.bengutteridge.psi.engine

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.mutableStateMapOf
import com.bengutteridge.psi.tabs.Tab
import org.json.JSONObject
import org.mozilla.geckoview.WebExtension

/** One video's state, as the page's Psi player reports it. */
data class VideoState(
    val id: String,
    val playing: Boolean,
    val t: Double,
    val d: Double,
    val rate: Double,
    val muted: Boolean,
    val width: Int,
    val height: Int,
    val fullscreen: Boolean,
    /** x, y, w, h in CSS px within the frame; multiply by [dpr] for device px. */
    val rect: List<Float>,
    val dpr: Float,
    val topFrame: Boolean,
    val frameUrl: String = "",
    val tracks: List<Pair<String, Boolean>>,
    val sources: List<String>,
    /** Chapter starts (seconds) and titles, from the page's chapter track. */
    val chapters: List<Pair<Double, String>> = emptyList(),
    /** The page's own size options (label, playing now). Empty when the site's player picks. */
    val qualities: List<Pair<String, Boolean>> = emptyList(),
    val at: Long = android.os.SystemClock.elapsedRealtime(),
) {
    val landscape get() = width >= height
    /** Position now, counting time since the report while playing. */
    fun now(): Double = if (playing) (t + (android.os.SystemClock.elapsedRealtime() - at) / 1000.0 * rate).coerceAtMost(if (d > 0) d else Double.MAX_VALUE) else t

    companion object {
        fun from(m: JSONObject): VideoState {
            val r = m.optJSONArray("rect")
            val tr = m.optJSONArray("tracks")
            val src = m.optJSONArray("sources")
            return VideoState(
                id = m.optString("id"), playing = m.optBoolean("playing"), t = m.optDouble("t", 0.0), d = m.optDouble("d", 0.0),
                rate = m.optDouble("rate", 1.0), muted = m.optBoolean("muted"), width = m.optInt("w"), height = m.optInt("h"),
                fullscreen = m.optBoolean("fullscreen"),
                rect = if (r == null) emptyList() else (0 until r.length()).map { r.optDouble(it).toFloat() },
                dpr = m.optDouble("dpr", 1.0).toFloat(), topFrame = m.optBoolean("topFrame", true), frameUrl = m.optString("frameUrl"),
                tracks = if (tr == null) emptyList() else (0 until tr.length()).map { tr.getJSONObject(it).let { o -> o.optString("label") to o.optBoolean("showing") } },
                sources = if (src == null) emptyList() else (0 until src.length()).map { src.optString(it) },
                chapters = m.optJSONArray("chapters")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).let { o -> o.optDouble("t") to o.optString("title") } } } ?: emptyList(),
                qualities = m.optJSONArray("qualities")?.let { a -> (0 until a.length()).map { a.getJSONObject(it).let { o -> o.optString("label") to o.optBoolean("current") } } } ?: emptyList(),
            )
        }
    }
}

/** Sites where the user chose the site's own video player over Psi's. */
class SitePrefs(context: Context) {
    private val prefs = context.getSharedPreferences("psi_sites", Context.MODE_PRIVATE)
    fun sitePlayer(host: String) = host in prefs.getStringSet("sitePlayer", emptySet())!!
    fun setSitePlayer(host: String, on: Boolean) {
        val set = prefs.getStringSet("sitePlayer", emptySet())!!.toMutableSet()
        if (on) set += host else set -= host
        prefs.edit().putStringSet("sitePlayer", set).apply()
    }
    fun sitePlayerHosts(): List<String> = prefs.getStringSet("sitePlayer", emptySet())!!.sorted()

    /** Sites allowed to start playing with sound by themselves (normally sound waits for a tap). */
    fun autoplay(host: String) = host in prefs.getStringSet("autoplay", emptySet())!!
    fun setAutoplay(host: String, on: Boolean) {
        val set = prefs.getStringSet("autoplay", emptySet())!!.toMutableSet()
        if (on) set += host else set -= host
        prefs.edit().putStringSet("autoplay", set).apply()
    }
}

/**
 * The bridge between Psi's in-page players and the app: which video in each tab is current,
 * and the port to send it commands.
 */
class Videos(private val events: Events) {
    interface Events {
        fun config(tab: Tab): JSONObject
        fun onOpenSettings(tab: Tab)
        fun onPip(tab: Tab)
        /** The float button was tapped: the page is about to go fullscreen on its way to floating. */
        fun onPipPrep(tab: Tab)
        fun onUseSitePlayer(tab: Tab)
        fun onVideoChanged(tab: Tab, state: VideoState?)
        /** Reader, translate and other page helpers (page.js); the result answers the page. */
        fun onPageRequest(tab: Tab, m: JSONObject): org.mozilla.geckoview.GeckoResult<Any>?
        fun onPagePort(tab: Tab, port: WebExtension.Port?)
    }

    /** tabId → the tab's current video. */
    val current = mutableStateMapOf<String, VideoState>()
    private val ports = HashMap<String, MutableList<WebExtension.Port>>()
    private val portOfVideo = HashMap<String, WebExtension.Port>()
    private val pagePorts = HashMap<String, WebExtension.Port>()
    private val main = Handler(Looper.getMainLooper())

    fun handlerFor(tab: Tab) = object : com.bengutteridge.psi.CoreExtension.TabHandler {
        override fun onPort(port: WebExtension.Port) = main.post {
            ports.getOrPut(tab.id) { mutableListOf() } += port
            port.postMessage(events.config(tab))
        }.let { }

        override fun onMessage(message: JSONObject, port: WebExtension.Port) = main.post { handle(tab, message, port) }.let { }

        override fun onRequest(message: JSONObject) = events.onPageRequest(tab, message)

        override fun onDisconnect(port: WebExtension.Port) = main.post {
            if (pagePorts[tab.id] === port) { pagePorts.remove(tab.id); events.onPagePort(tab, null) }
            ports[tab.id]?.remove(port)
            val gone = portOfVideo.filterValues { it === port }.keys
            gone.forEach { portOfVideo.remove(it) }
            if (current[tab.id]?.id in gone) { current.remove(tab.id); events.onVideoChanged(tab, null) }
        }.let { }
    }

    private fun handle(tab: Tab, m: JSONObject, port: WebExtension.Port) {
        when (m.optString("type")) {
            "video" -> {
                val s = VideoState.from(m)
                android.util.Log.d(com.bengutteridge.psi.TAG, "video ${s.id} playing=${s.playing} t=${"%.1f".format(s.t)} rate=${s.rate} fs=${s.fullscreen} ${s.width}x${s.height} rect=${s.rect.joinToString(",") { "%.0f".format(it) }} dpr=${s.dpr}")
                portOfVideo[s.id] = port
                val cur = current[tab.id]
                // The current video is the one playing, or the one last touched.
                if (cur == null || cur.id == s.id || s.playing || m.optBoolean("active")) {
                    if (cur?.id != s.id && cur?.playing == true && !s.playing) return
                    current[tab.id] = s
                    events.onVideoChanged(tab, s)
                }
            }
            "gone" -> {
                val id = m.optString("id")
                portOfVideo.remove(id)
                if (current[tab.id]?.id == id) { current.remove(tab.id); events.onVideoChanged(tab, null) }
            }
            "pageHello" -> {
                // The top frame's page helper, not a player: it takes reader/translate commands only.
                ports[tab.id]?.remove(port)
                pagePorts[tab.id] = port
                events.onPagePort(tab, port)
            }
            "openSettings" -> events.onOpenSettings(tab)
            "pip" -> events.onPip(tab)
            "pipPrep" -> events.onPipPrep(tab)
            "useSitePlayer" -> events.onUseSitePlayer(tab)
        }
    }

    /** Sends a command to [tab]'s current video. */
    fun cmd(tab: Tab, cmd: String, extra: JSONObject.() -> Unit = {}) {
        val s = current[tab.id] ?: return
        val port = portOfVideo[s.id] ?: return
        port.postMessage(JSONObject().put("type", "cmd").put("cmd", cmd).put("id", s.id).apply(extra))
    }

    /** Lays the current video over the whole page for picture in picture (and the embed's frame, if it's in one). */
    fun pipLayout(tab: Tab, on: Boolean) {
        val s = current[tab.id] ?: return
        cmd(tab, if (on) "pipOn" else "pipOff")
        if (!s.topFrame) ports[tab.id]?.forEach {
            it.postMessage(JSONObject().put("type", "cmd").put("cmd", if (on) "frameOn" else "frameOff").put("src", s.frameUrl))
        }
    }

    /** Every frame of [tab]: pause every video and audio element (the tab is closing). */
    fun silence(tab: Tab) {
        ports[tab.id]?.forEach { runCatching { it.postMessage(JSONObject().put("type", "cmd").put("cmd", "silence")) } }
    }

    /** Undo after [silence]: the sound comes back (playback stays paused). */
    fun unsilence(tab: Tab) {
        ports[tab.id]?.forEach { runCatching { it.postMessage(JSONObject().put("type", "cmd").put("cmd", "unsilence")) } }
    }

    /** Pushes fresh settings (site player choice, keep playing) to every frame of [tab]. */
    fun pushConfig(tab: Tab) { ports[tab.id]?.forEach { it.postMessage(events.config(tab)) } }

    /** Sends a command to [tab]'s top-frame page helper. Returns false if the page has none. */
    fun pageCmd(tab: Tab, cmd: String): Boolean {
        val p = pagePorts[tab.id] ?: return false
        p.postMessage(JSONObject().put("type", "cmd").put("cmd", cmd)); return true
    }

    fun forget(tab: Tab) { current.remove(tab.id); ports.remove(tab.id); pagePorts.remove(tab.id) }
}
