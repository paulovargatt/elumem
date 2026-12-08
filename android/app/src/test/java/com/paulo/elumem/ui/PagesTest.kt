package com.paulo.elumem.ui

import android.app.Application
import android.net.Uri
import android.webkit.ConsoleMessage
import android.webkit.WebResourceRequest
import android.webkit.WebView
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
import com.paulo.elumem.chat.ChatItem
import com.paulo.elumem.chat.ToolCall
import com.paulo.elumem.data.Api
import com.paulo.elumem.data.Page
import com.paulo.elumem.data.PageDoc
import com.paulo.elumem.data.TestEnv
import com.paulo.elumem.ui.brand.LocalMarkFrozenTime
import com.paulo.elumem.ui.screens.PageActions
import com.paulo.elumem.ui.screens.PageClient
import com.paulo.elumem.ui.screens.PageSandbox
import com.paulo.elumem.ui.screens.PageScreen
import com.paulo.elumem.ui.screens.PageState
import com.paulo.elumem.ui.screens.PagesActions
import com.paulo.elumem.ui.screens.PagesScreen
import com.paulo.elumem.ui.screens.RowActions
import com.paulo.elumem.ui.screens.ChatRow
import com.paulo.elumem.ui.theme.ElumemTheme
import com.paulo.elumem.ui.theme.Lumen
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.mockwebserver.MockResponse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * The pages Elumem writes: fetched with the session, shown shut in (the app's one WebView reaches no network, no
 * file, no session, and goes nowhere), listed and deleted, and a card in the conversation for each one written.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class PagesTest {
    @get:Rule val rule = createComposeRule()

    private val zone = ZoneId.of("America/Sao_Paulo")
    private val today = LocalDate.of(2026, 12, 7)
    private fun at(day: Int, h: Int, m: Int) = LocalDateTime.of(2026, 12, day, h, m).atZone(zone).toInstant().toEpochMilli()
    private val doc = "<!DOCTYPE html><html><head><title>x</title></head><body><h1>Viagem</h1></body></html>"

    private fun request(url: String, gesture: Boolean, main: Boolean = true) = object : WebResourceRequest {
        override fun getUrl(): Uri = Uri.parse(url)
        override fun isForMainFrame() = main
        override fun isRedirect() = false
        override fun hasGesture() = gesture
        override fun getMethod() = "GET"
        override fun getRequestHeaders() = emptyMap<String, String>()
    }

    @Test fun thePolicyIsTheFirstThingADocumentSays() {
        val meta = "<meta http-equiv=\"Content-Security-Policy\" content=\"${PageSandbox.POLICY}\">"
        assertEquals("<!DOCTYPE html>$meta<html><head><title>x</title></head><body><h1>Viagem</h1></body></html>", PageSandbox.seal(doc))
        assertEquals("  <!doctype html>$meta<p>x</p>", PageSandbox.seal("  <!doctype html><p>x</p>"))
        // none of its own: one is given, and a head hidden in a comment changes nothing
        assertEquals("<!doctype html>$meta<!-- <head> --><p>x</p>", PageSandbox.seal("<!-- <head> --><p>x</p>"))
        assertEquals("<!doctype html>$meta", PageSandbox.seal(""))
        assertTrue(PageSandbox.POLICY.startsWith("default-src 'none'"))
        // its own scripts run, eval too (as the server lets a browser), and nothing comes from anywhere
        assertTrue(PageSandbox.POLICY.contains("script-src 'unsafe-inline' 'unsafe-eval';"))
        assertTrue(PageSandbox.POLICY.contains("form-action 'none'"))
        assertFalse(PageSandbox.POLICY.contains("http"))
        assertFalse(PageSandbox.POLICY.contains("'self'"))
        assertFalse(PageSandbox.POLICY.contains("*"))
    }

    @Test fun theViewerIsShutIn() {
        val view = WebView(TestEnv().also { it.close() }.ctx)
        PageSandbox.configure(view) {}
        val s = view.settings
        assertTrue(s.javaScriptEnabled)
        assertTrue(s.blockNetworkLoads)
        assertTrue(s.blockNetworkImage)
        assertFalse(s.allowFileAccess)
        assertFalse(s.allowContentAccess)
        assertFalse(s.domStorageEnabled)
        assertFalse(s.javaScriptCanOpenWindowsAutomatically)
        assertFalse(s.supportMultipleWindows())
        assertTrue(s.mediaPlaybackRequiresUserGesture)
        // the defaults of a chrome client (no permission granted), and what the page logs is only read, never answered
        val chrome = view.webChromeClient
        assertTrue(chrome is PageSandbox.PageChrome)
        assertFalse(chrome!!.onConsoleMessage(ConsoleMessage("Uncaught ReferenceError: upd is not defined", "", 3, ConsoleMessage.MessageLevel.ERROR)))
    }

    @Test fun nothingIsFetchedAndThePageGoesNowhere() {
        val view = WebView(TestEnv().also { it.close() }.ctx)
        val opened = mutableListOf<String>()
        val client = PageClient { opened += it.toString() }
        // every navigation is dropped; only a link the user tapped reaches the phone's browser
        assertTrue(client.shouldOverrideUrlLoading(view, request("https://exemplo.com/a", gesture = true)))
        assertTrue(client.shouldOverrideUrlLoading(view, request("https://evil.example/?q=segredo", gesture = false)))
        assertTrue(client.shouldOverrideUrlLoading(view, request("https://exemplo.com/frame", gesture = true, main = false)))
        assertTrue(client.shouldOverrideUrlLoading(view, request("file:///data/data/com.paulo.elumem/files/x", gesture = true)))
        assertTrue(client.shouldOverrideUrlLoading(view, request("content://com.paulo.elumem/x", gesture = true)))
        assertTrue(client.shouldOverrideUrlLoading(view, request("intent://x#Intent;end", gesture = true)))
        assertEquals(listOf("https://exemplo.com/a"), opened)
        // a request that still comes is answered empty; what the document carries itself is left alone
        for (url in listOf("https://evil.example/pixel.png", "http://10.0.0.1/", "file:///etc/hosts", "content://x/y", "ws://x/")) {
            val res = client.shouldInterceptRequest(view, request(url, gesture = false, main = false))!!
            assertEquals(0, res.data.readBytes().size)
        }
        assertNull(client.shouldInterceptRequest(view, request("data:image/png;base64,AAAA", gesture = false, main = false)))
    }

    @Test fun fetchedWithTheSessionListedAndDeleted() = runBlocking {
        val env = TestEnv()
        try {
            env.signIn()
            val json = { code: Int, body: String -> MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body) }
            env.server.enqueue(json(200, """{"pages":[{"name":"viagem","title":"Viagem a Lisboa","at":5,"size":90},{"name":"obra","title":"Obra","at":3,"size":11}]}"""))
            assertEquals(listOf(Page("viagem", "Viagem a Lisboa", 5, 90), Page("obra", "Obra", 3, 11)), Api.pages(env.ctx))
            val list = env.server.takeRequest(5, TimeUnit.SECONDS)!!
            assertEquals("/api/pages", list.requestUrl!!.encodedPath)
            assertEquals("Bearer tok-123", list.getHeader("Authorization"))

            // asked as JSON (no proxy on the way rewrites its scripts), the document read out of it
            val served = "<!DOCTYPE html><script>(function(w){})(window)</script><html><body><h1>Viagem \"Lisboa\"</h1></body></html>"
            val answer = buildJsonObject { put("name", "viagem"); put("title", "Viagem a Lisboa"); put("html", served) }.toString()
            env.server.enqueue(json(200, answer))
            assertEquals(PageDoc.Ok(served), Api.page(env.ctx, "viagem"))
            val asked = env.server.takeRequest(5, TimeUnit.SECONDS)!!
            assertEquals("/api/pages/viagem", asked.requestUrl!!.encodedPath)
            assertEquals("application/json", asked.getHeader("Accept"))
            assertEquals("Bearer tok-123", asked.getHeader("Authorization"))
            env.server.enqueue(json(200, """{"name":"viagem"}"""))
            assertEquals(PageDoc.Offline, Api.page(env.ctx, "viagem"))
            env.server.takeRequest(5, TimeUnit.SECONDS)
            env.server.enqueue(json(200, "<html>"))
            assertEquals(PageDoc.Offline, Api.page(env.ctx, "viagem"))
            env.server.takeRequest(5, TimeUnit.SECONDS)
            // a server from before: the document itself, as it comes
            env.server.enqueue(MockResponse().setResponseCode(200).setHeader("Content-Type", "text/html; charset=utf-8").setBody(doc))
            assertEquals(PageDoc.Ok(doc), Api.page(env.ctx, "viagem"))
            assertEquals("/api/pages/viagem", env.server.takeRequest(5, TimeUnit.SECONDS)!!.requestUrl!!.encodedPath)
            env.server.enqueue(json(404, """{"error":"Página não encontrada."}"""))
            assertEquals(PageDoc.Gone, Api.page(env.ctx, "nada"))
            env.server.takeRequest(5, TimeUnit.SECONDS)
            // a name is one piece of the path, whatever it holds
            env.server.enqueue(json(404, "{}"))
            Api.page(env.ctx, "../admin")
            assertEquals("/api/pages/..%2Fadmin", env.server.takeRequest(5, TimeUnit.SECONDS)!!.requestUrl!!.encodedPath)
            env.server.enqueue(MockResponse().setResponseCode(503))
            assertEquals(PageDoc.Offline, Api.page(env.ctx, "viagem"))
            env.server.takeRequest(5, TimeUnit.SECONDS)
            env.server.enqueue(MockResponse().setResponseCode(503))
            assertNull(Api.pages(env.ctx))
            env.server.takeRequest(5, TimeUnit.SECONDS)

            env.server.enqueue(json(200, """{"ok":true}"""))
            assertTrue(Api.pageDelete(env.ctx, "viagem"))
            val del = env.server.takeRequest(5, TimeUnit.SECONDS)!!
            assertEquals("/api/pages/delete", del.requestUrl!!.encodedPath)
            assertEquals("""{"name":"viagem"}""", del.body.readUtf8())
        } finally {
            env.close()
        }
    }

    private fun call(name: String, title: String, html: String, tool: String = "page") =
        ToolCall(tool, "", "", emptyList(), buildJsonObject { put("name", name); put("title", title); put("html", html) })

    @Test fun aCardOnlyForAPageTheServerSaved() {
        val saved = ChatItem.Tool(1, "Escreveu a página: Viagem", "Saved page viagem.", call = call(" Viagem ", "Viagem a Lisboa", doc))
        assertEquals(ChatItem.PageRef("viagem", "Viagem a Lisboa"), saved.page)
        assertNull(saved.copy(detail = null).page) // not answered yet
        assertNull(saved.copy(failed = true).page) // refused
        assertNull(saved.copy(running = true).page)
        assertNull(saved.copy(call = call("viagem", "Viagem", "  ")).page) // removed
        assertNull(saved.copy(call = call("viagem", "", doc)).page)
        assertNull(saved.copy(call = call("viagem", "Viagem", doc, tool = "write")).page)
        assertNull(saved.copy(call = null).page)
    }

    @Test fun theCardInTheConversationOpensThePage() {
        var opened: Pair<String, String>? = null
        val actions = object : RowActions {
            override fun openPage(name: String, title: String) { opened = name to title }
        }
        val item = ChatItem.Tool(1, "Escreveu a página: Viagem a Lisboa", "Saved page viagem.", call = call("viagem", "Viagem a Lisboa", doc))
        rule.shoot("page-card") {
            Box(Modifier.fillMaxSize().background(Lumen.Ground).padding(top = 40.dp, start = 12.dp, end = 12.dp)) {
                ChatRow(item, actions)
            }
        }
        rule.onNodeWithText("Viagem a Lisboa").assertIsDisplayed()
        rule.onNodeWithText("Toque para abrir").assertIsDisplayed().performClick()
        rule.waitForIdle()
        assertEquals("viagem" to "Viagem a Lisboa", opened)
    }

    @Test fun theListOpensAndDeletesAfterAsking() {
        var opened: Page? = null
        var deleted: String? = null
        val actions = object : PagesActions {
            override fun open(page: Page) { opened = page }
            override fun delete(name: String) { deleted = name }
        }
        val pages = listOf(
            Page("viagem", "Viagem a Lisboa: roteiro dia a dia", at(7, 9, 15), 9000),
            Page("orcamentos", "Comparativo dos três orçamentos da obra", at(6, 18, 40), 14000),
            Page("treino", "Plano de treino da semana", at(2, 7, 0), 4000),
        )
        rule.shoot("pages") {
            Box(Modifier.fillMaxSize().background(Lumen.Ground).padding(top = 40.dp)) {
                PagesScreen(pages, offline = false, actions = actions, today = today, zone = zone)
            }
        }
        rule.onNodeWithText("hoje, 9:15").assertIsDisplayed()
        rule.onNodeWithText("Plano de treino da semana").performClick()
        rule.waitForIdle()
        assertEquals("treino", opened?.name)
        assertNull(deleted)
    }

    @Test fun emptyAndWhatThePageScreenSaysWhenThereIsNoPage() {
        rule.shoot("pages-empty") {
            Box(Modifier.fillMaxSize().background(Lumen.Ground).padding(top = 40.dp)) {
                PagesScreen(emptyList(), offline = false, actions = object : PagesActions {})
            }
        }
        rule.onNodeWithText("Nenhuma página").assertIsDisplayed()
    }

    @Test fun aPageNotReachedOffersToTryAgain() {
        var tries = 0
        var back = 0
        val actions = object : PageActions {
            override fun retry() { tries++ }
            override fun back() { back++ }
        }
        rule.setContent {
            CompositionLocalProvider(LocalMarkFrozenTime provides 1.3f) {
                ElumemTheme(fonts = FontFamily.Default, reducedMotion = true) {
                    PageScreen("Viagem a Lisboa", PageState.Offline, actions)
                }
            }
        }
        rule.onNodeWithText("Viagem a Lisboa").assertIsDisplayed()
        rule.onNodeWithText("Tentar de novo").performClick()
        rule.onNodeWithContentDescription("Voltar").performClick()
        rule.waitForIdle()
        assertEquals(1, tries)
        assertEquals(1, back)
    }
}
