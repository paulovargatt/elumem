package com.paulo.elumem.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.paulo.elumem.data.Reminder
import com.paulo.elumem.ui.brand.LocalMarkFrozenTime
import com.paulo.elumem.ui.screens.RemindersActions
import com.paulo.elumem.ui.screens.RemindersScreen
import com.paulo.elumem.ui.screens.reminderWhen
import com.paulo.elumem.ui.theme.ElumemTheme
import com.paulo.elumem.ui.theme.Lumen
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** Lembretes: its words for a time, the screen rendered to build/shots, and cancelling one. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class RemindersShotTest {
    @get:Rule val rule = createComposeRule()

    private val zone = ZoneId.of("America/Sao_Paulo")
    private val today = LocalDate.of(2026, 12, 6) // a Sunday
    private fun at(day: Int, h: Int, m: Int, month: Int = 12, year: Int = 2026) =
        LocalDateTime.of(year, month, day, h, m).atZone(zone).toInstant().toEpochMilli()

    private val some = listOf(
        Reminder(1, at(6, 14, 30), "", "say", "Ligar para o João sobre o orçamento da obra", listOf(at(6, 14, 30))),
        Reminder(2, at(7, 8, 0), "day", "say", "Tomar o remédio", listOf(at(7, 8, 0), at(8, 8, 0))),
        Reminder(3, at(9, 19, 0), "", "wake", "Perguntar como foi a prova da Lúcia", listOf(at(9, 19, 0))),
        Reminder(4, at(12, 9, 0, month = 1, year = 2027), "year", "say", "Aniversário da mãe", listOf(at(12, 9, 0, month = 1, year = 2027))),
    )

    @Test fun whenInWords() {
        assertEquals("hoje, 14:30", reminderWhen(at(6, 14, 30), today, zone))
        assertEquals("amanhã, 9:00", reminderWhen(at(7, 9, 0), today, zone))
        assertEquals("qua, 9:05", reminderWhen(at(9, 9, 5), today, zone))
        assertEquals("20 dez, 8:00", reminderWhen(at(20, 8, 0), today, zone))
        assertEquals("12 jan 2028, 9:00", reminderWhen(at(12, 9, 0, month = 1, year = 2028), today, zone))
        assertEquals("5 dez, 9:00", reminderWhen(at(5, 9, 0), today, zone)) // overdue: the server was away
    }

    @Test fun list() {
        rule.shoot("reminders") {
            Box(Modifier.fillMaxSize().background(Lumen.Ground).padding(top = 40.dp)) {
                RemindersScreen(some, offline = false, actions = object : RemindersActions {}, today = today, zone = zone)
            }
        }
        rule.onNodeWithText("Ligar para o João sobre o orçamento da obra").assertIsDisplayed()
        rule.onNodeWithText("hoje, 14:30").assertIsDisplayed()
        rule.onNodeWithText("amanhã, 8:00 · todo dia").assertIsDisplayed()
        rule.onNodeWithText("qua, 19:00 · o Elumem retoma o assunto").assertIsDisplayed()
        rule.onNodeWithText("12 jan 2027, 9:00 · todo ano").assertIsDisplayed()
    }

    @Test fun emptyAndOffline() {
        rule.shoot("reminders-empty") {
            Box(Modifier.fillMaxSize().background(Lumen.Ground).padding(top = 40.dp)) {
                RemindersScreen(emptyList(), offline = true, actions = object : RemindersActions {}, today = today, zone = zone)
            }
        }
        rule.onNodeWithText("Nenhum lembrete").assertIsDisplayed()
        rule.onNodeWithText("Sem conexão com o servidor. Esta é a última lista que o celular guardou.").assertIsDisplayed()
    }

    @Test fun cancelAsksFirst() {
        var cancelled = -1L
        val actions = object : RemindersActions {
            override fun cancel(id: Long) { cancelled = id }
        }
        rule.setContent {
            CompositionLocalProvider(LocalMarkFrozenTime provides 1.3f) {
                ElumemTheme(fonts = FontFamily.Default, reducedMotion = true) {
                    RemindersScreen(some.take(1), offline = false, actions = actions, today = today, zone = zone)
                }
            }
        }
        rule.onNodeWithContentDescription("Cancelar lembrete").performClick()
        rule.onNodeWithText("Cancelar este lembrete?").assertIsDisplayed()
        assertEquals(-1L, cancelled)
        rule.onNodeWithText("Cancelar lembrete").performClick()
        rule.waitForIdle()
        assertEquals(1L, cancelled)
    }
}
