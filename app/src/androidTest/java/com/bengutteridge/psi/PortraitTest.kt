package com.bengutteridge.psi

import android.content.pm.ActivityInfo
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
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

/** A real portrait video (1080 × 1920, Wikimedia Commons) in fullscreen and picture in picture. */
@RunWith(AndroidJUnit4::class)
class PortraitTest {
    @get:Rule(order = 0) val notifications: GrantPermissionRule = GrantPermissionRule.grant(android.Manifest.permission.POST_NOTIFICATIONS)
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()
    private val b: Browser get() = (rule.activity.application as PsiApp).browser
    private val device get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private fun shell(cmd: String) {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd)
        android.os.ParcelFileDescriptor.AutoCloseInputStream(pfd).use { it.readBytes() }
    }
    private fun v(): VideoState? = b.video()

    @Before fun open() {
        rule.runOnUiThread {
            b.overlay = Overlay.NONE; b.settings.floatOnLeave = true
            b.closeAll(false); b.closeAll(true); b.undo = null; b.openNew(false)
            b.navigate("http://localhost:8765/portrait.html", false)
        }
        rule.waitUntil(30000) { rule.waitForIdle(); v()?.let { it.width > 0 && it.d > 0 && it.rect.size == 4 && it.rect[3] > it.rect[2] } == true }
        repeat(6) { rule.waitForIdle(); Thread.sleep(100) }
    }

    /** Taps a point given as fractions of the video's box (shell input reaches GeckoView; retried). */
    private fun tapVideoUntil(fx: Float, fy: Float, done: () -> Boolean) {
        repeat(4) {
            val s = v()!!
            val loc = IntArray(2); rule.runOnUiThread { rule.activity.geckoView!!.getLocationOnScreen(loc) }
            shell("input tap ${(loc[0] + (s.rect[0] + s.rect[2] * fx) * s.dpr).toInt()} ${(loc[1] + (s.rect[1] + s.rect[3] * fy) * s.dpr).toInt()}")
            repeat(15) { rule.waitForIdle(); if (done()) return; Thread.sleep(200) }
        }
        assertTrue(done())
    }

    @Test fun portraitVideoStaysUprightInFullscreenAndFloatsTall() {
        val s = v()!!
        assertFalse("the clip is portrait", s.landscape)
        assertEquals(1080, s.width); assertEquals(1920, s.height)
        tapVideoUntil(0.5f, 0.4f) { v()?.playing == true }
        rule.runOnUiThread { b.videoCmd("show") }
        Thread.sleep(400)
        tapVideoUntil(0.92f, 0.95f) { v()?.fullscreen == true && b.fullscreen } // fullscreen button, bottom right
        rule.onNodeWithTag("fullscreenVideo").assertExists()
        assertEquals("portrait videos stay upright", ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT, rule.activity.requestedOrientation)
        rule.runOnUiThread { b.videoCmd("exitFullscreen") }
        rule.waitUntil(6000) { rule.waitForIdle(); v()?.fullscreen == false }
        // Going Home floats it in a tall window, still playing.
        device.pressHome()
        rule.waitUntil(8000) { rule.activity.isInPictureInPictureMode }
        Thread.sleep(1500)
        val w = rule.activity.window.decorView
        assertTrue("the floating window is taller than wide (${w.width}×${w.height})", w.height > w.width)
        assertTrue("still playing while floating", v()!!.playing)
    }
}
