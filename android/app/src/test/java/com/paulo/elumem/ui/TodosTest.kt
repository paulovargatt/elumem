package com.paulo.elumem.ui

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.paulo.elumem.chat.Calls
import com.paulo.elumem.chat.ChatTexts
import com.paulo.elumem.chat.Translate
import com.paulo.elumem.data.Account
import com.paulo.elumem.data.Api
import com.paulo.elumem.data.TestEnv
import com.paulo.elumem.data.Todo
import com.paulo.elumem.ui.brand.LocalMarkFrozenTime
import com.paulo.elumem.ui.screens.SettingsActions
import com.paulo.elumem.ui.screens.SettingsContent
import com.paulo.elumem.ui.screens.TodosActions
import com.paulo.elumem.ui.screens.TodosScreen
import com.paulo.elumem.ui.screens.todoDue
import com.paulo.elumem.ui.screens.todoSince
import com.paulo.elumem.ui.theme.ElumemTheme
import com.paulo.elumem.ui.theme.Lumen
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * Pendências: the list Elumem keeps of what the person needs to do. Fetched with the session, each item with the
 * day it is due by and since when it waits, ticked off with one tap; nothing is typed or set up here.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class TodosTest {
    @get:Rule val rule = createComposeRule()

    private val zone = ZoneId.of("America/Sao_Paulo")
    private val today = LocalDate.of(2026, 12, 7)
    private fun at(day: Int, h: Int, m: Int) = LocalDateTime.of(2026, 12, day, h, m).atZone(zone).toInstant().toEpochMilli()

    @Test fun theDayAnItemIsDueBy() {
        assertEquals("até hoje", todoDue("2026-12-07", today))
        assertEquals("até amanhã", todoDue("2026-12-08", today))
        assertEquals("até sex", todoDue("2026-12-11", today))
        assertEquals("até 14 dez", todoDue("2026-12-14", today))
        assertEquals("até 12 jan 2027", todoDue("2027-01-12", today))
        assertEquals("era para 5 dez", todoDue("2026-12-05", today))
        assertNull(todoDue("", today))
        assertNull(todoDue("sexta", today))
        assertEquals("anotada hoje", todoSince(at(7, 9, 0), today, zone))
        assertEquals("anotada ontem", todoSince(at(6, 23, 50), today, zone))
        assertEquals("anotada há 6 dias", todoSince(at(1, 12, 0), today, zone))
    }

    @Test fun fetchedWithTheSessionAndTicked() = runBlocking<Unit> {
        val env = TestEnv()
        try {
            env.signIn()
            val json = { code: Int, body: String -> MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body) }
            env.server.enqueue(json(200, """{"todos":[{"id":1,"text":"Ligar pro contador","due":"","made":5},{"id":2,"text":"Mandar o orçamento","due":"2026-12-11","made":9,"novo":true}]}"""))
            assertEquals(listOf(Todo(1, "Ligar pro contador", "", 5), Todo(2, "Mandar o orçamento", "2026-12-11", 9)), Api.todos(env.ctx))
            val list = env.server.takeRequest(5, TimeUnit.SECONDS)!!
            assertEquals("/api/todos", list.requestUrl!!.encodedPath)
            assertEquals("GET", list.method)
            assertEquals("Bearer tok-123", list.getHeader("Authorization"))

            env.server.enqueue(json(200, """{"ok":true}"""))
            assertTrue(Api.todoDone(env.ctx, 2))
            val done = env.server.takeRequest(5, TimeUnit.SECONDS)!!
            assertEquals("/api/todos/done", done.requestUrl!!.encodedPath)
            assertEquals("""{"id":2}""", done.body.readUtf8())

            // already off the list, or a server that can't be reached
            env.server.enqueue(json(409, """{"error":"Essa pendência não está mais na lista."}"""))
            assertFalse(Api.todoDone(env.ctx, 2))
            env.server.takeRequest(5, TimeUnit.SECONDS)
            env.server.enqueue(MockResponse().setResponseCode(503))
            assertNull(Api.todos(env.ctx))
            env.server.takeRequest(5, TimeUnit.SECONDS)
        } finally {
            env.close()
        }
    }

    @Test fun theListAndItsTick() {
        val ticked = mutableListOf<Long>()
        val actions = object : TodosActions {
            override fun done(id: Long) { ticked += id }
        }
        val todos = listOf(
            Todo(1, "Ligar pro contador", "", at(1, 12, 0)),
            Todo(2, "Mandar o orçamento para a Maria", "2026-12-11", at(7, 9, 0)),
            Todo(3, "Renovar o seguro do carro", "2026-12-05", at(6, 18, 0)),
        )
        rule.shoot("B-Pendencias") {
            Box(Modifier.fillMaxSize().background(Lumen.Ground).padding(top = 40.dp)) {
                TodosScreen(todos, offline = false, actions = actions, today = today, zone = zone)
            }
        }
        rule.onNodeWithText("Pendências").assertIsDisplayed()
        rule.onNodeWithText("Ligar pro contador").assertIsDisplayed()
        rule.onNodeWithText("anotada há 6 dias").assertIsDisplayed()
        rule.onNodeWithText("até sex").assertIsDisplayed()
        rule.onNodeWithText("era para 5 dez").assertIsDisplayed()
        // one tick per item, and a tap on it is all it takes
        rule.onAllNodesWithContentDescription("Marcar como feita").assertCountEquals(3)
        rule.onAllNodesWithContentDescription("Marcar como feita")[1].performClick()
        rule.waitForIdle()
        assertEquals(listOf(2L), ticked)
    }

    @Test fun emptyAndOffline() {
        rule.shoot("B-Pendencias-vazia") {
            Box(Modifier.fillMaxSize().background(Lumen.Ground).padding(top = 40.dp)) {
                TodosScreen(emptyList(), offline = false, actions = object : TodosActions {})
            }
        }
        rule.onNodeWithText("Nada pendente").assertIsDisplayed()
        rule.onNodeWithText("Quando você disser na conversa que precisa fazer alguma coisa, o Elumem anota aqui.").assertIsDisplayed()
    }

    @Test fun whatIsSaidWhenTheServerIsNotReached() {
        rule.setContent {
            CompositionLocalProvider(LocalMarkFrozenTime provides 1.3f) {
                ElumemTheme(fonts = FontFamily.Default, reducedMotion = true) {
                    TodosScreen(null, offline = true, actions = object : TodosActions {})
                }
            }
        }
        rule.onNodeWithText("Sem conexão com o servidor.").assertIsDisplayed()
    }

    @Test fun ajustesOpensIt() {
        var opened = 0
        val actions = object : SettingsActions {
            override fun todos() { opened++ }
        }
        rule.setContent {
            CompositionLocalProvider(LocalMarkFrozenTime provides 1.3f) {
                ElumemTheme(fonts = FontFamily.Default, reducedMotion = true) {
                    SettingsContent(Account("7", "ana", "Ana", false), null, true, "https://elumem.test", "0.5.0", actions, Modifier.verticalScroll(rememberScrollState()))
                }
            }
        }
        rule.onNodeWithText("O que você ficou de fazer").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Pendências").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(1, opened)
    }

    @Test fun theCallsAsTheChatShowsThem() {
        val texts = Translate(ChatTexts.from(RuntimeEnvironment.getApplication()))
        assertEquals("Anotou nas pendências: Ligar pro contador", texts.tool(Calls.parse("""todo {"text":"Ligar pro contador"}""")))
        assertEquals("Anotou nas pendências", texts.tool(Calls.parse("todo {}")))
        assertEquals("Tirou das pendências", texts.tool(Calls.parse("""done {"id":3}""")))
    }
}
