package com.bengutteridge.psi.ui

import android.app.Activity
import android.content.Context
import android.content.pm.ActivityInfo
import android.media.AudioManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bengutteridge.psi.core.LocalPsi
import com.bengutteridge.psi.engine.VideoState
import kotlinx.coroutines.delay
import kotlin.math.abs

private val Solid = Color(0xFF1A1A1C)

fun fmtTime(s: Double): String {
    if (s.isNaN() || s < 0) return "–:––"
    val t = s.toLong(); val h = t / 3600; val m = (t % 3600) / 60; val sec = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/**
 * Psi's fullscreen video controls, drawn by the app over the fullscreen video.
 * Touch zones: left third swipe = brightness, right third = volume, double-tap sides = ∓10 s,
 * hold anywhere = 2×, pinch = fill the screen, swipe down = leave fullscreen.
 */
@Composable
fun FullscreenVideo(b: Browser, v: VideoState) {
    val ctx = LocalContext.current
    val activity = ctx as? Activity
    val audio = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var shown by remember { mutableStateOf(true) }
    var poke by remember { mutableLongStateOf(0L) }
    var locked by remember { mutableStateOf(false) }
    var rotationLocked by remember { mutableStateOf(false) }
    var level by remember { mutableStateOf<Pair<Boolean, Float>?>(null) } // brightness?, value
    var hint by remember { mutableStateOf<String?>(null) }
    var fast by remember { mutableStateOf(false) }
    var filled by remember { mutableStateOf(false) }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var showZones by remember { mutableStateOf(!b.settings.fullscreenHintShown) }

    // Landscape videos turn the screen; portrait ones stay upright.
    LaunchedEffect(v.landscape, rotationLocked) {
        activity?.requestedOrientation = when {
            rotationLocked -> ActivityInfo.SCREEN_ORIENTATION_LOCKED
            v.landscape -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT // portrait videos stay upright, as on Shorts and Reels
        }
    }
    // Give rotation back to the phone when fullscreen ends.
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED }
    }
    LaunchedEffect(shown, poke, v.playing) { if (shown && v.playing) { delay(3000); shown = false } }
    LaunchedEffect(hint) { if (hint != null) { delay(650); hint = null } }
    LaunchedEffect(level) { if (level != null) { delay(900); level = null } }
    LaunchedEffect(showZones) { if (showZones) { delay(3500); showZones = false; b.settings.fullscreenHintShown = true } }

    Box(Modifier.fillMaxSize().testTag("fullscreenVideo").onSizeChanged { size = it }
        .pointerInput(locked) {
            if (locked) { detectTapGestures { shown = true; poke++ }; return@pointerInput }
            var lastTapAt = 0L; var lastTapX = 0f
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val third = size.width / 3f
                val zone = when { down.position.x < third -> -1; down.position.x > 2 * third -> 1; else -> 0 }
                var moved = Offset.Zero; var held = false; var pinchStart = 0f; var mode = 0 // 1 level drag, 2 exit swipe, 3 pinch
                val startBrightness = activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0 } ?: 0.5f
                val maxVol = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                val startVol = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
                val pressedAt = System.currentTimeMillis()
                while (true) {
                    val ev = awaitPointerEvent()
                    val pressed = ev.changes.filter { it.pressed }
                    if (pressed.isEmpty()) break
                    if (pressed.size >= 2) {
                        val d = (pressed[0].position - pressed[1].position).getDistance()
                        if (pinchStart == 0f) pinchStart = d
                        mode = 3
                        if (d / pinchStart > 1.2f && !filled) { filled = true; b.videoCmd("fit") { put("fit", "cover") }; hint = "Zoomed to fill" }
                        if (d / pinchStart < 0.83f && filled) { filled = false; b.videoCmd("fit") { put("fit", "contain") }; hint = "Original size" }
                        ev.changes.forEach { it.consume() }
                        continue
                    }
                    val c = ev.changes.first()
                    moved += c.positionChange()
                    if (!held && mode == 0 && moved.getDistance() < 24f && System.currentTimeMillis() - pressedAt > 450) {
                        held = true; fast = true; b.videoCmd("hold") { put("on", true) }
                    }
                    if (!held && mode == 0 && abs(moved.y) > 36f && abs(moved.y) > abs(moved.x)) mode = if (zone == 0) 2 else 1
                    if (mode == 1) {
                        val frac = (-moved.y / (size.height * 0.7f)).coerceIn(-1f, 1f)
                        if (zone < 0) {
                            val nb = (startBrightness + frac).coerceIn(0.02f, 1f)
                            activity?.window?.let { w -> w.attributes = w.attributes.apply { screenBrightness = nb } }
                            level = true to nb
                        } else {
                            val nv = (startVol + frac * maxVol).toInt().coerceIn(0, maxVol)
                            audio.setStreamVolume(AudioManager.STREAM_MUSIC, nv, 0)
                            level = false to nv / maxVol.toFloat()
                        }
                        c.consume()
                    }
                }
                when {
                    held -> { fast = false; b.videoCmd("hold") { put("on", false) } }
                    mode == 2 && moved.y > 120f -> b.videoCmd("exitFullscreen")
                    mode == 0 && moved.getDistance() < 24f -> {
                        val now = System.currentTimeMillis()
                        val x = down.position.x
                        if (now - lastTapAt < 300 && zone != 0) {
                            b.videoCmd("seekBy") { put("s", if (zone < 0) -10 else 10) }
                            hint = if (zone < 0) "−10 s" else "+10 s"; lastTapX = x
                        } else { shown = !shown; poke++ }
                        lastTapAt = now
                    }
                }
            }
        }) {
        // Touch zones, shown once on first use.
        if (showZones) Row(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 56.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Zone("Swipe: brightness\nDouble-tap: −10 s", Modifier.weight(1f))
            Zone("Hold: 2× speed\nPinch: fill screen\nSwipe down: exit", Modifier.weight(1f))
            Zone("Swipe: volume\nDouble-tap: +10 s", Modifier.weight(1f))
        }
        AnimatedVisibility(shown || !v.playing, enter = fadeIn(tween(180)), exit = fadeOut(tween(220))) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.45f), 0.3f to Color.Transparent,
                0.6f to Color.Transparent, 1f to Color.Black.copy(alpha = 0.65f)))) {
                if (locked) {
                    PsiIconButton(PsiIcons.TouchLock, "Hold to unlock touches", 44.dp, 22.dp, modifier = Modifier.align(Alignment.TopEnd).padding(16.dp),
                        tint = Color.White, background = Solid, onLongClick = { locked = false; shown = true }) { b.say("Hold to unlock") }
                    return@Box
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    PsiIconButton(PsiIcons.Back, "Leave fullscreen", 40.dp, 22.dp, tint = Color.White) { b.videoCmd("exitFullscreen") }
                    PsiText(b.current?.displayTitle ?: "", size = 14.sp, color = Color.White, weight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    PsiIconButton(PsiIcons.TouchLock, "Lock touches", 46.dp, 24.dp, tint = Color.White) { locked = true }
                    PsiIconButton(PsiIcons.Rotate, if (rotationLocked) "Unlock rotation" else "Lock rotation", 46.dp, 24.dp,
                        tint = if (rotationLocked) LocalPsi.current.acc else Color.White) { rotationLocked = !rotationLocked }
                }
                Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(56.dp), verticalAlignment = Alignment.CenterVertically) {
                    SkipButton(false) { b.videoCmd("seekBy") { put("s", -10) } }
                    PsiIconButton(if (v.playing) PsiIcons.Pause else PsiIcons.Play, if (v.playing) "Pause" else "Play", 72.dp, 44.dp,
                        tint = Color.White, modifier = Modifier.testTag("fsPlay")) { b.videoCmd("toggle"); poke++ }
                    SkipButton(true) { b.videoCmd("seekBy") { put("s", 10) } }
                }
                // YouTube's phone layout: the seek bar above one row of icons. The bar is 22 dp in from
                // the sides and well up from the bottom, clear of the system's gesture strip, so a thumb
                // can scrub to either end without catching the home gesture.
                Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                    Scrubber(v, Modifier.padding(start = 22.dp, end = 22.dp, top = 2.dp, bottom = 4.dp)) { t -> b.videoCmd("seekTo") { put("t", t) }; poke++ }
                    Row(Modifier.padding(start = 22.dp, end = 8.dp, top = 4.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        PsiText("${fmtTime(v.now())} / ${fmtTime(v.d)}", size = 14.sp, color = Color.White, weight = FontWeight.Bold)
                        Spacer(Modifier.weight(1f))
                        TextButton("${trimRate(v.rate)}×") { val s = listOf(1.0, 1.25, 1.5, 2.0, 0.75); b.videoCmd("rate") { put("r", s[(s.indexOf(v.rate) + 1) % s.size]) } }
                        if (v.tracks.isNotEmpty()) TextButton("CC", on = v.tracks.any { it.second }) { b.videoCmd("captions") }
                        PsiIconButton(PsiIcons.Gear, "Video settings", 46.dp, 24.dp, tint = Color.White) { b.overlay = Overlay.VIDEO_SETTINGS }
                        PsiIconButton(PsiIcons.Pip, "Float video", 46.dp, 24.dp, tint = Color.White) { b.pipHost?.enterPip() }
                        PsiIconButton(PsiIcons.ExitFullscreen, "Leave fullscreen", 46.dp, 24.dp, tint = Color.White) { b.videoCmd("exitFullscreen") }
                    }
                }
            }
        }
        hint?.let { h ->
            Box(Modifier.align(Alignment.Center).background(Solid, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 9.dp)) {
                PsiText(h, size = 13.sp, color = Color.White)
            }
        }
        if (fast) Box(Modifier.align(Alignment.TopCenter).padding(top = 18.dp).background(Solid, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 6.dp)) {
            PsiText("2× ▶▶", size = 12.sp, color = Color.White)
        }
        level?.let { (bright, value) ->
            Row(Modifier.align(Alignment.Center).background(Solid, RoundedCornerShape(16.dp)).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(if (bright) PsiIcons.Sun else PsiIcons.Volume, null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Box(Modifier.size(120.dp, 4.dp).background(Color(0xFF444448), RoundedCornerShape(2.dp))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(value).background(Color.White, RoundedCornerShape(2.dp)))
                }
            }
        }
    }
}

private fun trimRate(r: Double) = if (r == r.toLong().toDouble()) r.toLong().toString() else r.toString()

@Composable
private fun Zone(text: String, modifier: Modifier) {
    Box(modifier.fillMaxHeight().border(1.5.dp, Color.White.copy(alpha = 0.6f), RoundedCornerShape(18.dp)).padding(10.dp), contentAlignment = Alignment.BottomCenter) {
        PsiText(text, size = 11.sp, color = Color.White, weight = FontWeight.SemiBold, maxLines = 4)
    }
}

@Composable
private fun SkipButton(forward: Boolean, onClick: () -> Unit) {
    Box(contentAlignment = Alignment.Center) {
        PsiIconButton(if (forward) PsiIcons.Fwd10 else PsiIcons.Back10, if (forward) "Forward 10 seconds" else "Back 10 seconds", 58.dp, 36.dp, tint = Color.White, onClick = onClick)
        PsiText("10", size = 10.5.sp, color = Color.White, weight = FontWeight.Bold, modifier = Modifier.offset(y = 2.dp))
    }
}

@Composable
private fun TextButton(label: String, on: Boolean = false, onClick: () -> Unit) {
    Box(Modifier.height(36.dp).clickable(onClick = onClick).padding(horizontal = 9.dp), contentAlignment = Alignment.Center) {
        PsiText(label, size = 12.sp, weight = FontWeight.Bold, color = if (on) LocalPsi.current.acc else Color.White)
    }
}

@Composable
private fun Scrubber(v: VideoState, modifier: Modifier = Modifier, seek: (Double) -> Unit) {
    var drag by remember { mutableStateOf<Float?>(null) }
    var width by remember { mutableFloatStateOf(1f) }
    // Redraws ~4×/s from the extrapolated position, so the bar moves smoothly between reports.
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(v.playing) { while (v.playing) { delay(250); tick++ } }
    val p = drag ?: (if (v.d > 0) (v.now() / v.d).toFloat() else 0f).also { tick }
    val knobR = if (drag != null) 10.dp else 8.dp
    // The thumb is drawn, not laid out: a zero-width progress box used to squeeze it into a pill at 0%.
    Box(modifier.fillMaxWidth().height(26.dp).onSizeChanged { width = it.width.toFloat() }
        .drawBehind {
            val cx = p.coerceIn(0f, 1f) * size.width
            drawCircle(Color.White, knobR.toPx(), Offset(cx, size.height / 2))
            drawCircle(Color.Black.copy(alpha = 0.55f), knobR.toPx(), Offset(cx, size.height / 2), style = Stroke(1.5.dp.toPx()))
        }
        .pointerInput(v.d) {
            detectHorizontalDragGestures(
                onDragStart = { drag = (it.x / width).coerceIn(0f, 1f) },
                onDragEnd = { drag?.let { seek(it * v.d) }; drag = null },
                onDragCancel = { drag = null },
            ) { ch, _ -> ch.consume(); drag = (ch.position.x / width).coerceIn(0f, 1f) }
        }
        .pointerInput(v.d) { detectTapGestures { seek((it.x / width).coerceIn(0f, 1f) * v.d) } },
        contentAlignment = Alignment.CenterStart) {
        val thick = if (drag != null) 6.dp else 4.5.dp
        Box(Modifier.fillMaxWidth().height(thick).background(Color.White.copy(alpha = 0.3f), RoundedCornerShape(50)))
        // Progress is white, like the bar: the thumb's dark ring is what makes it stand out.
        Box(Modifier.fillMaxWidth(p.coerceIn(0f, 1f)).height(thick).background(Color.White, RoundedCornerShape(50)))
        // Chapter marks: small gaps in the bar where each chapter starts.
        if (v.d > 0) v.chapters.filter { it.first > 0.5 && it.first < v.d - 0.5 }.forEach { (t, _) ->
            Box(Modifier.fillMaxWidth((t / v.d).toFloat()), contentAlignment = Alignment.CenterEnd) {
                Box(Modifier.size(3.dp, thick).background(Color.Black.copy(alpha = 0.6f)).testTag("chapterMark"))
            }
        }
        // While dragging: the chapter you're in, above the bar.
        drag?.let { f -> v.chapters.lastOrNull { it.first <= f * v.d }?.second?.takeIf { it.isNotBlank() }?.let { title ->
            Box(Modifier.offset(y = (-30).dp).fillMaxWidth(), contentAlignment = Alignment.Center) {
                PsiText(title, size = 13.sp, color = Color.White, weight = FontWeight.SemiBold,
                    modifier = Modifier.background(Color(0xCC1A1A1C), RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp).testTag("chapterTitle"))
            }
        } }
    }
}

/** Video settings: quality, speed, subtitles, sleep timer and the playback defaults. */
@Composable
fun VideoSettingsSheet(b: Browser) {
    val c = LocalPsi.current
    val v = b.video()
    val tab = b.current
    FloatingSheet(b, "videoSettings") {
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(PsiIcons.Gear, null, tint = c.ink, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                PsiText("Quality")
                PsiText(if (v?.qualities?.isNotEmpty() == true) "Offered by the page" else "Chosen by the site's player", size = 11.sp, color = c.ink2)
            }
            PsiText(v?.let { if (it.height > 0) "${it.height}p" else "Auto" } ?: "Auto", size = 12.sp, weight = FontWeight.SemiBold)
        }
        // The page's own sizes, when it offers more than one.
        v?.qualities?.takeIf { it.size >= 2 }?.let { qs ->
            Segmented(qs.mapIndexed { i, (label, _) -> label to i }, qs.indexOfFirst { it.second }, "quality") { i -> b.videoCmd("quality") { put("i", i) } }
            Spacer(Modifier.height(6.dp))
        }
        PsiText("Speed", modifier = Modifier.padding(start = 6.dp, top = 6.dp, bottom = 6.dp))
        val rates = listOf("0.5" to 0.5, "0.75" to 0.75, "1×" to 1.0, "1.25" to 1.25, "1.5" to 1.5, "2" to 2.0)
        Segmented(rates, v?.rate ?: 1.0, "speed") { r -> b.videoCmd("rate") { put("r", r) } }
        if (v != null && v.tracks.isNotEmpty()) {
            PsiText("Subtitles", modifier = Modifier.padding(start = 6.dp, top = 12.dp, bottom = 6.dp))
            val opts = listOf("Off" to -1) + v.tracks.mapIndexed { i, t -> t.first.take(14) to i }
            Segmented(opts, v.tracks.indexOfFirst { it.second }) { i -> b.videoCmd("captions") { put("index", i) } }
        }
        PsiText("Sleep timer", modifier = Modifier.padding(start = 6.dp, top = 12.dp, bottom = 6.dp))
        val sleep = listOf("Off" to 0, "15m" to 15, "30m" to 30, "60m" to 60, "End" to -1)
        val cur = when (b.sleepLabel) { "Off" -> 0; "End of video" -> -1; else -> b.sleepLabel.substringBefore(' ').toIntOrNull() ?: 0 }
        Segmented(sleep, cur, "sleep") { b.setSleep(it) }
        Spacer(Modifier.height(6.dp))
        Toggle("Keep playing with the screen off", b.settings.keepPlayingScreenOff) { b.setKeepPlaying(it) }
        Toggle("Float when I leave", b.settings.floatOnLeave) { b.settings.floatOnLeave = it; b.pipHost?.refreshPip() }
        b.current?.let { t -> Toggle("Psi's player on ${t.host}", !b.sites.sitePlayer(t.host)) { on ->
            if (on) b.setSitePlayer(t.host, false) else { b.overlay = Overlay.NONE; b.onUseSitePlayer(t) } } }
        if (tab != null && !tab.isNewTab) Row(Modifier.fillMaxWidth().clickable { b.closeOverlay(); b.onUseSitePlayer(tab) }.padding(vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Icon(PsiIcons.Layers, null, tint = c.ink, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            PsiText("Use ${tab.host}'s own player")
        }
    }
}
