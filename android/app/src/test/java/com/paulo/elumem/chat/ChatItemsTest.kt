package com.paulo.elumem.chat

import android.app.Application
import com.paulo.elumem.chat.Fixtures.hearAll
import com.paulo.elumem.data.PendingItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class ChatItemsTest {
    private val texts = ChatTexts.from(RuntimeEnvironment.getApplication())
    private val utc = { ZoneOffset.UTC }
    private val today = LocalDate.of(2026, 12, 6)
    private fun at(iso: String) = Instant.parse(iso).toEpochMilli()

    private fun build(v: ChatView, pending: List<PendingItem> = emptyList()) = ChatItems(texts, utc).build(v, pending, today)

    private fun coldView() = ChatView().apply { hearAll(Fixtures.COLD_START) }

    @Test fun coldStartRows() {
        val b = build(coldView())
        assertEquals(
            listOf(
                "p:0+64", "p:64+32", "p:96+4", "day:2026-12-05", "m:100", "m:101", "day:2026-12-06", "m:102", "m:104", "m:105",
            ),
            b.items.map { it.key },
        )
        val first = b.items[0] as ChatItem.Summary
        assertEquals("Paulo set up Elumem; discussed backups, the Android app", first.text) // marks dropped
        assertEquals(at("2026-11-02T18:40:11.512Z"), first.date)
        assertEquals(false, first.open)
        assertNull((b.items[2] as ChatItem.Summary).text) // summary not written yet
        assertEquals("Ontem", (b.items[3] as ChatItem.Day).label)
        assertEquals("Hoje", (b.items[6] as ChatItem.Day).label)
        assertEquals(ChatItem.User(100, "oi", emptyList(), at("2026-12-05T12:00:00.000Z")), b.items[4])
        val reply = b.items[5] as ChatItem.Assistant
        assertEquals(listOf(MdBlock.Para(listOf(listOf(MdInline.Text("Olá! "), MdInline.Bold("Tudo certo."))))), reply.blocks)
        // the call and its result make one row
        val tool = b.items[7] as ChatItem.Tool
        assertEquals("Consultou a memória", tool.label)
        assertEquals("64+16|backups\n80+16|android", tool.detail)
        assertEquals(listOf("9f86d081884c7d65.jpeg"), (b.items[9] as ChatItem.User).images)
        assertNull(b.wait)
    }

    @Test fun aLiveAnswerAlreadyLoggedShowsOnce() {
        val v = ChatView()
        v.hear(ServerMsg.Know(whole = mapOf("0" to Entry("user", "oi", "2026-12-06T10:00:00Z"))))
        v.hear(ServerMsg.View(listOf(Part(0, 1)), 0))
        v.live += Live("unii", "\n\nOlá! Tudo certo?")
        assertEquals(listOf("day:2026-12-06", "m:0", "live:0"), build(v).items.map { it.key })
        // the step ends: the reply is logged before the live text (all of it by then) is cleared
        v.hear(ServerMsg.Know(whole = mapOf("1" to Entry("unii", "Olá! Tudo certo?", "2026-12-06T10:00:01Z"))))
        v.hear(ServerMsg.View(listOf(Part(0, 1), Part(1, 1)), 0))
        assertEquals(listOf("day:2026-12-06", "m:0", "m:1"), build(v).items.map { it.key })
        // a new step's answer, after a call, is its own
        v.hear(ServerMsg.Know(whole = mapOf("2" to Entry("tool", "date {}", "2026-12-06T10:00:02Z"))))
        v.hear(ServerMsg.View(listOf(Part(0, 1), Part(1, 1), Part(2, 1)), 0))
        v.live.clear()
        v.live += Live("unii", "Olá")
        assertEquals("live:0", build(v).items.last().key)
        // nor is one that only starts like the last reply (the user wrote while it was said)
        v.hear(ServerMsg.Know(whole = mapOf("3" to Entry("unii", "Olá! Tudo certo por aqui.", "2026-12-06T10:00:03Z"))))
        v.hear(ServerMsg.View(listOf(Part(0, 1), Part(1, 1), Part(2, 1), Part(3, 1)), 0))
        v.live.clear()
        v.live += Live("unii", "Olá! Tudo")
        assertEquals("live:0", build(v).items.last().key)
    }

    @Test fun openBlocksNestTheirHalves() {
        val v = coldView()
        v.openPart(64, 32)
        v.hearAll(Fixtures.ZOOM)
        v.openPart(80, 16)
        val rows = build(v).items.take(6)
        assertEquals(listOf("p:0+64", "p:64+32", "p:64+16", "p:80+16", "p:80+8", "p:88+8"), rows.map { it.key })
        assertEquals(listOf(0, 0, 1, 1, 2, 2), rows.map { it.depth })
        assertEquals(listOf(false, true, false, true, false, false), rows.map { (it as ChatItem.Summary).open })
        assertEquals("Backups: rsync to the NAS", (rows[2] as ChatItem.Summary).text)
        v.shutPart(64, 32)
        assertEquals(listOf("p:0+64", "p:64+32", "p:96+4"), build(v).items.take(3).map { it.key })
    }

    @Test fun aSingleMessageOpenedByHandHasABarAndTheMessageInside() {
        val v = ChatView()
        v.hear(ServerMsg.Know(whole = mapOf("0" to Entry("tool", "date {\"id\":3}", "2026-12-06T10:00:00Z"))))
        v.hear(ServerMsg.Know(nodes = mapOf("0+1" to Node("tool: date {\"id\":3}", "2026-12-06T10:00:00Z"))))
        v.hear(ServerMsg.View(listOf(Part(0, 1), Part(1, 1)), 1))
        val folded = build(v).items.first() as ChatItem.Summary
        assertEquals("Conferiu a data de uma mensagem", folded.text)
        v.openPart(0, 1)
        val rows = build(v).items
        assertEquals(ChatItem.Summary(0, 1, "Conferiu a data de uma mensagem", at("2026-12-06T10:00:00Z"), true, 0), rows[0])
        assertEquals("m:0", rows[1].key)
        assertEquals(1, rows[1].depth)
    }

    @Test fun streamingTailAndWaitCaption() {
        val v = coldView()
        val frames = Fixtures.frames(Fixtures.REPLY)
        frames.take(4).forEach { v.hear(it) }
        assertEquals("Pensando…", build(v).wait)
        v.hear(ServerMsg.State(busy = true, wait = "summaries"))
        assertEquals("Organizando a memória…", build(v).wait)
        frames.drop(4).take(7).forEach { v.hear(it) }
        val b = build(v)
        assertNull(b.wait)
        val tail = b.items.takeLast(4)
        // the thought after its message (106) is live, not logged yet: only the stream shows it
        assertEquals("m:106", tail[0].key)
        assertEquals(listOf("mind", "unii", "tool"), tail.drop(1).map { (it as ChatItem.Streaming).kind })
        assertEquals("Consultou a memória", (tail[3] as ChatItem.Streaming).text)
        frames.drop(11).forEach { v.hear(it) }
        val end = build(v).items
        val keys = end.map { it.key }
        assertTrue(keys.containsAll(listOf("m:106", "mind:106:0", "m:107", "m:108", "m:110")))
        assertTrue("m:109" !in keys) // folded into the call's row
        assertTrue(end.none { it is ChatItem.Streaming })
    }

    @Test fun voiceNotesReportsAndTranslatedNotes() {
        val v = ChatView()
        val entries = listOf(
            Entry("user", "[Nota de voz · 4:12]\n\nreunião sobre o backup", "2026-12-06T10:00:00Z"),
            Entry("work", "[FireAnt]\nFeito.\n\nFull chat: zoom(\"FireAnt\")", "2026-12-06T10:01:00Z"),
            Entry("note", "Stopped by the user: Unii's turn.", "2026-12-06T10:02:00Z"),
            Entry("note", "No reply: the AI service is busy or unavailable right now. Send a message to try again.", "2026-12-06T10:03:00Z"),
            Entry("unii", "Começando\n[cut off: stopped]", "2026-12-06T10:04:00Z"),
            Entry("echo", "error: no such file", "2026-12-06T10:05:00Z"),
            Entry("strange", "kind from the future", "2026-12-06T10:06:00Z"),
        )
        entries.forEachIndexed { i, e -> v.hear(ServerMsg.Know(whole = mapOf("$i" to e))) }
        v.hear(ServerMsg.View(entries.indices.map { Part(it, 1) }, 0))
        val rows = build(v).items.drop(1) // a day separator first
        assertEquals(ChatItem.Voice(0, 252_000, "reunião sobre o backup", at("2026-12-06T10:00:00Z")), rows[0])
        assertEquals("FireAnt", (rows[1] as ChatItem.AgentReport).name)
        assertEquals("Feito.", (rows[1] as ChatItem.AgentReport).text)
        assertEquals("Você interrompeu a resposta.", (rows[2] as ChatItem.Note).text)
        assertEquals("Sem resposta: o serviço de IA está ocupado ou indisponível agora. Envie uma mensagem para tentar de novo.", (rows[3] as ChatItem.Note).text)
        assertEquals("Começando\n[interrompido]", (rows[4] as ChatItem.Assistant).text)
        val orphan = rows[5] as ChatItem.Tool
        assertEquals("Resultado", orphan.label)
        assertTrue(orphan.failed)
        assertEquals("kind from the future", (rows[6] as ChatItem.Note).text)
    }

    @Test fun pendingRowsHideOnceTheServerLoggedThem() {
        val v = coldView()
        val sentAt = at("2026-12-06T12:00:50Z")
        val p1 = PendingItem("u1", "text", "e o backup?", sentAt, null)
        val p2 = PendingItem("u2", "text", "e o backup?", sentAt + 1, null)
        val failed = PendingItem("u3", "text", "oi", sentAt + 2, "Recusado.")
        assertEquals(listOf("pend:u1", "pend:u2", "pend:u3"), build(v, listOf(p1, p2, failed)).items.takeLast(3).map { it.key })
        // the entry arrives before the POST's answer: it hides one of the two identical messages, not both
        v.hear(ServerMsg.EntryMsg(id = 106, kind = "user", text = "e o backup?", date = "2026-12-06T12:01:00.000Z"))
        assertEquals(listOf("m:106", "pend:u2", "pend:u3"), build(v, listOf(p1, p2, failed)).items.takeLast(3).map { it.key })
        // an old message with the same text does not hide a new one
        val later = PendingItem("u4", "text", "oi, tudo bem?", at("2026-12-06T13:00:00Z"), null)
        assertEquals("pend:u4", build(v, listOf(later)).items.last().key)
    }

    @Test fun dayLabels() {
        val items = ChatItems(texts, utc)
        assertEquals("Hoje", items.dayLabel(today, today))
        assertEquals("Ontem", items.dayLabel(today.minusDays(1), today))
        assertEquals("qui, 3 dez", items.dayLabel(LocalDate.of(2026, 12, 3), today))
        assertEquals("dom, 30 nov 2025", items.dayLabel(LocalDate.of(2025, 11, 30), today))
    }

    @Test fun toolLabelsInPortuguese() {
        val tr = Translate(texts)
        assertEquals("Buscou na web: elumem android", tr.tool(Calls.parse("web_search {\"query\":\"elumem android\"}")))
        assertEquals("Buscou na web: chuva sp", tr.tool(Calls.parse("web_search {\"type\":\"search\",\"action\":{\"query\":\"chuva sp\"}}")))
        assertEquals("Buscou na web", tr.tool(Calls.parse("web_search {}")))
        assertEquals("Criou 2 agentes", tr.tool(Calls.parse("spawn {\"tasks\":[\"a\",\"b\"]}")))
        assertEquals("Criou 1 agente", tr.tool(Calls.parse("spawn {\"tasks\":[\"a\"]}")))
        assertEquals("Falou com FireAnt", tr.tool(Calls.parse("tell {\"name\":\"FireAnt\",\"message\":\"oi\"}")))
        assertEquals("Leu a conversa de FireAnt", tr.tool(Calls.parse("zoom {\"id\":\"FireAnt\"}")))
        assertEquals("Rodou um comando: ls · mac", tr.tool(Calls.parse("shell {\"command\":\"ls\",\"device\":\"mac\"}")))
        assertEquals("Usou a ferramenta lookup: 3", tr.tool(Calls.parse("lookup {\"n\":3}")))
        assertEquals("Anotou no seu perfil", tr.tool(Calls.parse("profile {\"section\":\"pessoas\",\"text\":\"João: sócio.\"}")))
        assertEquals("Agendou um lembrete: Ligar para o João", tr.tool(Calls.parse("remind {\"when\":\"2026-12-07T09:00\",\"text\":\"Ligar para o João\"}")))
        assertEquals("Agendou um lembrete", tr.tool(Calls.parse("remind {\"when\":\"2026-12-07T09:00\",\"text\":\"perguntar como foi\",\"mode\":\"wake\"}")))
        assertEquals("Anotou para si", tr.tool(Calls.parse("self {\"section\":\"pensamentos\",\"text\":\"Perguntar da entrevista.\"}")))
        assertEquals("Guardou para retomar depois", tr.tool(Calls.parse("remind {\"when\":\"2026-12-07T19:00\",\"text\":\"perguntar da entrevista\",\"own\":true}")))
        assertEquals("Procurou na memória: restaurante João", tr.tool(Calls.parse("recall {\"query\":\"restaurante João\"}")))
        assertEquals("Releu o dia 2026-03-03", tr.tool(Calls.parse("day {\"date\":\"2026-03-03\"}")))
        assertEquals("Conferiu os lembretes", tr.tool(Calls.parse("reminders {}")))
        assertEquals("Cancelou um lembrete", tr.tool(Calls.parse("unremind {\"id\":7}")))
        assertEquals("Agenda do Elumem: perguntar como foi", tr.note("[Agenda]\nperguntar como foi"))
        assertEquals("O serviço de IA está ocupado: tentando de novo em 4 s.", tr.thought("The AI service is busy: asking again in 4 s."))
        assertEquals("Você interrompeu: FireAnt, a resposta.", tr.note("Stopped by the user: FireAnt, Unii's turn."))
        assertEquals("Agente GhostOwl não encontrado.", tr.note("No agent GhostOwl."))
        assertEquals("Something new.", tr.note("Something new."))
        // a failed pending message shows the server's refusal in pt-BR
        assertEquals("Imagens precisam ser PNG, JPEG, GIF ou WEBP.", tr.note("Images are png, jpeg, gif or webp."))
    }

    @Test fun anAgentPageShowsItsLogAndLive() {
        val v = ChatView()
        v.hear(ServerMsg.State(busy = true, agents = listOf("FireAnt")))
        v.goto("FireAnt")
        assertTrue(build(v).agentPage!!.loading)
        v.hear(ServerMsg.Agent("FireAnt", true))
        v.hear(ServerMsg.EntryMsg(agent = "FireAnt", kind = "note", text = "subagent"))
        v.hear(ServerMsg.EntryMsg(agent = "FireAnt", kind = "tool", text = "shell {\"command\":\"ls\"}"))
        v.hear(ServerMsg.EntryMsg(agent = "FireAnt", kind = "echo", text = "a.kt"))
        v.hear(ServerMsg.Delta(agent = "FireAnt", kind = "unii", text = "Pronto"))
        val page = build(v).agentPage!!
        assertEquals("FireAnt · trabalhando", page.caption)
        assertEquals(listOf("a:FireAnt:0", "a:FireAnt:1", "a:FireAnt:live:0"), page.items.map { it.key })
        assertEquals("a.kt", (page.items[1] as ChatItem.Tool).detail)
    }
}
