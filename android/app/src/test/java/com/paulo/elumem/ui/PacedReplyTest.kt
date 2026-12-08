package com.paulo.elumem.ui

import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.font.FontFamily
import com.paulo.elumem.chat.ChatItem
import com.paulo.elumem.chat.ChatUi
import com.paulo.elumem.chat.Conn
import com.paulo.elumem.chat.Md
import com.paulo.elumem.chat.MdCut
import com.paulo.elumem.ui.screens.ChatRow
import com.paulo.elumem.ui.screens.ConversationActions
import com.paulo.elumem.ui.screens.ConversationScreen
import com.paulo.elumem.ui.screens.LocalPaces
import com.paulo.elumem.ui.screens.Paces
import com.paulo.elumem.ui.screens.RowActions
import com.paulo.elumem.ui.screens.revealEnd
import com.paulo.elumem.ui.theme.ElumemTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A streamed answer walks in at a reading pace: on screen, through the live row and the logged message that
 * replaces it. The frame clock is driven by hand.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w412dp-h915dp-xhdpi")
class PacedReplyTest {
    @get:Rule val rule = createComposeRule()

    /** 600 characters, one paragraph. */
    private val answer = "Oi. " + "Pelo simulador dos Correios o PAC fica em torno de cem reais por caixa ".repeat(9).take(595).trimEnd() + "."

    private fun live(text: String): ChatItem.Streaming {
        val cuts = ArrayList<MdCut>()
        return ChatItem.Streaming(0, text, "unii", Md.parse(text, cuts), "live:0", cuts)
    }

    private fun logged(text: String) = ChatItem.Assistant(7, Md.parse(text), null, text, key = "m:7")

    private var item by mutableStateOf<ChatItem>(live("Oi."))
    private var there by mutableStateOf(true)
    private val paces = Paces()

    private fun show(reduced: Boolean = false) {
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ElumemTheme(fonts = FontFamily.Default, reducedMotion = reduced) {
                CompositionLocalProvider(LocalPaces provides paces) {
                    // as the conversation screen does, before its rows
                    paces.rows(if (there) listOf(item) else emptyList())
                    Column { if (there) ChatRow(item, object : RowActions {}) }
                }
            }
        }
        frames(1)
    }

    private fun frames(n: Int) = rule.mainClock.advanceTimeBy(16L * n)

    /** A new state of the row, taken in (no frame passes). */
    private fun set(i: ChatItem) {
        item = i
        rule.waitForIdle()
    }

    /** The text on screen, without the caret. */
    private fun shown(): String = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
        .fetchSemanticsNodes()
        .joinToString("\n") { n -> n.config[SemanticsProperties.Text].joinToString("") { it.text } }
        .replace("▍", "").trim()

    @Test fun aLiveAnswerWalksInAndIsWholeWithinASecond() {
        show()
        // a live text that stops at a sentence's end shows its last word
        assertEquals("Oi.", shown())
        set(live(answer))
        frames(1)
        val first = shown().length
        assertTrue("$first", first < 60)
        frames(18)
        val later = shown().length
        assertTrue("$first → $later", later in (first + 60)..450)
        assertTrue(answer.startsWith(shown()))
        frames(50)
        assertEquals(answer, shown())
        // logged: all there is, its last word too
        set(logged(answer))
        frames(2)
        assertEquals(answer, shown())
    }

    @Test fun textThereWhenTheRowFirstShowsIsNotReplayed() {
        item = live(answer)
        show()
        assertEquals(answer, shown())
    }

    @Test fun theLoggedMessageGoesOnFromWhereTheLiveRowWas() {
        show()
        set(live(answer))
        frames(20)
        val before = shown().length
        assertTrue("$before", before in 60..500)
        set(logged(answer))
        frames(1)
        val after = shown().length
        assertTrue("$before → $after", after in before..before + 40)
        frames(60)
        assertEquals(answer, shown())
        assertFalse(paces.pacing)
        // composed again later (scrolled away and back): whole at once, nothing replayed
        there = false
        rule.waitForIdle()
        frames(1)
        there = true
        rule.waitForIdle()
        frames(1)
        assertEquals(answer, shown())
    }

    @Test fun aLoggedMessageWithNoLiveRowShowsWhole() {
        item = logged(answer)
        show()
        assertEquals(answer, shown())
    }

    @Test fun reducedMotionShowsEverythingAsItComes() {
        show(reduced = true)
        set(live(answer))
        frames(1)
        assertEquals(answer, shown())
    }

    @Test fun markdownIsRevealedBlockByBlock() {
        val text = "Primeiro parágrafo, curto.\n\n**Negrito** no meio do segundo, que é longo o bastante para levar um tempo.\n\n" +
            "- um item\n- outro item\n\n```\nlinha de código\n\nmais código\n```\n\nE o fim."
        show()
        set(live(text))
        frames(3)
        assertFalse(shown().contains("E o fim."))
        // frame by frame: never a marker raw, never half a word
        val words = text.replace("**", "").split(Regex("\\s+")).toSet()
        repeat(70) {
            frames(1)
            val now = shown()
            assertFalse(now, now.contains("**"))
            val last = now.split(Regex("\\s+")).last()
            assertTrue("$last in $now", now.isEmpty() || last in words || last == "```")
        }
        // whole: it stops at a sentence's end; logged, still whole, and drawn as the whole message is
        assertTrue(shown().endsWith("E o fim."))
        set(logged(text))
        frames(2)
        val paced = shown()
        assertTrue(paced.contains("E o fim."))
        assertFalse(paced.contains("**"))
        assertFalse(paced.contains("```"))
    }

    /** On the screen: the list swaps the live row for the logged one, and the status says it answers until all is shown. */
    @Test fun theConversationAnswersUntilTheReplyIsAllOnScreen() {
        val asked = ChatItem.User(5, "Quanto custa?", emptyList(), null, key = "m:5")
        var ui by mutableStateOf(ChatUi(connection = Conn.Online, loading = false, busy = true, items = listOf(asked, live("Oi."))))
        rule.mainClock.autoAdvance = false
        rule.setContent {
            ElumemTheme(fonts = FontFamily.Default, reducedMotion = false) { ConversationScreen(ui, object : ConversationActions {}) }
        }
        frames(1)
        fun whole() = rule.onAllNodesWithText(answer).fetchSemanticsNodes().isNotEmpty()
        fun answering() = rule.onAllNodesWithText("Respondendo…").fetchSemanticsNodes().isNotEmpty()
        ui = ui.copy(items = listOf(asked, live(answer)))
        rule.waitForIdle()
        frames(20)
        assertFalse(whole())
        // the step ends: logged, the turn over, and the rest still on its way
        ui = ui.copy(busy = false, items = listOf(asked, logged(answer)))
        rule.waitForIdle()
        frames(20)
        assertFalse(whole())
        assertTrue(answering())
        frames(60)
        assertTrue(whole())
        assertFalse(answering())
        assertTrue(rule.onAllNodesWithText("Lembra de tudo").fetchSemanticsNodes().isNotEmpty())
    }

    @Test fun theRevealEndsAtAWordAndNeverInsideASpanOrATable() {
        val t = "Pelo **simulador dos Correios** o PAC fica em torno de cem reais."
        assertEquals(0, revealEnd(t, 3, final = false)) // not half of "Pelo"
        assertEquals(t.indexOf(" o PAC"), revealEnd(t, 12, final = false)) // inside the bold: the bold whole
        assertEquals(t.indexOf("PAC"), revealEnd(t, t.indexOf("PAC") + 1, final = false))
        // a live text's end may be half a word: its last word waits, unless a sentence ends there
        assertEquals(t.indexOf("reais"), revealEnd(t.dropLast(2), t.length - 2, final = false))
        assertEquals(t.length, revealEnd(t, t.length, final = false))
        assertEquals(t.indexOf("PAC"), revealEnd(t.substring(0, t.indexOf("PAC") + 3), t.indexOf("PAC") + 3, final = false))
        // ...and no marker is left open on its line
        assertEquals(5, revealEnd("Veja **isto.", 12, final = false))
        assertEquals(t.length, revealEnd(t, t.length, final = true))
        assertEquals(0, revealEnd(t, 0, final = false))
        // a span not received whole yet is left to the word rule: never its marker alone
        assertEquals(5, revealEnd("Pelo **simul", 8, final = false))
        // a table: nothing of it until its head and rule are in, then its whole rows
        val table = "Preços:\n\n| Serviço | Preço |\n|---|---|\n| PAC | R$ 100 |\n| SEDEX | R$ 1"
        val head = table.indexOf("| Serviço")
        assertEquals(head, revealEnd(table.substring(0, table.indexOf("|---") + 2), head + 3, final = false))
        assertEquals(table.indexOf("\n| SEDEX"), revealEnd(table, head + 3, final = false))
        assertEquals(table.length, revealEnd(table, head + 3, final = true))
        // never half a surrogate pair
        val emoji = "Olá 😀 tudo"
        assertTrue(revealEnd(emoji, 5, final = false) <= 4)
    }

    @Test fun theRevealNeverGoesBackPastASpanFollowedByPunctuation() {
        val texts = listOf(
            "**Nota**: texto aqui",
            "Veja **isto aqui**, ok",
            "Leia `a b`. Fim",
            "o [site](https://x.com/a), e mais",
            "Use *isto*; depois `x`.",
        )
        for (t in texts) for (final in listOf(true, false)) {
            var prev = 0
            for (shown in 0..t.length) {
                val end = revealEnd(t, shown, final)
                assertTrue("$t at $shown (final $final): $end after $prev", end >= prev)
                prev = end
            }
        }
        assertEquals(8, revealEnd("**Nota**: texto aqui", 8, final = true))
        assertEquals(18, revealEnd("Veja **isto aqui**, ok", 18, final = true))
        assertEquals(10, revealEnd("Leia `a b`. Fim", 10, final = true))
        assertEquals(25, revealEnd("o [site](https://x.com/a), e mais", 25, final = true))
    }

    @Test fun aLiveTextCaughtUpMidWordShowsNoMoreThanItsLongerSelfWill() {
        // the reveal caught up while the word is still coming: it waits, and does not blink out when the rest comes
        assertEquals("Olá! Tudo ", "Olá! Tudo b".substring(0, revealEnd("Olá! Tudo b", 11, final = false)))
        assertEquals(revealEnd("Olá! Tudo bem? Hoje", 11, final = false), revealEnd("Olá! Tudo b", 11, final = false))
        // an unclosed span at the end: never its markers raw
        assertEquals("Veja ", "Veja **isto".substring(0, revealEnd("Veja **isto", 11, final = false)))
        // a span closed at the end is whole, and stays
        assertEquals(13, revealEnd("Veja **isto**", 13, final = false))
        // a live text ending in a space is all shown
        assertEquals(10, revealEnd("Olá! Tudo ", 10, final = false))
    }

    @Test fun aLiveTextThatStartedWithBlankLinesIsClaimedAndKeepsItsPlace() {
        val p = Paces { 0L }
        val pace = com.paulo.elumem.ui.screens.Pace(6)
        p.live("live:0", "\n\nOi, tudo", pace)
        pace.target = 10
        p.rows(emptyList())
        val got = p.claim("Oi, tudo bem?")
        assertNotNull(got)
        assertEquals(4, got!!.shown)
        assertEquals(13, got.target)
    }

    @Test fun aHandOverIsClaimedOnceByTheMessageThatStartsWithIt() {
        var now = 0L
        val p = Paces { now }
        val pace = com.paulo.elumem.ui.screens.Pace(3)
        p.live("live:0", "Oi, tudo", pace)
        pace.target = 8
        // not while it still streams: an older message that starts alike, scrolled into view, leaves it alone
        p.rows(listOf(live("Oi, tudo")))
        assertNull(p.claim("Oi, tudo bem? Faz tempo."))
        // gone from the rows: logged; another message does not take it
        p.rows(emptyList())
        p.left("live:0", pace)
        assertNull(p.claim("Outra coisa"))
        now += 1000
        val got = p.claim("Oi, tudo bem?")
        assertNotNull(got)
        assertEquals(13, got!!.target)
        // once
        assertNull(p.claim("Oi, tudo bem?"))
        // and not after its live row left long ago
        p.live("live:1", "Mais", pace)
        p.rows(emptyList())
        now += 10_000
        assertNull(p.claim("Mais coisa"))
        // nor once its row left while still streaming (scrolled away): it shows whole when seen again
        val other = com.paulo.elumem.ui.screens.Pace(1)
        p.live("live:0", "Lá", other)
        p.left("live:0", other)
        p.rows(emptyList())
        assertNull(p.claim("Lá vai"))
    }
}
