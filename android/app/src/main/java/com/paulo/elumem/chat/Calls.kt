package com.paulo.elumem.chat

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * A tool call as people read it (port of Call.ts). [name] is the bare tool name ("" = not a call: [head] is
 * the raw text); [head] is the rest of its line; [device] where it ran ("" = none); [blocks] its long values.
 */
data class ToolCall(val name: String, val head: String, val device: String, val blocks: List<MdBlock.Code>, val input: JsonObject = JsonObject(emptyMap()))

/** An agent's report (`work` message): its name and its replies. */
data class Report(val name: String, val text: String)

object Calls {
    private const val SHORT = 60
    private val CALL = Regex("""^(\S+) (\{[\s\S]*)$""")
    private val MCP = Regex("""^mcp__.+?__""")
    private val REPORT = Regex("""^\[([^\]\n]+)]\s*([\s\S]*?)(?:\s*Full chat: zoom\("[^"\n]*"\))?\s*\z""")
    private val WORD = Regex("""^[^\s"\\]*$""")
    private val pretty = Json { prettyPrint = true; prettyPrintIndent = "  " }

    private data class Shown(val head: String, val blocks: List<MdBlock.Code>)

    fun report(text: String): Report? = REPORT.find(text)?.let { Report(it.groupValues[1], it.groupValues[2]) }

    fun parse(text: String): ToolCall {
        val m = CALL.find(text)
        val input = m?.let { inputParse(it.groupValues[2]) }
        if (m == null || input == null) return ToolCall("", text, "", emptyList())
        val name = m.groupValues[1].replaceFirst(MCP, "")
        val device = (input["device"] as? JsonPrimitive)?.takeIf { it.isString }?.content ?: ""
        val rest = JsonObject(input - "device")
        val shown = shownFor(name, rest)
        return ToolCall(name, shown.head, device, shown.blocks, rest)
    }

    /** The call on one line after its name: head, each block (spaces folded), then its device. */
    fun line(c: ToolCall): String {
        val blocks = c.blocks.map { (if (it.label == "") "" else it.label + ": ") + it.text }
        val where = if (c.device == "") emptyList() else listOf("· " + c.device)
        return (listOf(c.head) + blocks + where).joinToString(" ").replace(Regex("\\s+"), " ").trim()
    }

    /** For Copy: name and head, then each block. */
    fun text(c: ToolCall): String = (listOf((c.name + " " + c.head).trim()) + c.blocks.map { it.text }).joinToString("\n")

    private fun shownFor(name: String, x: JsonObject): Shown = when (name) {
        "shell" -> Shown(str(x["command"]), emptyList())
        "read" -> Shown(str(x["path"]) + linesShow(x["offset"], x["limit"]), emptyList())
        "write" -> Shown(str(x["path"]), emptyList())
        "edit" -> (x["edits"] as? JsonArray)?.let { Shown(editsFiles(it), emptyList()) } ?: inputShown(x)
        "zoom" -> Shown(msgShow(x["id"], x["n"]) + (x["at"]?.let { " from char " + jsString(it) } ?: ""), emptyList())
        "date" -> Shown(msgShow(x["id"], JsonPrimitive(1)), emptyList())
        "spawn" -> Shown(tasksShow(x["tasks"], x["effort"]), (x["tasks"] as? JsonArray).orEmpty().flatMap(::textBlock))
        "tell" -> Shown(str(x["name"]), textBlock(x["message"]))
        "computer" -> Shown("", textBlock(x["task"]))
        else -> inputShown(x)
    }

    /** JS String(x ?? ""). */
    private fun str(e: JsonElement?): String = if (e == null) "" else jsString(e)

    private fun jsString(e: JsonElement): String = when (e) {
        is JsonPrimitive -> if (e.isString) e.content else e.contentOrNull ?: "null"
        is JsonArray -> e.joinToString(",") { if (it is JsonPrimitive && !it.isString && it.contentOrNull == null) "" else jsString(it) }
        is JsonObject -> "[object Object]"
    }

    private fun inputShown(input: JsonObject): Shown {
        val args = ArrayList<String>()
        val blocks = ArrayList<MdBlock.Code>()
        for ((k, v) in input) {
            val json = v.toString()
            val isString = v is JsonPrimitive && v.isString
            val word = !isString || WORD.matches((v as JsonPrimitive).content)
            if (json.length <= SHORT && word) {
                args += json
            } else {
                val x = if (isString) (v as JsonPrimitive).content else pretty.encodeToString(JsonElement.serializer(), v)
                blocks += MdBlock.Code(if (input.size > 1) k else "", x)
            }
        }
        return Shown(args.joinToString(" "), blocks)
    }

    private fun textBlock(x: JsonElement?): List<MdBlock.Code> {
        val s = (x as? JsonPrimitive)?.takeIf { it.isString }?.content ?: return emptyList()
        return if (s == "") emptyList() else listOf(MdBlock.Code("", s.removeSuffix("\n")))
    }

    private fun msgShow(id: JsonElement?, n: JsonElement?): String {
        val nn = (n as? JsonPrimitive)?.takeIf { !it.isString }?.contentOrNull?.toDoubleOrNull()
        val many = if (nn != null && nn > 1) "+" + num(nn) else ""
        val idNum = (id as? JsonPrimitive)?.takeIf { !it.isString }?.contentOrNull?.toDoubleOrNull()
        return if (idNum != null) "#" + num(idNum) + many else str(id)
    }

    private fun num(d: Double): String = if (d == Math.floor(d) && !d.isInfinite()) d.toLong().toString() else d.toString()

    private fun tasksShow(tasks: JsonElement?, effort: JsonElement?): String {
        val n = (tasks as? JsonArray)?.size ?: 0
        val e = (effort as? JsonPrimitive)?.takeIf { it.isString }?.content
        return n.toString() + (if (n == 1) " agent" else " agents") + (e?.let { " · $it" } ?: "")
    }

    private fun linesShow(offset: JsonElement?, limit: JsonElement?): String {
        if (offset == null && limit == null) return ""
        val off = (offset as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
        val lim = (limit as? JsonPrimitive)?.takeIf { !it.isString }?.intOrNull
        val from = off ?: 1
        val to = lim?.let { (from + it - 1).toString() } ?: ""
        return ":$from-$to"
    }

    private fun editsFiles(edits: JsonArray): String =
        edits.mapNotNull { e -> ((e as? JsonObject)?.get("path") as? JsonPrimitive)?.takeIf { it.isString }?.content }
            .distinct().joinToString(", ")

    /** null: no JSON object nor a prefix of one. A streaming input is closed (open string, brackets), else cut to its last whole field. */
    internal fun inputParse(text: String): JsonObject? {
        val shut = ArrayList<Char>()
        var quote = false
        var esc = false
        var field = 0
        for (i in text.indices) {
            val c = text[i]
            if (quote) {
                quote = esc || c != '"'
                esc = !esc && c == '\\'
            } else if (c == '"') {
                quote = true
            } else if (c == '{' || c == '[') {
                shut += if (c == '{') '}' else ']'
                field = if (shut.size == 1) i + 1 else field
            } else if (c == '}' || c == ']') {
                if (shut.isNotEmpty()) shut.removeAt(shut.size - 1)
            } else if (c == ',' && shut.size == 1) {
                field = i
            }
        }
        val open = if (quote) (if (esc) text.dropLast(1) else text) + '"' else text
        val full = open.replace(Regex("[\\s,]*$"), "") + shut.reversed().joinToString("")
        return objectParse(full) ?: objectParse(text.substring(0, field) + "}")
    }

    private fun objectParse(text: String): JsonObject? =
        runCatching { Json.parseToJsonElement(text) as? JsonObject }.getOrNull()
}
