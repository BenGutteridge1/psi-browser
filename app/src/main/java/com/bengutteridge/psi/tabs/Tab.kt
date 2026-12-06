package com.bengutteridge.psi.tabs

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** One tab. Observable fields drive the UI; [state] is GeckoView's saved session (history, scroll, forms). */
class Tab(
    val id: String,
    val private: Boolean,
    url: String? = null,
    title: String? = null,
    lastActive: Long = System.currentTimeMillis(),
    desktop: Boolean = false,
) {
    var url by mutableStateOf(url)
    var title by mutableStateOf(title)
    var lastActive by mutableLongStateOf(lastActive)
    var desktop by mutableStateOf(desktop)
    var canGoBack by mutableStateOf(false)
    var canGoForward by mutableStateOf(false)
    var progress by mutableFloatStateOf(1f)
    var secure by mutableStateOf(true)
    var trackersBlocked by mutableIntStateOf(0)
    /** This page's blocked trackers by kind ("analytics" → 9). */
    val trackerKinds = androidx.compose.runtime.mutableStateMapOf<String, Int>()
    /** Gecko's permission entries for the page shown (tracking protection exception included). */
    var pagePerms by mutableStateOf<List<org.mozilla.geckoview.GeckoSession.PermissionDelegate.ContentPermission>>(emptyList())
    var playing by mutableStateOf(false)
    /** The engine's media session for this tab's page, while it has one (used to stop sound when it closes). */
    @Transient var media: org.mozilla.geckoview.MediaSession? = null
    var live by mutableStateOf(false)
    var thumbVersion by mutableIntStateOf(0)
    /** The page has an article reader view can show. */
    var readerable by mutableStateOf(false)
    /** Reader view is showing; [url] stays the article's own address. */
    var reader by mutableStateOf(false)
    /** The page's language as Firefox's translation engine detected it, and whether it's translated now. */
    var pageLang by mutableStateOf<String?>(null)
    var translated by mutableStateOf(false)

    /** Saved GeckoView SessionState JSON, loaded lazily from disk. */
    @Volatile var state: String? = null
    var stateLoaded = false
    /** Opened by another app's link: back on the first page closes the tab and returns there. */
    var openedByApp = false

    val isNewTab get() = url == null

    val host: String
        get() = url?.let { hostOf(it) } ?: ""

    val displayTitle: String
        get() = title?.takeIf { it.isNotBlank() } ?: host.ifEmpty { "New tab" }

    companion object {
        fun hostOf(url: String): String {
            val afterScheme = url.substringAfter("://", url)
            return afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
                .substringAfter('@').removePrefix("www.")
        }
    }
}
