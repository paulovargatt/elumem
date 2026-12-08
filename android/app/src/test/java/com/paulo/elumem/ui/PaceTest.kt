package com.paulo.elumem.ui

import com.paulo.elumem.ui.screens.Pace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The reading pace of a streamed answer, frame by frame (no screen). */
class PaceTest {
    private val frame = 16_000_000L

    /** Runs frames from [from] (ns) to [to], [arrive] setting the length received at each; returns the last time. */
    private fun run(p: Pace, from: Long, to: Long, arrive: (Long) -> Int = { p.target }, check: (Long) -> Unit = {}): Long {
        var t = from
        while (t <= to) {
            p.target = arrive(t)
            p.step(t)
            check(t)
            t += frame
        }
        return t - frame
    }

    @Test fun aWholeAnswerLandingAtOnceShowsWithinASecond() {
        val p = Pace(0)
        p.target = 1000
        p.resume()
        run(p, 0, 496_000_000L)
        assertTrue("half way: ${p.shown}", p.shown in 470..530)
        run(p, 512_000_000L, 1_008_000_000L)
        assertEquals(1000, p.shown)
        assertFalse(p.step(1_024_000_000L))
    }

    @Test fun aShortAnswerGoesAtTheReadingPace() {
        val p = Pace(0)
        p.target = 45
        p.resume()
        run(p, 0, 256_000_000L)
        // 90 characters a second: about 22 in a quarter second, not all 45 at once
        assertTrue("${p.shown}", p.shown in 19..25)
        run(p, 272_000_000L, 528_000_000L)
        assertEquals(45, p.shown)
    }

    @Test fun aFastStreamIsNeverMoreThanASecondBehind() {
        val p = Pace(0)
        p.resume()
        // 400 characters a second for 5 s: the reveal keeps up, each character within a second of arriving
        val rate = { t: Long -> minOf(2000, (t / 1_000_000L * 400 / 1000).toInt()) }
        val end = run(p, 0, 7_000_000_000L, arrive = rate) { t ->
            assertTrue(p.shown <= p.target)
            if (t > 1_100_000_000L) assertTrue("at $t: ${p.shown}", p.shown >= rate(t - 1_032_000_000L))
        }
        assertTrue(end >= 6_000_000_000L)
        assertEquals(2000, p.shown)
    }

    @Test fun aSlowStreamIsShownAsItComes() {
        val p = Pace(0)
        p.resume()
        // 60 characters a second, under the reading pace: never more than a few behind
        run(p, 0, 3_000_000_000L, arrive = { t -> (t / 1_000_000L * 60 / 1000).toInt() }) { t ->
            if (t > 100_000_000L) assertTrue("${p.target - p.shown}", p.target - p.shown <= 3)
        }
    }

    @Test fun textToldAnewShorterIsCutBack() {
        val p = Pace(0)
        p.target = 300
        p.resume()
        run(p, 0, 400_000_000L)
        assertTrue(p.shown > 50)
        p.target = 20
        assertFalse(p.step(416_000_000L))
        assertEquals(20, p.shown)
    }

    @Test fun twoDriversInOneFrameStepOnce() {
        val p = Pace(0)
        p.target = 1000
        p.resume()
        p.step(0)
        p.step(frame)
        val once = p.shown
        p.step(frame)
        assertEquals(once, p.shown)
    }
}
