package com.paulo.elumem.ui.theme

import androidx.compose.ui.graphics.Color

/** Direction "B · Luz": one electric indigo on cool paper, soft layered depth. Brand tokens win where they differ. */
object Lumen {
    val Accent = Color(0xFF3D4BF5)
    val AccentPressed = Color(0xFF3240E0)
    val OnAccent = Color(0xFFFBFCFF)
    val Ink = Color(0xFF12141C)
    val Ink2 = Color(0xFF3F4556)
    val Muted = Color(0xFF5A6072)
    val Ground = Color(0xFFF4F6FB)
    val Surface = Color(0xFFFCFDFF)
    val Glass = Color(0xF5FCFDFF) // ~ rgba(252,253,255,.96): no backdrop blur on Android, so text scrolling under glass must not show through
    val Chip = Color(0xFFECEFF6)
    val ChipPressed = Color(0xFFE2E6F0)
    val Sheet2 = Color(0xFFE6E9F2) // the second sheet peeking under a summary block

    /** accent mixed into the surface */
    val AccentSoft = Color(0xFFEBEDFE) // 10 %
    val AccentWash = Color(0xFFF0F1FC) // 5 % over #F6F7FC
    val AccentLine = Color(0xFFC5CAFC) // 30 %
    val AccentBar = Color(0xFFC9CDFC) // 28 %, unplayed waveform bars

    val Shadow = Color(0xFF121628)
    val Hairline = Color(0x14121628) // 8 %
    val Divider = Color(0x12121628) // 7 %
    val Ring = Color(0x0D121628) // 5 %
    val RingGlass = Color(0x0F121628) // 6 %

    val Danger = Color(0xFFD23A4E)
    val DangerSoft = Color(0xFFFCEBEE)
    val Positive = Color(0xFF1F9D6A)
}
