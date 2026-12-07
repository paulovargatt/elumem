package com.paulo.elumem.ui

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.paulo.elumem.ui.components.LampButton
import com.paulo.elumem.ui.theme.ElumemTheme
import com.paulo.elumem.ui.theme.Lumen
import com.paulo.elumem.ui.theme.LumenMode
import com.paulo.elumem.ui.theme.ThemeRevealHost
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The lamp inside [ThemeRevealHost], the way the app hosts it. Here the frame's capture gives nothing, so the mode
 * flips with no circle: this covers the host and quick taps, not the capture a phone does.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class RevealTest {
    @get:Rule val rule = createComposeRule()

    @After fun light() = LumenMode.force(false)

    /** The frozen frame handed over, so the circle's drawing runs: on a phone this overflowed the stack (0.2.0). */
    @Test fun theCircleDrawsOverTheFrozenFrame() {
        rule.mainClock.autoAdvance = false
        val frame = Bitmap.createBitmap(824, 1830, Bitmap.Config.ARGB_8888).apply { eraseColor(Lumen.Light.ground.toArgb()) }.asImageBitmap()
        rule.setContent {
            ElumemTheme(fonts = FontFamily.Default, reducedMotion = false) {
                ThemeRevealHost(capture = { frame }) {
                    Box(Modifier.fillMaxSize().background(Lumen.Ground)) {
                        Column(Modifier.padding(24.dp)) {
                            LampButton()
                            Text("uma conversa qualquer", color = Lumen.Ink)
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(100)
        rule.onNodeWithContentDescription("Modo escuro").performClick()
        for (i in 0 until 12) rule.mainClock.advanceTimeBy(16)
        assertEquals(true, LumenMode.dark)
        rule.save("reveal-mid")
        // a tap in the middle starts over from what is on screen
        rule.onNodeWithContentDescription("Modo escuro").performClick()
        for (i in 0 until 12) rule.mainClock.advanceTimeBy(16)
        assertEquals(false, LumenMode.dark)
        rule.mainClock.advanceTimeBy(2000)
        rule.save("reveal-end")
    }

    @Test fun lampSwitchesThroughTheReveal() {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ElumemTheme(fonts = FontFamily.Default, reducedMotion = false) {
                ThemeRevealHost {
                    Box(Modifier.fillMaxSize().background(Lumen.Ground)) {
                        Column(Modifier.padding(24.dp)) {
                            LampButton()
                            Text("uma conversa qualquer", color = Lumen.Ink)
                        }
                    }
                }
            }
        }
        rule.mainClock.advanceTimeBy(100)
        rule.onNodeWithContentDescription("Modo escuro").performClick()
        rule.mainClock.advanceTimeBy(1000)
        assertEquals(true, LumenMode.dark)
        // two quick taps: off, and on again before the first settles
        rule.onNodeWithContentDescription("Modo escuro").performClick()
        for (i in 0 until 5) rule.mainClock.advanceTimeBy(16)
        rule.onNodeWithContentDescription("Modo escuro").performClick()
        rule.mainClock.advanceTimeBy(2000)
        assertEquals(true, LumenMode.dark)
    }
}
