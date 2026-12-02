package com.bengutteridge.psi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bengutteridge.psi.core.LocalPsi
import com.bengutteridge.psi.engine.TrackerKinds
import com.bengutteridge.psi.engine.askFor
import org.mozilla.geckoview.GeckoSession

private val Good = Color(0xFF5FD08A)
private val Seen = Color(0xFFF0B54A)

/** Design screen 07: what someone watching your network can see for this site, and its settings. */
@Composable
fun ShieldSheet(b: Browser) {
    val c = LocalPsi.current
    val tab = b.current ?: return
    val private = tab.private
    val route = b.settings.privateRoute
    val viaTor = private && route != "dns" && tab.host !in b.settings.privateDirectSites
    var ech by remember(tab.host) { mutableStateOf<Boolean?>(null) }
    var checked by remember(tab.host) { mutableStateOf(false) }
    var perms by remember(tab.url) { mutableStateOf<List<GeckoSession.PermissionDelegate.ContentPermission>>(emptyList()) }
    LaunchedEffect(tab.host) { if (!viaTor) b.ech.check(tab.host) { ech = it; checked = true } }
    LaunchedEffect(tab.url) { b.sitePermissions(tab) { perms = it } }

    FloatingSheet(b, "shieldSheet") {
        Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) {
            Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                SiteIcon(b, tab.host, 36.dp, tab.private)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    PsiText(tab.host, size = 15.sp, weight = FontWeight.SemiBold)
                    PsiText("What your network can see", size = 11.5.sp, color = c.ink2)
                }
            }
            Spacer(Modifier.height(12.dp))
            // The route: Psi → lookups → site, or Psi → Tor's three hops → site.
            Row(Modifier.fillMaxWidth().background(c.fill, RoundedCornerShape(18.dp)).padding(start = 8.dp, end = 8.dp, top = 12.dp, bottom = 12.dp)
                .testTag("shieldRoute"), verticalAlignment = Alignment.Top) {
                Node(PsiIcons.Tabs, "Psi")
                if (viaTor) {
                    Line(true); Node(PsiIcons.Onion, "Guard"); Line(true); Node(PsiIcons.Onion, "Middle"); Line(true); Node(PsiIcons.Onion, "Exit"); Line(true)
                } else {
                    Line(true); Node(PsiIcons.Lock, "DNS"); Line(tab.secure && ech == true)
                }
                Node(PsiIcons.Globe, "Site")
            }
            Spacer(Modifier.height(6.dp))
            val hidden = "Hidden"; val visible = "Visible"
            if (viaTor) {
                Info(PsiIcons.Onion, "Route", if (route == "bridge") "Tor through a bridge: your network can't tell it's Tor" else "Tor: your network sees a connection to Tor, nothing more", hidden, Good)
                Info(PsiIcons.Search, "Address lookup", "Done by Tor's exit, not your network", hidden, Good)
                Info(PsiIcons.Globe, "Site name", "Inside Tor's encryption", hidden, Good)
            } else if (local(tab.host)) {
                Info(PsiIcons.Globe, "This phone or your home network", "Local addresses never go out to the internet", hidden, Good)
            } else {
                Info(PsiIcons.Search, "Address lookup", "Encrypted DNS (DoH)", hidden, Good)
                when {
                    ech == true -> Info(PsiIcons.Globe, "Site name", "Encrypted Client Hello (ECH)", hidden, Good)
                    ech == false -> Info(PsiIcons.Globe, "Site name", "This site doesn't support ECH", visible, Seen)
                    checked -> Info(PsiIcons.Globe, "Site name", "Couldn't check this site", visible, Seen)
                    else -> Info(PsiIcons.Globe, "Site name", "Checking…", "", c.ink2)
                }
                Info(PsiIcons.Lock, "Pages and what you type", if (tab.secure) "Encrypted (HTTPS)" else "Not encrypted", if (tab.secure) hidden else visible, if (tab.secure) Good else c.warn)
            }
            val on = b.trackingOn(tab)
            Info(PsiIcons.Shield, "Trackers", if (!on) "Blocking is off for this site" else if (tab.trackersBlocked == 0) "None found on this page" else TrackerKinds.summary(tab.trackerKinds),
                if (on) tab.trackersBlocked.toString() else "Off", if (on) c.ink else c.warn)

            Spacer(Modifier.height(8.dp))
            Column(Modifier.fillMaxWidth().background(c.fill, RoundedCornerShape(18.dp)).padding(horizontal = 12.dp)) {
                Toggle("Block trackers here", on) { b.setTrackingOn(tab, it) }
                if (!private) Toggle("Autoplay with sound", b.sites.autoplay(tab.host)) { b.setAutoplay(tab, it) }
                Toggle("Psi video player", !b.sites.sitePlayer(tab.host)) { b.setSitePlayer(tab.host, !it) }
            }
            if (perms.isNotEmpty()) {
                PsiText("ALLOWED AND BLOCKED", size = 10.5.sp, color = c.ink2, family = MonoLabel, modifier = Modifier.padding(start = 6.dp, top = 14.dp, bottom = 6.dp))
                Column(Modifier.fillMaxWidth().background(c.fill, RoundedCornerShape(18.dp)).padding(horizontal = 12.dp)) {
                    perms.forEach { p ->
                        val what = askFor(p.permission) ?: return@forEach
                        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(what.icon(), null, tint = c.ink2, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(10.dp))
                            PsiText(what.verb.replaceFirstChar { it.uppercase() }, modifier = Modifier.weight(1f), maxLines = 2)
                            PsiText(if (p.value == GeckoSession.PermissionDelegate.ContentPermission.VALUE_ALLOW) "Allowed" else "Blocked", size = 12.sp, color = c.ink2)
                            Spacer(Modifier.width(12.dp))
                            PsiText("Reset", size = 12.sp, color = c.acc, weight = FontWeight.SemiBold,
                                modifier = Modifier.clickable { b.forgetPermission(p); perms = perms - p })
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f).height(40.dp).background(c.fill, RoundedCornerShape(50)).pressHighlight(RoundedCornerShape(50)) { b.clearSiteData(tab); b.overlay = Overlay.NONE }
                    .testTag("clearSiteData"), contentAlignment = Alignment.Center) { PsiText("Clear site data", color = c.warn, weight = FontWeight.SemiBold) }
                if (!private) Box(Modifier.weight(1f).height(40.dp).background(c.fill, RoundedCornerShape(50)).pressHighlight(RoundedCornerShape(50)) {
                    val u = tab.url; b.overlay = Overlay.NONE; if (u != null) b.openNew(true, u)
                }.testTag("openPrivate"), contentAlignment = Alignment.Center) { PsiText("Open privately via Tor", weight = FontWeight.SemiBold) }
            }
        }
    }
}

@Composable
private fun Node(icon: ImageVector, label: String) {
    val c = LocalPsi.current
    Column(Modifier.width(50.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(30.dp).background(c.fill2, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = c.ink, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.height(4.dp))
        PsiText(label, size = 10.sp, color = c.ink2)
    }
}

/** Solid green: hidden from your network. Dashed amber: something on this stretch is visible. */
@Composable
private fun RowScope.Line(hidden: Boolean) {
    Box(Modifier.weight(1f).height(30.dp).drawBehind {
        val y = size.height / 2
        drawLine(if (hidden) Good else Seen, Offset(0f, y), Offset(size.width, y), strokeWidth = 2.dp.toPx(),
            pathEffect = if (hidden) null else PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
    })
}

@Composable
private fun Info(icon: ImageVector, title: String, sub: String, value: String, valueColor: Color) {
    val c = LocalPsi.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = c.ink2, modifier = Modifier.size(17.dp))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            PsiText(title)
            PsiText(sub, size = 11.sp, color = c.ink2, maxLines = 2)
        }
        PsiText(value, size = 11.5.sp, weight = FontWeight.SemiBold, color = valueColor)
    }
}

private fun local(hostAndPort: String): Boolean {
    val h = hostAndPort.substringBefore(':')
    return h == "localhost" || h.endsWith(".local") || h.startsWith("127.") || h.startsWith("10.") || h.startsWith("192.168.") ||
        Regex("^172\\.(1[6-9]|2\\d|3[01])\\.").containsMatchIn(h)
}
