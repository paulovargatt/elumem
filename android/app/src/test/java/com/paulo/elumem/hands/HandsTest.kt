package com.paulo.elumem.hands

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.PendingIntent
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.ResolveInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.AlarmClock
import android.provider.CalendarContract
import com.paulo.elumem.data.AppState
import com.paulo.elumem.data.PhoneAsk
import com.paulo.elumem.data.Session
import com.paulo.elumem.data.TestEnv
import com.paulo.elumem.push.ElumemMessagingService
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.boolean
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/** What Elumem asks the phone to do: each ask done once, when it can be, and the server told how it went. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class HandsTest {
    private lateinit var env: TestEnv
    private val ctx get() = env.ctx
    private val server get() = env.server
    private val added = ArrayList<PhoneAsk>()
    private val set = ArrayList<PhoneAsk>()

    private val event = """{"id":1,"kind":"event","title":"Dentista","start":1800000600000,"end":1800004200000,"all_day":false,"where":"Clínica","notes":"Levar os exames"}"""
    private val alarm = """{"id":2,"kind":"alarm","hour":6,"minute":30,"label":"Acordar","days":[1,3]}"""

    @Before fun setUp() {
        env = TestEnv()
        env.signIn()
        Hands.calendar = CalendarWriter { _, a -> added += a; Outcome(true, "in their calendar \"Pessoal\"") }
        Hands.clock = ClockSetter { _, a -> set += a; Outcome(true) }
        AppState.fore.value = true
    }

    @After fun tearDown() {
        AppState.fore.value = false
        env.close()
    }

    private fun asks(vararg items: String) = MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody("""{"hands":[${items.joinToString(",")}]}""")
    private fun ok() = MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody("""{"ok":true}""")
    private fun take(): RecordedRequest = server.takeRequest(5, TimeUnit.SECONDS) ?: error("no request came")
    private fun body(req: RecordedRequest) = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
    private fun grant() = shadowOf(ctx).grantPermissions(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)

    @Test fun anEventIsWrittenAndTheServerToldWhere() = runBlocking {
        grant()
        server.enqueue(asks(event)); server.enqueue(ok())
        assertTrue(Hands.drain(ctx))
        val asked = take()
        assertEquals("GET", asked.method)
        assertEquals("/api/hands", asked.path)
        assertEquals("Bearer tok-123", asked.getHeader("Authorization"))
        assertEquals(listOf(PhoneAsk(id = 1, kind = "event", title = "Dentista", start = 1_800_000_600_000, end = 1_800_004_200_000, where = "Clínica", notes = "Levar os exames")), added)
        val done = take()
        assertEquals("/api/hands/done", done.path)
        val sent = body(done)
        assertEquals(1, sent["id"]!!.jsonPrimitive.long)
        assertTrue(sent["ok"]!!.jsonPrimitive.boolean)
        assertEquals("in their calendar \"Pessoal\"", sent["note"]!!.jsonPrimitive.content)
        assertFalse(Hands.wants.value)
    }

    @Test fun anAlarmIsSetOnlyWithTheAppInFront() = runBlocking {
        AppState.fore.value = false
        server.enqueue(asks(alarm))
        assertTrue(Hands.drain(ctx))
        assertEquals(1, server.requestCount) // it stays on the server
        assertTrue(set.isEmpty())
        AppState.fore.value = true
        server.enqueue(asks(alarm)); server.enqueue(ok())
        assertTrue(Hands.drain(ctx))
        assertEquals(listOf(PhoneAsk(id = 2, kind = "alarm", hour = 6, minute = 30, label = "Acordar", days = listOf(1, 3))), set)
        take(); take()
        val sent = body(take())
        assertEquals(2, sent["id"]!!.jsonPrimitive.long)
        assertTrue(sent["ok"]!!.jsonPrimitive.boolean)
    }

    @Test fun withoutThePermissionTheScreenAsksAndANoIsTold() = runBlocking {
        server.enqueue(asks(event))
        assertTrue(Hands.drain(ctx))
        assertTrue(Hands.wants.value)
        assertTrue(added.isEmpty())
        assertEquals(1, server.requestCount)
        // the person says no
        server.enqueue(asks(event)); server.enqueue(ok())
        Hands.answered(ctx, false)
        assertFalse(Hands.wants.value)
        assertTrue(added.isEmpty())
        take(); take()
        val sent = body(take())
        assertFalse(sent["ok"]!!.jsonPrimitive.boolean)
        assertEquals(Hands.REFUSED, sent["note"]!!.jsonPrimitive.content)
    }

    @Test fun onceAllowedTheEventThatWaitedIsWritten() = runBlocking {
        server.enqueue(asks(event))
        Hands.drain(ctx)
        assertTrue(Hands.wants.value)
        grant()
        server.enqueue(asks(event)); server.enqueue(ok())
        Hands.answered(ctx, true)
        assertEquals(1, added.size)
        assertFalse(Hands.wants.value)
    }

    @Test fun withTheAppClosedNothingIsAskedOfThePerson() = runBlocking {
        AppState.fore.value = false
        server.enqueue(asks(event, alarm))
        assertTrue(Hands.drain(ctx))
        assertFalse(Hands.wants.value)
        assertTrue(added.isEmpty() && set.isEmpty())
        assertEquals(1, server.requestCount)
        // but an event is written if the calendar was already allowed
        grant()
        server.enqueue(asks(event, alarm)); server.enqueue(ok())
        assertTrue(Hands.drain(ctx))
        assertEquals(1, added.size)
        assertTrue(set.isEmpty())
    }

    @Test fun anAnswerLostOnTheWayIsToldAgainAndNothingIsDoneTwice() = runBlocking {
        grant()
        server.enqueue(asks(event)); server.enqueue(MockResponse().setResponseCode(503))
        assertFalse(Hands.drain(ctx))
        assertEquals(1, added.size)
        // the server still has it waiting: the phone only says again how it went
        server.enqueue(asks(event)); server.enqueue(ok())
        assertTrue(Hands.drain(ctx))
        assertEquals(1, added.size)
        assertEquals(4, server.requestCount)
        // told: nothing kept
        server.enqueue(asks())
        assertTrue(Hands.drain(ctx))
        assertEquals(5, server.requestCount)
    }

    @Test fun whatThisVersionDoesNotKnowIsSaidSo() = runBlocking {
        server.enqueue(asks("""{"id":9,"kind":"geofence"}""")); server.enqueue(ok())
        assertTrue(Hands.drain(ctx))
        take()
        val sent = body(take())
        assertFalse(sent["ok"]!!.jsonPrimitive.boolean)
        assertEquals(Hands.UNKNOWN, sent["note"]!!.jsonPrimitive.content)
    }

    @Test fun signedOutNothingIsTakenAndWhatWasKeptGoes() = runBlocking {
        grant()
        server.enqueue(asks(event)); server.enqueue(MockResponse().setResponseCode(503))
        assertFalse(Hands.drain(ctx))
        // signing out: the senses and WhatsApp forgotten on the server, then the logout
        repeat(3) { server.enqueue(MockResponse().setResponseCode(200).setBody("{}")) }
        Session.signOut(ctx)
        val count = server.requestCount
        assertFalse(Hands.drain(ctx))
        assertEquals(count, server.requestCount)
        // another account on this phone: the first one's outcome is not told as its own
        env.signIn("tok-456")
        server.enqueue(asks())
        assertTrue(Hands.drain(ctx))
        assertEquals(count + 1, server.requestCount)
    }

    @Test fun aPushThatOnlySaysLookShowsNothing() {
        assertFalse(ElumemMessagingService.nudge(ctx, mapOf("type" to "reply", "body" to "oi")))
        assertEquals(0, env.handsKicked)
        assertTrue(ElumemMessagingService.nudge(ctx, mapOf("type" to "hands", "at" to "1")))
        assertEquals(1, env.handsKicked)
    }

    /** A clock app on the phone that takes alarms. */
    private fun clockApp(pkg: String, label: String, system: Boolean = false) {
        val info = ResolveInfo().apply {
            activityInfo = ActivityInfo().apply {
                packageName = pkg
                name = "$pkg.SetAlarm"
                exported = true
                nonLocalizedLabel = label
                applicationInfo = ApplicationInfo().apply { packageName = pkg; if (system) flags = ApplicationInfo.FLAG_SYSTEM }
            }
        }
        @Suppress("DEPRECATION")
        shadowOf(ctx.packageManager).addResolveInfoForIntent(Intent(AlarmClock.ACTION_SET_ALARM), info)
    }

    @Test fun thePhonesClockIsAskedByNameWithoutShowingItself() {
        // no clock app at all: said so, nothing started
        assertEquals(Outcome(false, PhoneClock.NONE), PhoneClock.set(ctx, PhoneAsk(id = 1, kind = "alarm", hour = 6, minute = 30)))
        assertNull(shadowOf(ctx).nextStartedActivity)
        clockApp("com.clock.one", "Relógio", system = true)
        val out = PhoneClock.set(ctx, PhoneAsk(id = 2, kind = "alarm", hour = 6, minute = 30, label = "Acordar", days = listOf(0, 6)))
        assertEquals(Outcome(true, "handed to their clock app \"Relógio\""), out)
        val intent = shadowOf(ctx).nextStartedActivity
        assertEquals(AlarmClock.ACTION_SET_ALARM, intent.action)
        // named, so a phone with two clock apps never shows its "open with" sheet
        assertEquals("com.clock.one", intent.component?.packageName)
        assertEquals(6, intent.getIntExtra(AlarmClock.EXTRA_HOUR, -1))
        assertEquals(30, intent.getIntExtra(AlarmClock.EXTRA_MINUTES, -1))
        assertEquals("Acordar", intent.getStringExtra(AlarmClock.EXTRA_MESSAGE))
        assertTrue(intent.getBooleanExtra(AlarmClock.EXTRA_SKIP_UI, false))
        // Sunday and Saturday, as the clock counts them
        assertEquals(arrayListOf(1, 7), intent.getIntegerArrayListExtra(AlarmClock.EXTRA_DAYS))
        // rings once: no days said
        PhoneClock.set(ctx, PhoneAsk(id = 3, kind = "alarm", hour = 7, minute = 0))
        val once = shadowOf(ctx).nextStartedActivity
        assertFalse(once.hasExtra(AlarmClock.EXTRA_DAYS))
        assertFalse(once.hasExtra(AlarmClock.EXTRA_MESSAGE))
    }

    @Test fun ofTwoClockAppsTheOneInUseIsAskedElseThePhonesOwn() {
        clockApp("com.clock.extra", "Despertador")
        clockApp("com.clock.own", "Relógio", system = true)
        // no alarm set anywhere: the one the phone came with
        assertEquals("com.clock.own", PhoneClock.pick(ctx)?.activityInfo?.packageName)
        // the next alarm to ring is another app's: that is the one the person uses
        clockApp(ctx.packageName, "O que a pessoa usa")
        val show = PendingIntent.getActivity(ctx, 0, Intent("show"), PendingIntent.FLAG_IMMUTABLE)
        ctx.getSystemService(AlarmManager::class.java).setAlarmClock(AlarmManager.AlarmClockInfo(System.currentTimeMillis() + 3_600_000, show), show)
        assertEquals(ctx.packageName, PhoneClock.pick(ctx)?.activityInfo?.packageName)
        assertEquals(Outcome(true, "handed to their clock app \"O que a pessoa usa\""), PhoneClock.set(ctx, PhoneAsk(id = 4, kind = "alarm", hour = 7, minute = 0)))
        assertEquals(ctx.packageName, shadowOf(ctx).nextStartedActivity.component?.packageName)
    }

    @Test fun thePhonesCalendarGetsTheEventInItsMainWritableCalendar() {
        grant()
        val provider = Robolectric.buildContentProvider(FakeCalendar::class.java).create(CalendarContract.AUTHORITY).get()
        val timed = PhoneAsk(id = 1, kind = "event", title = "Dentista", start = 2_000, end = 3_000, where = "Clínica", notes = "Levar os exames")
        assertEquals(Outcome(true, "in their calendar \"Pessoal\""), PhoneCalendarWriter.add(ctx, timed))
        assertTrue(provider.selection!!.contains(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL))
        val e = provider.inserted.first { it.first == CalendarContract.Events.CONTENT_URI }.second
        assertEquals(7L, e.getAsLong(CalendarContract.Events.CALENDAR_ID))
        assertEquals("Dentista", e.getAsString(CalendarContract.Events.TITLE))
        assertEquals(2_000L, e.getAsLong(CalendarContract.Events.DTSTART))
        assertEquals(3_000L, e.getAsLong(CalendarContract.Events.DTEND))
        assertEquals(0, e.getAsInteger(CalendarContract.Events.ALL_DAY))
        assertEquals(java.util.TimeZone.getDefault().id, e.getAsString(CalendarContract.Events.EVENT_TIMEZONE))
        assertEquals("Clínica", e.getAsString(CalendarContract.Events.EVENT_LOCATION))
        assertEquals("Levar os exames", e.getAsString(CalendarContract.Events.DESCRIPTION))
        // and the calendar's own default reminder, on the event just made
        val r = provider.inserted.first { it.first == CalendarContract.Reminders.CONTENT_URI }.second
        assertEquals(41L, r.getAsLong(CalendarContract.Reminders.EVENT_ID))
        assertEquals(CalendarContract.Reminders.MINUTES_DEFAULT, r.getAsInteger(CalendarContract.Reminders.MINUTES))
        // all day: UTC's midnights, no reminder, nothing put where nothing was said
        provider.inserted.clear()
        PhoneCalendarWriter.add(ctx, PhoneAsk(id = 2, kind = "event", title = "Férias", start = 0, end = 86_400_000, allDay = true))
        val day = provider.inserted.single().second
        assertEquals(1, day.getAsInteger(CalendarContract.Events.ALL_DAY))
        assertEquals("UTC", day.getAsString(CalendarContract.Events.EVENT_TIMEZONE))
        assertNull(day.getAsString(CalendarContract.Events.EVENT_LOCATION))
        // a phone with no calendar to write in
        provider.none = true
        assertFalse(PhoneCalendarWriter.add(ctx, timed).ok)
    }

    /** One writable calendar, "Pessoal" (id 7); what is inserted is kept, an event's id being 41. */
    class FakeCalendar : ContentProvider() {
        val inserted = ArrayList<Pair<Uri, ContentValues>>()
        var selection: String? = null
        var none = false

        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
            this.selection = selection
            return MatrixCursor(projection).apply { if (!none) addRow(arrayOf<Any?>(7L, " Pessoal ")) }
        }
        override fun insert(uri: Uri, values: ContentValues?): Uri? {
            inserted += uri to ContentValues(values)
            return Uri.withAppendedPath(uri, "41")
        }
        override fun getType(uri: Uri): String? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    }
}
