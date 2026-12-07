package com.paulo.elumem.ui.theme

import android.content.res.Configuration
import android.provider.Settings
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.googlefonts.Font
import androidx.compose.ui.text.googlefonts.GoogleFont
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.paulo.elumem.R

private val provider = GoogleFont.Provider(
    providerAuthority = "com.google.android.gms.fonts",
    providerPackage = "com.google.android.gms",
    certificates = R.array.elumem_font_certs,
)

/**
 * Manrope from the Google Fonts provider. Until it arrives (or on devices without Play services) Compose draws
 * the platform sans-serif, so text is never invisible.
 */
val Manrope: FontFamily = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold, FontWeight.ExtraBold).flatMap { w ->
        listOf(Font(GoogleFont("Manrope"), provider, w), Font(GoogleFont("Manrope"), provider, w, FontStyle.Italic))
    },
)

/**
 * The type scale of direction B (sizes in sp: they follow the person's font scale). The same in both lamp modes:
 * a different weight or tracking in the dark would re-wrap every message on the switch, so text would jump at the
 * edge of the reveal and long chats would lose their scroll position. Only colors change.
 */
@Immutable
class LumenType(private val f: FontFamily) {
    private fun s(size: Int, line: Int, w: FontWeight, track: TextUnit = 0.em, italic: Boolean = false, tabular: Boolean = false) = TextStyle(
        fontFamily = f, fontSize = size.sp, lineHeight = line.sp, fontWeight = w, letterSpacing = track,
        fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
        fontFeatureSettings = if (tabular) "tnum" else null,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
    )

    val timer = s(64, 72, FontWeight.Bold, (-0.045).em, tabular = true)
    val title = s(22, 28, FontWeight.ExtraBold, (-0.03).em)
    val brand = s(16, 24, FontWeight.ExtraBold, (-0.02).em)
    val lead = s(17, 26, FontWeight.Medium, (-0.005).em)
    val body = s(16, 24, FontWeight.Medium)
    /** The assistant's replies: a touch more leading than [body], so long answers read like a page. */
    val reading = s(16, 26, FontWeight.Medium, 0.002.em)
    val bodyStrong = s(16, 24, FontWeight.Bold)
    val rowTitle = s(15, 20, FontWeight.SemiBold)
    val section = s(15, 20, FontWeight.ExtraBold, (-0.01).em)
    val label = s(14, 20, FontWeight.SemiBold)
    val thought = s(14, 20, FontWeight.Normal, italic = true)
    val caption = s(13, 20, FontWeight.Medium)
    val tool = s(13, 20, FontWeight.SemiBold)
    val meta = s(12, 16, FontWeight.SemiBold, 0.01.em, tabular = true)
    val tiny = s(11, 14, FontWeight.Medium, 0.01.em)
    val button = s(16, 24, FontWeight.Bold, (-0.005).em)
    val buttonBig = s(17, 24, FontWeight.Bold, (-0.005).em)
    val code = s(24, 32, FontWeight.Bold, 0.16.em, tabular = true)
    val mono = TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp, lineHeight = 19.sp)
}

val LocalLumenType = staticCompositionLocalOf { LumenType(FontFamily.Default) }

/** True when the person turned animations off: the mark and screens then show states without motion. */
val LocalReducedMotion = staticCompositionLocalOf { false }

object Elumem {
    val type: LumenType @Composable get() = LocalLumenType.current
    val reducedMotion: Boolean @Composable get() = LocalReducedMotion.current
    /** True in the lamp's dark mode. */
    val dark: Boolean get() = LumenMode.dark
}

/**
 * The app theme. [fonts] is Manrope in the app; tests pass a local family so nothing waits for a provider.
 * [reducedMotion] null = follow the system animator scale. Light or dark comes from [LumenMode] (the lamp).
 */
@Composable
fun ElumemTheme(fonts: FontFamily = Manrope, reducedMotion: Boolean? = null, content: @Composable () -> Unit) {
    val ctx = LocalContext.current
    val reduced = reducedMotion ?: remember {
        runCatching { Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
    }
    val dark = LumenMode.dark
    val type = remember(fonts) { LumenType(fonts) }
    val colors = colorScheme(dark)
    // isSystemInDarkTheme() reads the night bits of the configuration; Material (the bottom sheet's dialog window
    // picks its bar icon colors from it) must see the lamp, not the system setting
    val base = LocalConfiguration.current
    val config = remember(base, dark) {
        Configuration(base).apply {
            uiMode = (uiMode and Configuration.UI_MODE_NIGHT_MASK.inv()) or
                (if (dark) Configuration.UI_MODE_NIGHT_YES else Configuration.UI_MODE_NIGHT_NO)
        }
    }
    val typography = Typography(
        bodyLarge = type.body, bodyMedium = type.caption, bodySmall = type.meta, titleLarge = type.title,
        titleMedium = type.rowTitle, labelLarge = type.button, labelMedium = type.meta, labelSmall = type.tiny,
    )
    val selection = TextSelectionColors(handleColor = Lumen.Accent, backgroundColor = Lumen.Selection)
    CompositionLocalProvider(LocalConfiguration provides config) {
        MaterialTheme(colorScheme = colors, typography = typography) {
            CompositionLocalProvider(
                LocalLumenType provides type, LocalReducedMotion provides reduced, LocalTextSelectionColors provides selection,
                content = content,
            )
        }
    }
}

private fun colorScheme(dark: Boolean): ColorScheme {
    val p = if (dark) Lumen.Dark else Lumen.Light
    return if (dark) darkColorScheme(
        primary = p.accent, onPrimary = p.onAccent, primaryContainer = p.accentSoft, onPrimaryContainer = p.ink,
        secondary = p.ink2, onSecondary = p.surface, background = p.ground, onBackground = p.ink,
        surface = p.surface, onSurface = p.ink, surfaceVariant = p.chip, onSurfaceVariant = p.muted,
        surfaceContainer = p.surface, surfaceContainerLow = p.surface, surfaceContainerHigh = p.surface,
        surfaceContainerHighest = p.chip, outline = p.hairline, outlineVariant = p.divider,
        error = p.danger, onError = p.onAccent, scrim = p.shadow,
    ) else lightColorScheme(
        primary = p.accent, onPrimary = p.onAccent, primaryContainer = p.accentSoft, onPrimaryContainer = p.accent,
        secondary = p.ink2, onSecondary = p.surface, background = p.ground, onBackground = p.ink,
        surface = p.surface, onSurface = p.ink, surfaceVariant = p.chip, onSurfaceVariant = p.muted,
        surfaceContainer = p.surface, surfaceContainerLow = p.surface, surfaceContainerHigh = p.surface,
        surfaceContainerHighest = p.chip, outline = p.hairline, outlineVariant = p.divider,
        error = p.danger, onError = p.onAccent, scrim = p.shadow,
    )
}

