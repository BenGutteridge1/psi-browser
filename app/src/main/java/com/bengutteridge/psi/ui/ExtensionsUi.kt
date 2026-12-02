package com.bengutteridge.psi.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bengutteridge.psi.PsiApp
import com.bengutteridge.psi.core.LocalPsi
import com.bengutteridge.psi.engine.ExtensionAsk
import com.bengutteridge.psi.engine.Extensions
import org.mozilla.geckoview.WebExtension

/** Settings → Extensions: what's installed, on/off, open, options, remove, and where to get more. */
@Composable
fun ExtensionsSheet(b: Browser) {
    val c = LocalPsi.current
    val ext = (b.app as PsiApp).extensions
    LaunchedEffect(Unit) { ext.refresh() }
    FloatingSheet(b, "extensionsSheet") {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 6.dp)) {
            PsiText("Extensions", size = 26.sp, family = SerifDisplay, modifier = Modifier.weight(1f))
        }
        Spacer(Modifier.height(6.dp))
        if (ext.list.isEmpty()) PsiText("None yet. Extensions from Firefox's add-on site work in Psi.", size = 12.sp, color = c.ink2,
            maxLines = 3, modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp))
        LazyColumn(Modifier.heightIn(max = 380.dp)) {
            items(ext.list.toList(), key = { it.id }) { e -> ExtensionRow(b, ext, e) }
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.fillMaxWidth().height(40.dp).background(c.fill2, RoundedCornerShape(50))
            .pressHighlight(RoundedCornerShape(50)) { b.overlay = Overlay.NONE; b.openNew(false, Extensions.GET_MORE) }
            .testTag("getExtensions"), contentAlignment = Alignment.Center) {
            PsiText("Find extensions", weight = FontWeight.SemiBold)
        }
        PsiText("Extensions can see the sites they're allowed on. Private tabs run them too, so only add ones you trust.",
            size = 11.sp, color = c.ink2, maxLines = 3, modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 10.dp))
    }
}

@Composable
private fun ExtensionRow(b: Browser, ext: Extensions, e: WebExtension) {
    val c = LocalPsi.current
    var icon by remember(e.id) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(e.id) { e.metaData.icon?.getBitmap(96)?.accept({ bmp -> icon = bmp?.asImageBitmap() }, { }) }
    val on = e.metaData.enabled
    Column(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 8.dp).testTag("ext_${e.metaData.name}")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(c.fill), contentAlignment = Alignment.Center) {
                icon?.let { Image(it, null, Modifier.size(26.dp)) } ?: Icon(PsiIcons.Puzzle, null, tint = c.ink2, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                PsiText(e.metaData.name ?: e.id, weight = FontWeight.SemiBold)
                PsiText(listOfNotNull(e.metaData.version?.let { "Version $it" }, if (on) null else "Off").joinToString(" · "), size = 11.sp, color = c.ink2)
            }
            // The switch: on/off without removing it.
            Box(Modifier.size(34.dp, 20.dp).background(if (on) c.hue else c.fill2, RoundedCornerShape(10.dp)).clickable { ext.setEnabled(e, !on) }.padding(2.dp),
                contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart) {
                Box(Modifier.size(16.dp).background(Color.White, CircleShape))
            }
        }
        Row(Modifier.padding(start = 44.dp, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            if (on && ext.hasPopup(e)) PsiText("Open", size = 12.sp, color = c.acc, weight = FontWeight.SemiBold,
                modifier = Modifier.clickable { b.overlay = Overlay.NONE; ext.open(e) })
            e.metaData.optionsPageUrl?.takeIf { on }?.let { url -> PsiText("Options", size = 12.sp, color = c.acc, weight = FontWeight.SemiBold,
                modifier = Modifier.clickable { b.overlay = Overlay.NONE; b.openNew(false, url) }) }
            PsiText("Remove", size = 12.sp, color = c.warn, weight = FontWeight.SemiBold, modifier = Modifier.clickable { ext.uninstall(e) })
        }
    }
}

/** An extension asking to be installed: name, what it could do, Add or Cancel. */
@Composable
fun BoxScope.ExtensionInstallPrompt(a: ExtensionAsk) {
    val c = LocalPsi.current
    Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = 0.4f)).pointerInput(Unit) { detectTapGestures { } })
    Column(Modifier.align(Alignment.BottomCenter).sheetMotion().windowInsetsPadding(WindowInsets.navigationBars)
        .padding(horizontal = 8.dp, vertical = 10.dp).fillMaxWidth()
        .glass(c.glassSolid, c.edge, RoundedCornerShape(30.dp)).padding(16.dp).testTag("extensionPrompt")) {
        PsiText("Add ${a.name}?", size = 22.sp, family = SerifDisplay, maxLines = 2)
        Spacer(Modifier.height(8.dp))
        PsiText(if (a.abilities.isEmpty()) "It doesn't ask for any special access." else "It will be able to:", size = 12.sp, color = c.ink2)
        a.abilities.forEach { line ->
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.Top) {
                Box(Modifier.padding(top = 6.dp).size(5.dp).background(c.acc, CircleShape)); Spacer(Modifier.width(8.dp))
                PsiText(line, size = 13.sp, maxLines = 2)
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f).height(40.dp).background(c.fill, RoundedCornerShape(50)).pressHighlight(RoundedCornerShape(50)) { a.answer(false) }
                .testTag("extCancel"), contentAlignment = Alignment.Center) { PsiText("Cancel", weight = FontWeight.SemiBold) }
            Box(Modifier.weight(1f).height(40.dp).background(c.hue, RoundedCornerShape(50)).pressHighlight(RoundedCornerShape(50)) { a.answer(true) }
                .testTag("extAdd"), contentAlignment = Alignment.Center) { PsiText("Add", weight = FontWeight.SemiBold, color = Color.White) }
        }
    }
}
