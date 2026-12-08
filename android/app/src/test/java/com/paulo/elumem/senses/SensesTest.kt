package com.paulo.elumem.senses

import android.Manifest
import android.app.Application
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.provider.CalendarContract
import com.paulo.elumem.data.AppState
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
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.concurrent.TimeUnit

/** What the phone tells Elumem by itself: only what was turned on, only with its permission, and forgotten when off. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SensesTest {
    private lateinit var env: TestEnv
    private val ctx get() = env.ctx
    private val server get() = env.server
    private var clock = 1_800_000_000_000L
    private var asked = 0
    private val recife = SensePlace("Recife", "Pernambuco", "Brasil")
    private val meeting = SenseEvent("Reunião com o João", 1_800_000_600_000L, 1_800_004_200_000L, false, "Escritório")

    @Before fun setUp() {
        env = TestEnv()
        env.signIn()
        Senses.now = { clock }
        Senses.places = PlaceSource { asked++; recife }
        Senses.calendars = CalendarSource { _, _, _ -> listOf(meeting) }
        AppState.fore.value = true
    }

    @After fun tearDown() {
        AppState.fore.value = false
        env.close()
    }

    private fun ok() = MockResponse().setResponseCode(200).setHeader("Content-Type", "application/json").setBody("""{"ok":true}""")
    private fun take(): RecordedRequest = server.takeRequest(5, TimeUnit.SECONDS) ?: error("no request came")
    private fun body(req: RecordedRequest) = Json.parseToJsonElement(req.body.readUtf8()).jsonObject
    private fun grant(vararg permissions: String) = shadowOf(ctx).grantPermissions(*permissions)

    @Test fun nothingIsToldUntilTurnedOn() = runBlocking {
        grant(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.READ_CALENDAR)
        assertEquals(Senses.Choice(false, false), Senses.choice(ctx).value)
        assertTrue(Senses.report(ctx, force = true))
        assertEquals(0, server.requestCount)
        assertEquals(0, asked)
    }

    @Test fun theCityIsToldAsItsNamesOnly() = runBlocking {
        grant(Manifest.permission.ACCESS_COARSE_LOCATION)
        server.enqueue(ok())
        Senses.setPlace(ctx, true)
        val req = take()
        assertEquals("/api/senses", req.path)
        assertEquals("Bearer tok-123", req.getHeader("Authorization"))
        val sent = body(req)
        assertEquals(setOf("place"), sent.keys)
        assertEquals(setOf("city", "region", "country"), sent["place"]!!.jsonObject.keys)
        assertEquals("Recife", sent["place"]!!.jsonObject["city"]!!.jsonPrimitive.content)
        assertEquals(Senses.Choice(place = true), Senses.choice(ctx).value)
        // the calendar is off: no job to tell it with the app closed
        assertFalse(env.sensesJob)
    }

    @Test fun notToldAgainWithinTheHalfHourUnlessAsked() = runBlocking {
        grant(Manifest.permission.ACCESS_COARSE_LOCATION)
        server.enqueue(ok())
        Senses.setPlace(ctx, true)
        take()
        clock += 10 * 60_000
        assertTrue(Senses.report(ctx))
        assertEquals(1, server.requestCount)
        clock += 25 * 60_000
        server.enqueue(ok())
        assertTrue(Senses.report(ctx))
        assertEquals(2, server.requestCount)
    }

    @Test fun theCalendarIsToldAndKeptToldByAJob() = runBlocking {
        grant(Manifest.permission.READ_CALENDAR)
        server.enqueue(ok())
        Senses.setCalendar(ctx, true)
        val sent = body(take())
        assertEquals(setOf("events"), sent.keys)
        val e = sent["events"]!!.jsonArray.single().jsonObject
        assertEquals("Reunião com o João", e["title"]!!.jsonPrimitive.content)
        assertEquals(meeting.start, e["start"]!!.jsonPrimitive.long)
        assertEquals(meeting.end, e["end"]!!.jsonPrimitive.long)
        assertFalse(e["all_day"]!!.jsonPrimitive.boolean)
        assertEquals("Escritório", e["where"]!!.jsonPrimitive.content)
        assertTrue(env.sensesJob)
        // an empty calendar is told too: "nothing ahead" is something to know
        Senses.calendars = CalendarSource { _, _, _ -> emptyList() }
        server.enqueue(ok())
        assertTrue(Senses.report(ctx, force = true))
        assertEquals(0, body(take())["events"]!!.jsonArray.size)
    }

    @Test fun withTheAppClosedOnlyTheCalendarIsTold() = runBlocking {
        grant(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.READ_CALENDAR)
        server.enqueue(ok()); server.enqueue(ok())
        Senses.setPlace(ctx, true)
        Senses.setCalendar(ctx, true)
        take(); take()
        val before = asked
        server.enqueue(ok())
        assertTrue(Senses.report(ctx, force = true, place = false))
        assertEquals(setOf("events"), body(take()).keys)
        assertEquals(before, asked)
    }

    @Test fun turnedOffTheServerIsToldToForgetEvenIfItTakesTwoTries() = runBlocking {
        grant(Manifest.permission.ACCESS_COARSE_LOCATION)
        server.enqueue(ok())
        Senses.setPlace(ctx, true)
        take()
        // the server out of reach as it is turned off
        server.enqueue(MockResponse().setResponseCode(503))
        Senses.setPlace(ctx, false)
        assertEquals(JsonNull, body(take())["place"])
        assertEquals(Senses.Choice(place = false), Senses.choice(ctx).value)
        // the next report says it again, and then no more
        server.enqueue(ok())
        assertTrue(Senses.report(ctx, force = true))
        assertEquals(JsonNull, body(take())["place"])
        assertTrue(Senses.report(ctx, force = true))
        assertEquals(3, server.requestCount)
    }

    @Test fun aPermissionTakenAwayTurnsItOffAndForgets() = runBlocking {
        grant(Manifest.permission.READ_CALENDAR)
        server.enqueue(ok())
        Senses.setCalendar(ctx, true)
        take()
        shadowOf(ctx).denyPermissions(Manifest.permission.READ_CALENDAR)
        server.enqueue(ok())
        assertTrue(Senses.report(ctx, force = true))
        assertEquals(JsonNull, body(take())["events"])
        assertEquals(Senses.Choice(calendar = false), Senses.choice(ctx).value)
    }

    @Test fun aCityNotKnownNowIsNotTold() = runBlocking {
        grant(Manifest.permission.ACCESS_COARSE_LOCATION)
        Senses.places = PlaceSource { null }
        Senses.setPlace(ctx, true)
        assertEquals(0, server.requestCount)
        assertEquals(Senses.Choice(place = true), Senses.choice(ctx).value)
    }

    @Test fun signedOutNothingIsToldAndTheChoicesGo() = runBlocking {
        grant(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.READ_CALENDAR)
        server.enqueue(ok())
        Senses.setCalendar(ctx, true)
        take()
        // signing out: the senses and WhatsApp forgotten on the server, then the logout
        repeat(3) { server.enqueue(MockResponse().setResponseCode(200).setBody("{}")) }
        Session.signOut(ctx)
        assertEquals(Senses.Choice(), Senses.choice(ctx).value)
        assertFalse(env.sensesJob)
        val count = server.requestCount
        assertFalse(Senses.report(ctx, force = true))
        assertEquals(count, server.requestCount)
    }

    @Test fun thePhonesCalendarIsReadAsTitleTimeAndPlace() {
        // without the permission: nothing is read
        assertEquals(emptyList<SenseEvent>(), PhoneCalendar.events(ctx, 0, 1))
        grant(Manifest.permission.READ_CALENDAR)
        val provider = Robolectric.buildContentProvider(FakeCalendar::class.java).create(CalendarContract.AUTHORITY).get()
        val got = PhoneCalendar.events(ctx, 1_000, 9_000)
        assertEquals("content://com.android.calendar/instances/when/1000/9000", provider.asked.toString())
        assertEquals(
            listOf(
                SenseEvent("Reunião", 2_000, 3_000, false, "Sala 2"),
                SenseEvent("Aniversário da Ana", 0, 86_400_000, true, ""),
            ),
            got,
        )
        assertNull(provider.columns?.firstOrNull { it == CalendarContract.Instances.DESCRIPTION })
    }

    /** Four instances: one kept, one cancelled, one declined, one all day with no place, one with no title. */
    class FakeCalendar : ContentProvider() {
        var asked: Uri? = null
        var columns: Array<out String>? = null

        override fun onCreate() = true
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
            asked = uri
            columns = projection
            return MatrixCursor(projection).apply {
                addRow(arrayOf<Any?>("  Reunião ", 2_000L, 3_000L, 0, "Sala 2", CalendarContract.Events.STATUS_CONFIRMED, CalendarContract.Attendees.ATTENDEE_STATUS_ACCEPTED))
                addRow(arrayOf<Any?>("Cancelada", 2_500L, 3_500L, 0, "", CalendarContract.Events.STATUS_CANCELED, CalendarContract.Attendees.ATTENDEE_STATUS_NONE))
                addRow(arrayOf<Any?>("Recusada", 2_600L, 3_600L, 0, "", CalendarContract.Events.STATUS_CONFIRMED, CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED))
                addRow(arrayOf<Any?>("Aniversário da Ana", 0L, 86_400_000L, 1, null, CalendarContract.Events.STATUS_TENTATIVE, CalendarContract.Attendees.ATTENDEE_STATUS_NONE))
                addRow(arrayOf<Any?>("   ", 4_000L, 5_000L, 0, "", CalendarContract.Events.STATUS_CONFIRMED, CalendarContract.Attendees.ATTENDEE_STATUS_NONE))
            }
        }
        override fun getType(uri: Uri): String? = null
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    }
}
