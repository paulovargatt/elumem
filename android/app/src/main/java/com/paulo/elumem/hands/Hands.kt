package com.paulo.elumem.hands

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.provider.AlarmClock
import android.provider.CalendarContract
import android.util.Log
import com.paulo.elumem.data.Api
import com.paulo.elumem.data.AppState
import com.paulo.elumem.data.PhoneAsk
import com.paulo.elumem.data.Session
import com.paulo.elumem.senses.Senses
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.TimeZone

/** How one ask went: [note] is for Elumem to read (English, as the rest of what its tools answer). */
data class Outcome(val ok: Boolean, val note: String = "")

/** Puts an event in the phone's calendar. */
internal fun interface CalendarWriter {
    fun add(ctx: Context, ask: PhoneAsk): Outcome
}

/** Sets an alarm in the phone's clock. */
internal fun interface ClockSetter {
    fun set(ctx: Context, ask: PhoneAsk): Outcome
}

/**
 * What Elumem asks this phone to do in the phone's own apps (the server's Hands.ts): put an event in the calendar,
 * set an alarm in the clock. The asks wait on the server; this takes them (GET /api/hands) when the app starts,
 * comes back in front, a turn ends, or a push says to look, does each once, and says how it went
 * (POST /api/hands/done).
 *
 * - An event needs the calendar's permission. It is asked for when the first event comes, by the screen in front
 *   ([wants], [answered]); refused, Elumem is told so. With the permission already given, an event is written even
 *   with the app closed.
 * - An alarm is set by the clock app, which Android only lets this app call while it is in front: until then the
 *   ask stays on the server. The clock app doesn't answer back, so what Elumem is told is that it was handed over.
 *
 * What was done is kept here until the server has heard it, so an answer lost on the way never makes the phone do
 * the same thing twice.
 */
object Hands {
    private const val TAG = "Hands"
    private const val PREFS = "hands"
    private const val OUT = "o:"

    internal val PERMISSIONS = arrayOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR)

    internal const val REFUSED = "the user didn't let the app write in their calendar (Android asked them; they can allow it in the phone's settings for the app)"
    internal const val UNKNOWN = "this version of their app doesn't know how to do that"

    internal var calendar: CalendarWriter = PhoneCalendarWriter
    internal var clock: ClockSetter = PhoneClock

    /** How [kick] runs what nothing can wait for; tests swap it. */
    internal var background: (Context) -> Unit = { app -> scope.launch { runCatching { drain(app) }.onFailure { Log.w(TAG, "not done", it) } } }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val wanting = MutableStateFlow(false)

    /** True while an event waits for the calendar's permission: the screen in front asks Android, then [answered]. */
    val wants: StateFlow<Boolean> = wanting.asStateFlow()

    /** [drain] from where nothing can wait for it. */
    fun kick(ctx: Context) {
        background(ctx.applicationContext)
    }

    /** Android's answer to the permission [wants] asked for: the events are written, or Elumem is told why not. */
    suspend fun answered(ctx: Context, granted: Boolean) {
        wanting.value = false
        drain(ctx, refused = !granted)
    }

    /**
     * Takes what the server has waiting and does what can be done now. False when signed out, the server wasn't
     * reached, or an outcome is still to be told. [refused]: the person just said no to the calendar's permission.
     */
    internal suspend fun drain(ctx: Context, refused: Boolean = false): Boolean = lock.withLock {
        val app = ctx.applicationContext
        val token = Session.token(app) ?: return@withLock false
        val asks = Api.hands(app) ?: return@withLock false
        // the account left while the server answered: these asks are not this phone's to do any more
        if (Session.tokenNow(app) != token) return@withLock false
        val fore = AppState.foreground.value
        val p = prefs(app)
        var wrote = false
        var ask = false
        for (a in asks) {
            if (p.contains(OUT + a.id)) continue // done already: only its outcome is still on the way
            val out: Outcome? = when (a.kind) {
                "event" -> when {
                    granted(app) -> runCatching { calendar.add(app, a) }.getOrElse { Outcome(false, "the phone's calendar refused it") }.also { wrote = wrote || it.ok }
                    refused -> Outcome(false, REFUSED)
                    else -> { ask = ask || fore; null }
                }
                "alarm" -> if (fore) runCatching { clock.set(app, a) }.getOrElse { Outcome(false, "the phone's clock refused it") } else null
                else -> Outcome(false, UNKNOWN)
            }
            if (out != null) p.edit().putString(OUT + a.id, (if (out.ok) "1" else "0") + out.note).apply()
        }
        wanting.value = ask
        val told = flush(app)
        // the calendar changed: what Elumem sees of it should too
        if (wrote) Senses.kick(app, force = true)
        told
    }

    /** Tells the server each outcome kept; one it has heard (whatever it answered) is forgotten here. */
    private suspend fun flush(app: Context): Boolean {
        val p = prefs(app)
        var all = true
        for ((key, value) in p.all) {
            val id = key.removePrefix(OUT).toLongOrNull()
            val text = value as? String
            if (!key.startsWith(OUT) || id == null || text.isNullOrEmpty()) continue
            if (Api.handDone(app, id, text[0] == '1', text.substring(1))) p.edit().remove(key).apply() else all = false
        }
        return all
    }

    /** Signing out: what was kept is the account's. */
    @SuppressLint("ApplySharedPref")
    internal suspend fun clear(ctx: Context) = lock.withLock {
        prefs(ctx).edit().clear().commit()
        wanting.value = false
    }

    /** Tests only: forget the process-wide state and what a test put in. */
    internal fun reset() {
        wanting.value = false
        calendar = PhoneCalendarWriter
        clock = PhoneClock
        background = { app -> scope.launch { runCatching { drain(app) } } }
    }

    internal fun granted(ctx: Context) = PERMISSIONS.all { Senses.granted(ctx, it) }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/**
 * The phone's own calendar: the person's main one that can be written to (a Google account's, usually, so the event
 * reaches their other devices), with the calendar's own default reminder.
 */
internal object PhoneCalendarWriter : CalendarWriter {
    override fun add(ctx: Context, ask: PhoneAsk): Outcome {
        val (id, name) = pick(ctx) ?: return Outcome(false, "their phone has no calendar that can be written to")
        val values = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, id)
            put(CalendarContract.Events.TITLE, ask.title)
            put(CalendarContract.Events.DTSTART, ask.start)
            put(CalendarContract.Events.DTEND, ask.end)
            put(CalendarContract.Events.ALL_DAY, if (ask.allDay) 1 else 0)
            // an all-day event's midnights are UTC's, as the calendar wants them
            put(CalendarContract.Events.EVENT_TIMEZONE, if (ask.allDay) "UTC" else TimeZone.getDefault().id)
            if (ask.where.isNotBlank()) put(CalendarContract.Events.EVENT_LOCATION, ask.where)
            if (ask.notes.isNotBlank()) put(CalendarContract.Events.DESCRIPTION, ask.notes)
        }
        val uri = ctx.contentResolver.insert(CalendarContract.Events.CONTENT_URI, values) ?: return Outcome(false, "the phone's calendar refused it")
        if (!ask.allDay) runCatching {
            ctx.contentResolver.insert(CalendarContract.Reminders.CONTENT_URI, ContentValues().apply {
                put(CalendarContract.Reminders.EVENT_ID, ContentUris.parseId(uri))
                put(CalendarContract.Reminders.MINUTES, CalendarContract.Reminders.MINUTES_DEFAULT)
                put(CalendarContract.Reminders.METHOD, CalendarContract.Reminders.METHOD_DEFAULT)
            })
        }
        // a calendar named by an address says nothing Elumem needs
        return Outcome(true, if (name.isBlank() || '@' in name) "" else "in their calendar \"$name\"")
    }

    /** The calendar to write in, its id and name: one shown and writable, the account's main one first. */
    private fun pick(ctx: Context): Pair<Long, String>? {
        val columns = arrayOf(CalendarContract.Calendars._ID, CalendarContract.Calendars.CALENDAR_DISPLAY_NAME)
        val where = CalendarContract.Calendars.VISIBLE + " = 1 AND " + CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL + " >= " + CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR
        val order = CalendarContract.Calendars.IS_PRIMARY + " DESC, " + CalendarContract.Calendars._ID + " ASC"
        return ctx.contentResolver.query(CalendarContract.Calendars.CONTENT_URI, columns, where, null, order)?.use { c ->
            if (c.moveToFirst()) c.getLong(0) to c.getString(1)?.trim().orEmpty() else null
        }
    }
}

/**
 * The phone's clock app, asked to set the alarm without showing itself. It is named, never left to Android to
 * find: a phone with two clock apps would otherwise show its "open with" sheet, and no alarm would be set.
 */
internal object PhoneClock : ClockSetter {
    internal const val NONE = "their phone has no clock app that takes alarms"

    override fun set(ctx: Context, ask: PhoneAsk): Outcome {
        val clock = pick(ctx) ?: return Outcome(false, NONE)
        val name = runCatching { clock.loadLabel(ctx.packageManager).toString().trim() }.getOrDefault("")
        val intent = Intent(AlarmClock.ACTION_SET_ALARM)
            .setClassName(clock.activityInfo.packageName, clock.activityInfo.name)
            .putExtra(AlarmClock.EXTRA_HOUR, ask.hour)
            .putExtra(AlarmClock.EXTRA_MINUTES, ask.minute)
            .putExtra(AlarmClock.EXTRA_SKIP_UI, true)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (ask.label.isNotBlank()) intent.putExtra(AlarmClock.EXTRA_MESSAGE, ask.label)
        // the server's weekdays start at 0 on Sunday, the clock's at 1 (java.util.Calendar)
        if (ask.days.isNotEmpty()) intent.putIntegerArrayListExtra(AlarmClock.EXTRA_DAYS, ArrayList(ask.days.filter { it in 0..6 }.map { it + 1 }))
        return try {
            ctx.startActivity(intent)
            Outcome(true, "handed to their clock app" + if (name.isEmpty()) "" else " \"$name\"")
        } catch (_: ActivityNotFoundException) {
            Outcome(false, NONE)
        } catch (_: SecurityException) {
            Outcome(false, "the phone's clock refused it")
        }
    }

    /**
     * The clock app to ask: the only one there is; of several, the one whose alarm rings next (the one the person
     * uses), else the one the phone came with.
     */
    internal fun pick(ctx: Context): ResolveInfo? {
        val all = ctx.packageManager.queryIntentActivities(Intent(AlarmClock.ACTION_SET_ALARM), PackageManager.MATCH_DEFAULT_ONLY)
            .filter { it.activityInfo != null && it.activityInfo.exported }
        if (all.size <= 1) return all.firstOrNull()
        val used = runCatching { ctx.getSystemService(AlarmManager::class.java)?.nextAlarmClock?.showIntent?.creatorPackage }.getOrNull()
        return all.firstOrNull { it.activityInfo.packageName == used }
            ?: all.firstOrNull { (it.activityInfo.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM != 0 }
            ?: all.first()
    }
}
