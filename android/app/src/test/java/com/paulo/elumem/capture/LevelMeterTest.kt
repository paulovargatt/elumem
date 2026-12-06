package com.paulo.elumem.capture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.pow
import kotlin.math.sin

class LevelMeterTest {
    private fun sine(amplitude: Double, n: Int = 533) = ShortArray(n) { (amplitude * 32767 * sin(2 * PI * 440 * it / 16_000.0)).toInt().toShort() }

    @Test fun rmsOfKnownSignals() {
        assertEquals(0.0, LevelMeter.rms(ShortArray(100), 0, 100), 1e-12)
        val square = ShortArray(100) { if (it % 2 == 0) 16384 else -16384 }
        assertEquals(0.5, LevelMeter.rms(square, 0, 100), 1e-9)
        assertEquals(0.5 / kotlin.math.sqrt(2.0), LevelMeter.rms(sine(0.5, 16_000), 0, 16_000), 1e-3)
        assertEquals(0.0, LevelMeter.rms(square, 0, 0), 0.0)
    }

    @Test fun normalizeOnADbScale() {
        assertEquals(0f, LevelMeter.normalize(0.0))
        assertEquals(0f, LevelMeter.normalize(10.0.pow(-60 / 20.0)))
        assertEquals(0f, LevelMeter.normalize(10.0.pow(-55 / 20.0)), 1e-5f)
        assertEquals(1f, LevelMeter.normalize(10.0.pow(-12 / 20.0)), 1e-5f)
        assertEquals(1f, LevelMeter.normalize(1.0))
        assertEquals(0.5f, LevelMeter.normalize(10.0.pow(-33.5 / 20.0)), 1e-4f)
    }

    @Test fun silenceStaysAtZero() {
        val m = LevelMeter()
        repeat(100) { m.push(0.0) }
        assertEquals(0f, m.level)
        assertTrue(m.history().all { it == 0f })
    }

    @Test fun fastAttackSlowRelease() {
        val m = LevelMeter()
        val loud = LevelMeter.rms(sine(0.5), 0, 533)
        val up = (1..6).map { m.push(loud) }
        assertTrue("rises monotonically", up.zipWithNext().all { (a, b) -> b >= a })
        assertTrue("near the top within ~200 ms", up.last() > 0.95f)
        val attackSteps = up.indexOfFirst { it > 0.5f } + 1
        val down = (1..60).map { m.push(0.0) }
        assertTrue("falls monotonically", down.zipWithNext().all { (a, b) -> b <= a })
        val releaseSteps = down.indexOfFirst { it < 0.5f } + 1
        assertTrue("release ($releaseSteps) slower than attack ($attackSteps)", releaseSteps > attackSteps * 2)
        assertTrue("settles to silence", down.last() == 0f)
    }

    @Test fun smoothingDampsSpikes() {
        val m = LevelMeter()
        val quiet = 10.0.pow(-45 / 20.0)
        repeat(30) { m.push(quiet) }
        val base = m.level
        m.push(1.0) // one 33 ms click
        val spike = m.level
        repeat(3) { m.push(quiet) }
        assertTrue(spike < 1f)
        assertTrue(m.level < spike)
        assertTrue(m.level > base)
    }

    @Test fun historyRollsAt64AndStaysInRange() {
        val m = LevelMeter()
        val values = (0 until 200).map { if (it % 7 < 3) 0.3 else 0.001 }
        values.forEach { m.push(it) }
        val h = m.history()
        assertEquals(64, h.size)
        assertTrue(h.all { it in 0f..1f })
        assertEquals(m.level, h.last())
        m.quiet()
        assertEquals(0f, m.level)
        assertEquals(64, m.history().size)
    }
}
