package com.bengutteridge.psi

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.bengutteridge.psi.ui.Browser
import com.bengutteridge.psi.ui.Overlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.mozilla.geckoview.GeckoSession

/** Stage 5 helpers on pages from testpages/ (port 8765, adb reverse). Taps go through the system. */
@RunWith(AndroidJUnit4::class)
class HelpersTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()
    private val b: Browser get() = (rule.activity.application as PsiApp).browser
    /** Runs a shell command and waits for it to finish (closing the pipe early can cut a long press short). */
    private fun shell(cmd: String) {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd)
        android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() }
    }

    @Before fun fresh() {
        shell("svc power stayon true")
        rule.runOnUiThread { b.overlay = Overlay.NONE; b.closeAll(false); b.undo = null; b.openNew(false) }
    }

    private fun open(page: String) {
        rule.runOnUiThread { b.navigate("http://localhost:8765/$page", false) }
        rule.waitUntil(20000) { b.current?.url?.endsWith(page) == true && b.current?.progress == 1f }
        Thread.sleep(1200)
    }

    /** Taps (or holds) a screen point on the fs35 emulator (1080×2400), as measured on these test pages. */
    private fun tapScreen(x: Int, y: Int, holdMs: Int = 0) {
        val d = androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        if (holdMs > 0) d.swipe(x, y, x, y, holdMs / 5) else d.click(x, y)
    }

    /** Taps until [done]: on the emulator the first tap after a page loads is sometimes lost. */
    private fun tapUntil(x: Int, y: Int, holdMs: Int = 0, done: () -> Boolean) {
        repeat(4) { tapScreen(x, y, holdMs); repeat(15) { rule.waitForIdle(); if (done()) return; Thread.sleep(200) } }
        assertTrue("the page never reacted to the tap", done())
    }

    private fun waitFor(ms: Long = 15000, what: () -> Boolean) = rule.waitUntil(ms) { rule.waitForIdle(); what() }

    @Test fun readerViewOpensAndGoesBack() {
        open("article.html")
        waitFor { b.current?.readerable == true }
        rule.onNodeWithTag("readerButton").performClick()
        waitFor { b.current?.reader == true && b.current?.title == "The keeper's log" }
        assertTrue("the address stays the article's", b.current!!.url!!.endsWith("article.html"))
        rule.onNodeWithTag("readerButton").performClick()
        waitFor { b.current?.reader == false }
    }

    @Test fun selectionBarOffersTranslateForForeignTextOnly() {
        open("german.html")
        tapUntil(300, 500, holdMs = 900) { b.selection != null } // the heading's last word
        rule.onNodeWithTag("sel_Translate").assertExists()
        assertEquals("Android's other text actions aren't offered", 0, rule.onAllNodesWithText("Read aloud").fetchSemanticsNodes().size)
        rule.onNodeWithTag("sel_All").performClick()
        waitFor { b.selectionForeign == "German" }
    }

    @Test fun downloadsSaveToDownloadsAndAreListed() {
        shell("rm -f /sdcard/Download/sample*.zip")
        open("downloads.html")
        val before = b.downloads.list.size
        // Opening the file's address hands it to Psi's downloads, as tapping its link does.
        rule.runOnUiThread { b.session()!!.loadUri("http://localhost:8765/sample.zip") }
        waitFor(30000) { b.downloads.list.size > before && b.downloads.list.first().status == "done" }
        val d = b.downloads.list.first()
        assertEquals("sample.zip", d.name)
        assertEquals(3_000_000L, d.done)
        rule.runOnUiThread { b.overlay = Overlay.DOWNLOADS }
        rule.onNodeWithTag("download_sample.zip").assertExists()
        shell("rm -f /sdcard/Download/sample*.zip")
    }

    @Test fun blockedPermissionIsRememberedAndCanBeReset() {
        resetLocalPermissions()
        open("perms.html")
        tapUntil(540, 312) { b.asks.isNotEmpty() } // Location
        rule.onNodeWithTag("permBlock").performClick()
        waitFor { b.current?.title?.contains("geo=err") == true }
        rule.runOnUiThread { b.reload() }
        Thread.sleep(2500)
        tapScreen(540, 312)
        Thread.sleep(2000)
        assertTrue("a blocked site isn't asked again", b.asks.isEmpty())
        rule.runOnUiThread { b.overlay = Overlay.SHIELD }
        waitFor { rule.onAllNodesWithText("Blocked").fetchSemanticsNodes().isNotEmpty() }
        resetLocalPermissions()
    }

    @Test fun shieldOpensFromTheAddressPill() {
        open("article.html")
        rule.onNodeWithTag("shieldButton").performClick()
        rule.onNodeWithTag("shieldSheet").assertExists()
        rule.onNodeWithTag("shieldRoute").assertExists()
        waitFor { rule.onAllNodesWithText("Local addresses never go out to the internet").fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun searchSuggestionsAreOffUntilTurnedOn() {
        val prefs = rule.activity.getSharedPreferences("psi_settings", 0)
        if (!prefs.contains("searchSuggestions")) assertEquals(false, b.settings.searchSuggestions)
    }

    private fun resetLocalPermissions() {
        val done = java.util.concurrent.CountDownLatch(1)
        rule.runOnUiThread {
            b.app.runtime.storageController.allPermissions.accept({ l ->
                l.orEmpty().filter { it.uri.contains("localhost:8765") }
                    .forEach { b.app.runtime.storageController.setPermission(it, GeckoSession.PermissionDelegate.ContentPermission.VALUE_PROMPT) }
                done.countDown()
            }, { done.countDown() })
        }
        done.await(5, java.util.concurrent.TimeUnit.SECONDS)
        Thread.sleep(300)
    }
}
