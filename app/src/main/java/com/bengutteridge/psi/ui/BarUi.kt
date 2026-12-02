package com.bengutteridge.psi.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.ime
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bengutteridge.psi.core.BarMetrics
import com.bengutteridge.psi.core.LocalPsi

/**
 * The floating bar: address pill, tab count, menu. No back button: back is Android's gesture.
 * Swipe sideways on it to change tab, up for all tabs, down to tuck it away.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Bar(b: Browser, m: BarMetrics, modifier: Modifier = Modifier) {
    val c = LocalPsi.current
    val tab = b.current
    val density = LocalDensity.current
    var dragX by remember { mutableFloatStateOf(0f) }
    val follow by animateFloatAsState(dragX, tween(if (dragX == 0f) 220 else 0), label = "barFollow")
    val height by animateDpAsState(m.height, label = "barHeight")
    val count = b.store.list(b.store.inPrivate).size

    Row(
        modifier
            .fillMaxWidth()
            .height(height)
            .testTag("bar")
            .pointerInput(b.settings.swipeBarTabs) {
                val swipe = with(density) { 70.dp.toPx() }
                val up = with(density) { 36.dp.toPx() }
                var total = androidx.compose.ui.geometry.Offset.Zero
                detectDragGestures(
                    onDragStart = { total = androidx.compose.ui.geometry.Offset.Zero },
                    onDragEnd = {
                        val (x, y) = total
                        when {
                            -y > up && -y > kotlin.math.abs(x) -> b.overlay = Overlay.TABS
                            y > up && y > kotlin.math.abs(x) -> b.barCollapsed = true
                            b.settings.swipeBarTabs && kotlin.math.abs(x) > swipe -> b.switchAdjacent(if (x < 0) 1 else -1)
                        }
                        dragX = 0f
                    },
                    onDragCancel = { dragX = 0f },
                ) { change, amount ->
                    change.consume()
                    total += amount
                    if (b.settings.swipeBarTabs && kotlin.math.abs(total.x) > kotlin.math.abs(total.y)) dragX = total.x * 0.5f
                }
            }
            .padding(horizontal = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Address pill
        Row(
            Modifier.weight(1f).height(m.address)
                .graphicsLayer { translationX = follow; alpha = 1f - (kotlin.math.abs(follow) / 600f).coerceAtMost(0.6f) }
                .background(c.fill, RoundedCornerShape(50))
                .semantics { contentDescription = "Address" }
                .testTag("address")
                .combinedClickable(
                    onClick = { b.addressPrivate = b.store.inPrivate; b.overlay = Overlay.ADDRESS },
                    onLongClick = { b.overlay = Overlay.ADDRESS_ACTIONS },
                )
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (tab == null || tab.isNewTab) {
                Icon(PsiIcons.Search, null, tint = c.ink2, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                PsiText("Search or address", size = m.text.sp, color = c.ink2, modifier = Modifier.weight(1f))
            } else {
                Box(Modifier.size(26.dp).semantics { contentDescription = "Site shield" }.testTag("shieldButton")
                    .combinedClickableNoLong { b.overlay = Overlay.SHIELD }, contentAlignment = Alignment.Center) {
                    Icon(if (tab.secure) PsiIcons.Shield else PsiIcons.Globe, null,
                        tint = if (tab.secure) c.ink2 else c.warn, modifier = Modifier.size(16.dp))
                }
                Spacer(Modifier.width(6.dp))
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    PsiText(tab.host, size = m.text.sp, weight = FontWeight.Medium)
                }
                if (tab.readerable || tab.reader) {
                    Box(Modifier.size(22.dp).semantics { contentDescription = if (tab.reader) "Leave reader view" else "Reader view" }
                        .testTag("readerButton").combinedClickableNoLong { b.toggleReader() }, contentAlignment = Alignment.Center) {
                        Icon(PsiIcons.Reader, null, tint = if (tab.reader) c.acc else c.ink2, modifier = Modifier.size(16.dp))
                    }
                } else Spacer(Modifier.width(22.dp))
            }
        }
        // Tab count
        Box(
            Modifier.size(m.button)
                .semantics { contentDescription = "Tabs" }
                .testTag("tabsButton")
                .combinedClickable(onClick = { b.overlay = Overlay.TABS }, onLongClick = { b.actionsFrom = Overlay.NONE; b.overlay = Overlay.TAB_ACTIONS }),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(m.icon + 3.dp).border(1.7.dp, c.ink, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                PsiText(if (count > 99) "∞" else count.toString(), size = 10.5.sp, weight = FontWeight.Bold)
            }
        }
        PsiIconButton(PsiIcons.Dots, "Menu", m.button, m.icon, modifier = Modifier.testTag("menuButton"),
            onLongClick = { b.overlay = Overlay.NAV_HISTORY }) { b.overlay = Overlay.MENU }
    }
}

/** What the bar shrinks to while you read: the site name. Tap to bring the bar back. */
@Composable
fun MiniPill(b: Browser, modifier: Modifier = Modifier) {
    val c = LocalPsi.current
    val tab = b.current
    Row(
        modifier.height(28.dp).glass(c.glass, c.edge, RoundedCornerShape(50), 6.dp)
            .testTag("miniPill")
            .combinedClickableNoLong { b.barCollapsed = false }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (tab?.playing == true) {
            Icon(PsiIcons.Pip, null, tint = c.acc, modifier = Modifier.size(13.dp))
        } else {
            Icon(PsiIcons.Shield, null, tint = c.ink2, modifier = Modifier.size(13.dp))
        }
        Spacer(Modifier.width(6.dp))
        PsiText(tab?.host ?: "", size = 12.sp, weight = FontWeight.Medium)
    }
}

@OptIn(ExperimentalFoundationApi::class)
fun Modifier.combinedClickableNoLong(onClick: () -> Unit) = this.combinedClickable(onClick = onClick)

/** A thin loading line along the top of the page. */
@Composable
fun ProgressLine(progress: Float, modifier: Modifier = Modifier) {
    val c = LocalPsi.current
    val p by animateFloatAsState(progress, label = "progress")
    if (progress < 1f) Box(modifier.fillMaxWidth().height(2.dp)) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(p.coerceIn(0.05f, 1f)).background(c.acc))
    }
}

/**
 * The bar's surface. Floating: Psi's pill above the bottom edge. Docked (a setting): in the normal open
 * state it widens into a compact strip along the bottom edge. Typing on a page always shows the
 * floating pill above the keyboard (design screen 13), and reading always tucks it into the mini pill;
 * the shell morphs between these shapes rather than swapping them.
 */
@Composable
fun BarShell(b: Browser, m: BarMetrics, modifier: Modifier = Modifier, typing: Boolean, docked: Boolean, locked: (@Composable () -> Unit)? = null) {
    val c = LocalPsi.current
    val density = LocalDensity.current
    val privateLocked = b.store.inPrivate && b.lock.locked
    val dock by animateFloatAsState(if (docked && !typing) 1f else 0f, tween(300, easing = PhiEase), label = "dock")
    val nav = WindowInsets.navigationBars.getBottom(density)
    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
    val ime = WindowInsets.ime.getBottom(density)
    // Floating: lifted above the gesture area (or the keyboard). Docked: on the edge, with the gesture area inside.
    val outerBottom = with(density) { ((maxOf(ime, nav).toDp() + BarLift) * (1f - dock)) }
    val innerBottom = with(density) { nav.toDp() * dock }
    val side = m.side * (1f - dock) + DockSide * dock
    val pad = DockPad * dock
    val round = m.height / 2
    // Docked, the corners are square: the page ends at the dock's top edge, so anything behind rounded
    // corners would only be background and show as a box. Floating, it's the design's pill.
    val shape = RoundedCornerShape(round * (1f - dock))
    Box(modifier.fillMaxWidth().padding(bottom = outerBottom)
        .padding(horizontal = m.side * (1f - dock))
        .glass(c.glass, c.edge, shape, elevation = 10.dp * (1f - dock))
        .pointerInput(Unit) { detectTapGestures { } } // taps meant for the bar never reach the page behind
        .padding(start = side - m.side * (1f - dock), end = side - m.side * (1f - dock), top = pad, bottom = pad + innerBottom)
        .testTag("dock")) {
        androidx.compose.animation.AnimatedContent(
            targetState = when { privateLocked && locked != null -> 0; typing -> 2; else -> 1 },
            transitionSpec = { androidx.compose.animation.fadeIn(tween(180)) togetherWith androidx.compose.animation.fadeOut(tween(120)) },
            label = "barContent",
        ) { state ->
            when (state) {
                0 -> locked?.invoke()
                2 -> TypingRow(b, m)
                else -> Bar(b, m)
            }
        }
    }
}

/** Typing on a page (design screen 13): the address, Bitwarden's key, and put the keyboard away. */
@Composable
private fun TypingRow(b: Browser, m: BarMetrics) {
    val c = LocalPsi.current
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val tab = b.current
    Row(Modifier.fillMaxWidth().height(m.height).padding(horizontal = 5.dp).testTag("typingBar"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.weight(1f).height(m.address).background(c.fill, RoundedCornerShape(50))
            .combinedClickableNoLong { b.addressPrivate = b.store.inPrivate; b.overlay = Overlay.ADDRESS }
            .padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(if (tab?.secure != false) PsiIcons.Lock else PsiIcons.Globe, null, tint = c.ink2, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { PsiText(tab?.host ?: "", size = m.text.sp, weight = FontWeight.Medium) }
        }
        PsiIconButton(PsiIcons.Key, "Bitwarden", m.button, m.icon, background = c.sel, modifier = Modifier.testTag("keyButton")) {
            b.passwords()
        }
        PsiIconButton(PsiIcons.ChevronDown, "Hide the keyboard", m.button, m.icon) { b.hideKeyboard() }
    }
}
