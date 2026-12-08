package com.paulo.elumem.chat

import com.paulo.elumem.data.PendingItem
import com.paulo.elumem.data.VoiceNote
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Turns a [ChatView] into rows (port of View.ts `view_body` / `part_rows` / `view_tail`, laid out for a phone:
 * opened blocks are flattened with a depth, a tool call and its result make one row, day separators are added).
 * Keeps per-message caches (messages never change once logged). Not thread-safe: call where the view lives.
 */
class ChatItems(private val texts: ChatTexts, private val zone: () -> ZoneId = { ZoneId.systemDefault() }) {
    private val tr = Translate(texts)
    private val dates = HashMap<String, Long?>()
    private val blocks = HashMap<Int, Pair<String, List<MdBlock>>>()

    data class Built(val items: List<ChatItem>, val wait: String?, val agentPage: AgentPageUi?)

    fun build(v: ChatView, pending: List<PendingItem>, today: LocalDate = LocalDate.now(zone())): Built {
        val page = v.page
        if (page != null) {
            val working = page.name in v.state.agents
            val caption = texts.s(if (working) com.paulo.elumem.R.string.chat_agent_at_work else com.paulo.elumem.R.string.chat_agent_done, page.name)
            val rows = ArrayList<ChatItem>()
            page.log.orEmpty().forEachIndexed { k, e -> rows += message(null, e, 0, "a:${page.name}:$k") }
            rows += liveItems(page.live, "a:${page.name}:live:")
            val ui = AgentPageUi(page.name, caption, working, page.log == null, pair(rows))
            return Built(emptyList(), null, ui)
        }
        val rows = ArrayList<ChatItem>()
        val fold = v.fold
        if (fold != null) fold.forEach { rows += partItems(v, it.id, it.n, Int.MAX_VALUE, talk = false, depth = 0) }
        else v.parts.forEach { rows += partItems(v, it.id, it.n, v.turn, talk = true, depth = 0) }
        val items = days(pair(rows), today)
        val live = if (fold == null) liveItems(v.live, "live:").filterNot { logged(v, it) } else emptyList()
        val shown = unechoed(v, pending)
        val tail = live + shown.map { ChatItem.Pending(it) }
        val wait = when {
            live.isNotEmpty() || v.state.wait.isEmpty() -> null
            v.state.wait == Wire.SUMMARIES -> texts.waitSummaries
            else -> texts.waitModel
        }
        return Built(unique(items + tail), wait, null)
    }

    /** port of part_rows: t = the turn; talk = whether user/assistant single messages open by themselves. */
    private fun partItems(v: ChatView, id: Int, n: Int, t: Int, talk: Boolean, depth: Int): List<ChatItem> {
        val key = Part(id, n).key
        val entry = v.whole[id]
        if (n == 1 && id >= t && entry != null) {
            val minds = v.minds[id].orEmpty().mapIndexed { k, x -> thought(x, depth, "mind:$id:$k") }
            return message(id, entry, depth) + minds
        }
        val byDefault = talk && n == 1 && entry?.kind in TALK
        val explicit = v.open[key]
        val node = v.nodes[key]
        if (!(explicit ?: byDefault) || (n == 1 && entry == null)) {
            return listOf(summary(id, n, node, entry, open = false, depth))
        }
        if (n > 1) {
            val half = n / 2
            return listOf(summary(id, n, node, entry, open = true, depth)) +
                partItems(v, id, half, t, talk, depth + 1) + partItems(v, id + half, half, t, talk, depth + 1)
        }
        // a single message before the turn: opened by default (no bar) or by hand (a bar to shut it again)
        return if (explicit == true) listOf(summary(id, 1, node, entry, open = true, depth)) + message(id, entry!!, depth + 1)
        else message(id, entry!!, depth)
    }

    private fun summary(id: Int, n: Int, node: Node?, entry: Entry?, open: Boolean, depth: Int): ChatItem.Summary {
        val date = date(node?.to) ?: if (n == 1) date(entry?.date) else null
        return ChatItem.Summary(id, n, node?.text?.let { tr.summaryLine(n, it) }, date, open, depth)
    }

    /** One logged message as its row ([id] null on agent pages, [key] then given). */
    fun message(id: Int?, e: Entry, depth: Int, key: String = "m:$id"): List<ChatItem> {
        val date = date(e.date)
        return when (e.kind) {
            "user" -> {
                val text = tr.user(e.text)
                val voice = VoiceNote.parse(text)
                when {
                    voice != null -> listOf(ChatItem.Voice(id, voice.first, voice.second, date, depth, key))
                    text.isEmpty() && e.images.isEmpty() -> emptyList()
                    else -> listOf(ChatItem.User(id, text, e.images, date, depth, key))
                }
            }
            "unii" -> {
                val text = tr.reply(e.text)
                val b = parsed(id, text)
                if (b.isEmpty() && e.images.isEmpty()) emptyList() else listOf(ChatItem.Assistant(id, b, date, text, depth, key))
            }
            "mind" -> listOf(thought(e.text, depth, key))
            "tool" -> {
                val call = Calls.parse(e.text)
                listOf(ChatItem.Tool(id, tr.tool(call), null, call = call, date = date, depth = depth, key = key))
            }
            "echo" -> listOf(echo(id, e.text, date, depth, key))
            "work" -> {
                val r = Calls.report(e.text)
                listOf(ChatItem.AgentReport(id, r?.name ?: texts.s(com.paulo.elumem.R.string.chat_agent_unnamed), r?.text ?: e.text, date, depth, key))
            }
            else -> if (e.text.isBlank()) emptyList() else listOf(ChatItem.Note(id, tr.note(e.text), date, depth, key))
        }
    }

    private fun echo(id: Int?, text: String, date: Long?, depth: Int, key: String) =
        ChatItem.Tool(id, texts.s(com.paulo.elumem.R.string.chat_tool_result), text, Md.output(text), null, text.startsWith("error: "), false, date, depth, key)

    private fun thought(text: String, depth: Int, key: String): ChatItem.Thought {
        val x = tr.thought(text)
        return ChatItem.Thought(x, Md.parse(x), depth, key)
    }

    private fun liveItems(live: List<Live>, prefix: String): List<ChatItem> = live.mapIndexedNotNull { k, l ->
        when (l.kind) {
            "tool" -> ChatItem.Streaming(k, tr.tool(Calls.parse(l.text)), "tool", key = "$prefix$k")
            "mind" -> tr.thought(l.text).let { ChatItem.Streaming(k, it, "mind", Md.parse(it), "$prefix$k") }
            "unii" -> if (l.text.isEmpty()) null else {
                val cuts = ArrayList<MdCut>()
                ChatItem.Streaming(k, l.text, "unii", Md.parse(l.text, cuts), "$prefix$k", cuts)
            }
            else -> if (l.text.isEmpty()) null else ChatItem.Streaming(k, l.text, l.kind, Md.parse(l.text), "$prefix$k")
        }
    }

    /**
     * A live answer already logged: the step's end logs the reply and clears the live text in two messages, and
     * the reply may come first. Shown once, as the logged reply (which takes the live row's pace over: Paces).
     * The same text, not a start of it: every delta comes before the reply's entry, and a new answer that only
     * starts like the last reply (the user wrote while it was said) is its own.
     */
    private fun logged(v: ChatView, s: ChatItem): Boolean {
        if (s !is ChatItem.Streaming || s.kind != "unii") return false
        val last = v.whole[v.count - 1] ?: return false
        val said = s.text.trim()
        return last.kind == "unii" && said.isNotEmpty() && last.text.trim() == said
    }

    /** A call followed by its result (always adjacent in the log) makes one row. */
    private fun pair(rows: List<ChatItem>): List<ChatItem> {
        val out = ArrayList<ChatItem>(rows.size)
        var i = 0
        while (i < rows.size) {
            val a = rows[i]
            val b = rows.getOrNull(i + 1)
            if (a is ChatItem.Tool && a.call != null && b is ChatItem.Tool && b.call == null && b.depth == a.depth &&
                (a.id == null || b.id == a.id + 1)
            ) {
                out += a.copy(detail = b.detail, output = b.output, failed = b.failed)
                i += 2
            } else {
                out += a
                i++
            }
        }
        return out
    }

    /** A day separator before the first top-level message of each day. */
    private fun days(rows: List<ChatItem>, today: LocalDate): List<ChatItem> {
        val out = ArrayList<ChatItem>(rows.size + 8)
        var last: LocalDate? = null
        for (r in rows) {
            val d = if (r.depth == 0) messageDate(r) else null
            if (d != null) {
                val day = Instant.ofEpochMilli(d).atZone(zone()).toLocalDate()
                if (day != last) out += ChatItem.Day(dayLabel(day, today), day)
                last = day
            }
            out += r
        }
        return out
    }

    private fun messageDate(r: ChatItem): Long? = when (r) {
        is ChatItem.User -> r.date
        is ChatItem.Voice -> r.date
        is ChatItem.Assistant -> r.date
        is ChatItem.Tool -> r.date
        is ChatItem.AgentReport -> r.date
        is ChatItem.Note -> r.date
        else -> null
    }

    /** "Hoje", "Ontem", "qua, 3 dez", "qua, 3 dez 2025". */
    fun dayLabel(day: LocalDate, today: LocalDate): String = when (day) {
        today -> texts.today
        today.minusDays(1) -> texts.yesterday
        else -> buildString {
            append(texts.weekdays[day.dayOfWeek.value % 7]).append(", ")
            append(day.dayOfMonth).append(' ').append(texts.monthsShort[day.monthValue - 1])
            if (day.year != today.year) append(' ').append(day.year)
        }
    }

    /**
     * Pending items minus those the server already logged (their `user` entry arrived before the POST's answer
     * removed them from the outbox): each recent user entry hides at most one pending item with the same text.
     */
    private fun unechoed(v: ChatView, pending: List<PendingItem>): List<PendingItem> {
        if (pending.isEmpty()) return pending
        val from = (v.count - ECHO_WINDOW).coerceAtLeast(0)
        val recent = (from until v.count).mapNotNull { id -> v.whole[id]?.takeIf { it.kind == "user" } }.toMutableList()
        return pending.filter { p ->
            if (p.error != null) return@filter true
            val hit = recent.indexOfFirst { e ->
                val d = date(e.date)
                (e.text == p.preview || (p.preview.length > PAGE && p.preview.startsWith(e.text))) &&
                    (d == null || d >= p.createdAt - CLOCK_SKEW_MS)
            }
            if (hit >= 0) recent.removeAt(hit)
            hit < 0
        }
    }

    /** No two rows may share a key (LazyColumn): a repeated one gets a suffix. */
    private fun unique(items: List<ChatItem>): List<ChatItem> {
        val seen = HashSet<String>(items.size * 2)
        if (items.all { seen.add(it.key) }) return items
        seen.clear()
        return items.map { item ->
            var k = item.key
            var n = 1
            while (!seen.add(k)) k = item.key + "#" + n++
            if (k == item.key) item else rekey(item, k)
        }
    }

    private fun rekey(i: ChatItem, k: String): ChatItem = when (i) {
        is ChatItem.Summary -> i.copy(key = k)
        is ChatItem.Day -> i.copy(key = k)
        is ChatItem.User -> i.copy(key = k)
        is ChatItem.Voice -> i.copy(key = k)
        is ChatItem.Assistant -> i.copy(key = k)
        is ChatItem.Thought -> i.copy(key = k)
        is ChatItem.Tool -> i.copy(key = k)
        is ChatItem.AgentReport -> i.copy(key = k)
        is ChatItem.Note -> i.copy(key = k)
        is ChatItem.Streaming -> i.copy(key = k)
        is ChatItem.Pending -> i.copy(key = k)
    }

    private fun parsed(id: Int?, text: String): List<MdBlock> {
        if (id == null) return Md.parse(text)
        blocks[id]?.let { (t, b) -> if (t == text) return b }
        return Md.parse(text).also { blocks[id] = text to it }
    }

    /** ISO-8601 → epoch ms (cached; null if absent or unreadable). */
    fun date(iso: String?): Long? {
        if (iso.isNullOrEmpty()) return null
        return dates.getOrPut(iso) { runCatching { Instant.parse(iso).toEpochMilli() }.getOrNull() }
    }

    companion object {
        private val TALK = setOf("user", "unii")
        private const val ECHO_WINDOW = 64
        private const val PAGE = 30_000
        private const val CLOCK_SKEW_MS = 5 * 60_000L
    }
}
