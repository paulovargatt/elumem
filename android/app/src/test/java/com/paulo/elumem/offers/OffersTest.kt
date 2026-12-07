package com.paulo.elumem.offers

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import com.paulo.elumem.MainActivity
import com.paulo.elumem.chat.Calls
import com.paulo.elumem.chat.ChatTexts
import com.paulo.elumem.chat.Translate
import com.paulo.elumem.data.AppState
import com.paulo.elumem.data.Offer
import com.paulo.elumem.data.OfferOption
import com.paulo.elumem.data.OfferTap
import com.paulo.elumem.data.Session
import com.paulo.elumem.data.TestEnv
import com.paulo.elumem.push.ElumemMessagingService
import com.paulo.elumem.push.Notifications
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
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
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit

/** What Elumem offers to schedule: shown once, answered by a tap, and the server told what the tap was. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class OffersTest {
    private lateinit var env: TestEnv
    private val ctx get() = env.ctx
    private val server get() = env.server

    private val zone = ZoneId.of("America/Sao_Paulo")
    private fun at(day: Int, h: Int, m: Int) = LocalDateTime.of(2026, 12, day, h, m).atZone(zone).toInstant().toEpochMilli()
    private val now = at(7, 10, 0) // a Monday

    private val remind = """{"id":1,"kind":"remind","text":"Comprar ração para o Thor","where":"","days":[],"until":${at(9, 9, 0)},"options":[{"n":0,"at":${at(12, 9, 0)},"all_day":false},{"n":1,"at":${at(7, 19, 0)},"all_day":false}]}"""
    private val alarm = """{"id":2,"kind":"alarm","text":"Acordar para a prova","where":"","days":[1,3],"until":${at(9, 9, 0)},"options":[{"n":0,"hour":6,"minute":30}]}"""

    @Before fun setUp() {
        env = TestEnv()
        env.signIn()
        shadowOf(ctx).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        Notifications.createChannels(ctx)
        AppState.chatOnScreen.value = false
        AppState.fore.value = false
    }

    @After fun tearDown() {
        AppState.chatOnScreen.value = false
        AppState.fore.value = false
        env.close()
    }

    private fun json(code: Int, body: String) = MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)
    private fun list(vararg items: String) = json(200, """{"offers":[${items.joinToString(",")}]}""")
    private fun take(): RecordedRequest = server.takeRequest(5, TimeUnit.SECONDS) ?: error("no request came")
    private fun body(req: RecordedRequest) = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
    private fun shown() = ctx.getSystemService(NotificationManager::class.java).activeNotifications.toList()
    private fun fetch(vararg items: String) = runBlocking {
        server.enqueue(list(*items))
        assertTrue(Offers.sync(ctx))
        assertEquals("/api/offers", take().path)
    }

    /** A push of an offer, as the server's Push.ts sends it in its "data" style. */
    private fun push(id: Long = 5) = mapOf(
        "type" to "offer", "title" to "Sugestão de lembrete", "body" to "Ligar para o contador", "at" to "$now",
        "oid" to "$id", "kind" to "remind", "where" to "", "days" to "", "until" to "${System.currentTimeMillis() + 3_600_000}",
        "opts" to """[{"n":0,"at":${at(8, 9, 0)},"all_day":false},{"n":1,"at":${at(8, 14, 0)},"all_day":false}]""",
    )

    @Test fun whatWaitsIsListed() {
        fetch(remind, alarm)
        val open = Offers.open.value
        assertEquals(listOf(1L, 2L), open.map { it.id })
        assertEquals("Comprar ração para o Thor", open[0].text)
        assertEquals(listOf(0, 1), open[0].options.map { it.n })
        assertEquals(6 to 30, open[1].options[0].hour to open[1].options[0].minute)
        assertEquals(listOf(1, 3), open[1].days)
    }

    @Test fun signedOutOrNoServerKeepsWhatWasThere() = runBlocking {
        fetch(remind)
        server.enqueue(json(503, "{}"))
        assertFalse(Offers.sync(ctx))
        take()
        assertEquals(1, Offers.open.value.size)
        Session.clear(ctx)
        assertFalse(Offers.sync(ctx))
        assertEquals(0, server.requestCount - 2)
        assertTrue(Offers.open.value.isEmpty()) // signing out forgot them
    }

    @Test fun aTapSchedulesIt() = runBlocking {
        fetch(remind, alarm)
        server.enqueue(json(200, """{"ok":true,"kind":"remind"}"""))
        assertEquals(OfferTap.Done("remind"), Offers.take(ctx, 1, 1))
        val req = take()
        assertEquals("/api/offers/take", req.path)
        assertEquals("Bearer tok-123", req.getHeader("Authorization"))
        val sent = body(req)
        assertEquals(1L, sent["id"]!!.jsonPrimitive.long)
        assertEquals(1, sent["pick"]!!.jsonPrimitive.int)
        // it left the screen, the other stays; the reminder it made is fetched, and the phone looks for work
        assertEquals(listOf(2L), Offers.open.value.map { it.id })
        assertEquals(1, env.kicked)
        assertEquals(1, env.handsKicked)
        assertEquals(listOf("Pronto, lembrete marcado."), env.offerSaid)
        // a list that left the server before the tap doesn't bring it back
        fetch(remind, alarm)
        assertEquals(listOf(2L), Offers.open.value.map { it.id })
    }

    @Test fun aTapTooLateIsSaidInTheServersWords() = runBlocking {
        fetch(remind)
        server.enqueue(json(409, """{"error":"Esse horário já passou."}"""))
        assertEquals(OfferTap.Gone("Esse horário já passou."), Offers.take(ctx, 1, 0))
        assertTrue(Offers.open.value.isEmpty())
        assertEquals(listOf("Esse horário já passou."), env.offerSaid)
        assertEquals(0, env.kicked)
    }

    @Test fun withNoServerTheOfferStaysToBeTappedAgain() = runBlocking {
        fetch(remind)
        server.enqueue(json(503, "{}"))
        assertEquals(OfferTap.Offline, Offers.take(ctx, 1, 0))
        assertEquals(1, Offers.open.value.size)
        assertEquals(listOf("Sem conexão agora. Toque de novo daqui a pouco."), env.offerSaid)
    }

    @Test fun inTheChatTheOutcomeIsSaidThere() = runBlocking {
        AppState.fore.value = true
        AppState.chatOnScreen.value = true
        fetch(alarm)
        server.enqueue(json(200, """{"ok":true,"kind":"alarm"}"""))
        Offers.take(ctx, 2, 0)
        assertTrue(env.offerSaid.isEmpty()) // the chat's own toast says it (Offers.notices)
    }

    @Test fun aRefusalIsGoneAtOnceAndToldUntilHeard() = runBlocking {
        fetch(remind, alarm)
        server.enqueue(json(503, "{}"))
        Offers.refuse(ctx, 1)
        assertEquals("/api/offers/refuse", take().path)
        assertEquals(listOf(2L), Offers.open.value.map { it.id })
        // the next fetch tells it again, then lists; the server still had it open when it answered
        server.enqueue(json(200, """{"ok":true}"""))
        server.enqueue(list(remind, alarm))
        assertTrue(Offers.sync(ctx))
        val again = take()
        assertEquals("/api/offers/refuse", again.path)
        assertEquals(1L, body(again)["id"]!!.jsonPrimitive.long)
        assertEquals("/api/offers", take().path)
        assertEquals(listOf(2L), Offers.open.value.map { it.id })
        // heard: not told a third time
        server.enqueue(list(alarm))
        assertTrue(Offers.sync(ctx))
        assertEquals("/api/offers", take().path)
    }

    @Test fun writingInsteadOfTappingClosesThem() {
        fetch(remind)
        Notifications.showOffer(ctx, Offers.open.value[0], "Sugestão de lembrete")
        assertEquals(1, shown().size)
        Offers.wrote(ctx)
        assertTrue(Offers.open.value.isEmpty())
        assertTrue(shown().isEmpty())
    }

    @Test fun aTimeInWords() {
        val o = Offer(1, "remind", "x")
        fun say(at: Long, allDay: Boolean = false, kind: Offer = o) = Offers.label(ctx, kind, OfferOption(0, at, allDay), now, zone)
        assertEquals("Hoje · 19:00", say(at(7, 19, 0)))
        assertEquals("Amanhã · 09:00", say(at(8, 9, 0)))
        assertEquals("Sáb · 09:05", say(at(12, 9, 5)))
        assertEquals("Sáb, 19/12 · 09:00", say(at(19, 9, 0)))
        // an all-day event's day is the calendar's: a midnight in UTC, whatever the phone's zone
        val day = LocalDateTime.of(2026, 12, 12, 0, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
        assertEquals("Sáb", say(day, allDay = true, kind = Offer(2, "event", "x")))
        assertEquals("06:30", Offers.label(ctx, Offer(3, "alarm", "x"), OfferOption(0, hour = 6, minute = 30), now, zone))
        assertEquals("Repete: seg, qua", Offers.detail(ctx, Offer(3, "alarm", "x", days = listOf(3, 1))))
        assertEquals("Clínica Sorriso", Offers.detail(ctx, Offer(2, "event", "x", where = " Clínica Sorriso ")))
        assertEquals("", Offers.detail(ctx, o))
    }

    @Test fun aPushedOfferIsANotificationWithItsButtons() {
        assertTrue(Offers.pushed(ctx, push()))
        val n = shown().single()
        assertEquals("elumem-offer-5", n.tag)
        assertEquals(Notifications.CHANNEL_REMINDERS, n.notification.channelId)
        assertEquals("Sugestão de lembrete", n.notification.extras.getString("android.title"))
        assertEquals("Ligar para o contador", n.notification.extras.getString("android.text"))
        assertEquals(3, n.notification.actions.size)
        assertEquals("Agora não", n.notification.actions[2].title.toString())
        assertTrue(shadowOf(n.notification.actions[0].actionIntent).isBroadcastIntent)
        assertEquals(1, env.offersKicked) // and the list is fetched, for the chat's card
        // the same one again is the same notification
        assertTrue(Offers.pushed(ctx, push()))
        assertEquals(1, shown().size)
    }

    @Test fun aPushWithTheChatOnScreenOnlyFetches() {
        AppState.fore.value = true
        AppState.chatOnScreen.value = true
        assertTrue(Offers.pushed(ctx, push()))
        assertTrue(shown().isEmpty())
        assertEquals(1, env.offersKicked)
        // and any other push is not this file's
        assertFalse(Offers.pushed(ctx, mapOf("type" to "reminder", "body" to "x")))
        assertNull(Offers.parse(mapOf("type" to "offer", "oid" to "5", "body" to "x", "opts" to "[]")))
    }

    @Test fun signedOutAPushShowsNothing() = runBlocking {
        Session.clear(ctx)
        assertTrue(Offers.pushed(ctx, push()))
        assertTrue(shown().isEmpty())
        assertEquals(0, env.offersKicked)
        // nor does the messaging service let it through as a reply
        assertFalse(ElumemMessagingService.nudge(ctx, push()))
    }

    @Test fun theNotificationsButtonsTellTheServer() = runBlocking {
        Offers.pushed(ctx, push())
        val actions = shown().single().notification.actions
        // a time: the server schedules it and the notification goes
        server.enqueue(json(200, """{"ok":true,"kind":"remind"}"""))
        assertTrue(OfferReceiver.handle(ctx, shadowOf(actions[1].actionIntent).savedIntent))
        val req = take()
        assertEquals("/api/offers/take", req.path)
        assertEquals(5L to 1, body(req).let { it["id"]!!.jsonPrimitive.long to it["pick"]!!.jsonPrimitive.int })
        assertTrue(shown().isEmpty())
        assertEquals(listOf("Pronto, lembrete marcado."), env.offerSaid)
        // "Agora não" of another
        Offers.pushed(ctx, push(6))
        server.enqueue(json(200, """{"ok":true}"""))
        assertTrue(OfferReceiver.handle(ctx, shadowOf(shown().single().notification.actions[2].actionIntent).savedIntent))
        val no = take()
        assertEquals("/api/offers/refuse", no.path)
        assertEquals(6L, body(no)["id"]!!.jsonPrimitive.long)
        assertTrue(shown().isEmpty())
        // anything else is not ours
        assertFalse(OfferReceiver.handle(ctx, Intent("other")))
    }

    @Test fun whatNeedsTheAppInFrontOpensIt() = runBlocking {
        val alarm = Offer(7, "alarm", "Acordar", options = listOf(OfferOption(0, hour = 6, minute = 30)))
        val event = Offer(8, "event", "Dentista", options = listOf(OfferOption(0, at(8, 9, 0))))
        // the clock app can only be called with the app in front; so can Android's question about the calendar
        assertTrue(shadowOf(Offers.action(ctx, alarm, 0)).isActivityIntent)
        assertTrue(shadowOf(Offers.action(ctx, event, 0)).isActivityIntent)
        shadowOf(ctx).grantPermissions(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)
        assertTrue(shadowOf(Offers.action(ctx, event, 0)).isBroadcastIntent)

        // the app opened by that button tells the server, once
        val intent = shadowOf(Offers.action(ctx, alarm, 0)).savedIntent
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        server.enqueue(json(200, """{"ok":true,"kind":"alarm"}"""))
        assertTrue(Offers.tapped(ctx, intent))
        val req = take()
        assertEquals("/api/offers/take", req.path)
        assertEquals(7L, body(req)["id"]!!.jsonPrimitive.long)
        assertFalse(Offers.tapped(ctx, intent)) // the activity made anew with the same intent
        assertFalse(Offers.tapped(ctx, Intent(Notifications.ACTION_OPEN_CHAT)))
        // reopened from the recent apps, the intent is the old one: not a tap
        val old = shadowOf(Offers.action(ctx, alarm, 0)).savedIntent.addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        assertFalse(Offers.tapped(ctx, old))
        assertEquals(1, server.requestCount)
    }

    @Test fun aFetchTakesAwayTheNotificationsOfWhatIsNoLongerOffered() {
        Offers.pushed(ctx, push(5))
        Offers.pushed(ctx, push(6))
        assertEquals(2, shown().size)
        // 6 was answered on another phone: only what the server still lists stays
        fetch(remind.replace("\"id\":1", "\"id\":5"))
        assertEquals(listOf("elumem-offer-5"), shown().map { it.tag })
    }

    @Test fun theCallAsTheChatShowsIt() {
        fun label(input: String) = Translate(ChatTexts.from(ctx)).tool(Calls.parse("offer $input"))
        assertEquals("Sugeriu um lembrete: Comprar ração", label("""{"kind":"remind","text":"Comprar ração","when":["2026-12-12T09:00"]}"""))
        assertEquals("Sugeriu marcar na agenda: Jantar com a Ana", label("""{"kind":"event","text":"Jantar com a Ana","when":["2026-12-12T20:00"]}"""))
        assertEquals("Sugeriu um alarme: Acordar", label("""{"kind":"alarm","text":"Acordar","when":["06:30"]}"""))
        assertEquals("Fez uma sugestão", label("{}"))
    }
}
