package com.paulo.elumem.capture

import android.annotation.SuppressLint
import android.content.Context

/**
 * What survives the death of the process mid-recording: the recording id and how many complete
 * segments (and how much audio) exist, so [Recorder.recover] can still deliver them as a voice note.
 */
@SuppressLint("ApplySharedPref") // commit on purpose (engine thread): it must be on disk before the segment is handed over
internal class RecorderJournal(ctx: Context) {
    data class Entry(val id: String, val segments: Int, val durationMs: Long)

    private val prefs = ctx.applicationContext.getSharedPreferences("elumem.recorder", Context.MODE_PRIVATE)

    fun begin(id: String) {
        prefs.edit().clear().putString(ID, id).putInt(SEGMENTS, 0).putLong(MS, 0).commit()
    }

    /** Written before the segment is handed over (a re-hand is deduplicated by the outbox). */
    fun segments(count: Int, durationMs: Long) {
        prefs.edit().putInt(SEGMENTS, count).putLong(MS, durationMs).commit()
    }

    fun read(): Entry? {
        val id = prefs.getString(ID, null) ?: return null
        return Entry(id, prefs.getInt(SEGMENTS, 0), prefs.getLong(MS, 0))
    }

    fun clear() {
        prefs.edit().clear().commit()
    }

    private companion object {
        const val ID = "id"
        const val SEGMENTS = "segments"
        const val MS = "ms"
    }
}
