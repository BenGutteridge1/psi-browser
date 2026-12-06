package com.bengutteridge.psi.engine

import android.app.ActivityManager
import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import com.bengutteridge.psi.MediaHub
import com.bengutteridge.psi.PsiApp
import com.bengutteridge.psi.TAG
import com.bengutteridge.psi.tabs.LivePolicy
import com.bengutteridge.psi.tabs.Tab
import com.bengutteridge.psi.tabs.TabStore
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSessionSettings
import org.mozilla.geckoview.MediaSession

/**
 * Keeps a few tabs live as GeckoSessions and the rest as saved state (see [LivePolicy]).
 * Restoring a tab brings back its history, scroll position and form contents.
 */
@OptIn(UnstableApi::class)
class SessionPool(private val app: PsiApp, private val store: TabStore, private val events: Events) {
    interface Events {
        val promptDelegate: GeckoSession.PromptDelegate
        fun onLocation(tab: Tab, url: String)
        fun onTitle(tab: Tab, title: String?)
        fun onVisited(tab: Tab, url: String)
        fun onScroll(tab: Tab, scrollY: Int)
        fun onNewWindow(opener: Tab, uri: String): Tab
        fun onCloseRequest(tab: Tab)
        fun onFullScreen(tab: Tab, full: Boolean)
        fun onExternalLink(uri: String): Boolean
        /** A web link the user followed (a tap, or a redirect from one): an installed app may own it. True = the app opened it. */
        fun onAppLink(tab: Tab, uri: String): Boolean
        /** Whether the page on screen was tapped in the last few seconds (scripts often hand off to an app just after a tap). */
        fun recentlyTapped(): Boolean
        fun onTrackerBlocked(tab: Tab, event: ContentBlocking.BlockEvent)
        fun onHistoryList(tab: Tab, list: GeckoSession.HistoryDelegate.HistoryList)
        fun onSessionLost(tab: Tab)
        fun videoHandler(tab: Tab): com.bengutteridge.psi.CoreExtension.TabHandler
        fun onDownload(tab: Tab, response: org.mozilla.geckoview.WebResponse)
        fun onContentPermission(tab: Tab, perm: GeckoSession.PermissionDelegate.ContentPermission): GeckoResult<Int>
        fun onAndroidPermissions(tab: Tab, perms: Array<String>, cb: GeckoSession.PermissionDelegate.Callback)
        fun onMediaPermission(tab: Tab, uri: String, video: Array<GeckoSession.PermissionDelegate.MediaSource>?,
            audio: Array<GeckoSession.PermissionDelegate.MediaSource>?, cb: GeckoSession.PermissionDelegate.MediaCallback)
    }

    private val sessions = LinkedHashMap<String, GeckoSession>()
    var limit = (app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).let { am ->
        val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        maxOf(LivePolicy.limitFor(am.memoryClass), LivePolicy.limitForRam(mem.totalMem))
    }
    var visibleId: String? = null

    private val requestedAt = HashMap<String, Long>()

    fun sessionOf(tab: Tab): GeckoSession? = sessions[tab.id]

    /** Addresses to open once a tab's restore has landed (a load sent during a restore gets replaced by it). */
    private val pendingLoad = HashMap<String, String>()
    /** Tabs whose session exists but whose saved page hasn't landed yet. */
    private val restoring = HashSet<String>()

    /** Opens [url] in [tab], restoring the tab first if it's unloaded so its back history survives. */
    fun load(tab: Tab, url: String) {
        val live = sessions[tab.id]
        if (live != null && tab.id !in restoring) { live.loadUri(url); return }
        pendingLoad[tab.id] = url
        if (live == null) ensure(tab) { }
    }
    fun liveCount() = sessions.size

    /** Gives [tab]'s session to [ready], creating or restoring it if the tab is unloaded. */
    fun ensure(tab: Tab, ready: (GeckoSession) -> Unit) {
        sessions[tab.id]?.let { ready(it); return }
        val session = create(tab)
        sessions[tab.id] = session
        tab.live = true
        restoring += tab.id
        store.loadState(tab) { state ->
            if (sessions[tab.id] !== session) return@loadState
            val go: () -> Unit = {
                val parsed = state?.let { runCatching { GeckoSession.SessionState.fromString(it) }.getOrNull() }
                when {
                    parsed != null -> session.restoreState(parsed)
                    else -> {
                        restoring.remove(tab.id)
                        (pendingLoad.remove(tab.id) ?: tab.url)?.let { session.loadUri(it) }
                    }
                }
                Unit
            }
            // A private tab never loads before Tor routing is in place.
            if (tab.private) app.core.afterRoutingReady(go) else go()
            ready(session)
        }
        trim()
    }

    /** A session handed to Gecko for a page's window.open() / target=_blank. It must not be opened by us. */
    fun adoptNew(tab: Tab): GeckoSession {
        val session = configure(tab, GeckoSession(settingsFor(tab)))
        sessions[tab.id] = session
        tab.live = true
        android.os.Handler(android.os.Looper.getMainLooper()).post { app.core.attach(session, events.videoHandler(tab)) }
        return session
    }

    fun unload(tab: Tab) {
        pendingLoad.remove(tab.id); restoring.remove(tab.id)
        val s = sessions.remove(tab.id) ?: return
        tab.live = false
        s.close()
        Log.i(TAG, "unloaded tab ${tab.id.take(8)} (${sessions.size} live)")
    }

    fun trim(extraTightness: Int = 0) {
        val live = sessions.keys.filter { store.find(it) != null }.mapNotNull { id ->
            store.find(id)?.let { LivePolicy.Live(id, it.lastActive, id == visibleId, it.playing) }
        }
        // Closed tabs keep their session until their undo window ends (Browser.finishClose).
        LivePolicy.toEvict(live, (limit - extraTightness).coerceAtLeast(1)).forEach { id -> store.find(id)?.let { unload(it) } }
    }

    fun closeAll(private: Boolean) {
        sessions.entries.filter { store.find(it.key)?.private ?: true == private }.toList().forEach { (id, s) ->
            sessions.remove(id); s.close()
        }
    }

    private fun settingsFor(tab: Tab) = GeckoSessionSettings.Builder()
        .contextId(if (tab.private) PRIVATE_CONTEXT else null)
        .userAgentMode(if (tab.desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE)
        .viewportMode(if (tab.desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE)
        .build()

    private fun create(tab: Tab): GeckoSession = configure(tab, GeckoSession(settingsFor(tab))).also {
        it.open(app.runtime)
        app.core.attach(it, events.videoHandler(tab))
    }

    fun setDesktop(tab: Tab, desktop: Boolean) {
        tab.desktop = desktop
        sessions[tab.id]?.let {
            it.settings.userAgentMode = if (desktop) GeckoSessionSettings.USER_AGENT_MODE_DESKTOP else GeckoSessionSettings.USER_AGENT_MODE_MOBILE
            it.settings.viewportMode = if (desktop) GeckoSessionSettings.VIEWPORT_MODE_DESKTOP else GeckoSessionSettings.VIEWPORT_MODE_MOBILE
            it.reload()
        }
        store.changed(tab.private)
    }

    private fun configure(tab: Tab, s: GeckoSession): GeckoSession {
        s.promptDelegate = events.promptDelegate
        s.navigationDelegate = object : GeckoSession.NavigationDelegate {
            override fun onLocationChange(session: GeckoSession, url: String?, perms: MutableList<GeckoSession.PermissionDelegate.ContentPermission>, hasUserGesture: Boolean) {
                if (url != null && url != "about:blank") tab.pagePerms = perms.toList()
                if (url != null && url != "about:blank") {
                    restoring.remove(tab.id)
                    pendingLoad.remove(tab.id)?.let { session.loadUri(it); return }
                    events.onLocation(tab, url)
                }
            }
            override fun onCanGoBack(session: GeckoSession, canGoBack: Boolean) { tab.canGoBack = canGoBack }
            override fun onCanGoForward(session: GeckoSession, canGoForward: Boolean) { tab.canGoForward = canGoForward }
            override fun onNewSession(session: GeckoSession, uri: String): GeckoResult<GeckoSession> =
                GeckoResult.fromValue(adoptNew(events.onNewWindow(tab, uri)))
            override fun onLoadRequest(session: GeckoSession, request: GeckoSession.NavigationDelegate.LoadRequest): GeckoResult<AllowOrDeny> {
                val u = request.uri
                if (com.bengutteridge.psi.BuildConfig.DEBUG) requestedAt[tab.id] = android.os.SystemClock.uptimeMillis()
                val web = u.startsWith("http:") || u.startsWith("https:") || u.startsWith("about:") ||
                    u.startsWith("data:") || u.startsWith("blob:") || u.startsWith("moz-extension:") || u.startsWith("resource:")
                // What the user set off: a tap, a redirect from one, or a script running just after one.
                // Addresses typed or opened from other apps (direct navigations) stay in Psi.
                val followed = !request.isDirectNavigation && (request.hasUserGesture || request.isRedirect || events.recentlyTapped())
                if (web) {
                    if (followed && (u.startsWith("https:") || u.startsWith("http:")) && events.onAppLink(tab, u)) return GeckoResult.deny()
                    return GeckoResult.allow()
                }
                // mailto:, tel:, intent:, market: and apps' own addresses leave Psi only when the user set them off.
                if (followed) events.onExternalLink(u)
                return GeckoResult.deny()
            }
        }
        s.progressDelegate = object : GeckoSession.ProgressDelegate {
            private var startedAt = 0L
            override fun onPageStart(session: GeckoSession, url: String) {
                startedAt = android.os.SystemClock.uptimeMillis()
                requestedAt.remove(tab.id)?.let { if (com.bengutteridge.psi.BuildConfig.DEBUG) Log.i(TAG, "page wait ${startedAt - it} ms before it started arriving: ${url.take(60)}") }
            }
            override fun onPageStop(session: GeckoSession, success: Boolean) {
                if (com.bengutteridge.psi.BuildConfig.DEBUG && startedAt > 0)
                    Log.i(TAG, "page load ${android.os.SystemClock.uptimeMillis() - startedAt} ms ok=$success private=${tab.private} ${tab.url?.take(60)}")
                startedAt = 0L
            }
            override fun onProgressChange(session: GeckoSession, progress: Int) { tab.progress = progress / 100f }
            override fun onSecurityChange(session: GeckoSession, securityInfo: GeckoSession.ProgressDelegate.SecurityInformation) {
                tab.secure = securityInfo.isSecure
            }
            override fun onSessionStateChange(session: GeckoSession, sessionState: GeckoSession.SessionState) {
                store.saveState(tab, sessionState.toString())
            }
        }
        s.contentDelegate = object : GeckoSession.ContentDelegate {
            override fun onTitleChange(session: GeckoSession, title: String?) { events.onTitle(tab, title) }
            override fun onFullScreen(session: GeckoSession, fullScreen: Boolean) { events.onFullScreen(tab, fullScreen) }
            override fun onCloseRequest(session: GeckoSession) { events.onCloseRequest(tab) }
            override fun onCrash(session: GeckoSession) { recover(tab, session, "crashed") }
            override fun onKill(session: GeckoSession) { recover(tab, session, "was stopped by Android") }
            override fun onExternalResponse(session: GeckoSession, response: org.mozilla.geckoview.WebResponse) { events.onDownload(tab, response) }
        }
        s.scrollDelegate = object : GeckoSession.ScrollDelegate {
            override fun onScrollChanged(session: GeckoSession, scrollX: Int, scrollY: Int) { events.onScroll(tab, scrollY) }
        }
        s.historyDelegate = object : GeckoSession.HistoryDelegate {
            override fun onVisited(session: GeckoSession, url: String, lastVisitedURL: String?, flags: Int): GeckoResult<Boolean>? {
                if (flags and GeckoSession.HistoryDelegate.VISIT_TOP_LEVEL != 0 && flags and GeckoSession.HistoryDelegate.VISIT_UNRECOVERABLE_ERROR == 0) {
                    events.onVisited(tab, url)
                }
                return GeckoResult.fromValue(!tab.private)
            }
            override fun onHistoryStateChange(session: GeckoSession, historyList: GeckoSession.HistoryDelegate.HistoryList) {
                events.onHistoryList(tab, historyList)
            }
        }
        s.contentBlockingDelegate = object : ContentBlocking.Delegate {
            override fun onContentBlocked(session: GeckoSession, event: ContentBlocking.BlockEvent) { events.onTrackerBlocked(tab, event) }
        }
        s.translationsSessionDelegate = object : org.mozilla.geckoview.TranslationsController.SessionTranslation.Delegate {
            override fun onTranslationStateChange(session: GeckoSession, state: org.mozilla.geckoview.TranslationsController.SessionTranslation.TranslationState?) {
                if (state == null) return
                tab.pageLang = state.detectedLanguages?.docLangTag
                tab.translated = state.requestedTranslationPair != null && state.error == null
                if (state.error != null) Log.w(TAG, "translation: ${state.error}")
            }
        }
        val media = MediaHub.delegateFor(tab.private)
        // Every callback is forwarded by hand: Kotlin's `by` delegation skips Java default methods,
        // which silently dropped the page's title and position on the lock screen.
        s.mediaSessionDelegate = object : MediaSession.Delegate {
            override fun onActivated(session: GeckoSession, mediaSession: MediaSession) { tab.media = mediaSession; media.onActivated(session, mediaSession) }
            override fun onDeactivated(session: GeckoSession, mediaSession: MediaSession) {
                tab.playing = false; if (tab.media === mediaSession) tab.media = null; media.onDeactivated(session, mediaSession)
            }
            override fun onMetadata(session: GeckoSession, mediaSession: MediaSession, meta: MediaSession.Metadata) = media.onMetadata(session, mediaSession, meta)
            override fun onFeatures(session: GeckoSession, mediaSession: MediaSession, features: Long) = media.onFeatures(session, mediaSession, features)
            override fun onPositionState(session: GeckoSession, mediaSession: MediaSession, state: MediaSession.PositionState) = media.onPositionState(session, mediaSession, state)
            override fun onFullscreen(session: GeckoSession, mediaSession: MediaSession, enabled: Boolean, meta: MediaSession.ElementMetadata?) = media.onFullscreen(session, mediaSession, enabled, meta)
            override fun onPlay(session: GeckoSession, mediaSession: MediaSession) { tab.playing = true; media.onPlay(session, mediaSession) }
            override fun onPause(session: GeckoSession, mediaSession: MediaSession) { tab.playing = false; media.onPause(session, mediaSession); if (tab.private) app.browser.lock.onPlaybackStopped() }
            override fun onStop(session: GeckoSession, mediaSession: MediaSession) { tab.playing = false; media.onStop(session, mediaSession) }
        }
        s.permissionDelegate = object : GeckoSession.PermissionDelegate {
            override fun onContentPermissionRequest(session: GeckoSession, perm: GeckoSession.PermissionDelegate.ContentPermission): GeckoResult<Int> =
                events.onContentPermission(tab, perm)
            override fun onAndroidPermissionsRequest(session: GeckoSession, permissions: Array<out String>?, callback: GeckoSession.PermissionDelegate.Callback) =
                events.onAndroidPermissions(tab, permissions?.map { it }?.toTypedArray() ?: emptyArray(), callback)
            override fun onMediaPermissionRequest(session: GeckoSession, uri: String, video: Array<out GeckoSession.PermissionDelegate.MediaSource>?,
                audio: Array<out GeckoSession.PermissionDelegate.MediaSource>?, callback: GeckoSession.PermissionDelegate.MediaCallback) =
                events.onMediaPermission(tab, uri, video?.map { it }?.toTypedArray(), audio?.map { it }?.toTypedArray(), callback)
        }
        return s
    }

    /** A content process died: drop the session; the tab reloads from saved state when next shown. */
    private fun recover(tab: Tab, session: GeckoSession, why: String) {
        Log.w(TAG, "tab ${tab.id.take(8)} $why; will restore")
        if (sessions[tab.id] === session) { sessions.remove(tab.id); tab.live = false }
        session.close()
        if (visibleId == tab.id) events.onSessionLost(tab)
    }

    companion object { const val PRIVATE_CONTEXT = "psi-private" }
}
