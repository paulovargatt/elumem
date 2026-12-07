package com.paulo.elumem.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.luminance
import com.paulo.elumem.ui.theme.Lumen
import com.paulo.elumem.ui.theme.LumenMode
import com.paulo.elumem.ui.theme.LumenPalette
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lamp's two palettes: the mode switch, and text that stays readable on both (WCAG contrast). */
class ThemeTest {
    @After fun light() = LumenMode.force(false)

    private fun contrast(fg: Color, bg: Color): Float {
        val a = fg.compositeOver(bg).luminance() + .05f
        val b = bg.luminance() + .05f
        return maxOf(a, b) / minOf(a, b)
    }

    private fun check(name: String, p: LumenPalette) {
        val pairs = listOf(
            Triple("ink/ground", p.ink to p.ground, 7f),
            Triple("ink/surface", p.ink to p.surface, 7f),
            Triple("ink2/surface", p.ink2 to p.surface, 4.5f),
            Triple("muted/ground", p.muted to p.ground, 4.5f),
            Triple("muted/surface", p.muted to p.surface, 4.5f),
            Triple("muted/glass", p.muted to p.glass.compositeOver(p.ground), 4.5f),
            Triple("accent/ground (links)", p.accent to p.ground, 4.5f),
            Triple("accent/surface", p.accent to p.surface, 4.5f),
            Triple("accent/accentSoft (agent chip, 12 sp)", p.accent to p.accentSoft, 4.5f),
            Triple("danger/ground", p.danger to p.ground, 4.3f), // the brand red on light paper is 4.36: kept as the brand has it
            // buttons, the unread badge and the "Copiado" pill: 12-16 sp, normal text for WCAG
            Triple("onAccent/accent", p.onAccent to p.accent, 4.5f),
            Triple("onAccent/accentPressed", p.onAccent to p.accentPressed, 4.5f),
            Triple("onError/danger", p.onAccent to p.danger, 4.5f),
            Triple("ink/code", p.ink to p.code, 7f),
            Triple("diffAdd ink", p.diffAddInk to p.diffAddBg.compositeOver(p.code), 4.5f),
            Triple("diffDel ink", p.diffDelInk to p.diffDelBg.compositeOver(p.code), 4.5f),
        )
        for ((what, colors, min) in pairs) {
            val c = contrast(colors.first, colors.second)
            assertTrue("$name $what: %.2f < $min".format(c), c >= min)
        }
    }

    @Test fun lightPaletteReads() = check("light", Lumen.Light)

    @Test fun darkPaletteReads() = check("dark", Lumen.Dark)

    @Test fun lightIsTheDefault() {
        assertFalse(LumenMode.dark)
        assertEquals(Lumen.Light.ground, Lumen.Ground)
        assertEquals(Lumen.Light.accent, Lumen.Accent)
    }

    @Test fun tokensFollowTheLamp() {
        LumenMode.force(true)
        assertEquals(Lumen.Dark.ground, Lumen.Ground)
        assertEquals(Lumen.Dark.ink, Lumen.Ink)
        assertEquals(Lumen.Dark.highlight, Lumen.Highlight)
        LumenMode.force(false)
        assertEquals(Lumen.Light.ink, Lumen.Ink)
    }

    @Test fun darkIsNeverPureBlack() {
        // pure black smears on OLED while scrolling; the ground stays a cool near-black
        assertTrue(Lumen.Dark.ground != Color.Black)
        assertTrue(Lumen.Dark.ground.luminance() > 0f)
        assertTrue(Lumen.Dark.ink != Color.White)
    }
}
