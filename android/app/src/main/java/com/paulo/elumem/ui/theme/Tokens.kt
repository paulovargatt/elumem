package com.paulo.elumem.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

/**
 * One full set of colors. Direction "B · Luz" is the light one (the default, always); its night is for reading
 * in the dark, switched by the lamp in the chat's top bar (never by the system setting).
 */
@Immutable
class LumenPalette(
    val accent: Color,
    val accentPressed: Color,
    val onAccent: Color,
    val ink: Color,
    val ink2: Color,
    val muted: Color,
    val ground: Color,
    val surface: Color,
    val glass: Color,
    val chip: Color,
    val chipPressed: Color,
    val sheet2: Color,
    val accentSoft: Color,
    val accentWash: Color,
    val accentLine: Color,
    val accentBar: Color,
    val shadow: Color,
    val hairline: Color,
    val divider: Color,
    val ring: Color,
    val ringGlass: Color,
    val danger: Color,
    val dangerSoft: Color,
    val positive: Color,
    val highlight: Color,
    val shimmer: Color,
    val code: Color,
    val diffAddBg: Color,
    val diffAddInk: Color,
    val diffDelBg: Color,
    val diffDelInk: Color,
    val selection: Color,
)

/**
 * The colors the app draws with. Every value follows [LumenMode]: reading one in composition or in a draw
 * block subscribes to the mode, so the whole app repaints when the lamp is switched. Do not copy a value
 * into a top-level `val` or a `remember {}` without the mode as a key: it would keep the old mode's color.
 */
object Lumen {
    /** Direction "B · Luz": one electric indigo on cool paper, soft layered depth. Brand tokens win where they differ. */
    val Light = LumenPalette(
        accent = Color(0xFF3D4BF5),
        accentPressed = Color(0xFF3240E0),
        onAccent = Color(0xFFFBFCFF),
        ink = Color(0xFF12141C),
        ink2 = Color(0xFF3F4556),
        muted = Color(0xFF5A6072),
        ground = Color(0xFFF4F6FB),
        surface = Color(0xFFFCFDFF),
        glass = Color(0xF5FCFDFF), // ~ rgba(252,253,255,.96): no backdrop blur on Android, so text scrolling under glass must not show through
        chip = Color(0xFFECEFF6),
        chipPressed = Color(0xFFE2E6F0),
        sheet2 = Color(0xFFE6E9F2), // the second sheet peeking under a summary block
        accentSoft = Color(0xFFEBEDFE), // accent at 10 % over the surface
        accentWash = Color(0xFFF0F1FC), // 5 % over #F6F7FC
        accentLine = Color(0xFFC5CAFC), // 30 %
        accentBar = Color(0xFFC9CDFC), // 28 %, unplayed waveform bars
        shadow = Color(0xFF121628),
        hairline = Color(0x14121628), // 8 %
        divider = Color(0x12121628), // 7 %
        ring = Color(0x0D121628), // 5 %
        ringGlass = Color(0x0F121628), // 6 %
        danger = Color(0xFFD23A4E),
        dangerSoft = Color(0xFFFCEBEE),
        positive = Color(0xFF1F9D6A),
        highlight = Color(0xFFFFFFFF), // the 1 dp top light of glass
        shimmer = Color(0x8CFFFFFF), // the skeleton's sweep
        code = Color(0xFFEEF0F7),
        diffAddBg = Color(0x1F1F9D6A),
        diffAddInk = Color(0xFF136B48),
        diffDelBg = Color(0x1FD23A4E),
        diffDelInk = Color(0xFF9C2233),
        selection = Color(0x403D4BF5),
    )

    /**
     * "B · Noite": the same indigo, lifted so it still reads on ink (links 6:1 on the ground), on a cool near-black
     * that is never pure black (no smearing while scrolling on OLED). Text is off-white, not white, against glare;
     * depth comes from lighter surfaces and white hairlines, since shadows vanish on dark. A lifted indigo is too
     * light for white labels, so filled accent carries deep-ink text instead (6:1), as Material's dark schemes do.
     */
    val Dark = LumenPalette(
        accent = Color(0xFF7C86FF),
        accentPressed = Color(0xFF6E79F7),
        onAccent = Color(0xFF0B0E2A),
        ink = Color(0xFFE7E9F1),
        ink2 = Color(0xFFB6BBCB),
        muted = Color(0xFF8D93A6),
        ground = Color(0xFF0E1017),
        surface = Color(0xFF171A25),
        glass = Color(0xF51A1D29),
        chip = Color(0xFF242837),
        chipPressed = Color(0xFF2D3244),
        sheet2 = Color(0xFF1F2331),
        accentSoft = Color(0xFF1F2350), // accent labels on it stay above 4.5:1
        accentWash = Color(0xFF1B1F3C),
        accentLine = Color(0xFF3D4596),
        accentBar = Color(0xFF363D82),
        shadow = Color(0xFF000000),
        hairline = Color(0x1AFFFFFF), // 10 %
        divider = Color(0x14FFFFFF), // 8 %
        ring = Color(0x10FFFFFF), // 6 %
        ringGlass = Color(0x17FFFFFF), // 9 %
        danger = Color(0xFFFF6E80),
        dangerSoft = Color(0xFF3B1E27),
        positive = Color(0xFF41D49A),
        highlight = Color(0x14FFFFFF),
        shimmer = Color(0x14FFFFFF),
        code = Color(0xFF1D2131),
        diffAddBg = Color(0x2E41D49A),
        diffAddInk = Color(0xFF7DE6BA),
        diffDelBg = Color(0x33FF6E80),
        diffDelInk = Color(0xFFFFA3AE),
        selection = Color(0x597C86FF),
    )

    /** The palette of the current mode. */
    val palette: LumenPalette get() = if (LumenMode.dark) Dark else Light

    val Accent: Color get() = palette.accent
    val AccentPressed: Color get() = palette.accentPressed
    val OnAccent: Color get() = palette.onAccent
    val Ink: Color get() = palette.ink
    val Ink2: Color get() = palette.ink2
    val Muted: Color get() = palette.muted
    val Ground: Color get() = palette.ground
    val Surface: Color get() = palette.surface
    val Glass: Color get() = palette.glass
    val Chip: Color get() = palette.chip
    val ChipPressed: Color get() = palette.chipPressed
    val Sheet2: Color get() = palette.sheet2

    /** accent mixed into the surface */
    val AccentSoft: Color get() = palette.accentSoft
    val AccentWash: Color get() = palette.accentWash
    val AccentLine: Color get() = palette.accentLine
    val AccentBar: Color get() = palette.accentBar

    val Shadow: Color get() = palette.shadow
    val Hairline: Color get() = palette.hairline
    val Divider: Color get() = palette.divider
    val Ring: Color get() = palette.ring
    val RingGlass: Color get() = palette.ringGlass

    val Danger: Color get() = palette.danger
    val DangerSoft: Color get() = palette.dangerSoft
    val Positive: Color get() = palette.positive

    /** The 1 dp light along the top edge of glass and lit buttons. */
    val Highlight: Color get() = palette.highlight
    /** The light sweep of loading placeholders. */
    val Shimmer: Color get() = palette.shimmer
    /** Code and file cards. */
    val Code: Color get() = palette.code
    val DiffAddBg: Color get() = palette.diffAddBg
    val DiffAddInk: Color get() = palette.diffAddInk
    val DiffDelBg: Color get() = palette.diffDelBg
    val DiffDelInk: Color get() = palette.diffDelInk
    /** Selected text. */
    val Selection: Color get() = palette.selection
}
