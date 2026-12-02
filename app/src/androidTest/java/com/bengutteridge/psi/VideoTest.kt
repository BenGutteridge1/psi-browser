package com.bengutteridge.psi

import android.content.pm.ActivityInfo
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import androidx.test.uiautomator.UiDevice
import com.bengutteridge.psi.engine.VideoState
import com.bengutteridge.psi.ui.Browser
import com.bengutteridge.psi.ui.Overlay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The Psi player on real pages served from testpages/ (port 8765, adb reverse).
 * Input goes through the system (`input tap`), the same path as a finger.
 */
@RunWith(AndroidJUnit4::class)
class VideoTest {
    @get:Rule(order = 0) val notifications: GrantPermissionRule = GrantPermissionRule.grant(android.Manifest.permission.POST_NOTIFICATIONS)
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()
    private val b: Browser get() = (rule.activity.application as PsiApp).browser
    private val device get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private fun shell(cmd: String) = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd).close()
    private fun v(): VideoState? = b.video()

    @Before fun open() {
        rule.runOnUiThread {
            b.overlay = Overlay.NONE
            b.settings.floatOnLeave = true
            b.sites.setSitePlayer("localhost:8765", false)
            b.closeAll(false); b.closeAll(true); b.undo = null
            b.openNew(false)
            b.navigate("http://localhost:8765/video.html", false)
        }
        rule.waitUntil(20000) { v()?.let { it.width > 0 && it.d > 0 } == true }
        Thread.sleep(800)
    }

    /** Taps a point given as fractions of the video's box on screen. */
    private fun tapVideo(fx: Float, fy: Float, double: Boolean = false) {
        val s = v()!!
        val loc = IntArray(2); rule.runOnUiThread { rule.activity.geckoView!!.getLocationOnScreen(loc) }
        val x = (loc[0] + (s.rect[0] + s.rect[2] * fx) * s.dpr).toInt()
        val y = (loc[1] + (s.rect[1] + s.rect[3] * fy) * s.dpr).toInt()
        if (double) { device.click(x, y); device.click(x, y) } else shell("input tap $x $y")
    }

    private fun play() {
        tapVideo(0.5f, 0.5f)
        rule.waitUntil(8000) { v()?.playing == true }
    }

    @Test fun tappingPlayStartsTheVideo() = play()

    @Test fun doubleTapOnTheRightSkipsForward() {
        play()
        Thread.sleep(1500)
        val before = v()!!.now()
        tapVideo(0.88f, 0.5f, double = true)
        rule.waitUntil(5000) { v()!!.t > before + 8 }
    }

    @Test fun holdingPlaysAtDoubleSpeed() {
        play()
        val s = v()!!
        val loc = IntArray(2); rule.runOnUiThread { rule.activity.geckoView!!.getLocationOnScreen(loc) }
        val x = (loc[0] + (s.rect[0] + s.rect[2] * 0.5f) * s.dpr).toInt(); val y = (loc[1] + (s.rect[1] + s.rect[3] * 0.12f) * s.dpr).toInt() // above the (larger) centre buttons
        Thread { shell("input swipe $x $y $x ${y + 1} 2500") }.start()
        rule.waitUntil(4000) { v()?.rate == 2.0 }
        rule.waitUntil(6000) { v()?.rate == 1.0 }
    }

    @Test fun fullscreenShowsPsiControlsInLandscape() {
        play()
        rule.runOnUiThread { b.videoCmd("show") }
        Thread.sleep(500)
        tapVideo(0.955f, 0.9f) // fullscreen button, bottom right
        rule.waitUntil(6000) { v()?.fullscreen == true && b.fullscreen }
        rule.onNodeWithTag("fullscreenVideo").assertExists()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, rule.activity.requestedOrientation)
        val w = device.displayWidth; val h = device.displayHeight
        // Swipe down leaves fullscreen. The emulator sometimes drops injected input, so try a few times.
        for (i in 0 until 3) {
            device.swipe(w / 2, h / 4, w / 2, h * 3 / 4, 25)
            if (runCatching { rule.waitUntil(4000) { v()?.fullscreen == false } }.isSuccess) break
        }
        rule.waitUntil(2000) { v()?.fullscreen == false }
        rule.waitUntil(4000) { rule.activity.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }

    @Test fun goingHomeFloatsAPlayingVideo() {
        play()
        device.pressHome()
        rule.waitUntil(6000) { rule.activity.isInPictureInPictureMode }
        Thread.sleep(2000)
        assertTrue("video kept playing in the floating window", v()!!.playing)
    }

    @Test fun floatWhenILeaveOffKeepsItInTheApp() {
        rule.runOnUiThread { b.settings.floatOnLeave = false; b.pipHost?.refreshPip() }
        play()
        device.pressHome()
        Thread.sleep(3000)
        assertFalse(rule.activity.isInPictureInPictureMode)
    }

    @Test fun speedFromVideoSettings() {
        play()
        rule.runOnUiThread { b.overlay = Overlay.VIDEO_SETTINGS }
        rule.waitForIdle()
        android.util.Log.i("PsiTest", "overlay=${b.overlay}")
        rule.onNodeWithTag("videoSettings").assertExists()
        rule.onNodeWithTag("speed_1.5").performClick()
        rule.waitUntil(4000) { v()?.rate == 1.5 }
    }

    @Test fun subtitlesCanBeTurnedOn() {
        rule.waitUntil(5000) { v()?.tracks?.isNotEmpty() == true }
        rule.runOnUiThread { b.videoCmd("captions") }
        rule.waitUntil(4000) { v()?.tracks?.any { it.second } == true }
    }

    @Test fun usingTheSitesPlayerRemovesPsis() {
        val tab = b.current!!
        rule.runOnUiThread { b.onUseSitePlayer(tab); b.videos.forget(tab); b.reload() }
        Thread.sleep(8000)
        assertTrue("no Psi player after choosing the site's", v() == null)
        rule.runOnUiThread { b.setSitePlayer("localhost:8765", false); b.reload() }
        rule.waitUntil(15000) { v() != null }
    }
}
