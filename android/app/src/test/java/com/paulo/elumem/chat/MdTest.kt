package com.paulo.elumem.chat

import com.paulo.elumem.chat.MdBlock.Bullets
import com.paulo.elumem.chat.MdInline.Bold
import com.paulo.elumem.chat.MdInline.Code
import com.paulo.elumem.chat.MdInline.Italic
import com.paulo.elumem.chat.MdInline.Link
import com.paulo.elumem.chat.MdInline.Name
import com.paulo.elumem.chat.MdInline.Text
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MdTest {
    private fun kinds(src: String) = Md.parse(src).map {
        when (it) {
            is Bullets -> "List:" + (if (it.numbered) "1." else "-") + it.items.size
            else -> it::class.simpleName
        }
    }

    // Md.test.ts
    @Test fun aListHoldsItemsOfOneKind() {
        assertEquals(listOf("List:-2", "List:1.2", "List:-1"), kinds("- a\n  more\n- b\n1. c\n2. d\n- e"))
        val first = Md.parse("- a\n  more\n- b").first() as Bullets
        assertEquals(listOf(Text("a more")), first.items[0])
    }

    // Md.test.ts
    @Test fun aRuleRightUnderAParagraphIsARule() {
        assertEquals(listOf("Para", "Rule", "Para"), kinds("para\n---\nnext"))
        assertEquals(listOf("Para", "Table"), kinds("a\n|x|y|\n|-|-|\n|1|2|"))
        assertEquals(listOf("Para"), kinds("a\n| not a table |\nb"))
    }

    @Test fun spansFirstMarkWinsAndNoNesting() {
        assertEquals(
            listOf(Text("a "), Code("x *y*"), Text(" "), Bold("b"), Text(" "), Italic("i"), Text(" "), Link("site", "https://e.com/a"), Text(" fim")),
            Md.inlines("a `x *y*` **b** *i* [site](https://e.com/a) fim"),
        )
        // a link label is literal, a bare url drops its closing punctuation, words with stars are not italics
        assertEquals(listOf(Link("**b**", "/p")), Md.inlines("[**b**](/p)"))
        assertEquals(listOf(Text("ver "), Link("https://e.com/x", "https://e.com/x"), Text(".")), Md.inlines("ver https://e.com/x."))
        assertEquals(listOf(Text("2*3*4")), Md.inlines("2*3*4"))
        assertEquals(listOf(Text("(com "), Link("http://a.b", "http://a.b"), Text(")")), Md.inlines("(com http://a.b)"))
    }

    @Test fun agentNamesOnlyFromTheNameLists() {
        assertEquals(listOf(Text("pergunte a "), Name("BraveOtter"), Text(" e "), Name("Cosmic-Waffle")), Md.inlines("pergunte a [BraveOtter] e [Cosmic-Waffle]"))
        // the grammar is Names.ts's word lists: "Fire" is no adjective there (the protocol doc's FireAnt is only an example)
        assertEquals(listOf(Text("[FireAnt]")), Md.inlines("[FireAnt]"))
        assertEquals(listOf(Text("[Fulano]")), Md.inlines("[Fulano]"))
        assertTrue(Names.isName("CosmicWaffle"))
        assertFalse(Names.isName("cosmicwaffle"))
    }

    @Test fun headingsQuotesFencesAndTables() {
        val b = Md.parse("# Título **forte**\n> citação\n> segunda\n\n```kotlin\nval x = 1\n```\n| a | b \\| c |\n|:-|--|\n| 1 | 2 |")
        assertEquals(MdBlock.Heading(1, listOf(Text("Título "), Bold("forte"))), b[0])
        assertEquals(MdBlock.Quote(listOf(MdBlock.Para(listOf(listOf(Text("citação")), listOf(Text("segunda")))))), b[1])
        assertEquals(MdBlock.Code("kotlin", "val x = 1"), b[2])
        assertEquals(
            MdBlock.Table(listOf(listOf(listOf(Text("a")), listOf(Text("b | c"))), listOf(listOf(Text("1")), listOf(Text("2"))))),
            b[3],
        )
    }

    @Test fun anUnclosedFenceRunsToTheEndWhileStreaming() {
        assertEquals(listOf(MdBlock.Para(listOf(listOf(Text("veja:")))), MdBlock.Code("", "linha 1\nlinha 2")), Md.parse("veja:\n```\nlinha 1\nlinha 2"))
    }

    /** A reply revealed a little at a time parses only what follows the last cut: every prefix must read the same. */
    @Test fun anyPrefixParsesAsTheBlocksBeforeItsCutPlusTheRest() {
        val src = "# Título\n\nUm parágrafo com **negrito**\ne segunda linha.\n\n- item um\n  continua\n- item dois\n\n" +
            "```kotlin\nval a = 1\n\nval b = 2\n```\n\n> citação\n> segue\n\n| a | b |\n|---|---|\n| 1 | 2 |\n\n---\n\n" +
            "1. primeiro\n2. segundo\n\n\nFim *mesmo*."
        val cuts = ArrayList<MdCut>()
        val whole = Md.parse(src, cuts)
        assertEquals(whole, Md.parse(src))
        assertEquals(cuts, Md.cuts(src))
        // one after every blank line between blocks, none inside the fence (its blank line is not a block's edge)
        assertEquals(listOf(1, 2, 3, 4, 5, 6, 7, 8), cuts.map { it.blocks })
        assertTrue(cuts.none { src.substring(0, it.at).count { c -> c == '`' } == 3 })
        for (p in 0..src.length) {
            val cut = cuts.lastOrNull { it.at <= p }
            val expected = Md.parse(src.substring(0, p))
            val pieced = if (cut == null) expected else whole.subList(0, cut.blocks) + Md.parse(src.substring(cut.at, p))
            assertEquals("prefix $p", expected, pieced)
        }
        assertTrue(Md.cuts("um\r\n\r\ndois").isEmpty())
    }

    @Test fun paragraphsKeepTheirLines() {
        assertEquals(listOf(MdBlock.Para(listOf(listOf(Text("um")), listOf(Text("dois")))), MdBlock.Para(listOf(listOf(Text("três"))))), Md.parse("um\r\ndois\n\n\ntrês"))
    }

    @Test fun plainReadsOnlyNamesAndParagraphs() {
        assertEquals(
            listOf(MdBlock.Para(listOf(listOf(Text("**não** é "), Name("BraveOtter")), listOf(Text("linha")))), MdBlock.Para(listOf(listOf(Text("outro"))))),
            Md.plain("**não** é [BraveOtter]\nlinha\n \t\noutro"),
        )
    }

    @Test fun flatDropsMarks() {
        assertEquals("Paulo set up Elumem with backups and site", Md.flat("Paulo set up **Elumem** with `backups` and [site](https://x.y)"))
    }

    @Test fun outputReadsFilesDiffsAndResults() {
        assertEquals(listOf(MdBlock.File("lines 4-5 of 15", 4, listOf("a", "b"))), Md.output("a\nb\n[lines 4-5 of 15]"))
        val diff = "ok\n--- a/x.kt\n+++ b/x.kt\n@@ -1,2 +1,2 @@\n keep\n-old\n\\ No newline at end of file\n+new\n\ndone"
        assertEquals(
            listOf(
                MdBlock.File("result", 1, listOf("ok")),
                MdBlock.Diff("b/x.kt", listOf(listOf(DiffLine(' ', 1, "keep"), DiffLine('-', 2, "old"), DiffLine('+', 2, "new")))),
                MdBlock.File("result", 1, listOf("done")),
            ),
            Md.output(diff),
        )
        assertEquals(emptyList<MdBlock>(), Md.output("\n  \n"))
        // a hunk shorter than its header is no diff
        assertEquals(listOf("File"), Md.output("--- a\n+++ b\n@@ -1,3 +1,3 @@\n x").map { it::class.simpleName })
    }
}
