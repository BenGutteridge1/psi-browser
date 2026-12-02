package com.bengutteridge.psi.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bengutteridge.psi.core.BarMetrics
import com.bengutteridge.psi.core.LocalPsi
import com.bengutteridge.psi.engine.Ask
import com.bengutteridge.psi.engine.PermissionAsk

fun Ask.icon(): ImageVector = when (this) {
    Ask.LOCATION -> PsiIcons.Pin
    Ask.NOTIFICATIONS -> PsiIcons.Bell
    Ask.CAMERA, Ask.CAMERA_MIC -> PsiIcons.Camera
    Ask.MICROPHONE -> PsiIcons.Mic
    Ask.DRM -> PsiIcons.Play
    Ask.STORAGE, Ask.STORAGE_ACCESS -> PsiIcons.Shield
    Ask.LOCAL_NETWORK, Ask.LOCAL_DEVICE, Ask.XR -> PsiIcons.Globe
}

/** A site's question, floating just above the bar. Back (or closing the tab) answers "not now". */
@Composable
fun BoxScope.PermissionPrompt(b: Browser, a: PermissionAsk, m: BarMetrics) {
    val c = LocalPsi.current
    Column(Modifier.align(Alignment.BottomCenter).sheetMotion()
        .padding(start = 10.dp, end = 10.dp, bottom = LocalDock.current + 8.dp).fillMaxWidth()
        .glass(c.glassSolid, c.edge, RoundedCornerShape(24.dp))
        .padding(start = 14.dp, end = 14.dp, top = 14.dp, bottom = 12.dp).testTag("permissionPrompt")) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(34.dp).background(c.fill, CircleShape), contentAlignment = Alignment.Center) {
                Icon(a.ask.icon(), null, tint = c.acc, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                val who = if (a.thirdParty != null && a.ask == Ask.STORAGE_ACCESS) "${a.thirdParty} (on ${a.host})" else a.host
                PsiText("$who wants to ${a.ask.verb}", size = 14.sp, weight = FontWeight.SemiBold, maxLines = 3)
                Spacer(Modifier.height(2.dp))
                val note = when {
                    a.tab.private && a.ask == Ask.LOCATION -> "Tor hides your address, but this tells the site where you are."
                    a.tab.private -> a.ask.detail + " Forgotten when you burn private tabs."
                    else -> a.ask.detail
                }
                PsiText(note, size = 11.5.sp, color = c.ink2, maxLines = 3)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f).height(38.dp).background(c.fill, RoundedCornerShape(50)).pressHighlight(RoundedCornerShape(50)) { a.answer(false) }
                .testTag("permBlock"), contentAlignment = Alignment.Center) { PsiText("Block", weight = FontWeight.SemiBold) }
            Box(Modifier.weight(1f).height(38.dp).background(c.hue, RoundedCornerShape(50)).pressHighlight(RoundedCornerShape(50)) { a.answer(true) }
                .testTag("permAllow"), contentAlignment = Alignment.Center) { PsiText("Allow", weight = FontWeight.SemiBold, color = androidx.compose.ui.graphics.Color.White) }
        }
    }
}
