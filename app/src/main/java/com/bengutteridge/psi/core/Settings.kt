package com.bengutteridge.psi.core

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class AppTheme { DARK, LIGHT, SYSTEM }
enum class BarSize { COMPACT, REGULAR, LARGE }

/** User settings, observable from Compose. Saved to SharedPreferences on every change. */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("psi_settings", Context.MODE_PRIVATE)

    var preset by pref("preset", 2)                     // Phi classic preset index (Mist)
    var theme by enumPref("theme", AppTheme.DARK)
    var barSize by enumPref("barSize", BarSize.COMPACT)
    var shrinkOnScroll by pref("shrinkOnScroll", true)
    var swipeBarTabs by pref("swipeBarTabs", true)
    var menuLabels by pref("menuLabels", true)
    var dockedBar by pref("dockedBar", true)
    var openInApps by pref("openInApps", "ask")              // "ask", "always" or "never": web links an app owns

    // New tab page
    var ntGreeting by pref("ntGreeting", true)
    var ntDate by pref("ntDate", true)
    var ntFavorites by pref("ntFavorites", true)
    var ntFavoriteRows by pref("ntFavoriteRows", 2)
    var ntStats by pref("ntStats", true)
    var ntThemeBackground by pref("ntThemeBackground", true)
    var ntKeyboard by pref("ntKeyboard", false)
    var keyboardOnOpen by pref("keyboardOnOpen", false)        // opening Psi from its icon: straight to typing

    // Private tabs
    var privateRoute by pref("privateRoute", "tor")              // "tor" or "dns"
    var privateLockMinutes by pref("privateLockMinutes", 5)      // 0 = every time, -1 = never
    var clearPrivateOnClose by pref("clearPrivateOnClose", false)
    var privateRememberSignIns by pref("privateRememberSignIns", true)   // off: private cookies/site data go at each lock
    var privateScreenshots by pref("privateScreenshots", false)
    var privateDirectSites: Set<String>
        get() = prefs.getStringSet("privateDirectSites", emptySet())!!.toSet().also { directVersion }
        set(v) { prefs.edit().putStringSet("privateDirectSites", v).apply(); directVersion++ }
    private var directVersion by pref("directVersion", 0)

    // Video
    var keepPlayingScreenOff by pref("keepPlayingScreenOff", true)
    var floatOnLeave by pref("floatOnLeave", true)
    var rotateFullscreen by pref("rotateFullscreen", true)    // turn a playing video sideways: fullscreen
    var fullscreenHintShown by pref("fullscreenHintShown", false)

    // Translate
    var translateTarget by pref("translateTarget", Translate.defaultTarget())   // a DeepL target code, e.g. "EN-GB"
    var deeplKeySealed by pref("deeplKey", "")                                  // sealed by the phone's keystore
    var translateChip by pref("translateChip", true)

    // Search and privacy
    var searchSuggestions by pref("searchSuggestions", false)                   // off: typing never leaves the phone

    // Phi+ tab bridge: off until you turn it on. Nothing listens or searches for a Mac while it is off.
    var bridgeEnabled by pref("bridgeEnabled", false)
    var strictTracking by pref("strictTracking", true)
    var cookieBanners by pref("cookieBanners", "reject")   // "reject" (essential only), "accept" or "off"

    var searchEngine by pref("searchEngine", 0)
    var trackersBlocked by pref("trackersBlocked", 0L)

    private fun pref(key: String, default: String) = Delegate(key, default,
        { prefs.getString(key, default) ?: default }, { prefs.edit().putString(key, it).apply() })
    private fun pref(key: String, default: Boolean) = Delegate(key, default,
        { prefs.getBoolean(key, default) }, { prefs.edit().putBoolean(key, it).apply() })
    private fun pref(key: String, default: Int) = Delegate(key, default,
        { prefs.getInt(key, default) }, { prefs.edit().putInt(key, it).apply() })
    private fun pref(key: String, default: Long) = Delegate(key, default,
        { prefs.getLong(key, default) }, { prefs.edit().putLong(key, it).apply() })
    private inline fun <reified E : Enum<E>> enumPref(key: String, default: E) = Delegate(key, default,
        { prefs.getString(key, null)?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: default },
        { prefs.edit().putString(key, it.name).apply() })

    class Delegate<T>(val key: String, default: T, read: () -> T, private val write: (T) -> Unit) {
        private val state = mutableStateOf(read())
        operator fun getValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>): T = state.value
        operator fun setValue(thisRef: Any?, property: kotlin.reflect.KProperty<*>, value: T) {
            if (state.value == value) return
            state.value = value; write(value)
        }
    }

    companion object {
        val searchEngines = listOf(
            "DuckDuckGo" to "https://duckduckgo.com/?q=%s",
            "Startpage" to "https://www.startpage.com/do/search?q=%s",
            "Brave Search" to "https://search.brave.com/search?q=%s",
            "Google" to "https://www.google.com/search?q=%s",
        )
    }
}
