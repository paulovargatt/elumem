package com.paulo.elumem.chat

import com.paulo.elumem.data.PendingItem
import java.time.LocalDate

/** What the connection indicator shows. */
enum class Conn {
    /** Not connected on purpose: in the background, or signed out. */
    Offline,
    /** Opening (or briefly lost: shown as connecting for the first ~2 s, and silently across a MOVE). */
    Connecting,
    /** The chat is live. */
    Online,
    /** Lost for more than ~2 s: show a subtle "Reconectando…" pill. */
    Reconnecting,
    /** The server speaks a newer protocol: block with "atualize o app" ([ChatUi.outdated] has the detail). */
    Outdated,
}

/** The chat screen's whole state. */
data class ChatUi(
    val connection: Conn = Conn.Offline,
    val items: List<ChatItem> = emptyList(),
    /** The main AI's turn is running: the send button becomes Stop when the composer is empty. */
    val busy: Boolean = false,
    /** Typing-indicator caption (pt-BR) while the turn waits and nothing streams; null = none. */
    val wait: String? = null,
    /** The outbox (also shown as [ChatItem.Pending] rows at the end of [items], minus the ones already echoed). */
    val pending: List<PendingItem> = emptyList(),
    /** Sub-agents at work (chips). */
    val agents: List<String> = emptyList(),
    /** The agent page shown instead of the chat (null = the chat). */
    val agentPage: AgentPageUi? = null,
    /** Server detail when [connection] is [Conn.Outdated]. */
    val outdated: String? = null,
    /** True until the first `view` of this process arrived (show a skeleton, not "empty"). */
    val loading: Boolean = true,
)

/** A sub-agent's log, read-only. */
data class AgentPageUi(val name: String, val caption: String, val working: Boolean, val loading: Boolean, val items: List<ChatItem>)

/**
 * One row of the chat. [key] is stable (use it as the LazyColumn key); [depth] is the nesting inside opened
 * summary blocks (0 = top level). Dates are epoch milliseconds (null = unknown).
 */
sealed interface ChatItem {
    val key: String
    val depth: Int

    /** A block of [n] messages from [id]: its summary ([text] null = still being written), [date] of its last message. Tap: open / shut. */
    data class Summary(
        val id: Int, val n: Int, val text: String?, val date: Long?, val open: Boolean,
        override val depth: Int = 0, override val key: String = "p:$id+$n",
    ) : ChatItem

    /** A day separator: "Hoje", "Ontem", "qua, 3 dez" (with the year when not this one). */
    data class Day(val label: String, val date: LocalDate, override val key: String = "day:$date") : ChatItem {
        override val depth: Int get() = 0
    }

    /** The person's message ([images]: names for GET /image/<name>). */
    data class User(
        val id: Int?, val text: String, val images: List<String>, val date: Long?,
        override val depth: Int = 0, override val key: String = "m:$id",
    ) : ChatItem

    /** The person's voice note (a user message in [com.paulo.elumem.data.VoiceNote] format). */
    data class Voice(
        val id: Int?, val durationMs: Long, val transcript: String, val date: Long?,
        override val depth: Int = 0, override val key: String = "m:$id",
    ) : ChatItem

    data class Assistant(
        val id: Int?, val blocks: List<MdBlock>, val date: Long?, val text: String = "",
        override val depth: Int = 0, override val key: String = "m:$id",
    ) : ChatItem

    /** The AI's thinking: dim, italic, smaller. */
    data class Thought(val text: String, val blocks: List<MdBlock> = emptyList(), override val depth: Int = 0, override val key: String) : ChatItem

    /**
     * A tool call and (when known) its result. [label] is pt-BR ("Buscou na web: …"); [detail] the raw result
     * text; [output] it parsed (files, diffs). [failed]: the result is an error. [running]: still streaming.
     */
    data class Tool(
        val id: Int?, val label: String, val detail: String?, val output: List<MdBlock> = emptyList(),
        val call: ToolCall? = null, val failed: Boolean = false, val running: Boolean = false, val date: Long? = null,
        override val depth: Int = 0, override val key: String = "m:$id",
    ) : ChatItem {
        /**
         * The page this call wrote, once the server said so: null for any other call, one not answered yet, one
         * refused, or one that removed its page (empty html). The name as the server keeps it (trimmed, lowercase).
         */
        val page: PageRef?
            get() {
                val c = call ?: return null
                if (c.name != "page" || detail == null || failed || running) return null
                fun str(k: String) = (c.input[k] as? kotlinx.serialization.json.JsonPrimitive)?.takeIf { it.isString }?.content
                val name = str("name")?.trim()?.lowercase().orEmpty()
                val title = str("title")?.trim().orEmpty()
                if (name.isEmpty() || title.isEmpty() || str("html").isNullOrBlank()) return null
                return PageRef(name, title)
            }
    }

    /** A page a `page` call wrote, for its card in the conversation. */
    data class PageRef(val name: String, val title: String)

    /** A sub-agent's report (tap the name: its page). */
    data class AgentReport(
        val id: Int?, val name: String, val text: String, val date: Long?,
        override val depth: Int = 0, override val key: String = "m:$id",
    ) : ChatItem

    /** A logged server note, translated to pt-BR when known. */
    data class Note(val id: Int?, val text: String, val date: Long? = null, override val depth: Int = 0, override val key: String = "m:$id") : ChatItem

    /**
     * What the model is producing right now ([kind]: "mind", "unii", "tool" — for a tool, [text] is its label).
     * [cuts]: where [text] can be cut ([Md.parse]), for the answer ("unii"), which is revealed at a reading pace.
     */
    data class Streaming(
        val index: Int, val text: String, val kind: String, val blocks: List<MdBlock> = emptyList(), override val key: String = "live:$index",
        val cuts: List<MdCut> = emptyList(),
    ) : ChatItem {
        override val depth: Int get() = 0
    }

    /** A message still in the outbox (clock icon), or failed ([PendingItem.error]: Retry / Remove). */
    data class Pending(val item: PendingItem, override val key: String = "pend:${item.id}") : ChatItem {
        override val depth: Int get() = 0
    }
}

/** The Memória screen: the chat's top-level blocks grouped by period, newest first. */
data class MemoryUi(
    val loading: Boolean = true,
    val groups: List<MemoryGroup> = emptyList(),
    val connection: Conn = Conn.Offline,
    /** Messages in the whole memory. */
    val count: Int = 0,
)

/** "Hoje", "Esta semana", "Novembro", "2025"… */
data class MemoryGroup(val label: String, val blocks: List<MemoryBlock>)

/**
 * A block of [n] messages from [id]. [text]: its summary (or, for one message, the message itself; null = not
 * written yet). [from]/[to]: its date range ([from] is approximate: the end of the block before it). [children]
 * are its two halves once [open] (tap to zoom in, as deep as single messages).
 */
data class MemoryBlock(
    val id: Int, val n: Int, val text: String?, val from: Long?, val to: Long?, val open: Boolean,
    val children: List<MemoryBlock> = emptyList(), val kind: String? = null, val images: List<String> = emptyList(),
) {
    val key: String get() = "$id+$n"
}
