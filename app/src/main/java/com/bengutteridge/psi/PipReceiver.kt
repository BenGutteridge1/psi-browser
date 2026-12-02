package com.bengutteridge.psi

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Buttons in the floating video window: back 10 s, play/pause, forward 10 s. */
class PipReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val b = PsiApp.instance.browser
        val tab = b.pipTabId?.let { b.store.find(it) }
        android.util.Log.i(TAG, "pip action ${intent.action} tab=${tab?.id?.take(8)}")
        if (tab == null) return
        when (intent.action) {
            ACTION_BACK -> b.videos.cmd(tab, "seekBy") { put("s", -10) }
            ACTION_TOGGLE -> b.videos.cmd(tab, "toggle")
            ACTION_FWD -> b.videos.cmd(tab, "seekBy") { put("s", 10) }
        }
    }

    companion object {
        const val ACTION_BACK = "com.bengutteridge.psi.pip.BACK"
        const val ACTION_TOGGLE = "com.bengutteridge.psi.pip.TOGGLE"
        const val ACTION_FWD = "com.bengutteridge.psi.pip.FWD"
    }
}
