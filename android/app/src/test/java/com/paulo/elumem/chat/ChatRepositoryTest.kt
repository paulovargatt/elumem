package com.paulo.elumem.chat

import android.app.Application
import com.paulo.elumem.data.AppState
import com.paulo.elumem.data.Outbox
import com.paulo.elumem.data.Session
import com.paulo.elumem.data.TestEnv
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.QueueDispatcher
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Collections
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/** The repository end to end over a real WebSocket (MockWebServer): cold start, acts, MOVE, background, revoke. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ChatRepositoryTest {
    private lateinit var env: TestEnv
    private var repo: ChatRepository? = null
    private val watchers = CoroutineScope(Dispatchers.Default)

    /** The server's end of one socket: sends [hello] on open, records what the app sends. */
    private class ServerSide(private val hello: String = Fixtures.COLD_START) : WebSocketListener() {
        val received = LinkedBlockingQueue<String>()
        val opened = CountDownLatch(1)
        val closed = LinkedBlockingQueue<Int>()
        @Volatile lateinit var ws: WebSocket

        override fun onOpen(webSocket: WebSocket, response: Response) {
            ws = webSocket
            hello.lines().filter { it.isNotBlank() }.forEach { webSocket.send(it) }
            opened.countDown()
        }
        override fun onMessage(webSocket: WebSocket, text: String) { received += text }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            closed += code
            webSocket.close(1000, null)
        }

        fun send(frames: String) = frames.lines().filter { it.isNotBlank() }.forEach { ws.send(it) }
        fun next(): String = received.poll(10, TimeUnit.SECONDS) ?: error("nothing received")
    }

    @Before fun setUp() {
        env = TestEnv()
        env.signIn()
        AppState.fore.value = true
    }

    @After fun tearDown() {
        watchers.cancel()
        repo?.close()
        AppState.fore.value = false
        env.close()
    }

    private fun upgrade(side: ServerSide) = MockResponse().withWebSocketUpgrade(side)
    private fun take(): RecordedRequest = env.server.takeRequest(10, TimeUnit.SECONDS) ?: error("no request")
    private fun start(graceMs: Long = 30_000) = ChatRepository(env.ctx, frameMs = 0, graceMs = graceMs).also { it.bind(); repo = it }
    private suspend fun <T> StateFlow<T>.await(what: (T) -> Boolean): T = withTimeout(10_000) { first(what) }
    private fun json(s: String) = Wire.json.parseToJsonElement(s).jsonObject
    private fun ChatUi.keys() = items.filter { it !is ChatItem.Day }.map { it.key }

    @Test fun coldStartActsAndReplies() = runBlocking {
        val side = ServerSide()
        env.server.enqueue(upgrade(side))
        val r = start()

        // the upgrade: /ws?tab=<uuid>&wire=2 with the Bearer header, never as a device
        val req = take()
        val url = req.requestUrl!!
        assertEquals("/ws", url.encodedPath)
        assertEquals("2", url.queryParameter("wire"))
        UUID.fromString(url.queryParameter("tab"))
        assertNull(url.queryParameter("device"))
        assertEquals("Bearer tok-123", req.getHeader("Authorization"))

        val cold = r.ui.await { it.connection == Conn.Online && !it.loading }
        assertEquals(listOf("p:0+64", "p:64+32", "p:96+4", "m:100", "m:101", "m:102", "m:104", "m:105"), cold.keys())
        assertFalse(cold.busy)

        // opening a block zooms into it; its halves show nested once their summaries arrive
        r.open(64, 32)
        // shown open at once, its halves as placeholders until their summaries arrive
        r.ui.await { u -> (u.items.firstOrNull { it.key == "p:64+16" } as? ChatItem.Summary)?.text == null && u.items.any { it.key == "p:80+16" } }
        val zoom = json(side.next())
        assertEquals("zoom", zoom["$"]!!.jsonPrimitive.content)
        assertEquals(listOf(64, 32), zoom["part"]!!.jsonArray.map { it.jsonPrimitive.int })
        side.send(Fixtures.ZOOM + "\n" + """{"$":"ack","id":"${zoom["id"]!!.jsonPrimitive.content}"}""")
        val opened = r.ui.await { u -> (u.items.firstOrNull { it.key == "p:80+16" } as? ChatItem.Summary)?.text != null }
        val half = opened.items.first { it.key == "p:64+16" } as ChatItem.Summary
        assertEquals("Backups: rsync to the NAS", half.text)
        assertEquals(1, half.depth)
        assertTrue((opened.items.first { it.key == "p:64+32" } as ChatItem.Summary).open)

        // a reply streams; Stop goes over the socket as the main turn's stop
        side.send(
            """
            {"$":"state","busy":true,"wait":"sonnet-5.5","agents":[]}
            {"$":"delta","kind":"unii","text":"Oi"}
            """.trimIndent(),
        )
        val streaming = r.ui.await { u -> u.busy && u.items.any { it is ChatItem.Streaming && it.text == "Oi" } }
        assertNull(streaming.wait) // something streams: no "Pensando…"
        assertTrue(r.stopWork())
        val stop = json(side.next())
        assertEquals("stop", stop["$"]!!.jsonPrimitive.content)
        assertEquals("Unii's turn", stop["name"]!!.jsonPrimitive.content)

        // a message shows at once as pending, goes by POST, and leaves when the server has logged it
        val id = r.send("  e o backup?  ")!!
        r.ui.await { u -> u.items.any { it is ChatItem.Pending && it.item.id == id && it.item.preview == "e o backup?" } }
        env.server.enqueue(MockResponse().setHeader("Content-Type", "application/json").setBody("{}"))
        Outbox.settle()
        assertEquals(Outbox.Drain.DONE, Outbox.drain(env.ctx))
        val post = take()
        assertEquals("say", post.requestUrl!!.queryParameter("$"))
        assertEquals(id, post.requestUrl!!.queryParameter("id"))
        assertEquals("e o backup?", post.body.readUtf8())
        side.send(
            """
            {"$":"entry","id":106,"kind":"user","text":"e o backup?","date":"2026-12-06T12:01:00.000Z"}
            {"$":"live","live":[]}
            {"$":"state","busy":false,"wait":"","agents":[]}
            """.trimIndent(),
        )
        val after = r.ui.await { u -> !u.busy && u.items.none { it is ChatItem.Pending } && u.items.any { it.key == "m:106" } }
        assertTrue(after.items.none { it is ChatItem.Streaming })
        assertTrue(after.pending.isEmpty())
    }

    @Test fun moveReopensSilentlyAndTheBackgroundClosesAfterTheGrace() = runBlocking {
        val first = ServerSide()
        env.server.enqueue(upgrade(first))
        val r = start(graceMs = 300)
        val tab = take().requestUrl!!.queryParameter("tab")
        r.ui.await { it.connection == Conn.Online && !it.loading }
        val seen = Collections.synchronizedList(ArrayList<Conn>())
        watchers.launch { r.ui.collect { seen += it.connection } }

        // MOVE: reopened at once, with the same tab, never shown as offline
        val second = ServerSide()
        env.server.enqueue(upgrade(second))
        first.ws.close(4001, "move")
        assertEquals(tab, take().requestUrl!!.queryParameter("tab"))
        assertTrue(second.opened.await(10, TimeUnit.SECONDS))
        r.ui.await { it.connection == Conn.Online }
        assertFalse(seen.toString(), Conn.Reconnecting in seen || Conn.Offline in seen)

        // the app leaves the screen: the socket closes (1000) after the grace, and opens again on return
        AppState.fore.value = false
        assertEquals(1000, second.closed.poll(10, TimeUnit.SECONDS))
        r.ui.await { it.connection == Conn.Offline }
        val third = ServerSide()
        env.server.enqueue(upgrade(third))
        AppState.fore.value = true
        assertEquals(tab, take().requestUrl!!.queryParameter("tab"))
        r.ui.await { it.connection == Conn.Online }
        Unit
    }

    @Test fun aRevokedSessionSignsOut() = runBlocking {
        val side = ServerSide()
        env.server.enqueue(upgrade(side))
        val r = start()
        take()
        r.ui.await { it.connection == Conn.Online && !it.loading }
        // the sign-out's best-effort calls (logout, push off) get 404s
        (env.server.dispatcher as QueueDispatcher).setFailFast(true)
        side.ws.close(4003, "sessão encerrada")
        withTimeout(10_000) { Session.account(env.ctx).first { it == null } }
        val out = r.ui.await { it.connection == Conn.Offline && it.items.isEmpty() }
        assertNotNull(out)
        assertNull(Session.token(env.ctx))
    }
}
