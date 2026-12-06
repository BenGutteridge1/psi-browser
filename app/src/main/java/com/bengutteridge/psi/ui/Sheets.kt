package com.bengutteridge.psi.ui

import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.foundation.gestures.draggable
import androidx.compose.ui.input.nestedscroll.nestedScroll
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.bengutteridge.psi.MainActivity
import com.bengutteridge.psi.PsiApp
import com.bengutteridge.psi.core.BarMetrics
import com.bengutteridge.psi.core.LocalPsi
import com.bengutteridge.psi.tabs.Tab

/** A sheet that floats above the bottom edge, closed by tapping outside or Android back. */
@Composable
fun FloatingSheet(b: Browser, tag: String, lift: Dp = 0.dp, content: @Composable () -> Unit) {
    val c = LocalPsi.current
    // Pull down to dismiss: on the handle or any part that doesn't scroll, and on a list once it's at its top.
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val drag = androidx.compose.runtime.remember { androidx.compose.animation.core.Animatable(0f) }
    var height by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(1) }
    fun settle(velocity: Float) {
        scope.launch {
            if (drag.value > height / 3f || (velocity > 1400f && drag.value > 0f)) {
                drag.animateTo(height.toFloat() * 1.2f, androidx.compose.animation.core.tween(180)); b.closeOverlay()
            } else drag.animateTo(0f, androidx.compose.animation.core.spring(dampingRatio = 0.8f, stiffness = 500f))
        }
    }
    val nested = androidx.compose.runtime.remember {
        object : androidx.compose.ui.input.nestedscroll.NestedScrollConnection {
            override fun onPreScroll(available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                // Pushing back up while the sheet is pulled down moves the sheet first.
                if (available.y < 0 && drag.value > 0f) {
                    val used = maxOf(available.y, -drag.value); scope.launch { drag.snapTo(drag.value + used) }
                    return androidx.compose.ui.geometry.Offset(0f, used)
                }
                return androidx.compose.ui.geometry.Offset.Zero
            }
            override fun onPostScroll(consumed: androidx.compose.ui.geometry.Offset, available: androidx.compose.ui.geometry.Offset, source: androidx.compose.ui.input.nestedscroll.NestedScrollSource): androidx.compose.ui.geometry.Offset {
                if (available.y > 0 && source == androidx.compose.ui.input.nestedscroll.NestedScrollSource.UserInput) {
                    scope.launch { drag.snapTo(drag.value + available.y) }
                    return androidx.compose.ui.geometry.Offset(0f, available.y)
                }
                return androidx.compose.ui.geometry.Offset.Zero
            }
            override suspend fun onPreFling(available: androidx.compose.ui.unit.Velocity): androidx.compose.ui.unit.Velocity {
                if (drag.value > 0f) { settle(available.y); return available }
                return androidx.compose.ui.unit.Velocity.Zero
            }
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f * (1f - (drag.value / height).coerceIn(0f, 1f))))
        .pointerInput(Unit) { detectTapGestures { b.closeOverlay() } }) {
        // With the dock showing, the sheet rests just above it and lines up with its edges.
        val dock = LocalDock.current
        // A sheet with a text field rises above the keyboard while it's up.
        val ime = WindowInsets.ime.asPaddingValues().calculateBottomPadding()
        Column(Modifier.align(Alignment.BottomCenter).sheetMotion()
            .then(if (dock > 0.dp) Modifier.padding(start = 10.dp, end = 10.dp, bottom = maxOf(dock + 8.dp + lift, ime + 8.dp)) else
                Modifier.windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)).padding(start = 8.dp, end = 8.dp, top = 10.dp, bottom = 10.dp + lift))
            .fillMaxWidth()
            .onSizeChanged { height = it.height.coerceAtLeast(1) }
            .offset { androidx.compose.ui.unit.IntOffset(0, drag.value.toInt().coerceAtLeast(0)) }
            .glass(c.glassSolid, c.edge, RoundedCornerShape(30.dp))
            .pointerInput(Unit) { detectTapGestures { } }
            .nestedScroll(nested)
            .draggable(
                state = androidx.compose.foundation.gestures.rememberDraggableState { d -> scope.launch { drag.snapTo((drag.value + d).coerceAtLeast(0f)) } },
                orientation = androidx.compose.foundation.gestures.Orientation.Vertical,
                onDragStopped = { v -> settle(v) },
            )
            .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 14.dp).testTag(tag)) {
            Box(Modifier.align(Alignment.CenterHorizontally).size(36.dp, 4.dp).background(c.ink3, RoundedCornerShape(2.dp)))
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
fun MenuSheet(b: Browser) {
    val c = LocalPsi.current
    val tab = b.current
    val ctx = LocalContext.current
    val page = tab != null && !tab.isNewTab
    FloatingSheet(b, "menuSheet") {
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            PsiIconButton(PsiIcons.Back, "Back", 40.dp, 21.dp, enabled = tab?.canGoBack == true,
                onLongClick = { b.overlay = Overlay.NAV_HISTORY }) { b.goBack(); b.overlay = Overlay.NONE }
            PsiIconButton(PsiIcons.Forward, "Forward", 40.dp, 21.dp, enabled = tab?.canGoForward == true) { b.goForward(); b.overlay = Overlay.NONE }
            PsiIconButton(PsiIcons.Reload, "Reload", 40.dp, 21.dp, enabled = page) { b.reload(); b.overlay = Overlay.NONE }
            val marked = b.history.isBookmarked(tab?.url)
            PsiIconButton(if (marked) PsiIcons.BookmarkOn else PsiIcons.Bookmark, if (marked) "Remove bookmark" else "Bookmark",
                40.dp, 21.dp, enabled = page, tint = if (marked) c.acc else c.ink) {
                tab?.url?.let { b.history.toggleBookmark(it, tab.title) }
            }
            PsiIconButton(PsiIcons.Share, "Share", 40.dp, 21.dp, enabled = page) { b.share(); b.overlay = Overlay.NONE }
            // Phi+ tab bridge, beside Share: shown while it's on in Settings. Private tabs stay on the phone.
            if (b.settings.bridgeEnabled) PsiIconButton(PsiIcons.Laptop, "Send to Mac", 40.dp, 21.dp,
                enabled = !b.bridge.isPaired || (page && tab?.private != true)) { b.overlay = Overlay.BRIDGE }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(c.edge))
        if (page) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).clickable { b.overlay = Overlay.SHIELD }
            .padding(horizontal = 4.dp, vertical = 12.dp).testTag("menuSite"), verticalAlignment = Alignment.CenterVertically) {
            SiteIcon(b, tab!!.host, 36.dp, tab.private)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                PsiText(tab.host, weight = FontWeight.SemiBold)
                PsiText((if (tab.secure) "Encrypted" else "Not encrypted") + " · ${tab.trackersBlocked} trackers blocked",
                    size = 11.5.sp, color = if (tab.secure) c.ink2 else c.warn)
            }
        } else Spacer(Modifier.height(12.dp))
        val labels = b.settings.menuLabels
        val items = listOf(
            MenuItem(PsiIcons.Find, "Find", page) { b.overlay = Overlay.NONE; b.findOpen = true },
            MenuItem(PsiIcons.Reader, "Reader", page && (tab!!.readerable || tab.reader), on = tab?.reader == true) { b.toggleReader() },
            MenuItem(PsiIcons.Translate, if (tab?.translated == true) "Original" else "Translate", page, on = tab?.translated == true) { b.translatePage() },
            MenuItem(PsiIcons.Desktop, "Desktop", page, on = tab?.desktop == true) { b.setDesktop(!(tab?.desktop ?: false)); b.overlay = Overlay.NONE },
            MenuItem(PsiIcons.Download, "Downloads", true) { b.overlay = Overlay.DOWNLOADS },
            MenuItem(PsiIcons.History, "History", true) { b.overlay = Overlay.HISTORY },
            MenuItem(PsiIcons.Library, "Bookmarks", true) { b.overlay = Overlay.BOOKMARKS },
            MenuItem(PsiIcons.Key, "Bitwarden", true) {
                b.overlay = Overlay.NONE
                if ((ctx.applicationContext as PsiApp).bitwarden.extension != null) (ctx.applicationContext as PsiApp).bitwarden.click() else b.openPasswordApp()
            },
            if (tab?.private == true) MenuItem(PsiIcons.Onion, if (tab.host in b.settings.privateDirectSites) "Use Tor here" else "Faster here", page,
                on = tab.host in b.settings.privateDirectSites) { b.setDirectSite(tab.host, tab.host !in b.settings.privateDirectSites); b.overlay = Overlay.NONE }
            else MenuItem(PsiIcons.AddHome, "Home screen", page) { addToHomeScreen(ctx, tab!!); b.overlay = Overlay.NONE },
            MenuItem(PsiIcons.Pip, "Float video", b.video() != null) { b.overlay = Overlay.NONE; b.pipHost?.enterPip() },
            MenuItem(PsiIcons.Mask, "Private", true) { b.openNew(true) },
            MenuItem(PsiIcons.Sliders, "Settings", true) { b.overlay = Overlay.SETTINGS },
        )
        items.chunked(4).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { it.Draw(labels, Modifier.weight(1f)) { msg -> b.say(msg) } }
            }
        }
    }
}

private class MenuItem(val icon: ImageVector, val label: String, val enabled: Boolean, val on: Boolean = false, val action: () -> Unit) {
    @Composable
    fun Draw(labels: Boolean, modifier: Modifier, say: (String) -> Unit) {
        val c = LocalPsi.current
        Column(modifier.clip(RoundedCornerShape(16.dp)).background(if (on) c.acc.copy(alpha = 0.26f) else c.fill)
            .clickable { if (enabled) action() else say(if (label == "Reader") "Reader view isn't available for this page" else "$label isn't available here") }
            .padding(vertical = if (labels) 9.dp else 13.dp).testTag("menu_$label"),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, label, tint = if (enabled) c.ink else c.ink3, modifier = Modifier.size(21.dp))
            if (labels) { Spacer(Modifier.height(5.dp)); PsiText(label, size = 10.5.sp, color = if (enabled) c.ink2 else c.ink3) }
        }
    }
}

private fun addToHomeScreen(ctx: Context, tab: Tab) {
    val url = tab.url ?: return
    val size = 192
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    Canvas(bmp).apply {
        drawColor(siteColor(tab.host).toArgb())
        drawText(siteLetter(tab.host), size / 2f, size * 0.64f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; textSize = size * 0.5f; textAlign = Paint.Align.CENTER })
    }
    val info = ShortcutInfoCompat.Builder(ctx, "site-${url.hashCode()}")
        .setShortLabel(tab.displayTitle.take(24))
        .setIcon(IconCompat.createWithAdaptiveBitmap(bmp))
        .setIntent(Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url), ctx, MainActivity::class.java))
        .build()
    ShortcutManagerCompat.requestPinShortcut(ctx, info, null)
}

/** Small action menus on long press (tabs button, address). */
@Composable
fun ActionMenu(b: Browser, items: List<Pair<String, () -> Unit>>, back: Overlay = Overlay.NONE) {
    // From the tab overview: clear of its bottom bar (tab count, normal/private switch).
    FloatingSheet(b, "actionMenu", lift = if (back == Overlay.TABS) 22.dp else 0.dp) {
        items.forEach { (label, act) ->
            Box(Modifier.fillMaxWidth().clickable { b.overlay = back; act() }.padding(horizontal = 10.dp, vertical = 13.dp)) {
                PsiText(label, size = 14.sp)
            }
        }
    }
}

fun tabActions(b: Browser) = buildList<Pair<String, () -> Unit>> {
    // From the tab overview, every action keeps you in the overview.
    val stay = b.actionsFrom == Overlay.TABS
    val back = { if (stay) b.overlay = Overlay.TABS }
    add("New tab" to { b.openNew(false); back() })
    add("New private tab" to { b.openNew(true); back() })
    b.current?.let { t -> add("Close this tab" to { b.close(t) }) }
    add("Close all ${if (b.store.inPrivate) "private " else ""}tabs" to { val p = b.store.inPrivate; b.closeAll(p); if (p && !stay) b.openNew(true) })
}

fun addressActions(b: Browser, ctx: Context) = buildList<Pair<String, () -> Unit>> {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    b.current?.url?.let { url -> add("Copy link" to { cm.setPrimaryClip(ClipData.newPlainText("Link", url)); b.say("Link copied") }) }
    add("Paste and go" to { cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.takeIf { it.isNotBlank() }?.let { b.navigate(it, b.store.inPrivate) } })
    b.current?.url?.let { add("Share" to { b.share() }) }
}

/** History, bookmarks, or the current tab's back/forward list. */
@Composable
fun ListSheet(b: Browser, kind: Overlay) {
    val c = LocalPsi.current
    FloatingSheet(b, "listSheet") {
        val title = when (kind) { Overlay.HISTORY -> "History"; Overlay.BOOKMARKS -> "Bookmarks"; else -> "This tab's pages" }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 6.dp)) {
            PsiText(title, size = 26.sp, family = SerifDisplay, modifier = Modifier.weight(1f))
            if (kind == Overlay.HISTORY) PsiText("Clear", size = 13.sp, color = c.acc, modifier = Modifier.clickable { b.history.clear(); b.overlay = Overlay.NONE })
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            when (kind) {
                Overlay.NAV_HISTORY -> {
                    val (list, cur) = b.current?.let { b.navHistory[it.id] } ?: (emptyList<org.mozilla.geckoview.GeckoSession.HistoryDelegate.HistoryItem>() to -1)
                    items(list.indices.reversed().toList()) { i ->
                        val item = list[i]
                        EntryRow(b, item.title.ifBlank { item.uri }, Tab.hostOf(item.uri), bold = i == cur) { b.goToHistory(i) }
                    }
                }
                Overlay.BOOKMARKS -> items(b.history.bookmarks.toList()) { e ->
                    EntryRow(b, e.title ?: e.url, Tab.hostOf(e.url)) { b.navigate(e.url, b.store.inPrivate) }
                }
                else -> items(b.history.all().take(300)) { e ->
                    EntryRow(b, e.title ?: e.url, Tab.hostOf(e.url)) { b.navigate(e.url, false) }
                }
            }
        }
    }
}

@Composable
private fun EntryRow(b: Browser, title: String, sub: String, bold: Boolean = false, onClick: () -> Unit) {
    val c = LocalPsi.current
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
        SiteIcon(b, sub, 26.dp, b.store.inPrivate)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            PsiText(title, size = 13.sp, weight = if (bold) FontWeight.Bold else FontWeight.Normal)
            PsiText(sub, size = 11.sp, color = c.ink2)
        }
    }
}

/** Find in page, floating above the bar. */
@Composable
fun BoxScope.FindBar(b: Browser, @Suppress("UNUSED_PARAMETER") barM: BarMetrics) {
    val c = LocalPsi.current
    // Follows the size setting like the rest of Psi (only the toolbar keeps fixed sizes).
    val m = com.bengutteridge.psi.core.scaledBarMetrics(b.settings.barSize)
    var q by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Row(Modifier.align(Alignment.BottomCenter).imePadding().windowInsetsPadding(WindowInsets.navigationBars)
        .padding(start = m.side, end = m.side, bottom = BarLift).fillMaxWidth().height(m.height)
        .glass(c.glassSolid, c.edge, RoundedCornerShape(50)).padding(horizontal = 6.dp).testTag("findBar"),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).padding(horizontal = 10.dp)) {
            if (q.isEmpty()) PsiText("Find in page", size = m.text.sp, color = c.ink2)
            BasicTextField(q, { q = it; b.find(it) }, singleLine = true, cursorBrush = SolidColor(c.acc),
                textStyle = TextStyle(color = c.ink, fontSize = m.text.sp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { b.find(q, next = true); b.hideKeyboard() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus))
        }
        PsiText(b.findResult, size = 11.sp, color = c.ink2)
        PsiIconButton(PsiIcons.ChevronDown, "Next match", m.button, m.icon) { b.find(q, next = true) }
        PsiIconButton(PsiIcons.Close, "Close find", m.button, m.icon) { b.closeFind() }
    }
}

/** Downloads from normal tabs (private ones are never listed). */
@Composable
fun DownloadsSheet(b: Browser) {
    val c = LocalPsi.current
    FloatingSheet(b, "downloadsSheet") {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 6.dp)) {
            PsiText("Downloads", size = 26.sp, family = SerifDisplay, modifier = Modifier.weight(1f))
            if (b.downloads.list.any { it.status != "running" }) PsiText("Clear", size = 13.sp, color = c.acc, modifier = Modifier.clickable { b.downloads.clear() })
        }
        Spacer(Modifier.height(8.dp))
        if (b.downloads.list.isEmpty()) PsiText("Nothing downloaded yet. Private tabs' downloads aren't listed here.", size = 12.sp, color = c.ink2,
            maxLines = 3, modifier = Modifier.padding(horizontal = 8.dp, vertical = 14.dp))
        LazyColumn(Modifier.heightIn(max = 420.dp)) {
            items(b.downloads.list.toList(), key = { it.id }) { d ->
                Row(Modifier.fillMaxWidth().clickable(enabled = d.status == "done") { b.openDownload(d) }.padding(horizontal = 8.dp, vertical = 9.dp).testTag("download_${d.name}"),
                    verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(34.dp).background(c.fill, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                        Icon(PsiIcons.Download, null, tint = if (d.status == "done") c.acc else c.ink2, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        PsiText(d.name, size = 13.sp)
                        val sub = when (d.status) {
                            "running" -> if (d.total > 0) "${sizeText(d.done)} of ${sizeText(d.total)}" else sizeText(d.done)
                            "done" -> sizeText(d.done)
                            "cancelled" -> "Cancelled"
                            else -> "Didn't finish"
                        }
                        PsiText(sub, size = 11.sp, color = if (d.status == "failed") c.warn else c.ink2)
                        if (d.status == "running") {
                            val p = if (d.total > 0) (d.done.toFloat() / d.total).coerceIn(0f, 1f) else 0f
                            Box(Modifier.padding(top = 5.dp).fillMaxWidth().height(3.dp).background(c.fill2, RoundedCornerShape(2.dp))) {
                                Box(Modifier.fillMaxWidth(if (d.total > 0) p else 0.3f).height(3.dp).background(c.acc, RoundedCornerShape(2.dp)))
                            }
                        }
                    }
                    PsiIconButton(PsiIcons.Close, if (d.status == "running") "Cancel ${d.name}" else "Remove ${d.name} from the list", 34.dp, 16.dp, tint = c.ink2) { b.downloads.remove(d) }
                }
            }
        }
    }
}

fun sizeText(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "%.0f KB".format(bytes / 1024.0)
    bytes < 1024L * 1024 * 1024 -> "%.1f MB".format(bytes / 1048576.0)
    else -> "%.2f GB".format(bytes / 1073741824.0)
}
