package com.paulo.elumem.chat

import java.util.UUID

/** An agent's page: its log (null while it loads) and its stream. */
class AgentPage(val name: String) {
    var log: MutableList<Entry>? = null
    val live: MutableList<Live> = ArrayList()
}

/**
 * The client view state (port of View.ts `View` + `view_hear` / `view_act`). Mutable and NOT thread-safe:
 * confine it to one thread (ChatRepository does). Every method that may need the server returns the
 * socket acts to send; the caller sends them only while the link is up (reads are re-issued on join).
 */
class ChatView(private val newId: () -> String = { UUID.randomUUID().toString() }) {
    // the view the AI sees
    val parts: MutableList<Part> = ArrayList()
    var turn: Int = Int.MAX_VALUE
    // caches: immutable once known
    val nodes: MutableMap<String, Node> = HashMap()
    val whole: MutableMap<Int, Entry> = HashMap()
    // the person's explicit open/shut per part key
    val open: MutableMap<String, Boolean> = HashMap()
    val live: MutableList<Live> = ArrayList()
    val minds: MutableMap<Int, MutableList<String>> = HashMap()
    val pages: MutableMap<String, AgentPage> = HashMap()
    var page: AgentPage? = null
    /** Fold-all mode tops (null = off). */
    var fold: List<Part>? = null
    var state: ServerMsg.State = ServerMsg.State()
    /** Ephemeral notices (`note` messages, refused acks), raw server text, drained by the caller. */
    val notes: MutableList<String> = ArrayList()
    /** Socket acts sent and not yet acked, by id. */
    val out: MutableMap<String, SocketAct> = LinkedHashMap()
    /** Set on a wire-version mismatch: the app must be updated. */
    var outdated: String? = null

    // the Memória screen: its own roots and open blocks (separate from the chat's)
    var memoryWanted: Boolean = false
    var memoryRoot: List<Part>? = null
    val memoryOpen: MutableMap<String, Boolean> = HashMap()

    /** Bumped on every change, so a snapshot can be skipped when nothing moved. */
    var version: Long = 0
        private set

    /** The server's message; returns the acts it calls for. */
    fun hear(msg: ServerMsg): List<SocketAct> {
        if (msg !is ServerMsg.Tick) version++
        return when (msg) {
            is ServerMsg.Know -> { learn(msg); emptyList() }
            is ServerMsg.View -> {
                parts.clear(); parts += msg.parts
                turn = msg.turn
                buildList {
                    if (fold != null) add(SocketAct.Root(newId()))
                    if (memoryWanted) add(SocketAct.Root(newId()))
                }.distinctBy { it::class }
            }
            is ServerMsg.Root -> {
                if (fold != null) fold = msg.parts
                if (memoryWanted) memoryRoot = msg.parts
                emptyList()
            }
            is ServerMsg.EntryMsg -> { entry(msg); emptyList() }
            is ServerMsg.Delta -> { liveOf(msg.agent)?.let { livePush(it, msg.kind, msg.text, msg.fresh) }; emptyList() }
            is ServerMsg.LiveMsg -> { liveOf(msg.agent)?.let { liveSet(it, msg.live) }; emptyList() }
            is ServerMsg.State -> { state = msg; emptyList() }
            is ServerMsg.Agent -> { agentFound(msg); emptyList() }
            is ServerMsg.Note -> { notes += msg.text; emptyList() }
            is ServerMsg.Ack -> {
                val act = msg.id?.let { out.remove(it) }
                if (act != null && msg.error != null) notes += msg.error
                emptyList()
            }
            is ServerMsg.Error -> { outdated = msg.text; emptyList() }
            is ServerMsg.Zoom, is ServerMsg.Unknown, ServerMsg.Tick -> emptyList()
        }
    }

    /** The socket joined (first `view` on it): pages are reloaded; reads are asked again. */
    fun joined(): List<SocketAct> {
        version++
        pages.clear()
        out.clear() // their answers died with the old socket; nothing kept here needs a resend
        val acts = ArrayList<SocketAct>()
        page?.let { p ->
            val fresh = AgentPage(p.name)
            pages[p.name] = fresh
            page = fresh
            acts += SocketAct.AgentRead(newId(), p.name)
        }
        if (fold != null || memoryWanted) acts += SocketAct.Root(newId())
        // blocks open on screen: their halves' summaries may have been built meanwhile
        (open.filter { it.value } + memoryOpen.filter { it.value }).keys.mapNotNull(::partOf)
            .filter { it.n > 1 }.distinct().take(MAX_REZOOM).forEach { acts += SocketAct.Zoom(newId(), it) }
        return acts
    }

    // ---- the person's acts ----

    fun openPart(id: Int, n: Int): List<SocketAct> {
        version++
        open[Part(id, n).key] = true
        return if (n == 1) emptyList() else listOf(SocketAct.Zoom(newId(), Part(id, n)))
    }

    fun shutPart(id: Int, n: Int) {
        version++
        open[Part(id, n).key] = false
    }

    fun foldAll(on: Boolean): List<SocketAct> {
        version++
        open.clear()
        fold = if (on) emptyList() else null
        return if (on) listOf(SocketAct.Root(newId())) else emptyList()
    }

    /** Sending a message leaves fold-all mode. */
    fun sent() {
        if (fold != null) { fold = null; version++ }
    }

    /** Shows an agent's page (null = the main chat). */
    fun goto(name: String?): List<SocketAct> {
        version++
        if (name == null) { page = null; return emptyList() }
        val known = pages[name]
        val p = known ?: AgentPage(name).also { pages[name] = it }
        page = p
        return if (known == null) listOf(SocketAct.AgentRead(newId(), name)) else emptyList()
    }

    fun stop(name: String? = Wire.TURN): SocketAct = SocketAct.Stop(newId(), name)

    fun memory(on: Boolean): List<SocketAct> {
        version++
        memoryWanted = on
        return if (on) listOf(SocketAct.Root(newId())) else emptyList()
    }

    fun memoryOpenPart(id: Int, n: Int): List<SocketAct> {
        version++
        memoryOpen[Part(id, n).key] = true
        return if (n == 1) emptyList() else listOf(SocketAct.Zoom(newId(), Part(id, n)))
    }

    fun memoryShutPart(id: Int, n: Int) {
        version++
        memoryOpen[Part(id, n).key] = false
    }

    /** Records a socket act as sent (its ack then clears it, or reports its refusal as a note). */
    fun sending(act: SocketAct) {
        out[act.id] = act
    }

    /** Forget everything (another account). */
    fun clear() {
        version++
        parts.clear(); turn = Int.MAX_VALUE; nodes.clear(); whole.clear(); open.clear(); live.clear(); minds.clear()
        pages.clear(); page = null; fold = null; state = ServerMsg.State(); notes.clear(); out.clear(); outdated = null
        memoryRoot = null; memoryOpen.clear()
    }

    /** One past the last message covered by the view. */
    val count: Int get() = parts.maxOfOrNull { it.end } ?: 0

    val running: Boolean get() = state.busy || state.agents.isNotEmpty()

    // ---- internals (View.ts) ----

    private fun learn(k: ServerMsg.Know) {
        nodes.putAll(k.nodes)
        for ((id, e) in k.whole) id.toIntOrNull()?.let { whole[it] = e }
    }

    private fun entry(msg: ServerMsg.EntryMsg) {
        val last = parts.lastOrNull()
        when {
            msg.agent != null -> pages[msg.agent]?.log?.add(msg.entry())
            msg.id != null -> {
                whole[msg.id] = msg.entry()
                // defensively skip one the view already covers
                if (parts.none { msg.id >= it.id && msg.id < it.end }) parts += Part(msg.id, 1)
            }
            msg.kind == "mind" && last != null -> minds.getOrPut(last.end - 1) { ArrayList() } += msg.text
        }
    }

    private fun liveOf(agent: String?): MutableList<Live>? = if (agent == null) live else pages[agent]?.live

    private fun agentFound(msg: ServerMsg.Agent) {
        val p = pages[msg.name] ?: return
        if (msg.found) {
            p.log = ArrayList()
            return
        }
        pages.remove(msg.name)
        if (page === p) page = null
        notes += "No agent ${msg.name}."
    }

    companion object {
        private const val MAX_REZOOM = 40

        fun partOf(key: String): Part? {
            val i = key.indexOf('+')
            if (i <= 0) return null
            val id = key.substring(0, i).toIntOrNull() ?: return null
            val n = key.substring(i + 1).toIntOrNull() ?: return null
            return Part(id, n)
        }

        /** A piece joins the item streaming if of its kind, unless it starts one (fresh). */
        fun livePush(live: MutableList<Live>, kind: String, text: String, fresh: Boolean) {
            val top = live.lastOrNull()
            if (top != null && top.kind == kind && !fresh) live[live.size - 1] = top.copy(text = top.text + text)
            else live += Live(kind, text)
        }

        /** The whole stream told anew (values are immutable, so a plain replace keeps index identity). */
        fun liveSet(live: MutableList<Live>, now: List<Live>) {
            live.clear()
            live += now
        }
    }
}
