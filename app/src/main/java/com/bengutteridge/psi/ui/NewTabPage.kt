package com.bengutteridge.psi.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import androidx.compose.ui.text.TextStyle
import com.bengutteridge.psi.core.LocalPsi
import com.bengutteridge.psi.tabs.Tab
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** The new tab page, drawn natively (no web page loads). Long-press empty space to choose what it shows. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NewTabPage(b: Browser) {
    val c = LocalPsi.current
    val s = b.settings
    val count = b.store.list(b.store.inPrivate).size
    Box(Modifier.fillMaxSize()
        .then(if (s.ntThemeBackground || c.private) Modifier.background(c.ground) else Modifier.background(c.glassSolid))
        .combinedClickable(remember { MutableInteractionSource() }, null,
            onLongClick = { b.overlay = Overlay.NEWTAB_OPTIONS }, onClick = {})
        .testTag("newTabPage")) {
        Column(Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(start = 22.dp, end = 22.dp, top = 64.dp)) {
            if (c.private) {
                Icon(PsiIcons.Mask, null, tint = c.acc, modifier = Modifier.size(34.dp))
                Spacer(Modifier.height(12.dp))
                Text("Private tab", style = TextStyle(fontFamily = SerifDisplay, fontSize = 40.sp, color = c.ink))
                Spacer(Modifier.height(10.dp))
                PsiText("Pages here go through Tor and leave nothing in your history. Your private tabs stay open after you close Psi.",
                    size = 13.sp, color = c.ink2, maxLines = 4)
                return@Column
            }
            if (s.ntGreeting) {
                val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
                val part = when (h) { in 5..11 -> "morning"; in 12..17 -> "afternoon"; else -> "evening" }
                Text(buildAnnotatedString {
                    append("Good ")
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic, color = c.acc)) { append(part) }
                }, style = TextStyle(fontFamily = SerifDisplay, fontSize = 40.sp, color = c.ink))
            }
            if (s.ntDate) {
                Spacer(Modifier.height(10.dp))
                val date = SimpleDateFormat("EEE d MMM", Locale.getDefault()).format(System.currentTimeMillis()).uppercase()
                PsiText("$date · $count " + (if (count == 1) "TAB" else "TABS") + " OPEN", size = 11.sp, color = c.ink2, family = MonoLabel)
            }
            Spacer(Modifier.height(30.dp))
            if (s.ntFavorites && s.ntFavoriteRows > 0) {
                val sites = b.history.topSites(s.ntFavoriteRows * 4 - 1)
                val open = b.store.normal.mapNotNull { it.url?.let(Tab::hostOf) }.toSet()
                val tiles = sites.map { it.url to Tab.hostOf(it.url) } + listOf("" to "")
                tiles.chunked(4).take(s.ntFavoriteRows).forEach { row ->
                    Row(Modifier.fillMaxWidth().padding(bottom = 16.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        row.forEach { (url, host) -> Tile(b, url, host, live = host in open) }
                        repeat(4 - row.size) { Spacer(Modifier.size(64.dp)) }
                    }
                }
            }
            if (s.ntStats) {
                Spacer(Modifier.height(14.dp))
                Row(Modifier.fillMaxWidth().background(c.fill, RoundedCornerShape(20.dp)).border(1.dp, c.edge, RoundedCornerShape(20.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Stat("%,d".format(s.trackersBlocked), "trackers blocked", Modifier.weight(1f))
                    Stat("0", "plain DNS lookups", Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier) {
    val c = LocalPsi.current
    Column(modifier) {
        Text(value, style = TextStyle(fontFamily = SerifDisplay, fontSize = 26.sp, color = c.ink))
        PsiText(label.uppercase(), size = 10.5.sp, color = c.ink2, family = MonoLabel)
    }
}

@Composable
private fun Tile(b: Browser, url: String, host: String, live: Boolean) {
    val c = LocalPsi.current
    Column(Modifier.size(64.dp, 72.dp).clickable {
        if (url.isEmpty()) { b.addressPrivate = false; b.overlay = Overlay.ADDRESS } else b.navigate(url, false)
    }, horizontalAlignment = Alignment.CenterHorizontally) {
        // Phi's favicon ring: dashed while the site isn't open in a tab, solid when it is.
        Box(Modifier.size(46.dp).drawBehind {
            drawCircle(if (live) c.acc else c.ink3, radius = size.minDimension / 2 + 3.dp.toPx(),
                style = Stroke(1.3.dp.toPx(), pathEffect = if (live) null else PathEffect.dashPathEffect(floatArrayOf(4f, 4f))))
        }.background(c.fill, CircleShape), contentAlignment = Alignment.Center) {
            if (url.isEmpty()) Icon(PsiIcons.Plus, "Add", tint = c.ink, modifier = Modifier.size(18.dp))
            else SiteIcon(b, host, 30.dp)
        }
        Spacer(Modifier.height(6.dp))
        PsiText(if (url.isEmpty()) "Add" else host.substringBefore('.').replaceFirstChar { it.uppercase() }, size = 11.sp, color = c.ink2)
    }
}
