package com.bengutteridge.psi

import android.Manifest
import android.content.ComponentCallbacks2
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.snapshotFlow
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.bengutteridge.psi.ui.BrowserScreen
import kotlinx.coroutines.launch
import org.mozilla.geckoview.GeckoView
import java.io.FileOutputStream

class MainActivity : androidx.fragment.app.FragmentActivity(), com.bengutteridge.psi.ui.Browser.PipHost, com.bengutteridge.psi.ui.Browser.Host {
    private var docDone: ((android.net.Uri?) -> Unit)? = null
    private val createDoc = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        docDone?.invoke(if (r.resultCode == RESULT_OK) r.data?.data else null); docDone = null
    }
    private var permsDone: ((Boolean) -> Unit)? = null
    private val askPerms = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()) { res ->
        permsDone?.invoke(res.isNotEmpty() && res.values.all { it }); permsDone = null
    }

    override fun createDocument(name: String, mime: String, done: (android.net.Uri?) -> Unit) {
        docDone?.invoke(null)
        docDone = done
        createDoc.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(mime).putExtra(Intent.EXTRA_TITLE, name))
    }

    private var openDone: ((List<android.net.Uri>?) -> Unit)? = null
    private val openDocs = registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        val d = r.data
        val uris = if (r.resultCode != RESULT_OK || d == null) null
            else d.clipData?.let { c -> (0 until c.itemCount).map { c.getItemAt(it).uri } } ?: listOfNotNull(d.data)
        openDone?.invoke(uris); openDone = null
    }

    override fun openDocuments(mimes: Array<String>, multiple: Boolean, done: (List<android.net.Uri>?) -> Unit) {
        openDone?.invoke(null)
        openDone = done
        val i = Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE)
            .setType(if (mimes.size == 1) mimes[0] else "*/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, multiple)
        if (mimes.size > 1) i.putExtra(Intent.EXTRA_MIME_TYPES, mimes)
        openDocs.launch(Intent.createChooser(i, null))
    }

    override fun requestAndroidPermissions(perms: Array<String>, done: (Boolean) -> Unit) {
        if (perms.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }) { done(true); return }
        permsDone?.invoke(false)
        permsDone = done
        askPerms.launch(perms)
    }

    private val app get() = application as PsiApp
    private val b get() = app.browser
    internal var geckoView: GeckoView? = null
    private var lastPipKey: String? = null
    private var pipClosing: com.bengutteridge.psi.tabs.Tab? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        b.activity = this
        b.pipHost = this
        b.host = this
        // A new activity is never floating, even if the last one was destroyed while it was.
        b.pip = isInPictureInPictureMode
        app.bitwarden.host = this
        app.extensions.host = this
        val gecko = com.bengutteridge.psi.ui.PsiGeckoView(this).apply {
            onPull = { b.pull = it }
            onReload = { b.reload() }
            onTap = { if (b.findOpen) { b.closeFind(); b.hideKeyboard() } }
            atTop = { b.pageAtTop() }
        }
        geckoView = gecko
        // The page's fields go to the phone's autofill service (the Bitwarden app, say). GeckoView describes
        // them itself, but Android skips views not marked as important for autofill.
        gecko.importantForAutofill = android.view.View.IMPORTANT_FOR_AUTOFILL_YES
        setContent { com.bengutteridge.psi.ui.DesignScale { BrowserScreen(b, gecko) } }
        b.attach(gecko)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (!b.back()) moveTaskToBack(true) }
        })
        lifecycleScope.launch {
            // Private space: no screenshots, blank card in the app switcher.
            snapshotFlow { b.store.inPrivate && !b.settings.privateScreenshots }.collect { priv ->
                if (priv) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE) else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                if (Build.VERSION.SDK_INT >= 33) setRecentsScreenshotEnabled(!priv)
            }
        }
        lifecycleScope.launch {
            // Ask for notifications the first time something plays: that's when the media controls need them.
            snapshotFlow { b.current?.playing == true }.collect { playing ->
                if (playing && Build.VERSION.SDK_INT >= 33 &&
                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
                }
            }
        }
        lifecycleScope.launch {
            snapshotFlow { b.fillScreen }.collect { on ->
                val autoRotate = android.provider.Settings.System.getInt(contentResolver, android.provider.Settings.System.ACCELEROMETER_ROTATION, 0) == 1
                if (on && autoRotate && turnBack.canDetectOrientation()) turnBack.enable() else turnBack.disable()
            }
        }
        lifecycleScope.launch {
            snapshotFlow { b.fullscreen }.collect { full ->
                val ctl = WindowCompat.getInsetsController(window, window.decorView)
                ctl.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (full) ctl.hide(WindowInsetsCompat.Type.systemBars()) else ctl.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        intent ?: return
        // Opened from its icon: straight to typing, if that's set.
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_LAUNCHER)) openKeyboardIfSet()
        val data = intent.dataString
        if (intent.action == Intent.ACTION_VIEW && data != null && (data.startsWith("http://") || data.startsWith("https://"))) {
            b.openNew(false, data, fromApp = intent.component == null || intent.getBooleanExtra("fromApp", true))
            return
        }
        // Test hooks (adb): --es url … --ez private true | --es cmd bw-install|bw-popup|seed-tabs --ei count N
        intent.getStringExtra("webNotification")?.let { app.siteNotifications.clicked(it) }
        val priv = intent.getBooleanExtra("private", false)
        intent.getStringExtra("url")?.let { b.addressPrivate = priv; b.navigate(it, priv) }
        // Test commands (used while developing on a connected phone). Any app can send a launch request, so
        // release builds ignore them.
        if (BuildConfig.DEBUG) when (intent.getStringExtra("cmd")) {
            "bw-install" -> app.bitwarden.install()
            "bw-popup" -> app.bitwarden.click()
            "seed-tabs" -> seedTabs(intent.getIntExtra("count", 500))
            "show-tabs" -> b.overlay = com.bengutteridge.psi.ui.Overlay.TABS
            "extensions" -> b.overlay = com.bengutteridge.psi.ui.Overlay.EXTENSIONS
            "video" -> b.videoCmd(intent.getStringExtra("do") ?: "toggle")
            "pip" -> enterPip()
            "route" -> b.setPrivateRoute(intent.getStringExtra("mode") ?: "tor")
            "torinfo" -> app.tor.logCircuits()
            "siteperms" -> app.runtime.storageController.getPermissions(b.current?.url ?: "", null, false).accept({ l -> l.orEmpty().forEach { p -> Log.i(TAG, "siteperm ${p.uri} ${p.permission}=${p.value}") }; Log.i(TAG, "siteperms: ${l?.size}") }, { e -> Log.w(TAG, "siteperms failed", e) })
            "perms" -> app.runtime.storageController.allPermissions.accept({ l -> l.orEmpty().forEach { p -> Log.i(TAG, "perm ${p.uri} ${p.permission}=${p.value} ctx=${p.contextId} pm=${p.privateMode}") }; Log.i(TAG, "perms: ${l?.size}") }, { })
            "deepl-key" -> b.translate.key = intent.getStringExtra("key") ?: ""
            "reader" -> b.toggleReader()
            "translate-page" -> b.translatePage()
            "clear-on-close" -> b.settings.clearPrivateOnClose = intent.getBooleanExtra("on", false)
            "stats" -> Log.i(TAG, "stats: ${b.store.normal.size} normal tabs, ${b.pool.liveCount()} live sessions (limit ${b.pool.limit})")
        }
    }

    /** Performance test: adds [n] unloaded tabs with real thumbnail files to decode. */
    private fun seedTabs(n: Int) {
        val bmp = Bitmap.createBitmap(360, 480, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawPaint(Paint().apply { shader = LinearGradient(0f, 0f, 360f, 480f, 0xFF3A6F9A.toInt(), 0xFF101820.toInt(), Shader.TileMode.CLAMP) })
        val tabs = (1..n).map { i ->
            b.store.newTab(false, "https://example.org/page-$i").also { it.title = "Seeded tab $i"; it.stateLoaded = true }
        }
        b.store.runIo {
            tabs.forEach { t -> b.store.thumbFile(t).apply { parentFile?.mkdirs() }.let { f -> FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.WEBP_LOSSY, 70, it) } } }
            runOnUiThread { tabs.forEach { it.thumbVersion++ }; Log.i(TAG, "seeded $n tabs") }
        }
    }

    // ---- picture in picture ----

    /** A playing, audible video in the visible tab, and the user wants it to float when they leave. */
    private fun pipEligible(): Boolean {
        val v = b.video() ?: return false
        return v.playing && !v.muted && v.width > 0 && b.settings.floatOnLeave
    }

    private fun pipParams(auto: Boolean): android.app.PictureInPictureParams {
        val v = b.video()
        // Android allows 1:2.39 to 2.39:1; anything beyond is letterboxed inside the window.
        val ratio = if (v != null && v.width > 0 && v.height > 0) {
            val r = (v.width.toFloat() / v.height).coerceIn(1 / 2.39f, 2.39f)
            android.util.Rational((r * 1000).toInt(), 1000)
        } else android.util.Rational(16, 9)
        val builder = android.app.PictureInPictureParams.Builder().setAspectRatio(ratio).setActions(pipActions(v?.playing == true))
        // Lets Android animate from where the video sits on the page (top-level frames only).
        val gv = geckoView
        if (v != null && v.topFrame && v.rect.size == 4 && gv != null) {
            val loc = IntArray(2); gv.getLocationInWindow(loc)
            val d = v.dpr
            builder.setSourceRectHint(android.graphics.Rect((loc[0] + v.rect[0] * d).toInt(), (loc[1] + v.rect[1] * d).toInt(),
                (loc[0] + (v.rect[0] + v.rect[2]) * d).toInt(), (loc[1] + (v.rect[1] + v.rect[3]) * d).toInt()))
        }
        if (Build.VERSION.SDK_INT >= 31) builder.setAutoEnterEnabled(auto).setSeamlessResizeEnabled(false)
        return builder.build()
    }

    private fun pipActions(playing: Boolean): List<android.app.RemoteAction> {
        fun action(id: Int, title: String, icon: Int, act: String) = android.app.RemoteAction(
            android.graphics.drawable.Icon.createWithResource(this, icon), title, title,
            android.app.PendingIntent.getBroadcast(this, id, Intent(act).setClass(this, PipReceiver::class.java),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT))
        return listOf(
            action(1, "Back 10 seconds", R.drawable.ic_pip_back10, PipReceiver.ACTION_BACK),
            if (playing) action(2, "Pause", R.drawable.ic_pip_pause, PipReceiver.ACTION_TOGGLE)
            else action(2, "Play", R.drawable.ic_pip_play, PipReceiver.ACTION_TOGGLE),
            action(3, "Forward 10 seconds", R.drawable.ic_pip_fwd10, PipReceiver.ACTION_FWD),
        )
    }

    override fun enterPip(): Boolean {
        if (b.video() == null) return false
        b.pipTabId = b.current?.id
        return runCatching { enterPictureInPictureMode(pipParams(auto = pipEligible())) }.getOrDefault(false)
    }

    /** Keeps auto-enter and the window's buttons in step with the video. Only calls Android when something changed. */
    override fun refreshPip() {
        val v = b.video()
        val key = "${pipEligible()}|${v?.playing}|${v?.width}x${v?.height}|${isInPictureInPictureMode}"
        if (key == lastPipKey) return
        lastPipKey = key
        if (pipEligible()) b.pipTabId = b.current?.id
        runCatching { setPictureInPictureParams(pipParams(auto = pipEligible())) }.onFailure { Log.w(TAG, "pip params failed", it) }
    }

    /** Set when the user leaves Psi themselves (Home, recents), so coming back counts as opening Psi. */
    private var userLeft = false

    /** "Open the keyboard when Psi opens": the address field, ready to type (not over locked private tabs or a video). */
    private fun openKeyboardIfSet() {
        if (!b.settings.keyboardOnOpen || (b.store.inPrivate && b.lock.locked) || b.fullscreen || b.pip) return
        b.addressPrivate = b.store.inPrivate
        b.overlay = com.bengutteridge.psi.ui.Overlay.ADDRESS
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        userLeft = true
        // Android 12+ floats the video by itself (auto-enter); older versions need this.
        if (Build.VERSION.SDK_INT < 31 && pipEligible()) enterPip()
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        val tab = b.pipTabId?.let { b.store.find(it) }
        Log.i(TAG, "pip mode $isInPictureInPictureMode state=${lifecycle.currentState} tab=${tab?.id?.take(8)}")
        b.pip = isInPictureInPictureMode
        if (isInPictureInPictureMode) {
            b.closeOverlay()
            tab?.let { b.videos.pipLayout(it, true) }
        } else {
            tab?.let { b.videos.pipLayout(it, false) }
            // Closing the window (rather than expanding it) stops the activity, either just before
            // this call or just after it depending on the Android version. Either way: pause.
            if (lifecycle.currentState == androidx.lifecycle.Lifecycle.State.CREATED) tab?.let { b.videos.cmd(it, "pause") }
            else { pipClosing = tab; window.decorView.postDelayed({ pipClosing = null }, 800) }
        }
        lastPipKey = null
        refreshPip()
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        if (isInPictureInPictureMode) return
        b.onTurned(newConfig.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE)
    }

    /** While in the fullscreen that turning sideways entered, the screen is held sideways, so the turn back
     *  upright is read from the sensor (only when the phone's auto-rotate is on). */
    private val turnBack by lazy {
        object : android.view.OrientationEventListener(this) {
            private var uprightSince = 0L
            override fun onOrientationChanged(deg: Int) {
                if (deg == ORIENTATION_UNKNOWN || !b.fillScreen) { uprightSince = 0L; return }
                val upright = deg <= 25 || deg >= 335
                val now = android.os.SystemClock.uptimeMillis()
                if (!upright) { uprightSince = 0L; return }
                if (uprightSince == 0L) uprightSince = now
                else if (now - uprightSince > 400) { uprightSince = 0L; b.onTurned(false) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        if (userLeft) { userLeft = false; if (!isInPictureInPictureMode) openKeyboardIfSet() }
        b.lock.onAppStarted()
        b.current?.let { b.pool.sessionOf(it) }?.setActive(true)
        b.bridgeFront(true)
    }

    override fun onPause() {
        super.onPause()
        // The app switcher's card is taken around now: hide private pages from it.
        if (b.store.inPrivate && !b.settings.privateScreenshots) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    override fun onResume() {
        super.onResume()
        if (!isInPictureInPictureMode) b.ensureVisibleActive()
        // Back in Psi with the private space on screen and locked: ask straight away.
        if (b.store.inPrivate && b.lock.locked && b.lock.deviceSecure && !isInPictureInPictureMode) b.lock.autoUnlock(this)
        // Expanded from the floating window: back to the tab that was playing.
        pipClosing?.let { t -> pipClosing = null; if (b.current?.id != t.id) b.show(t) }
    }

    override fun onStop() {
        super.onStop()
        b.bridgeFront(false)
        b.lock.onAppStopped()
        pipClosing?.let { t -> pipClosing = null; b.videos.cmd(t, "pause"); Log.i(TAG, "pip closed: paused") }
        // A tab playing media stays active; the core extension also keeps it "visible" while sound plays.
        // Never while floating: some phones (ColorOS) stop the activity in picture in picture, and an
        // inactive page stops drawing and pauses its video.
        if (isInPictureInPictureMode || b.pip) return
        b.current?.let { t -> if (!t.playing && b.video()?.playing != true) b.pool.sessionOf(t)?.setActive(false) }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (b.activity === this) { b.pip = false; b.fullscreen = false }
        if (b.host === this) b.host = null
        // A picker or prompt that can no longer answer counts as cancelled.
        docDone?.invoke(null); docDone = null
        openDone?.invoke(null); openDone = null
        permsDone?.invoke(false); permsDone = null
        // "Close private tabs when Psi closes": closing Psi from the app switcher or with back.
        if (isFinishing && !isChangingConfigurations && b.settings.clearPrivateOnClose) b.burnPrivate(silently = true)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) b.pool.trim(extraTightness = 2)
    }
}
