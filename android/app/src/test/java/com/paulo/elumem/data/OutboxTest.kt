package com.paulo.elumem.data

import android.app.Application
import android.net.Uri
import com.paulo.elumem.R
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class OutboxTest {
    private lateinit var env: TestEnv
    private val ctx get() = env.ctx
    private val server get() = env.server

    @Before fun setUp() {
        env = TestEnv()
        env.signIn()
    }

    @After fun tearDown() = env.close()

    private fun ok(body: String = "{}") = MockResponse().setHeader("Content-Type", "application/json").setBody(body)
    private fun fail(code: Int, error: String) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody("""{"error":"$error"}""")
    private fun take(): RecordedRequest = server.takeRequest(5, TimeUnit.SECONDS)!!
    private fun RecordedRequest.act() = requestUrl!!.queryParameter("$")
    private fun RecordedRequest.id() = requestUrl!!.queryParameter("id")
    private fun RecordedRequest.text() = body.readUtf8()

    @Test fun sendsInOrderAndForgetsWhatWasAccepted() = runBlocking {
        val a = Outbox.sendText(ctx, "primeira")
        val b = Outbox.sendText(ctx, "  segunda  ")
        val c = Outbox.sendText(ctx, "terceira")
        Outbox.settle()
        assertEquals(listOf(a, b, c), Outbox.pending(ctx).first().map { it.id })
        assertEquals(listOf("primeira", "segunda", "terceira"), Outbox.pending(ctx).first().map { it.preview })
        assertTrue(env.scheduled > 0)

        repeat(3) { server.enqueue(ok()) }
        assertEquals(Outbox.Drain.DONE, Outbox.drain(ctx))
        val sent = List(3) { take() }
        assertEquals(listOf("say", "say", "say"), sent.map { it.act() })
        assertEquals(listOf(a, b, c), sent.map { it.id() })
        assertEquals(listOf("primeira", "segunda", "terceira"), sent.map { it.text() })
        assertEquals("Bearer tok-123", sent[0].getHeader("Authorization"))
        assertTrue(Outbox.pending(ctx).first().isEmpty())
    }

    @Test fun anIdIsQueuedOnceAndResentUnchanged() = runBlocking {
        val id = Outbox.enqueueText(ctx, "oi", id = "fixed-id")
        Outbox.enqueueText(ctx, "oi de novo", id = "fixed-id") // a double tap
        assertEquals(1, Outbox.pending(ctx).first().size)
        Outbox.enqueueText(ctx, "   ") // nothing to say
        assertEquals(1, Outbox.pending(ctx).first().size)

        // the network fails: kept, to retry later
        val real = Session.server(ctx)
        Session.setServer(ctx, "http://127.0.0.1:1")
        assertEquals(Outbox.Drain.RETRY, Outbox.drain(ctx))
        assertEquals(listOf(id), Outbox.pending(ctx).first().map { it.id })

        // too many requests: nothing was done, retry later with the same id
        Session.setServer(ctx, real)
        server.enqueue(fail(429, "Too many requests: wait a moment."))
        assertEquals(Outbox.Drain.RETRY, Outbox.drain(ctx))
        server.enqueue(ok())
        assertEquals(Outbox.Drain.DONE, Outbox.drain(ctx))
        assertEquals(listOf("fixed-id", "fixed-id"), List(2) { take().id() })
        assertTrue(Outbox.pending(ctx).first().isEmpty())
    }

    @Test fun aRefusalFailsThatItemOnly() = runBlocking {
        val bad = Outbox.enqueueText(ctx, "com imagem estranha")
        val good = Outbox.enqueueText(ctx, "depois")
        server.enqueue(fail(400, "Images are png, jpeg, gif or webp."))
        server.enqueue(ok())
        assertEquals(Outbox.Drain.DONE, Outbox.drain(ctx))
        assertEquals(listOf(bad, good), List(2) { take().id() })
        val left = Outbox.pending(ctx).first()
        assertEquals(1, left.size)
        assertEquals(bad, left[0].id)
        assertEquals("Images are png, jpeg, gif or webp.", left[0].error)

        // a retry is a new act (the refused id would be answered from the server's record)
        val again = Outbox.retry(ctx, bad)!!
        assertTrue(again != bad)
        server.enqueue(ok())
        assertEquals(Outbox.Drain.DONE, Outbox.drain(ctx))
        val r = take()
        assertEquals(again, r.id())
        assertEquals("com imagem estranha", r.text())
        assertTrue(Outbox.pending(ctx).first().isEmpty())
    }

    @Test fun removeDropsAnItem() = runBlocking {
        val id = Outbox.enqueueText(ctx, "esquece")
        Outbox.remove(ctx, id)
        assertTrue(Outbox.pending(ctx).first().isEmpty())
        assertEquals(Outbox.Drain.DONE, Outbox.drain(ctx))
        assertEquals(0, server.requestCount)
    }

    @Test fun imagesAreCopiedAndSentBeforeTheText() = runBlocking {
        // a 1x1 PNG header: sent as it is (no re-encoding for small PNGs)
        val png = byteArrayOf(
            0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 13, 10, 26, 10,
            0, 0, 0, 13, 'I'.code.toByte(), 'H'.code.toByte(), 'D'.code.toByte(), 'R'.code.toByte(),
            0, 0, 0, 1, 0, 0, 0, 1, 8, 6, 0, 0, 0,
        )
        val src = shared("shot", png)
        val id = Outbox.enqueueText(ctx, "veja", listOf(src))
        Shadows.shadowOf(ctx.contentResolver).registerInputStream(src, ByteArrayInputStream(ByteArray(0))) // the original may go away: the outbox has its own copy

        server.enqueue(ok())
        assertEquals(Outbox.Drain.DONE, Outbox.drain(ctx))
        val r = take()
        assertEquals(id, r.id())
        assertEquals(png.size.toString(), r.requestUrl!!.queryParameter("sizes"))
        assertArrayEquals(png + "veja".toByteArray(), r.body.readByteArray())
        assertTrue(File(ctx.filesDir, "outbox/$id").let { !it.exists() || it.list().isNullOrEmpty() })
    }

    @Test fun imageOnlyPreview() = runBlocking {
        // a GIF's header, 1×1: sent as it is
        val src = shared("a", "GIF89a".toByteArray() + byteArrayOf(1, 0, 1, 0, 0, 0))
        Outbox.enqueueText(ctx, "", listOf(src, src))
        assertEquals("2 imagens", Outbox.pending(ctx).first().single().preview)
    }

    @Test fun aFileUriOrAnOversizedImageIsNotCopied() = runBlocking {
        val own = File(ctx.filesDir, "secret.png").apply { writeBytes(byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte())) }
        assertNull(Images.copy(ctx, Uri.fromFile(own), File(ctx.cacheDir, "copy"), 0))
        val huge = Uri.parse("content://test/huge")
        Shadows.shadowOf(ctx.contentResolver).registerInputStreamSupplier(huge) { object : java.io.InputStream() { override fun read() = 0 } }
        assertNull(Images.copy(ctx, huge, File(ctx.cacheDir, "copy"), 1))
        // nothing left behind: not the oversized read, nor an image that can't be decoded
        val junk = shared("junk", "<svg xmlns='http://www.w3.org/2000/svg'/>".toByteArray())
        assertNull(Images.copy(ctx, junk, File(ctx.cacheDir, "copy"), 2))
        assertTrue(File(ctx.cacheDir, "copy").listFiles().isNullOrEmpty())
    }

    @Test fun aBigGifGoesAsItsFirstFrameNotAsIs() {
        // a GIF whose screen is over the server's 16 MP is never sent as it is (here it can't decode either: null)
        val big = shared("big", "GIF89a".toByteArray() + byteArrayOf(0, 0x20, 0, 0x20, 0, 0))
        val out = Images.copy(ctx, big, File(ctx.cacheDir, "gif"), 0)
        assertTrue(out == null || !out.name.endsWith(".gif"))
    }

    /** A content:// URI another app shares, serving [bytes] each time it is opened. */
    private fun shared(name: String, bytes: ByteArray): Uri {
        val uri = Uri.parse("content://test/$name")
        Shadows.shadowOf(ctx.contentResolver).registerInputStreamSupplier(uri) { ByteArrayInputStream(bytes) }
        return uri
    }

    @Test fun voiceNoteIsTranscribedInOrderThenSentInItsPlace() = runBlocking {
        val before = Outbox.enqueueText(ctx, "antes")
        Outbox.voiceSegment(ctx, "rec1", 0, seg("zero"), "audio/mp4")
        Outbox.voiceSegment(ctx, "rec1", 1, seg("um"), "audio/mp4")
        Outbox.voiceFinish(ctx, "rec1", 252_000, 2)
        val after = Outbox.sendText(ctx, "resuma a reunião")
        Outbox.settle()

        val queued = Outbox.pending(ctx).first()
        assertEquals(listOf("text", "voice", "text"), queued.map { it.kind })
        assertEquals("[Nota de voz · 4:12]\n\n", queued[1].preview)
        assertEquals(VoiceProgress("", 0, 2, null), Outbox.transcript(ctx, "rec1").first())

        server.enqueue(ok()) // say "antes"
        server.enqueue(ok("""{"text":"Primeira parte."}"""))
        server.enqueue(ok("""{"text":" Segunda parte. "}"""))
        server.enqueue(ok()) // say the voice note
        server.enqueue(ok()) // say "resuma a reunião"
        assertEquals(Outbox.Drain.DONE, Outbox.drain(ctx))

        val r = List(5) { take() }
        assertEquals(listOf("say", "voice", "voice", "say", "say"), r.map { it.act() })
        assertEquals(before, r[0].id())
        assertEquals("audio/mp4", r[1].requestUrl!!.queryParameter("type"))
        assertEquals("zero", r[1].text())
        assertEquals("um", r[2].text())
        assertEquals(queued[1].id, r[3].id())
        assertEquals(VoiceNote.format(252_000, "Primeira parte.\n\nSegunda parte."), r[3].text())
        assertEquals(after, r[4].id())
        assertEquals("resuma a reunião", r[4].text())

        assertEquals(VoiceProgress("Primeira parte.\n\nSegunda parte.", 2, 2, null), Outbox.transcript(ctx, "rec1").first())
        assertTrue(Outbox.pending(ctx).first().isEmpty())
        assertTrue(File(ctx.filesDir, "outbox/voice/rec1").list().isNullOrEmpty()) // audio dropped once transcribed
    }

    @Test fun segmentsAreTranscribedWhileStillRecording() = runBlocking {
        Outbox.voiceSegment(ctx, "rec2", 0, seg("a"), "audio/mp4")
        Outbox.settle()
        server.enqueue(ok("""{"text":"Começo."}"""))
        assertEquals(Outbox.Drain.DONE, Outbox.drain(ctx))
        assertEquals(VoiceProgress("Começo.", 1, null, null), Outbox.transcript(ctx, "rec2").first())
        assertTrue(Outbox.pending(ctx).first().isEmpty()) // no note until the recording ends
    }

    @Test fun aTranscriptionRetryKeepsTheSegmentId() = runBlocking {
        Outbox.voiceSegment(ctx, "rec3", 0, seg("a"), "audio/mp4")
        Outbox.voiceFinish(ctx, "rec3", 3_000, 1)
        Outbox.settle()
        server.enqueue(fail(503, "busy"))
        assertEquals(Outbox.Drain.RETRY, Outbox.drain(ctx))
        server.enqueue(ok("""{"text":"oi"}"""))
        server.enqueue(ok())
        assertEquals(Outbox.Drain.DONE, Outbox.drain(ctx))
        val r = List(3) { take() }
        assertEquals(r[0].id(), r[1].id())
        assertEquals(VoiceNote.format(3_000, "oi"), r[2].text())
    }

    @Test fun aLostPieceLeavesAGapAndAllLostFails() = runBlocking {
        Outbox.voiceSegment(ctx, "rec4", 0, seg("a"), "audio/mp4")
        Outbox.voiceSegment(ctx, "rec4", 1, seg("b"), "audio/mp4")
        Outbox.voiceFinish(ctx, "rec4", 600_000, 2)
        Outbox.settle()
        server.enqueue(ok("""{"text":"Parte boa."}"""))
        repeat(3) { server.enqueue(fail(400, "Transcription failed: bad audio")) }
        server.enqueue(ok())
        // 400 is retried twice (the transcriber may fail once), then that piece is given up
        assertEquals(Outbox.Drain.RETRY, Outbox.drain(ctx))
        assertEquals(Outbox.Drain.RETRY, Outbox.drain(ctx))
        assertEquals(Outbox.Drain.DONE, Outbox.drain(ctx))
        val r = List(5) { take() }
        assertEquals(VoiceNote.format(600_000, "Parte boa.\n\n" + ctx.getString(R.string.voice_gap)), r[4].text())

        Outbox.voiceSegment(ctx, "rec5", 0, seg("c"), "audio/mp4")
        Outbox.voiceFinish(ctx, "rec5", 1_000, 1)
        Outbox.settle()
        server.enqueue(ok("""{"text":"  "}"""))
        assertEquals(Outbox.Drain.DONE, Outbox.drain(ctx))
        take()
        val failed = Outbox.pending(ctx).first().single()
        assertEquals("voice", failed.kind)
        assertEquals(ctx.getString(R.string.voice_no_words), failed.error)
        assertEquals(ctx.getString(R.string.voice_no_words), Outbox.transcript(ctx, "rec5").first().error)
    }

    @Test fun discardThrowsTheRecordingAway() = runBlocking {
        Outbox.voiceSegment(ctx, "rec6", 0, seg("a"), "audio/mp4")
        Outbox.voiceFinish(ctx, "rec6", 1_000, 1)
        Outbox.voiceDiscard(ctx, "rec6")
        Outbox.settle()
        assertTrue(Outbox.pending(ctx).first().isEmpty())
        assertEquals(Outbox.Drain.DONE, Outbox.drain(ctx))
        assertEquals(0, server.requestCount)
        assertNull(File(ctx.filesDir, "outbox/voice/rec6").list())
    }

    @Test fun signedOutStopsAndClears() = runBlocking {
        Outbox.enqueueText(ctx, "oi")
        server.enqueue(MockResponse().setResponseCode(401).setBody("sign in first"))
        assertEquals(Outbox.Drain.STOP, Outbox.drain(ctx))
        withTimeout(5_000) { Session.account(ctx).first { it == null } }
        Outbox.settle()
        withTimeout(5_000) { Outbox.pending(ctx).first { it.isEmpty() } }
        assertNotNull(take())
        assertEquals(Outbox.Drain.STOP, Outbox.drain(ctx))
    }

    private var n = 0
    private fun seg(content: String) = File(ctx.cacheDir, "seg${n++}.m4a").apply { writeText(content) }
}
