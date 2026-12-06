package com.paulo.elumem.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.random.Random

class RecorderCoreTest {
    /** In-memory segments: what each one received, and whether it was closed or aborted. */
    private class MemSinks : SinkFactory {
        inner class Sink(val index: Int) : SegmentSink {
            val data = ArrayList<Short>()
            var closed = false
            var aborted = false
            override fun write(pcm: ShortArray, offset: Int, length: Int) {
                check(!closed && !aborted)
                for (i in offset until offset + length) data += pcm[i]
            }
            override fun close(): File? { closed = true; return if (failClose) null else File("seg-$index") }
            override fun abort() { aborted = true }
        }
        val opened = ArrayList<Sink>()
        var failClose = false
        override fun open(index: Int) = Sink(index).also { opened += it }
    }

    private class Harness(rate: Int = 1000, segment: Long = 1000, cap: Long = Long.MAX_VALUE) {
        val sinks = MemSinks()
        val handed = ArrayList<Triple<Int, String, Long>>()
        val states = ArrayList<RecState>()
        val core = RecorderCore(
            "r1", rate, segment, cap, sinks,
            onSegment = { i, f, n -> handed += Triple(i, f.name, n) },
            publish = { states += it },
        )
        private var next = 0
        val fed = ArrayList<Short>()

        /** Feeds [n] samples carrying a running counter, so order and loss are visible. */
        fun feed(n: Int): Boolean {
            val pcm = ShortArray(n) { (next + it).toShort() }
            next += n
            if (core.status == RecStatus.Recording) fed += pcm.toList()
            return core.feed(pcm, n)
        }
    }

    @Test fun segmentsAreGaplessAcrossRandomChunks() {
        val h = Harness()
        h.core.start()
        val rnd = Random(42)
        var total = 0
        while (total < 5300) {
            val n = minOf(rnd.nextInt(1, 700), 5300 - total)
            h.feed(n)
            total += n
        }
        // five full segments were handed while recording, not at the end
        assertEquals(listOf(0, 1, 2, 3, 4), h.handed.map { it.first })
        assertTrue(h.core.finish())
        assertEquals(listOf(0, 1, 2, 3, 4, 5), h.handed.map { it.first })
        assertEquals(listOf(1000, 1000, 1000, 1000, 1000, 300), h.sinks.opened.map { it.data.size })
        assertEquals(h.fed, h.sinks.opened.flatMap { it.data })
        assertTrue(h.sinks.opened.all { it.closed })
        assertEquals(listOf(1000L, 2000, 3000, 4000, 5000, 5300), h.handed.map { it.third })
        assertEquals(5300L, h.core.handedMs)
        assertEquals(6, h.core.segments)
    }

    @Test fun oneChunkSpanningSeveralBoundaries() {
        val h = Harness(segment = 100)
        h.core.start()
        h.feed(350)
        assertEquals(3, h.handed.size)
        h.core.finish()
        assertEquals(listOf(100, 100, 100, 50), h.sinks.opened.map { it.data.size })
        assertEquals(h.fed, h.sinks.opened.flatMap { it.data })
    }

    @Test fun exactBoundaryOpensNoEmptySegment() {
        val h = Harness()
        h.core.start()
        repeat(4) { h.feed(500) }
        assertEquals(2, h.handed.size)
        h.core.finish()
        assertEquals(2, h.sinks.opened.size)
        assertEquals(2, h.core.segments)
    }

    @Test fun elapsedExcludesPausedTime() {
        val h = Harness()
        h.core.start()
        h.feed(1500)
        assertEquals(1500L, h.core.elapsedMs)
        assertTrue(h.core.pause())
        h.feed(700) // arrives while paused: dropped
        assertEquals(1500L, h.core.elapsedMs)
        assertTrue(h.core.resume())
        h.feed(500)
        assertEquals(2000L, h.core.elapsedMs)
        h.core.finish()
        assertEquals(2000L, h.core.handedMs)
        assertEquals(2000, h.sinks.opened.sumOf { it.data.size })
        assertEquals(h.fed, h.sinks.opened.flatMap { it.data })
        assertEquals(2000L, h.states.last().elapsedMs)
    }

    @Test fun elapsedAtOtherRates() {
        val h = Harness(rate = 16_000, segment = 16_000L * 60)
        h.core.start()
        repeat(30 * 90) { h.feed(533) } // ~90 s in 33 ms reads
        assertEquals(30L * 90 * 533 * 1000 / 16_000, h.core.elapsedMs)
        assertEquals(1, h.handed.size)
    }

    @Test fun stateMachine() {
        val h = Harness()
        val c = h.core
        assertFalse(c.pause())
        assertFalse(c.resume())
        assertFalse(c.finish())
        assertFalse(c.done())
        assertTrue(c.start())
        assertFalse(c.start())
        assertFalse(c.resume())
        assertTrue(c.pause())
        assertFalse(c.pause())
        assertTrue(c.resume())
        h.feed(10)
        assertTrue(c.finish())
        assertEquals(RecStatus.Finishing, c.status)
        assertFalse(c.pause())
        assertFalse(c.finish())
        assertFalse(c.discard())
        assertTrue(c.done())
        assertEquals(RecStatus.Idle, c.status)
        val seen = h.states.map { it.status }.distinctConsecutive()
        assertEquals(
            listOf(RecStatus.Recording, RecStatus.Paused, RecStatus.Recording, RecStatus.Finishing, RecStatus.Idle),
            seen,
        )
        assertTrue(h.states.all { it.id == "r1" })
    }

    @Test fun finishFromPause() {
        val h = Harness()
        h.core.start()
        h.feed(250)
        h.core.pause()
        assertTrue(h.core.finish())
        assertEquals(1, h.handed.size)
        assertEquals(250L, h.core.handedMs)
    }

    @Test fun discardAbortsTheOpenSegment() {
        val h = Harness()
        h.core.start()
        h.feed(1200)
        assertTrue(h.core.discard())
        assertEquals(RecStatus.Idle, h.core.status)
        assertEquals(1, h.handed.size) // the complete one was already handed (the outbox drops it)
        assertTrue(h.sinks.opened[1].aborted)
        assertFalse(h.core.finish())
    }

    @Test fun capStopsExactly() {
        val h = Harness(cap = 2500)
        h.core.start()
        assertFalse(h.feed(2000))
        assertTrue(h.feed(1000))
        assertEquals(2500L, h.core.samples)
        h.core.finish()
        assertEquals(listOf(1000, 1000, 500), h.sinks.opened.map { it.data.size })
        assertEquals(h.fed.take(2500), h.sinks.opened.flatMap { it.data })
    }

    @Test fun aFailedSegmentKeepsIndicesContiguous() {
        val h = Harness()
        h.core.start()
        h.sinks.failClose = true
        h.feed(1000) // lost in the encoder
        h.sinks.failClose = false
        h.feed(1000)
        h.core.finish()
        assertEquals(listOf(0), h.handed.map { it.first })
        assertEquals(1, h.core.segments)
        assertEquals(1000L, h.core.handedMs)
        assertEquals(1000L, h.core.elapsedMs)
    }

    @Test fun abortSegmentDropsOnlyTheOpenOne() {
        val h = Harness()
        h.core.start()
        h.feed(1400)
        h.core.abortSegment()
        assertEquals(1000L, h.core.samples)
        h.core.finish()
        assertEquals(1, h.core.segments)
    }

    @Test fun stateCarriesLevelsAndSegments() {
        val h = Harness()
        h.core.start()
        repeat(100) { h.core.feed(ShortArray(33) { if (it % 2 == 0) 12000 else -12000 }, 33) }
        val st = h.states.last()
        assertEquals(64, st.levels.size)
        assertTrue(st.level > 0.8f)
        assertEquals(3, st.segments)
        h.core.pause()
        assertEquals(0f, h.states.last().level)
        assertEquals(64, h.states.last().levels.size)
    }

    private fun <T> List<T>.distinctConsecutive(): List<T> = filterIndexed { i, v -> i == 0 || this[i - 1] != v }
}
