package com.bengutteridge.psi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bengutteridge.psi.bridge.TabBridge
import com.bengutteridge.psi.core.LocalPsi

/**
 * Send to Mac: pairs Psi with a Mac running Phi+ on the same Wi-Fi, then sends the tabs ticked in a
 * list of the open tabs (the one in front to start with). Built from the same parts as the other sheets, so it takes the
 * theme's colours, type and motion. Discovery runs only while this sheet is open.
 */
@Composable
fun BridgeSheet(b: Browser) {
    val c = LocalPsi.current
    val bridge = b.bridge
    val ctx = LocalContext.current
    var macs by remember { mutableStateOf(bridge.found.toList()) }
    var chosen by remember { mutableStateOf<TabBridge.Peer?>(null) }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        bridge.onFound = { macs = bridge.found.toList() }
        // Also while paired: the Mac's address and port can change, and finding it again keeps them current.
        bridge.startDiscovery()
        onDispose { bridge.stopDiscovery(); bridge.onFound = null }
    }

    val tab = b.current
    val openTabs = b.store.list(false).filter { !it.isNewTab && it.url != null }
    var picked by remember { mutableStateOf(setOfNotNull(tab?.takeIf { !it.private && !it.isNewTab }?.id)) }

    FloatingSheet(b, "bridgeSheet") {
        val paired = bridge.isPaired
        Row(Modifier.fillMaxWidth().padding(bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            PsiText(if (paired) "Send to Mac" else "Pair with Phi+", size = 22.sp, family = SerifDisplay, modifier = Modifier.weight(1f))
            PsiIconButton(PsiIcons.Close, "Close", 36.dp, 18.dp) { b.overlay = Overlay.NONE }
        }
        PsiText(if (paired) "Over Wi-Fi. No account, nothing leaves your network." else "Pick your Mac, then type the code it is showing.",
            size = 12.sp, color = c.ink2, modifier = Modifier.padding(bottom = 12.dp))

        if (!paired) {
            // Pairing: pick a Mac, then type the code Phi+ shows.
            if (macs.isEmpty()) PsiText("Looking for Phi+ on this Wi-Fi…", size = 13.sp, color = c.ink3, modifier = Modifier.padding(vertical = 10.dp))
            macs.forEach { m ->
                val on = chosen?.name == m.name
                MacRow(m.name, "Phi+ · on this Wi-Fi", selected = on, modifier = Modifier.padding(bottom = 6.dp)
                    .pressHighlight(RoundedCornerShape(16.dp)) { chosen = m; note = null }.testTag("bridgePeer"))
            }
            if (chosen != null) {
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f).height(40.dp).background(c.fill2, RoundedCornerShape(50)).padding(horizontal = 14.dp),
                        contentAlignment = Alignment.CenterStart) {
                        if (code.isEmpty()) PsiText("Code from Phi+", color = c.ink3)
                        BasicTextField(code, { code = it.filter(Char::isDigit).take(6) }, singleLine = true,
                            textStyle = TextStyle(color = c.ink, fontSize = 15.sp, letterSpacing = 2.sp),
                            cursorBrush = SolidColor(c.acc),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
                            modifier = Modifier.fillMaxWidth().testTag("bridgeCode"))
                    }
                    val ready = !busy && code.length == 6
                    Box(Modifier.height(40.dp).background(if (ready) c.hue else c.fill2, RoundedCornerShape(50))
                        .pressHighlight(RoundedCornerShape(50)) {
                            if (!ready) return@pressHighlight
                            busy = true; note = null
                            val mac = chosen!!
                            bridge.pair(mac, code) { ok ->
                                busy = false
                                if (ok) { b.say("Paired with ${mac.name}"); b.settings.bridgeEnabled = true; b.bridgeFront(true) }
                                else note = "That code didn't match, or it expired. Check the one on your Mac."
                            }
                        }.padding(horizontal = 18.dp).testTag("bridgePair"), contentAlignment = Alignment.Center) {
                        PsiText(if (busy) "Pairing…" else "Pair", weight = FontWeight.SemiBold, color = if (ready) Color.White else c.ink3)
                    }
                }
            }
            PsiText("In Phi+, open Send to Phone (its toolbar button, or File > Send to Phone) to show a code. You only pair once.",
                size = 11.sp, color = c.ink2, maxLines = 3, modifier = Modifier.padding(top = 12.dp))
        } else {
            // Sending: the ticked tabs (this one to start with). Private tabs never leave the phone.
            val inPrivate = tab?.private == true
            val here = macs.any { it.name == bridge.pairedName }
            MacRow(bridge.pairedName ?: "Your Mac", if (here) "Phi+ · paired · on this Wi-Fi" else "Phi+ · paired", selected = false,
                modifier = Modifier.padding(bottom = 8.dp), trailing = {
                    PsiText("Unpair", size = 12.sp, color = c.acc, modifier = Modifier.pressHighlight(RoundedCornerShape(8.dp)) {
                        bridge.unpair(); b.overlay = Overlay.NONE
                    }.padding(horizontal = 6.dp, vertical = 4.dp).testTag("bridgeUnpair"))
                })
            if (!inPrivate && openTabs.isNotEmpty()) {
                val all = openTabs.all { it.id in picked }
                Row(Modifier.fillMaxWidth().padding(start = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    PsiText("Open tabs", size = 12.sp, color = c.ink2, weight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    if (openTabs.size > 1) PsiText(if (all) "Select none" else "Select all", size = 12.sp, color = c.acc,
                        modifier = Modifier.pressHighlight(RoundedCornerShape(8.dp)) {
                            picked = if (all) emptySet() else openTabs.map { it.id }.toSet()
                        }.padding(horizontal = 6.dp, vertical = 4.dp).testTag("bridgeSelectAll"))
                }
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 236.dp).clip(RoundedCornerShape(16.dp)).background(c.fill, RoundedCornerShape(16.dp))
                    .testTag("bridgeTabs")) {
                    items(openTabs, key = { it.id }) { t ->
                        TabPickRow(b, t, ticked = t.id in picked, current = t.id == tab?.id) {
                            picked = if (t.id in picked) picked - t.id else picked + t.id
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                val chosen = openTabs.filter { it.id in picked }
                val ready = chosen.isNotEmpty() && !busy
                Box(Modifier.fillMaxWidth().height(44.dp).background(if (ready) c.hue else c.fill2, RoundedCornerShape(50))
                    .pressHighlight(RoundedCornerShape(50)) {
                        if (!ready) return@pressHighlight
                        busy = true
                        bridge.send(chosen.map { TabBridge.Tab(it.url!!, it.title ?: "") }) { ok ->
                            busy = false
                            b.say(if (!ok) "Couldn't reach your Mac. Is Phi+ open on it?"
                                else if (chosen.size == 1) "Sent to your Mac" else "Sent ${chosen.size} tabs to your Mac")
                            if (ok) b.overlay = Overlay.NONE
                        }
                    }.testTag("bridgeSend"), contentAlignment = Alignment.Center) {
                    PsiText(when {
                        busy -> "Sending…"
                        chosen.size == 1 -> "Send 1 tab"
                        else -> "Send ${chosen.size} tabs"
                    }, weight = FontWeight.SemiBold, color = if (ready) Color.White else c.ink3)
                }
            }
            PsiText(if (inPrivate) "Private tabs stay on this phone." else if (openTabs.isEmpty()) "Open a page to send it."
                else "Each opens in a new tab in Phi+, in the Space you were last using. Phi+ has to be open on your Mac.",
                size = 11.sp, color = c.ink2, maxLines = 3, modifier = Modifier.padding(top = 10.dp))
        }
        note?.let { PsiText(it, size = 12.sp, color = c.warn, maxLines = 3, modifier = Modifier.padding(top = 10.dp)) }
    }
}

@Composable
private fun MacRow(name: String, sub: String, selected: Boolean, modifier: Modifier = Modifier, trailing: (@Composable () -> Unit)? = null) {
    val c = LocalPsi.current
    Row(modifier.fillMaxWidth().background(if (selected) c.sel else c.fill, RoundedCornerShape(16.dp))
        .border(1.dp, if (selected) c.acc else c.edge, RoundedCornerShape(16.dp))
        .padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).background(c.fill2, CircleShape), contentAlignment = Alignment.Center) {
            Icon(PsiIcons.Laptop, null, tint = if (selected) c.acc else c.ink, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            PsiText(name, size = 14.sp, weight = FontWeight.SemiBold, maxLines = 1)
            PsiText(sub, size = 11.5.sp, color = c.ink2, maxLines = 1)
        }
        trailing?.invoke()
    }
}

/** One open tab in the list: a tick, the site's icon, its title and site. Tapping ticks it. */
@Composable
private fun TabPickRow(b: Browser, t: com.bengutteridge.psi.tabs.Tab, ticked: Boolean, current: Boolean, onClick: () -> Unit) {
    val c = LocalPsi.current
    Row(Modifier.fillMaxWidth().pressHighlight(RoundedCornerShape(12.dp)) { onClick() }
        .padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(20.dp).then(if (ticked) Modifier.background(c.hue, CircleShape) else Modifier.border(1.5.dp, c.edge, CircleShape)),
            contentAlignment = Alignment.Center) {
            if (ticked) Icon(PsiIcons.Check, null, tint = Color.White, modifier = Modifier.size(13.dp))
        }
        Spacer(Modifier.width(10.dp))
        SiteIcon(b, t.host, 20.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            PsiText(t.displayTitle, size = 13.5.sp, weight = if (current) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
            PsiText(if (current) "This tab · ${t.host}" else t.host, size = 11.sp, color = c.ink2, maxLines = 1)
        }
    }
}
