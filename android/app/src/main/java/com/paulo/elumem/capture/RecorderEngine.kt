package com.paulo.elumem.capture

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.Process
import android.util.Log
import com.paulo.elumem.data.Outbox
import java.io.File
import java.util.concurrent.TimeUnit

/** Where finished audio goes: the outbox (tests record the calls instead). */
internal interface VoiceOut {
    fun segment(ctx: Context, recording: String, index: Int, file: File)
    fun finish(ctx: Context, recording: String, durationMs: Long, segments: Int)
    fun discard(ctx: Context, recording: String)
}

internal object OutboxVoiceOut : VoiceOut {
    const val MIME = "audio/mp4"
    override fun segment(ctx: Context, recording: String, index: Int, file: File) = Outbox.voiceSegment(ctx, recording, index, file, MIME)
    override fun finish(ctx: Context, recording: String, durationMs: Long, segments: Int) = Outbox.voiceFinish(ctx, recording, durationMs, segments)
    override fun discard(ctx: Context, recording: String) = Outbox.voiceDiscard(ctx, recording)
}

/** The recorder's moving parts, swappable in tests. */
internal class RecorderHooks(
    val input: (Context, onSilenced: () -> Unit) -> AudioInput? = { ctx, silenced -> AudioRecordInput.open(ctx, silenced) },
    val sinks: (dir: File, sampleRate: Int) -> SinkFactory = { dir, rate ->
        SinkFactory { i -> AacSegmentSink(File(dir, "$i.m4a"), rate) }
    },
    val out: VoiceOut = OutboxVoiceOut,
    val segmentMs: Long = 60_000,
    val capMs: Long = 3L * 3600 * 1000,
)

/**
 * One recording, on its own thread (urgent audio priority): reads the microphone (~30 reads/s), feeds
 * [RecorderCore] and runs the commands of its [RecSession] in order. Holds a partial wake lock while
 * recording (the screen may be off), audio focus while the recording lasts.
 */
internal class RecorderEngine(
    private val app: Context,
    private val session: RecSession,
    private val hooks: RecorderHooks,
    private val onEnded: () -> Unit,
) : Thread("elumem-recorder") {
    private val id = session.id
    private val journal = RecorderJournal(app)
    private val focus = Focus(app) { session.post(Cmd.Focus(it)) }
    private val wake: PowerManager.WakeLock? = app.getSystemService(PowerManager::class.java)
        ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "elumem:recorder")
        ?.apply { setReferenceCounted(false) }

    private var input: AudioInput? = null
    private var core: RecorderCore? = null
    /** Paused by a transient focus loss (a call): resume when focus comes back. */
    private var resumeOnGain = false

    override fun run() {
        runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO) }
        try {
            record()
        } catch (t: Throwable) {
            Log.e(TAG, "recording failed", t)
            salvage()
        } finally {
            runCatching { input?.release() }
            runCatching { focus.abandon() }
            awake(false)
            Recorder.ended(session)
            onEnded()
        }
    }

    private fun record() {
        val mic = try {
            hooks.input(app) { session.post(Cmd.Silenced) }
        } catch (e: SecurityException) {
            Recorder.report(Recorder.issue(app, RecIssue.Kind.Permission))
            return
        }
        if (mic == null) {
            Recorder.report(Recorder.issue(app, RecIssue.Kind.MicBusy))
            return
        }
        input = mic
        val rate = mic.sampleRate
        val dir = Recorder.dir(app, id).apply { mkdirs() }
        val c = RecorderCore(
            id = id,
            sampleRate = rate,
            segmentSamples = hooks.segmentMs * rate / 1000,
            capSamples = hooks.capMs * rate / 1000,
            sinks = hooks.sinks(dir, rate),
            onSegment = { i, file, samples ->
                journal.segments(i + 1, samples * 1000 / rate)
                hooks.out.segment(app, id, i, file)
            },
            publish = { Recorder.publish(session, it) },
        )
        focus.request()
        if (!mic.start()) {
            Recorder.report(Recorder.issue(app, RecIssue.Kind.MicBusy))
            dir.delete()
            return
        }
        journal.begin(id)
        core = c
        c.start()
        awake(true)

        val buf = ShortArray(maxOf(1, rate / 30)) // ~33 ms: the level meter's rate
        while (true) {
            val cmd = if (c.status == RecStatus.Recording) session.commands.poll()
            else session.commands.poll(250, TimeUnit.MILLISECONDS)
            if (cmd != null) {
                if (handle(c, cmd)) return
                continue
            }
            if (c.status != RecStatus.Recording) continue
            val n = mic.read(buf)
            if (n < 0) {
                Log.w(TAG, "mic read error $n")
                if (pause(c)) Recorder.report(Recorder.issue(app, RecIssue.Kind.MicLost))
                continue
            }
            if (c.feed(buf, n)) {
                Recorder.report(Recorder.issue(app, RecIssue.Kind.Limit))
                finish(c)
                return
            }
        }
    }

    /** True when the recording is over. */
    private fun handle(c: RecorderCore, cmd: Cmd): Boolean {
        when (cmd) {
            Cmd.Pause -> { resumeOnGain = false; pause(c) }
            Cmd.Resume -> { resumeOnGain = false; resume(c) }
            Cmd.Silenced -> if (pause(c)) {
                resumeOnGain = false
                Recorder.report(Recorder.issue(app, RecIssue.Kind.Interrupted))
            }
            is Cmd.Focus -> when (cmd.change) {
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS -> if (pause(c)) {
                    resumeOnGain = cmd.change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT
                    Recorder.report(Recorder.issue(app, RecIssue.Kind.Interrupted))
                }
                AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnGain && c.status == RecStatus.Paused) {
                    resumeOnGain = false
                    resume(c)
                }
                // ducking (a notification sound): nothing to do, we play nothing
            }
            Cmd.Finish -> { finish(c); return true }
            Cmd.Discard -> { discard(c); return true }
        }
        return false
    }

    private fun pause(c: RecorderCore): Boolean {
        if (c.status != RecStatus.Recording) return false
        input?.stop()
        c.pause()
        awake(false)
        return true
    }

    private fun resume(c: RecorderCore) {
        if (c.status != RecStatus.Paused) return
        focus.request()
        if (input?.start() != true) {
            Recorder.report(Recorder.issue(app, RecIssue.Kind.MicBusy))
            return
        }
        Recorder.clearTransient()
        c.resume()
        awake(true)
    }

    private fun finish(c: RecorderCore) {
        input?.stop()
        awake(false)
        c.finish()
        deliver(c)
        c.done()
    }

    private fun discard(c: RecorderCore) {
        input?.stop()
        awake(false)
        c.discard()
        hooks.out.discard(app, id)
        journal.clear()
    }

    /** The voice note, from the segments handed over; nothing heard at all = nothing to send. */
    private fun deliver(c: RecorderCore) {
        if (c.segments > 0) hooks.out.finish(app, id, c.handedMs, c.segments)
        else hooks.out.discard(app, id)
        journal.clear()
    }

    /** Something broke mid-way: keep what was already handed over. */
    private fun salvage() {
        runCatching { input?.stop() }
        val c = core
        runCatching {
            if (c != null) {
                c.abortSegment()
                deliver(c)
            }
        }.onFailure { Log.e(TAG, "salvage failed", it) }
        Recorder.report(Recorder.issue(app, RecIssue.Kind.Failed))
    }

    private fun awake(on: Boolean) {
        val w = wake ?: return
        runCatching {
            if (on && !w.isHeld) w.acquire(hooks.capMs + WAKE_SLACK_MS)
            else if (!on && w.isHeld) w.release()
        }
    }

    private companion object {
        const val TAG = "Elumem.RecEngine"
        const val WAKE_SLACK_MS = 10 * 60 * 1000L
    }
}

/** Audio focus for the length of the recording: a call or another app taking it pauses us. */
internal class Focus(app: Context, onChange: (Int) -> Unit) {
    private val am = app.getSystemService(AudioManager::class.java)
    private val request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        .setOnAudioFocusChangeListener({ onChange(it) }, Handler(Looper.getMainLooper()))
        .build()

    fun request() {
        runCatching { am?.requestAudioFocus(request) }
    }

    fun abandon() {
        runCatching { am?.abandonAudioFocusRequest(request) }
    }
}
