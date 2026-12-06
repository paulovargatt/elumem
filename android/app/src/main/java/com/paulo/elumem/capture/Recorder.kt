package com.paulo.elumem.capture

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.paulo.elumem.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.util.UUID
import java.util.concurrent.LinkedBlockingQueue

enum class RecStatus { Idle, Recording, Paused, Finishing }

data class RecState(
    val id: String?,
    val status: RecStatus,
    val elapsedMs: Long,
    /** 0..1, smoothed, ~30 Hz. */
    val level: Float,
    /** The last 64 [level] values, oldest first (for a waveform). */
    val levels: List<Float>,
    /** Segments already handed to the outbox (being transcribed while the recording goes on). */
    val segments: Int,
) {
    companion object {
        val IDLE = RecState(null, RecStatus.Idle, 0, 0f, emptyList(), 0)
    }
}

/** Why the recorder stopped or paused on its own; [message] is ready to show (pt-BR). */
data class RecIssue(val kind: Kind, val message: String) {
    enum class Kind {
        /** RECORD_AUDIO not granted: ask for it, then call [Recorder.start] again. */
        Permission,
        /** Another app holds the microphone. */
        MicBusy,
        /** The microphone stopped answering mid-recording (the recording is paused). */
        MicLost,
        /** A call or another audio app took over (paused; resumes by itself after a transient loss). */
        Interrupted,
        /** The 3 h cap was reached and the recording was concluded. */
        Limit,
        /** Anything else (encoder, foreground service refused...). */
        Failed,
    }
}

/**
 * The voice recorder, process-wide. The recording itself lives in [RecorderService] (foreground, type
 * microphone) and its engine thread, so it survives the activity; this object is the UI's handle on it.
 *
 * Each 60 s segment goes to [com.paulo.elumem.data.Outbox.voiceSegment] as soon as it is complete, so it
 * is transcribed while the recording goes on; [finish] flushes the last piece and calls `voiceFinish`.
 */
object Recorder {
    private const val TAG = "Elumem.Recorder"
    private const val STALE_MS = 24L * 3600 * 1000

    private val _state = MutableStateFlow(RecState.IDLE)
    val state: StateFlow<RecState> = _state.asStateFlow()

    private val _issue = MutableStateFlow<RecIssue?>(null)
    /** The last problem (null = none). Cleared by [start], by a successful resume, or by [clearIssue]. */
    val issue: StateFlow<RecIssue?> = _issue.asStateFlow()

    /** The recording in progress (its command queue), from [start] until the engine ends. */
    @Volatile internal var session: RecSession? = null
        private set

    /** Audio input, encoder, outbox and timings; tests swap them. */
    internal var hooks = RecorderHooks()

    fun hasPermission(ctx: Context): Boolean =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    /** Starts a new recording (no-op if one is going). Without the mic permission, sets a [RecIssue.Kind.Permission] issue. */
    fun start(ctx: Context) {
        val app = ctx.applicationContext
        val s: RecSession
        synchronized(this) {
            if (session != null) return
            if (!hasPermission(app)) {
                _issue.value = issue(app, RecIssue.Kind.Permission)
                return
            }
            recoverLocked(app)
            s = RecSession(UUID.randomUUID().toString())
            session = s
            _issue.value = null
            // shown at once; the engine confirms it (or ends it with an issue)
            _state.value = RecState(s.id, RecStatus.Recording, 0, 0f, emptyList(), 0)
        }
        try {
            ContextCompat.startForegroundService(app, RecorderService.startIntent(app, s.id))
        } catch (e: Exception) {
            Log.w(TAG, "recorder service refused", e)
            fail(s, issue(app, RecIssue.Kind.Failed))
        }
    }

    fun pause(ctx: Context) { session?.post(Cmd.Pause) }

    fun resume(ctx: Context) { session?.post(Cmd.Resume) }

    /** Ends the recording: the last piece is flushed and the voice note joins the outbox. */
    fun finish(ctx: Context) { session?.post(Cmd.Finish) }

    /** Throws the recording away (files and anything already handed to the outbox). */
    fun discard(ctx: Context) { session?.post(Cmd.Discard) }

    fun clearIssue() { _issue.value = null }

    /**
     * A recording cut short by the death of the process (its journal is still there): its complete
     * segments become a voice note. Call on cold start; [start] and the service's restart also call it.
     */
    fun recover(ctx: Context) {
        synchronized(this) { if (session == null) recoverLocked(ctx.applicationContext) }
    }

    // ---- engine side ----

    internal fun dir(ctx: Context, id: String) = File(root(ctx), id.replace(Regex("[^A-Za-z0-9_-]"), "_"))

    internal fun publish(s: RecSession, st: RecState) {
        if (session === s) _state.value = st
    }

    internal fun report(issue: RecIssue?) { _issue.value = issue }

    /** Clears the current issue if it is one a working microphone answers. */
    internal fun clearTransient() {
        val k = _issue.value?.kind ?: return
        if (k == RecIssue.Kind.Interrupted || k == RecIssue.Kind.MicLost || k == RecIssue.Kind.MicBusy) _issue.value = null
    }

    internal fun ended(s: RecSession) = synchronized(this) {
        if (session === s) {
            session = null
            _state.value = RecState.IDLE
        }
    }

    internal fun fail(s: RecSession, issue: RecIssue) = synchronized(this) {
        if (session === s) {
            session = null
            _state.value = RecState.IDLE
            _issue.value = issue
        }
    }

    internal fun issue(ctx: Context, kind: RecIssue.Kind) = RecIssue(
        kind,
        ctx.getString(
            when (kind) {
                RecIssue.Kind.Permission -> R.string.rec_err_permission
                RecIssue.Kind.MicBusy -> R.string.rec_err_busy
                RecIssue.Kind.MicLost -> R.string.rec_err_lost
                RecIssue.Kind.Interrupted -> R.string.rec_interrupted
                RecIssue.Kind.Limit -> R.string.rec_limit
                RecIssue.Kind.Failed -> R.string.rec_err_failed
            },
        ),
    )

    /** Tests: back to a fresh process. */
    internal fun reset() = synchronized(this) {
        session = null
        _state.value = RecState.IDLE
        _issue.value = null
        hooks = RecorderHooks()
    }

    private fun root(ctx: Context) = File(ctx.noBackupFilesDir, "recorder")

    private fun recoverLocked(app: Context) {
        runCatching {
            val journal = RecorderJournal(app)
            val orphan = journal.read()
            if (orphan != null) {
                val dir = dir(app, orphan.id)
                // segments the journal counts are complete files; the one being written has no index
                // (no moov atom) and is lost
                for (i in 0 until orphan.segments) {
                    val f = File(dir, "$i.m4a")
                    if (f.exists()) hooks.out.segment(app, orphan.id, i, f)
                }
                dir.listFiles()?.forEach { f ->
                    val i = f.nameWithoutExtension.toIntOrNull()
                    if (i == null || i >= orphan.segments) f.delete()
                }
                if (orphan.segments > 0) hooks.out.finish(app, orphan.id, orphan.durationMs, orphan.segments)
                else hooks.out.discard(app, orphan.id)
                journal.clear()
                Log.i(TAG, "recovered recording ${orphan.id}: ${orphan.segments} segments")
            }
            // leftovers of old recordings (the outbox moves handed files out at once)
            val old = System.currentTimeMillis() - STALE_MS
            root(app).listFiles()?.forEach { d ->
                if (d.name != orphan?.id && d.lastModified() < old) d.deleteRecursively()
            }
        }.onFailure { Log.w(TAG, "recovery failed", it) }
    }
}

/** What the UI and the notification ask of a running recording; consumed in order by the engine thread. */
internal sealed interface Cmd {
    data object Pause : Cmd
    data object Resume : Cmd
    data object Finish : Cmd
    data object Discard : Cmd
    /** Another app silenced our capture (Android 10+). */
    data object Silenced : Cmd
    /** An AudioManager.AUDIOFOCUS_* change. */
    data class Focus(val change: Int) : Cmd
}

internal class RecSession(val id: String) {
    val commands = LinkedBlockingQueue<Cmd>()
    fun post(cmd: Cmd) { commands.offer(cmd) }
}
