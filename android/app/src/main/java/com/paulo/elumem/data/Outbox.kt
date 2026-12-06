package com.paulo.elumem.data

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.paulo.elumem.R
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.completeWith
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The durable queue of everything the user says. Acts live in Room until the server accepts them, are
 * sent strictly in order by a WorkManager worker (network constraint, exponential backoff) and keep one
 * id for life, so a resend after a lost answer is never logged twice by the server.
 *
 * Voice: each recorded segment is transcribed as soon as possible, in order (the server's "voice" act,
 * each with its own stable id); once a finished recording's segments are all transcribed, the voice note
 * goes as a normal "say" ([VoiceNote.format]) in its place in the queue.
 */
object Outbox {
    private const val TAG = "Elumem.Outbox"
    private const val WORK = "elumem-outbox"
    private const val KEEP_RECORDINGS_MS = 2L * 24 * 3600 * 1000
    private val TRANSIENT = setOf(408, 421, 425, 429, 502, 503, 504, 507)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Every change runs here, one at a time, in call order (so two quick sends are queued in order). */
    private val ops = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    init {
        scope.launch {
            for (op in ops) runCatching { op() }.onFailure { Log.e(TAG, "outbox op failed", it) }
        }
    }

    /** Set while the worker runs and something new arrives: it then takes another pass before stopping. */
    private val dirty = AtomicBoolean(false)

    /** How the worker gets scheduled; tests swap it. */
    internal var schedule: suspend (Context) -> Unit = ::enqueueWork

    // ---- public API ----

    /** Queues a message (text and/or images). Images are copied into app storage first. Returns the act id. */
    fun sendText(ctx: Context, text: String, images: List<Uri> = emptyList()): String {
        val id = newId()
        val at = System.currentTimeMillis()
        later { put(ctx.applicationContext, id, text, images, at) }
        return id
    }

    /**
     * Like [sendText], but returns once the message (and its images) are safely in the queue. Use it where
     * the caller may go away right after (share sheet, notification reply). Re-using [id] is a no-op.
     */
    suspend fun enqueueText(ctx: Context, text: String, images: List<Uri> = emptyList(), id: String = newId()): String =
        serial { put(ctx.applicationContext, id, text, images, System.currentTimeMillis()); id }

    /** A finished piece of [recording]: the outbox takes ownership of [file] (moves it) and transcribes it. */
    fun voiceSegment(ctx: Context, recording: String, index: Int, file: File, mime: String) {
        val app = ctx.applicationContext
        later {
            val dao = dao(app)
            dao.insertRecording(RecordingRow(recording, System.currentTimeMillis()))
            if (dao.segment(recording, index) != null) {
                file.delete()
                return@later
            }
            val dest = File(voiceDir(app, recording), "$index.${extension(file, mime)}")
            dest.parentFile?.mkdirs()
            if (!file.renameTo(dest)) {
                file.copyTo(dest, overwrite = true)
                file.delete()
            }
            dao.insertSegment(SegmentRow(recording, index, dest.path, mime, newId()))
            kick(app)
        }
    }

    /** The recording ended: its voice note takes its place in the queue and is sent once fully transcribed. */
    fun voiceFinish(ctx: Context, recording: String, durationMs: Long, segments: Int) {
        val app = ctx.applicationContext
        later {
            val dao = dao(app)
            val now = System.currentTimeMillis()
            dao.insertRecording(RecordingRow(recording, now))
            dao.recording(recording)?.let { dao.updateRecording(it.copy(durationMs = durationMs, total = segments)) }
            if (dao.actFor(recording) == null) {
                dao.insertAct(ActRow(id = newId(), kind = "voice", text = null, recording = recording, createdAt = now))
            }
            assemble(app, recording)
            kick(app)
        }
    }

    /** Throws the recording away: its segments, transcripts and (unsent) voice note. */
    fun voiceDiscard(ctx: Context, recording: String) {
        val app = ctx.applicationContext
        later { dropRecording(app, recording) }
    }

    fun transcript(ctx: Context, recording: String): Flow<VoiceProgress> {
        val dao = dao(ctx)
        return combine(dao.recordingFlow(recording), dao.segmentsFlow(recording), dao.actForFlow(recording)) { r, segs, act ->
            VoiceProgress(
                text = segs.mapNotNull { it.text?.trim()?.ifEmpty { null } }.joinToString("\n\n"),
                done = segs.count { it.text != null },
                total = r?.total,
                error = act?.error ?: segs.firstNotNullOfOrNull { it.error },
            )
        }.distinctUntilChanged()
    }

    /** The queue, oldest first: what is still on its way, and what failed for good (with [PendingItem.error]). */
    fun pending(ctx: Context): Flow<List<PendingItem>> {
        val app = ctx.applicationContext
        val dao = dao(app)
        return dao.actsFlow().map { rows -> rows.map { item(app, dao, it) } }.distinctUntilChanged()
    }

    /** Tries a failed item again, as a new act (a refused id is answered from the server's record). Returns its new id. */
    suspend fun retry(ctx: Context, id: String): String? = serial {
        val app = ctx.applicationContext
        val dao = dao(app)
        val act = dao.act(id) ?: return@serial null
        act.recording?.let { rec ->
            for (s in dao.segments(rec)) if (s.error != null) dao.updateSegment(s.copy(error = null, attempts = 0, actId = newId()))
        }
        dao.deleteAct(id)
        val fresh = act.copy(seq = 0, id = newId(), attempts = 0, error = null, createdAt = System.currentTimeMillis())
        dao.insertAct(fresh)
        act.recording?.let { assemble(app, it) }
        kick(app)
        fresh.id
    }

    /** Drops an item from the queue (and its files). */
    suspend fun remove(ctx: Context, id: String) = serial {
        val app = ctx.applicationContext
        val act = dao(app).act(id) ?: return@serial
        dao(app).deleteAct(id)
        deleteImages(act)
        act.recording?.let { dropRecording(app, it) }
    }

    /** Makes sure the worker will run if anything is waiting (call when the chat socket joins, on foreground...). */
    fun kick(ctx: Context) {
        val app = ctx.applicationContext
        scope.launch {
            runCatching { if (dao(app).work() > 0) schedule(app) }.onFailure { Log.w(TAG, "kick failed", it) }
        }
    }

    // ---- internal ----

    internal enum class Drain { DONE, RETRY, STOP }

    /** Everything wiped (sign-out): the queue belongs to the account. */
    internal suspend fun clear(ctx: Context) = serial {
        val app = ctx.applicationContext
        runCatching { WorkManager.getInstance(app).cancelUniqueWork(WORK) }
        val dao = dao(app)
        dao.clearActs()
        dao.clearSegments()
        dao.clearRecordings()
        File(app.filesDir, "outbox").deleteRecursively()
    }

    /** Waits for every change queued so far (tests). */
    internal suspend fun settle() = serial { }

    /**
     * One worker pass: send ready acts in order; transcribe pending segments in order; stop when nothing is
     * left (DONE), on a transient failure (RETRY: WorkManager backs off) or when signed out (STOP).
     */
    internal suspend fun drain(ctx: Context): Drain {
        val app = ctx.applicationContext
        val dao = dao(app)
        purge(app)
        while (true) {
            dirty.set(false)
            if (Session.token(app) == null) return Drain.STOP
            val head = dao.head()
            if (head?.text != null) {
                send(app, head)?.let { return it }
                continue
            }
            val seg = dao.nextSegment()
            if (seg != null) {
                transcribe(app, seg)?.let { return it }
                continue
            }
            if (head != null && head.recording != null && assemble(app, head.recording)) continue
            if (dirty.get()) continue
            return Drain.DONE
        }
    }

    /** Sends one act; null = go on with the next, else how the pass ends. */
    private suspend fun send(app: Context, act: ActRow): Drain? {
        val dao = dao(app)
        try {
            Api.say(app, act.id, act.imageFiles().map(::File).filter { it.exists() }, act.text.orEmpty())
            dao.deleteAct(act.id)
            deleteImages(act)
            return null
        } catch (e: ApiError) {
            if (e.status == 401) return Drain.STOP
            if (e.status in TRANSIENT) {
                dao.updateAct(act.copy(attempts = act.attempts + 1))
                return Drain.RETRY
            }
            dao.updateAct(act.copy(attempts = act.attempts + 1, error = e.message ?: app.getString(R.string.err_server)))
            return null
        } catch (e: IOException) {
            dao.updateAct(act.copy(attempts = act.attempts + 1))
            return Drain.RETRY
        }
    }

    /** Transcribes one segment; null = go on, else how the pass ends. */
    private suspend fun transcribe(app: Context, seg: SegmentRow): Drain? {
        val dao = dao(app)
        val file = File(seg.path)
        if (!file.exists()) {
            dao.updateSegment(seg.copy(error = app.getString(R.string.voice_lost)))
            assemble(app, seg.recording)
            return null
        }
        try {
            val text = Api.transcribe(app, file, seg.mime, seg.actId)
            // discarded meanwhile? then the row is gone and this changes nothing
            if (dao.segment(seg.recording, seg.idx) != null) {
                dao.updateSegment(seg.copy(text = text, error = null))
                file.delete()
            }
        } catch (e: ApiError) {
            if (e.status == 401) return Drain.STOP
            // a 400 may be the transcriber failing once: a couple more tries before giving up on this piece
            if (e.status in TRANSIENT || (e.status == 400 && seg.attempts < 2)) {
                dao.updateSegment(seg.copy(attempts = seg.attempts + 1))
                return Drain.RETRY
            }
            dao.updateSegment(seg.copy(attempts = seg.attempts + 1, error = e.message ?: app.getString(R.string.err_server)))
        } catch (e: IOException) {
            dao.updateSegment(seg.copy(attempts = seg.attempts + 1))
            return Drain.RETRY
        }
        assemble(app, seg.recording)
        return null
    }

    /**
     * When a finished recording has no segment left to transcribe, its voice note gets its text. Pieces that
     * failed for good become a gap mark; if nothing at all was transcribed, the note fails. True if settled.
     */
    private suspend fun assemble(app: Context, recording: String): Boolean {
        val dao = dao(app)
        val rec = dao.recording(recording) ?: return false
        if (rec.total == null) return false
        val act = dao.actFor(recording) ?: return false
        if (act.text != null || act.error != null) return true
        val segs = dao.segments(recording)
        if (segs.any { it.text == null && it.error == null }) return false
        val heard = segs.filter { it.text != null && it.text.isNotBlank() }
        if (heard.isEmpty()) {
            val why = segs.firstNotNullOfOrNull { it.error } ?: app.getString(R.string.voice_no_words)
            dao.updateAct(act.copy(error = why))
            return true
        }
        val gap = app.getString(R.string.voice_gap)
        val transcript = segs.mapNotNull { s ->
            when {
                s.error != null -> gap
                s.text.isNullOrBlank() -> null
                else -> s.text.trim()
            }
        }.joinToString("\n\n")
        dao.updateAct(act.copy(text = VoiceNote.format(rec.durationMs ?: 0, transcript)))
        return true
    }

    private suspend fun put(app: Context, id: String, text: String, images: List<Uri>, at: Long) {
        val dao = dao(app)
        if (dao.act(id) != null) return
        val dir = File(File(app.filesDir, "outbox"), id)
        val files = images.mapIndexedNotNull { n, uri -> Images.copy(app, uri, dir, n) }
        val said = text.trim()
        if (said.isEmpty() && files.isEmpty()) {
            dir.deleteRecursively()
            return
        }
        dao.insertAct(ActRow(id = id, kind = "text", text = said, images = files.joinToString("\n") { it.path }, createdAt = at))
        kick(app)
    }

    private suspend fun item(app: Context, dao: OutboxDao, a: ActRow): PendingItem {
        val preview = when {
            a.kind == "voice" && a.text == null -> VoiceNote.format(a.recording?.let { dao.recording(it)?.durationMs } ?: 0, "")
            !a.text.isNullOrEmpty() -> a.text
            else -> a.imageFiles().size.let { n -> app.resources.getQuantityString(R.plurals.pending_images, n, n) }
        }
        return PendingItem(a.id, a.kind, preview, a.createdAt, a.error)
    }

    private suspend fun dropRecording(app: Context, recording: String) {
        val dao = dao(app)
        dao.actFor(recording)?.let { dao.deleteAct(it.id) }
        dao.deleteSegments(recording)
        dao.deleteRecording(recording)
        voiceDir(app, recording).deleteRecursively()
    }

    /** Recordings whose note is long gone (kept a while so [transcript] still answers). */
    private suspend fun purge(app: Context) = runCatching {
        val dao = dao(app)
        val old = System.currentTimeMillis() - KEEP_RECORDINGS_MS
        for (r in dao.recordings()) if (r.createdAt < old && r.total != null && dao.actFor(r.id) == null) dropRecording(app, r.id)
    }

    private fun deleteImages(act: ActRow) {
        val files = act.imageFiles().map(::File)
        files.forEach { it.delete() }
        files.mapNotNull { it.parentFile }.distinct().forEach { it.delete() }
    }

    private fun voiceDir(app: Context, recording: String) =
        File(File(File(app.filesDir, "outbox"), "voice"), recording.replace(Regex("[^A-Za-z0-9_-]"), "_"))

    private fun extension(file: File, mime: String): String =
        file.extension.ifEmpty { mime.substringAfter('/').substringBefore(';').ifEmpty { "bin" } }

    private fun dao(ctx: Context) = OutboxDb.get(ctx).dao()

    private fun newId() = UUID.randomUUID().toString()

    private fun later(op: suspend () -> Unit) {
        ops.trySend(op)
    }

    private suspend fun <T> serial(op: suspend () -> T): T {
        val done = CompletableDeferred<T>()
        ops.send { done.completeWith(runCatching { op() }) }
        return done.await()
    }

    /** One unique work: restarted at once when idle or backing off; queued behind when running. */
    private suspend fun enqueueWork(app: Context) {
        val wm = WorkManager.getInstance(app)
        val running = wm.getWorkInfosForUniqueWorkFlow(WORK).first().any { it.state == WorkInfo.State.RUNNING }
        if (running) dirty.set(true)
        val req = OneTimeWorkRequestBuilder<OutboxWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 10, TimeUnit.SECONDS)
            .build()
        wm.enqueueUniqueWork(WORK, if (running) ExistingWorkPolicy.APPEND_OR_REPLACE else ExistingWorkPolicy.REPLACE, req)
    }
}

/** Drains the outbox while there is network. */
class OutboxWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = when (Outbox.drain(applicationContext)) {
        Outbox.Drain.DONE, Outbox.Drain.STOP -> Result.success()
        Outbox.Drain.RETRY -> Result.retry()
    }
}
