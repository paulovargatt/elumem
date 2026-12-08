package com.paulo.elumem.senses

import android.app.Application
import android.app.Notification
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import com.paulo.elumem.data.Session
import com.paulo.elumem.data.TestEnv
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.long
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/**
 * What the phone overhears on WhatsApp: nothing until turned on, then every conversation with nothing to choose,
 * each line once, sent in batches, a loud group never pushing out a person's lines, and forgotten when turned off.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class HeardTest {
    private lateinit var env: TestEnv
    private val ctx get() = env.ctx
    private val server get() = env.server
    private val t0 = 1_800_000_000_000L

    @Before fun setUp() {
        env = TestEnv()
        env.signIn()
    }

    @After fun tearDown() = env.close()

    private fun ok() = MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody("""{"ok":true}""")
    private fun take(): RecordedRequest = server.takeRequest(5, TimeUnit.SECONDS) ?: error("no request came")
    private fun body(req: RecordedRequest) = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
    private fun ana(vararg lines: HeardLine) = HeardNote("5581@s.whatsapp.net", "Ana", false, lines.toList())
    private fun family(vararg lines: HeardLine) = HeardNote("1203@g.us", "Família", true, lines.toList())

    /** A conversation's notification as an app builds it. */
    private fun note(title: String?, group: Boolean, vararg lines: Triple<String?, String, Long>, category: String? = Notification.CATEGORY_MESSAGE, flags: Int = 0, shortcut: String? = "5581@s.whatsapp.net"): Notification {
        val style = NotificationCompat.MessagingStyle(Person.Builder().setName("Você").build())
        if (title != null) style.setConversationTitle(title)
        style.setGroupConversation(group)
        for ((who, text, at) in lines) style.addMessage(text, at, who?.let { Person.Builder().setName(it).build() })
        val b = NotificationCompat.Builder(ctx, "x").setSmallIcon(android.R.drawable.ic_dialog_info).setStyle(style)
        if (category != null) b.setCategory(category)
        if (shortcut != null) b.setShortcutId(shortcut)
        return b.build().also { it.flags = it.flags or flags }
    }

    @Test fun nothingIsTakenUntilTurnedOn() = runBlocking {
        Heard.take(ctx, ana(HeardLine("Ana", "Oi", t0)))
        assertFalse(Heard.on(ctx).value)
        assertEquals(0, Heard.waiting(ctx))
        assertTrue(Heard.send(ctx))
        assertEquals(0, server.requestCount)
        assertFalse(env.heardJob)
    }

    @Test fun aPersonsLinesWaitAndGoInOnePost() = runBlocking {
        Heard.set(ctx, true)
        assertEquals(0, server.requestCount)
        Heard.take(ctx, ana(HeardLine("Ana", "Mãe pediu pra você ligar pro encanador", t0)))
        // the notification repeats what it showed before, with one line more and the person's own answer
        Heard.take(ctx, ana(HeardLine("Ana", "Mãe pediu pra você ligar pro encanador", t0), HeardLine(null, "tá bom", t0 + 60_000), HeardLine("Ana", "🎤 Mensagem de voz (0:12)", t0 + 90_000)))
        assertEquals(3, Heard.waiting(ctx))
        assertTrue(env.heardJob)
        assertTrue(Heard.on(ctx).value)
        server.enqueue(ok())
        assertTrue(Heard.send(ctx))
        val req = take()
        assertEquals("/api/heard", req.path)
        assertEquals("Bearer tok-123", req.getHeader("Authorization"))
        val raw = req.body.readUtf8()
        val sent = Json.parseToJsonElement(raw).jsonObject["messages"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("Mãe pediu pra você ligar pro encanador", "tá bom", "🎤 Mensagem de voz (0:12)"), sent.map { it["text"]!!.jsonPrimitive.content })
        // names, words and times: the conversation's key never leaves the phone
        assertEquals(setOf("chat", "group", "from", "me", "text", "at"), sent[0].keys)
        assertEquals("Ana", sent[0]["chat"]!!.jsonPrimitive.content)
        assertEquals("Ana", sent[0]["from"]!!.jsonPrimitive.content)
        assertEquals(t0, sent[0]["at"]!!.jsonPrimitive.long)
        assertFalse(sent[0]["me"]!!.jsonPrimitive.boolean)
        assertTrue(sent[1]["me"]!!.jsonPrimitive.boolean)
        assertFalse(raw.contains("5581"))
        assertEquals(0, Heard.waiting(ctx))
        // nothing more to send: no request
        assertTrue(Heard.send(ctx))
        assertEquals(1, server.requestCount)
    }

    @Test fun everyConversationIsHeardWithNothingToChoose() = runBlocking {
        Heard.set(ctx, true)
        // a group, and someone who never wrote before: both taken, as they come
        Heard.take(ctx, family(HeardLine("Tio Zé", "Almoço domingo na vó", t0)))
        Heard.take(ctx, HeardNote("5511@s.whatsapp.net", "Cliente novo", false, listOf(HeardLine("Cliente novo", "Vocês entregam amanhã?", t0 + 1_000))))
        Heard.take(ctx, family(HeardLine("Tio Zé", "Almoço domingo na vó", t0), HeardLine("Vó Lia", "Tragam sobremesa", t0 + 2_000)))
        assertEquals(3, Heard.waiting(ctx))
        assertTrue(env.heardJob)
        server.enqueue(ok())
        assertTrue(Heard.send(ctx))
        val sent = body(take())["messages"]!!.jsonArray.map { it.jsonObject }
        assertEquals(listOf("Família" to true, "Cliente novo" to false, "Família" to true), sent.map { it["chat"]!!.jsonPrimitive.content to it["group"]!!.jsonPrimitive.boolean })
        assertEquals(listOf("Tio Zé", "Cliente novo", "Vó Lia"), sent.map { it["from"]!!.jsonPrimitive.content })
    }

    @Test fun aLostAnswerKeepsWhatWaitsAndManyLinesGoInBatches() = runBlocking {
        Heard.set(ctx, true)
        Heard.take(ctx, ana(*Array(120) { HeardLine("Ana", "m$it", t0 + it) }))
        assertEquals(120, Heard.waiting(ctx))
        server.enqueue(ok())
        server.enqueue(MockResponse().setResponseCode(503))
        assertFalse(Heard.send(ctx))
        assertEquals(50, body(take())["messages"]!!.jsonArray.size)
        take()
        assertEquals(70, Heard.waiting(ctx))
        server.enqueue(ok()); server.enqueue(ok())
        assertTrue(Heard.send(ctx))
        assertEquals("m50", body(take())["messages"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content)
        assertEquals(20, body(take())["messages"]!!.jsonArray.size)
        assertEquals(0, Heard.waiting(ctx))
    }

    @Test fun whatWaitsIsCapped() = runBlocking {
        Heard.set(ctx, true)
        repeat(4) { k -> Heard.take(ctx, ana(*Array(100) { HeardLine("Ana", "x".repeat(900), t0 + k * 100 + it) })) }
        assertEquals(Heard.QUEUE, Heard.waiting(ctx))
        server.enqueue(ok())
        Heard.send(ctx)
        assertEquals(Heard.TEXT, body(take())["messages"]!!.jsonArray[0].jsonObject["text"]!!.jsonPrimitive.content.length)
    }

    @Test fun aLoudGroupNeverPushesOutWhatWasWrittenToThePersonAlone() = runBlocking {
        Heard.set(ctx, true)
        Heard.take(ctx, ana(*Array(40) { HeardLine("Ana", "a$it", t0 + it) }))
        repeat(4) { k -> Heard.take(ctx, family(*Array(100) { HeardLine("Tio Zé", "g${k * 100 + it}", t0 + 1_000 + k * 100 + it) })) }
        assertEquals(Heard.QUEUE, Heard.waiting(ctx))
        repeat(6) { server.enqueue(ok()) }
        assertTrue(Heard.send(ctx))
        val sent = (1..6).flatMap { body(take())["messages"]!!.jsonArray.map { m -> m.jsonObject["text"]!!.jsonPrimitive.content } }
        // every one of Ana's, and the group's newest
        assertEquals((0 until 40).map { "a$it" }, sent.take(40))
        assertEquals(listOf("g140", "g399"), listOf(sent[40], sent.last()))
    }

    @Test fun turnedOffWhatWaitsGoesAndTheServerIsToldToForgetEvenIfItTakesTwoTries() = runBlocking {
        Heard.set(ctx, true)
        Heard.take(ctx, ana(HeardLine("Ana", "Oi", t0)))
        server.enqueue(MockResponse().setResponseCode(503))
        Heard.set(ctx, false)
        assertEquals(JsonNull, body(take())["messages"])
        assertEquals(0, Heard.waiting(ctx))
        assertFalse(Heard.on(ctx).value)
        // off: nothing more is taken
        Heard.take(ctx, ana(HeardLine("Ana", "Tá aí?", t0 + 1_000)))
        assertEquals(0, Heard.waiting(ctx))
        server.enqueue(ok())
        assertTrue(Heard.send(ctx))
        assertEquals(JsonNull, body(take())["messages"])
        assertTrue(Heard.send(ctx))
        assertEquals(2, server.requestCount)
    }

    @Test fun androidsAccessTakenAwayTurnsItOffAndForgets() = runBlocking {
        Heard.set(ctx, true)
        Heard.take(ctx, ana(HeardLine("Ana", "Oi", t0)))
        env.heardAllowed = false
        assertFalse(Heard.allowed(ctx))
        server.enqueue(ok())
        assertTrue(Heard.send(ctx))
        assertEquals(JsonNull, body(take())["messages"])
        assertFalse(Heard.on(ctx).value)
        assertEquals(1, server.requestCount)
    }

    @Test fun signedOutNothingIsSentAndTheChoiceGoes() = runBlocking {
        Heard.set(ctx, true)
        Heard.take(ctx, ana(HeardLine("Ana", "Oi", t0)))
        // signing out: the senses and WhatsApp forgotten on the server, then the logout
        repeat(3) { server.enqueue(MockResponse().setResponseCode(200).setBody("{}")) }
        Session.signOut(ctx)
        assertFalse(Heard.on(ctx).value)
        assertEquals(0, Heard.waiting(ctx))
        assertFalse(env.heardJob)
        val count = server.requestCount
        assertFalse(Heard.send(ctx))
        Heard.take(ctx, ana(HeardLine("Ana", "Tá aí?", t0 + 1_000)))
        assertEquals(0, Heard.waiting(ctx))
        assertEquals(count, server.requestCount)
    }

    @Test fun aConversationsNotificationIsReadAsNamesWordsAndTimes() {
        val one = Heard.read("com.whatsapp", "tag", note(null, false, Triple("Ana", "Chegou bem?", t0), Triple(null, "cheguei", t0 + 5), Triple("Ana", " 📷 Foto ", t0 + 9)), t0 + 10)!!
        assertEquals(HeardNote("5581@s.whatsapp.net", "Ana", false, listOf(HeardLine("Ana", "Chegou bem?", t0), HeardLine(null, "cheguei", t0 + 5), HeardLine("Ana", "📷 Foto", t0 + 9))), one)
        // a group: its own name without what WhatsApp adds, each line by who wrote it; no shortcut: the tag names it
        val group = Heard.read("com.whatsapp.w4b", "g-tag", note("Família (2 mensagens)", true, Triple("Tio Zé", "Almoço domingo", t0), Triple("Vó Lia", "Tragam sobremesa", t0 + 1), shortcut = null), t0 + 2)!!
        assertEquals(HeardNote("g-tag", "Família", true, listOf(HeardLine("Tio Zé", "Almoço domingo", t0), HeardLine("Vó Lia", "Tragam sobremesa", t0 + 1))), group)
        assertEquals("Família", Heard.clean("Família (3 novas mensagens): Tio Zé"))
        assertEquals("Ana (irmã)", Heard.clean("Ana (irmã)"))
    }

    @Test fun whatIsNotAConversationIsNotRead() {
        val lines = arrayOf(Triple<String?, String, Long>("Ana", "Oi", t0))
        // another app's, however it looks
        assertNull(Heard.read("org.telegram.messenger", "t", note(null, false, *lines), t0))
        assertNull(Heard.read("com.paulo.elumem", "t", note(null, false, *lines), t0))
        // WhatsApp's own that are no conversation: the summary of several, something going on, a call
        assertNull(Heard.read("com.whatsapp", "t", note(null, false, *lines, flags = Notification.FLAG_GROUP_SUMMARY), t0))
        assertNull(Heard.read("com.whatsapp", "t", note(null, false, *lines, flags = Notification.FLAG_ONGOING_EVENT), t0))
        assertNull(Heard.read("com.whatsapp", "t", note(null, false, *lines, category = Notification.CATEGORY_CALL), t0))
        // one with no conversation in it and no word that it is a message
        val plain = NotificationCompat.Builder(ctx, "x").setSmallIcon(android.R.drawable.ic_dialog_info).setContentTitle("WhatsApp").setContentText("Verificando novas mensagens").build()
        assertNull(Heard.read("com.whatsapp", "t", plain, t0))
        // an old-style message, by its title and text
        val old = NotificationCompat.Builder(ctx, "x").setSmallIcon(android.R.drawable.ic_dialog_info).setCategory(Notification.CATEGORY_MESSAGE).setContentTitle("Ana").setContentText("Oi").build()
        assertEquals(HeardNote("t", "Ana", false, listOf(HeardLine("Ana", "Oi", t0))), Heard.read("com.whatsapp", "t", old, t0))
    }
}
