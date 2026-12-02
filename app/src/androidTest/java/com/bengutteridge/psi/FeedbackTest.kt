package com.bengutteridge.psi

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performClick
import androidx.core.view.WindowInsetsCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import com.bengutteridge.psi.ui.Browser
import com.bengutteridge.psi.ui.Overlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Design proportions and behaviour checks (design proportions, keyboard, overview menu, site icons, extensions). */
@RunWith(AndroidJUnit4::class)
class FeedbackTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val b: Browser get() = (rule.activity.application as PsiApp).browser
    private val device get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private fun shell(cmd: String) {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd)
        android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() }
    }

    @Before fun fresh() {
        rule.runOnUiThread { b.overlay = Overlay.NONE; b.closeAll(false); b.undo = null; b.openNew(false) }
        rule.waitForIdle()
    }

    private fun open(page: String) {
        rule.runOnUiThread { b.navigate("http://localhost:8765/$page", false) }
        // Compose's test clock only moves during Compose waits, so wait through it (and for the page itself).
        rule.waitUntil(20000) { rule.waitForIdle(); b.current?.url?.endsWith(page) == true && b.current?.live == true && b.current?.progress == 1f }
        repeat(8) { rule.waitForIdle(); Thread.sleep(100) }
    }

    /** The bar is the design's size relative to the screen, whatever Android's display size is. */
    @Test fun barHasTheDesignsProportions() {
        open("article.html")
        val bar = rule.onNodeWithTag("bar").fetchSemanticsNode().boundsInRoot
        val width = rule.activity.window.decorView.width.toFloat()
        val short = minOf(width, rule.activity.window.decorView.height.toFloat())
        assertEquals("bar height = 42 / 286 of the screen", 42f / 286f * short, bar.height, short * 0.006f)
        assertEquals("side margin = 24 / 286 of the screen", 24f / 286f * short, bar.left, short * 0.006f)
    }

    @Test fun keyboardGoesAwayAfterSearching() {
        open("article.html")
        rule.onNodeWithTag("address").performClick()
        rule.waitUntil(5000) { imeVisible() }
        rule.runOnUiThread { b.navigate("localhost:8765/german.html", false) }
        rule.waitUntil(5000) { !imeVisible() }
    }

    private fun imeVisible(): Boolean {
        var v = false
        rule.runOnUiThread { v = rule.activity.window.decorView.rootWindowInsets?.let { WindowInsetsCompat.toWindowInsetsCompat(it).isVisible(WindowInsetsCompat.Type.ime()) } == true }
        rule.waitForIdle()
        return v
    }

    @Test fun overviewMenuKeepsTheOverviewOpen() {
        open("article.html")
        rule.runOnUiThread { b.overlay = Overlay.TABS }
        rule.waitForIdle()
        val before = b.store.normal.size
        rule.onNodeWithTag("tabsOverview").assertExists()
        rule.runOnUiThread { b.actionsFrom = Overlay.TABS; b.overlay = Overlay.TAB_ACTIONS }
        rule.waitForIdle()
        rule.onAllNodesWithText("New tab").fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) }
        rule.runOnUiThread { com.bengutteridge.psi.ui.tabActions(b).first { it.first == "New tab" }.let { b.overlay = Overlay.TABS; it.second() } }
        rule.waitForIdle()
        assertEquals(Overlay.TABS, b.overlay)
        assertEquals(before + 1, b.store.normal.size)
        // Dismissing the menu also returns to the overview.
        rule.runOnUiThread { b.actionsFrom = Overlay.TABS; b.overlay = Overlay.TAB_ACTIONS; b.closeOverlay() }
        assertEquals(Overlay.TABS, b.overlay)
    }

    @Test fun pagesWithoutAnIconGetTheGlobeAndCardsAreTheDesignsHeight() {
        open("article.html")
        rule.waitUntil(10000) { b.icons.has(b.current!!.host, false) }
        rule.runOnUiThread { b.overlay = Overlay.TABS }
        rule.waitForIdle()
        val card = rule.onAllNodesWithTag("tabCard").fetchSemanticsNodes().first().boundsInRoot
        val short = minOf(rule.activity.window.decorView.width, rule.activity.window.decorView.height).toFloat()
        assertEquals("card height = 150 / 286 of the screen", 150f / 286f * short, card.height, short * 0.006f)
    }

    @Test fun extensionPromptListsAbilitiesAndCancelInstallsNothing() {
        val ext = (b.app as PsiApp).extensions
        var answered: Boolean? = null
        rule.runOnUiThread {
            ext.asking.value = com.bengutteridge.psi.engine.ExtensionAsk("Test Extension",
                com.bengutteridge.psi.engine.Extensions.abilities(arrayOf("tabs", "storage"), arrayOf("<all_urls>"))) { answered = it; ext.asking.value = null }
        }
        rule.onNodeWithTag("extensionPrompt").assertExists()
        rule.onAllNodesWithText("Read and change everything on every site you visit").fetchSemanticsNodes().let { assertTrue(it.isNotEmpty()) }
        rule.onNodeWithTag("extCancel").performClick()
        rule.waitForIdle()
        assertEquals(false, answered)
        assertFalse(rule.onAllNodesWithTag("extensionPrompt").fetchSemanticsNodes().isNotEmpty())
    }

    /** One continuous touch: down, hold, move in steps, up (what a finger does; shell input can't). */
    private fun holdAndDrag(x0: Float, y0: Float, x1: Float, y1: Float, holdMs: Long = 700) {
        val ui = InstrumentationRegistry.getInstrumentation().uiAutomation
        val down = android.os.SystemClock.uptimeMillis()
        fun ev(action: Int, x: Float, y: Float, t: Long) = android.view.MotionEvent.obtain(down, t, action, x, y, 0).also {
            it.source = android.view.InputDevice.SOURCE_TOUCHSCREEN; ui.injectInputEvent(it, true); it.recycle() }
        ev(android.view.MotionEvent.ACTION_DOWN, x0, y0, down)
        Thread.sleep(holdMs)
        for (i in 1..20) { val f = i / 20f; ev(android.view.MotionEvent.ACTION_MOVE, x0 + (x1 - x0) * f, y0 + (y1 - y0) * f, android.os.SystemClock.uptimeMillis()); Thread.sleep(25) }
        Thread.sleep(200)
        ev(android.view.MotionEvent.ACTION_UP, x1, y1, android.os.SystemClock.uptimeMillis())
    }

    @Test fun holdingACardAndDraggingReordersTabs() {
        rule.runOnUiThread {
            b.closeAll(false)
            repeat(4) { i -> b.store.newTab(false, "https://example.org/r$i").also { it.title = "Reorder $i"; it.stateLoaded = true } }
            b.overlay = Overlay.TABS
        }
        rule.waitForIdle(); Thread.sleep(600)
        val ids = b.store.normal.map { it.id }
        val cards = rule.onAllNodesWithTag("tabCard").fetchSemanticsNodes().map { it.boundsInWindow }
        val loc = IntArray(2); rule.runOnUiThread { rule.activity.window.decorView.getLocationOnScreen(loc) }
        val a = cards[0]; val d = cards[3]
        holdAndDrag(loc[0] + a.center.x, loc[1] + a.center.y, loc[0] + d.center.x, loc[1] + d.center.y)
        rule.waitForIdle(); Thread.sleep(400)
        assertEquals("no tab closed", 4, b.store.normal.size)
        assertEquals("the first tab moved to the last place", ids[0], b.store.normal[3].id)
        assertEquals(Overlay.TABS, b.overlay)
    }

    private fun pullFrom(y0: Float, y1: Float): Boolean {
        var fired = false
        val watcher = Thread { val end = System.currentTimeMillis() + 3000; while (System.currentTimeMillis() < end) { if (b.pull < 0f) fired = true; Thread.sleep(20) } }
        watcher.start()
        // Shell input: UiAutomator's gestures never reach GeckoView (found in stage 2).
        val w = rule.activity.window.decorView.width / 2
        shell("input swipe $w ${y0.toInt()} $w ${y1.toInt()} 600")
        watcher.join()
        return fired
    }

    @Test fun pullingDownAtTheTopReloadsButNotWhenScrolled() {
        open("long.html")
        val h = rule.activity.window.decorView.height
        // The emulator sometimes drops the first touch after a page loads: allow a couple of tries.
        assertTrue("pull at the top reloads", (0 until 3).any { pullFrom(h * 0.3f, h * 0.65f) })
        rule.waitUntil(8000) { b.pull == 0f && b.current?.progress == 1f }
        // Scroll well down the page first (two upward drags), then the same pull only scrolls back.
        val w = rule.activity.window.decorView.width / 2f
        repeat(2) { shell("input swipe ${w.toInt()} ${(h * 0.7f).toInt()} ${w.toInt()} ${(h * 0.2f).toInt()} 150"); Thread.sleep(600) }
        assertFalse("pull on a scrolled page only scrolls", pullFrom(h * 0.3f, h * 0.45f))
    }

    @Test fun chaptersAndThePagesQualitiesReachPsi() {
        open("chapters.html")
        rule.waitUntil(20000) { rule.waitForIdle(); b.video()?.let { it.chapters.size == 3 && it.qualities.size == 2 && it.d > 0 } == true }
        val v = b.video()!!
        assertEquals("The meadow", v.chapters[1].second)
        assertEquals(60.0, v.chapters[1].first, 0.01)
        assertEquals(listOf("720p", "360p"), v.qualities.map { it.first })
        // Switch size at one minute in: the place is kept.
        rule.runOnUiThread { b.videoCmd("seekTo") { put("t", 61.0) } }
        rule.waitUntil(15000) { rule.waitForIdle(); (b.video()?.t ?: 0.0) > 60.5 }
        rule.runOnUiThread { b.videoCmd("quality") { put("i", 1) } }
        rule.waitUntil(20000) { rule.waitForIdle(); b.video()?.qualities?.getOrNull(1)?.second == true }
        rule.waitUntil(10000) { rule.waitForIdle(); (b.video()?.t ?: 0.0) in 60.0..63.0 }
        // Subtitles and chapters are kept apart: only the subtitle track is offered as captions.
        assertEquals(listOf("English"), b.video()!!.tracks.map { it.first })
    }

    @Test fun scannedAddressesOpenAndOtherTextGoesToTheAddressField() {
        open("article.html")
        rule.runOnUiThread { b.onScanned("http://localhost:8765/german.html") }
        rule.waitUntil(10000) { rule.waitForIdle(); b.current?.url?.endsWith("german.html") == true }
        rule.runOnUiThread { b.onScanned("WIFI:S:home;T:WPA;P:secret;;") }
        rule.waitForIdle()
        assertEquals(Overlay.ADDRESS, b.overlay)
        rule.runOnUiThread { b.overlay = Overlay.NONE }
    }
}
