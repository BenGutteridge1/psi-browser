package com.bengutteridge.psi.core

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Phi's classic theme presets: a dark window tint and the hue it is built from. */
data class Preset(val name: String, val tint: Color, val hue: Color)

val Presets = listOf(
    Preset("Pure", Color(0xFF383838), Color(0xFF9A9AA0)),
    Preset("Mint", Color(0xFF1B380B), Color(0xFF6FBF4A)),
    Preset("Mist", Color(0xFF0B2938), Color(0xFF4AA3D6)),
    Preset("Aqua", Color(0xFF0B3738), Color(0xFF3FBFBF)),
    Preset("Iris", Color(0xFF100B38), Color(0xFF6F66E8)),
    Preset("Petal", Color(0xFF2D0B38), Color(0xFFB46BE0)),
    Preset("Coral", Color(0xFF380B0B), Color(0xFFE06A6A)),
    Preset("Amber", Color(0xFF382D0B), Color(0xFFD9A63E)),
)

/**
 * The design page's tokens. Every surface colour (glass, glassSolid, ground) is fully opaque:
 * nothing in Psi shows the page through it. fill/sel/edge are tints drawn on top of opaque surfaces.
 */
@Immutable
data class PsiColors(
    val dark: Boolean,
    val private: Boolean,
    val tint: Color,
    val hue: Color,
    val glass: Color,
    val glassSolid: Color,
    val fill: Color,
    val fill2: Color,
    val sel: Color,
    val edge: Color,
    val ink: Color,
    val ink2: Color,
    val ink3: Color,
    val acc: Color,
    val groundBase: Color,
    val groundA: Color,
    val groundB: Color,
    val good: Color,
    val warn: Color,
) {
    val ground: Brush
        get() = Brush.linearGradient(listOf(groundA, groundBase, groundB))
}

/** Colours mix in oklab, as the design page's CSS does (color-mix(in oklab, …)). Plain RGB mixing darkens. */
private object OkLab {
    private fun lin(c: Float) = if (c <= 0.04045f) c / 12.92f else Math.pow(((c + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
    private fun gam(x: Float): Float { val v = x.coerceIn(0f, 1f); return if (v <= 0.0031308f) 12.92f * v else (1.055 * Math.pow(v.toDouble(), 1 / 2.4) - 0.055).toFloat() }
    fun from(c: Color): FloatArray {
        val r = lin(c.red); val g = lin(c.green); val b = lin(c.blue)
        val l = Math.cbrt((0.4122214708 * r + 0.5363325363 * g + 0.0514459929 * b))
        val m = Math.cbrt((0.2119034982 * r + 0.6806995451 * g + 0.1073969566 * b))
        val s = Math.cbrt((0.0883024619 * r + 0.2817188376 * g + 0.6299787005 * b))
        return floatArrayOf((0.2104542553 * l + 0.7936177850 * m - 0.0040720468 * s).toFloat(),
            (1.9779984951 * l - 2.4285922050 * m + 0.4505937099 * s).toFloat(), (0.0259040371 * l + 0.7827717662 * m - 0.8086757660 * s).toFloat())
    }
    fun to(L: Float, a: Float, b: Float): Color {
        val l = Math.pow((L + 0.3963377774 * a + 0.2158037573 * b), 3.0); val m = Math.pow((L - 0.1055613458 * a - 0.0638541728 * b), 3.0)
        val s = Math.pow((L - 0.0894841775 * a - 1.2914855480 * b), 3.0)
        return Color(gam((4.0767416621 * l - 3.3077115913 * m + 0.2309699292 * s).toFloat()),
            gam((-1.2684380046 * l + 2.6097574011 * m - 0.3413193965 * s).toFloat()), gam((-0.0041960863 * l - 0.7034186147 * m + 1.7076147010 * s).toFloat()))
    }
}

private fun mix(a: Color, b: Color, t: Float): Color {
    val x = OkLab.from(a); val y = OkLab.from(b)
    return OkLab.to(x[0] + (y[0] - x[0]) * t, x[1] + (y[1] - x[1]) * t, x[2] + (y[2] - x[2]) * t)
}

/** Same lightness (plus [lift]), more of the theme's colour: opaque surfaces keep the design's tint visible. */
private fun vivid(c: Color, chroma: Float, lift: Float = 0f): Color {
    val x = OkLab.from(c); return OkLab.to(x[0] + lift, x[1] * chroma, x[2] * chroma)
}

fun psiColors(preset: Preset, dark: Boolean, private: Boolean = false): PsiColors {
    if (private) return privateColors
    val t = preset.tint; val h = preset.hue
    return if (dark) PsiColors(
        dark = true, private = false, tint = t, hue = h,
        // The design's bar is slightly see-through and brightens the page behind it; this opaque colour
        // matches how it looks over a page. Sheets keep the design's lightness with more of the theme.
        glass = vivid(mix(Color(0xFF252527), t, 0.45f), chroma = 1.7f, lift = 0.10f),
        glassSolid = vivid(mix(Color(0xFF252527), t, 0.45f), chroma = 1.7f),
        fill = Color.White.copy(alpha = 0.08f), fill2 = Color.White.copy(alpha = 0.15f),
        sel = Color.White.copy(alpha = 0.26f), edge = Color.White.copy(alpha = 0.09f),
        ink = Color.White.copy(alpha = 0.90f), ink2 = Color.White.copy(alpha = 0.58f), ink3 = Color.White.copy(alpha = 0.34f),
        acc = mix(h, Color.White, 0.28f),
        groundBase = mix(Color(0xFF17171A), t, 0.65f),
        groundA = mix(t, h, 0.40f), groundB = mix(t, h, 0.22f),
        good = Color(0xFF5FD08A), warn = Color(0xFFF0B54A),
    ) else PsiColors(
        dark = false, private = false, tint = t, hue = h,
        glass = mix(Color(0xFFFCFCFD), h, 0.09f),
        glassSolid = mix(Color(0xFFFBFBFC), h, 0.07f),
        fill = Color.Black.copy(alpha = 0.05f), fill2 = Color.Black.copy(alpha = 0.09f),
        sel = Color.White, edge = Color.Black.copy(alpha = 0.08f),
        ink = Color.Black.copy(alpha = 0.86f), ink2 = Color.Black.copy(alpha = 0.54f), ink3 = Color.Black.copy(alpha = 0.30f),
        acc = mix(h, Color.Black, 0.22f),
        groundBase = Color(0xFFEEEEF2),
        groundA = mix(Color.White, h, 0.30f), groundB = mix(Color.White, h, 0.16f),
        good = Color(0xFF21804A), warn = Color(0xFFA86A07),
    )
}

/** The private space keeps one look whatever the theme, so it is always recognisable. */
val privateColors = PsiColors(
    dark = true, private = true, tint = Color(0xFF0C0A11), hue = Color(0xFFB89CFF),
    glass = Color(0xFF241D33), glassSolid = Color(0xFF1F1A2B),
    fill = Color.White.copy(alpha = 0.08f), fill2 = Color.White.copy(alpha = 0.14f),
    sel = Color(0x42B89CFF), edge = Color(0x2EB89CFF),
    ink = Color(0xFFF2EEFC), ink2 = Color(0x94F2EEFC), ink3 = Color(0x52F2EEFC),
    acc = Color(0xFFB89CFF),
    groundBase = Color(0xFF0C0A11), groundA = Color(0xFF3B2161), groundB = Color(0xFF21173A),
    good = Color(0xFF5FD08A), warn = Color(0xFFF0B54A),
)

/** Toolbar dimensions per size setting (design: compact is the default). */
data class BarMetrics(val height: Dp, val button: Dp, val address: Dp, val side: Dp, val icon: Dp, val text: Float)

/** How much the whole interface is scaled for each size setting (sheets, menus, tabs, text, player). */
fun uiScale(size: BarSize) = when (size) {
    BarSize.COMPACT -> 0.88f
    BarSize.REGULAR -> 1f
    BarSize.LARGE -> 1.12f
}

/** The toolbar's own three sizes (the design's). Given in units already scaled by [uiScale], so they're divided
 *  back out: the toolbar looks exactly as before at each setting while everything else follows the scale. */
/** The same proportions without the toolbar's compensation: for screens that should follow the size setting
 *  like everything else (the search screen's box, text and buttons). */
fun scaledBarMetrics(size: BarSize) = when (size) {
    BarSize.COMPACT -> BarMetrics(42.dp, 32.dp, 30.dp, 24.dp, 18.dp, 12.5f)
    BarSize.REGULAR -> BarMetrics(48.dp, 36.dp, 34.dp, 14.dp, 20.dp, 13f)
    BarSize.LARGE -> BarMetrics(56.dp, 42.dp, 40.dp, 10.dp, 22.dp, 14f)
}

fun barMetrics(size: BarSize): BarMetrics {
    val m = scaledBarMetrics(size)
    val k = uiScale(size)
    return BarMetrics(m.height / k, m.button / k, m.address / k, m.side / k, m.icon / k, m.text / k)
}

val LocalPsi = staticCompositionLocalOf { psiColors(Presets[2], true) }
