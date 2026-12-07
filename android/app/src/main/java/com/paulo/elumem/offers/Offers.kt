package com.paulo.elumem.offers

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.paulo.elumem.MainActivity
import com.paulo.elumem.R
import com.paulo.elumem.data.Api
import com.paulo.elumem.data.AppState
import com.paulo.elumem.data.Offer
import com.paulo.elumem.data.OfferOption
import com.paulo.elumem.data.OfferTap
import com.paulo.elumem.data.Session
import com.paulo.elumem.hands.Hands
import com.paulo.elumem.push.Notifications
import com.paulo.elumem.push.Reminders
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * What Elumem offers to do for a thing the person needs and gave no time for (the server's Offer.ts): a reminder,
 * an event in the calendar or an alarm, with one or two times it judges fit. The person never types: a tap on a
 * time schedules it, "Agora não" refuses it.
 *
 * - In the chat an offer is a card above the composer ([open]); one made while the person was away (Elumem's
 *   night) comes by push in the morning, as a notification with the same buttons ([pushed]).
 * - A tap is told to the server ([take]), which makes the reminder, or asks this phone for the event or the alarm
 *   (hands/Hands.kt does those; an alarm needs the app in front, so its button opens the app).
 * - Writing in the chat instead of tapping closes what was offered ([wrote]): the server does the same, and
 *   Elumem reads the message as the answer.
 *
 * The list is fetched (GET /api/offers) when the app starts, comes back in front, a turn ends, and a push comes.
 * A refusal the server didn't hear is kept and told again at the next fetch.
 */
object Offers {
    private const val TAG = "Offers"
    private const val PREFS = "offers"
    private const val NO = "no:"

    const val ACTION_TAKE = "com.paulo.elumem.OFFER_TAKE"
    const val ACTION_REFUSE = "com.paulo.elumem.OFFER_REFUSE"
    const val EXTRA_ID = "oid"
    const val EXTRA_PICK = "pick"

    /** How [kick] runs what nothing can wait for; tests swap it. */
    internal var background: (Context) -> Unit = { app -> scope.launch { runCatching { sync(app) }.onFailure { Log.w(TAG, "not fetched", it) } } }

    /** How a tap's outcome is said while the chat is not on screen (a tap on a notification's button); tests swap it. */
    internal var toast: (Context, String) -> Unit = ::popup

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val json = Json { ignoreUnknownKeys = true }
    private val state = MutableStateFlow<List<Offer>>(emptyList())
    private val said = MutableSharedFlow<String>(extraBufferCapacity = 4, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Those answered here (a fetch that left before the answer must not bring one back). */
    private val answered = mutableSetOf<Long>()

    /** The offers waiting for a tap, the oldest first. */
    val open: StateFlow<List<Offer>> = state.asStateFlow()

    /** What a tap came to, in words for the chat screen to show while it is in front. */
    val notices: SharedFlow<String> = said.asSharedFlow()

    /** [sync] from where nothing can wait for it. */
    fun kick(ctx: Context) {
        background(ctx.applicationContext)
    }

    /**
     * Fetches what waits for a tap, after telling the server any refusal it hasn't heard. False when signed out or
     * the server wasn't reached.
     */
    internal suspend fun sync(ctx: Context): Boolean = lock.withLock {
        val app = ctx.applicationContext
        val token = Session.token(app) ?: return@withLock false
        val p = prefs(app)
        for (key in p.all.keys) {
            val id = key.removePrefix(NO).toLongOrNull()
            if (key.startsWith(NO) && id != null && Api.offerRefuse(app, id)) p.edit().remove(key).apply()
        }
        val got = Api.offers(app) ?: return@withLock false
        // the account left while the server answered: these are not this phone's to show any more
        if (Session.tokenNow(app) != token) return@withLock false
        val gone = synchronized(answered) { answered.toSet() }
        val list = got.filter { it.id !in gone && it.options.isNotEmpty() }
        state.value = list
        // one answered on another phone, or past its time, leaves this phone's notifications too
        Notifications.keepOffers(app, list.map { it.id }.toSet())
        true
    }

    /**
     * A tap on time [n] of the offer [id], from its card or its notification. Done or no longer valid, the offer
     * leaves the screen; with no server it stays, to be tapped again. What it came to is said either way.
     */
    suspend fun take(ctx: Context, id: Long, n: Int): OfferTap {
        val app = ctx.applicationContext
        val tap = Api.offerTake(app, id, n)
        if (tap != OfferTap.Offline) drop(app, id)
        when (tap) {
            is OfferTap.Done -> {
                // what the tap made: a reminder to ring here, or something for this phone to do
                Reminders.kick(app)
                Hands.kick(app)
                say(app, app.getString(done(tap.kind)))
            }
            is OfferTap.Gone -> say(app, tap.message)
            OfferTap.Offline -> say(app, app.getString(R.string.offer_offline))
        }
        return tap
    }

    /** "Agora não": gone from the screen at once; the server is told now, or at the next fetch. */
    suspend fun refuse(ctx: Context, id: Long) {
        val app = ctx.applicationContext
        drop(app, id)
        prefs(app).edit().putBoolean(NO + id, true).apply()
        if (Api.offerRefuse(app, id)) prefs(app).edit().remove(NO + id).apply()
    }

    /**
     * The person wrote in the chat with offers before them: those are closed (the server closes them as the message
     * arrives), and Elumem reads the message as their answer.
     */
    fun wrote(ctx: Context) {
        val app = ctx.applicationContext
        state.value.forEach { Notifications.clearOffer(app, it.id) }
        state.value = emptyList()
    }

    /**
     * A push of type "offer": one made while the person was away. Shown as a notification with a button per time,
     * unless the chat is on screen (its card shows there). True if [data] was one.
     */
    internal fun pushed(ctx: Context, data: Map<String, String>): Boolean {
        if (data["type"] != "offer") return false
        val app = ctx.applicationContext
        if (Session.account(app).value == null) return true
        val offer = parse(data)
        if (offer != null && !(AppState.chatOnScreen.value && AppState.foreground.value)) {
            Notifications.showOffer(app, offer, data["title"]?.takeIf { it.isNotBlank() } ?: app.getString(title(offer.kind)))
        }
        kick(app)
        return true
    }

    /** The offer a push tells of; null when it says too little to show buttons for. */
    internal fun parse(data: Map<String, String>): Offer? {
        val id = data["oid"]?.toLongOrNull() ?: return null
        val text = data["body"]?.trim().orEmpty()
        val options = runCatching { json.decodeFromString(ListSerializer(OfferOption.serializer()), data["opts"].orEmpty()) }.getOrDefault(emptyList())
        if (text.isEmpty() || options.isEmpty()) return null
        return Offer(
            id, data["kind"].orEmpty(), text, data["where"].orEmpty(),
            data["days"].orEmpty().split(',').mapNotNull { it.trim().toIntOrNull() }, data["until"]?.toLongOrNull() ?: 0, options,
        )
    }

    /**
     * A notification's button that opened the app (an alarm's time, or an event's while the calendar isn't allowed
     * yet: both need the app in front). Once per intent: what it carried is taken out of it.
     */
    fun tapped(ctx: Context, intent: Intent): Boolean {
        if (intent.action != ACTION_TAKE) return false
        val id = intent.getLongExtra(EXTRA_ID, -1)
        val n = intent.getIntExtra(EXTRA_PICK, -1)
        // the same intent comes again when the app is reopened from the recent apps
        val again = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        intent.removeExtra(EXTRA_ID)
        if (id < 0 || n < 0 || again) return false
        val app = ctx.applicationContext
        scope.launch { runCatching { take(app, id, n) }.onFailure { Log.w(TAG, "tap not taken", it) } }
        return true
    }

    /** What a time's button of a notification does: told from the background, or with the app opened first. */
    internal fun action(ctx: Context, offer: Offer, n: Int): PendingIntent {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        // the clock app can only be called, and the calendar's permission only asked, with the app in front
        val front = offer.kind == "alarm" || (offer.kind == "event" && !Hands.granted(ctx))
        if (!front) return PendingIntent.getBroadcast(ctx, 0, intent(ctx, OfferReceiver::class.java, ACTION_TAKE, offer.id, n), flags)
        val open = intent(ctx, MainActivity::class.java, ACTION_TAKE, offer.id, n)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(ctx, 0, open, flags)
    }

    /** What "Agora não" on a notification does. */
    internal fun refusal(ctx: Context, id: Long): PendingIntent = PendingIntent.getBroadcast(
        ctx, 0, intent(ctx, OfferReceiver::class.java, ACTION_REFUSE, id, -1), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    /** The data is what tells one button's intent from another's (extras don't). */
    private fun intent(ctx: Context, to: Class<*>, action: String, id: Long, n: Int): Intent =
        Intent(ctx, to).setAction(action).setData(Uri.parse("elumem://offer/$id/$n")).putExtra(EXTRA_ID, id).putExtra(EXTRA_PICK, n)

    /**
     * A time as its button says it: "Hoje · 19:00", "Amanhã · 09:00", "Sáb · 09:00", "Sáb, 19/12 · 09:00"; an
     * all-day event's is its day alone; an alarm's is the hour on the clock.
     */
    fun label(ctx: Context, offer: Offer, option: OfferOption, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
        if (offer.kind == "alarm" || option.hour >= 0) return clock(option.hour.coerceAtLeast(0), option.minute)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        if (option.allDay) return day(ctx, Instant.ofEpochMilli(option.at).atZone(ZoneOffset.UTC).toLocalDate(), today)
        val at = Instant.ofEpochMilli(option.at).atZone(zone)
        return day(ctx, at.toLocalDate(), today) + " · " + clock(at.hour, at.minute)
    }

    /** What stands under an offer's text: where an event is, the days an alarm repeats on; "" when neither. */
    fun detail(ctx: Context, offer: Offer): String = when {
        offer.kind == "event" && offer.where.isNotBlank() -> offer.where.trim()
        offer.kind == "alarm" && offer.days.isNotEmpty() -> {
            val names = ctx.resources.getStringArray(R.array.offer_weekdays)
            ctx.getString(R.string.offer_repeats, offer.days.filter { it in 0..6 }.sorted().joinToString(", ") { names[it].lowercase(Locale("pt", "BR")) })
        }
        else -> ""
    }

    /** What an offer is called, by its kind: on its card and as its notification's title. */
    fun title(kind: String): Int = when (kind) {
        "event" -> R.string.offer_event
        "alarm" -> R.string.offer_alarm
        else -> R.string.offer_remind
    }

    /** Signing out: what was offered, and what was kept to tell, is the account's. */
    @SuppressLint("ApplySharedPref")
    internal suspend fun clear(ctx: Context) = lock.withLock {
        prefs(ctx).edit().clear().commit()
        synchronized(answered) { answered.clear() }
        state.value = emptyList()
        Notifications.keepOffers(ctx.applicationContext, emptySet())
    }

    /** Tests only: forget the process-wide state and what a test put in. */
    internal fun reset() {
        state.value = emptyList()
        synchronized(answered) { answered.clear() }
        background = { app -> scope.launch { runCatching { sync(app) } } }
        toast = ::popup
    }

    private fun drop(app: Context, id: Long) {
        synchronized(answered) { answered.add(id) }
        state.value = state.value.filter { it.id != id }
        Notifications.clearOffer(app, id)
    }

    private fun say(app: Context, text: String) {
        if (AppState.chatOnScreen.value && AppState.foreground.value) said.tryEmit(text) else toast(app, text)
    }

    private fun done(kind: String): Int = when (kind) {
        "event" -> R.string.offer_done_event
        "alarm" -> R.string.offer_done_alarm
        else -> R.string.offer_done_remind
    }

    private fun day(ctx: Context, date: LocalDate, today: LocalDate): String {
        val ahead = ChronoUnit.DAYS.between(today, date)
        val week = ctx.resources.getStringArray(R.array.offer_weekdays)[date.dayOfWeek.value % 7]
        return when {
            ahead == 0L -> ctx.getString(R.string.offer_today)
            ahead == 1L -> ctx.getString(R.string.offer_tomorrow)
            ahead in 2..6 -> week
            else -> "$week, " + "%02d/%02d".format(Locale.ROOT, date.dayOfMonth, date.monthValue)
        }
    }

    private fun clock(hour: Int, minute: Int) = "%02d:%02d".format(Locale.ROOT, hour, minute)

    private fun popup(app: Context, text: String) {
        Handler(Looper.getMainLooper()).post { runCatching { Toast.makeText(app, text, Toast.LENGTH_LONG).show() } }
    }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}
