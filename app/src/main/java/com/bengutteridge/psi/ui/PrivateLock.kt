package com.bengutteridge.psi.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.util.Log
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.bengutteridge.psi.TAG
import com.bengutteridge.psi.core.PrivateVault

/**
 * When the private space locks and unlocks.
 * - Starts locked: the private tab list is encrypted and its key needs your fingerprint or PIN.
 * - Locks again after [Settings.privateLockMinutes] away from Psi, or when the phone locks.
 * - A private video that is playing keeps playing: the screen locks at once, but the tabs are only
 *   cleared from memory once playback stops.
 */
class PrivateLock(private val b: Browser) {
    var locked by mutableStateOf(true)
        private set
    var message by mutableStateOf<String?>(null)
    /** Goes up every time the space locks, so an already-visible lock screen asks again. */
    var generation by androidx.compose.runtime.mutableIntStateOf(0)
        private set
    private var leftAt = 0L
    private var wipePending = false
    private var afterUnlock: (() -> Unit)? = null

    val deviceSecure get() = b.store.vault.deviceSecure

    fun start(context: Context) {
        ContextCompat.registerReceiver(context, object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { if (b.settings.privateLockMinutes != -1) lock("screen off") }
        }, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun onAppStopped() { leftAt = System.currentTimeMillis(); cancelled = false; promptingIn = null }

    /** Set when you cancel the prompt: Psi then waits for a tap instead of asking again by itself. */
    private var cancelled = false

    /** You chose the private space again: that's a fresh request, so the prompt may come up by itself. */
    fun requested() { cancelled = false; generation++ }

    /** Asks without a tap (on returning to Psi, or opening the private space), unless you just cancelled. */
    fun autoUnlock(activity: FragmentActivity) {
        Log.d(TAG, "auto-unlock: cancelled=$cancelled locked=$locked state=${activity.lifecycle.currentState}")
        if (!cancelled) unlock(activity)
    }

    fun onAppStarted() {
        val m = b.settings.privateLockMinutes
        if (!locked && m >= 0 && leftAt > 0 && System.currentTimeMillis() - leftAt >= m * 60_000L) lock("away ${m}m")
    }

    fun lock(why: String) {
        if (locked) return
        Log.i(TAG, "private space locked ($why)")
        locked = true
        generation++
        if (b.store.inPrivate) b.hidePrivate()
        if (b.store.private.any { it.playing }) wipePending = true else b.wipePrivateMemory()
    }

    /** Called when private playback stops while locked. */
    fun onPlaybackStopped() {
        if (locked && wipePending && b.store.private.none { it.playing }) { wipePending = false; b.wipePrivateMemory() }
    }

    /** Runs [then] once unlocked (now, if already unlocked). */
    fun whenUnlocked(then: () -> Unit) { if (!locked) then() else afterUnlock = then }

    /** The screen showing a prompt right now. If that screen goes away, its prompt went with it. */
    private var promptingIn: java.lang.ref.WeakReference<FragmentActivity>? = null

    fun unlock(activity: FragmentActivity) {
        if (!deviceSecure) { opened(); return }
        val showing = promptingIn?.get()
        if (showing === activity && !activity.isDestroyed && !activity.isFinishing) { Log.d(TAG, "prompt already showing"); return }
        promptingIn = java.lang.ref.WeakReference(activity)
        Log.d(TAG, "showing unlock prompt")
        val prompt = BiometricPrompt(activity, ContextCompat.getMainExecutor(activity), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) { promptingIn = null; opened() }
            override fun onAuthenticationError(code: Int, err: CharSequence) {
                Log.d(TAG, "prompt error $code $err")
                promptingIn = null
                cancelled = true
                if (code != BiometricPrompt.ERROR_USER_CANCELED && code != BiometricPrompt.ERROR_NEGATIVE_BUTTON && code != BiometricPrompt.ERROR_CANCELED) message = err.toString()
            }
        })
        val auth = if (Build.VERSION.SDK_INT >= 30) BIOMETRIC_STRONG or DEVICE_CREDENTIAL else BIOMETRIC_WEAK or DEVICE_CREDENTIAL
        prompt.authenticate(BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock private tabs")
            .setSubtitle("Psi keeps them encrypted until you unlock")
            .setAllowedAuthenticators(auth)
            .build())
    }

    private fun opened() {
        when (b.store.vault.open()) {
            PrivateVault.Result.Ok -> {
                if (!wipePending) b.store.loadPrivate()
                wipePending = false
                locked = false; message = null
                Log.i(TAG, "private space unlocked")
                b.onPrivateUnlocked()
                afterUnlock?.also { afterUnlock = null }?.invoke()
            }
            PrivateVault.Result.NeedsAuth -> message = "Unlock again to open private tabs"
            PrivateVault.Result.KeyLost -> {
                // Removing or resetting the phone's screen lock destroys the hardware key the tabs were sealed with.
                b.burnPrivate(silently = true)
                message = "Your phone's screen lock changed, so the old private tabs couldn't be opened and were cleared."
                if (b.store.vault.open() == PrivateVault.Result.Ok) { locked = false; b.onPrivateUnlocked() }
            }
        }
    }

    /** After a burn: a fresh, empty vault if the last fingerprint/PIN is still recent enough, otherwise locked. */
    fun afterBurn() {
        if (!locked && b.store.vault.open() != PrivateVault.Result.Ok) locked = true
    }
}
