package com.bengutteridge.psi.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.launch
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bengutteridge.psi.R
import com.bengutteridge.psi.core.LocalPsi

val SerifDisplay = FontFamily(
    Font(R.font.instrumentserif_regular, FontWeight.Normal, FontStyle.Normal),
    Font(R.font.instrumentserif_italic, FontWeight.Normal, FontStyle.Italic),
)
val MonoLabel = FontFamily.Monospace

/** Phi's floating glass surface: tinted fill, hairline edge, soft shadow. */
fun Modifier.glass(color: Color, edge: Color, shape: Shape, elevation: Dp = 10.dp) =
    this.shadow(elevation, shape, clip = false, ambientColor = Color.Black.copy(alpha = 0.5f), spotColor = Color.Black.copy(alpha = 0.5f))
        .clip(shape).background(color).border(1.dp, edge, shape)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PsiIconButton(
    icon: ImageVector, label: String, size: Dp, iconSize: Dp, modifier: Modifier = Modifier,
    tint: Color = LocalPsi.current.ink, background: Color = Color.Transparent, enabled: Boolean = true,
    onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
) {
    // Psi's own press highlight, drawn in Compose. Material's ripple adds an Android View on first
    // press, which re-laid out the whole window (page surface included) and stalled ~200 ms.
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val glow by androidx.compose.animation.core.animateFloatAsState(if (pressed) 1f else 0f,
        androidx.compose.animation.core.tween(if (pressed) 60 else 220), label = "press")
    val press = LocalPsi.current.fill2
    Box(
        modifier.size(size).clip(CircleShape).background(background)
            .drawBehind { if (glow > 0f) drawCircle(press.copy(alpha = press.alpha * glow)) }
            .semantics { contentDescription = label }
            .combinedClickable(
                interactionSource = source, indication = null,
                enabled = enabled, onLongClick = onLongClick, onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = if (enabled) tint else tint.copy(alpha = 0.35f), modifier = Modifier.size(iconSize))
    }
}

@Composable
fun PsiText(text: String, size: TextUnit = 13.sp, color: Color = LocalPsi.current.ink, weight: FontWeight = FontWeight.Normal,
            modifier: Modifier = Modifier, maxLines: Int = 1, family: FontFamily? = null, style: FontStyle = FontStyle.Normal) {
    Text(text, modifier = modifier, color = color, maxLines = maxLines, softWrap = maxLines > 1,
        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        style = TextStyle(fontSize = size, fontWeight = weight, fontFamily = family, fontStyle = style))
}

val Pill = RoundedCornerShape(50)

/** Phi's easing curve, cubic-bezier(.22, 1, .36, 1): quick start, long soft landing. */
val PhiEase = androidx.compose.animation.core.CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
fun <T> phiIn(ms: Int = 300) = androidx.compose.animation.core.tween<T>(ms, easing = PhiEase)
fun <T> phiOut(ms: Int = 190) = androidx.compose.animation.core.tween<T>(ms, easing = androidx.compose.animation.core.FastOutLinearInEasing)

/** The AnimatedContent scope an overlay is shown in, so its parts can animate separately from its backdrop. */
val LocalOverlayScope = androidx.compose.runtime.compositionLocalOf<androidx.compose.animation.AnimatedVisibilityScope?> { null }

/** Slides a sheet up from the bottom as its overlay opens, and back down as it closes. */
@Composable
fun Modifier.sheetMotion(): Modifier {
    val scope = LocalOverlayScope.current ?: return this
    return with(scope) {
        this@sheetMotion.animateEnterExit(
            enter = androidx.compose.animation.slideInVertically(phiIn(320)) { it / 2 },
            exit = androidx.compose.animation.slideOutVertically(phiOut(190)) { it / 2 },
        )
    }
}

/** Grows a full-screen overlay out of the bar (tab overview), or slides one in from the side (settings). */
@Composable
fun Modifier.screenMotion(fromSide: Boolean = false): Modifier {
    val scope = LocalOverlayScope.current ?: return this
    return with(scope) {
        this@screenMotion.animateEnterExit(
            enter = if (fromSide) androidx.compose.animation.slideInHorizontally(phiIn(320)) { it / 3 }
                else androidx.compose.animation.scaleIn(phiIn(320), initialScale = 0.94f,
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)),
            exit = if (fromSide) androidx.compose.animation.slideOutHorizontally(phiOut(190)) { it / 3 }
                else androidx.compose.animation.scaleOut(phiOut(190), targetScale = 0.96f,
                    transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0.5f, 1f)),
        )
    }
}

/** A stable colour per site for favicon letters and placeholder thumbnails. */
fun siteColor(host: String): Color {
    val palette = listOf(0xFF8A6D3B, 0xFFC26F79, 0xFF5B4B8A, 0xFF8F6BD8, 0xFF3A6F9A, 0xFF2F7F7A, 0xFF6F8F3A, 0xFFB5653A)
    return Color(palette[(host.hashCode() and 0x7fffffff) % palette.size])
}

fun siteLetter(host: String) = host.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "•"

/** Tap with Psi's press highlight (no Material ripple; see [PsiIconButton]). */
fun Modifier.pressHighlight(shape: androidx.compose.ui.graphics.Shape, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val glow by androidx.compose.animation.core.animateFloatAsState(if (pressed) 1f else 0f,
        androidx.compose.animation.core.tween(if (pressed) 60 else 220), label = "press")
    val press = LocalPsi.current.fill2
    this.clip(shape).drawBehind { if (glow > 0f) drawRect(press.copy(alpha = press.alpha * glow)) }
        .clickable(interactionSource = source, indication = null, onClick = onClick)
}

/** Width of the design page's phone screen. Psi's sizes are the design's pixel values. */
const val DESIGN_WIDTH = 286f

/** Gap between the bar and the bottom (above the gesture area): the design's 22 px, raised a little. */
val BarLift: Dp get() = 12.dp / com.bengutteridge.psi.core.uiScale(com.bengutteridge.psi.PsiApp.instance.settings.barSize)

/**
 * Lays Psi out in the design's units: one unit is the screen's width / 286, the way the design page draws
 * its phone. Android's display size setting changes dp, so without this the same values look smaller on a
 * phone set to "Small". Text follows the phone's font size setting on top.
 */
@Composable
fun DesignScale(content: @Composable () -> Unit) {
    val sys = androidx.compose.ui.platform.LocalDensity.current
    val conf = androidx.compose.ui.platform.LocalConfiguration.current
    val shortPx = with(sys) { minOf(conf.screenWidthDp, conf.screenHeightDp).dp.toPx() }
    // Compact / Regular / Large scales the whole interface (the toolbar compensates, see barMetrics).
    val scale = com.bengutteridge.psi.core.uiScale(com.bengutteridge.psi.PsiApp.instance.settings.barSize)
    val design = androidx.compose.ui.unit.Density(shortPx / DESIGN_WIDTH * scale, sys.fontScale)
    androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides design, content = content)
}


/** Height of the docked bottom bar (including the gesture area under it). Sheets rest just above it. */
val LocalDock = androidx.compose.runtime.compositionLocalOf { 0.dp }
/** The dock's padding above and below its row, and its height when tucked away while you read. */
val DockPad = 0.dp
val DockSide: Dp get() = 3.dp / com.bengutteridge.psi.core.uiScale(com.bengutteridge.psi.PsiApp.instance.settings.barSize)

/**
 * Psi's press highlight for every tappable thing that doesn't draw its own: a soft fill in the theme's
 * colour, rounded like Psi's buttons (a pill on small ones, rounded corners on rows). Replaces Compose's
 * fallback, a dark rectangle.
 */
class PsiIndication(private val color: Color) : androidx.compose.foundation.IndicationNodeFactory {
    override fun create(interactionSource: androidx.compose.foundation.interaction.InteractionSource): androidx.compose.ui.node.DelegatableNode =
        PsiIndicationNode(interactionSource, color)
    override fun equals(other: Any?) = other is PsiIndication && other.color == color
    override fun hashCode() = color.hashCode()
}

private class PsiIndicationNode(
    private val source: androidx.compose.foundation.interaction.InteractionSource,
    private val color: Color,
) : Modifier.Node(), androidx.compose.ui.node.DrawModifierNode {
    private val glow = androidx.compose.animation.core.Animatable(0f)

    override fun onAttach() {
        coroutineScope.launch {
            var pressed = 0
            source.interactions.collect { i ->
                when (i) {
                    is androidx.compose.foundation.interaction.PressInteraction.Press -> pressed++
                    is androidx.compose.foundation.interaction.PressInteraction.Release,
                    is androidx.compose.foundation.interaction.PressInteraction.Cancel -> pressed = (pressed - 1).coerceAtLeast(0)
                }
                val on = pressed > 0
                launch { glow.animateTo(if (on) 1f else 0f, androidx.compose.animation.core.tween(if (on) 60 else 220)) }
            }
        }
    }

    override fun androidx.compose.ui.graphics.drawscope.ContentDrawScope.draw() {
        drawContent()
        val g = glow.value
        if (g > 0f) {
            val r = minOf(size.height / 2f, 16.dp.toPx())
            drawRoundRect(color.copy(alpha = color.alpha * g), cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r))
        }
    }
}
