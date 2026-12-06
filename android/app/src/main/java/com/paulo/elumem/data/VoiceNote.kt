package com.paulo.elumem.data

import java.util.Locale

/** How a voice note travels as a normal "say" message, and how the chat recognises it again. */
object VoiceNote {
    private val HEAD = Regex("""^\[Nota de voz · (?:(\d+):)?(\d+):(\d{2})](?:\n\n|\n|$)""")

    /** "[Nota de voz · 4:12]\n\n<transcript>" (m:ss, or h:mm:ss past an hour). */
    fun format(durationMs: Long, transcript: String): String = "[Nota de voz · ${clock(durationMs)}]\n\n$transcript"

    /** The inverse of [format]: (duration in ms, whole seconds) and the transcript; null if [text] is no voice note. */
    fun parse(text: String): Pair<Long, String>? {
        val m = HEAD.find(text) ?: return null
        val h = m.groupValues[1].toLongOrNull() ?: 0
        val min = m.groupValues[2].toLong()
        val s = m.groupValues[3].toLong()
        if (s > 59 || (m.groupValues[1].isNotEmpty() && min > 59)) return null
        return ((h * 3600 + min * 60 + s) * 1000) to text.substring(m.range.last + 1)
    }

    /** A duration as m:ss, or h:mm:ss from an hour on. */
    fun clock(ms: Long): String {
        val total = ms.coerceAtLeast(0) / 1000
        val h = total / 3600
        val m = total % 3600 / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
        else String.format(Locale.ROOT, "%d:%02d", m, s)
    }
}
