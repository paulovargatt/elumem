package com.paulo.elumem.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/** The line icons of direction B: 24-unit grid, 1.75 stroke, round caps and joins. Tint with Icon's tint. */
object LumenIcons {
    private fun circle(cx: Float, cy: Float, r: Float) = "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0Z"
    private fun rect(x: Float, y: Float, w: Float, h: Float, rx: Float) =
        "M${x + rx} ${y}H${x + w - rx}A$rx $rx 0 0 1 ${x + w} ${y + rx}V${y + h - rx}A$rx $rx 0 0 1 ${x + w - rx} ${y + h}" +
            "H${x + rx}A$rx $rx 0 0 1 $x ${y + h - rx}V${y + rx}A$rx $rx 0 0 1 ${x + rx} ${y}Z"

    private fun icon(name: String, vararg paths: String, filled: Set<Int> = emptySet(), stroke: Float = 1.75f): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEachIndexed { i, d ->
                addPath(
                    pathData = addPathNodes(d),
                    fill = if (i in filled) SolidColor(Color.Black) else null,
                    stroke = SolidColor(Color.Black),
                    strokeLineWidth = stroke,
                    strokeLineCap = StrokeCap.Round,
                    strokeLineJoin = StrokeJoin.Round,
                )
            }
        }.build()

    val Layers = icon("layers", "M12 3 21 8l-9 5-9-5 9-5Z", "m3 12.5 9 5 9-5", "m3 16.5 9 5 9-5")
    val Waveform = icon("waveform", "M3 10.5v3", "M7 7v10", "M11 4v16", "M15 8v8", "M19 5.5v13")
    val Mic = icon("mic", rect(9f, 3f, 6f, 11f, 3f), "M5.5 11a6.5 6.5 0 0 0 13 0", "M12 17.5V21")
    val Paperclip = icon("clip", "m20 11.5-8.2 8.2a5 5 0 0 1-7.1-7.1l8.5-8.5a3.3 3.3 0 0 1 4.7 4.7l-8.5 8.5a1.7 1.7 0 0 1-2.4-2.4l7.8-7.8")
    val ArrowRight = icon("arrow-right", "M5 12h14", "m13 6 6 6-6 6")
    val ArrowLeft = icon("arrow-left", "M19 12H5", "m11 6-6 6 6 6")
    val ArrowUp = icon("arrow-up", "M12 19V5", "m6 11 6-6 6 6", stroke = 2.1f)
    val ArrowDown = icon("arrow-down", "M12 5v14", "m6 13 6 6 6-6")
    val ChevronDown = icon("chevron-down", "m6 9 6 6 6-6")
    val ChevronUp = icon("chevron-up", "m6 15 6-6 6 6")
    val ChevronRight = icon("chevron-right", "m9 6 6 6-6 6")
    val Expand = icon("expand", "m8 9 4-4 4 4", "m8 15 4 4 4-4")
    val Collapse = icon("collapse", "m8 5 4 4 4-4", "m8 19 4-4 4 4")
    val Play = icon("play", "M8 5.5v13l10-6.5-10-6.5Z", filled = setOf(0))
    val Pause = icon("pause", "M9 5.5v13", "M15 5.5v13")
    val Stop = icon("stop", rect(6.5f, 6.5f, 11f, 11f, 2.5f), filled = setOf(0))
    val Check = icon("check", "m5 12.5 4.5 4.5L19 7.5")
    val Trash = icon("trash", "M4 7h16", "M9.5 7V4.5h5V7", "m6 7 1 12a2 2 0 0 0 2 2h6a2 2 0 0 0 2-2l1-12", "M10 11v6", "M14 11v6")
    val Moon = icon("moon", "M20 14.5A8 8 0 1 1 9.5 4a6.5 6.5 0 0 0 10.5 10.5Z")
    val Globe = icon("globe", circle(12f, 12f, 9f), "M3 12h18", "M12 3a14 14 0 0 1 0 18a14 14 0 0 1 0-18Z")
    val Search = icon("search", circle(11f, 11f, 7f), "m20 20-4-4")
    val Calendar = icon("calendar", rect(3.5f, 5f, 17f, 15.5f, 3f), "M3.5 10h17", "M8 3v4", "M16 3v4")
    val Message = icon("message", "M20 12a8 8 0 0 1-11.6 7.1L4 20l1-4.2A8 8 0 1 1 20 12Z")
    val Link = icon("link", "M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1", "M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1")
    val Target = icon("target", circle(12f, 12f, 8.5f), circle(12f, 12f, 4.5f), circle(12f, 12f, 0.75f))
    val Bulb = icon("bulb", "M9 18h6", "M10 21h4", "M12 3a6 6 0 0 0-3.6 10.8c.7.6 1.1 1.3 1.1 2.2h5c0-.9.4-1.6 1.1-2.2A6 6 0 0 0 12 3Z")
    val Key = icon("key", circle(8f, 15f, 4.5f), "M11.2 11.8 20 3", "m17 6 3 3", "m14.5 8.5 2 2")
    val Clock = icon("clock", circle(12f, 12f, 8.5f), "M12 7.5V12l3 2")
    val Alert = icon("alert", circle(12f, 12f, 9f), "M12 7.5v5.5", "M12 16.4v.1")
    val Retry = icon("retry", "M4 12a8 8 0 0 1 13.7-5.6L20 8.5", "M20 4v4.5h-4.5", "M20 12a8 8 0 0 1-13.7 5.6L4 15.5", "M4 20v-4.5h4.5")
    val Close = icon("close", "M6 6l12 12", "M18 6 6 18")
    val Image = icon("image", rect(3.5f, 4.5f, 17f, 15f, 3f), circle(9f, 10f, 1.75f), "m20.5 16-4.8-4.8a1.5 1.5 0 0 0-2.1 0L6 18.8")
    val Bell = icon("bell", "M6 16V11a6 6 0 0 1 12 0v5l1.5 2h-15L6 16Z", "M10 20.5a2.2 2.2 0 0 0 4 0")
    val Server = icon("server", rect(4f, 4f, 16f, 7f, 2.5f), rect(4f, 13f, 16f, 7f, 2.5f), "M8 7.5h.01", "M8 16.5h.01")
    val LogOut = icon("logout", "M14 4h3a3 3 0 0 1 3 3v10a3 3 0 0 1-3 3h-3", "M10 16.5 5.5 12 10 7.5", "M5.5 12H15")
    val Gauge = icon("gauge", "M4.5 16.5a8 8 0 1 1 15 0", "M12 13.5l3.5-3.5")
    val Tool = icon("tool", "M14.7 6.3a4 4 0 0 0 5 5L12 19a2.1 2.1 0 0 1-3-3l7.7-7.7Z", "M14.7 6.3 17 4")
    val File = icon("file", "M6 3.5h8l4 4v13H6Z", "M14 3.5v4h4")
    val Sparkle = icon("sparkle", "M12 4c.6 3.9 2.1 5.4 6 6-3.9.6-5.4 2.1-6 6-.6-3.9-2.1-5.4-6-6 3.9-.6 5.4-2.1 6-6Z")
    val Agent = icon("agent", circle(12f, 9f, 3.5f), "M5.5 19.5a6.5 6.5 0 0 1 13 0")
    val Copy = icon("copy", rect(8.5f, 8.5f, 11.5f, 11.5f, 2.5f), "M15.5 8.5V6.5a2.5 2.5 0 0 0-2.5-2.5H6.5A2.5 2.5 0 0 0 4 6.5V13a2.5 2.5 0 0 0 2.5 2.5h2")
}
