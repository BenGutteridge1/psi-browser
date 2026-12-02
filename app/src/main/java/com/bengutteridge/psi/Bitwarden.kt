package com.bengutteridge.psi

import android.app.Activity
import android.util.Log
import android.view.ViewGroup
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoView
import org.mozilla.geckoview.WebExtension
import org.mozilla.geckoview.WebExtensionController

/**
 * Bitwarden's own Firefox extension running inside Psi. Its popup opens as a bottom sheet.
 * Installs go through Psi's extension prompt like any other extension.
 */
class Bitwarden(private val runtime: GeckoRuntime) {
    var extension: WebExtension? = null
        private set
    private var action: WebExtension.Action? = null
    var host: Activity? = null
    private var sheet: BottomSheetDialog? = null
    private var popupSession: GeckoSession? = null

    init {
        // Installs (Bitwarden included) are approved through Psi's extension prompt (engine/Extensions).
        runtime.webExtensionController.list().accept({ list ->
            list?.firstOrNull { it.id == BITWARDEN_ID }?.let { attach(it) }
        }, { Log.e(TAG, "list failed", it) })
    }

    fun install() {
        if (extension != null) { Log.i(TAG, "bitwarden already installed"); return }
        runtime.webExtensionController.install(XPI_URL).accept({ ext ->
            Log.i(TAG, "bitwarden installed ${ext?.id} ${ext?.metaData?.version}")
            ext?.let { attach(it) }
        }, { e -> Log.e(TAG, "bitwarden install failed", e) })
    }

    fun adopt(ext: WebExtension) { if (extension == null) attach(ext) }

    private fun attach(ext: WebExtension) {
        extension = ext
        ext.tabDelegate = PsiApp.instance.browser.extensionTabs
        ext.setActionDelegate(object : WebExtension.ActionDelegate {
            override fun onBrowserAction(extension: WebExtension, session: GeckoSession?, action: WebExtension.Action) {
                if (session == null) this@Bitwarden.action = action
                Log.i(TAG, "bitwarden action ${action.title}")
            }

            override fun onTogglePopup(extension: WebExtension, action: WebExtension.Action) = openPopup()
            override fun onOpenPopup(extension: WebExtension, action: WebExtension.Action) = openPopup()
        })
        Log.i(TAG, "bitwarden attached ${ext.metaData.version}")
    }

    fun closePopup() { sheet?.dismiss() }

    /** Called from the key button. */
    fun click() {
        val a = action
        if (a == null) { Log.w(TAG, "no bitwarden action yet"); install(); return }
        Log.i(TAG, "bitwarden click (action ${a.title})")
        a.click()
    }

    private fun openPopup(): GeckoResult<GeckoSession> {
        Log.i(TAG, "bitwarden popup requested, host=${host != null}")
        return GeckoResult.fromValue(sheetSession(open = true))
    }

    /** Bitwarden opening one of its own pages as a window (unlock, new login from the in-page menu): shown in the sheet. */
    fun popout(): GeckoSession? = sheetSession(open = false)

    /** A session shown in the Bitwarden sheet. Popups come opened; a session for a new window is opened by Gecko. */
    private fun sheetSession(open: Boolean): GeckoSession? {
        val activity = host ?: return null
        sheet?.dismiss()
        val session = GeckoSession().also { it.promptDelegate = PsiApp.instance.browser.prompts }
        if (open) session.open(runtime)
        session.setActive(true); session.setFocused(true)
        popupSession = session
        val view = GeckoView(activity).apply {
            setSession(session)
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                (activity.resources.displayMetrics.heightPixels * 0.72).toInt())
        }
        sheet = BottomSheetDialog(activity).apply {
            setContentView(view)
            window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            behavior.state = BottomSheetBehavior.STATE_EXPANDED
            behavior.isDraggable = false // the popup scrolls inside; close with back or by tapping outside
            setOnDismissListener {
                view.releaseSession(); session.close(); if (popupSession === session) popupSession = null
                // The page is Bitwarden's "current tab" again (it looks it up for matching logins).
                PsiApp.instance.browser.ensureVisibleActive()
            }
            show()
        }
        Log.i(TAG, "bitwarden sheet shown")
        return session
    }

    companion object {
        const val BITWARDEN_ID = "{446900e4-71c2-419f-a6a7-df9c091e268b}"
        const val XPI_URL = "https://addons.mozilla.org/firefox/downloads/latest/bitwarden-password-manager/latest.xpi"
    }
}
