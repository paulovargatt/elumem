package com.paulo.elumem.chat

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

@OptIn(ExperimentalCoroutinesApi::class)
class ChatConnectionTest {
    private class FakeSocket(val listener: SocketListener) : ChatSocket {
        val sent = ArrayList<String>()
        var closed: Int? = null
        var cancelled = false
        override fun send(text: String): Boolean { sent += text; return true }
        override fun close(code: Int, reason: String?) { closed = code }
        override fun cancel() { cancelled = true }
        fun join() {
            listener.onOpen()
            listener.onText("""{"$":"state","busy":false,"wait":"","agents":[]}""")
            listener.onText("""{"$":"view","parts":[[0,1]],"turn":0}""")
        }
    }

    private class Recorder : ChatConnection.Handler {
        val log = ArrayList<String>()
        override fun onMessage(msg: ServerMsg) { log += "msg:" + msg::class.simpleName }
        override fun onJoin() { log += "join" }
        override fun onDown() { log += "down" }
        override fun onSignedOut() { log += "signedOut" }
    }

    /** Jitter pinned to the middle: waits are exactly 1, 2, 4… s. */
    private val middle = object : Random() {
        override fun nextBits(bitCount: Int) = 0
        override fun nextDouble() = 0.5
    }

    private class Rig(scope: TestScope, random: Random, signedIn: () -> Boolean = { true }) {
        val sockets = ArrayList<FakeSocket>()
        val handler = Recorder()
        val conn = ChatConnection(
            scope.backgroundScope,
            { _, l -> if (signedIn()) FakeSocket(l).also { sockets += it } else null },
            handler,
            now = { scope.testScheduler.currentTime },
            random = random,
            tab = "tab-1",
        )
        val last get() = sockets.last()
    }

    @Test fun upOnlyFromTheFirstView() = runTest {
        val r = Rig(this, middle)
        r.conn.start()
        runCurrent()
        assertEquals(1, r.sockets.size)
        assertEquals(LinkStatus.Connecting, r.conn.status.value)
        assertFalse(r.conn.send("x"))
        r.last.listener.onText("""{"$":"state","busy":true,"wait":"","agents":[]}""")
        runCurrent()
        assertFalse(r.conn.isUp)
        r.last.listener.onText("""{"$":"view","parts":[],"turn":0}""")
        r.last.listener.onText("""{"$":"view","parts":[],"turn":0}""")
        r.last.listener.onText("+")
        runCurrent()
        assertEquals(LinkStatus.Up, r.conn.status.value)
        assertEquals(listOf("msg:State", "msg:View", "join", "msg:View"), r.handler.log)
        assertTrue(r.conn.send("""{"id":"1","$":"root"}"""))
        assertEquals(listOf("""{"id":"1","$":"root"}"""), r.last.sent)
        // starting again while connected opens nothing new
        r.conn.start()
        runCurrent()
        assertEquals(1, r.sockets.size)
    }

    @Test fun silenceForTenSecondsDropsTheSocket() = runTest {
        val r = Rig(this, middle)
        r.conn.start()
        runCurrent()
        r.last.join()
        runCurrent()
        // ticks every 5 s keep it alive
        repeat(4) {
            advanceTimeBy(5_000)
            r.last.listener.onText("+")
            runCurrent()
        }
        assertEquals(1, r.sockets.size)
        assertTrue(r.conn.isUp)
        advanceTimeBy(10_001)
        runCurrent()
        advanceTimeBy(2_500)
        runCurrent()
        assertTrue(r.sockets[0].cancelled)
        assertFalse(r.conn.isUp)
        assertEquals("down", r.handler.log.last())
        assertEquals(LinkStatus.Waiting, r.conn.status.value)
        advanceTimeBy(1_001)
        runCurrent()
        assertEquals(2, r.sockets.size)
    }

    @Test fun backoffDoublesToThirtySecondsAndResetsOnJoin() = runTest {
        val r = Rig(this, middle)
        r.conn.start()
        runCurrent()
        val waits = ArrayList<Long>()
        repeat(7) {
            val n = r.sockets.size
            r.last.listener.onFailure(null, null)
            runCurrent()
            val from = testScheduler.currentTime
            while (r.sockets.size == n) { advanceTimeBy(100); runCurrent() }
            waits += testScheduler.currentTime - from
        }
        assertEquals(listOf(1_000L, 2_000L, 4_000L, 8_000L, 16_000L, 30_000L, 30_000L), waits.map { (it + 99) / 100 * 100 })
        r.last.join()
        runCurrent()
        r.last.listener.onFailure(null, null)
        runCurrent()
        advanceTimeBy(1_100)
        runCurrent()
        assertEquals(9, r.sockets.size)
    }

    @Test fun jitterStaysWithinTwentyPercent() {
        val conn = ChatConnection(TestScope().backgroundScope, { _, _ -> null }, Recorder(), random = Random(7))
        repeat(200) {
            val n = it % 8
            val base = minOf(30_000L, 1_000L shl minOf(n, 5))
            val w = conn.backoff(n)
            assertTrue("$w vs $base", w >= base * 0.8 - 1 && w <= base * 1.2 + 1)
        }
    }

    @Test fun moveReopensAtOnceWithoutGoingOffline() = runTest {
        val r = Rig(this, middle)
        r.conn.start()
        runCurrent()
        r.last.join()
        runCurrent()
        r.last.listener.onClosed(4001, "move")
        runCurrent()
        assertEquals(2, r.sockets.size)
        assertEquals(LinkStatus.Connecting, r.conn.status.value)
        r.last.join()
        runCurrent()
        assertEquals(LinkStatus.Up, r.conn.status.value)
        assertEquals(2, r.handler.log.count { it == "join" })
    }

    @Test fun movesBeforeAnyJoinBackOffInsteadOfLooping() = runTest {
        val r = Rig(this, middle)
        r.conn.start()
        runCurrent()
        r.last.join()
        runCurrent()
        // the chat is handed to another process: the reopened sockets keep getting MOVE before any view
        r.last.listener.onClosed(4001, "move")
        runCurrent()
        assertEquals(2, r.sockets.size) // the first MOVE: at once
        r.last.listener.onOpen()
        r.last.listener.onClosed(4001, "move")
        runCurrent()
        assertEquals(2, r.sockets.size) // a MOVE again without a join: no tight loop
        assertEquals(LinkStatus.Connecting, r.conn.status.value) // still silent: not "Waiting"
        advanceTimeBy(1_001)
        runCurrent()
        assertEquals(3, r.sockets.size)
        r.last.listener.onClosed(4001, "move")
        runCurrent()
        advanceTimeBy(1_500)
        runCurrent()
        assertEquals(3, r.sockets.size) // the wait doubles
        advanceTimeBy(600)
        runCurrent()
        assertEquals(4, r.sockets.size)
        // a join resets it: the next MOVE reopens at once again
        r.last.join()
        runCurrent()
        r.last.listener.onClosed(4001, "move")
        runCurrent()
        assertEquals(5, r.sockets.size)
        assertTrue(r.handler.log.none { it == "signedOut" })
    }

    @Test fun lateCallbacksOfAnOldSocketAreIgnored() = runTest {
        val r = Rig(this, middle)
        r.conn.start()
        runCurrent()
        val old = r.last
        old.join()
        runCurrent()
        old.listener.onClosed(4001, "move")
        runCurrent()
        old.listener.onText("""{"$":"note","text":"late"}""")
        old.listener.onFailure(null, null)
        runCurrent()
        assertEquals(2, r.sockets.size)
        assertEquals(LinkStatus.Connecting, r.conn.status.value)
        assertTrue(r.handler.log.none { it == "msg:Note" })
    }

    @Test fun unauthorizedOrRevokedSignsOutAndStops() = runTest {
        val r = Rig(this, middle)
        r.conn.start()
        runCurrent()
        r.last.listener.onFailure(401, null)
        runCurrent()
        assertEquals(LinkStatus.SignedOut, r.conn.status.value)
        assertEquals(listOf("signedOut"), r.handler.log)
        advanceTimeBy(120_000)
        runCurrent()
        assertEquals(1, r.sockets.size)

        // a new session starts it again; an admin's revoke (4003) ends it
        r.conn.start()
        runCurrent()
        r.last.join()
        runCurrent()
        r.last.listener.onClosed(4003, "sessão encerrada")
        runCurrent()
        assertEquals(LinkStatus.SignedOut, r.conn.status.value)
        assertEquals(listOf("down", "signedOut"), r.handler.log.takeLast(2))
        advanceTimeBy(120_000)
        runCurrent()
        assertEquals(2, r.sockets.size)
    }

    @Test fun noSessionMeansNoSocket() = runTest {
        val r = Rig(this, middle) { false }
        r.conn.start()
        runCurrent()
        assertEquals(LinkStatus.SignedOut, r.conn.status.value)
        assertTrue(r.sockets.isEmpty())
    }

    @Test fun tooManyRequestsWaitsAtLeastFiveSeconds() = runTest {
        val r = Rig(this, middle)
        r.conn.start()
        runCurrent()
        r.last.listener.onFailure(429, null)
        runCurrent()
        advanceTimeBy(4_900)
        runCurrent()
        assertEquals(1, r.sockets.size)
        advanceTimeBy(200)
        runCurrent()
        assertEquals(2, r.sockets.size)
    }

    @Test fun aWireMismatchStopsForGood() = runTest {
        val r = Rig(this, middle)
        r.conn.start()
        runCurrent()
        r.last.listener.onText("""{"$":"error","text":"This page or unii is older than the server"}""")
        runCurrent()
        assertEquals(LinkStatus.Outdated, r.conn.status.value)
        assertEquals(1000, r.last.closed)
        assertEquals(listOf("msg:Error"), r.handler.log)
        r.conn.start()
        r.conn.reconnectNow()
        advanceTimeBy(120_000)
        runCurrent()
        assertEquals(1, r.sockets.size)
    }

    @Test fun stopClosesNormallyAndStaysClosed() = runTest {
        val r = Rig(this, middle)
        r.conn.start()
        runCurrent()
        r.last.join()
        runCurrent()
        r.conn.stop()
        runCurrent()
        assertEquals(1000, r.last.closed)
        assertEquals(LinkStatus.Stopped, r.conn.status.value)
        assertEquals("down", r.handler.log.last())
        advanceTimeBy(120_000)
        runCurrent()
        assertEquals(1, r.sockets.size)
        assertFalse(r.conn.send("x"))
    }

    @Test fun reconnectNowSkipsTheBackoff() = runTest {
        val r = Rig(this, middle)
        r.conn.start()
        runCurrent()
        repeat(4) {
            r.last.listener.onFailure(null, null)
            runCurrent()
            r.conn.reconnectNow()
            runCurrent()
        }
        assertEquals(5, r.sockets.size)
        // and the old retry timers (1, 2, 4, 8 s) do not open extra sockets later
        // (past 10 s the silent last socket is dropped by the watchdog, which is right)
        advanceTimeBy(9_000)
        runCurrent()
        assertEquals(5, r.sockets.size)
    }
}
