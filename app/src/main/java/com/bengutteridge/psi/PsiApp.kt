package com.bengutteridge.psi

import androidx.compose.ui.graphics.toArgb
import android.app.Application
import android.util.Log
import org.mozilla.geckoview.ContentBlocking
import org.mozilla.geckoview.GeckoRuntime
import org.mozilla.geckoview.GeckoRuntimeSettings

const val TAG = "Psi"

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PsiApp : Application() {
    lateinit var runtime: GeckoRuntime
        private set
    lateinit var core: CoreExtension
        private set
    lateinit var tor: TorManager
        private set
    lateinit var settings: com.bengutteridge.psi.core.Settings
        private set
    lateinit var tabs: com.bengutteridge.psi.tabs.TabStore
        private set
    lateinit var history: com.bengutteridge.psi.core.History
        private set
    lateinit var bitwarden: Bitwarden
        private set
    lateinit var browser: com.bengutteridge.psi.ui.Browser
        private set
    lateinit var extensions: com.bengutteridge.psi.engine.Extensions
        private set
    lateinit var siteNotifications: com.bengutteridge.psi.engine.SiteNotifications
        private set

    override fun onCreate() {
        super.onCreate()
        // GeckoView allows one runtime per process. Content processes are separate
        // services, so this onCreate also runs for them; only the main process builds a runtime.
        if (!isMainProcess()) return
        instance = this

        val blocking = ContentBlocking.Settings.Builder()
            .antiTracking(ContentBlocking.AntiTracking.STRICT)
            .enhancedTrackingProtectionLevel(ContentBlocking.EtpLevel.STRICT)
            .cookieBehavior(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
            .cookieBehaviorPrivateMode(ContentBlocking.CookieBehavior.ACCEPT_FIRST_PARTY_AND_ISOLATE_OTHERS)
            .build()
        settings = com.bengutteridge.psi.core.Settings(this)
        val runtimeSettings = GeckoRuntimeSettings.Builder()
            .contentBlocking(blocking)
            // Normal tabs: DNS only over HTTPS, never in the clear (ECH keys come with it).
            .trustedRecursiveResolverMode(GeckoRuntimeSettings.TRR_MODE_ONLY)
            .trustedRecursiveResolverUri("https://mozilla.cloudflare-dns.com/dns-query")
            .globalPrivacyControlEnabled(true)
            .consoleOutput(BuildConfigFlags.DEBUG)   // pages' console messages go to the log only in debug builds
            .remoteDebuggingEnabled(BuildConfigFlags.DEBUG)
            .aboutConfigEnabled(BuildConfigFlags.DEBUG)
            .build()
        runtime = GeckoRuntime.create(this, runtimeSettings)
        core = CoreExtension(runtime)
        tor = TorManager(this) { port -> core.setTorPort(port) }
        // Tor starts a few seconds after the engine: starting both at once held up the first pages for 8-10 s
        // (a search made straight after opening Psi). Going to the private space starts it at once.
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ tor.start() }, 5000)
        MediaHub.init(this)
        core.setPrivacy(if (settings.privateRoute == "dns") "dns" else "tor", settings.privateDirectSites)
        core.setUiScale(com.bengutteridge.psi.core.uiScale(settings.barSize))
        core.setCookieMode(settings.cookieBanners)
        if (settings.privateRoute == "bridge") tor.setBridge(true)
        tabs = com.bengutteridge.psi.tabs.TabStore(this).also { it.load() }
        history = com.bengutteridge.psi.core.History(this).also { it.load() }
        bitwarden = Bitwarden(runtime)
        extensions = com.bengutteridge.psi.engine.Extensions(runtime, bitwarden)
        siteNotifications = com.bengutteridge.psi.engine.SiteNotifications(this).also { runtime.webNotificationDelegate = it }
        browser = com.bengutteridge.psi.ui.Browser(this).also { it.start() }
        browser.forgetPrivateSignInsUnlessKept()   // private tabs start locked: same as a lock
        // If Psi was closed without a clean shutdown (swiped away, killed), finish the clearing now.
        if (settings.clearPrivateOnClose && tabs.hasPrivateTabs()) browser.burnPrivate(silently = true)
        Log.i(TAG, "runtime created")
    }

    private fun isMainProcess(): Boolean = getProcessName() == packageName

    companion object {
        lateinit var instance: PsiApp
            private set
    }
}

object BuildConfigFlags {
    /** Debug builds only: remote debugging, about:config, test commands and detailed logs. */
    val DEBUG = BuildConfig.DEBUG

}
