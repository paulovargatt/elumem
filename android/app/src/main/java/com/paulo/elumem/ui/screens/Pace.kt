package com.paulo.elumem.ui.screens

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import com.paulo.elumem.chat.ChatItem
import com.paulo.elumem.chat.Md
import com.paulo.elumem.chat.MdBlock
import com.paulo.elumem.chat.MdCut
import kotlin.math.max
import kotlin.math.min

/**
 * How much of a streamed answer is on screen. The model writes far faster than anyone reads (a whole answer can
 * land in a second or two, which reads as one block), so the text shown walks toward the text received at a
 * reading pace: [BASE_CPS] characters a second, faster when it falls behind, so that every character shows at most
 * [CATCH_UP_NS] after it arrived. Driven by the frame clock ([DrivePace]), one step per frame.
 */
@Stable
class Pace internal constructor(start: Int) {
    /** Characters on screen. */
    var shown by mutableIntStateOf(start)
        private set

    /** Characters received: the length of the text being revealed. */
    var target by mutableIntStateOf(start)

    private var exact = start.toDouble()
    /** The length whose arrival is already on the clock. */
    private var timed = start
    /** Arrivals not fully shown yet: each length and when it must be on screen (frame time, ns). */
    private val due = ArrayDeque<Due>()
    private var last = NONE

    private class Due(val length: Int, val by: Long)

    /** A run of frames starts: the first one only takes the time. */
    internal fun resume() {
        last = NONE
    }

    /** One frame at [t] (ns). True while there is more to show. Two callers in one frame step once. */
    internal fun step(t: Long): Boolean {
        val goal = target
        if (t == last) return shown < goal
        if (goal < exact) {
            // the text was told anew, shorter
            exact = goal.toDouble()
            due.clear()
        }
        if (goal > timed) due.addLast(Due(goal, t + CATCH_UP_NS))
        timed = goal
        if (last != NONE && t > last) {
            val dt = (t - last) / 1e9
            var rate = BASE_CPS
            for (d in due) rate = max(rate, (d.length - exact) / max((d.by - t) / 1e9, dt))
            exact = min(goal.toDouble(), exact + rate * dt)
        }
        last = t
        while (due.isNotEmpty() && due.first().length <= exact) due.removeFirst()
        shown = exact.toInt()
        return shown < goal
    }

    companion object {
        /** The reading pace, in characters a second. */
        const val BASE_CPS = 90.0

        /** The most a character waits between arriving and showing. */
        const val CATCH_UP_NS = 1_000_000_000L

        private const val NONE = Long.MIN_VALUE
    }
}

/**
 * The paces of one screen's answers. A live answer's row reports its pace here ([live]); once the answer leaves the
 * rows ([rows]: its step ended and it was logged, or it stopped), the logged message that replaces it takes the pace
 * over ([claim]) and goes on from where the live row was, once: anything composed later (scrolled back into view, a
 * new process) shows whole. [pacing] is true while such a hand-over is still revealing, so the status and the
 * completion tick wait for what is seen.
 */
@Stable
class Paces(private val clock: () -> Long = SystemClock::uptimeMillis) {
    private class Live(var text: String, val pace: Pace, var goneAt: Long = -1)

    private val lives = HashMap<String, Live>()
    private val running = mutableStateMapOf<String, Boolean>()

    /** A reply handed over is still being revealed. */
    val pacing: Boolean get() = running.isNotEmpty()

    /**
     * The rows about to be shown (call before they compose): a live answer no longer among them was logged or
     * stopped, and only then may a message take its pace (an older one that starts alike, scrolled into view while
     * the answer streams, never does).
     */
    internal fun rows(items: List<ChatItem>, more: List<ChatItem> = emptyList()) {
        if (lives.isEmpty()) return
        val now = clock()
        lives.entries.removeAll { it.value.goneAt >= 0 && now - it.value.goneAt > HANDOFF_MS }
        fun ChatItem.answers(key: String) = this is ChatItem.Streaming && kind == "unii" && this.key == key
        for ((key, l) in lives) {
            if (l.goneAt < 0 && items.none { it.answers(key) } && more.none { it.answers(key) }) l.goneAt = now
        }
    }

    /** The live row [key] shows [text] at [pace]. */
    internal fun live(key: String, text: String, pace: Pace) {
        val l = lives[key]
        if (l != null && l.pace === pace) {
            l.text = text
        } else {
            lives[key] = Live(text, pace)
        }
    }

    /**
     * The live row [key] left the composition. Scrolled away while the answer still streams: forgotten, so whatever
     * shows it later shows it whole. Gone from the rows: kept a moment for the message replacing it.
     */
    internal fun left(key: String, pace: Pace) {
        val l = lives[key] ?: return
        if (l.pace === pace && l.goneAt < 0) lives.remove(key)
    }

    /**
     * The pace of the live answer the logged message [text] replaces, if it was still behind: its target becomes
     * [text]'s length. Matched by its text (the logged message starts with what streamed, trimmed as the log trims
     * it), once.
     */
    internal fun claim(text: String): Pace? {
        val now = clock()
        lives.entries.removeAll { it.value.goneAt >= 0 && now - it.value.goneAt > HANDOFF_MS }
        val hit = lives.entries.firstOrNull { (_, l) -> l.goneAt >= 0 && l.text.isNotBlank() && text.trimStart().startsWith(l.text.trim()) }
            ?: return null
        lives.remove(hit.key)
        val live = hit.value
        // what the live text had before its first word and the logged one hasn't (the log trims): shown counts it
        val lead = (live.text.length - live.text.trimStart().length) - (text.length - text.trimStart().length)
        val pace = if (lead <= 0) live.pace else Pace(max(0, live.pace.shown - lead))
        if (pace.shown >= text.length) return null
        pace.target = text.length
        return pace
    }

    internal fun running(key: String, on: Boolean) {
        if (on) running[key] = true else running.remove(key)
    }

    private companion object {
        /** A logged message arriving later than this after its live row left shows whole. */
        const val HANDOFF_MS = 4_000L
    }
}

/** The answers' paces on the conversation screen (null: everything shows as it arrives). */
val LocalPaces = staticCompositionLocalOf<Paces?> { null }

/**
 * Steps [pace] on the frame clock while it is behind. [key] set: the row reports it as [Paces.pacing] meanwhile
 * (a hand-over; a live row says it streams by being there).
 */
@Composable
internal fun DrivePace(pace: Pace, paces: Paces, key: String?) {
    LaunchedEffect(pace) {
        snapshotFlow { pace.target }.collect {
            if (pace.shown == pace.target) return@collect
            if (key != null) paces.running(key, true)
            try {
                pace.resume()
                do {
                    val more = withFrameNanos { t -> pace.step(t) }
                } while (more)
            } finally {
                if (key != null) paces.running(key, false)
            }
        }
    }
}

/**
 * Where a reveal of [text] at [shown] characters ends on screen: at a word's end (a frame or several show a word
 * whole, and the row recomposes per word, not per frame); past an inline span already received whole (bold, code, a
 * link: never its markers raw); and a table only once its head and rule are in, then each whole row ([final]: [text]
 * is all there is, its last line whole). Never half a surrogate pair. A span's end counts as a word's end, so the
 * reveal never goes back as it walks on; and a live text's end ([final] false) is not one (more of its last word may
 * be on its way), so what shows never shrinks when it comes.
 */
internal fun revealEnd(text: String, shown: Int, final: Boolean): Int {
    if (shown <= 0 || text.isEmpty()) return 0
    if (shown >= text.length && final) return text.length
    var end = min(shown, text.length)
    val lineStart = text.lastIndexOf('\n', end - 1) + 1
    val nl = text.indexOf('\n', lineStart)
    val lineEnd = if (nl < 0) text.length else nl
    val line = text.substring(lineStart, lineEnd)
    if (line.trimStart().startsWith("|")) {
        return tableEnd(text, lineStart, final)
    }
    val span = if (end > lineStart) Md.spanAround(line, end - lineStart) else null
    if (span != null) {
        // a span received whole is shown whole
        end = lineStart + span
    } else if (end == text.length && text[end - 1] in CLOSING && !(end >= 2 && text[end - 2].isDigit()) && line.split("**").size % 2 == 1 &&
        line.count { it == '`' } % 2 == 0 && line.count { it == '[' } == line.count { it == ']' } && line.count { it == '(' } == line.count { it == ')' }
    ) {
        // a live text that stops at a sentence's end, no marker left open: its last word is whole ("Vou procurar."
        // before a tool call shows now, not once it is logged)
    } else if ((end == text.length || !text[end].isWhitespace()) && !text[end - 1].isWhitespace()) {
        // a word whole: back to the space before it, or to the span it follows ("**Nota**:"), never into it (a
        // word as long as a link shows as it comes)
        val floor = lineStart + Md.spanEndBefore(line, end - lineStart)
        var i = end
        while (i > floor && !text[i - 1].isWhitespace()) i--
        if (end - i < LONG_WORD) end = i
    }
    if (end > 0 && end < text.length && text[end - 1].isHighSurrogate()) end--
    return end
}

/** What ends a sentence: a live text that stops on one (not "3." of a number, nothing left open) stops at a word's end. */
private const val CLOSING = ".!?…"

/** A word this long, or longer, is revealed as it comes. */
private const val LONG_WORD = 24

/** A reveal inside the table whose line starts at [lineStart]: its complete rows, once there are two (head and rule). */
private fun tableEnd(text: String, lineStart: Int, final: Boolean): Int {
    var start = lineStart
    while (start > 0) {
        val prev = text.lastIndexOf('\n', start - 2) + 1
        if (!text.substring(prev, start - 1).trimStart().startsWith("|")) break
        start = prev
    }
    var end = start
    var rows = 0
    var at = start
    while (at < text.length) {
        val nl = text.indexOf('\n', at)
        if (nl < 0 && !final) break
        val stop = if (nl < 0) text.length else nl
        if (!text.substring(at, stop).trimStart().startsWith("|")) break
        rows++
        end = stop
        if (nl < 0) break
        at = nl + 1
    }
    return if (rows >= 2 || final) end else start
}

/**
 * The blocks of [text]'s first [end] characters ([revealEnd]): the blocks of the whole ([blocks], parsed off the
 * main thread) before the last cut passed, then the parse of the stretch after it, so a word parses a paragraph or so.
 */
internal fun revealed(text: String, blocks: List<MdBlock>, cuts: List<MdCut>, end: Int): List<MdBlock> {
    if (end >= text.length) return blocks.ifEmpty { Md.parse(text) }
    val cut = cuts.lastOrNull { it.at <= end && it.blocks <= blocks.size }
    if (cut == null) return Md.parse(text.substring(0, end))
    return blocks.subList(0, cut.blocks) + Md.parse(text.substring(cut.at, end))
}
