package com.bengutteridge.psi.engine

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.bengutteridge.psi.MainActivity
import com.bengutteridge.psi.R
import com.bengutteridge.psi.tabs.Tab
import org.mozilla.geckoview.WebNotification
import org.mozilla.geckoview.WebNotificationDelegate
import org.mozilla.geckoview.GeckoSession.PermissionDelegate as P

/** What a site is asking for, in words for the prompt. */
enum class Ask(val verb: String, val detail: String) {
    LOCATION("use your location", "The site learns roughly where you are."),
    NOTIFICATIONS("send you notifications", "They appear while Psi is open."),
    CAMERA("use your camera", "Only while this page is open."),
    MICROPHONE("use your microphone", "Only while this page is open."),
    CAMERA_MIC("use your camera and microphone", "Only while this page is open."),
    DRM("play protected video (DRM)", "Uses Google's Widevine on your phone. The site may learn a device identifier."),
    STORAGE("keep its data on your phone", "Psi won't clear it automatically to free space."),
    STORAGE_ACCESS("use its cookies inside other sites", "Usually needed for sign-in buttons embedded in a page."),
    LOCAL_NETWORK("reach devices on your home network", "Like printers, TVs or a router's settings page."),
    LOCAL_DEVICE("talk to apps on this phone", "Through connections to this phone's own address."),
    XR("use virtual reality", "Uses the phone's motion sensors."),
}

/** One prompt waiting for an answer. */
class PermissionAsk(val tab: Tab, val ask: Ask, val host: String, val thirdParty: String?, val answer: (Boolean?) -> Unit)

fun askFor(permission: Int): Ask? = when (permission) {
    P.PERMISSION_GEOLOCATION -> Ask.LOCATION
    P.PERMISSION_DESKTOP_NOTIFICATION -> Ask.NOTIFICATIONS
    P.PERMISSION_PERSISTENT_STORAGE -> Ask.STORAGE
    P.PERMISSION_XR -> Ask.XR
    P.PERMISSION_MEDIA_KEY_SYSTEM_ACCESS -> Ask.DRM
    P.PERMISSION_STORAGE_ACCESS -> Ask.STORAGE_ACCESS
    P.PERMISSION_LOCAL_NETWORK_ACCESS -> Ask.LOCAL_NETWORK
    P.PERMISSION_LOCAL_DEVICE_ACCESS -> Ask.LOCAL_DEVICE
    else -> null
}

/** Sites' notifications (from normal tabs), shown as Android notifications while Psi runs. */
class SiteNotifications(private val context: Context) : WebNotificationDelegate {
    private val nm = context.getSystemService(NotificationManager::class.java)
    private val shown = HashMap<String, WebNotification>()

    init { nm.createNotificationChannel(NotificationChannel(CHANNEL, "Sites", NotificationManager.IMPORTANCE_DEFAULT)) }

    override fun onShowNotification(n: WebNotification) {
        val key = n.tag.ifEmpty { n.hashCode().toString() }
        shown[key] = n
        val open = PendingIntent.getActivity(context, key.hashCode(),
            Intent(context, MainActivity::class.java).putExtra("webNotification", key).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        nm.notify(key.hashCode(), NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_psi_note)
            .setContentTitle(n.title ?: Tab.hostOf(n.origin ?: ""))
            .setContentText(n.text)
            .setSubText(n.origin?.let { Tab.hostOf(it) })
            .setSilent(n.silent)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build())
    }

    override fun onCloseNotification(n: WebNotification) {
        val key = n.tag.ifEmpty { n.hashCode().toString() }
        shown.remove(key); nm.cancel(key.hashCode())
    }

    /** You tapped a site's notification: the site gets the click (it usually focuses its tab). */
    fun clicked(key: String) { shown.remove(key)?.click() }

    companion object { const val CHANNEL = "sites" }
}
