package com.paulo.elumem.chat

import android.app.Application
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
class MemoryTimelineTest {
    private val texts = ChatTexts.from(RuntimeEnvironment.getApplication())
    private val today = LocalDate.of(2026, 12, 6)
    private val timeline = MemoryTimeline(texts) { ZoneOffset.UTC }
    private fun at(iso: String) = Instant.parse(iso).toEpochMilli()

    /** §5.9: roots [0,64] [64,32] [96,8] [104,2] [106,1], with their summaries. */
    private fun view() = ChatView().apply {
        memory(true)
        hear(ServerMsg.Know(nodes = mapOf(
            "0+64" to Node("Set up **Elumem**", "2025-08-01T10:00:00Z"),
            "64+32" to Node("Backups planned", "2026-11-20T10:00:00Z"),
            "96+8" to Node("Android app", "2026-12-02T10:00:00Z"),
            "104+2" to Node("Asked about the weather", "2026-12-06T08:00:00Z"),
        )))
        hear(ServerMsg.Know(whole = mapOf("106" to Entry("user", "oi", "2026-12-06T09:00:00Z"))))
        hear(ServerMsg.Root(listOf(Part(0, 64), Part(64, 32), Part(96, 8), Part(104, 2), Part(106, 1))))
    }

    @Test fun loadingUntilTheRootsArrive() {
        val v = ChatView()
        v.memory(true)
        assertTrue(timeline.build(v, Conn.Online, today).loading)
    }

    @Test fun rootsGroupedByPeriodNewestFirst() {
        val m = timeline.build(view(), Conn.Online, today)
        assertEquals(false, m.loading)
        assertEquals(107, m.count)
        assertEquals(listOf("Hoje", "Esta semana", "Novembro", "2025"), m.groups.map { it.label })
        assertEquals(listOf("106+1", "104+2"), m.groups[0].blocks.map { it.key })
        val oldest = m.groups[3].blocks.single()
        assertEquals("Set up Elumem", oldest.text)
        assertNull(oldest.from)
        assertEquals(at("2025-08-01T10:00:00Z"), oldest.to)
        // a block starts where the one before it ended
        val nov = m.groups[2].blocks.single()
        assertEquals(at("2025-08-01T10:00:00Z"), nov.from)
        val single = m.groups[0].blocks[0]
        assertEquals("oi", single.text)
        assertEquals("user", single.kind)
    }

    @Test fun anOpenBlockShowsItsHalves() {
        val v = view()
        v.memoryOpenPart(64, 32)
        v.hear(ServerMsg.Know(nodes = mapOf("64+16" to Node("rsync to the NAS", "2026-11-10T10:00:00Z"))))
        val block = timeline.build(v, Conn.Online, today).groups[2].blocks.single()
        assertTrue(block.open)
        assertEquals(listOf("64+16", "80+16"), block.children.map { it.key })
        assertEquals("rsync to the NAS", block.children[0].text)
        assertNull(block.children[1].text) // not written yet
        assertEquals(at("2026-11-10T10:00:00Z"), block.children[1].from)
        v.memoryShutPart(64, 32)
        assertTrue(timeline.build(v, Conn.Online, today).groups[2].blocks.single().children.isEmpty())
    }
}
