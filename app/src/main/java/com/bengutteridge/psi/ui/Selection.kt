package com.bengutteridge.psi.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bengutteridge.psi.core.LocalPsi
import com.bengutteridge.psi.tabs.Tab
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.SelectionActionDelegate as Sel

/** A text selection in a page, waiting for Psi's selection bar. */
class PageSelection(val tab: Tab, val sel: Sel.Selection)

/**
 * Selected text gets Psi's own compact bar instead of Android's menu. Other apps' text actions
 * ("Read aloud" and the like) aren't offered, so selected text never goes to another app.
 */
class PsiSelection(private val b: Browser, private val tab: Tab) : Sel {
    override fun onShowActionRequest(session: GeckoSession, selection: Sel.Selection) {
        if (b.selection?.sel?.text != selection.text) b.selectionForeign = null
        b.selection = PageSelection(tab, selection)
    }

    override fun onHideAction(session: GeckoSession, reason: Int) {
        if (b.selection?.tab === tab) b.selection = null
    }
}

@Composable
fun BoxScope.SelectionBar(b: Browser, s: PageSelection) {
    val c = LocalPsi.current
    val density = LocalDensity.current
    val view = LocalView.current
    val sel = s.sel
    val editable = sel.flags and Sel.FLAG_IS_EDITABLE != 0
    val collapsed = sel.flags and Sel.FLAG_IS_COLLAPSED != 0
    val password = sel.flags and Sel.FLAG_IS_PASSWORD != 0
    val items = buildList<Pair<String, () -> Unit>> {
        if (sel.isActionAvailable(Sel.ACTION_CUT) && !password) add("Cut" to { sel.cut() })
        if (sel.isActionAvailable(Sel.ACTION_COPY) && !password) add("Copy" to { sel.copy() })
        if (sel.isActionAvailable(Sel.ACTION_PASTE)) add("Paste" to { sel.paste() })
        if (sel.isActionAvailable(Sel.ACTION_SELECT_ALL)) add("All" to { sel.selectAll() })
        if (!collapsed && !password && sel.text.isNotBlank()) add("Translate" to {
            if (!b.videos.pageCmd(s.tab, "translateSelection")) b.say("Translate isn't available on this page")
            b.selection = null
        })
    }
    if (items.isEmpty()) return
    var w by remember { mutableIntStateOf(0) }
    var h by remember { mutableIntStateOf(0) }
    val appear = remember(s) { Animatable(0f) }
    LaunchedEffect(s) { appear.animateTo(1f, tween(220, easing = PhiEase)) }
    // The selection's rect is in screen pixels; this box starts at the window's top-left.
    val origin = IntArray(2).also { view.getLocationOnScreen(it) }
    val r = sel.screenRect ?: return
    val gap = with(density) { 8.dp.roundToPx() }
    val handles = with(density) { 30.dp.roundToPx() }
    val top = (r.top - origin[1]).toInt()
    val y = if (top - gap - h > with(density) { 40.dp.roundToPx() }) top - gap - h else (r.bottom - origin[1]).toInt() + handles
    val x = ((r.centerX() - origin[0]) - w / 2f).toInt().coerceIn(gap, (view.width - w - gap).coerceAtLeast(gap))
    Row(
        Modifier.align(Alignment.TopStart).offset { IntOffset(x, y) }
            .onSizeChanged { w = it.width; h = it.height }
            .graphicsLayer { alpha = appear.value; scaleX = 0.94f + 0.06f * appear.value; scaleY = scaleX }
            .glass(c.glassSolid, c.edge, RoundedCornerShape(50), 6.dp)
            .height(26.dp).padding(horizontal = 2.dp)
            .testTag("selectionBar"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val foreign = b.selectionForeign
        items.forEach { (label, act) ->
            val accent = label == "Translate" && foreign != null
            Row(Modifier.height(22.dp).pressHighlight(RoundedCornerShape(50)) { act() }.padding(horizontal = 7.dp)
                .testTag("sel_$label"), verticalAlignment = Alignment.CenterVertically) {
                if (accent) {
                    androidx.compose.material3.Icon(PsiIcons.Translate, "From $foreign", tint = c.acc, modifier = Modifier.size(12.dp))
                    Spacer(Modifier.width(3.dp))
                }
                PsiText(label, size = 11.sp, weight = FontWeight.Medium, color = if (accent) c.acc else c.ink)
            }
        }
    }
}
