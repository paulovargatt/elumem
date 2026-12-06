package com.paulo.elumem.chat

import com.paulo.elumem.chat.Fixtures.hearAll
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ChatViewTest {
    private var ids = 0
    private fun view() = ChatView { "a${++ids}" }

    @Test fun parsesEveryServerMessageAndIgnoresUnknownOnes() {
        assertSame(ServerMsg.Tick, ServerMsg.parse("+"))
        assertNull(ServerMsg.parse("not json"))
        assertEquals(ServerMsg.Unknown("jobs"), ServerMsg.parse("""{"$":"jobs","ids":["j1"]}"""))
        assertEquals(ServerMsg.Ack("x", "No pick.", 400), ServerMsg.parse("""{"$":"ack","id":"x","error":"No pick.","status":400,"new":1}"""))
        assertEquals(ServerMsg.View(listOf(Part(0, 64), Part(64, 1)), 64), ServerMsg.parse("""{"$":"view","parts":[[0,64],[64,1]],"turn":64}"""))
        assertEquals(ServerMsg.Delta(null, "tool", "zoom ", true), ServerMsg.parse("""{"$":"delta","kind":"tool","text":"zoom ","fresh":true}"""))
        assertEquals(ServerMsg.Error("older"), ServerMsg.parse("""{"$":"error","text":"older"}"""))
    }

    @Test fun socketActsAreTheDocumentedJson() {
        fun obj(s: String) = Json.parseToJsonElement(s).jsonObject
        val zoom = obj(SocketAct.Zoom("Z1", Part(64, 32)).json())
        assertEquals("zoom", zoom["$"]!!.jsonPrimitive.content)
        assertEquals("Z1", zoom["id"]!!.jsonPrimitive.content)
        assertEquals(listOf("64", "32"), zoom["part"]!!.jsonArray.map { it.jsonPrimitive.content })
        assertEquals("""{"id":"S","$":"stop","name":"Unii's turn"}""", SocketAct.Stop("S", Wire.TURN).json())
        assertEquals("""{"id":"S","$":"stop"}""", SocketAct.Stop("S", null).json())
        assertEquals("""{"id":"G","$":"goal","text":null}""", SocketAct.Goal("G", null).json())
        assertEquals("""{"id":"A","$":"agent","name":"FireAnt"}""", SocketAct.AgentRead("A", "FireAnt").json())
        assertEquals("""{"id":"R","$":"root"}""", SocketAct.Root("R").json())
    }

    @Test fun coldStartFillsCachesAndTheView() {
        val v = view()
        assertTrue(v.hearAll(Fixtures.COLD_START).isEmpty())
        assertEquals(9, v.parts.size)
        assertEquals(102, v.turn)
        assertEquals(106, v.count)
        assertEquals("Planned the backup script", v.nodes["64+32"]!!.text)
        assertEquals(listOf("9f86d081884c7d65.jpeg"), v.whole[105]!!.images)
        assertEquals("sonnet-5.5", v.state.pick!!.model)
        assertTrue(v.live.isEmpty())
    }

    @Test fun aStreamedReplyBecomesEntries() {
        val v = view()
        v.hearAll(Fixtures.COLD_START)
        val frames = Fixtures.frames(Fixtures.REPLY)
        // up to the tool delta: live holds the thought, the text and the forming call, in that order
        frames.take(11).forEach { v.hear(it) }
        assertEquals(
            listOf(Live("mind", "The user asks about backups"), Live("unii", "Deixa eu lembrar…"), Live("tool", "zoom {\"id\":64,")),
            v.live,
        )
        assertEquals("", v.state.wait)
        frames.drop(11).forEach { v.hear(it) }
        assertTrue(v.live.isEmpty())
        assertEquals(listOf("The user asks about backups"), v.minds[106])
        assertEquals((100..110).map { Part(it, 1) }, v.parts.drop(3))
        assertEquals("echo", v.whole[109]!!.kind)
        assertEquals(false, v.state.busy)
    }

    @Test fun freshStartsANewLiveItemEvenOfTheSameKind() {
        val v = view()
        v.hear(ServerMsg.Delta(null, "tool", "a ", true))
        v.hear(ServerMsg.Delta(null, "tool", "{}"))
        v.hear(ServerMsg.Delta(null, "tool", "b ", true))
        assertEquals(listOf(Live("tool", "a {}"), Live("tool", "b ")), v.live)
    }

    @Test fun anEntryTheViewCoversIsNotAppendedTwice() {
        val v = view()
        v.hear(ServerMsg.View(listOf(Part(0, 2)), 0))
        v.hear(ServerMsg.EntryMsg(id = 1, kind = "user", text = "x"))
        v.hear(ServerMsg.EntryMsg(id = 2, kind = "user", text = "y"))
        assertEquals(listOf(Part(0, 2), Part(2, 1)), v.parts)
    }

    @Test fun openingABlockZoomsShuttingIsLocal() {
        val v = view()
        v.hearAll(Fixtures.COLD_START)
        assertEquals(listOf(SocketAct.Zoom("a1", Part(64, 32))), v.openPart(64, 32))
        assertEquals(emptyList<SocketAct>(), v.openPart(100, 1))
        v.hearAll(Fixtures.ZOOM)
        assertEquals("Android app plans", v.nodes["80+16"]!!.text)
        v.shutPart(64, 32)
        assertEquals(false, v.open["64+32"])
    }

    @Test fun foldAllAsksForRootsAndAgainOnEachView() {
        val v = view()
        assertEquals(listOf(SocketAct.Root("a1")), v.foldAll(true))
        v.hear(ServerMsg.Root(listOf(Part(0, 64), Part(64, 1))))
        assertEquals(listOf(Part(0, 64), Part(64, 1)), v.fold)
        assertEquals(listOf(SocketAct.Root("a2")), v.hear(ServerMsg.View(listOf(Part(0, 64)), 0)))
        v.sent()
        assertNull(v.fold)
        // a root nobody asked for changes nothing
        v.hear(ServerMsg.Root(listOf(Part(0, 1))))
        assertNull(v.fold)
    }

    @Test fun agentPagesLoadTheirLogAndLive() {
        val v = view()
        assertEquals(listOf(SocketAct.AgentRead("a1", "FireAnt")), v.goto("FireAnt"))
        // lines before `found` are not for a loaded log
        v.hear(ServerMsg.EntryMsg(agent = "FireAnt", kind = "unii", text = "cedo"))
        v.hear(ServerMsg.Agent("FireAnt", true))
        v.hear(ServerMsg.EntryMsg(agent = "FireAnt", kind = "tool", text = "shell {\"command\":\"ls\"}"))
        v.hear(ServerMsg.Delta(agent = "FireAnt", kind = "unii", text = "Done"))
        v.hear(ServerMsg.Delta(agent = "Other", kind = "unii", text = "ignored"))
        assertEquals(1, v.page!!.log!!.size)
        assertEquals(listOf(Live("unii", "Done")), v.page!!.live)
        assertTrue(v.live.isEmpty())
        // known pages are not read again; a missing agent drops its page with a note
        assertEquals(emptyList<SocketAct>(), v.goto("FireAnt"))
        v.goto("GhostOwl")
        v.hear(ServerMsg.Agent("GhostOwl", false))
        assertNull(v.page)
        assertEquals(listOf("No agent GhostOwl."), v.notes)
    }

    @Test fun aJoinReloadsTheShownPageAndReasksReads() {
        val v = view()
        v.goto("FireAnt")
        v.hear(ServerMsg.Agent("FireAnt", true))
        v.openPart(64, 32)
        v.memory(true)
        val acts = v.joined()
        assertEquals(listOf("agent", "root", "zoom"), acts.map { actType(it.json()) })
        assertNull(v.page!!.log)
    }

    @Test fun acksClearSentActsAndRefusalsBecomeNotes() {
        val v = view()
        val stop = v.stop()
        v.sending(stop)
        v.hear(ServerMsg.Ack(stop.id))
        assertTrue(v.out.isEmpty())
        val other = v.stop("FireAnt")
        v.sending(other)
        v.hear(ServerMsg.Ack(other.id, "Too many requests: wait a moment."))
        v.hear(ServerMsg.Ack("unknown", "ignored"))
        assertEquals(listOf("Too many requests: wait a moment."), v.notes)
    }

    @Test fun thoughtsFollowTheLastMessageAndNotesQueue() {
        val v = view()
        v.hear(ServerMsg.EntryMsg(kind = "mind", text = "no parts yet: dropped"))
        v.hear(ServerMsg.View(listOf(Part(0, 4), Part(4, 1)), 4))
        v.hear(ServerMsg.EntryMsg(kind = "mind", text = "The AI service is busy: asking again in 4 s."))
        assertEquals(mapOf(4 to listOf("The AI service is busy: asking again in 4 s.")), v.minds.toMap())
        v.hear(ServerMsg.Note("Imported 1,204 messages."))
        assertEquals(listOf("Imported 1,204 messages."), v.notes)
    }

    @Test fun aWireMismatchMarksTheViewOutdated() {
        val v = view()
        v.hear(ServerMsg.parse("""{"$":"error","text":"This page or unii is older than the server"}""")!!)
        assertEquals("This page or unii is older than the server", v.outdated)
    }

    @Test fun memoryRootsAndZooms() {
        val v = view()
        assertEquals(listOf(SocketAct.Root("a1")), v.memory(true))
        v.hear(ServerMsg.Root(listOf(Part(0, 64), Part(64, 32))))
        assertEquals(listOf(Part(0, 64), Part(64, 32)), v.memoryRoot)
        assertEquals(listOf(SocketAct.Zoom("a2", Part(0, 64))), v.memoryOpenPart(0, 64))
        // the chat's own open blocks are separate
        assertNull(v.open["0+64"])
        assertEquals(listOf("root"), v.hear(ServerMsg.View(listOf(Part(0, 64)), 0)).map { actType(it.json()) })
    }
}
