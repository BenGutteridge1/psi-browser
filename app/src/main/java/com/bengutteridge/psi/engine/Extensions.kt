package com.bengutteridge.psi.engine

import android.app.Activity
import android.util.Log
import android.view.ViewGroup
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import com.bengutteridge.psi.Bitwarden
import com.bengutteridge.psi.TAG
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

/** An extension asking to be installed: Psi shows what it could do and you decide. */
class ExtensionAsk(val name: String, val abilities: List<String>, val answer: (Boolean) -> Unit)

/**
 * Firefox extensions from addons.mozilla.org. Installing always goes through Psi's own prompt, which
 * says in plain words what the extension could do. Psi's built-in parts are never listed.
 */
class Extensions(private val runtime: GeckoRuntime, private val bitwarden: Bitwarden) {
    val list = mutableStateListOf<WebExtension>()
    val asking = mutableStateOf<ExtensionAsk?>(null)
    var host: Activity? = null
    private val actions = HashMap<String, WebExtension.Action>()
    private var sheet: BottomSheetDialog? = null

    init {
        runtime.webExtensionController.promptDelegate = object : WebExtensionController.PromptDelegate {
            override fun onInstallPromptRequest(ext: WebExtension, permissions: Array<String>, origins: Array<String>, data: Array<String>)
                : GeckoResult<WebExtension.PermissionPromptResponse> {
                val r = GeckoResult<WebExtension.PermissionPromptResponse>()
                asking.value = ExtensionAsk(ext.metaData.name ?: ext.id, abilities(permissions, origins)) { ok ->
                    asking.value = null
                    r.complete(WebExtension.PermissionPromptResponse(ok, false, false))
                }
                return r
            }
            override fun onUpdatePrompt(ext: WebExtension, permissions: Array<String>, origins: Array<String>, data: Array<String>): GeckoResult<org.mozilla.geckoview.AllowOrDeny> {
                val r = GeckoResult<org.mozilla.geckoview.AllowOrDeny>()
                asking.value = ExtensionAsk("${ext.metaData.name ?: ext.id} (update)", abilities(permissions, origins)) { ok ->
                    asking.value = null; r.complete(if (ok) org.mozilla.geckoview.AllowOrDeny.ALLOW else org.mozilla.geckoview.AllowOrDeny.DENY)
                }
                return r
            }
        }
        refresh()
    }

    fun refresh() {
        runtime.webExtensionController.list().accept({ l ->
            val mine = l.orEmpty().filter { !it.isBuiltIn }.sortedBy { (it.metaData.name ?: it.id).lowercase() }
            list.clear(); list.addAll(mine)
            mine.forEach { attach(it) }
        }, { Log.e(TAG, "extension list failed", it) })
    }

    /** Installs from an .xpi address (addons.mozilla.org's "Add to Firefox", or any extension link). */
    fun install(url: String, done: (String?) -> Unit = {}) {
        runtime.webExtensionController.install(url).accept({ ext ->
            Log.i(TAG, "installed ${ext?.id}")
            refresh()
            if (ext?.id == Bitwarden.BITWARDEN_ID) bitwarden.adopt(ext)
            done(ext?.metaData?.name)
        }, { e -> Log.w(TAG, "install failed", e); done(null) })
    }

    /**
     * addons.mozilla.org's own "Add to Firefox" can't reach Psi (GeckoView doesn't give sites Firefox's
     * installer, and extensions can't run on AMO), so Psi asks AMO's public API for the add-on's file.
     */
    fun installFromAmo(slug: String, done: (String?) -> Unit) {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        Thread {
            val url = runCatching {
                val c = java.net.URL("https://addons.mozilla.org/api/v5/addons/addon/${java.net.URLEncoder.encode(slug, "UTF-8")}/").openConnection() as java.net.HttpURLConnection
                c.connectTimeout = 10_000; c.readTimeout = 10_000
                org.json.JSONObject(c.inputStream.bufferedReader().readText()).getJSONObject("current_version").getJSONObject("file").getString("url")
            }.getOrNull()
            main.post { if (url != null && url.startsWith("https://addons.mozilla.org/")) install(url, done) else done(null) }
        }.start()
    }

    fun setEnabled(ext: WebExtension, on: Boolean) {
        val c = runtime.webExtensionController
        (if (on) c.enable(ext, WebExtensionController.EnableSource.USER) else c.disable(ext, WebExtensionController.EnableSource.USER))
            .accept({ refresh() }, { Log.w(TAG, "enable/disable failed", it) })
    }

    fun uninstall(ext: WebExtension) = runtime.webExtensionController.uninstall(ext).accept({ refresh() }, { Log.w(TAG, "uninstall failed", it) })

    fun hasPopup(ext: WebExtension) = ext.id == Bitwarden.BITWARDEN_ID || actions.containsKey(ext.id)

    /** The extension's toolbar button: usually opens its popup. */
    fun open(ext: WebExtension) {
        if (ext.id == Bitwarden.BITWARDEN_ID) { bitwarden.click(); return }
        actions[ext.id]?.click()
    }

    private fun attach(ext: WebExtension) {
        if (ext.id == Bitwarden.BITWARDEN_ID) return // Bitwarden has its own handling and menu item
        ext.tabDelegate = com.bengutteridge.psi.PsiApp.instance.browser.extensionTabs
        ext.setActionDelegate(object : WebExtension.ActionDelegate {
            override fun onBrowserAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
                if (session == null) actions[extension.id] = action
            }
            override fun onPageAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
                if (session == null) actions.putIfAbsent(extension.id, action)
            }
            override fun onTogglePopup(extension: WebExtension, action: WebExtension.Action) = popup()
            override fun onOpenPopup(extension: WebExtension, action: WebExtension.Action) = popup()
        })
    }

    fun closePopup() { sheet?.dismiss() }

    /** Extension popups open in a bottom sheet, as Bitwarden's does. */
    private fun popup(): GeckoResult<GeckoSession> {
        val activity = host ?: return GeckoResult.fromValue(null)
        sheet?.dismiss()
        val session = GeckoSession().also { it.promptDelegate = com.bengutteridge.psi.PsiApp.instance.browser.prompts; it.open(runtime); it.setActive(true); it.setFocused(true) }
        val view = GeckoView(activity).apply {
            setSession(session)
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (activity.resources.displayMetrics.heightPixels * 0.72).toInt())
        }
        sheet = BottomSheetDialog(activity).apply {
            setContentView(view)
            window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            behavior.state = BottomSheetBehavior.STATE_EXPANDED
            behavior.isDraggable = false
            setOnDismissListener { view.releaseSession(); session.close() }
            show()
        }
        return GeckoResult.fromValue(session)
    }

    companion object {
        const val GET_MORE = "https://addons.mozilla.org/android/"

        /** What an extension's permissions let it do, in plain words (the worst first). */
        fun abilities(permissions: Array<String>, origins: Array<String>): List<String> {
            val out = mutableListOf<String>()
            val all = origins.any { it == "<all_urls>" || it.startsWith("*://*/") || it == "http://*/*" || it == "https://*/*" } || "<all_urls>" in permissions
            if (all) out += "Read and change everything on every site you visit"
            else if (origins.isNotEmpty()) out += "Read and change what you see on " + origins.map { it.substringAfter("://").substringBefore('/').removePrefix("*.") }.distinct().take(4).joinToString(", ")
            val words = mapOf(
                "tabs" to "See your open tabs and their addresses", "history" to "See and delete your browsing history",
                "bookmarks" to "See and change your bookmarks", "downloads" to "Download files and see your downloads",
                "cookies" to "Read and change cookies", "webRequest" to "See your network requests", "webRequestBlocking" to "Block or change network requests",
                "nativeMessaging" to "Talk to other apps on the phone", "clipboardRead" to "Read your clipboard", "clipboardWrite" to "Write to your clipboard",
                "geolocation" to "Ask for your location", "notifications" to "Show notifications", "privacy" to "Change privacy settings",
                "proxy" to "Route your traffic through other servers", "management" to "See and manage other extensions",
                "browsingData" to "Clear your browsing data", "webNavigation" to "See where you go as you browse",
                "declarativeNetRequest" to "Block content on pages", "unlimitedStorage" to "Store unlimited data",
            )
            permissions.forEach { p -> words[p]?.let { out += it } }
            return out.distinct()
        }
    }
}
