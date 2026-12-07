package com.paulo.elumem.push

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationManager
import android.content.Intent
import com.paulo.elumem.data.AppState
import com.paulo.elumem.data.Reminder
import com.paulo.elumem.data.ReminderList
import com.paulo.elumem.data.Session
import com.paulo.elumem.data.TestEnv
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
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
import java.util.concurrent.TimeUnit

/** Reminders on the phone: its own alarms, one notification however a reminder comes, and the server told. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class RemindersTest {
    private lateinit var env: TestEnv
    private val ctx get() = env.ctx
    private val server get() = env.server
    private val due = System.currentTimeMillis() + 3_600_000
    private val text = "Ligar para o João"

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

    private fun json(code: Int, body: String) =
        MockResponse().setResponseCode(code).setHeader("Content-Type", "application/json").setBody(body)

    private fun one(id: Long, at: Long, mode: String = "say", ahead: String = "$at") =
        """{"id":$id,"due":$at,"at":"2030-01-01T09:00","tz":"America/Sao_Paulo","every":"","mode":"$mode","text":"$text","ahead":[$ahead]}"""

    private fun list(vararg reminders: String, unseen: String = "") =
        json(200, """{"now":1,"reminders":[${reminders.joinToString(",")}],"unseen":[$unseen]}""")

    private fun take(): RecordedRequest = server.takeRequest(5, TimeUnit.SECONDS) ?: error("no request came")
    private fun body(req: RecordedRequest) = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
    private fun shown() = ctx.getSystemService(NotificationManager::class.java).activeNotifications.toList()
    private fun alarms() = shadowOf(ctx.getSystemService(AlarmManager::class.java)).scheduledAlarms.size

    private fun broadcast(action: String, rid: Long = 5, later: Boolean = false) = Intent(ctx, ReminderReceiver::class.java)
        .setAction(action)
        .putExtra(Reminders.EXTRA_RID, rid)
        .putExtra(Reminders.EXTRA_DUE, due)
        .putExtra(Reminders.EXTRA_TEXT, text)
        .putExtra(Reminders.EXTRA_LATER, later)

    @Test fun planIsWhatIsToldAsItIsAndStillAhead() {
        val list = ReminderList(
            listOf(
                Reminder(1, 5_000, "day", "say", "Remédio", listOf(5_000, 9_000, 13_000)),
                Reminder(2, 7_000, "", "wake", "Perguntar da prova", listOf(7_000)), // Elumem's own note: no alarm
                Reminder(3, 6_000, "", "say", "Dentista"), // an older server's: no times ahead, its due alone
                Reminder(4, 1_000, "", "say", "Já passou", listOf(1_000)),
            ),
        )
        assertEquals(
            listOf(Slot(1, 5_000, "Remédio"), Slot(3, 6_000, "Dentista"), Slot(1, 9_000, "Remédio"), Slot(1, 13_000, "Remédio")),
            Reminders.plan(list, now = 2_000),
        )
    }

    @Test fun syncSetsTheAlarmsAndTakesBackTheOnesGone() = runBlocking {
        server.enqueue(list(one(5, due), one(6, due + 60_000, ahead = "${due + 60_000},${due + 120_000}"), one(7, due, mode = "wake")))
        assertTrue(Reminders.sync(ctx))
        val req = take()
        assertEquals("GET", req.method)
        assertEquals("/api/reminders", req.requestUrl!!.encodedPath)
        assertEquals("Bearer tok-123", req.getHeader("Authorization"))
        assertEquals(3, alarms())
        assertEquals(listOf(5L, 6L, 7L), Reminders.list(ctx).value!!.reminders.map { it.id })

        server.enqueue(list(one(6, due + 60_000)))
        assertTrue(Reminders.sync(ctx))
        assertEquals(1, alarms())
        assertEquals(0, env.deferred)
    }

    @Test fun unreachableKeepsWhatThePhoneHas() = runBlocking {
        server.enqueue(list(one(5, due)))
        assertTrue(Reminders.sync(ctx))
        server.enqueue(MockResponse().setResponseCode(503))
        assertFalse(Reminders.sync(ctx))
        assertEquals(1, alarms())
        assertEquals(listOf(5L), Reminders.list(ctx).value!!.reminders.map { it.id })

        // the phone restarted: the alarms again, from what is kept, with no request
        Reminders.reset()
        val before = server.requestCount
        Reminders.rearm(ctx)
        assertEquals(1, alarms())
        assertEquals(before, server.requestCount)
    }

    @Test fun alarmShowsItAndTellsTheServerAndAPushForItIsNotASecondRing() = runBlocking {
        server.enqueue(json(200, """{"ok":true}"""))
        server.enqueue(list())
        assertTrue(ReminderReceiver.handle(ctx, broadcast(Reminders.ACTION_ALARM)))

        val n = shown().single()
        assertEquals("elumem-reminder-5-$due", n.tag)
        assertEquals("reminders", n.notification.channelId)
        assertEquals(text, n.notification.extras.getCharSequence("android.text").toString())
        assertEquals(listOf("Feito", "Adiar 1h"), n.notification.actions.map { it.title.toString() })

        val seen = take()
        assertEquals("/api/reminders/seen", seen.requestUrl!!.encodedPath)
        val told = body(seen)
        assertEquals(5L, told["reminder"]!!.jsonPrimitive.long)
        assertEquals(due, told["due"]!!.jsonPrimitive.long)
        assertNull(told["id"])
        assertEquals("/api/reminders", take().requestUrl!!.encodedPath)
        assertTrue(Reminders.pending(ctx).isEmpty())
        assertEquals(0, env.deferred)

        // the server's push for the same one, late: nothing new on screen, but its telling is owed as shown
        assertFalse(ElumemMessagingService.handle(ctx, PushMessage("reminder", "Lembrete", text, due + 4_000, rid = 5, due = due, fid = 9)))
        assertEquals(1, shown().size)
        assertEquals(setOf("5:$due:9"), Reminders.pending(ctx))
        assertEquals(1, env.kicked)
    }

    @Test fun pushShowsItAndTheAlarmAfterIsNotASecondRing() = runBlocking {
        assertTrue(ElumemMessagingService.handle(ctx, PushMessage("reminder", "Lembrete", text, due, rid = 5, due = due, fid = 9)))
        assertEquals("elumem-reminder-5-$due", shown().single().tag)
        // the same push again (the server heard nothing yet)
        assertFalse(ElumemMessagingService.handle(ctx, PushMessage("reminder", "Lembrete", text, due, rid = 5, due = due, fid = 9)))
        assertFalse(Reminders.rang(ctx, 5, due, text, later = false))
        assertEquals(1, shown().size)

        server.enqueue(json(200, """{"ok":true}"""))
        server.enqueue(json(404, """{"error":"Lembrete não encontrado."}""")) // answered: not asked again
        assertTrue(Reminders.flush(ctx))
        assertTrue(Reminders.pending(ctx).isEmpty())
        val ids = listOf(body(take()), body(take())).mapNotNull { it["id"]?.jsonPrimitive?.long }
        assertEquals(listOf(9L), ids)
    }

    @Test fun unreachedIsOwedAndLeftToTheJob() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(502)) // seen
        server.enqueue(MockResponse().setResponseCode(502)) // the list
        assertTrue(ReminderReceiver.handle(ctx, broadcast(Reminders.ACTION_ALARM)))
        assertEquals(1, shown().size) // shown all the same
        assertEquals(setOf("5:$due:0"), Reminders.pending(ctx))
        assertEquals(1, env.deferred)
    }

    @Test fun whatNoPhoneShowedComesWithTheList() = runBlocking {
        val unseen = """{"id":9,"reminder":5,"due":$due,"text":"$text","at":${due + 1_000}}"""
        server.enqueue(list(unseen = unseen))
        server.enqueue(json(200, """{"ok":true}"""))
        assertTrue(Reminders.sync(ctx))
        assertEquals("elumem-reminder-5-$due", shown().single().tag)
        assertEquals("/api/reminders", take().requestUrl!!.encodedPath)
        assertEquals(9L, body(take())["id"]!!.jsonPrimitive.long)

        // with the chat on screen it is there already: told as shown, no notification on top
        AppState.fore.value = true
        AppState.chatOnScreen.value = true
        val other = """{"id":10,"reminder":6,"due":$due,"text":"$text","at":${due + 1_000}}"""
        server.enqueue(list(unseen = other))
        server.enqueue(json(200, """{"ok":true}"""))
        assertTrue(Reminders.sync(ctx))
        assertEquals(1, shown().size)
        assertTrue(Reminders.pending(ctx).isEmpty())
    }

    @Test fun feitoTakesItAway() = runBlocking {
        Reminders.show(ctx, 5, due, text)
        server.enqueue(json(200, """{"ok":true}"""))
        server.enqueue(list())
        assertTrue(ReminderReceiver.handle(ctx, broadcast(Reminders.ACTION_DONE)))
        assertTrue(shown().isEmpty())
        assertTrue(Reminders.pending(ctx).isEmpty())
    }

    @Test fun adiarOnTheServerOrElseByThisPhone() = runBlocking {
        // the server takes it: a new reminder there, which the list that follows brings
        Reminders.show(ctx, 5, due, text)
        server.enqueue(json(200, """{"ok":true}""")) // seen
        server.enqueue(json(200, """{"ok":true,"reminder":{"id":8}}""")) // snooze
        server.enqueue(list(one(8, due + 3_600_000)))
        assertTrue(ReminderReceiver.handle(ctx, broadcast(Reminders.ACTION_SNOOZE)))
        assertTrue(shown().isEmpty())
        assertEquals("/api/reminders/seen", take().requestUrl!!.encodedPath)
        val snooze = take()
        assertEquals("/api/reminders/snooze", snooze.requestUrl!!.encodedPath)
        val asked = body(snooze)
        assertEquals(listOf(5L, due, 60L), listOf("reminder", "due", "minutes").map { asked[it]!!.jsonPrimitive.long })
        assertEquals("/api/reminders", take().requestUrl!!.encodedPath)
        assertEquals(1, alarms())

        // the server refuses or is away: this phone alone shows the same one again in an hour
        Reminders.show(ctx, 6, due, text)
        server.enqueue(json(200, """{"ok":true}""")) // seen
        server.enqueue(MockResponse().setResponseCode(503)) // snooze
        server.enqueue(list(one(8, due + 3_600_000)))
        assertTrue(ReminderReceiver.handle(ctx, broadcast(Reminders.ACTION_SNOOZE, rid = 6)))
        assertTrue(shown().isEmpty())
        assertEquals(2, alarms()) // the server's new one and this phone's own
        assertTrue(Reminders.rang(ctx, 6, due, text, later = true))
        assertEquals("elumem-reminder-6-$due", shown().single().tag)
    }

    @Test fun whatCameDueWithThePhoneOffIsShownWithNoNetwork() = runBlocking {
        val kept = ReminderList(
            listOf(
                Reminder(5, due, "", "say", text, listOf(due)),
                Reminder(6, due + 600_000, "day", "say", text, listOf(due + 600_000, due + 1_200_000, due + 90_000_000)),
                Reminder(7, due, "", "wake", "Perguntar da prova", listOf(due)), // Elumem's own note: never shown
                Reminder(8, due - 2 * Reminders.LATE, "", "say", "Antigo demais", listOf(due - 2 * Reminders.LATE)),
            ),
        )
        Reminders.arm(ctx, kept, now = due - 1_000)
        assertEquals(4, alarms())
        assertTrue(shown().isEmpty())

        // the phone was off at their time and comes back with no network: shown now, each reminder's latest only
        val before = server.requestCount
        Reminders.arm(ctx, kept, now = due + 1_260_000)
        assertEquals(1, alarms())
        assertEquals(setOf("elumem-reminder-5-$due", "elumem-reminder-6-${due + 1_200_000}"), shown().map { it.tag }.toSet())
        assertEquals(setOf("5:$due:0", "6:${due + 1_200_000}:0"), Reminders.pending(ctx))
        assertEquals(before, server.requestCount)

        // told once; the list has them a moment longer, and that is neither a second ring nor owed again
        server.enqueue(json(200, """{"ok":true}"""))
        server.enqueue(json(200, """{"ok":true}"""))
        assertTrue(Reminders.flush(ctx))
        Reminders.arm(ctx, kept, now = due + 1_261_000)
        assertEquals(2, shown().size)
        assertTrue(Reminders.pending(ctx).isEmpty())
    }

    @Test fun theListStillHavingWhatTheAlarmShowedOwesNothingMore() = runBlocking {
        server.enqueue(json(200, """{"ok":true}""")) // seen
        server.enqueue(list(one(5, due))) // the server fires it within seconds: for now it is still listed
        assertTrue(ReminderReceiver.handle(ctx, broadcast(Reminders.ACTION_ALARM)))
        Reminders.arm(ctx, Reminders.list(ctx).value!!, now = due + 5_000)
        assertEquals(1, shown().size)
        assertTrue(Reminders.pending(ctx).isEmpty())
        assertEquals(0, env.deferred)
    }

    @Test fun busyIsNoAnswerToWhatWasShown() = runBlocking {
        Reminders.show(ctx, 5, due, text)
        server.enqueue(MockResponse().setResponseCode(429))
        assertFalse(Reminders.flush(ctx))
        assertEquals(setOf("5:$due:0"), Reminders.pending(ctx))
        server.enqueue(json(200, """{"ok":true}"""))
        assertTrue(Reminders.flush(ctx))
        assertTrue(Reminders.pending(ctx).isEmpty())
    }

    @Test fun cancelIsDoneOnlyWhenItLeftTheList() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(503)) // the cancel
        server.enqueue(list(one(5, due)))
        assertFalse(Reminders.cancel(ctx, 5))
        assertEquals(1, alarms())

        server.enqueue(json(200, """{"ok":true}"""))
        server.enqueue(list())
        assertTrue(Reminders.cancel(ctx, 5))
        assertEquals(0, alarms())
    }

    @Test fun signOutWhileTheListIsFetchedKeepsNothingOfIt() = runBlocking {
        val unseen = """{"id":9,"reminder":6,"due":$due,"text":"$text","at":${due + 1_000}}"""
        server.enqueue(list(one(5, due), unseen = unseen).setBodyDelay(600, TimeUnit.MILLISECONDS))
        val fetch = async(Dispatchers.IO) { Reminders.sync(ctx) }
        take() // the request is with the server
        Session.clear(ctx)
        assertFalse(fetch.await())
        assertEquals(0, alarms())
        assertTrue(shown().isEmpty())
        assertNull(Reminders.list(ctx).value)
        assertTrue(Reminders.pending(ctx).isEmpty())
    }

    @Test fun signOutLeavesNothingToRing() = runBlocking {
        server.enqueue(list(one(5, due)))
        assertTrue(Reminders.sync(ctx))
        Reminders.show(ctx, 5, due, text)
        assertEquals(1, alarms())

        Session.clear(ctx)
        assertEquals(0, alarms())
        assertTrue(shown().isEmpty())
        assertNull(Reminders.list(ctx).value)
        assertTrue(Reminders.pending(ctx).isEmpty())
        assertFalse(Reminders.rang(ctx, 5, due, text, later = false)) // an alarm that slipped through: signed out, silent
    }
}
