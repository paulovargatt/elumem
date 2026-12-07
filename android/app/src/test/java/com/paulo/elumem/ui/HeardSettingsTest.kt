package com.paulo.elumem.ui

import android.app.Application
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.font.FontFamily
import com.paulo.elumem.data.Account
import com.paulo.elumem.ui.brand.LocalMarkFrozenTime
import com.paulo.elumem.ui.screens.SettingsActions
import com.paulo.elumem.ui.screens.SettingsContent
import com.paulo.elumem.ui.theme.ElumemTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "Conversas do WhatsApp" in Ajustes: one switch, and nothing else to choose. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class HeardSettingsTest {
    @get:Rule val rule = createComposeRule()

    @Test fun oneSwitch() {
        var toggled = 0
        val actions = object : SettingsActions {
            override fun whatsapp() { toggled++ }
        }
        val heard = mutableStateOf(false)
        rule.setContent {
            CompositionLocalProvider(LocalMarkFrozenTime provides 1.3f) {
                ElumemTheme(fonts = FontFamily.Default, reducedMotion = true) {
                    SettingsContent(Account("7", "ana", "Ana", false), null, true, "https://elumem.test", "0.5.0", actions, Modifier.verticalScroll(rememberScrollState()), heard = heard.value)
                }
            }
        }
        rule.onNodeWithText("Só o que chega, lido à noite").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Conversas do WhatsApp").performScrollTo().assertIsOff().performClick()
        assertEquals(1, toggled)
        heard.value = true
        rule.waitForIdle()
        rule.onNodeWithText("Conversas do WhatsApp").assertIsOn()
    }
}
