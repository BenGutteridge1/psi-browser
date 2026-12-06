package com.bengutteridge.psi.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** Psi's icons: the same 24×24 line paths as the design page (Lucide where noted). */
object PsiIcons {
    private fun c(cx: Float, cy: Float, r: Float) = "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0z"

    private fun icon(name: String, strokes: List<String>, fills: List<String> = emptyList(), width: Float = 1.8f) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            strokes.forEach {
                addPath(PathParser().parsePathString(it).toNodes(), stroke = SolidColor(Color.Black),
                    strokeLineWidth = width, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
            }
            fills.forEach { addPath(PathParser().parsePathString(it).toNodes(), fill = SolidColor(Color.Black)) }
        }.build()

    val Back = icon("back", listOf("M15 5l-7 7 7 7"))
    val Forward = icon("fwd", listOf("M9 5l7 7-7 7"))
    val Dots = icon("dots", emptyList(), listOf(c(5.5f, 12f, 1.7f), c(12f, 12f, 1.7f), c(18.5f, 12f, 1.7f)))
    val Shield = icon("shield", listOf("M12 3l7 3v5c0 4.6-3 8.2-7 10-4-1.8-7-5.4-7-10V6z", "M9 12l2 2 4-4"))
    val Lock = icon("lock", listOf("M7.5 11h9a2.5 2.5 0 0 1 2.5 2.5v4a2.5 2.5 0 0 1-2.5 2.5h-9A2.5 2.5 0 0 1 5 17.5v-4A2.5 2.5 0 0 1 7.5 11z", "M8 11V8a4 4 0 0 1 8 0v3"))
    val Mask = icon("mask", listOf("M3.5 9.5c0-1.4 1.1-2.5 2.5-2.5h12c1.4 0 2.5 1.1 2.5 2.5v1.2c0 3-2 5.3-4.6 5.3-1.6 0-2.8-.9-3.9-2.4-1.1 1.5-2.3 2.4-3.9 2.4-2.6 0-4.6-2.3-4.6-5.3z"),
        listOf(c(8.5f, 11f, 1.2f), c(15.5f, 11f, 1.2f)))
    val Check = icon("check", listOf("M5 12.5l4.5 4.5L19 7"), width = 1.9f)
    val Plus = icon("plus", listOf("M12 5v14M5 12h14"), width = 1.9f)
    val Close = icon("x", listOf("M6 6l12 12M18 6L6 18"), width = 1.9f)
    val Search = icon("search", listOf(c(11f, 11f, 6.5f), "M20 20l-4.2-4.2"))
    val Reload = icon("reload", listOf("M19 12a7 7 0 1 1-2.1-5", "M19 4v4h-4"))
    val Share = icon("share", listOf("M12 3v12M8 7l4-4 4 4", "M6 11H5v9h14v-9h-1"))
    val Find = icon("find", listOf("M4 6h10M4 10h7M4 14h5", c(15.5f, 14.5f, 3.5f), "M18 17l2.5 2.5"))
    val Reader = icon("reader", listOf("M5 6h14M5 10h14M5 14h14M5 18h8"))
    val Translate = icon("translate", listOf("M3 6h9M7.5 4v2M5 6c.8 3 2.8 5.2 5.5 6.5M10 6c-.8 3.2-3 5.6-6 7", "M12.5 20l3.8-9 3.7 9M13.8 17h5"), width = 1.7f)
    val Desktop = icon("desktop", listOf("M5 4h14a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2z", "M8.5 20h7M12 16v4"))
    val Laptop = icon("laptop", listOf("M6 6.5h12a1.5 1.5 0 0 1 1.5 1.5v7H4.5V8A1.5 1.5 0 0 1 6 6.5z", "M2.5 17.5h19"))
    val Bookmark = icon("bookmark", listOf("M7 4h10v16l-5-3.8L7 20z"))
    val BookmarkOn = icon("bookmarkOn", listOf("M7 4h10v16l-5-3.8L7 20z"), listOf("M7 4h10v16l-5-3.8L7 20z"))
    val Download = icon("download", listOf(c(12f, 12f, 8.5f), "M12 7.5v8M8.8 12.5l3.2 3.2 3.2-3.2"))
    val History = icon("history", listOf("M4 12a8 8 0 1 0 2.4-5.7", "M4 4.5V8h3.5", "M12 8v4l2.8 1.8"))
    val Library = icon("library", listOf("M5 4h2a1 1 0 0 1 1 1v14a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z", "M11 4h2a1 1 0 0 1 1 1v14a1 1 0 0 1-1 1h-2a1 1 0 0 1-1-1V5a1 1 0 0 1 1-1z", "M16.3 5.2l3.3.9-3.5 13.7-3.2-.9"))
    val Sliders = icon("settings", listOf("M4 7h9M17 7h3M4 17h3M11 17h9", c(15f, 7f, 2f), c(9f, 17f, 2f)))
    val AddHome = icon("addhome", listOf("M8.5 4h7A4.5 4.5 0 0 1 20 8.5v7a4.5 4.5 0 0 1-4.5 4.5h-7A4.5 4.5 0 0 1 4 15.5v-7A4.5 4.5 0 0 1 8.5 4z", "M12 8.5v7M8.5 12h7"))
    val Pip = icon("pip", listOf("M5.5 5h13A2.5 2.5 0 0 1 21 7.5v9a2.5 2.5 0 0 1-2.5 2.5h-13A2.5 2.5 0 0 1 3 16.5v-9A2.5 2.5 0 0 1 5.5 5z"), listOf("M13 11.5h4.5a1 1 0 0 1 1 1v3a1 1 0 0 1-1 1H13a1 1 0 0 1-1-1v-3a1 1 0 0 1 1-1z"))
    val Flame = icon("flame", listOf("M12 3c.8 3.6 5.5 5.6 5.5 10.6A5.5 5.5 0 0 1 6.5 13.6c0-2.6 1.5-3.8 2.5-5.6.2 1.8 1 2.8 2 3.2-.3-2.6.2-5.6 1-8.2z"))
    val Tabs = icon("tabs", listOf("M7 7h7a3 3 0 0 1 3 3v7a3 3 0 0 1-3 3H7a3 3 0 0 1-3-3v-7a3 3 0 0 1 3-3z", "M8 4h9a3 3 0 0 1 3 3v9"))
    val Globe = icon("globe", listOf(c(12f, 12f, 8.5f), "M3.5 12h17M12 3.5c2.6 2.6 2.6 14.4 0 17M12 3.5c-2.6 2.6-2.6 14.4 0 17"), width = 1.7f)
    val Clipboard = icon("clip", listOf("M8 4.5h8a2.5 2.5 0 0 1 2.5 2.5v11a2.5 2.5 0 0 1-2.5 2.5H8A2.5 2.5 0 0 1 5.5 18V7A2.5 2.5 0 0 1 8 4.5z", "M9 4.5h6v3H9z"))
    val Copy = icon("copy", listOf("M11 8.5h6a2.5 2.5 0 0 1 2.5 2.5v6a2.5 2.5 0 0 1-2.5 2.5h-6A2.5 2.5 0 0 1 8.5 17v-6A2.5 2.5 0 0 1 11 8.5z", "M15.5 8.5V6.5a2 2 0 0 0-2-2h-7a2 2 0 0 0-2 2v7a2 2 0 0 0 2 2h2"))
    val ChevronDown = icon("chev", listOf("M6 9l6 6 6-6"))
    val Finger = icon("finger", listOf("M5.5 9.5a7.5 7.5 0 0 1 13 0", "M7.5 19.5c-.8-1.8-1.2-3.7-1.2-6.2a5.7 5.7 0 0 1 11.4 0c0 1-.1 1.9-.3 2.8", "M9.6 13.3a2.4 2.4 0 0 1 4.8 0c0 2.2-.2 3.8.6 6.2", "M12 13.5c0 2.6.4 4.7 1.4 6.8", "M16.8 18.8c.3-.8.5-1.6.6-2.5"), width = 1.6f)
    val Onion = icon("onion", listOf(c(12f, 12f, 8.5f), c(12f, 12f, 5.5f)), listOf(c(12f, 12f, 2.3f)), width = 1.7f)
    val Play = icon("play", emptyList(), listOf("M8 5.2v13.6c0 .8.9 1.3 1.6.8l10-6.8c.6-.4.6-1.2 0-1.6l-10-6.8C8.9 3.9 8 4.4 8 5.2z"))
    val Pause = icon("pause", emptyList(), listOf("M7.7 5h1.6a1.2 1.2 0 0 1 1.2 1.2v11.6a1.2 1.2 0 0 1-1.2 1.2H7.7a1.2 1.2 0 0 1-1.2-1.2V6.2A1.2 1.2 0 0 1 7.7 5z", "M14.7 5h1.6a1.2 1.2 0 0 1 1.2 1.2v11.6a1.2 1.2 0 0 1-1.2 1.2h-1.6a1.2 1.2 0 0 1-1.2-1.2V6.2A1.2 1.2 0 0 1 14.7 5z"))
    val Back10 = icon("b10", listOf("M5.2 9A7.5 7.5 0 1 1 4.5 13", "M4.5 4.8V9h4.2"), width = 2.3f)
    val Fwd10 = icon("f10", listOf("M18.8 9A7.5 7.5 0 1 0 19.5 13", "M19.5 4.8V9h-4.2"), width = 2.3f)
    /** Lucide settings gear (outline). */
    val Gear = icon("gear", listOf("M9.671 4.136a2.34 2.34 0 0 1 4.659 0 2.34 2.34 0 0 0 3.319 1.915 2.34 2.34 0 0 1 2.33 4.033 2.34 2.34 0 0 0 0 3.831 2.34 2.34 0 0 1-2.33 4.033 2.34 2.34 0 0 0-3.319 1.915 2.34 2.34 0 0 1-4.659 0 2.34 2.34 0 0 0-3.32-1.915 2.34 2.34 0 0 1-2.33-4.033 2.34 2.34 0 0 0 0-3.831A2.34 2.34 0 0 1 6.35 6.051a2.34 2.34 0 0 0 3.319-1.915", c(12f, 12f, 3f)), width = 2.2f)
    /** YouTube's fullscreen icon: four sharp filled corners (Material), not Lucide's rounded outline. */
    val Fullscreen = icon("full", emptyList(), listOf("M7 14H5v5h5v-2H7v-3zm-2-4h2V7h3V5H5v5zm12 7h-3v2h5v-5h-2v3zM14 5v2h3v3h2V5h-5z"))
    val ExitFullscreen = icon("exitfull", emptyList(), listOf("M5 16h3v3h2v-5H5v2zm3-8H5v2h5V5H8v3zm6 11h2v-3h3v-2h-5v5zm2-11V5h-2v5h5V8h-3z"))
    val Sun = icon("sun", listOf(c(12f, 12f, 4f), "M12 2.5v2M12 19.5v2M2.5 12h2M19.5 12h2M5.3 5.3l1.4 1.4M17.3 17.3l1.4 1.4M5.3 18.7l1.4-1.4M17.3 6.7l1.4-1.4"))
    val Volume = icon("vol", listOf("M4 9.5h3.5L12 5.5v13l-4.5-4H4z", "M15.5 9a4 4 0 0 1 0 6M18 6.5a7.5 7.5 0 0 1 0 11"))
    val TouchLock = icon("touchlock", listOf("M8.5 11h7a2.5 2.5 0 0 1 2.5 2.5v4a2.5 2.5 0 0 1-2.5 2.5h-7A2.5 2.5 0 0 1 6 17.5v-4A2.5 2.5 0 0 1 8.5 11z", "M9 11V8.5a3 3 0 0 1 6 0V11"), listOf(c(12f, 15.5f, 1f)))
    val Rotate = icon("rot", listOf("M10 3.5h4a2 2 0 0 1 2 2v13a2 2 0 0 1-2 2h-4a2 2 0 0 1-2-2v-13a2 2 0 0 1 2-2z", "M3.5 9a8 8 0 0 0 0 6M20.5 9a8 8 0 0 1 0 6"))
    val Pin = icon("pin", listOf("M12 21s-6.5-5.6-6.5-11a6.5 6.5 0 0 1 13 0c0 5.4-6.5 11-6.5 11z", c(12f, 10f, 2.4f)))
    val Bell = icon("bell", listOf("M6 16V11a6 6 0 0 1 12 0v5l1.5 2h-15z", "M10 20.5a2.2 2.2 0 0 0 4 0"))
    val Camera = icon("camera", listOf("M4.5 7.5h3l1.5-2.5h6l1.5 2.5h3A1.5 1.5 0 0 1 21 9v9a1.5 1.5 0 0 1-1.5 1.5h-15A1.5 1.5 0 0 1 3 18V9a1.5 1.5 0 0 1 1.5-1.5z", c(12f, 13f, 3.5f)))
    val Mic = icon("mic", listOf("M9.5 6a2.5 2.5 0 0 1 5 0v6a2.5 2.5 0 0 1-5 0z", "M6 11.5a6 6 0 0 0 12 0M12 17.5V21"))
    /** Lucide puzzle (extensions). */
    val Puzzle = icon("puzzle", listOf("M15.39 4.39a1 1 0 0 0 1.68-.474 2.5 2.5 0 1 1 3.014 3.015 1 1 0 0 0-.474 1.68l1.683 1.682a2.414 2.414 0 0 1 0 3.414L19.61 15.39a1 1 0 0 1-1.68-.474 2.5 2.5 0 1 0-3.014 3.015 1 1 0 0 1 .474 1.68l-1.683 1.682a2.414 2.414 0 0 1-3.414 0L8.61 19.61a1 1 0 0 0-1.68.474 2.5 2.5 0 1 1-3.014-3.015 1 1 0 0 0 .474-1.68l-1.683-1.682a2.414 2.414 0 0 1 0-3.414L4.39 8.61a1 1 0 0 1 1.68.474 2.5 2.5 0 1 0 3.014-3.015 1 1 0 0 1-.474-1.68l1.683-1.682a2.414 2.414 0 0 1 3.414 0z"))
    /** Lucide scan-qr-code. */
    val Scan = icon("scan", listOf("M17 12v4a1 1 0 0 1-1 1h-4", "M17 3h2a2 2 0 0 1 2 2v2", "M17 8V7", "M21 17v2a2 2 0 0 1-2 2h-2", "M3 7V5a2 2 0 0 1 2-2h2", "M7 17h.01", "M7 21H5a2 2 0 0 1-2-2v-2", "M8 7h8v5H8z"))
    val Layers = icon("layers", listOf("M12 4l8.5 4.5L12 13 3.5 8.5z", "M3.5 12.5L12 17l8.5-4.5"))

    /** Lucide key-round, filled with a cut-out hole and stood upright. */
    val Key: ImageVector = ImageVector.Builder("key", 24.dp, 24.dp, 24f, 24f).apply {
        addGroup(rotate = -45f, pivotX = 12f, pivotY = 12f, scaleX = 0.8f, scaleY = 0.8f, translationY = -1.1f)
        addPath(
            PathParser().parsePathString(
                "M2.586 17.414A2 2 0 0 0 2 18.828V21a1 1 0 0 0 1 1h3a1 1 0 0 0 1-1v-1a1 1 0 0 1 1-1h1a1 1 0 0 0 1-1v-1a1 1 0 0 1 1-1h.172a2 2 0 0 0 1.414-.586l.814-.814a6.5 6.5 0 1 0-4-4z M18.3 7.5a1.8 1.8 0 1 0-3.6 0a1.8 1.8 0 1 0 3.6 0z"
            ).toNodes(),
            pathFillType = PathFillType.EvenOdd, fill = SolidColor(Color.Black),
            stroke = SolidColor(Color.Black), strokeLineWidth = 1f, strokeLineJoin = StrokeJoin.Round
        )
        clearGroup()
    }.build()
}
