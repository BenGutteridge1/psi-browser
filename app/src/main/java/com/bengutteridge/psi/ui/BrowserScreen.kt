package com.bengutteridge.psi.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.clickable
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.bengutteridge.psi.core.AppTheme
import com.bengutteridge.psi.core.LocalPsi
import com.bengutteridge.psi.core.Presets
import com.bengutteridge.psi.core.barMetrics
import com.bengutteridge.psi.core.psiColors
import org.mozilla.geckoview.GeckoView

@Composable
fun BrowserScreen(b: Browser, geckoView: GeckoView) {
    val s = b.settings
    val dark = when (s.theme) { AppTheme.DARK -> true; AppTheme.LIGHT -> false; AppTheme.SYSTEM -> isSystemInDarkTheme() }
    val colors = psiColors(Presets[s.preset.coerceIn(0, Presets.lastIndex)], dark, private = b.store.inPrivate)
    val m = barMetrics(s.barSize)
    val tab = b.current
    val newTab = tab?.isNewTab != false
    val collapsed = b.barCollapsed && !newTab

    // The dock: docked along the bottom edge. Typing on a page lifts it above the keyboard (design screen 13).
    val density = LocalDensity.current
    val navInset = WindowInsets.navigationBars.getBottom(density)
    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
    val imeUp = WindowInsets.isImeVisible
    val typing = imeUp && b.overlay == Overlay.NONE && !b.findOpen && !b.fullscreen && !newTab
    val docked = s.dockedBar
    val dockFull = m.height + DockPad * 2
    // Docked and fully shown, the bar has its own strip: the page ends at its top edge, so nothing on the
    // page is ever behind it. Shrunk or typing, it floats over the page like the floating bar.
    val dockReserved = docked && !collapsed && !typing && !b.fullscreen && !b.pip
    LaunchedEffect(collapsed, m.height, navInset, b.fullscreen, b.pip, typing, docked) {
        with(density) {
            // The floating bar sits over the page rather than pushing it, so only the hidden height is reported.
            val clip = when {
                b.fullscreen || b.pip -> 0
                dockReserved -> 0                                     // the page already ends above the dock
                typing -> (m.height + BarLift).roundToPx()          // the page already ends at the keyboard
                collapsed -> (28.dp + BarLift).roundToPx() + navInset
                else -> (m.height + BarLift).roundToPx() + navInset
            }
            geckoView.setVerticalClipping(clip)
        }
    }
    // Where the bar's top edge is, for notes above it and (docked) for sheets resting on it.
    val navDp = with(density) { navInset.toDp() }
    val barTop = when { collapsed -> navDp + BarLift + 28.dp; docked && !typing -> dockFull + navDp; else -> navDp + BarLift + m.height }
    val dockHeight = if (docked && !collapsed && !typing) dockFull + navDp else 0.dp

    // Leaving a screen you type on (address, find, settings fields) never leaves the keyboard behind.
    var lastOverlay by remember { mutableStateOf(b.overlay) }
    LaunchedEffect(b.overlay, b.findOpen) {
        if (b.overlay != lastOverlay && lastOverlay in setOf(Overlay.ADDRESS, Overlay.SETTINGS, Overlay.TABS)) b.hideKeyboard()
        if (!b.findOpen && b.overlay == Overlay.NONE) b.hideKeyboard()
        lastOverlay = b.overlay
    }

    val indication = remember(colors.fill2) { PsiIndication(colors.fill2) }
    // Text selected on pages takes the theme's accent.
    LaunchedEffect(colors.acc) { b.app.core.setSelectionColor(colors.acc.toArgb()) }
    CompositionLocalProvider(LocalPsi provides colors, LocalDock provides dockHeight, androidx.compose.foundation.LocalIndication provides indication) {
        Box(Modifier.fillMaxSize().background(colors.groundBase)) {
            AndroidView({ geckoView }, Modifier.fillMaxSize()
                .then(if (b.fullscreen || b.pip) Modifier else Modifier.windowInsetsPadding(WindowInsets.statusBars))
                // Typing on a page: the page ends at the keyboard, so the field you're in stays in view.
                .then(if (typing) Modifier.imePadding() else Modifier)
                .then(if (dockReserved) Modifier.padding(bottom = dockFull + navDp) else Modifier))
            if (b.pip) { PipProgress(b); return@Box }  // the floating window shows the video and the design's inset progress bar
            val privateLocked = b.store.inPrivate && b.lock.locked
            if (privateLocked) Box(Modifier.fillMaxSize().background(colors.ground)) {
                RouteChip(b, Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars).padding(top = 14.dp))
                PrivateLockScreen(b)
            } else if (newTab) NewTabPage(b)
            SwipeShot(b)
            Prewarm(b, m)
            if (!b.fullscreen) ProgressLine(tab?.progress ?: 1f, Modifier.windowInsetsPadding(WindowInsets.statusBars))
            if (!b.fullscreen && tab?.isNewTab == false) PullIndicator(b)

            val showBar = !b.fullscreen && !b.findOpen && b.overlay != Overlay.TABS && !(b.overlay == Overlay.TAB_ACTIONS && b.actionsFrom == Overlay.TABS) && b.overlay != Overlay.SETTINGS && b.overlay != Overlay.ADDRESS
            // Notes that float above the dock: toasts, undo, Add to Psi.
            if (showBar) Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .then(if (typing) Modifier.imePadding().padding(bottom = m.height + BarLift + 10.dp) else Modifier.padding(bottom = barTop + 10.dp)),
                horizontalAlignment = Alignment.CenterHorizontally) {
                b.toast?.let { t ->
                    Box(Modifier.glass(colors.glassSolid, colors.edge, RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 9.dp)) {
                        PsiText(t, size = 12.5.sp)
                    }
                    Spacer(Modifier.height(10.dp))
                }
                if (b.overlay == Overlay.NONE) { UndoPill(b); if (b.undo != null) Spacer(Modifier.height(10.dp)) }
                // A web link an installed app owns: open it there instead.
                b.appOffer?.takeIf { it.tabId == tab?.id && b.overlay == Overlay.NONE }?.let { offer ->
                    Row(Modifier.glass(colors.glassSolid, colors.edge, RoundedCornerShape(50)).pressHighlight(RoundedCornerShape(50)) {
                            b.appOffer = null; b.openInApp(offer.uri, offer.pkg) }
                        .padding(horizontal = 14.dp, vertical = 9.dp).testTag("openInApp"), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Icon(PsiIcons.Share, null, tint = colors.acc, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(7.dp))
                        PsiText("Open in ${offer.label}", size = 12.5.sp, weight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(10.dp))
                }
                // On an add-on's page at addons.mozilla.org: Psi's own install button.
                b.amoAddon(tab)?.takeIf { b.overlay == Overlay.NONE && !privateLocked && tab?.private == false }?.let { slug ->
                    Row(Modifier.glass(colors.glassSolid, colors.edge, RoundedCornerShape(50)).pressHighlight(RoundedCornerShape(50)) { b.installFromAmo(slug) }
                        .padding(horizontal = 14.dp, vertical = 9.dp).testTag("addToPsi"), verticalAlignment = Alignment.CenterVertically) {
                        androidx.compose.material3.Icon(PsiIcons.Puzzle, null, tint = colors.acc, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(7.dp))
                        PsiText("Add to Psi", size = 12.5.sp, weight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    }
                    Spacer(Modifier.height(10.dp))
                }
            }
            // Floating: the bar sits under the sheets (they cover it). Docked: drawn after them (below).
            if (showBar && !docked) TheBar(b, m, typing = typing, docked = false, collapsed = collapsed, privateLocked = privateLocked)
            if (b.findOpen) FindBar(b, m)
            b.asks.firstOrNull { it.tab.id == b.current?.id }?.takeIf { b.overlay == Overlay.NONE && !b.fullscreen }?.let { PermissionPrompt(b, it, m) }
            b.selection?.takeIf { it.tab.id == b.current?.id && b.overlay == Overlay.NONE }?.let { SelectionBar(b, it) }
            val video = b.video()
            if (b.fullscreen && video?.fullscreen == true && !b.pip && !b.pipEntering) FullscreenVideo(b, video)

            val ctx = LocalContext.current
            OverlayHost(b, m, b.overlay)
            // Docked: drawn after the sheets, so they rise from behind it.
            if (showBar && docked) TheBar(b, m, typing = typing, docked = true, collapsed = collapsed, privateLocked = privateLocked)
            (b.app as com.bengutteridge.psi.PsiApp).extensions.asking.value?.let { ExtensionInstallPrompt(it) }
        }
    }
}

/** The page you swiped away from slides off in the swipe's direction, revealing the next tab. */
@Composable
private fun SwipeShot(b: Browser) {
    val shot = b.swipeShot ?: return
    val x = androidx.compose.runtime.remember(shot) { androidx.compose.animation.core.Animatable(0f) }
    var w by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(1) }
    LaunchedEffect(shot) {
        // The page view switches sessions right after this picture appears, which holds the main thread
        // for a frame or two. Start sliding only after that, so the pause falls on a still frame.
        repeat(2) { androidx.compose.runtime.withFrameNanos { } }
        x.animateTo(-shot.second.toFloat(), phiIn(300))
        if (b.swipeShot === shot) b.swipeShot = null
    }
    val image = androidx.compose.runtime.remember(shot) { shot.first.asImageBitmap() }
    // A thin gradient at the trailing edge instead of a full-screen shadow, which was costly to draw each frame.
    val edge = if (shot.second > 0) androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.Black.copy(alpha = 0.28f), Color.Transparent))
        else androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.28f)))
    Box(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).onSizeChanged { w = it.width }
        .graphicsLayer { translationX = x.value * w }) {
        androidx.compose.foundation.Image(image, null, Modifier.fillMaxSize(),
            contentScale = androidx.compose.ui.layout.ContentScale.FillBounds, alignment = Alignment.TopStart)
        Box(Modifier.align(if (shot.second > 0) Alignment.CenterEnd else Alignment.CenterStart).offset(x = if (shot.second > 0) 14.dp else (-14).dp)
            .width(14.dp).fillMaxHeight().background(edge))
    }
}

/**
 * Two seconds after start-up, opens and closes each sheet once through the real [OverlayHost],
 * off-screen (no accessibility, no input). The first real open otherwise pays for
 * class loading, first composition, the transition machinery and the GPU's first drawing programs,
 * which showed up as a 200+ ms stall the first time each sheet opened.
 */
@Composable
private fun Prewarm(b: Browser, m: com.bengutteridge.psi.core.BarMetrics) {
    var target by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(Overlay.NONE) }
    var running by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(2000)
        running = true
        for (o in listOf(Overlay.MENU, Overlay.TABS, Overlay.SETTINGS, Overlay.VIDEO_SETTINGS, Overlay.TAB_ACTIONS)) {
            if (b.overlay != Overlay.NONE) break // the user got there first
            target = o; kotlinx.coroutines.delay(380)
            target = Overlay.NONE; kotlinx.coroutines.delay(260)
        }
        running = false
    }
    if (!running) return
    // Composed and laid out far off-screen: nothing to see, nothing to touch, so taps during it go through.
    Box(Modifier.fillMaxSize().graphicsLayer { translationX = 100_000f }.clearAndSetSemantics { }) {
        OverlayHost(b, m, target)
    }
}

/** Shows [overlay] with Psi's transitions. Also used, invisibly, by [Prewarm] to run the same code once at start-up. */
@Composable
private fun OverlayHost(b: Browser, m: com.bengutteridge.psi.core.BarMetrics, overlay: Overlay) {
    val ctx = LocalContext.current
            // Overlays cross-fade their backdrops; each one's own parts slide or grow (sheetMotion/screenMotion).
            // The tab overview's ⋯ menu opens over the overview, which stays on screen beneath it.
            val overTabs = overlay == Overlay.TAB_ACTIONS && b.actionsFrom == Overlay.TABS
            androidx.compose.animation.AnimatedContent(
                targetState = if (overTabs) Overlay.TABS else overlay,
                transitionSpec = {
                    (androidx.compose.animation.fadeIn(phiIn(220)) togetherWith androidx.compose.animation.fadeOut(phiOut(170)))
                        .using(androidx.compose.animation.SizeTransform(clip = false))
                },
                label = "overlay",
            ) { ov ->
                CompositionLocalProvider(LocalOverlayScope provides this) {
                    when (ov) {
                        Overlay.ADDRESS -> AddressEntry(b, m)
                        Overlay.TABS -> TabsOverview(b, m)
                        Overlay.MENU -> MenuSheet(b)
                        Overlay.SETTINGS -> SettingsScreen(b)
                        Overlay.HISTORY, Overlay.BOOKMARKS, Overlay.NAV_HISTORY -> ListSheet(b, ov)
                        Overlay.DOWNLOADS -> DownloadsSheet(b)
                        Overlay.SHIELD -> ShieldSheet(b)
                        Overlay.EXTENSIONS -> ExtensionsSheet(b)
                        Overlay.SCAN -> QrScanner(b)
                        Overlay.BRIDGE -> BridgeSheet(b)
                        Overlay.NEWTAB_OPTIONS -> NewTabOptionsSheet(b)
                        Overlay.TAB_ACTIONS -> ActionMenu(b, tabActions(b), back = b.actionsFrom)
                        Overlay.ADDRESS_ACTIONS -> ActionMenu(b, addressActions(b, ctx))
                        Overlay.VIDEO_SETTINGS -> VideoSettingsSheet(b)
                        Overlay.NONE -> Box(Modifier.fillMaxSize())
                    }
                }
            }
            androidx.compose.animation.AnimatedVisibility(visible = overTabs,
                enter = androidx.compose.animation.fadeIn(phiIn(220)), exit = androidx.compose.animation.fadeOut(phiOut(170))) {
                CompositionLocalProvider(LocalOverlayScope provides this) { ActionMenu(b, tabActions(b), back = Overlay.TABS) }
            }
}

/** While the private space is locked: burn, switch back to your tabs, or unlock. */
@Composable
internal fun LockedBar(b: Browser, m: com.bengutteridge.psi.core.BarMetrics) {
    val c = LocalPsi.current
    androidx.compose.foundation.layout.Row(Modifier.fillMaxWidth().height(m.height).padding(horizontal = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        BurnButton(b, m.button, m.icon)
        Box(Modifier.weight(1f).height(m.address).background(c.fill, RoundedCornerShape(50))
            .clickable { b.switchSpace(false) }.semantics { contentDescription = "Back to your tabs" }, contentAlignment = Alignment.Center) {
            PsiText("Back to your tabs", size = m.text.sp, weight = androidx.compose.ui.text.font.FontWeight.Medium)
        }
        PsiIconButton(PsiIcons.Tabs, "All tabs", m.button, m.icon) { b.overlay = Overlay.TABS }
    }
}

/** Design screen 13: a thin progress line inset from the floating window's edges (14 and 10 of 184 × 104). */
@Composable
private fun BoxScope.PipProgress(b: Browser) {
    val v = b.video() ?: return
    var now by remember { mutableStateOf(v.now()) }
    LaunchedEffect(v) { while (true) { now = v.now(); kotlinx.coroutines.delay(250) } }
    if (v.d <= 0) return
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.matchParentSize()) {
        val side = maxWidth * (14f / 184f); val bottom = maxHeight * (10f / 104f); val h = maxHeight * (3f / 104f)
        Box(Modifier.align(Alignment.BottomCenter).padding(start = side, end = side, bottom = bottom).fillMaxWidth().height(h)
            .background(Color.White.copy(alpha = 0.3f), RoundedCornerShape(50))) {
            Box(Modifier.fillMaxWidth((now / v.d).toFloat().coerceIn(0f, 1f)).fillMaxHeight().background(Color.White, RoundedCornerShape(50)))
        }
    }
}

/** Pull down to reload: a Psi chip that follows the finger, turns as you pull, and spins while reloading. */
@Composable
private fun BoxScope.PullIndicator(b: Browser) {
    val c = LocalPsi.current
    val tab = b.current
    val target = when { b.pull < 0f -> 1f; else -> b.pull.coerceAtMost(1.25f) }
    val shown by androidx.compose.animation.core.animateFloatAsState(target, androidx.compose.animation.core.tween(if (b.pull == 0f) 260 else 60, easing = PhiEase), label = "pull")
    if (b.pull < 0f) LaunchedEffect(Unit) {
        // Spin until the page has started and finished loading again (at most 4 s).
        val start = System.currentTimeMillis()
        kotlinx.coroutines.delay(350)
        while (System.currentTimeMillis() - start < 4000 && (tab?.progress ?: 1f) < 1f) kotlinx.coroutines.delay(100)
        b.pull = 0f
    }
    if (shown <= 0.01f) return
    val spin = androidx.compose.animation.core.rememberInfiniteTransition(label = "spin")
    val turn by spin.animateFloat(0f, 360f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(700, easing = androidx.compose.animation.core.LinearEasing)), label = "turn")
    val ready = b.pull >= 1f || b.pull < 0f
    Box(Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars)
        .graphicsLayer { translationY = (shown * 64f - 30f).dp.toPx(); alpha = (shown * 1.6f).coerceAtMost(1f); val s = 0.7f + 0.3f * shown.coerceAtMost(1f); scaleX = s; scaleY = s }
        .size(38.dp).glass(c.glassSolid, c.edge, CircleShape, 6.dp).testTag("pullIndicator"), contentAlignment = Alignment.Center) {
        androidx.compose.material3.Icon(PsiIcons.Reload, "Reload", tint = if (ready) c.acc else c.ink2,
            modifier = Modifier.size(19.dp).graphicsLayer { rotationZ = if (b.pull < 0f) turn else shown * 300f })
    }
}

/** The bar in all its states: open (floating or docked), typing on a page, and tucked into the mini pill. */
@Composable
private fun BoxScope.TheBar(b: Browser, m: com.bengutteridge.psi.core.BarMetrics, typing: Boolean, docked: Boolean, collapsed: Boolean, privateLocked: Boolean) {
    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        androidx.compose.animation.AnimatedVisibility(!collapsed || privateLocked,
            enter = fadeIn(phiIn(260)) + slideInVertically(phiIn(320)) { it / 3 }, exit = fadeOut(phiOut(180)) + slideOutVertically(phiOut(220)) { it / 3 }) {
            BarShell(b, m, typing = typing, docked = docked) { LockedBar(b, m) }
        }
        androidx.compose.animation.AnimatedVisibility(collapsed && !privateLocked,
            modifier = Modifier.windowInsetsPadding(WindowInsets.navigationBars).padding(bottom = BarLift),
            enter = fadeIn(phiIn(260)) + scaleIn(phiIn(320), initialScale = 0.9f), exit = fadeOut(phiOut(180)) + scaleOut(phiOut(220), targetScale = 0.9f)) {
            MiniPill(b)
        }
    }
}
