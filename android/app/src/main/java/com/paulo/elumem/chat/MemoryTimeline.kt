package com.paulo.elumem.chat

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The Memória screen's data: the chat's tree roots (the fewest top-level blocks covering everything, from the
 * `root` read) grouped by period, newest first; an opened block shows its halves, down to single messages.
 */
class MemoryTimeline(private val texts: ChatTexts, private val zone: () -> ZoneId = { ZoneId.systemDefault() }) {
    private val tr = Translate(texts)
    private val items = ChatItems(texts, zone)

    fun build(v: ChatView, conn: Conn, today: LocalDate = LocalDate.now(zone())): MemoryUi {
        val roots = v.memoryRoot ?: return MemoryUi(loading = true, connection = conn, count = v.count)
        val blocks = ArrayList<MemoryBlock>(roots.size)
        var from: Long? = null
        for (p in roots) {
            val b = block(v, p, from)
            blocks += b
            from = b.to ?: from
        }
        val groups = blocks.asReversed()
            .groupBy { b -> (b.to ?: b.from)?.let { period(it, today) } ?: texts.today }
            .map { (label, bs) -> MemoryGroup(label, bs) }
        val count = roots.maxOfOrNull { it.end } ?: v.count
        return MemoryUi(loading = false, groups = groups, connection = conn, count = count)
    }

    private fun block(v: ChatView, p: Part, from: Long?): MemoryBlock {
        val node = v.nodes[p.key]
        val entry = if (p.n == 1) v.whole[p.id] else null
        val to = items.date(node?.to) ?: items.date(entry?.date)
        val open = v.memoryOpen[p.key] == true && p.n > 1
        val text = when {
            entry != null -> when (entry.kind) {
                "user" -> tr.user(entry.text)
                "unii" -> tr.reply(entry.text)
                "note" -> tr.note(entry.text)
                "tool" -> tr.tool(Calls.parse(entry.text))
                "work" -> Calls.report(entry.text)?.let { "${it.name}: ${it.text}" } ?: entry.text
                else -> entry.text
            }
            node != null -> tr.summaryLine(p.n, node.text)
            else -> null
        }
        val children = if (!open) emptyList() else {
            val half = p.n / 2
            val first = block(v, Part(p.id, half), from)
            listOf(first, block(v, Part(p.id + half, half), first.to ?: from))
        }
        return MemoryBlock(p.id, p.n, text, from, to, open, children, entry?.kind, entry?.images.orEmpty())
    }

    /** "Hoje", "Esta semana" (the last 7 days), a month of this year ("Novembro"), or a year ("2025"). */
    fun period(at: Long, today: LocalDate): String {
        val day = Instant.ofEpochMilli(at).atZone(zone()).toLocalDate()
        return when {
            !day.isBefore(today) -> texts.today
            day.isAfter(today.minusDays(7)) -> texts.thisWeek
            day.year == today.year -> texts.monthsLong[day.monthValue - 1]
            else -> day.year.toString()
        }
    }
}
