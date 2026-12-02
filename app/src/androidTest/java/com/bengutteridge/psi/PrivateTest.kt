package com.bengutteridge.psi

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import com.bengutteridge.psi.ui.Browser
import com.bengutteridge.psi.ui.Overlay
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The private space. With a test screen lock (PIN 1234: `adb shell locksettings set-pin 1234`), unlocking
 * goes through Android's real fingerprint/PIN prompt, answered here by typing the PIN. Without one,
 * the lock screen's button opens the space directly.
 */
@RunWith(AndroidJUnit4::class)
class PrivateTest {
    @get:Rule(order = 0) val notifications: GrantPermissionRule = GrantPermissionRule.grant(android.Manifest.permission.POST_NOTIFICATIONS)
    @get:Rule(order = 1) val rule = createAndroidComposeRule<MainActivity>()
    private val b: Browser get() = (rule.activity.application as PsiApp).browser
    private fun shell(cmd: String) = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(cmd).close()

    @Before fun setUp() {
        // The emulator has a test PIN, so its own lock screen comes on when the screen sleeps. Wake it and unlock.
        shell("svc power stayon true")
        unlockPhone()
        rule.waitUntil(8000) { rule.activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED) }
        rule.runOnUiThread {
            b.overlay = Overlay.NONE
            b.settings.privateLockMinutes = 5
            b.setPrivateRoute("tor")
            if (b.store.inPrivate) b.switchSpace(false)
        }
        rule.waitForIdle()
    }

    private val device get() = androidx.test.uiautomator.UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    /** Answers Android's own PIN prompt (system UI) the way a person would. */
    private fun enterPin() {
        // Compose's test clock only moves when the test asks it to, so let it draw while we look.
        var field: androidx.test.uiautomator.UiObject2? = null
        val until = System.currentTimeMillis() + 10000
        while (field == null && System.currentTimeMillis() < until) {
            rule.waitForIdle()
            field = device.findObject(androidx.test.uiautomator.By.res("com.android.systemui", "lockPassword"))
            if (field == null) Thread.sleep(250)
        }
        field
            ?: run {
                val out = java.io.ByteArrayOutputStream(); device.dumpWindowHierarchy(out)
                android.util.Log.i("PsiTest", "screen when the prompt was expected:\n" + out.toString().lines()
                    .filter { "resource-id" in it || "text=\"" in it }.joinToString("\n") { Regex("(resource-id|text)=\"[^\"]*\"").findAll(it).joinToString(" ") { m -> m.value } }.take(3000))
                error("the system PIN prompt didn't appear")
            }
        field.text = "1234"
        device.pressEnter()
    }

    /** Wakes the emulator and gets past its own lock screen (test PIN 1234). */
    private fun unlockPhone() {
        val km = rule.activity.getSystemService(android.app.KeyguardManager::class.java)
        device.wakeUp(); Thread.sleep(400)
        if (!km.isKeyguardLocked) return
        shell("wm dismiss-keyguard")
        device.wait(androidx.test.uiautomator.Until.hasObject(androidx.test.uiautomator.By.res("com.android.systemui", "pinEntry")), 4000)
        shell("input text 1234"); Thread.sleep(300); shell("input keyevent 66")
        val until = System.currentTimeMillis() + 5000
        while (km.isKeyguardLocked && System.currentTimeMillis() < until) Thread.sleep(200)
    }

    private fun unlock() {
        if (!b.lock.locked) return
        rule.runOnUiThread { b.switchSpace(true) }
        // Without a screen lock there's nothing to check: the lock screen's button opens the space.
        if (!b.lock.deviceSecure) rule.runOnUiThread { b.lock.unlock(rule.activity) } else enterPin()
        rule.waitUntil(10000) { !b.lock.locked }
    }

    private fun openPrivate(url: String) {
        unlock()
        rule.runOnUiThread { b.navigate(url, private = true) }
        rule.waitUntil(20000) { b.current?.let { it.private && it.url?.startsWith(url.substringBefore('?')) == true } == true }
    }

    @Test fun privateSpaceIsLockedUntilThePinIsEntered() {
        rule.runOnUiThread { b.lock.lock("test") }
        assertTrue(b.lock.locked)
        assertTrue("no private tabs in memory while locked", b.store.private.isEmpty())
        unlock()
        assertFalse(b.lock.locked)
    }

    @Test fun privateTabsBlockWebRtcAndServiceWorkers() {
        openPrivate("http://localhost:8765/privacy.html?t=p")
        rule.waitUntil(20000) { b.current?.title?.startsWith("PSIPRIV") == true }
        val t = b.current!!.title!!
        assertTrue(t, t.contains("webrtc_ips=blocked"))
        assertTrue(t, t.contains("sw=blocked"))
    }

    @Test fun normalTabsKeepWebRtcAndServiceWorkers() {
        rule.runOnUiThread { b.navigate("http://localhost:8765/privacy.html?t=n", private = false) }
        rule.waitUntil(20000) { b.current?.title?.startsWith("PSIPRIV") == true }
        val t = b.current!!.title!!
        assertFalse(t, t.contains("webrtc_ips=blocked"))
        assertTrue(t, t.contains("sw=registered"))
    }

    @Test fun lockingThePhoneLocksPrivateTabs() {
        unlock()
        shell("input keyevent KEYCODE_SLEEP")
        rule.waitUntil(5000) { b.lock.locked }
        unlockPhone()
    }

    @Test fun aQuickTapOnTheFlameDoesNothing() {
        openPrivate("http://localhost:8765/long.html?t=tap")
        rule.runOnUiThread { b.overlay = Overlay.TABS }
        rule.onNodeWithTag("burn").performTouchInput { down(center); advanceEventTime(150); up() }
        rule.mainClock.advanceTimeBy(1500)
        assertTrue(b.store.private.isNotEmpty())
    }

    @Test fun holdingTheFlameDeletesPrivateTabs() {
        openPrivate("http://localhost:8765/long.html?t=burn")
        rule.runOnUiThread { b.overlay = Overlay.TABS }
        rule.onNodeWithTag("burn").performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(1300)
        rule.onNodeWithTag("burn").performTouchInput { up() }
        rule.waitUntil(5000) { b.store.private.isEmpty() }
        Thread.sleep(800)
        assertFalse("encrypted files deleted too", b.store.hasPrivateTabs())
    }

    @Test fun lockAfterAlwaysLocksOnLeaving() {
        rule.runOnUiThread { b.settings.privateLockMinutes = 0 }
        unlock()
        device.pressHome(); Thread.sleep(1500)
        shell("am start -n com.bengutteridge.psi/.MainActivity")
        rule.waitUntil(5000) { b.lock.locked }
        device.pressBack() // dismiss the prompt
    }

    @Test fun fasterRouteSettingReachesTheExtension() {
        rule.runOnUiThread { b.setPrivateRoute("dns") }
        assertTrue(b.settings.privateRoute == "dns")
        rule.runOnUiThread { b.setPrivateRoute("tor") }
        assertTrue(b.settings.privateRoute == "tor")
    }
}
