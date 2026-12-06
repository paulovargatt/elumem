package com.paulo.elumem.chat

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** The wire protocol of /ws (protocol-android.md §4, §5, §9). */
object Wire {
    const val VERSION = 2
    const val TICK = "+"
    const val PING_MS = 10_000L
    const val MOVE = 4001
    /** The server closes a revoked session's sockets with this code (spec-server §5.4). */
    const val REVOKED = 4003
    const val FLOOD = 1008
    /** The main turn's name, as `stop` takes it (ASCII apostrophe). */
    const val TURN = "Unii's turn"
    const val SUMMARIES = "summaries"

    val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
        encodeDefaults = false
    }
}

/** A tree part: the [n] messages from [id] on ([n] a power of two); "id+n" is its key. */
@Serializable(with = PartSerializer::class)
data class Part(val id: Int, val n: Int) {
    val key: String get() = "$id+$n"
    /** One past its last message. */
    val end: Int get() = id + n
}

object PartSerializer : KSerializer<Part> {
    private val list = ListSerializer(Int.serializer())
    override val descriptor: SerialDescriptor = list.descriptor
    override fun serialize(encoder: Encoder, value: Part) = list.serialize(encoder, listOf(value.id, value.n))
    override fun deserialize(decoder: Decoder): Part = list.deserialize(decoder).let { Part(it[0], it[1]) }
}

/** A logged message. Kinds stay strings: an unknown kind must not break parsing. */
@Serializable data class Entry(val kind: String, val text: String, val date: String? = null, val images: List<String> = emptyList())

/** A summary line and its last message's date. */
@Serializable data class Node(val text: String, val to: String = "")

@Serializable data class Live(val kind: String, val text: String)

@Serializable data class Pick(val vendor: String, val model: String, val effort: String, val speed: String)

/** Server → client messages. Unknown `$` values parse to [Unknown] and are ignored. */
sealed interface ServerMsg {
    data object Tick : ServerMsg
    @Serializable data class Know(val nodes: Map<String, Node> = emptyMap(), val whole: Map<String, Entry> = emptyMap()) : ServerMsg
    @Serializable data class View(val parts: List<Part>, val turn: Int) : ServerMsg
    @Serializable data class Zoom(val id: Int, val n: Int, val parts: List<Part> = emptyList()) : ServerMsg
    @Serializable data class Root(val parts: List<Part>) : ServerMsg
    @Serializable data class EntryMsg(
        val agent: String? = null, val id: Int? = null, val kind: String, val text: String,
        val date: String? = null, val images: List<String> = emptyList(),
    ) : ServerMsg {
        fun entry() = Entry(kind, text, date, images)
    }
    @Serializable data class Delta(val agent: String? = null, val kind: String, val text: String, val fresh: Boolean = false) : ServerMsg
    @Serializable data class LiveMsg(val agent: String? = null, val live: List<Live> = emptyList()) : ServerMsg
    @Serializable data class State(
        val busy: Boolean = false, val wait: String = "", val agents: List<String> = emptyList(),
        val pick: Pick? = null, val vendors: List<String> = emptyList(), val models: List<String> = emptyList(),
        val bills: Boolean = false, val credits: Double? = null,
    ) : ServerMsg
    @Serializable data class Agent(val name: String, val found: Boolean) : ServerMsg
    @Serializable data class Note(val text: String) : ServerMsg
    @Serializable data class Ack(
        val id: String? = null, val error: String? = null, val status: Int? = null, val text: String? = null,
    ) : ServerMsg
    /** Wire-version mismatch: the app must be updated. */
    @Serializable data class Error(val text: String = "") : ServerMsg
    data class Unknown(val type: String) : ServerMsg

    companion object {
        /** One text frame; null if it is not JSON (ignored). */
        fun parse(frame: String): ServerMsg? {
            if (frame == Wire.TICK) return Tick
            val obj = runCatching { Wire.json.parseToJsonElement(frame).jsonObject }.getOrNull() ?: return null
            val type = (obj["$"] as? JsonPrimitive)?.contentOrNull ?: return Unknown("")
            val body = JsonObject(obj - "$")
            fun <T> dec(s: KSerializer<T>): T? = runCatching { Wire.json.decodeFromJsonElement(s, body) }.getOrNull()
            return when (type) {
                "know" -> dec(Know.serializer())
                "view" -> dec(View.serializer())
                "zoom" -> dec(Zoom.serializer())
                "root" -> dec(Root.serializer())
                "entry" -> dec(EntryMsg.serializer())
                "delta" -> dec(Delta.serializer())
                "live" -> dec(LiveMsg.serializer())
                "state" -> dec(State.serializer())
                "agent" -> dec(Agent.serializer())
                "note" -> dec(Note.serializer())
                "ack" -> dec(Ack.serializer())
                "error" -> dec(Error.serializer())
                else -> Unknown(type)
            }
        }
    }
}

/** Socket acts (body-less). Body acts (say, voice) go by POST through the Outbox. */
sealed interface SocketAct {
    val id: String

    data class Zoom(override val id: String, val part: Part) : SocketAct
    data class Root(override val id: String) : SocketAct
    data class AgentRead(override val id: String, val name: String) : SocketAct
    /** [name] null = all work; [Wire.TURN] = the main turn; else an agent. */
    data class Stop(override val id: String, val name: String?) : SocketAct
    data class Goal(override val id: String, val text: String?) : SocketAct

    /** Reads are harmless to lose: they are re-issued from UI state on the next join. */
    val isRead: Boolean get() = this is Zoom || this is Root || this is AgentRead

    fun json(): String = buildJsonObject {
        put("id", id)
        when (val a = this@SocketAct) {
            is Zoom -> { put("$", "zoom"); put("part", buildJsonArray { add(JsonPrimitive(a.part.id)); add(JsonPrimitive(a.part.n)) }) }
            is Root -> put("$", "root")
            is AgentRead -> { put("$", "agent"); put("name", a.name) }
            is Stop -> { put("$", "stop"); a.name?.let { put("name", it) } }
            is Goal -> { put("$", "goal"); put("text", a.text?.let(::JsonPrimitive) ?: JsonNull) }
        }
    }.toString()
}

/** Reads an act's JSON back (tests, logs). */
internal fun actType(json: String): String? =
    runCatching { Wire.json.parseToJsonElement(json).jsonObject["$"]?.jsonPrimitive?.contentOrNull }.getOrNull()
