package com.bengutteridge.psi.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bengutteridge.psi.PsiApp
import com.bengutteridge.psi.TAG
import com.bengutteridge.psi.core.Settings
import com.bengutteridge.psi.core.UrlInput
import com.bengutteridge.psi.engine.SessionPool
import com.bengutteridge.psi.tabs.Tab
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView

enum class Overlay { NONE, ADDRESS, TABS, MENU, SETTINGS, HISTORY, BOOKMARKS, NAV_HISTORY, NEWTAB_OPTIONS, TAB_ACTIONS, ADDRESS_ACTIONS, VIDEO_SETTINGS, DOWNLOADS, SHIELD, EXTENSIONS, SCAN, BRIDGE }

/** The browser's state and actions. Lives as long as the process; the activity attaches its views. */
class Browser(val app: PsiApp) : SessionPool.Events, com.bengutteridge.psi.engine.Videos.Events {
    val settings: Settings get() = app.settings
    val store = app.tabs
    val history = app.history
    val pool = SessionPool(app, store, this)
    val thumbs = Thumbs(store)
    val videos = com.bengutteridge.psi.engine.Videos(this)
    val lock = PrivateLock(this)
    val sites = com.bengutteridge.psi.engine.SitePrefs(app)
    val translate = com.bengutteridge.psi.engine.Translator(app, object : com.bengutteridge.psi.engine.Translator.Events {
        override fun openTranslateSettings() { overlay = Overlay.SETTINGS }
        override fun onSelectionLanguage(tab: Tab, foreignName: String?) { if (tab.id == pool.visibleId) selectionForeign = foreignName }
        override fun torPortFor(tab: Tab): Int? = when {
            !tab.private || settings.privateRoute == "dns" || tab.host in settings.privateDirectSites -> null
            else -> app.tor.socksPort
        }
    })

    /** Picture in picture: the activity is floating, showing only [pipTabId]'s video. */
    var pip by mutableStateOf(false)
    var pipTabId: String? = null
    /** The page's fullscreen is only there to float the video (the float button), from the tap until it leaves fullscreen, so Psi's fullscreen player (and its landscape turn) stays away. */
    var pipEntering by mutableStateOf(false)
    var pipHost: PipHost? = null
    var sleepLabel by mutableStateOf("Off")
    private var sleepRunnable: Runnable? = null
    private var sleepAtEnd = false

    interface PipHost { fun enterPip(): Boolean; fun refreshPip() }

    /** Things only the activity can do: Android's file picker and permission prompts. */
    interface Host {
        fun createDocument(name: String, mime: String, done: (Uri?) -> Unit)
        fun requestAndroidPermissions(perms: Array<String>, done: (Boolean) -> Unit)
        /** Android's file picker, for a page's upload button. Null when nothing was chosen. */
        fun openDocuments(mimes: Array<String>, multiple: Boolean, done: (List<Uri>?) -> Unit)
    }
    /** Dropdowns, alert/confirm boxes, sign-in boxes, pickers and uploads asked for by pages and extension popups. */
    val prompts by lazy { PagePrompts(this) }
    var host: Host? = null
    val downloads = com.bengutteridge.psi.engine.Downloads(app).also { it.load() }
    /** Sites' questions waiting for you, oldest first. Only the visible tab's are shown. */
    val asks = androidx.compose.runtime.mutableStateListOf<com.bengutteridge.psi.engine.PermissionAsk>()

    var overlay by mutableStateOf(Overlay.NONE)
    var addressPrivate by mutableStateOf(false)
    var barCollapsed by mutableStateOf(false)
    var fullscreen by mutableStateOf(false)
    var findOpen by mutableStateOf(false)
    var findResult by mutableStateOf("")
    var toast by mutableStateOf<String?>(null)
    /** Pull down to reload: 0..1.25 while pulling, -1 once released to reload. */
    var pull by mutableStateOf(0f)
    /** Text selected in the visible page: shows Psi's selection bar. */
    var selection by mutableStateOf<PageSelection?>(null)
    /** The selected text's language when it isn't yours (the bar's Translate is highlighted). */
    var selectionForeign by mutableStateOf<String?>(null)
    var undo by mutableStateOf<Closed?>(null)
    /** A full-size picture of the page being left by a bar swipe, slid away while the next tab shows. */
    var swipeShot by mutableStateOf<Pair<android.graphics.Bitmap, Int>?>(null)
    val navHistory = mutableStateMapOf<String, Pair<List<GeckoSession.HistoryDelegate.HistoryItem>, Int>>()

    data class Closed(val tab: Tab, val index: Int, val at: Long = System.currentTimeMillis(), var opened: Tab? = null)

    private var view: GeckoView? = null
    var activity: Activity? = null
    private val main = Handler(Looper.getMainLooper())
    private var lastScrollY = 0
    private var blockedSinceSave = 0

    val current: Tab? get() = store.current()

    /** The Phi+ tab bridge. Idle until the Send to Mac sheet opens, or until Psi is in front with it switched on. */
    val bridge by lazy { com.bengutteridge.psi.bridge.TabBridge(app).also { br ->
        br.onReceive = { tabs ->
            tabs.forEach { openNew(false, it.url) }
            if (tabs.isNotEmpty()) say(if (tabs.size == 1) "Opened from your Mac" else "Opened ${tabs.size} tabs from your Mac")
        }
    } }

    /** Receives tabs from the Mac while Psi is in front and the bridge is on. */
    fun bridgeFront(front: Boolean) {
        if (front && settings.bridgeEnabled && bridge.isPaired) bridge.startReceiving() else bridge.stopReceiving()
    }


    fun start() {
        if (!settings.strictTracking) applyTracking()
        if (store.normal.isEmpty()) store.newTab(false).also { store.select(it) }
        lock.start(app)
    }

    // ---- private space ----

    /** Private tabs shown while locked: the page leaves the view; the lock screen takes its place. */
    fun hidePrivate() {
        pool.visibleId?.let { id -> store.find(id) }?.takeIf { it.private }?.let { t ->
            pool.sessionOf(t)?.let { s -> app.runtime.webExtensionController.setTabActive(s, false); if (!t.playing) s.setActive(false) }
        }
        pool.visibleId = null
        view?.releaseSession()
        if (overlay != Overlay.TABS) overlay = Overlay.NONE
    }

    /** Clears private tabs from memory (their encrypted files stay). */
    fun wipePrivateMemory() {
        icons.forgetPrivate()
        asks.filter { it.tab.private }.forEach { it.answer(null) }
        store.private.toList().forEach { thumbs.drop(it); videos.forget(it) }
        pool.closeAll(private = true)
        store.lockPrivate()
        forgetPrivateSignInsUnlessKept()
    }

    /** "Remember sign-ins" off: private tabs' cookies and site data go whenever the private space locks (and at
     *  start), so every unlock starts signed out. The tabs themselves stay. */
    fun forgetPrivateSignInsUnlessKept() {
        if (settings.privateRememberSignIns) return
        app.runtime.storageController.clearDataForSessionContext(SessionPool.PRIVATE_CONTEXT)
    }

    fun onPrivateUnlocked() {
        if (store.inPrivate) store.current(true)?.let { show(it) }
    }

    /** "tor", "bridge" (Tor through a Snowflake bridge) or "dns" (encrypted DNS only). */
    fun setPrivateRoute(mode: String) {
        val wasBridge = settings.privateRoute == "bridge"
        settings.privateRoute = mode
        app.core.setPrivacy(if (mode == "dns") "dns" else "tor", settings.privateDirectSites)
        if ((mode == "bridge") != wasBridge) app.tor.setBridge(mode == "bridge")
    }

    /** "Faster route for this site" in private tabs: encrypted DNS only for [host] even while Tor is on. */
    fun setDirectSite(host: String, direct: Boolean) {
        settings.privateDirectSites = settings.privateDirectSites.toMutableSet().apply { if (direct) add(host) else remove(host) }
        app.core.setPrivacy(settings.privateRoute, settings.privateDirectSites)
        current?.takeIf { it.private && it.host == host }?.let { reload() }
    }

    /** Burn: closes every private tab and deletes their pages, cookies, site data, key, and Tor circuits. */
    fun burnPrivate(silently: Boolean = false) {
        icons.forgetPrivate()
        store.private.toList().forEach { thumbs.drop(it); videos.forget(it) }
        pool.closeAll(private = true)
        store.burnPrivate()
        app.runtime.storageController.clearDataForSessionContext(SessionPool.PRIVATE_CONTEXT)
        app.tor.newIdentity()
        // Their site permissions go too.
        asks.filter { it.tab.private }.forEach { it.answer(false) }
        app.runtime.storageController.allPermissions.accept({ all ->
            all.orEmpty().filter { it.contextId?.contains(SessionPool.PRIVATE_CONTEXT) == true }
                .forEach { app.runtime.storageController.setPermission(it, GeckoSession.PermissionDelegate.ContentPermission.VALUE_PROMPT) }
        }, { })
        if (store.inPrivate) { pool.visibleId = null; view?.releaseSession() }
        lock.afterBurn()
        if (!silently) say("Private tabs and their data are gone")
    }

    fun attach(v: GeckoView) {
        view = v
        current?.let { showNow(it) } ?: openNew(false)
    }

    // ---- showing tabs ----

    fun show(tab: Tab, slide: Int = 0) {
        val old = pool.visibleId?.let { store.find(it) }
        if (old != null && old !== tab && pool.sessionOf(old) != null && !old.isNewTab) {
            // Take the old tab's picture before its session leaves the view.
            captureThumb(old, onShot = { if (slide != 0) swipeShot = it to slide }) { showNow(tab) }
        } else showNow(tab)
    }

    private fun showNow(tab: Tab) {
        val old = pool.visibleId?.let { store.find(it) }
        if (old != null && old !== tab) pool.sessionOf(old)?.let { s ->
            app.runtime.webExtensionController.setTabActive(s, false)
            if (!old.playing) s.setActive(false)
        }
        if (store.inPrivate != tab.private) Log.d(TAG, "space -> ${if (tab.private) "private" else "normal"} (show)")
        store.inPrivate = tab.private
        store.select(tab)
        selection = null
        pool.visibleId = tab.id
        barCollapsed = false
        lastScrollY = 0
        val v = view ?: return
        if (tab.isNewTab) { v.releaseSession(); return }
        pool.ensure(tab) { s ->
            if (pool.visibleId != tab.id) return@ensure
            if (v.session !== s) { v.releaseSession(); v.setSession(s) }
            s.setActive(true); s.setFocused(true)
            main.postDelayed({ if (pool.visibleId == tab.id) ensureVisibleActive() }, 600)
            if (s.selectionActionDelegate !is PsiSelection) s.selectionActionDelegate = PsiSelection(this, tab)
            app.runtime.webExtensionController.setTabActive(s, true)
        }
    }

    /**
     * Safety net: the page view shows the visible tab's page, switched on. Several tabs can be shown in
     * quick succession at start-up (last tab, then a link from another app), and the page could be left
     * attached but inactive, which drew nothing.
     */
    fun ensureVisibleActive() {
        val v = view ?: return
        val tab = pool.visibleId?.let { store.find(it) } ?: return
        if (tab.isNewTab || pip) return
        val s = pool.sessionOf(tab) ?: return
        if (v.session !== s) { v.releaseSession(); v.setSession(s) }
        s.setActive(true); s.setFocused(true)
        app.runtime.webExtensionController.setTabActive(s, true)
    }

    fun captureThumb(tab: Tab, onShot: ((android.graphics.Bitmap) -> Unit)? = null, then: (() -> Unit)? = null) {
        val v = view
        if (v == null || v.session == null || pool.visibleId != tab.id || tab.isNewTab) { then?.invoke(); return }
        var done = false
        val finish = { if (!done) { done = true; then?.invoke() } }
        main.postDelayed(finish, 150) // never hold a tab switch longer than this
        v.capturePixels().accept({ bmp ->
            // Start sending the picture to the GPU now, not on the slide's first frame.
            bmp?.let { it.prepareToDraw(); onShot?.invoke(it); thumbs.put(tab, it) }; finish()
        }, { finish() })
    }

    fun openNew(private: Boolean, url: String? = null, fromApp: Boolean = false): Tab? {
        if (private) app.tor.start()
        if (private && lock.locked) {
            store.inPrivate = true; hidePrivate(); lock.requested()
            lock.whenUnlocked { openNew(true, url) }
            return null
        }
        val tab = store.newTab(private, url, afterId = store.currentId(private))
        tab.openedByApp = fromApp
        show(tab)
        overlay = if (url == null && settings.ntKeyboard) Overlay.ADDRESS.also { addressPrivate = private } else Overlay.NONE
        return tab
    }

    /** From the tab overview: shows the other space, which may be empty (the overview stays open). */
    fun switchSpace(private: Boolean) {
        if (private) app.tor.start()
        if (private && lock.locked) { Log.d(TAG, "space -> private (locked)"); store.inPrivate = true; hidePrivate(); lock.requested(); return }
        val tab = store.current(private) ?: store.list(private).lastOrNull()
        if (tab != null) show(tab) else { store.inPrivate = private; pool.visibleId = null; view?.releaseSession() }
    }

    /** Leaving the overview into a space with no tabs opens a new tab there. */
    /** Puts the keyboard away (after Go, a suggestion, or leaving a typing screen). */
    fun hideKeyboard() {
        val a = activity ?: return
        androidx.core.view.WindowCompat.getInsetsController(a.window, a.window.decorView).hide(androidx.core.view.WindowInsetsCompat.Type.ime())
        (a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
            .hideSoftInputFromWindow(a.window.decorView.windowToken, 0)
        a.currentFocus?.clearFocus()
    }

    /** Where the tab actions menu was opened from: from the tab overview it returns there. */
    var actionsFrom = Overlay.NONE

    fun closeOverlay() {
        if (overlay == Overlay.TAB_ACTIONS && actionsFrom == Overlay.TABS) { overlay = Overlay.TABS; return }
        overlay = Overlay.NONE
        if (current == null && !(store.inPrivate && lock.locked)) openNew(store.inPrivate)
    }

    /** Swipe on the bar: the next or previous tab in this space. Past the last tab opens a new one. */
    fun switchAdjacent(direction: Int) {
        val l = store.list(store.inPrivate)
        val i = l.indexOfFirst { it.id == current?.id }
        val target = l.getOrNull(i + direction)
        when {
            target != null -> show(target, slide = direction)
            // Past either end: a new tab on that side, switched to (not when already on an empty new tab).
            current?.isNewTab == false -> {
                val private = store.inPrivate
                if (private && lock.locked) return
                val tab = store.newTab(private, null, afterId = current?.id, first = direction < 0)
                show(tab, slide = direction)
                overlay = if (settings.ntKeyboard) Overlay.ADDRESS.also { addressPrivate = private } else Overlay.NONE
            }
        }
    }

    // ---- navigation ----

    fun navigate(input: String, private: Boolean = addressPrivate) {
        if (input.isBlank()) return
        if (private) app.tor.start()
        if (private && lock.locked) {
            overlay = Overlay.NONE; store.inPrivate = true; hidePrivate(); lock.requested()
            lock.whenUnlocked { navigate(input, true) }
            return
        }
        val url = UrlInput.toUrl(input, Settings.searchEngines[settings.searchEngine].second)
        hideKeyboard()
        overlay = Overlay.NONE
        val cur = current
        val tab = if (cur != null && cur.private == private) cur else store.newTab(private, afterId = store.currentId(private))
        if (tab.isNewTab) {
            tab.url = url; tab.stateLoaded = true
            show(tab)
        } else {
            if (tab !== current) show(tab)
            pool.load(tab, url)
        }
    }

    fun session(): GeckoSession? = current?.let { pool.sessionOf(it) }
    fun reload() { session()?.reload() }
    fun goForward() { session()?.goForward() }
    fun goBack() { session()?.goBack() }
    fun goToHistory(index: Int) { session()?.gotoHistoryIndex(index); overlay = Overlay.NONE }

    // ---- closing ----

    fun close(tab: Tab) {
        val wasVisible = tab.id == pool.visibleId
        val index = store.remove(tab)
        if (index < 0) return
        undo?.let { finishClose(it) }
        undo = Closed(tab, index)
        thumbs.drop(tab)
        // The page is kept (inactive) through the 5 s undo window: shutting it down now cost a dropped
        // frame in the card's exit animation, and keeping it makes Undo instant. Sound stops at once.
        // Every source of sound, not just the video Psi's player follows: embeds in frames, audio elements,
        // sites using their own player. Through the page and through the engine's own media controls.
        videos.silence(tab)
        tab.media?.pause()
        pool.sessionOf(tab)?.let { s -> app.runtime.webExtensionController.setTabActive(s, false); s.setActive(false) }
        val stamp = undo
        main.postDelayed({ if (undo === stamp) { undo = null; finishClose(stamp!!) } }, 5000)
        if (!tab.private && store.list(false).isEmpty()) {
            // The normal space is never left empty: a new tab opens and Psi goes into it (from the overview too).
            stamp?.opened = openNew(false)
        } else if (wasVisible) {
            val next = store.current(tab.private)
            if (next != null) showNow(next) else if (overlay != Overlay.TABS) openNew(tab.private) else pool.visibleId = null
        }
    }

    fun undoClose() {
        val u = undo ?: return
        undo = null
        store.restore(u.tab, u.index)
        videos.unsilence(u.tab)
        // The blank tab opened because the space was empty goes again, if it's still blank.
        u.opened?.let { t -> if (t.isNewTab && store.find(t.id) != null) { store.remove(t); pool.unload(t); store.forget(t) } }
        if (overlay != Overlay.TABS) show(u.tab)
    }

    private fun finishClose(c: Closed) {
        if (store.find(c.tab.id) != null) return // brought back with Undo
        asks.filter { it.tab === c.tab }.forEach { it.answer(null) }
        videos.forget(c.tab)
        pool.unload(c.tab)
        store.forget(c.tab)
    }

    fun closeAll(private: Boolean) {
        pool.closeAll(private)
        store.clear(private)
        if (store.inPrivate == private) pool.visibleId = null
        if (!private) openNew(false) // the normal space is never left empty
    }

    // ---- page tools ----

    fun setDesktop(on: Boolean) { current?.let { pool.setDesktop(it, on) } }

    /** Finds [text]; with [next] it moves to the next match of the last search. */
    fun find(text: String, next: Boolean = false) {
        val s = session() ?: return
        if (text.isEmpty()) { s.finder.clear(); findResult = ""; return }
        s.finder.find(if (next) null else text, 0).accept { r -> findResult = if (r == null || r.total == 0) "0/0" else "${r.current}/${r.total}" }
    }

    fun closeFind() { session()?.finder?.clear(); findOpen = false; findResult = "" }

    fun share() {
        val t = current ?: return
        val url = t.url ?: return
        activity?.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, url).putExtra(Intent.EXTRA_SUBJECT, t.title), null))
    }

    fun say(text: String) {
        toast = text
        main.postDelayed({ if (toast == text) toast = null }, 2500)
    }

    /** Returns false when Psi has nothing to go back to (the activity then goes to the background). */
    fun back(): Boolean {
        if (overlay != Overlay.NONE) { closeOverlay(); return true }
        asks.firstOrNull { it.tab.id == current?.id }?.let { it.answer(null); return true }
        if (findOpen) { closeFind(); return true }
        if (fullscreen) { if (fillScreen) videoCmd("exitFullscreen") else session()?.exitFullScreen(); return true }
        val t = current ?: return false
        if (t.canGoBack) { session()?.goBack(); return true }
        if (t.openedByApp) { close(t); undo = null; return false }
        return false
    }

    // ---- SessionPool.Events ----

    override fun onLocation(tab: Tab, url: String) {
        val readerOf = readerOriginal(url)
        if (readerOf != null) {
            tab.reader = true
            if (tab.url != readerOf) { tab.url = readerOf; store.changed(tab.private) }
            return
        }
        tab.reader = false
        // A new document (not just a #fragment change) reports again whether it has an article.
        if (tab.url?.substringBefore('#') != url.substringBefore('#')) {
            tab.readerable = false; tab.trackersBlocked = 0; tab.trackerKinds.clear(); tab.pageLang = null
        }
        if (tab.url != url) { tab.url = url; store.changed(tab.private) }
    }

    // ---- reader view ----

    private fun readerOriginal(url: String): String? {
        val base = app.core.baseUrl ?: return null
        if (!url.startsWith(base + "reader.html")) return null
        return url.substringAfter('#', "").substringAfter('|', "").takeIf { it.isNotEmpty() }?.let { java.net.URLDecoder.decode(it, "UTF-8") }
    }

    /** Opens reader view for the current page, or goes back to the page from it. */
    fun toggleReader() {
        val t = current ?: return
        overlay = Overlay.NONE
        if (t.reader) { if (t.canGoBack) goBack() else t.url?.let { u -> session()?.loadUri(u) }; return }
        if (!t.readerable || !videos.pageCmd(t, "reader")) say("Reader view isn't available for this page")
    }

    /** Whole-page translation with Firefox's on-device engine (the page's text stays on the phone). */
    fun translatePage() {
        val t = current ?: return
        val s = session() ?: return
        overlay = Overlay.NONE
        val st = s.sessionTranslation ?: run { say("Translation isn't available"); return }
        if (t.translated) { st.restoreOriginalPage(); return }
        val to = com.bengutteridge.psi.core.Translate.target(settings.translateTarget).gecko
        val from = t.pageLang
        if (from == null || from.substringBefore('-') == to) { say(if (from == null) "Couldn't tell this page's language" else "This page is already in your language"); return }
        val go = {
            say("Translating on your phone…")
            val opts = org.mozilla.geckoview.TranslationsController.SessionTranslation.TranslationOptions.Builder().downloadModel(true).build()
            st.translate(from, to, opts).accept({}, { e -> Log.w(TAG, "page translate failed", e); say("Couldn't translate this page") })
        }
        if (!t.private) { go(); return }
        // Language packs come from Mozilla, outside Tor. A private tab asks before fetching one.
        val want = setOf(from.substringBefore('-'), to)
        org.mozilla.geckoview.TranslationsController.RuntimeTranslation.listModelDownloadStates().accept({ models ->
            val missing = models.orEmpty().filter { m -> m.language?.code.let { it in want && it != "en" } && m.isDownloaded != true }
            val now = System.currentTimeMillis()
            when {
                missing.isEmpty() || now - packAskedAt < 10_000 -> { packAskedAt = 0; go() }
                else -> {
                    packAskedAt = now
                    say("Needs the ${missing.joinToString { it.language?.localizedDisplayName ?: it.language?.code ?: "language" }} pack from Mozilla, not over Tor. Tap Translate again to get it.")
                }
            }
        }, { go() })
    }
    private var packAskedAt = 0L

    override fun onPagePort(tab: Tab, port: org.mozilla.geckoview.WebExtension.Port?) {}

    override fun onPageRequest(tab: Tab, m: org.json.JSONObject): org.mozilla.geckoview.GeckoResult<Any>? {
        Log.d(TAG, "page: ${m.optString("type")}")
        when (m.optString("type")) {
            "readerable" -> tab.readerable = m.optBoolean("ok")
            "icon" -> icons.put(tab.host, tab.private, if (m.optBoolean("none")) null else m.optString("png").ifEmpty { null })
            "readerReady" -> {
                val base = app.core.baseUrl ?: return null
                val url = tab.url ?: return null
                pool.sessionOf(tab)?.loadUri(base + "reader.html#" + m.optString("key") + "|" + java.net.URLEncoder.encode(url, "UTF-8"))
            }
            "readerFailed" -> { Log.w(TAG, "reader failed: ${m.optString("error")}"); if (tab.id == pool.visibleId) say("Reader view couldn't read this page") }
            else -> return translate.onPageRequest(tab, m)
        }
        return null
    }

    override fun onTitle(tab: Tab, title: String?) {
        tab.title = title
        store.changed(tab.private)
        if (!tab.private && title != null) tab.url?.let { history.title(it, title) }
    }

    override fun onVisited(tab: Tab, url: String) {
        if (!url.startsWith("http:") && !url.startsWith("https:")) return
        if (!tab.private) history.visit(url, tab.title)
        if (tab.id == pool.visibleId) main.postDelayed({ if (pool.visibleId == tab.id) captureThumb(tab) }, 1200)
    }

    fun pageAtTop() = lastScrollY <= 0

    override fun onScroll(tab: Tab, scrollY: Int) {
        if (tab.id != pool.visibleId) return
        val dy = scrollY - lastScrollY
        lastScrollY = scrollY
        if (!settings.shrinkOnScroll) return
        val next = when {
            scrollY < 24 -> false
            dy > 14 -> true
            dy < -14 -> false
            else -> barCollapsed
        }
        // The docked bar gives its space back to the page when it shrinks. At the end of a page that
        // moves the page a little, which mustn't read as a scroll back up: let it settle first.
        val now = android.os.SystemClock.uptimeMillis()
        if (next != barCollapsed && (scrollY < 24 || now - collapseChangedAt > 600)) {
            barCollapsed = next
            collapseChangedAt = now
        }
    }
    private var collapseChangedAt = 0L

    override val promptDelegate: org.mozilla.geckoview.GeckoSession.PromptDelegate get() = prompts

    // ---------- passwords: the phone's autofill service (the Bitwarden app) first, the extension second ----------

    private fun autofill(): android.view.autofill.AutofillManager? =
        app.getSystemService(android.view.autofill.AutofillManager::class.java)?.takeIf { it.isEnabled }

    /** The password app behind Android autofill (Bitwarden, say), or null when none is set or it's Google's default. */
    fun passwordApp(): String? = runCatching {
        app.getSystemService(android.view.autofill.AutofillManager::class.java)?.autofillServiceComponentName?.packageName
    }.getOrNull()?.takeIf { it != "com.google.android.gms" }

    /**
     * The key button. On a page's field: the password app's fill list for that field (its own fingerprint
     * unlock, then it fills). Otherwise the Bitwarden extension's popup if it's installed, or the app itself.
     */
    fun passwords() {
        val v = view
        val node = v?.session?.autofillSession?.let { s -> s.focused?.let { s.dataFor(it).id } }
        val am = autofill()
        if (v != null && node != null && am != null && passwordApp() != null) {
            am.requestAutofill(v, node, v.session!!.autofillSession.focused!!.screenRect.let { r ->
                val loc = IntArray(2).also { v.getLocationOnScreen(it) }
                android.graphics.Rect(r.left - loc[0], r.top - loc[1], r.right - loc[0], r.bottom - loc[1])
            })
            return
        }
        if (app.bitwarden.extension != null) { app.bitwarden.click(); return }
        openPasswordApp()
    }

    /** Opens the password app (outside a field there's nothing to fill, so its vault). */
    fun openPasswordApp() {
        val pkg = passwordApp() ?: "com.x8bit.bitwarden"
        val launch = app.packageManager.getLaunchIntentForPackage(pkg)
        if (launch == null) { say("Set Bitwarden as your autofill service in Android's settings"); return }
        runCatching { (activity ?: app).startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** Extensions opening tabs (Bitwarden's web vault, sign-in, "open in a tab") and their options pages. */
    val extensionTabs = object : org.mozilla.geckoview.WebExtension.TabDelegate {
        override fun onNewTab(extension: org.mozilla.geckoview.WebExtension, details: org.mozilla.geckoview.WebExtension.CreateTabDetails):
            org.mozilla.geckoview.GeckoResult<org.mozilla.geckoview.GeckoSession> {
            // Bitwarden's own pages (unlock, add a login) open in its sheet rather than as a tab.
            if (extension.id == com.bengutteridge.psi.Bitwarden.BITWARDEN_ID && details.url?.startsWith("moz-extension://") == true)
                app.bitwarden.popout()?.let { return org.mozilla.geckoview.GeckoResult.fromValue(it) }
            val private = details.cookieStoreId?.startsWith("firefox-container-psi-private") == true && !lock.locked
            val tab = store.newTab(private, null, afterId = current?.id)
            tab.url = details.url ?: "about:blank"
            val session = pool.adoptNew(tab)
            if (details.active != false) main.post { app.bitwarden.closePopup(); app.extensions.closePopup(); show(tab) }
            return org.mozilla.geckoview.GeckoResult.fromValue(session)
        }
        override fun onOpenOptionsPage(extension: org.mozilla.geckoview.WebExtension) {
            extension.metaData.optionsPageUrl?.let { url -> main.post { app.bitwarden.closePopup(); app.extensions.closePopup(); openNew(false, url) } }
        }
    }

    override fun onNewWindow(opener: Tab, uri: String): Tab {
        val tab = store.newTab(opener.private, null, afterId = opener.id)
        tab.url = uri
        main.post { show(tab) }
        return tab
    }

    override fun onCloseRequest(tab: Tab) = close(tab)

    override fun onFullScreen(tab: Tab, full: Boolean) { fullscreen = full; if (!full) pipEntering = false }

    override fun onExternalLink(uri: String): Boolean {
        val act = activity ?: return false
        var fallback: String? = null
        return try {
            val intent = if (uri.startsWith("intent:")) Intent.parseUri(uri, Intent.URI_INTENT_SCHEME).apply {
                fallback = getStringExtra("browser_fallback_url")?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                addCategory(Intent.CATEGORY_BROWSABLE); component = null; selector = null
            } else Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addCategory(Intent.CATEGORY_BROWSABLE)
            act.startActivity(intent); true
        } catch (e: ActivityNotFoundException) {
            // The app isn't installed: the page's own fallback (its web version, or the app's store page) if it gave one.
            val f = fallback
            if (f != null) main.post { navigate(f, current?.private == true) }
            else if (uri.startsWith("market:")) say("No app store to open this link")
            else say("No app on this phone opens this link")
            false
        } catch (e: Exception) { Log.w(TAG, "external link failed", e); false }
    }

    override fun recentlyTapped(): Boolean =
        android.os.SystemClock.uptimeMillis() - ((view as? PsiGeckoView)?.lastTap ?: 0L) < 4000

    /** "Open in <app>" for a web link an installed app owns (YouTube, Spotify, Maps…). */
    class AppOffer(val tabId: String, val uri: String, val pkg: String, val label: String)
    var appOffer by mutableStateOf<AppOffer?>(null)

    /** The app that owns [uri], when one does (not a browser). */
    private fun appFor(uri: String): Pair<String, String>? = runCatching {
        val pm = app.packageManager
        val view = Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addCategory(Intent.CATEGORY_BROWSABLE)
        // Browsers open any address; an app that owns this one is listed for it but not for a made-up address.
        val browsers = pm.queryIntentActivities(Intent(Intent.ACTION_VIEW, Uri.parse("https://psi-check.invalid/")).addCategory(Intent.CATEGORY_BROWSABLE), 0)
            .map { it.activityInfo.packageName }.toSet()
        pm.queryIntentActivities(view, 0).firstOrNull { it.activityInfo.packageName !in browsers && it.activityInfo.packageName != app.packageName }
            ?.let { it.activityInfo.packageName to it.loadLabel(pm).toString() }
    }.getOrNull()

    override fun onAppLink(tab: Tab, uri: String): Boolean {
        if (settings.openInApps == "never" || tab.id != pool.visibleId) return false
        val (pkg, label) = appFor(uri) ?: return false
        if (settings.openInApps == "always" && !tab.private && openInApp(uri, pkg)) return true
        // Ask (and always in private tabs): the page loads in Psi, with a pill to open it in the app instead.
        main.post {
            val offer = AppOffer(tab.id, uri, pkg, label)
            appOffer = offer
            main.postDelayed({ if (appOffer === offer) appOffer = null }, 8000)
        }
        return false
    }

    fun openInApp(uri: String, pkg: String): Boolean = runCatching {
        (activity ?: app).startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)).addCategory(Intent.CATEGORY_BROWSABLE)
            .setPackage(pkg).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        true
    }.getOrDefault(false)

    override fun onTrackerBlocked(tab: Tab, event: org.mozilla.geckoview.ContentBlocking.BlockEvent) {
        if (event.antiTrackingCategory == 0 && event.cookieBehaviorCategory == 0 && event.safeBrowsingCategory == 0) return
        tab.trackersBlocked++
        val kind = if (event.antiTrackingCategory != 0) com.bengutteridge.psi.engine.TrackerKinds.of(event.antiTrackingCategory)
            else if (event.cookieBehaviorCategory != 0) "cross-site cookies" else "unsafe"
        tab.trackerKinds[kind] = (tab.trackerKinds[kind] ?: 0) + 1
        if (++blockedSinceSave == 1) main.postDelayed({
            settings.trackersBlocked = settings.trackersBlocked + blockedSinceSave; blockedSinceSave = 0
        }, 3000)
    }

    override fun onHistoryList(tab: Tab, list: GeckoSession.HistoryDelegate.HistoryList) {
        navHistory[tab.id] = list.toList() to list.currentIndex
    }

    override fun onSessionLost(tab: Tab) { showNow(tab) }

    override fun videoHandler(tab: Tab) = videos.handlerFor(tab)

    // ---- site permissions ----

    private fun ask(tab: Tab, what: com.bengutteridge.psi.engine.Ask, uri: String, third: String? = null, answer: (Boolean?) -> Unit) {
        var done = false
        lateinit var a: com.bengutteridge.psi.engine.PermissionAsk
        a = com.bengutteridge.psi.engine.PermissionAsk(tab, what, Tab.hostOf(uri), third?.let { Tab.hostOf(it) }?.takeIf { it != Tab.hostOf(uri) }) { r ->
            if (!done) { done = true; asks.remove(a); answer(r) }
        }
        asks += a
    }

    /** Answers to the prompt's questions are remembered by Gecko per site (per space: private tabs keep their own). */
    override fun onContentPermission(tab: Tab, perm: GeckoSession.PermissionDelegate.ContentPermission): org.mozilla.geckoview.GeckoResult<Int> {
        val P = GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
        val D = GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
        when (perm.permission) {
            // Silent autoplay is fine; sound waits for a tap. Cross-site tracking is never allowed.
            GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_INAUDIBLE -> return org.mozilla.geckoview.GeckoResult.fromValue(P)
            GeckoSession.PermissionDelegate.PERMISSION_AUTOPLAY_AUDIBLE ->
                return org.mozilla.geckoview.GeckoResult.fromValue(if (!tab.private && sites.autoplay(Tab.hostOf(perm.uri))) P else D)
            GeckoSession.PermissionDelegate.PERMISSION_TRACKING -> return org.mozilla.geckoview.GeckoResult.fromValue(D)
            GeckoSession.PermissionDelegate.PERMISSION_DESKTOP_NOTIFICATION -> if (tab.private) return org.mozilla.geckoview.GeckoResult.fromValue(D)
        }
        val what = com.bengutteridge.psi.engine.askFor(perm.permission) ?: return org.mozilla.geckoview.GeckoResult.fromValue(D)
        val r = org.mozilla.geckoview.GeckoResult<Int>()
        // Already answered for this site (in this space)? Then Gecko's stored answer stands.
        app.runtime.storageController.getPermissions(perm.uri, perm.contextId, perm.privateMode).accept({ stored ->
            val v = stored.orEmpty().firstOrNull { it.permission == perm.permission &&
                (perm.permission != GeckoSession.PermissionDelegate.PERMISSION_STORAGE_ACCESS || it.thirdPartyOrigin == perm.thirdPartyOrigin) }?.value
            if (v == P || v == D) r.complete(v) else askSite(tab, what, perm, r)
        }, { askSite(tab, what, perm, r) })
        return r
    }

    private fun askSite(tab: Tab, what: com.bengutteridge.psi.engine.Ask, perm: GeckoSession.PermissionDelegate.ContentPermission, r: org.mozilla.geckoview.GeckoResult<Int>) {
        val P = GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW
        val D = GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY
        ask(tab, what, perm.uri, perm.thirdPartyOrigin) { allow ->
            // Site notifications need Android's notification permission too.
            if (allow == true && what == com.bengutteridge.psi.engine.Ask.NOTIFICATIONS && android.os.Build.VERSION.SDK_INT >= 33) {
                val h = host
                if (h == null) r.complete(D) else h.requestAndroidPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS)) { ok -> r.complete(if (ok) P else D) }
                return@ask
            }
            r.complete(if (allow == true) P else D)
            // "Not now" isn't remembered: the site can ask again next time.
            if (allow == null) main.postDelayed({ app.runtime.storageController.setPermission(perm, GeckoSession.PermissionDelegate.ContentPermission.VALUE_PROMPT) }, 300)
        }
    }

    override fun onAndroidPermissions(tab: Tab, perms: Array<String>, cb: GeckoSession.PermissionDelegate.Callback) {
        val h = host ?: run { cb.reject(); return }
        val cam = android.Manifest.permission.CAMERA in perms
        val mic = android.Manifest.permission.RECORD_AUDIO in perms
        if (!cam && !mic) { h.requestAndroidPermissions(perms) { ok -> if (ok) cb.grant() else cb.reject() }; return }
        // Camera/mic: Gecko asks for Android's permission before the site's request reaches Psi.
        // Psi asks you first, so Android's dialog only follows a yes.
        val what = when { cam && mic -> com.bengutteridge.psi.engine.Ask.CAMERA_MIC; cam -> com.bengutteridge.psi.engine.Ask.CAMERA; else -> com.bengutteridge.psi.engine.Ask.MICROPHONE }
        ask(tab, what, tab.url ?: "") { allow ->
            if (allow != true) { cb.reject(); return@ask }
            mediaAllowedAt[tab.id] = android.os.SystemClock.elapsedRealtime()
            h.requestAndroidPermissions(perms) { ok -> if (ok) cb.grant() else cb.reject() }
        }
    }
    /** You just allowed camera/mic for this tab before Android's dialog; the request that follows isn't asked twice. */
    private val mediaAllowedAt = HashMap<String, Long>()

    override fun onMediaPermission(tab: Tab, uri: String, video: Array<GeckoSession.PermissionDelegate.MediaSource>?,
        audio: Array<GeckoSession.PermissionDelegate.MediaSource>?, cb: GeckoSession.PermissionDelegate.MediaCallback) {
        val cam = video?.filter { it.source == GeckoSession.PermissionDelegate.MediaSource.SOURCE_CAMERA }?.let { l -> l.firstOrNull { it.name?.contains("front", true) == true } ?: l.firstOrNull() }
        val mic = audio?.firstOrNull { it.source == GeckoSession.PermissionDelegate.MediaSource.SOURCE_MICROPHONE }
        if (cam == null && mic == null) { cb.reject(); return }
        val what = when { cam != null && mic != null -> com.bengutteridge.psi.engine.Ask.CAMERA_MIC; cam != null -> com.bengutteridge.psi.engine.Ask.CAMERA; else -> com.bengutteridge.psi.engine.Ask.MICROPHONE }
        val pre = mediaAllowedAt.remove(tab.id)
        if (pre != null && android.os.SystemClock.elapsedRealtime() - pre < 30_000) { cb.grant(cam, mic); return }
        // Camera and microphone are asked every time, as Firefox does.
        ask(tab, what, uri) { allow -> if (allow == true) cb.grant(cam, mic) else cb.reject() }
    }

    // ---- site shield ----

    val ech = com.bengutteridge.psi.engine.EchLookup()
    val icons = SiteIcons(java.io.File(app.filesDir, "icons"))
    val suggest = com.bengutteridge.psi.engine.SearchSuggest()

    /** Strict (default) or standard tracking protection, for every tab. */
    fun applyTracking() {
        val cb = app.runtime.settings.contentBlocking
        val strict = settings.strictTracking
        cb.setEnhancedTrackingProtectionLevel(if (strict) org.mozilla.geckoview.ContentBlocking.EtpLevel.STRICT else org.mozilla.geckoview.ContentBlocking.EtpLevel.DEFAULT)
        cb.setAntiTracking(if (strict) org.mozilla.geckoview.ContentBlocking.AntiTracking.STRICT else org.mozilla.geckoview.ContentBlocking.AntiTracking.DEFAULT)
        cb.setStrictSocialTrackingProtection(strict)
    }

    /**
     * Settings → Clear browsing data. Gecko clears cookies and caches for every space at once, so
     * private tabs' cookies go too (their tabs stay).
     */
    fun clearBrowsingData(history: Boolean, cookies: Boolean, cache: Boolean, downloadList: Boolean) {
        val F = org.mozilla.geckoview.StorageController.ClearFlags.COOKIES
        var flags = 0L
        if (cookies) flags = flags or F or org.mozilla.geckoview.StorageController.ClearFlags.DOM_STORAGES or org.mozilla.geckoview.StorageController.ClearFlags.AUTH_SESSIONS
        if (cache) flags = flags or org.mozilla.geckoview.StorageController.ClearFlags.ALL_CACHES
        if (history) { this.history.clear(); icons.clearAll() }
        if (downloadList) downloads.clear()
        if (flags != 0L) app.runtime.storageController.clearData(flags).accept({ say("Cleared") }, { say("Couldn't clear everything") })
        else say("Cleared")
    }

    /** Tracker blocking is on for [tab]'s site unless you turned it off there. */
    fun trackingOn(tab: Tab) = tab.pagePerms.firstOrNull { it.permission == GeckoSession.PermissionDelegate.PERMISSION_TRACKING }
        ?.value != GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW

    fun setTrackingOn(tab: Tab, on: Boolean) {
        val p = tab.pagePerms.firstOrNull { it.permission == GeckoSession.PermissionDelegate.PERMISSION_TRACKING }
            ?: run { say("Reload the page first"); return }
        app.runtime.storageController.setPermission(p, if (on) GeckoSession.PermissionDelegate.ContentPermission.VALUE_DENY else GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW)
        pool.sessionOf(tab)?.reload()
    }

    /** This site's remembered answers (location, notifications…), for the shield. */
    fun sitePermissions(tab: Tab, done: (List<GeckoSession.PermissionDelegate.ContentPermission>) -> Unit) {
        val url = tab.url ?: return done(emptyList())
        app.runtime.storageController.getPermissions(url, if (tab.private) SessionPool.PRIVATE_CONTEXT else null, false).accept({ l ->
            done(l.orEmpty().filter { com.bengutteridge.psi.engine.askFor(it.permission) != null && it.value != GeckoSession.PermissionDelegate.ContentPermission.VALUE_PROMPT })
        }, { done(emptyList()) })
    }

    fun forgetPermission(p: GeckoSession.PermissionDelegate.ContentPermission) =
        app.runtime.storageController.setPermission(p, GeckoSession.PermissionDelegate.ContentPermission.VALUE_PROMPT)

    /** Cookies, storage and caches for [tab]'s site (not its permissions), then a reload. */
    fun clearSiteData(tab: Tab) {
        val host = tab.host.ifEmpty { return }
        // Cookies, network and image caches, site storage, sign-ins (ClearFlags 1|2|4|16|32); permissions stay.
        val flags = org.mozilla.geckoview.StorageController.ClearFlags.COOKIES or org.mozilla.geckoview.StorageController.ClearFlags.ALL_CACHES or
            org.mozilla.geckoview.StorageController.ClearFlags.DOM_STORAGES or org.mozilla.geckoview.StorageController.ClearFlags.AUTH_SESSIONS
        app.runtime.storageController.clearDataFromBaseDomain(host, flags)
            .accept({ say("Cleared $host's cookies and data"); pool.sessionOf(tab)?.reload() }, { say("Couldn't clear $host's data") })
    }

    fun setAutoplay(tab: Tab, on: Boolean) { sites.setAutoplay(tab.host, on); pool.sessionOf(tab)?.reload() }

    // ---- QR scanner ----

    /** Text for the address field when it next opens (a scanned code that isn't a web address). */
    var addressPrefill by mutableStateOf<String?>(null)

    fun startScan() {
        val h = host ?: return
        hideKeyboard()
        h.requestAndroidPermissions(arrayOf(android.Manifest.permission.CAMERA)) { ok ->
            if (ok) overlay = Overlay.SCAN else say("Psi needs the camera to scan codes")
        }
    }

    /** A scanned web address opens; anything else goes into the address field to search or edit. */
    fun onScanned(text: String) {
        val t = text.trim()
        val web = Regex("^(https?://)\\S+$", RegexOption.IGNORE_CASE).matches(t)
        if (web) navigate(t, addressPrivate) else { addressPrefill = t; overlay = Overlay.ADDRESS }
    }

    // ---- extensions ----

    /** The add-on shown on an addons.mozilla.org page (its slug), if this tab is on one. */
    fun amoAddon(tab: Tab?): String? = tab?.url?.let { Regex("^https://addons\\.mozilla\\.org/[^?#]*/addon/([^/?#]+)").find(it)?.groupValues?.get(1) }

    fun installFromAmo(slug: String) {
        say("Getting the extension…")
        (app as com.bengutteridge.psi.PsiApp).extensions.installFromAmo(slug) { n -> say(if (n != null) "$n added" else "The extension wasn't added") }
    }

    // ---- downloads ----

    override fun onDownload(tab: Tab, response: org.mozilla.geckoview.WebResponse) {
        val (name, mime) = com.bengutteridge.psi.engine.Downloads.nameAndType(response)
        // Extensions (addons.mozilla.org's "Add to Firefox", or any .xpi link) install through Psi's prompt.
        if (mime == "application/x-xpinstall" || name.endsWith(".xpi", true)) {
            runCatching { response.body?.close() }
            (app as com.bengutteridge.psi.PsiApp).extensions.install(response.uri) { n -> say(if (n != null) "$n added" else "The extension wasn't added") }
            return
        }
        if (tab.private) {
            // Private downloads: you choose where; Psi keeps no record of them.
            val h = host ?: run { runCatching { response.body?.close() }; return }
            h.createDocument(name, mime) { uri ->
                if (uri == null) { runCatching { response.body?.close() }; say("Download cancelled"); return@createDocument }
                say("Saving $name…")
                downloads.saveTo(response, uri) { ok -> say(if (ok) "Saved $name" else "Couldn't save $name") }
            }
            return
        }
        say("Downloading $name")
        downloads.saveToDownloads(response) { d ->
            if (d.status == "done") say("$name downloaded") else if (d.status == "failed") say("$name didn't download")
        }
    }

    fun openDownload(d: com.bengutteridge.psi.engine.Download) {
        val uri = d.uri ?: return
        try {
            activity?.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(uri), d.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        } catch (e: ActivityNotFoundException) { say("No app can open ${d.name}") }
    }

    // ---- video ----

    fun video(): com.bengutteridge.psi.engine.VideoState? = current?.let { videos.current[it.id] }

    /** Fullscreen entered by turning the phone sideways: Psi's own, drawn over the page (no tap, so no page fullscreen). */
    var fillScreen by mutableStateOf(false)
    private var fillSince = 0L

    /** The phone turned. Sideways with a video playing: fullscreen. Upright again: leave the fullscreen that turning entered. */
    fun onTurned(landscape: Boolean) {
        if (landscape) {
            val v = video() ?: return
            if (!settings.rotateFullscreen || !v.playing || fullscreen || pip || overlay != Overlay.NONE || findOpen) return
            if (current?.isNewTab != false) return
            fillSince = android.os.SystemClock.uptimeMillis()
            fillScreen = true; fullscreen = true
            videoCmd("fillOn")
        } else if (fillScreen) videoCmd("exitFullscreen")
    }
    fun videoCmd(cmd: String, extra: org.json.JSONObject.() -> Unit = {}) { current?.let { videos.cmd(it, cmd, extra) } }

    override fun config(tab: Tab): org.json.JSONObject = org.json.JSONObject()
        .put("type", "config")
        .put("enabled", !sites.sitePlayer(tab.host))
        .put("keepVisible", settings.keepPlayingScreenOff)
        .put("scale", com.bengutteridge.psi.core.uiScale(settings.barSize).toDouble())

    override fun onOpenSettings(tab: Tab) { if (tab.id == pool.visibleId) overlay = Overlay.VIDEO_SETTINGS }

    override fun onPip(tab: Tab) { if (tab.id == pool.visibleId) pipHost?.enterPip() }

    override fun onPipPrep(tab: Tab) {
        if (tab.id != pool.visibleId) return
        pipEntering = true
        // Fullscreen refused: nothing will clear it otherwise.
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ if (!fullscreen) pipEntering = false }, 2500)
    }

    override fun onUseSitePlayer(tab: Tab) {
        sites.setSitePlayer(tab.host, true)
        videos.pushConfig(tab)
        say("Using ${tab.host}'s own player. Turn Psi's back on in Settings.")
    }

    fun setSitePlayer(host: String, site: Boolean) {
        sites.setSitePlayer(host, site)
        store.normal.plus(store.private).filter { it.host == host }.forEach { videos.pushConfig(it) }
    }

    /** Compact / Regular / Large: the whole interface, and the in-page player with it. */
    fun setSize(size: com.bengutteridge.psi.core.BarSize) {
        settings.barSize = size
        app.core.setUiScale(com.bengutteridge.psi.core.uiScale(size))
        (store.normal + store.private).forEach { videos.pushConfig(it) }
    }

    fun setKeepPlaying(on: Boolean) {
        settings.keepPlayingScreenOff = on
        (store.normal + store.private).forEach { videos.pushConfig(it) }
    }

    override fun onVideoChanged(tab: Tab, state: com.bengutteridge.psi.engine.VideoState?) {
        if (tab.id == pool.visibleId) pipHost?.refreshPip()
        // Psi's own fullscreen (from turning sideways) ends when the player leaves it.
        if (fillScreen && tab.id == pool.visibleId && state?.fullscreen != true &&
            android.os.SystemClock.uptimeMillis() - fillSince > 1500) { fillScreen = false; fullscreen = false }
        // Artwork for the lock screen and Fluid Cloud when the page has none: a frame of the video.
        if (state != null && state.playing && !tab.private && state.topFrame && frameFor != state.id && tab.id == pool.visibleId && !pip) {
            frameFor = state.id
            main.postDelayed({ captureVideoFrame(tab) }, 1500)
        }
        // Sleep timer "end of video": once it has ended, the next thing to start is paused.
        if (sleepAtEnd && state != null) {
            if (!state.playing && state.d > 0 && state.t >= state.d - 0.6) sleepEnded = true
            else if (state.playing && sleepEnded) { videos.cmd(tab, "pause"); setSleep(0) }
        }
    }
    private var sleepEnded = false
    private var frameFor: String? = null

    private fun captureVideoFrame(tab: Tab) {
        val v = view ?: return
        val s = videos.current[tab.id] ?: return
        if (pool.visibleId != tab.id || s.rect.size < 4 || pip || overlay != Overlay.NONE) { frameFor = null; return }
        v.capturePixels().accept({ bmp ->
            bmp ?: return@accept
            val x = (s.rect[0] * s.dpr).toInt().coerceIn(0, bmp.width - 1); val y = (s.rect[1] * s.dpr).toInt().coerceIn(0, bmp.height - 1)
            val w = (s.rect[2] * s.dpr).toInt().coerceAtMost(bmp.width - x); val h = (s.rect[3] * s.dpr).toInt().coerceAtMost(bmp.height - y)
            if (w > 40 && h > 40) com.bengutteridge.psi.MediaHub.offerFrame(android.graphics.Bitmap.createBitmap(bmp, x, y, w, h))
        }, { })
    }

    /** Minutes until playback pauses; 0 = off, -1 = at the end of this video. */
    fun setSleep(minutes: Int) {
        sleepRunnable?.let { main.removeCallbacks(it) }
        sleepRunnable = null; sleepAtEnd = false; sleepEnded = false
        sleepLabel = when (minutes) { 0 -> "Off"; -1 -> "End of video"; else -> "$minutes min" }
        if (minutes > 0) sleepRunnable = Runnable {
            (store.normal + store.private).forEach { t -> videos.cmd(t, "pause") }
            sleepLabel = "Off"; say("Sleep timer paused playback")
        }.also { main.postDelayed(it, minutes * 60_000L) }
        if (minutes == -1) sleepAtEnd = true
    }
}
