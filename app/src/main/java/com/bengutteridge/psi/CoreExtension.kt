package com.bengutteridge.psi

import android.util.Log
import org.json.JSONObject
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.WebExtension

/** The built-in "psi-core" extension: Tor routing for private tabs and page probes. */
class CoreExtension(private val runtime: GeckoRuntime) {
    private var extension: WebExtension? = null
    /** moz-extension://…/ for Psi's own pages (reader view). */
    val baseUrl: String? get() = extension?.metaData?.baseUrl
    private var port: WebExtension.Port? = null
    private var pendingTorPort = 0
    val listeners = mutableListOf<(JSONObject) -> Unit>()
    private val whenRoutingReady = mutableListOf<() -> Unit>()

    /** True once the extension's proxy rule is registered (it connects only after that). */
    val routingReady get() = port != null

    /** Runs [action] now if private routing is live, otherwise as soon as it is. */
    fun afterRoutingReady(action: () -> Unit) {
        if (routingReady) action() else whenRoutingReady += action
    }

    init {
        runtime.webExtensionController
            .ensureBuiltIn("resource://android/assets/psi-core/", "psi-core@psi.local")
            .accept({ ext ->
                extension = ext
                ext?.setMessageDelegate(delegate, "psi")
                Log.i(TAG, "psi-core ready")
                waiting.toList().also { waiting.clear() }.forEach { (s, h) -> attach(s, h) }
            }, { e -> Log.e(TAG, "psi-core failed", e) })
    }

    private val delegate = object : WebExtension.MessageDelegate {
        override fun onConnect(p: WebExtension.Port) {
            port = p
            p.setDelegate(portDelegate)
            if (pendingTorPort != 0) send(JSONObject().put("type", "tor").put("port", pendingTorPort))
            privacy?.let { send(it) }
            selection?.let { send(it) }
            uiScale?.let { send(it) }
            cookies?.let { send(it) }
            Log.i(TAG, "private routing live")
            whenRoutingReady.toList().also { whenRoutingReady.clear() }.forEach { it() }
        }

        override fun onMessage(nativeApp: String, message: Any, sender: WebExtension.MessageSender): GeckoResult<Any>? {
            (message as? JSONObject)?.let { dispatch(it) }
            return null
        }
    }

    private val portDelegate = object : WebExtension.PortDelegate {
        override fun onPortMessage(message: Any, port: WebExtension.Port) {
            (message as? JSONObject)?.let { dispatch(it) }
        }

        override fun onDisconnect(p: WebExtension.Port) {
            if (port === p) port = null
        }
    }

    private fun dispatch(m: JSONObject) {
        Log.i(TAG, "core: $m")
        listeners.forEach { it(m) }
    }

    private var privacy: JSONObject? = null

    /** Private tabs' route: "tor" or "dns", plus sites that always take the faster route. */
    fun setPrivacy(mode: String, directSites: Set<String>) {
        privacy = JSONObject().put("type", "privacy").put("mode", mode).put("directSites", org.json.JSONArray(directSites.toList()))
        privacy?.let { send(it) }
    }

    private var selection: JSONObject? = null
    private var uiScale: JSONObject? = null
    private var cookies: JSONObject? = null

    /** How cookie banners are answered: "reject" (essential only), "accept" or "off" (cookies.js reads it). */
    fun setCookieMode(mode: String) {
        cookies = JSONObject().put("type", "cookies").put("mode", mode)
        cookies?.let { send(it) }
    }

    /** Psi's size setting, for what the built-in extension draws itself (reader view, the translate card). */
    fun setUiScale(scale: Float) {
        uiScale = JSONObject().put("type", "uiScale").put("scale", scale.toDouble())
        uiScale?.let { send(it) }
    }

    /** The colour of selected text on pages: the theme's accent, applied by psi-core as a browser-level style. */
    fun setSelectionColor(argb: Int) {
        val css = "rgba(%d, %d, %d, 0.6)".format(argb shr 16 and 255, argb shr 8 and 255, argb and 255)
        if (selection?.optString("color") == css) return
        selection = JSONObject().put("type", "selection").put("color", css)
        selection?.let { send(it) }
    }

    fun setTorPort(socksPort: Int) {
        pendingTorPort = socksPort
        send(JSONObject().put("type", "tor").put("port", socksPort))
    }

    /** Messages and ports from one tab's pages (the video player in each frame connects its own port). */
    interface TabHandler {
        fun onPort(port: WebExtension.Port)
        fun onMessage(message: JSONObject, port: WebExtension.Port)
        fun onDisconnect(port: WebExtension.Port)
        /** A one-off message from the tab's pages; the result is the page's answer. */
        fun onRequest(message: JSONObject): GeckoResult<Any>? = null
    }

    private val waiting = mutableListOf<Pair<org.mozilla.geckoview.GeckoSession, TabHandler?>>()

    /** Lets page content scripts in [session] message the app; [handler] gets that tab's player ports. */
    fun attach(session: org.mozilla.geckoview.GeckoSession, handler: TabHandler? = null) {
        val ext = extension ?: run { waiting += session to handler; return }
        session.webExtensionController.setMessageDelegate(ext, sessionDelegate(handler), "psi")
    }

    private fun sessionDelegate(handler: TabHandler?) = object : WebExtension.MessageDelegate {
        override fun onMessage(nativeApp: String, message: Any, sender: WebExtension.MessageSender): GeckoResult<Any>? {
            val m = message as? JSONObject ?: return null
            return handler?.onRequest(m) ?: run { dispatch(m); null }
        }
        override fun onConnect(p: WebExtension.Port) {
            if (handler == null) return
            p.setDelegate(object : WebExtension.PortDelegate {
                override fun onPortMessage(message: Any, port: WebExtension.Port) {
                    (message as? JSONObject)?.let { handler.onMessage(it, port) }
                }
                override fun onDisconnect(port: WebExtension.Port) = handler.onDisconnect(port)
            })
            handler.onPort(p)
        }
    }

    private fun send(m: JSONObject) {
        port?.postMessage(m)
    }
}
