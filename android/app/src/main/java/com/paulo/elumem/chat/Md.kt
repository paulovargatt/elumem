package com.paulo.elumem.chat

/** Inline marks of the message markdown (Md.ts `Span`). Spans never nest. */
sealed interface MdInline {
    val text: String
    data class Text(override val text: String) : MdInline
    data class Code(override val text: String) : MdInline
    data class Bold(override val text: String) : MdInline
    data class Italic(override val text: String) : MdInline
    /** [url] is http(s)://… or a site path /… */
    data class Link(override val text: String, val url: String) : MdInline
    /** An agent's name, `[FireAnt]`: tapping it opens that agent's page. */
    data class Name(override val text: String) : MdInline
}

/** A diff line: kept (' '), dropped ('-') or added ('+'); [n] is its old line number if dropped, else its new one. */
data class DiffLine(val sign: Char, val n: Int, val text: String)

/** Blocks of the message markdown (Md.ts `Block`). */
sealed interface MdBlock {
    /** Lines kept as written (render with line breaks, not reflowed). */
    data class Para(val lines: List<List<MdInline>>) : MdBlock
    data class Heading(val level: Int, val inlines: List<MdInline>) : MdBlock
    data class Code(val label: String, val text: String) : MdBlock
    data object Rule : MdBlock
    data class Quote(val blocks: List<MdBlock>) : MdBlock
    data class Bullets(val numbered: Boolean, val items: List<List<MdInline>>) : MdBlock
    /** Rows of cells; the first row is the header. */
    data class Table(val rows: List<List<List<MdInline>>>) : MdBlock
    data class Diff(val file: String, val hunks: List<List<DiffLine>>) : MdBlock
    /** A tool result's lines from line [first], labelled ("lines 4-7 of 15", or "result"). */
    data class File(val label: String, val first: Int, val lines: List<String>) : MdBlock
}

/** Where a message's source can be cut ([Md.parse]): [at] is a line start in the source, [blocks] the blocks before it. */
data class MdCut(val at: Int, val blocks: Int)

/** A port of Md.ts: the little markdown a message uses. Pure functions. */
object Md {
    private val NAME = Regex("""\[(${Names.NAME})]""")
    private val SPAN = Regex(
        listOf(
            """`([^`\n]+)`""",
            """\[([^\]\n]+)]\((https?://[^\s)]+|/(?!/)[^\s)]*)\)""",
            NAME.pattern,
            """\*\*([^*\n]+)\*\*""",
            """(?<![*\w])\*([^*\s][^*\n]*?)\*(?![\w*])""",
            """(?<![^\s(])(https?://[^\s<)]+[^\s<).,;:!?])""",
        ).joinToString("|"),
    )
    private val LIST = Regex("""^\s*([-*+]|\d+[.)])\s+""")
    private val MORE = Regex("""^\s{2,}\S""")
    private val FENCE = Regex("""^\s*```""")
    private val HEAD = Regex("""^(#{1,6})\s+(.*)$""")
    private val RULE = Regex("""^\s*([-*_])(\s*\1){2,}\s*$""")
    private val QUOT = Regex("""^\s*>\s?""")
    private val ROW = Regex("""^\s*\|.*\|\s*$""")
    private val BAR = Regex("""^\s*\|?[\s:|-]*-[\s:|-]*\|?\s*$""")
    private val NEW = Regex("""^\+\+\+ (.*)$""")
    private val READ = Regex("""^\[(lines (\d+)-\d+ of \d+[^\]]*)]$""")
    private val HUNK = Regex("""^@@ -(\d+)(?:,(\d+))? \+(\d+)(?:,(\d+))? @@""")
    private val PARAS = Regex("""\n(?:[ \t]*\n)+""")
    private val EDGE_BAR = Regex("""^\||(?<!\\)\|$""")
    private val CELL = Regex("""(?<!\\)\|""")

    // ---- spans ----

    private fun spansBy(s: String, re: Regex, mark: (MatchResult) -> MdInline): List<MdInline> {
        val out = ArrayList<MdInline>()
        var at = 0
        for (m in re.findAll(s)) {
            val i = m.range.first
            if (i > at) out += MdInline.Text(s.substring(at, i))
            out += mark(m)
            at = m.range.last + 1
        }
        if (at < s.length) out += MdInline.Text(s.substring(at))
        return out
    }

    fun inlines(s: String): List<MdInline> = spansBy(s, SPAN, ::spanMark)

    /** The end (exclusive) of the inline span of [line] that a cut at [at] falls inside, or null: none there. */
    fun spanAround(line: String, at: Int): Int? {
        for (m in SPAN.findAll(line)) {
            if (m.range.first >= at) return null
            if (at <= m.range.last) return m.range.last + 1
        }
        return null
    }

    /** The end (exclusive) of the last inline span of [line] that ends at or before [at], or 0: none. */
    fun spanEndBefore(line: String, at: Int): Int {
        var end = 0
        for (m in SPAN.findAll(line)) {
            if (m.range.last + 1 > at) break
            end = m.range.last + 1
        }
        return end
    }

    private fun spanMark(m: MatchResult): MdInline {
        val g = m.groups
        g[1]?.let { return MdInline.Code(it.value) }
        g[2]?.let { return MdInline.Link(it.value, g[3]!!.value) }
        g[4]?.let { return MdInline.Name(it.value) }
        g[5]?.let { return MdInline.Bold(it.value) }
        g[6]?.let { return MdInline.Italic(it.value) }
        val url = g[7]!!.value
        return MdInline.Link(url, url)
    }

    /** A line's text with its marks dropped (summaries are plain text). */
    fun flat(s: String): String = inlines(s).joinToString("") { it.text }

    /** How user messages and reports read: paragraphs, lines and agent names only. */
    fun plain(s: String): List<MdBlock> =
        s.replace("\r", "").split(PARAS).filter { it.isNotBlank() }
            .map { p -> MdBlock.Para(p.split("\n").map { line -> spansBy(line, NAME) { MdInline.Name(it.groupValues[1]) } }) }

    // ---- tool output ----

    /** A tool's result: a read's lines as a File, each unified diff as a Diff, the text around them as "result" Files. */
    fun output(s: String): List<MdBlock> {
        val lines = s.replace("\r", "").split("\n")
        READ.find(lines.last())?.let { r ->
            return listOf(MdBlock.File(r.groupValues[1], r.groupValues[2].toInt(), lines.dropLast(1)))
        }
        val out = ArrayList<MdBlock>()
        var i = 0
        var at = 0
        while (i < lines.size) {
            val (diff, next) = diffParse(lines, i)
            if (diff != null) {
                out += outputLines(lines.subList(at, i))
                out += diff
                at = next
            }
            i = next
        }
        out += outputLines(lines.subList(at, lines.size))
        return out
    }

    private fun outputLines(lines: List<String>): List<MdBlock> {
        val from = lines.indexOfFirst { it.isNotBlank() }
        val upto = lines.indexOfLast { it.isNotBlank() }
        return if (from < 0) emptyList() else listOf(MdBlock.File("result", 1, lines.subList(from, upto + 1).toList()))
    }

    private fun diffParse(lines: List<String>, i: Int): Pair<MdBlock?, Int> {
        val file = NEW.find(lines.getOrNull(i + 1) ?: "")
        if (file == null || !lines[i].startsWith("--- ")) return null to i + 1
        val hunks = ArrayList<List<DiffLine>>()
        var j = i + 2
        while (true) {
            val h = HUNK.find(lines.getOrNull(j) ?: "") ?: break
            val (hunk, next) = hunkParse(lines, j + 1, h)
            if (hunk == null) return null to i + 1
            hunks += hunk
            j = next
        }
        return if (hunks.isEmpty()) null to i + 1 else MdBlock.Diff(file.groupValues[1], hunks) to j
    }

    private fun hunkParse(lines: List<String>, start: Int, h: MatchResult): Pair<List<DiffLine>?, Int> {
        var olds = h.groups[2]?.value?.toInt() ?: 1
        var news = h.groups[4]?.value?.toInt() ?: 1
        var o = h.groupValues[1].toInt()
        var n = h.groupValues[3].toInt()
        val out = ArrayList<DiffLine>()
        var j = start
        while (olds > 0 || news > 0) {
            val line = lines.getOrNull(j)
            val s = line?.firstOrNull()
            val x = line?.drop(1) ?: ""
            when {
                s == ' ' && olds > 0 && news > 0 -> { out += DiffLine(' ', n++, x); o++; olds--; news-- }
                s == '-' && olds > 0 -> { out += DiffLine('-', o++, x); olds-- }
                s == '+' && news > 0 -> { out += DiffLine('+', n++, x); news-- }
                s != '\\' -> return null to j
            }
            j++
        }
        return out to j
    }

    // ---- blocks ----

    /** The full markdown subset of assistant messages, thoughts and notes. */
    fun parse(src: String): List<MdBlock> = parse(src, null)

    /**
     * [parse], noting in [cuts] where [src] can be cut in two that parse apart exactly as it parses whole: each block
     * that starts after a blank line (never inside a fence, which the parse skips whole). Any prefix of [src] that
     * reaches a cut parses as the blocks before the cut plus the parse of what follows it, so a reply revealed a
     * little at a time parses only its last stretch. No cuts for a source with "\r" (its offsets would not match).
     */
    fun parse(src: String, cuts: MutableList<MdCut>?): List<MdBlock> {
        val clean = src.replace("\r", "")
        val lines = clean.split("\n")
        val track = cuts != null && clean.length == src.length
        val out = ArrayList<MdBlock>()
        var i = 0
        var at = 0 // where line i starts in src
        while (i < lines.size) {
            if (track && i > 0 && lines[i - 1].isBlank() && lines[i].isNotBlank()) cuts!!.add(MdCut(at, out.size))
            val (block, next) = blockParse(lines, i)
            if (block != null) out += block
            while (i < next && i < lines.size) at += lines[i++].length + 1
            i = next
        }
        return out
    }

    /** The cuts of [src] (see [parse]). */
    fun cuts(src: String): List<MdCut> = ArrayList<MdCut>().also { parse(src, it) }

    private fun blockParse(lines: List<String>, i: Int): Pair<MdBlock?, Int> {
        val line = lines[i]
        val head = HEAD.find(line)
        val numbered = listNumbered(line)
        fun runs(test: (String, Int) -> Boolean) = linesRun(lines, i, test)
        if (line.isBlank()) return null to i + 1
        if (FENCE.containsMatchIn(line)) {
            val end = runs { l, _ -> !FENCE.containsMatchIn(l) }
            val label = line.trim().drop(3).trim()
            val text = lines.subList(i + 1, minOf(end, lines.size)).joinToString("\n")
            return MdBlock.Code(label, text) to end + 1
        }
        if (head != null) return MdBlock.Heading(head.groupValues[1].length, inlines(head.groupValues[2])) to i + 1
        if (RULE.matches(line)) return MdBlock.Rule to i + 1
        if (QUOT.containsMatchIn(line)) {
            val end = runs { l, _ -> QUOT.containsMatchIn(l) }
            val body = lines.subList(i, end).map { it.replaceFirst(QUOT, "") }
            return MdBlock.Quote(parse(body.joinToString("\n"))) to end
        }
        if (numbered != null) {
            val item = { l: String -> listNumbered(l) == numbered }
            val end = runs { l, _ -> item(l) || MORE.containsMatchIn(l) }
            val items = ArrayList<String>()
            for (l in lines.subList(i, end)) {
                if (item(l)) items += l.replaceFirst(LIST, "") else items[items.size - 1] = items.last() + " " + l.trim()
            }
            return MdBlock.Bullets(numbered, items.map(::inlines)) to end
        }
        if (ROW.matches(line) && BAR.matches(lines.getOrNull(i + 1) ?: "")) {
            val end = linesRun(lines, i + 1) { l, _ -> ROW.matches(l) }
            val rows = listOf(line) + lines.subList(minOf(i + 2, end), end)
            return MdBlock.Table(rows.map(::rowCells)) to end
        }
        val end = runs { l, j -> l.isNotBlank() && !blockStarts(lines, j) }
        return MdBlock.Para(lines.subList(i, end).map(::inlines)) to end
    }

    private fun linesRun(lines: List<String>, i: Int, test: (String, Int) -> Boolean): Int {
        var j = i + 1
        while (j < lines.size && test(lines[j], j)) j++
        return j
    }

    private fun blockStarts(lines: List<String>, j: Int): Boolean {
        val l = lines[j]
        return FENCE.containsMatchIn(l) || HEAD.matches(l) || RULE.matches(l) || QUOT.containsMatchIn(l) ||
            LIST.containsMatchIn(l) || (ROW.matches(l) && BAR.matches(lines.getOrNull(j + 1) ?: ""))
    }

    private fun listNumbered(l: String): Boolean? = LIST.find(l)?.let { m -> m.groupValues[1].any(Char::isDigit) }

    private fun rowCells(line: String): List<List<MdInline>> =
        line.trim().replace(EDGE_BAR, "").split(CELL).map { inlines(it.trim().replace("\\|", "|")) }
}

/** Agent names (Names.ts): a capitalised adjective and noun, joined, or hyphenated in older ones. */
object Names {
    private val ADJS = """
        red blue green yellow orange purple pink brown black white gray silver golden
        amber azure bronze copper jade lemon lime mint navy peach plum ruby violet
        cherry honey big small tiny huge giant little tall short long round flat thick
        thin deep soft hard smooth rough fuzzy fluffy shiny crunchy crispy leafy spiky
        hot cold warm cool icy frosty snowy rainy sunny cloudy windy stormy foggy
        misty sweet sour salty spicy juicy minty nutty creamy smoky tasty fresh bright
        dark quiet loud happy jolly merry calm brave bold clever wise kind gentle
        lucky proud quick swift fast slow eager busy sleepy silly funny shy neat noble
        grand royal mighty strong steady nimble lively cozy old new young ancient
        wooden stone paper iron magic cosmic lunar solar polar wild
    """.trim().split(Regex("\\s+"))

    private val NOUNS = """
        ant bat bear bee beetle bird bison camel cat cheetah chicken clam cobra cougar
        cow crab crane crow deer dog dolphin donkey dove dragon duck eagle eel elk
        falcon finch fish flamingo fox frog gazelle gecko giraffe goat goose gorilla
        hamster hare hawk hedgehog heron hippo horse hyena iguana jaguar jay kangaroo
        kitten koala lamb lemur leopard lion lizard llama lobster moose moth mouse
        mule octopus orca otter owl ox oyster panda parrot pelican penguin pig pigeon
        pony puffin puma rabbit raccoon raven rhino robin salmon seal shark sheep
        shrimp skunk sloth snail snake sparrow spider squid squirrel swan tiger toad
        toucan trout tuna turkey turtle walrus wasp whale wolf wombat yak zebra apple
        banana bagel cookie mango melon muffin noodle pancake pepper potato pretzel
        radish taco waffle
    """.trim().split(Regex("\\s+"))

    private fun word(w: String) = w.replaceFirstChar { it.uppercaseChar() }

    /** Regex source matching any agent name, old or new. */
    val NAME: String = "(?:" + ADJS.joinToString("|", transform = ::word) + ")-?(?:" + NOUNS.joinToString("|", transform = ::word) + ")"

    private val WHOLE = Regex("^$NAME$")

    fun isName(s: String): Boolean = WHOLE.matches(s)
}
