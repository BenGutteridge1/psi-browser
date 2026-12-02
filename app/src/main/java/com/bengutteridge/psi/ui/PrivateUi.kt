package com.bengutteridge.psi.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import com.bengutteridge.psi.core.LocalPsi
import kotlinx.coroutines.launch
import org.torproject.jni.TorService

/** The private space while locked (design screen 06). */
@Composable
fun PrivateLockScreen(b: Browser, modifier: Modifier = Modifier) {
    val c = LocalPsi.current
    val activity = LocalContext.current as? FragmentActivity
    val secure = b.lock.deviceSecure
    // Ask straight away when this appears while Psi is in front (MainActivity.onResume covers returning to Psi).
    LaunchedEffect(b.lock.generation) {
        android.util.Log.d(com.bengutteridge.psi.TAG, "lock screen shown: secure=$secure activity=${activity != null} state=${activity?.lifecycle?.currentState}")
        if (secure && activity != null && activity.lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) b.lock.autoUnlock(activity)
    }
    Column(modifier.fillMaxSize().padding(horizontal = 30.dp).testTag("privateLock"),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(PsiIcons.Mask, null, tint = c.acc, modifier = Modifier.size(40.dp))
        Spacer(Modifier.height(10.dp))
        Text("Private tabs are locked", style = TextStyle(fontFamily = SerifDisplay, fontSize = 30.sp, color = c.ink, textAlign = TextAlign.Center))
        Spacer(Modifier.height(10.dp))
        PsiText(
            if (secure) "They're encrypted on this phone until you unlock. Nothing from them is saved to your history, downloads list or keyboard."
            else "Set a screen lock on your phone (Settings → Security) so Psi can lock and encrypt private tabs.",
            size = 12.5.sp, color = c.ink2, maxLines = 4, modifier = Modifier.padding(horizontal = 4.dp))
        b.lock.message?.let { Spacer(Modifier.height(8.dp)); PsiText(it, size = 12.sp, color = c.warn, maxLines = 3) }
        Spacer(Modifier.height(26.dp))
        Box(Modifier.size(74.dp).border(1.5.dp, c.acc.copy(alpha = 0.55f), CircleShape).clickable { activity?.let { b.lock.unlock(it) } }
            .semantics { contentDescription = "Unlock private tabs" }.testTag("unlockPrivate"), contentAlignment = Alignment.Center) {
            Icon(PsiIcons.Finger, null, tint = c.acc, modifier = Modifier.size(34.dp))
        }
        Spacer(Modifier.height(12.dp))
        PsiText(if (secure) "Use PIN instead" else "Open private tabs", size = 12.sp, weight = FontWeight.SemiBold, color = c.acc,
            modifier = Modifier.clickable { activity?.let { b.lock.unlock(it) } })
    }
}

/** Tor's state for the private space's top chip. */
@Composable
fun RouteChip(b: Browser, modifier: Modifier = Modifier) {
    val c = LocalPsi.current
    val tor = b.app.tor.status
    val text = when {
        b.settings.privateRoute == "dns" -> "Encrypted DNS only"
        b.settings.privateRoute == "bridge" && tor == TorService.STATUS_ON -> "Tor via bridge · ready"
        tor == TorService.STATUS_ON -> "Tor route · ready"
        tor == TorService.STATUS_STARTING -> "Tor route · connecting…"
        else -> "Tor route · off"
    }
    Row(modifier.height(28.dp).background(Color(0x24B89CFF), RoundedCornerShape(14.dp)).border(1.dp, Color(0x4DB89CFF), RoundedCornerShape(14.dp))
        .padding(horizontal = 11.dp).testTag("routeChip"), verticalAlignment = Alignment.CenterVertically) {
        Icon(PsiIcons.Onion, null, tint = Color(0xFFE5DBFF), modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        PsiText(text, size = 11.sp, weight = FontWeight.SemiBold, color = Color(0xFFE5DBFF))
    }
}

/**
 * Burn: hold for a second to close every private tab and delete their data. A ring fills while you hold;
 * letting go early cancels. Accessibility users get the same action as a labelled long press.
 */
@Composable
fun BurnButton(b: Browser, size: androidx.compose.ui.unit.Dp, iconSize: androidx.compose.ui.unit.Dp) {
    val c = LocalPsi.current
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    Box(Modifier.size(size).testTag("burn")
        .semantics { contentDescription = "Hold to close and delete all private tabs"; onLongClick("Delete all private tabs") { b.burnPrivate(); true } }
        .drawBehind {
            if (progress.value > 0f) drawArc(c.warn, -90f, 360f * progress.value, false,
                topLeft = Offset(3.dp.toPx(), 3.dp.toPx()), size = Size(this.size.width - 6.dp.toPx(), this.size.height - 6.dp.toPx()),
                style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round))
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown()
                val job = scope.launch {
                    progress.snapTo(0f)
                    progress.animateTo(1f, tween(1000, easing = LinearEasing))
                    b.burnPrivate()
                }
                val up = waitForUpOrCancellation()
                if (progress.value < 1f) {
                    job.cancel()
                    if (up != null && progress.value < 0.15f) b.say("Hold the flame to delete all private tabs")
                    scope.launch { progress.animateTo(0f, tween(180)) }
                } else scope.launch { progress.snapTo(0f) }
            }
        }, contentAlignment = Alignment.Center) {
        Icon(PsiIcons.Flame, null, tint = if (progress.value > 0f) c.warn else c.ink, modifier = Modifier.size(iconSize))
    }
}
