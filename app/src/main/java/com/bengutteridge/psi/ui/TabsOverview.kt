package com.bengutteridge.psi.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.ui.zIndex
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bengutteridge.psi.core.BarMetrics
import com.bengutteridge.psi.core.LocalPsi
import com.bengutteridge.psi.tabs.Tab
import kotlinx.coroutines.launch

/**
 * All tabs in the current space. The grid only composes cards on screen, and thumbnails load
 * off the main thread, so hundreds of tabs scroll smoothly. Swipe a card sideways to close it.
 */
@Composable
fun TabsOverview(b: Browser, @Suppress("UNUSED_PARAMETER") barM: BarMetrics) {
    // Follows the size setting like the rest of Psi (only the toolbar keeps fixed sizes).
    val m = com.bengutteridge.psi.core.scaledBarMetrics(b.settings.barSize)
    val c = LocalPsi.current
    val private = b.store.inPrivate
    var query by remember { mutableStateOf("") }
    val all = b.store.list(private)
    val tabs = if (query.isBlank()) all else all.filter { it.displayTitle.contains(query, true) || it.url.orEmpty().contains(query, true) }
    val grid = rememberLazyGridState()
    val dragScope = rememberCoroutineScope()
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    val drag = remember(grid) { CardDrag(b, grid, dragScope) { haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress) } }
    LaunchedEffect(private) {
        val i = all.indexOfFirst { it.id == b.store.currentId(private) }
        if (i > 0) grid.scrollToItem(i)
    }
    Box(Modifier.fillMaxSize().screenMotion().background(c.ground).testTag("tabsOverview")) {
        if (private && b.lock.locked) {
            RouteChip(b, Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars).padding(top = 14.dp))
            PrivateLockScreen(b)
        } else Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars)) {
            if (private) RouteChip(b, Modifier.align(Alignment.CenterHorizontally).padding(top = 8.dp))
            Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp).fillMaxWidth().height(36.dp)
                .background(c.fill, RoundedCornerShape(50)).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(PsiIcons.Search, null, tint = c.ink2, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(8.dp))
                Box(Modifier.weight(1f)) {
                    if (query.isEmpty()) PsiText("Search ${all.size} ${if (private) "private " else ""}tabs", color = c.ink2)
                    BasicTextField(query, { query = it }, singleLine = true, cursorBrush = SolidColor(c.acc),
                        textStyle = TextStyle(color = c.ink, fontSize = 13.sp), modifier = Modifier.fillMaxWidth(),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { b.hideKeyboard() }))
                }
            }
            LazyVerticalGrid(
                GridCells.Fixed(2), state = grid,
                modifier = Modifier.weight(1f).testTag("tabGrid").then(if (query.isBlank()) drag.gesture(private) else Modifier),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = m.height + 40.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(tabs, key = { it.id }) { tab ->
                    val lifted = drag.id == tab.id
                    // Remaining cards glide into the gap instead of jumping in one heavy frame. The card
                    // you're dragging follows your finger instead.
                    Box(Modifier.animateItem(fadeInSpec = null, fadeOutSpec = null, placementSpec = if (lifted) null else phiIn(320))
                        .zIndex(if (lifted) 1f else 0f)
                        .graphicsLayer {
                            if (lifted) { translationX = drag.delta.x; translationY = drag.delta.y; scaleX = 1.04f; scaleY = 1.04f; shadowElevation = 18f }
                        }) {
                        TabCard(b, tab, current = tab.id == b.store.currentId(private),
                            liftedNow = { drag.isLifted(tab.id) })
                    }
                }
            }
        }
        if (all.isEmpty() && !(private && b.lock.locked)) Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(if (private) PsiIcons.Mask else PsiIcons.Tabs, null, tint = c.ink2, modifier = Modifier.size(36.dp))
            Spacer(Modifier.height(10.dp))
            PsiText(if (private) "No private tabs" else "No tabs", size = 26.sp, family = SerifDisplay)
        }
        Column(Modifier.align(Alignment.BottomCenter).windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = BarLift)) {
            UndoPill(b, Modifier.align(Alignment.CenterHorizontally))
            Spacer(Modifier.height(10.dp))
            TabsBar(b, m)
        }
    }
}

@Composable
private fun TabsBar(b: Browser, m: BarMetrics) {
    val c = LocalPsi.current
    val private = b.store.inPrivate
    var dragX by remember { mutableStateOf(0f) }
    Row(Modifier.padding(horizontal = m.side).fillMaxWidth().height(m.height)
        .glass(c.glass, c.edge, RoundedCornerShape(50))
        .pointerInput(Unit) {
            // Swipe along the bar to move between your tabs and private tabs.
            detectHorizontalDragGestures(onDragEnd = {
                if (dragX < -120 && !b.store.inPrivate) b.switchSpace(true)
                if (dragX > 120 && b.store.inPrivate) b.switchSpace(false)
                dragX = 0f
            }) { ch, d -> ch.consume(); dragX += d }
        }
        .padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        if (private) BurnButton(b, m.button, m.icon)
        else PsiIconButton(PsiIcons.Dots, "Tab options", m.button, m.icon) { b.actionsFrom = Overlay.TABS; b.overlay = Overlay.TAB_ACTIONS }
        Row(Modifier.weight(1f).height(m.address + 2.dp).background(c.fill, RoundedCornerShape(50)).padding(3.dp)) {
            Seg(PsiIcons.Tabs, b.store.normal.size.toString(), !private, "Your tabs", Modifier.weight(1f)) { if (private) b.switchSpace(false) }
            Seg(PsiIcons.Mask, if (b.lock.locked) "" else b.store.private.size.toString(), private, "Private tabs", Modifier.weight(1f)) { if (!private) b.switchSpace(true) }
        }
        PsiIconButton(PsiIcons.Plus, if (private) "New private tab" else "New tab", m.button, m.icon) { b.openNew(private) }
    }
}

@Composable
private fun Seg(icon: androidx.compose.ui.graphics.vector.ImageVector, count: String, on: Boolean, label: String,
                modifier: Modifier, onClick: () -> Unit) {
    val c = LocalPsi.current
    Row(modifier.fillMaxSize().clip(RoundedCornerShape(50)).background(if (on) c.sel else Color.Transparent)
        .semantics { contentDescription = label }.clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = if (on) c.ink else c.ink2, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(6.dp))
        PsiText(count, size = 12.sp, weight = FontWeight.SemiBold, color = if (on) c.ink else c.ink2)
    }
}

@Composable
private fun TabCard(b: Browser, tab: Tab, current: Boolean, liftedNow: () -> Boolean = { false }) {
    val c = LocalPsi.current
    val scope = rememberCoroutineScope()
    val offset = remember(tab.id) { Animatable(0f) }
    var thumb by remember(tab.id) { mutableStateOf<Bitmap?>(b.thumbs.cached(tab)) }
    LaunchedEffect(tab.id, tab.thumbVersion) { b.thumbs.load(tab) { thumb = it } }
    val shape = RoundedCornerShape(20.dp)
    Column(
        Modifier.height(150.dp)
            .graphicsLayer {
                translationX = offset.value
                // Fades only while being swiped away; at rest every card is opaque.
                alpha = (1f - kotlin.math.abs(offset.value) / (size.width * 1.1f)).coerceIn(0f, 1f)
            }
            // The design's current-tab outline: 2 px, 2 px outside the card, so every card stays the same size.
            .then(if (current) Modifier.drawBehind {
                val o = 3.dp.toPx(); val w = 2.dp.toPx()
                drawRoundRect(c.acc, topLeft = androidx.compose.ui.geometry.Offset(-o, -o),
                    size = androidx.compose.ui.geometry.Size(size.width + 2 * o, size.height + 2 * o),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(22.dp.toPx() + w), style = androidx.compose.ui.graphics.drawscope.Stroke(w))
            } else Modifier)
            .clip(shape).background(c.fill).border(1.dp, c.edge, shape)
            .testTag("tabCard")
            .semantics { contentDescription = "Tab ${tab.displayTitle}" }
            .clickable { b.overlay = Overlay.NONE; b.show(tab) }
            .pointerInput(tab.id) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        scope.launch {
                            if (liftedNow()) { offset.snapTo(0f); return@launch }
                            if (kotlin.math.abs(offset.value) > size.width * 0.35f) {
                                offset.animateTo(if (offset.value > 0) size.width * 1.2f else -size.width * 1.2f)
                                b.close(tab)
                            } else offset.animateTo(0f)
                        }
                    },
                ) { ch, d -> if (liftedNow()) return@detectHorizontalDragGestures; ch.consume(); scope.launch { offset.snapTo(offset.value + d) } }
            },
    ) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val t = thumb
            if (t != null) Image(t.asImageBitmap(), null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter,
                modifier = Modifier.fillMaxSize())
            else Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(siteColor(tab.host).copy(alpha = 0.35f), c.fill))))
            if (!tab.live && !current) Box(Modifier.fillMaxSize().background(c.glassSolid.copy(alpha = 0.25f)))
            if (tab.playing) Box(Modifier.align(Alignment.TopEnd).padding(8.dp).size(22.dp).background(Color(0xFF1A1A1C), CircleShape),
                contentAlignment = Alignment.Center) { Icon(PsiIcons.Pip, null, tint = Color.White, modifier = Modifier.size(12.dp)) }
        }
        Row(Modifier.fillMaxWidth().height(32.dp).background(c.glassSolid).padding(start = 9.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            if (tab.isNewTab) Box(Modifier.size(15.dp).background(c.fill2, CircleShape)) else SiteIcon(b, tab.host, 15.dp, tab.private)
            Spacer(Modifier.width(6.dp))
            PsiText(tab.displayTitle, size = 11.sp, weight = FontWeight.Medium, modifier = Modifier.weight(1f))
            PsiIconButton(PsiIcons.Close, "Close ${tab.displayTitle}", 24.dp, 13.dp, tint = c.ink2) { b.close(tab) }
        }
    }
}

@Composable
fun UndoPill(b: Browser, modifier: Modifier = Modifier) {
    val c = LocalPsi.current
    val u = b.undo ?: return
    Row(modifier.height(36.dp).glass(c.glassSolid, c.edge, RoundedCornerShape(50)).testTag("undo")
        .clickable { b.undoClose() }.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        PsiText("Closed ${u.tab.displayTitle.take(24)}", size = 12.5.sp, modifier = Modifier.widthIn(max = 190.dp))
        Spacer(Modifier.width(12.dp))
        PsiText("Undo", size = 12.5.sp, weight = FontWeight.SemiBold, color = c.acc)
    }
}


/**
 * Long-press a card, then drag it to a new place. Swaps happen as the dragged card's centre crosses
 * another card; the grid scrolls when you hold it near the top or bottom.
 */
private class CardDrag(val b: Browser, val grid: androidx.compose.foundation.lazy.grid.LazyGridState,
                       val scope: kotlinx.coroutines.CoroutineScope, val lifted: () -> Unit) {
    var id by mutableStateOf<String?>(null)
    var delta by mutableStateOf(androidx.compose.ui.geometry.Offset.Zero)
    private var scrollJob: kotlinx.coroutines.Job? = null

    /**
     * One gesture for the whole grid, so reordering (which moves cards between slots) never interrupts it.
     * It watches touches before the cards do; once a card is lifted it takes the touch, so the card's own
     * swipe-to-close and tap never see the drag.
     */
    fun gesture(private: Boolean): Modifier = Modifier.pointerInput(private) {
        val P = androidx.compose.ui.input.pointer.PointerEventPass.Initial
        val hold = viewConfiguration.longPressTimeoutMillis
        kotlinx.coroutines.coroutineScope {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false, pass = P)
                val hit = grid.layoutInfo.visibleItemsInfo.firstOrNull {
                    down.position.x in it.offset.x.toFloat()..(it.offset.x + it.size.width).toFloat() &&
                        down.position.y in it.offset.y.toFloat()..(it.offset.y + it.size.height).toFloat()
                }
                // Lift the card (and tick) once it has been held still for the long-press time.
                var stillDown = true
                val timer = launch { kotlinx.coroutines.delay(hold); if (stillDown && hit != null) { id = hit.key as? String; delta = androidx.compose.ui.geometry.Offset.Zero; lifted() } }
                try {
                    // Until lifted: moving first (a scroll or a swipe) or letting go leaves the touch to the grid and cards.
                    while (id == null) {
                        val c = awaitPointerEvent(P).changes.firstOrNull { it.id == down.id } ?: return@awaitEachGesture
                        val held = c.uptimeMillis - down.uptimeMillis >= hold
                        if (held && hit != null && id == null) { id = hit.key as? String; delta = androidx.compose.ui.geometry.Offset.Zero; lifted() }
                        if (id != null) break
                        if (!c.pressed || (c.position - down.position).getDistance() > viewConfiguration.touchSlop) return@awaitEachGesture
                    }
                    // Lifted: this gesture owns the touch from here.
                    while (true) {
                        val c = awaitPointerEvent(P).changes.firstOrNull { it.id == down.id } ?: break
                        c.consume()
                        if (!c.pressed) break
                        delta += c.position - c.previousPosition
                        swapIfOver(private); edgeScroll()
                    }
                } finally {
                    stillDown = false; timer.cancel()
                    if (id != null) end()
                }
            }
        }
    }

    private fun end() { endedId = id; endedAt = android.os.SystemClock.uptimeMillis(); id = null; delta = androidx.compose.ui.geometry.Offset.Zero; scrollJob?.cancel() }

    // The release ends both this gesture and the card's swipe-to-close; the swipe must still see it was a drag.
    private var endedId: String? = null
    private var endedAt = 0L
    fun isLifted(tabId: String) = id == tabId || (endedId == tabId && android.os.SystemClock.uptimeMillis() - endedAt < 400)

    private fun swapIfOver(private: Boolean) {
        val me = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id } ?: return
        val cx = me.offset.x + me.size.width / 2f + delta.x; val cy = me.offset.y + me.size.height / 2f + delta.y
        val over = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key != id &&
            cx in it.offset.x.toFloat()..(it.offset.x + it.size.width).toFloat() && cy in it.offset.y.toFloat()..(it.offset.y + it.size.height).toFloat() } ?: return
        b.store.move(private, me.index, over.index)
        // The card moves to the other's slot; keep it under the finger.
        delta += androidx.compose.ui.geometry.Offset((me.offset.x - over.offset.x).toFloat(), (me.offset.y - over.offset.y).toFloat())
    }

    private fun edgeScroll() {
        val me = grid.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id } ?: return
        val cy = me.offset.y + me.size.height / 2f + delta.y
        val h = grid.layoutInfo.viewportEndOffset
        val step = when { cy < h * 0.12f -> -18f; cy > h * 0.82f -> 18f; else -> 0f }
        scrollJob?.cancel()
        if (step != 0f) scrollJob = scope.launch {
            while (true) { val used = grid.scrollBy(step); delta += androidx.compose.ui.geometry.Offset(0f, used); kotlinx.coroutines.delay(16) }
        }
    }
}
