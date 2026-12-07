package com.paulo.elumem.chat

import android.content.Context
import com.paulo.elumem.R

/** The pt-BR strings the chat model needs, read once from resources (chat_strings.xml). */
class ChatTexts(
    val compressing: String,
    val waitSummaries: String,
    val waitModel: String,
    val today: String,
    val yesterday: String,
    val thisWeek: String,
    /** Sunday first. */
    val weekdays: List<String>,
    val monthsShort: List<String>,
    val monthsLong: List<String>,
    val you: String,
    val assistant: String,
    val strings: (Int, Array<out Any>) -> String,
    val plurals: (Int, Int) -> String,
) {
    fun s(id: Int, vararg args: Any): String = strings(id, args)

    companion object {
        fun from(ctx: Context): ChatTexts {
            val r = ctx.applicationContext.resources
            return ChatTexts(
                compressing = r.getString(R.string.chat_compressing),
                waitSummaries = r.getString(R.string.chat_wait_summaries),
                waitModel = r.getString(R.string.chat_wait_model),
                today = r.getString(R.string.chat_today),
                yesterday = r.getString(R.string.chat_yesterday),
                thisWeek = r.getString(R.string.chat_this_week),
                weekdays = r.getStringArray(R.array.chat_weekdays_short).toList(),
                monthsShort = r.getStringArray(R.array.chat_months_short).toList(),
                monthsLong = r.getStringArray(R.array.chat_months_long).toList(),
                you = r.getString(R.string.you),
                assistant = r.getString(R.string.assistant_name),
                strings = { id, args -> if (args.isEmpty()) r.getString(id) else r.getString(id, *args) },
                plurals = { id, n -> r.getQuantityString(id, n, n) },
            )
        }
    }
}

/** Server texts (English, from the upstream code) shown in pt-BR when they are known ones; others pass as they are. */
class Translate(private val t: ChatTexts) {
    private val noReply = Regex("""^No reply: ([\s\S]*?)\.? Send a message to try again\.$""")
    private val stopped = Regex("""^Stopped by the user: ([\s\S]*)\.$""")
    private val restarted = Regex("""^The server restarted, cutting ([\s\S]*); nothing was lost: go on\.$""")
    private val noGoal = Regex("""^No goal check: ([\s\S]*?)\.? The goal stays; /halt drops it\.$""")
    private val busy = Regex("""^The AI service is busy: asking again in ([\d.]+) s\.$""") // retry-after may be fractional
    private val noAgent = Regex("""^No agent (.+)\.$""")
    private val cutOff = Regex("""\n\[cut off: ([^\]\n]*)]$""")
    /** What starts the note that wakes Elumem for a reminder it scheduled for itself (Server.ts AGENDA). */
    private val agenda = "[Agenda]\n"

    /** A note (logged, or a toast). */
    fun note(text: String): String {
        noReply.find(text)?.let { return t.s(R.string.chat_note_no_reply, why(it.groupValues[1])) }
        stopped.find(text)?.let { m ->
            val what = m.groupValues[1].split(", ")
            return if (what == listOf(Wire.TURN)) t.s(R.string.chat_note_stopped_turn)
            else t.s(R.string.chat_note_stopped, what.joinToString(", ", transform = ::work))
        }
        restarted.find(text)?.let { return t.s(R.string.chat_note_restarted, it.groupValues[1].split(", ").joinToString(", ", transform = ::work)) }
        noGoal.find(text)?.let { return t.s(R.string.chat_note_no_goal_check, why(it.groupValues[1])) }
        busy.find(text)?.let { return t.s(R.string.chat_note_busy_retry, it.groupValues[1]) }
        noAgent.find(text)?.let { return t.s(R.string.chat_note_no_agent, it.groupValues[1]) }
        if (text.startsWith(agenda)) return t.s(R.string.chat_note_agenda, text.removePrefix(agenda).trim())
        return when (text) {
            "Goal met." -> t.s(R.string.chat_note_goal_met)
            "Goal halted by the user." -> t.s(R.string.chat_note_goal_halted)
            "Too many requests: wait a moment." -> t.s(R.string.chat_note_too_many)
            // refusals of a "say" (a failed pending message shows them)
            "Images are png, jpeg, gif or webp." -> t.s(R.string.chat_err_images)
            "UniiChat's disk is full; try again soon." -> t.s(R.string.chat_err_disk_full)
            else -> text
        }
    }

    /** A thought: only the "busy, asking again" one is the server's. */
    fun thought(text: String): String = if (busy.matches(text)) note(text) else text

    /** A user message the server wrote itself (the goal nudge). */
    fun user(text: String): String = if (text == "The goal isn't satisfied yet: keep working.") t.s(R.string.chat_goal_nudge) else text

    /** An assistant message cut short ends with "[cut off: why]". */
    fun reply(text: String): String {
        val m = cutOff.find(text) ?: return text
        val why = m.groupValues[1]
        val mark = if (why == "stopped" || why == "(stopped)") t.s(R.string.chat_cut_off_stopped) else t.s(R.string.chat_cut_off, why(why))
        return text.substring(0, m.range.first) + "\n" + mark
    }

    private fun work(w: String) = if (w == Wire.TURN) t.s(R.string.chat_turn_name) else w

    private fun why(w: String): String = when (w.removeSuffix(".")) {
        "the AI service is busy or unavailable right now" -> t.s(R.string.chat_why_busy)
        "stopped", "(stopped)" -> t.s(R.string.chat_why_stopped)
        "the stream ended early" -> t.s(R.string.chat_why_stream_ended)
        else -> w
    }

    /** A tool call's pt-BR label. */
    fun tool(c: ToolCall): String {
        val x = c.input
        fun str(k: String) = (x[k] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
        val label = when (c.name) {
            "" -> c.head.lineSequence().firstOrNull().orEmpty().take(120)
            "zoom" -> str("id")?.let { t.s(R.string.chat_tool_zoom_agent, it) } ?: t.s(R.string.chat_tool_zoom)
            "date" -> t.s(R.string.chat_tool_date)
            "web_search" -> (str("query") ?: (x["action"] as? kotlinx.serialization.json.JsonObject)?.let { a ->
                (a["query"] as? kotlinx.serialization.json.JsonPrimitive)?.content
            })?.let { t.s(R.string.chat_tool_web_search, it) } ?: t.s(R.string.chat_tool_web_search_bare)
            "web_fetch" -> t.s(R.string.chat_tool_web_fetch, str("url") ?: c.head)
            "spawn" -> t.plurals(R.plurals.chat_tool_spawn, (x["tasks"] as? kotlinx.serialization.json.JsonArray)?.size ?: 0)
            "tell" -> t.s(R.string.chat_tool_tell, str("name") ?: "")
            "shell" -> t.s(R.string.chat_tool_shell, c.head.lineSequence().firstOrNull().orEmpty())
            "read" -> t.s(R.string.chat_tool_read, c.head)
            "write" -> t.s(R.string.chat_tool_write, c.head)
            "edit" -> t.s(R.string.chat_tool_edit, c.head)
            "computer" -> t.s(R.string.chat_tool_computer)
            "profile" -> t.s(R.string.chat_tool_profile)
            "self" -> t.s(R.string.chat_tool_self)
            // a follow-up of Elumem's own (own: true) is no reminder the user asked for; a "wake"
            // reminder's text is Elumem's note to itself, not what the user will read
            "remind" -> if ((x["own"] as? kotlinx.serialization.json.JsonPrimitive)?.content == "true") t.s(R.string.chat_tool_remind_own)
                else str("text")?.takeIf { it.isNotBlank() && str("mode") != "wake" }
                    ?.let { t.s(R.string.chat_tool_remind, it) } ?: t.s(R.string.chat_tool_remind_bare)
            "recall" -> str("query")?.takeIf { it.isNotBlank() }?.let { t.s(R.string.chat_tool_recall, it) } ?: t.s(R.string.chat_tool_recall_bare)
            "day" -> str("date")?.takeIf { it.isNotBlank() }?.let { t.s(R.string.chat_tool_day, it) } ?: t.s(R.string.chat_tool_recall_bare)
            // a page written (its card is the row's, ChatRows); empty html removes one
            "page" -> if (str("html")?.isBlank() == true) t.s(R.string.chat_tool_page_removed)
                else str("title")?.takeIf { it.isNotBlank() }?.let { t.s(R.string.chat_tool_page, it) } ?: t.s(R.string.chat_tool_page_bare)
            "pages" -> t.s(R.string.chat_tool_pages)
            // asked of this phone (hands/Hands.kt does it): said as asked, since the call says no more than that
            "event" -> str("title")?.takeIf { it.isNotBlank() }?.let { t.s(R.string.chat_tool_event, it) } ?: t.s(R.string.chat_tool_event_bare)
            "alarm" -> str("time")?.takeIf { it.isNotBlank() }?.let { t.s(R.string.chat_tool_alarm, it) } ?: t.s(R.string.chat_tool_alarm_bare)
            // offered, not done: its card (offers/Offers.kt) is where the person says yes or no
            "offer" -> str("text")?.takeIf { it.isNotBlank() }?.let {
                t.s(when (str("kind")) {
                    "event" -> R.string.chat_tool_offer_event
                    "alarm" -> R.string.chat_tool_offer_alarm
                    else -> R.string.chat_tool_offer_remind
                }, it)
            } ?: t.s(R.string.chat_tool_offer_bare)
            // the pending list Elumem keeps (the list itself is in Ajustes → Pendências)
            "todo" -> str("text")?.takeIf { it.isNotBlank() }?.let { t.s(R.string.chat_tool_todo, it) } ?: t.s(R.string.chat_tool_todo_bare)
            "done" -> t.s(R.string.chat_tool_done)
            "reminders" -> t.s(R.string.chat_tool_reminders)
            "unremind" -> t.s(R.string.chat_tool_unremind)
            else -> t.s(R.string.chat_tool_other, c.name) + if (c.head.isNotBlank()) ": ${c.head}" else ""
        }
        return if (c.device.isNotEmpty()) "$label · ${c.device}" else label
    }

    /** A one-message summary line ("user: oi", "tool: zoom {…}") with its kind said in pt-BR. */
    fun summaryLine(n: Int, text: String): String {
        if (n != 1) return Md.flat(text)
        val kind = text.substringBefore(": ", "")
        val rest = text.substringAfter(": ", text)
        return when (kind) {
            "tool" -> Calls.parse(rest).takeIf { it.name != "" }?.let(::tool) ?: Md.flat(text)
            "user" -> "${t.you}: " + Md.flat(user(rest))
            "unii" -> "${t.assistant}: " + Md.flat(reply(rest))
            "echo" -> t.s(R.string.chat_tool_result) + ": " + rest
            "note" -> note(rest)
            "work" -> Calls.report(rest)?.let { "${it.name}: ${it.text}" } ?: rest
            else -> Md.flat(text)
        }
    }
}
