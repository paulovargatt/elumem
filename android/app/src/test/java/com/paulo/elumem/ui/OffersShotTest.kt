package com.paulo.elumem.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.paulo.elumem.chat.ChatItem
import com.paulo.elumem.chat.ChatUi
import com.paulo.elumem.chat.Conn
import com.paulo.elumem.chat.Md
import com.paulo.elumem.data.Offer
import com.paulo.elumem.data.OfferOption
import com.paulo.elumem.ui.brand.LocalMarkFrozenTime
import com.paulo.elumem.ui.screens.ConversationActions
import com.paulo.elumem.ui.screens.ConversationScreen
import com.paulo.elumem.ui.theme.ElumemTheme
import com.paulo.elumem.ui.theme.Lumen
import com.paulo.elumem.ui.theme.LumenMode
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/** What Elumem offers to schedule, as cards above the composer: rendered to build/shots, and what a tap asks for. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class OffersShotTest {
    @get:Rule val rule = createComposeRule()

    private val zone = ZoneId.systemDefault()
    private val today = LocalDate.now(zone)
    private fun at(days: Long, h: Int, m: Int) = today.plusDays(days).atTime(LocalTime.of(h, m)).atZone(zone).toInstant().toEpochMilli()
    private fun time(days: Long, h: Int, m: Int) = today.plusDays(days).atTime(h, m).atZone(zone).toInstant().toEpochMilli()

    private val chat = ChatUi(
        connection = Conn.Online, busy = false, loading = false,
        items = listOf(
            ChatItem.Day("Hoje", today),
            ChatItem.User(1, "A ração do Thor tá acabando, preciso comprar. E quinta tem o dentista às 15h, na Clínica Sorriso", emptyList(), time(0, 10, 31)),
            ChatItem.Tool(2, "Sugeriu um lembrete: Comprar ração para o Thor", null),
            ChatItem.Tool(3, "Sugeriu marcar na agenda: Dentista", null),
            ChatItem.Assistant(4, Md.parse("Quer que eu te lembre da ração amanhã cedo? E o dentista eu posso deixar na sua agenda."), time(0, 10, 32)),
        ),
    )
    private val offers = listOf(
        Offer(1, "remind", "Comprar ração para o Thor", options = listOf(OfferOption(0, at(1, 9, 0)), OfferOption(1, at(1, 18, 30)))),
        Offer(2, "event", "Dentista", "Clínica Sorriso", options = listOf(OfferOption(0, at(1, 15, 0)))),
    )

    @After fun tearDown() {
        LumenMode.force(false)
    }

    @Composable
    private fun phone(content: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize().background(Lumen.Ground).padding(top = 40.dp)) { content() }
    }

    @Test fun cards() {
        rule.shoot("B-Conversa-sugestoes") {
            phone { ConversationScreen(chat, object : ConversationActions {}, offers = offers, today = today) }
        }
        rule.onNodeWithText("Comprar ração para o Thor").assertIsDisplayed()
        rule.onNodeWithText("Sugestão de lembrete").assertIsDisplayed()
        rule.onNodeWithText("Amanhã · 09:00").assertIsDisplayed()
        rule.onNodeWithText("Amanhã · 18:30").assertIsDisplayed()
        rule.onNodeWithText("Sugestão de compromisso").assertIsDisplayed()
        rule.onNodeWithText("Clínica Sorriso").assertIsDisplayed()
        rule.onNodeWithText("Amanhã · 15:00").assertIsDisplayed()
    }

    @Test fun cardsAtNight() {
        LumenMode.force(true)
        rule.shoot("N-Conversa-sugestoes") {
            phone { ConversationScreen(chat, object : ConversationActions {}, offers = offers.take(1), today = today) }
        }
        rule.onNodeWithText("Amanhã · 09:00").assertIsDisplayed()
    }

    @Test fun aTapAsksForIt() {
        val taken = ArrayList<Pair<Long, Int>>()
        val refused = ArrayList<Long>()
        val actions = object : ConversationActions {
            override fun takeOffer(id: Long, n: Int, done: () -> Unit) { taken += id to n }
            override fun refuseOffer(id: Long) { refused += id }
        }
        rule.setContent {
            CompositionLocalProvider(LocalMarkFrozenTime provides 1.3f) {
                ElumemTheme(fonts = FontFamily.Default, reducedMotion = true) {
                    ConversationScreen(chat, actions, offers = offers.take(1), today = today)
                }
            }
        }
        rule.onNodeWithText("Amanhã · 18:30").performClick()
        rule.waitForIdle()
        assertEquals(listOf(1L to 1), taken)
        // while it is told to the server the other time rests: a second tap asks for nothing
        rule.onNodeWithText("Amanhã · 09:00").performClick()
        rule.waitForIdle()
        assertEquals(1, taken.size)
        rule.onNodeWithContentDescription("Agora não").performClick()
        rule.waitForIdle()
        assertEquals(listOf(1L), refused)
    }
}
