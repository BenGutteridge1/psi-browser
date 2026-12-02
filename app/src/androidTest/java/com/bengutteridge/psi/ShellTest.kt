package com.bengutteridge.psi

import android.view.WindowManager
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.UiDevice
import com.bengutteridge.psi.core.BarSize
import com.bengutteridge.psi.ui.Browser
import com.bengutteridge.psi.ui.Overlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ShellTest {
    @get:Rule(order = 0) val notifications: GrantPermissionRule = GrantPermissionRule.grant(android.Manifest.permission.POST_NOTIFICATIONS)
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()
    private val b: Browser get() = (rule.activity.application as PsiApp).browser
    private val device get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    @Before fun reset() {
        rule.runOnUiThread {
            b.overlay = Overlay.NONE
            b.settings.barSize = BarSize.COMPACT
            b.settings.shrinkOnScroll = true
            b.settings.swipeBarTabs = true
            b.settings.ntGreeting = true
            b.closeAll(true); b.closeAll(false)
            b.undo = null
            b.openNew(false)
        }
        rule.waitForIdle()
    }

    private fun currentIndex() = b.store.normal.indexOfFirst { it.id == b.current?.id }

    @Test fun swipeOnBarSwitchesTabs() {
        rule.runOnUiThread { b.openNew(false); b.openNew(false) }
        rule.waitForIdle()
        assertEquals(2, currentIndex())
        rule.onNodeWithTag("bar").performTouchInput { swipeRight() }
        rule.waitUntil(3000) { currentIndex() == 1 }
        rule.onNodeWithTag("bar").performTouchInput { swipeRight() }
        rule.waitUntil(3000) { currentIndex() == 0 }
        rule.onNodeWithTag("bar").performTouchInput { swipeLeft() }
        rule.waitUntil(3000) { currentIndex() == 1 }
    }

    @Test fun swipeOffBarSettingStopsTabSwitching() {
        rule.runOnUiThread { b.openNew(false); b.settings.swipeBarTabs = false }
        rule.waitForIdle()
        val before = currentIndex()
        rule.onNodeWithTag("bar").performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertEquals(before, currentIndex())
    }

    @Test fun swipeUpOnBarOpensAllTabs() {
        rule.onNodeWithTag("bar").performTouchInput { swipeUp(startY = bottom, endY = top - 300f) }
        rule.onNodeWithTag("tabsOverview").assertExists()
    }

    @Test fun swipeDownOnBarTucksItAway() {
        rule.runOnUiThread { b.navigate("https://example.org/", false) }
        rule.waitUntil(15000) { b.current?.isNewTab == false }
        rule.onNodeWithTag("bar").performTouchInput { swipeDown(startY = top, endY = bottom + 300f) }
        rule.waitUntil(3000) { b.barCollapsed }
        rule.onNodeWithTag("miniPill").performClick()
        rule.waitUntil(3000) { !b.barCollapsed }
    }

    @Test fun swipingACardClosesItAndUndoBringsItBack() {
        rule.runOnUiThread { b.openNew(false); b.openNew(false); b.overlay = Overlay.TABS }
        rule.waitForIdle()
        assertEquals(3, b.store.normal.size)
        rule.onAllNodesWithTag("tabCard")[0].performTouchInput { swipeLeft() }
        rule.waitUntil(3000) { b.store.normal.size == 2 }
        rule.onNodeWithTag("undo").performClick()
        rule.waitUntil(3000) { b.store.normal.size == 3 }
    }

    @Test fun toolbarSizeSettingResizesTheBar() {
        rule.onNodeWithTag("bar").assertHeightIsEqualTo(42.dp)
        rule.onNodeWithTag("menuButton").performClick()
        rule.onNodeWithTag("menu_Settings").performClick()
        rule.onNodeWithTag("barSize_Large").performClick()
        rule.runOnUiThread { b.overlay = Overlay.NONE }
        rule.waitForIdle()
        rule.mainClock.advanceTimeBy(500)
        rule.onNodeWithTag("bar").assertHeightIsEqualTo(56.dp)
    }

    @Test fun privateSpaceBlocksScreenshots() {
        rule.runOnUiThread { b.overlay = Overlay.TABS }
        rule.onNodeWithContentDescription("Private tabs").performClick()
        rule.waitUntil(3000) { b.store.inPrivate }
        rule.waitUntil(3000) { rule.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0 }
        rule.onNodeWithContentDescription("Your tabs").performClick()
        rule.waitUntil(3000) { !b.store.inPrivate && rule.activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE == 0 }
    }

    @Test fun typingAnAddressLoadsIt() {
        rule.onNodeWithTag("address").performClick()
        rule.onNodeWithTag("suggestions").assertExists()
        rule.waitForIdle()
        InstrumentationRegistry.getInstrumentation().sendStringSync("example.org")
        device.pressEnter()
        rule.waitUntil(15000) { b.current?.url?.contains("example.org") == true }
        assertEquals(Overlay.NONE, b.overlay)
    }

    @Test fun scrollingThePageTucksTheBarAway() {
        // Served from testpages/ on the Mac (adb reverse tcp:8765 tcp:8765).
        rule.runOnUiThread { b.navigate("http://localhost:8765/long.html", false) }
        rule.waitUntil(15000) { b.current?.title == "Long page" && b.current?.progress == 1f }
        Thread.sleep(1000)
        val w = device.displayWidth; val h = device.displayHeight
        // System-level input, the same path as a finger (UiAutomator's swipe doesn't reach GeckoView here).
        fun swipe(y1: Int, y2: Int) = InstrumentationRegistry.getInstrumentation().uiAutomation
            .executeShellCommand("input swipe ${w / 2} $y1 ${w / 2} $y2 300").close()
        swipe(h * 2 / 3, h / 4)
        rule.waitUntil(5000) { b.barCollapsed }
        Thread.sleep(800)
        swipe(h / 3, h * 2 / 3)
        rule.waitUntil(5000) { !b.barCollapsed }
    }

    @Test fun newTabPageOptionsHideTheGreeting() {
        rule.onNodeWithTag("newTabPage").performTouchInput { longClick() }
        rule.onNodeWithTag("newTabOptions").assertExists()
        rule.onNodeWithContentDescription("Greeting").performClick()
        rule.runOnUiThread { b.overlay = Overlay.NONE }
        rule.waitForIdle()
        assertFalse(b.settings.ntGreeting)
        rule.onNodeWithText("Good", substring = true).assertDoesNotExist()
    }

    @Test fun backClosesTheOverlayBeforeLeavingThePage() {
        rule.runOnUiThread { b.overlay = Overlay.MENU }
        rule.waitForIdle()
        device.pressBack()
        rule.waitUntil(3000) { b.overlay == Overlay.NONE }
        assertTrue(rule.activity.hasWindowFocus() || !rule.activity.isFinishing)
    }
}
