package com.paulo.elumem.ui

import android.app.Application
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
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

/**
 * What Play asks of Ajustes: the privacy policy always one tap away; and, without USE_EXACT_ALARM, a row that asks
 * the system's leave for reminders at their minute, there only while it is not given.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class PlaySettingsTest {
    @get:Rule val rule = createComposeRule()

    @Test fun privacyAndExactAlarms() {
        var privacy = 0
        var exactAsked = 0
        val actions = object : SettingsActions {
            override fun privacy() { privacy++ }
            override fun exactAlarms() { exactAsked++ }
        }
        val exact = mutableStateOf(false)
        rule.setContent {
            CompositionLocalProvider(LocalMarkFrozenTime provides 1.3f) {
                ElumemTheme(fonts = FontFamily.Default, reducedMotion = true) {
                    SettingsContent(Account("7", "ana", "Ana", false), null, true, "https://elumem.test", "0.6.0", actions, Modifier.verticalScroll(rememberScrollState()), exact = exact.value)
                }
            }
        }
        rule.onNodeWithText("Política de privacidade").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(1, privacy)
        rule.onNodeWithText("Lembretes no minuto certo").performScrollTo().assertIsDisplayed().performClick()
        assertEquals(1, exactAsked)
        exact.value = true
        rule.waitForIdle()
        rule.onNodeWithText("Lembretes no minuto certo").assertDoesNotExist()
    }
}
