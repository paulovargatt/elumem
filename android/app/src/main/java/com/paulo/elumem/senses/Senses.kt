package com.paulo.elumem.senses

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.CancellationSignal
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.paulo.elumem.data.Api
import com.paulo.elumem.data.AppState
import com.paulo.elumem.data.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/** A city as the phone names it: never coordinates. */
data class SensePlace(val city: String, val region: String, val country: String)

/** A calendar event as told: for an all-day one, [start] and [end] are UTC midnights (as the calendar keeps them). */
data class SenseEvent(val title: String, val start: Long, val end: Long, val allDay: Boolean, val where: String)

/** Where the phone is, as a city (null: not known now). */
internal fun interface PlaceSource {
    suspend fun where(ctx: Context): SensePlace?
}

/** The calendar's events that touch [from]..[to] (ms). */
internal fun interface CalendarSource {
    fun events(ctx: Context, from: Long, to: Long): List<SenseEvent>
}

/**
 * What the phone tells Elumem by itself (the server's Senses.ts, POST /api/senses): the city the person is in and
 * their calendar's next days. Each is the person's own choice in Ajustes, off until they turn it on, and each needs
 * its Android permission; one taken away in the system's settings turns its choice off here and tells the server
 * to forget.
 *
 * The city is told only while the app is in front (no background location is ever asked for), at most every
 * [EVERY]; the calendar also from a job twice a day, so a week ahead is known even if the app stays closed.
 */
object Senses {
    private const val TAG = "Senses"
    private const val PREFS = "senses"
    private const val PLACE = "place"
    private const val CALENDAR = "calendar"
    private const val FORGET_PLACE = "forget_place"
    private const val FORGET_CALENDAR = "forget_calendar"
    private const val SENT = "sent"
    private const val WORK = "senses"

    /** How often the phone tells, at most, when nothing asks it to tell now. */
    internal const val EVERY = 30 * 60_000L

    /** How far ahead the calendar is read, and the most events told. */
    internal const val AHEAD = 14 * 86_400_000L
    internal const val MOST = 40

    /** What the person turned on. */
    data class Choice(val place: Boolean = false, val calendar: Boolean = false)

    internal var places: PlaceSource = PhonePlaces
    internal var calendars: CalendarSource = PhoneCalendar
    internal var now: () -> Long = System::currentTimeMillis

    /** Keeps or drops the job that tells the calendar with the app closed (tests: no WorkManager). */
    internal var schedule: (Context, Boolean) -> Unit = ::work

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val state = MutableStateFlow(Choice())
    @Volatile private var loaded = false

    /** The choices, for Ajustes. */
    fun choice(ctx: Context): StateFlow<Choice> {
        if (!loaded) {
            state.value = read(ctx)
            loaded = true
        }
        return state.asStateFlow()
    }

    /** Tests only: forget the process-wide state and the sources a test put in. */
    internal fun reset() {
        loaded = false
        state.value = Choice()
        places = PhonePlaces
        calendars = PhoneCalendar
        now = System::currentTimeMillis
        schedule = ::work
    }

    private fun read(ctx: Context): Choice = prefs(ctx).let { Choice(it.getBoolean(PLACE, false), it.getBoolean(CALENDAR, false)) }

    /** Turns the city on (its permission already given) or off, and tells the server now. */
    suspend fun setPlace(ctx: Context, on: Boolean) = set(ctx, PLACE, FORGET_PLACE, on)

    /** Turns the calendar on (its permission already given) or off, and tells the server now. */
    suspend fun setCalendar(ctx: Context, on: Boolean) = set(ctx, CALENDAR, FORGET_CALENDAR, on)

    private suspend fun set(ctx: Context, key: String, forget: String, on: Boolean) {
        val app = ctx.applicationContext
        // turned off: the server forgets, now or at the next report if it can't be reached
        prefs(app).edit().putBoolean(key, on).putBoolean(forget, !on).apply()
        state.value = read(app)
        job(app)
        report(app, force = true)
    }

    /**
     * [report] from where nothing can wait for it (the app's start, its return to the front). [force]: now, whenever
     * it last told (the calendar just changed: Hands).
     */
    fun kick(ctx: Context, force: Boolean = false) {
        val app = ctx.applicationContext
        scope.launch { runCatching { job(app); report(app, force) }.onFailure { Log.w(TAG, "not told", it) } }
    }

    /**
     * Tells the server what is on, and to forget what was turned off. False when there was something to tell and
     * the server didn't take it. [place]: false from the job, which runs with the app closed.
     */
    internal suspend fun report(ctx: Context, force: Boolean = false, place: Boolean = AppState.foreground.value): Boolean = lock.withLock {
        val app = ctx.applicationContext
        val token = Session.token(app) ?: return@withLock false
        val p = prefs(app)
        val at = now()
        if (!force && at - p.getLong(SENT, 0) in 0 until EVERY) return@withLock true
        // a permission taken away in the system's settings is the choice turned off
        if (p.getBoolean(PLACE, false) && !granted(app, Manifest.permission.ACCESS_COARSE_LOCATION)) p.edit().putBoolean(PLACE, false).putBoolean(FORGET_PLACE, true).apply()
        if (p.getBoolean(CALENDAR, false) && !granted(app, Manifest.permission.READ_CALENDAR)) p.edit().putBoolean(CALENDAR, false).putBoolean(FORGET_CALENDAR, true).apply()
        state.value = read(app)
        val where = if (place && p.getBoolean(PLACE, false)) runCatching { places.where(app) }.getOrNull() else null
        val events = if (p.getBoolean(CALENDAR, false)) runCatching { calendars.events(app, at, at + AHEAD) }.getOrNull() else null
        val forgetPlace = p.getBoolean(FORGET_PLACE, false)
        val forgetCalendar = p.getBoolean(FORGET_CALENDAR, false)
        if (where == null && events == null && !forgetPlace && !forgetCalendar) return@withLock true
        val body = buildJsonObject {
            if (where != null) put("place", buildJsonObject { put("city", where.city); put("region", where.region); put("country", where.country) })
            else if (forgetPlace) put("place", JsonNull)
            if (events != null) put("events", buildJsonArray {
                for (e in events.take(MOST)) add(buildJsonObject {
                    put("title", e.title); put("start", e.start); put("end", e.end); put("all_day", e.allDay); put("where", e.where)
                })
            }) else if (forgetCalendar) put("events", JsonNull)
        }
        // the account changed while the phone was asked: what was read is not the new one's to tell
        if (Session.tokenNow(app) != token) return@withLock false
        val ok = Api.senses(app, body.toString())
        if (ok) p.edit().putLong(SENT, at).also {
            if (forgetPlace) it.remove(FORGET_PLACE)
            if (forgetCalendar) it.remove(FORGET_CALENDAR)
        }.apply()
        ok
    }

    /** The job that keeps the calendar told with the app closed: there while the calendar is on, gone otherwise. */
    private fun job(app: Context) {
        runCatching { schedule(app, prefs(app).getBoolean(CALENDAR, false) && Session.tokenNow(app) != null) }.onFailure { Log.w(TAG, "job not set", it) }
    }

    private fun work(app: Context, on: Boolean) {
        val work = WorkManager.getInstance(app)
        if (on) {
            val req = PeriodicWorkRequestBuilder<SensesWorker>(12, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            work.enqueueUniquePeriodicWork(WORK, ExistingPeriodicWorkPolicy.KEEP, req)
        } else {
            work.cancelUniqueWork(WORK)
        }
    }

    /** Signing out: the choices are the account's, and this phone tells nothing more. */
    @SuppressLint("ApplySharedPref")
    internal suspend fun clear(ctx: Context) = lock.withLock {
        val app = ctx.applicationContext
        prefs(app).edit().clear().commit()
        state.value = Choice()
        runCatching { schedule(app, false) }
        Unit
    }

    internal fun granted(ctx: Context, permission: String) = ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED

    internal fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** The calendar told with the app closed (never the city: that needs the app in front). */
class SensesWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        if (Session.token(app) == null) return Result.success()
        return if (Senses.report(app, force = true, place = false) || runAttemptCount >= 3) Result.success() else Result.retry()
    }
}

/**
 * The phone's coarse location, named by its own geocoder. The point itself never leaves this object: only the last
 * one named is kept (rounded), so a phone that hasn't moved asks the geocoder nothing.
 */
internal object PhonePlaces : PlaceSource {
    private const val LAT = "geo_lat"
    private const val LON = "geo_lon"
    private const val CITY = "geo_city"
    private const val REGION = "geo_region"
    private const val COUNTRY = "geo_country"

    /** A fix this fresh is used as it is; one older than [OLD] is not used at all. */
    private const val FRESH = 2 * 3_600_000L
    private const val OLD = 12 * 3_600_000L
    private const val WAIT = 8_000L

    /** Closer than this to the last point named: the same city, without asking again. */
    private const val NEAR = 3_000f

    override suspend fun where(ctx: Context): SensePlace? {
        if (!Senses.granted(ctx, Manifest.permission.ACCESS_COARSE_LOCATION)) return null
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return null
        val fix = fix(ctx, lm) ?: return null
        val p = Senses.prefs(ctx)
        val city = p.getString(CITY, null)
        if (city != null && p.contains(LAT)) {
            val far = FloatArray(1)
            Location.distanceBetween(fix.latitude, fix.longitude, p.getFloat(LAT, 0f).toDouble(), p.getFloat(LON, 0f).toDouble(), far)
            if (far[0] < NEAR) return SensePlace(city, p.getString(REGION, "").orEmpty(), p.getString(COUNTRY, "").orEmpty())
        }
        val named = name(ctx, fix.latitude, fix.longitude) ?: return null
        p.edit()
            .putFloat(LAT, Math.round(fix.latitude * 100) / 100f).putFloat(LON, Math.round(fix.longitude * 100) / 100f)
            .putString(CITY, named.city).putString(REGION, named.region).putString(COUNTRY, named.country)
            .apply()
        return named
    }

    @SuppressLint("MissingPermission")
    private suspend fun fix(ctx: Context, lm: LocationManager): Location? {
        val at = System.currentTimeMillis()
        val providers = runCatching { lm.getProviders(true) }.getOrDefault(emptyList())
        val last = providers.mapNotNull { runCatching { lm.getLastKnownLocation(it) }.getOrNull() }.maxByOrNull { it.time }
        if (last != null && at - last.time < FRESH) return last
        val provider = listOf("fused", LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER).firstOrNull { it in providers }
        val now = if (provider == null) null else withTimeoutOrNull(WAIT) {
            suspendCancellableCoroutine<Location?> { cont ->
                val signal = CancellationSignal()
                cont.invokeOnCancellation { signal.cancel() }
                runCatching {
                    LocationManagerCompat.getCurrentLocation(lm, provider, signal, ContextCompat.getMainExecutor(ctx)) { if (cont.isActive) cont.resume(it) }
                }.onFailure { if (cont.isActive) cont.resume(null) }
            }
        }
        return now ?: last?.takeIf { at - it.time < OLD }
    }

    @Suppress("DEPRECATION")
    private suspend fun name(ctx: Context, lat: Double, lon: Double): SensePlace? {
        if (!Geocoder.isPresent()) return null
        val geocoder = Geocoder(ctx, Locale.forLanguageTag("pt-BR"))
        val found = withTimeoutOrNull(WAIT) {
            if (Build.VERSION.SDK_INT >= 33) suspendCancellableCoroutine { cont ->
                runCatching {
                    geocoder.getFromLocation(lat, lon, 1, object : Geocoder.GeocodeListener {
                        override fun onGeocode(addresses: MutableList<android.location.Address>) { if (cont.isActive) cont.resume(addresses.firstOrNull()) }
                        override fun onError(errorMessage: String?) { if (cont.isActive) cont.resume(null) }
                    })
                }.onFailure { if (cont.isActive) cont.resume(null) }
            } else withContext(Dispatchers.IO) { runCatching { geocoder.getFromLocation(lat, lon, 1)?.firstOrNull() }.getOrNull() }
        } ?: return null
        val city = (found.locality ?: found.subAdminArea)?.trim().orEmpty()
        if (city.isEmpty()) return null
        return SensePlace(city, found.adminArea?.trim().orEmpty(), found.countryName?.trim().orEmpty())
    }
}

/** The phone's own calendars: what is shown in them, not cancelled and not declined; a title, its time and place. */
internal object PhoneCalendar : CalendarSource {
    private val COLUMNS = arrayOf(
        CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.END,
        CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.EVENT_LOCATION,
        CalendarContract.Instances.STATUS, CalendarContract.Instances.SELF_ATTENDEE_STATUS,
    )

    override fun events(ctx: Context, from: Long, to: Long): List<SenseEvent> {
        if (!Senses.granted(ctx, Manifest.permission.READ_CALENDAR)) return emptyList()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().also { ContentUris.appendId(it, from); ContentUris.appendId(it, to) }.build()
        val out = ArrayList<SenseEvent>()
        ctx.contentResolver.query(uri, COLUMNS, CalendarContract.Instances.VISIBLE + " = 1", null, CalendarContract.Instances.BEGIN + " ASC")?.use { c ->
            while (c.moveToNext() && out.size < Senses.MOST) {
                val title = c.getString(0)?.trim().orEmpty()
                if (title.isEmpty()) continue
                if (c.getInt(5) == CalendarContract.Events.STATUS_CANCELED) continue
                if (c.getInt(6) == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED) continue
                out += SenseEvent(title, c.getLong(1), c.getLong(2), c.getInt(3) == 1, c.getString(4)?.trim().orEmpty())
            }
        }
        return out
    }
}
