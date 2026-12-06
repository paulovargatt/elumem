package com.paulo.elumem.capture

import android.Manifest
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.paulo.elumem.push.Notifications
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.File
import java.io.FileOutputStream
import java.util.Collections

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class RecorderServiceTest {
    /** A microphone fed by the test: samples carry a running counter. */
    private class FakeInput(override val sampleRate: Int = 1000) : AudioInput {
        private val pending = ArrayDeque<Short>()
        private var next = 0
        @Volatile var startOk = true
        @Volatile var running = false
        @Volatile var failRead = false
        @Volatile var released = false
        val pushed = Collections.synchronizedList(ArrayList<Short>())

        fun push(n: Int) = synchronized(pending) {
            repeat(n) {
                val v = (next++ % 30000).toShort()
                pending.addLast(v)
                pushed += v
            }
        }

        fun backlog() = synchronized(pending) { pending.size }

        override fun start(): Boolean { running = startOk; return startOk }
        override fun stop() { running = false }
        override fun release() { running = false; released = true }
        override fun read(buf: ShortArray): Int {
            if (failRead) { failRead = false; return -3 }
            val n = synchronized(pending) {
                var i = 0
                while (i < buf.size && pending.isNotEmpty()) buf[i++] = pending.removeFirst()
                i
            }
            if (n == 0) Thread.sleep(2)
            return n
        }
    }

    /** Raw 16-bit samples per segment, so the test can read back exactly what was recorded. */
    private class RawSink(val file: File) : SegmentSink {
        private val out = DataOutputStream(BufferedOutputStream(FileOutputStream(file)))
        override fun write(pcm: ShortArray, offset: Int, length: Int) {
            for (i in offset until offset + length) out.writeShort(pcm[i].toInt())
        }
        override fun close(): File { out.close(); return file }
        override fun abort() { out.close(); file.delete() }
    }

    private class FakeOut : VoiceOut {
        val events: MutableList<String> = Collections.synchronizedList(ArrayList())
        val files: MutableList<File> = Collections.synchronizedList(ArrayList())
        override fun segment(ctx: Context, recording: String, index: Int, file: File) {
            events += "segment:$index"
            files += file
        }
        override fun finish(ctx: Context, recording: String, durationMs: Long, segments: Int) { events += "finish:$durationMs:$segments" }
        override fun discard(ctx: Context, recording: String) { events += "discard" }
    }

    private val ctx: Application = RuntimeEnvironment.getApplication()
    private lateinit var input: FakeInput
    private lateinit var out: FakeOut
    private var silenced: (() -> Unit)? = null
    private var micFactory: () -> AudioInput? = { input }
    private var controller: ServiceController<RecorderService>? = null

    @Before fun setUp() {
        Recorder.reset()
        input = FakeInput()
        out = FakeOut()
        hooks()
        shadowOf(ctx).grantPermissions(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
        Notifications.createChannels(ctx)
        RecorderJournal(ctx).clear()
    }

    @After fun tearDown() {
        Recorder.session?.post(Cmd.Discard)
        runCatching { await("engine end") { Recorder.session == null } }
        runCatching { controller?.destroy() }
        Recorder.reset()
    }

    private fun hooks(capMs: Long = 60_000) {
        Recorder.hooks = RecorderHooks(
            input = { _, s -> silenced = s; micFactory() },
            sinks = { dir, _ -> SinkFactory { i -> RawSink(File(dir.apply { mkdirs() }, "$i.raw")) } },
            out = out,
            segmentMs = 1000,
            capMs = capMs,
        )
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun await(what: String, timeoutMs: Long = 5000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + timeoutMs
        while (!cond()) {
            idle()
            if (System.currentTimeMillis() > end) fail("timed out waiting for $what (state ${Recorder.state.value}, events ${out.events})")
            Thread.sleep(3)
        }
        idle()
    }

    private val state get() = Recorder.state.value
    private val service get() = controller!!.get()

    /** Recorder.start, then the service the way Android would run it. */
    private fun startRecording() {
        Recorder.start(ctx)
        val intent = shadowOf(ctx).nextStartedService
        assertNotNull("Recorder.start starts the service", intent)
        assertEquals(RecorderService.ACTION_START, intent.action)
        controller = Robolectric.buildService(RecorderService::class.java, intent).create().startCommand(0, 1)
    }

    private fun startAndWait() {
        startRecording()
        await("recording") { state.status == RecStatus.Recording && input.running }
    }

    private fun feed(n: Int) {
        val target = state.elapsedMs + n
        input.push(n)
        await("$n samples consumed") { input.backlog() == 0 && state.elapsedMs == target }
    }

    private fun readSamples(files: List<File>): List<Short> = files.flatMap { f ->
        val got = ArrayList<Short>()
        DataInputStream(f.inputStream().buffered()).use { s ->
            try { while (true) got += s.readShort() } catch (_: EOFException) {}
        }
        got
    }

    private fun posted(): Notification? =
        shadowOf(ctx.getSystemService(NotificationManager::class.java)).getNotification(RecorderService.NOTIFICATION_ID)

    private fun Notification.actionTitles() = actions?.map { it.title.toString() } ?: emptyList()

    @Test fun recordsPausesResumesAndFinishesGapless() {
        startAndWait()
        val id = state.id!!
        val fg = shadowOf(service).lastForegroundNotification
        assertEquals(Notifications.CHANNEL_RECORDING, fg.channelId)
        assertEquals(listOf("Pausar", "Concluir"), fg.actionTitles())
        assertTrue(fg.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(fg.extras.getBoolean(NotificationCompat.EXTRA_SHOW_CHRONOMETER))
        await("wake lock while recording") { ShadowPowerManager.getLatestWakeLock()?.isHeld == true }

        feed(2500)
        // two complete segments handed over while still recording
        assertEquals(listOf("segment:0", "segment:1"), out.events.toList())
        assertEquals(2, state.segments)
        assertEquals(RecordingJournalEntry(id, 2, 2000), RecorderJournal(ctx).read()?.let { RecordingJournalEntry(it.id, it.segments, it.durationMs) })

        Recorder.pause(ctx)
        await("paused") { state.status == RecStatus.Paused }
        assertFalse(input.running)
        assertEquals(0f, state.level)
        assertFalse("no wake lock while paused", ShadowPowerManager.getLatestWakeLock()!!.isHeld)
        assertEquals(listOf("Retomar", "Concluir"), posted()!!.actionTitles())
        Thread.sleep(50)
        assertEquals(2500L, state.elapsedMs)

        Recorder.resume(ctx)
        await("resumed") { state.status == RecStatus.Recording && input.running }
        feed(300)
        assertEquals(2800L, state.elapsedMs)

        Recorder.finish(ctx)
        await("idle") { state.status == RecStatus.Idle }
        assertEquals(listOf("segment:0", "segment:1", "segment:2", "finish:2800:3"), out.events.toList())
        assertEquals(input.pushed.toList(), readSamples(out.files.toList()))
        assertNull(RecorderJournal(ctx).read())
        assertTrue(input.released)
        assertNull(Recorder.session)
        assertNull(Recorder.issue.value)
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertTrue(shadowOf(service).isForegroundStopped)
    }

    private data class RecordingJournalEntry(val id: String, val segments: Int, val ms: Long)

    @Test fun notificationActionsDriveTheRecording() {
        startAndWait()
        val pause = shadowOf(service).lastForegroundNotification.actions[0].actionIntent
        val intent = shadowOf(pause).savedIntent
        assertEquals(RecorderService.ACTION_PAUSE, intent.action)
        controller!!.withIntent(intent).startCommand(0, 2)
        await("paused") { state.status == RecStatus.Paused }
        val resume = shadowOf(posted()!!.actions[0].actionIntent).savedIntent
        assertEquals(RecorderService.ACTION_RESUME, resume.action)
        controller!!.withIntent(resume).startCommand(0, 3)
        await("resumed") { state.status == RecStatus.Recording }
        feed(400)
        val finish = shadowOf(posted()!!.actions[1].actionIntent).savedIntent
        assertEquals(RecorderService.ACTION_FINISH, finish.action)
        controller!!.withIntent(finish).startCommand(0, 4)
        await("idle") { state.status == RecStatus.Idle }
        assertEquals(listOf("segment:0", "finish:400:1"), out.events.toList())
    }

    @Test fun discardDropsEverything() {
        startAndWait()
        feed(1500)
        val dir = Recorder.dir(ctx, state.id!!)
        assertTrue(File(dir, "1.raw").exists())
        Recorder.discard(ctx)
        await("idle") { state.status == RecStatus.Idle }
        assertEquals(listOf("segment:0", "discard"), out.events.toList())
        assertFalse("the open segment is deleted", File(dir, "1.raw").exists())
        assertNull(RecorderJournal(ctx).read())
    }

    @Test fun signingOutDiscardsTheRecordingGoingOn() {
        startAndWait()
        feed(1500)
        // a sign-out (or a revoked session) mid-recording: nothing may reach the next account to sign in
        kotlinx.coroutines.runBlocking { com.paulo.elumem.data.Session.clear(ctx) }
        await("idle") { state.status == RecStatus.Idle }
        assertEquals(listOf("segment:0", "discard"), out.events.toList())
        assertNull(RecorderJournal(ctx).read())
        com.paulo.elumem.data.OutboxDb.use(null)
        com.paulo.elumem.data.Session.reset()
    }

    @Test fun finishingWithNothingRecordedSendsNothing() {
        startAndWait()
        Recorder.finish(ctx)
        await("idle") { state.status == RecStatus.Idle }
        assertEquals(listOf("discard"), out.events.toList())
    }

    @Test fun missingPermissionIsAClearIssue() {
        shadowOf(ctx).denyPermissions(Manifest.permission.RECORD_AUDIO)
        Recorder.start(ctx)
        assertEquals(RecIssue.Kind.Permission, Recorder.issue.value?.kind)
        assertTrue(Recorder.issue.value!!.message.contains("microfone"))
        assertEquals(RecState.IDLE, state)
        assertNull(shadowOf(ctx).nextStartedService)
    }

    @Test fun busyMicIsAClearIssue() {
        input.startOk = false
        startRecording()
        await("idle") { Recorder.session == null }
        assertEquals(RecStatus.Idle, state.status)
        assertEquals(RecIssue.Kind.MicBusy, Recorder.issue.value?.kind)
        assertTrue(out.events.isEmpty())
        assertTrue(shadowOf(service).isStoppedBySelf)

        // and starting again clears it
        input.startOk = true
        controller!!.destroy()
        startAndWait()
        assertNull(Recorder.issue.value)
    }

    @Test fun noMicAtAllOrNoPermissionInTheEngine() {
        micFactory = { null }
        startRecording()
        await("idle") { Recorder.session == null }
        assertEquals(RecIssue.Kind.MicBusy, Recorder.issue.value?.kind)
        controller!!.destroy()

        micFactory = { throw SecurityException("no") }
        startRecording()
        await("idle") { Recorder.session == null }
        assertEquals(RecIssue.Kind.Permission, Recorder.issue.value?.kind)
    }

    @Test fun transientFocusLossPausesAndComesBack() {
        startAndWait()
        feed(100)
        val s = Recorder.session!!
        s.post(Cmd.Focus(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK))
        Thread.sleep(50)
        assertEquals(RecStatus.Recording, state.status)

        s.post(Cmd.Focus(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)) // a call rings
        await("paused") { state.status == RecStatus.Paused }
        assertEquals(RecIssue.Kind.Interrupted, Recorder.issue.value?.kind)
        await("notification says why") { posted()?.extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString() == Recorder.issue.value?.message }

        s.post(Cmd.Focus(AudioManager.AUDIOFOCUS_GAIN)) // the call ended
        await("resumed") { state.status == RecStatus.Recording && input.running }
        assertNull(Recorder.issue.value)
        feed(100)
        assertEquals(200L, state.elapsedMs)
    }

    @Test fun permanentFocusLossStaysPaused() {
        startAndWait()
        val s = Recorder.session!!
        s.post(Cmd.Focus(AudioManager.AUDIOFOCUS_LOSS))
        await("paused") { state.status == RecStatus.Paused }
        s.post(Cmd.Focus(AudioManager.AUDIOFOCUS_GAIN))
        Thread.sleep(100)
        assertEquals(RecStatus.Paused, state.status)
        Recorder.resume(ctx)
        await("resumed") { state.status == RecStatus.Recording }
    }

    @Test fun userPauseIsNotUndoneByFocusGain() {
        startAndWait()
        val s = Recorder.session!!
        s.post(Cmd.Focus(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT))
        await("paused") { state.status == RecStatus.Paused }
        Recorder.pause(ctx) // the user means it
        s.post(Cmd.Focus(AudioManager.AUDIOFOCUS_GAIN))
        Thread.sleep(100)
        assertEquals(RecStatus.Paused, state.status)
    }

    @Test fun silencedMicPauses() {
        startAndWait()
        silenced!!.invoke()
        await("paused") { state.status == RecStatus.Paused }
        assertEquals(RecIssue.Kind.Interrupted, Recorder.issue.value?.kind)
    }

    @Test fun readErrorPausesWithAnIssue() {
        startAndWait()
        feed(200)
        input.failRead = true
        await("paused") { state.status == RecStatus.Paused }
        assertEquals(RecIssue.Kind.MicLost, Recorder.issue.value?.kind)
        Recorder.resume(ctx)
        await("resumed") { state.status == RecStatus.Recording }
        assertNull(Recorder.issue.value)
        feed(100)
        Recorder.finish(ctx)
        await("idle") { state.status == RecStatus.Idle }
        assertEquals(listOf("segment:0", "finish:300:1"), out.events.toList())
    }

    @Test fun resumeWithABusyMicStaysPaused() {
        startAndWait()
        Recorder.pause(ctx)
        await("paused") { state.status == RecStatus.Paused }
        input.startOk = false
        Recorder.resume(ctx)
        await("issue") { Recorder.issue.value?.kind == RecIssue.Kind.MicBusy }
        assertEquals(RecStatus.Paused, state.status)
    }

    @Test fun capConcludesTheRecording() {
        hooks(capMs = 2500)
        startAndWait()
        input.push(3000)
        await("idle") { state.status == RecStatus.Idle }
        assertEquals(RecIssue.Kind.Limit, Recorder.issue.value?.kind)
        assertEquals(listOf("segment:0", "segment:1", "segment:2", "finish:2500:3"), out.events.toList())
        assertEquals(input.pushed.take(2500), readSamples(out.files.toList()))
    }

    @Test fun commandsWhenIdleAreIgnored() {
        Recorder.pause(ctx)
        Recorder.resume(ctx)
        Recorder.finish(ctx)
        Recorder.discard(ctx)
        assertEquals(RecState.IDLE, state)
        assertTrue(out.events.isEmpty())
    }

    @Test fun secondStartIsANoOp() {
        startAndWait()
        val id = state.id
        Recorder.start(ctx)
        assertNull(shadowOf(ctx).nextStartedService)
        assertEquals(id, state.id)
    }

    @Test fun stoppingTheServiceKeepsTheRecording() {
        startAndWait()
        feed(1200)
        controller!!.destroy()
        await("idle") { state.status == RecStatus.Idle }
        assertEquals(listOf("segment:0", "segment:1", "finish:1200:2"), out.events.toList())
        controller = null
    }

    @Test fun recoversARecordingCutByProcessDeath() {
        val journal = RecorderJournal(ctx)
        journal.begin("old")
        journal.segments(2, 120_000)
        val dir = Recorder.dir(ctx, "old").apply { mkdirs() }
        File(dir, "0.m4a").writeText("a") // already moved by the outbox? then it is simply not here
        File(dir, "1.m4a").writeText("b")
        File(dir, "2.m4a").writeText("partial")
        Recorder.recover(ctx)
        assertEquals(listOf("segment:0", "segment:1", "finish:120000:2"), out.events.toList())
        assertFalse(File(dir, "2.m4a").exists())
        assertNull(journal.read())

        Recorder.recover(ctx) // once only
        assertEquals(3, out.events.size)
    }

    @Test fun recoveryWithoutCompleteSegmentsDiscards() {
        RecorderJournal(ctx).begin("short")
        Recorder.recover(ctx)
        assertEquals(listOf("discard"), out.events.toList())
    }

    @Test fun restartedServiceRecoversAndStops() {
        val journal = RecorderJournal(ctx)
        journal.begin("old")
        journal.segments(1, 60_000)
        val c = Robolectric.buildService(RecorderService::class.java).create().startCommand(0, 1)
        assertEquals(listOf("finish:60000:1"), out.events.toList())
        assertTrue(shadowOf(c.get()).isStoppedBySelf)
        c.destroy()
    }

    @Test fun startRecoversAnOrphanFirst() {
        RecorderJournal(ctx).apply { begin("old"); segments(1, 60_000) }
        startAndWait()
        assertEquals(listOf("finish:60000:1"), out.events.toList())
        assertEquals(state.id, Recorder.session?.id)
    }
}
