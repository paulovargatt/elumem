package com.paulo.elumem.push

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.paulo.elumem.R
import com.paulo.elumem.data.Api
import com.paulo.elumem.data.AppState
import com.paulo.elumem.data.ReminderList
import com.paulo.elumem.data.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import java.util.concurrent.TimeUnit

/** One alarm of this phone's: the reminder [rid], due at [due], telling [text]. */
internal data class Slot(val rid: Long, val due: Long, val text: String) {
    val key: String get() = "$rid:$due"
}

/** A reminder put off by this phone alone (the server wasn't reached): shown again at [at]. */
@Serializable
internal data class Later(val rid: Long, val due: Long, val text: String, val at: Long)

/**
 * Reminders that reach the user whatever happens to the push. The phone keeps the server's list
 * (GET /api/reminders) and sets an alarm of its own for each one that is told as it is, so it rings with no
 * network; a push for the same reminder, or the same push again, is the same notification and never a second
 * ring; and whatever this phone shows it tells the server (POST /api/reminders/seen), which pushes a reminder
 * again until some phone says so. The list is fetched when the app starts or comes to the front, when a turn
 * ends (it may have made, moved or cancelled one), when a push arrives and when an alarm rings. All of it is
 * kept in the "reminders" preferences, so alarms can be set again after the phone restarts.
 */
object Reminders {
    private const val TAG = "Elumem.Remind"
    private const val PREFS = "reminders"
    private const val WORK = "reminders"
    private const val LIST = "list"
    private const val ARMED = "armed"
    private const val SHOWN = "shown"
    private const val OWED = "owed"
    private const val LATER = "later"

    const val ACTION_ALARM = "com.paulo.elumem.REMINDER_ALARM"
    const val ACTION_DONE = "com.paulo.elumem.REMINDER_DONE"
    const val ACTION_SNOOZE = "com.paulo.elumem.REMINDER_SNOOZE"
    internal const val EXTRA_RID = "rid"
    internal const val EXTRA_DUE = "due"
    internal const val EXTRA_TEXT = "text"
    internal const val EXTRA_LATER = "later"

    /** "Adiar 1h". */
    internal const val SNOOZE_MINUTES = 60
    /** Android keeps 500 alarms an app at most; the nearest are the ones that matter, and each fetch sets more. */
    private const val MOST = 64
    /** How long what was shown is remembered (a push for it may still come again within the hour). */
    private const val KEEP = 3 * 24 * 3600_000L
    /** How long after its time a reminder nothing showed is still shown (the phone was off, or its alarm late). */
    internal const val LATE = 24 * 3600_000L
    /** How often the job that waits for the network tries before leaving it to the next start of the app. */
    internal const val TRIES = 6

    private val lock = Mutex()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val state = MutableStateFlow<ReminderList?>(null)
    @Volatile private var loaded = false

    /** How the job that waits for the network gets scheduled; tests swap it. */
    internal var schedule: (Context) -> Unit = ::enqueueWork

    /** How [kick] runs what nothing can wait for; tests swap it. */
    internal var background: (Context) -> Unit = { app -> scope.launch { runCatching { settle(app, 20_000) } } }

    /** The pending reminders as last fetched (kept across starts); null before the first fetch. */
    fun list(ctx: Context): StateFlow<ReminderList?> {
        if (!loaded) {
            synchronized(this) {
                if (!loaded) {
                    state.value = cached(ctx.applicationContext)
                    loaded = true
                }
            }
        }
        return state.asStateFlow()
    }

    /**
     * Tells the server what this phone showed, fetches the list, sets the alarms by it, and shows what the server
     * told that no phone showed (a push that never came). False when signed out or the server wasn't reached.
     */
    suspend fun sync(ctx: Context): Boolean = lock.withLock {
        val app = ctx.applicationContext
        val token = Session.token(app) ?: return@withLock false
        flush(app)
        val list = Api.reminders(app) ?: return@withLock false
        // the account left while the server answered (another may have come): nothing of this answer is kept
        if (Session.token(app) != token) return@withLock false
        synchronized(this) {
            save(app, list)
            arm(app, list)
        }
        // with the chat on screen the reminder is there already, Elumem's last message: no notification on top
        val quiet = AppState.foreground.value && AppState.chatOnScreen.value
        for (f in list.unseen) show(app, f.reminder, f.due, f.text, fid = f.id, quiet = quiet)
        if (list.unseen.isNotEmpty()) flush(app)
        true
    }

    /** [sync] from where nothing can wait for it (a push, the app's start, the end of a turn). */
    fun kick(ctx: Context) {
        background(ctx.applicationContext)
    }

    /**
     * [sync] with little time to do it in (a broadcast has seconds): what isn't done by then goes to a job that
     * waits for the network.
     */
    internal suspend fun settle(ctx: Context, within: Long = 8_000) {
        val app = ctx.applicationContext
        if (Session.token(app) == null) return
        val done = withTimeoutOrNull(within) { sync(app) && pending(app).isEmpty() } ?: false
        if (!done) runCatching { schedule(app) }.onFailure { Log.w(TAG, "not scheduled", it) }
    }

    /**
     * The phone restarted (its alarms don't survive that) or the app was updated: the alarms again, from what is
     * kept, with no network. What came due meanwhile is shown now ([arm]).
     */
    fun rearm(ctx: Context) {
        val app = ctx.applicationContext
        // what is kept is read under the same monitor a fetch saves and arms under, so an older list never
        // undoes the alarms of a newer one
        synchronized(this) {
            cached(app)?.let { arm(app, it) }
            for (l in laters(app)) setAlarm(app, Slot(l.rid, l.due, l.text), l.at, later = true)
        }
    }

    /**
     * Cancels a pending reminder from the list. False when the server wasn't reached or didn't take it: the
     * reminder is still in the list, and still rings.
     */
    suspend fun cancel(ctx: Context, id: Long): Boolean {
        val app = ctx.applicationContext
        Api.reminderCancel(app, id)
        return sync(app) && state.value?.reminders.orEmpty().none { it.id == id }
    }

    // ---- internal ----

    /** The alarms a list asks for: every time ahead of each reminder told as it is, the nearest [MOST]. */
    internal fun plan(list: ReminderList, now: Long): List<Slot> = list.reminders
        .filter { it.mode == "say" }
        .flatMap { r -> r.ahead.ifEmpty { listOf(r.due) }.map { Slot(r.id, it, r.text) } }
        .filter { it.due > now }
        .distinctBy { it.key }
        .sortedBy { it.due }
        .take(MOST)

    /**
     * What a list has that came due within [LATE] and has no alarm left to ring for it (the phone was off or
     * restarting at its time, or the system held its alarm back): the latest time of each reminder told as it is.
     */
    internal fun missed(list: ReminderList, now: Long): List<Slot> = list.reminders
        .filter { it.mode == "say" }
        .mapNotNull { r ->
            r.ahead.ifEmpty { listOf(r.due) }.filter { it <= now && it > now - LATE }.maxOrNull()?.let { Slot(r.id, it, r.text) }
        }

    /**
     * Sets the alarms of [list] and cancels the ones set before that it no longer has. What it has that came due
     * already is shown now, if nothing showed it: no alarm is left for it, and with no network no push or list
     * brings it (one the server cancelled meanwhile is shown too: this phone can't know).
     */
    internal fun arm(ctx: Context, list: ReminderList, now: Long = System.currentTimeMillis()) {
        synchronized(this) {
            val want = plan(list, now)
            val keys = want.map { it.key }.toSet()
            val p = prefs(ctx)
            for (old in p.getStringSet(ARMED, null).orEmpty() - keys) {
                val (rid, due) = parse(old) ?: continue
                cancelAlarm(ctx, rid, due, later = false)
            }
            for (s in want) setAlarm(ctx, s, s.due, later = false)
            p.edit().putStringSet(ARMED, keys).apply()
            if (Session.tokenNow(ctx) != null) {
                for (s in missed(list, now)) show(ctx, s.rid, s.due, s.text, late = true)
            }
        }
    }

    /**
     * A reminder come due, however it got here (this phone's alarm, a push, the same push again, the list):
     * shown once, and owed to the server as shown. [fid]: the server's telling of it, when it was the server that
     * told. [again]: one put off by this phone, shown anew. [quiet]: marked and owed, not notified. [late]: found
     * past its time in the list ([arm]); owed only if shown now, since the list still has for a moment what an
     * alarm just showed and told. True if it was notified now.
     */
    internal fun show(
        ctx: Context, rid: Long, due: Long, text: String,
        fid: Long? = null, title: String? = null, again: Boolean = false, quiet: Boolean = false, late: Boolean = false,
    ): Boolean {
        val app = ctx.applicationContext
        val fresh = mark(app, rid, due) || again
        if (!again && (fresh || !late)) owe(app, rid, due, fid)
        if (!fresh || quiet) return false
        val msg = PushMessage("reminder", title ?: app.getString(R.string.reminder_title), text, due, rid, due, fid)
        Notifications.showReminder(app, msg)
        return true
    }

    /** This phone's alarm for a reminder rang. True if it was shown (not if a push had shown it already). */
    internal suspend fun rang(ctx: Context, rid: Long, due: Long, text: String, later: Boolean): Boolean {
        val app = ctx.applicationContext
        if (later) putOff(app) { all -> all.filterNot { it.rid == rid && it.due == due } }
        if (Session.token(app) == null) return false
        return show(app, rid, due, text, again = later)
    }

    /**
     * "Adiar 1h": on the server when it can be reached (a new reminder, on every phone, in the list); if not,
     * by this phone alone, which shows the same one again in an hour. True if the server took it.
     */
    internal suspend fun snooze(ctx: Context, rid: Long, due: Long, text: String, now: Long = System.currentTimeMillis()): Boolean {
        val app = ctx.applicationContext
        Notifications.clearReminder(app, rid, due)
        val taken = withTimeoutOrNull(6_000) {
            flush(app)
            Api.reminderSnooze(app, rid, due, SNOOZE_MINUTES)
        } ?: false
        if (taken) return true
        val at = now + SNOOZE_MINUTES * 60_000L
        putOff(app) { all -> all.filterNot { it.rid == rid && it.due == due } + Later(rid, due, text, at) }
        setAlarm(app, Slot(rid, due, text), at, later = true)
        return false
    }

    /** What this phone showed and the server doesn't know yet, as "rid:due:fid" (fid 0: shown by the alarm). */
    internal fun pending(ctx: Context): Set<String> = prefs(ctx).getStringSet(OWED, null).orEmpty().toSet()

    /** Tells the server what this phone showed. True when nothing is left to tell. */
    internal suspend fun flush(ctx: Context): Boolean {
        for (one in pending(ctx)) {
            val n = one.split(":").mapNotNull { it.toLongOrNull() }
            if (n.size == 3 && !Api.reminderSeen(ctx, n[2].takeIf { it > 0 }, n[0], n[1])) return false
            paid(ctx, one)
        }
        return true
    }

    /** A button of a reminder's notification ([ACTION_DONE], [ACTION_SNOOZE]). */
    internal fun action(ctx: Context, action: String, rid: Long, due: Long, text: String): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, 0, intent(ctx, action, rid, due, text, later = false),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /**
     * Sign-out: nothing of the account that left rings, shows or is told later. After any fetch under way (it
     * keeps nothing once the session is gone), so none sets its alarms again behind this.
     */
    @SuppressLint("ApplySharedPref")
    internal suspend fun clear(ctx: Context) = lock.withLock {
        val app = ctx.applicationContext
        synchronized(this) {
            val p = prefs(app)
            for (k in p.getStringSet(ARMED, null).orEmpty()) {
                val (rid, due) = parse(k) ?: continue
                cancelAlarm(app, rid, due, later = false)
            }
            for (l in laters(app)) cancelAlarm(app, l.rid, l.due, later = true)
            p.edit().clear().commit()
            state.value = null
        }
        Notifications.clearReminders(app)
        runCatching { WorkManager.getInstance(app).cancelUniqueWork(WORK) }
        Unit
    }

    /** Tests only: forget the process-wide state (each Robolectric test has its own files). */
    internal fun reset() {
        state.value = null
        loaded = false
    }

    /** True the first time (rid, due) is shown on this phone. */
    @SuppressLint("ApplySharedPref")
    private fun mark(ctx: Context, rid: Long, due: Long, now: Long = System.currentTimeMillis()): Boolean {
        return synchronized(this) {
            val p = prefs(ctx)
            val old = p.getStringSet(SHOWN, null).orEmpty()
            val key = "$rid:$due"
            if (key in old) {
                false
            } else {
                val kept = old.filter { (parse(it)?.second ?: 0L) > now - KEEP }.toSet() + key
                p.edit().putStringSet(SHOWN, kept).commit()
                true
            }
        }
    }

    @SuppressLint("ApplySharedPref")
    private fun owe(ctx: Context, rid: Long, due: Long, fid: Long?) {
        synchronized(this) {
            val p = prefs(ctx)
            p.edit().putStringSet(OWED, p.getStringSet(OWED, null).orEmpty() + "$rid:$due:${fid ?: 0L}").commit()
        }
    }

    @SuppressLint("ApplySharedPref")
    private fun paid(ctx: Context, one: String) {
        synchronized(this) {
            val p = prefs(ctx)
            p.edit().putStringSet(OWED, p.getStringSet(OWED, null).orEmpty() - one).commit()
        }
    }

    /** "rid:due" (the head of a longer key too) as its two numbers. */
    private fun parse(key: String): Pair<Long, Long>? {
        val n = key.split(":")
        val rid = n.getOrNull(0)?.toLongOrNull() ?: return null
        val due = n.getOrNull(1)?.toLongOrNull() ?: return null
        return rid to due
    }

    /** Whether this phone lets the reminders' alarms ring at their minute (else up to an hour late: [setAlarm]). */
    fun exact(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 31 || ctx.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() != false

    /**
     * At the minute when the system lets this app be exact (SCHEDULE_EXACT_ALARM: given on Android 12 and 13, the
     * person's leave from 14 on, asked for in Ajustes); else when the system finds fit, still through Doze: up to an
     * hour late. The server's push, at the minute, covers what an alarm misses while there is a network.
     */
    private fun setAlarm(ctx: Context, s: Slot, at: Long, later: Boolean) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = alarm(ctx, s.rid, s.due, s.text, later)
        runCatching {
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            }
        }.onFailure { Log.w(TAG, "alarm not set", it) }
    }

    private fun cancelAlarm(ctx: Context, rid: Long, due: Long, later: Boolean) {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        runCatching { am.cancel(alarm(ctx, rid, due, "", later)) }
    }

    private fun alarm(ctx: Context, rid: Long, due: Long, text: String, later: Boolean): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, 0, intent(ctx, ACTION_ALARM, rid, due, text, later),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /**
     * To ReminderReceiver. The data is what tells one reminder's intents from another's (extras don't), so each
     * has its own alarm and its own buttons; a put-off one has its own too, apart from the first alarm's.
     */
    private fun intent(ctx: Context, action: String, rid: Long, due: Long, text: String, later: Boolean): Intent =
        Intent(ctx, ReminderReceiver::class.java)
            .setAction(action)
            .setData(Uri.parse("elumem://reminder/$rid/$due" + if (later) "/later" else ""))
            .putExtra(EXTRA_RID, rid)
            .putExtra(EXTRA_DUE, due)
            .putExtra(EXTRA_TEXT, text)
            .putExtra(EXTRA_LATER, later)

    private fun cached(ctx: Context): ReminderList? = prefs(ctx).getString(LIST, null)?.let {
        runCatching { Api.json.decodeFromString(ReminderList.serializer(), it) }.getOrNull()
    }

    private fun save(ctx: Context, list: ReminderList) {
        prefs(ctx).edit().putString(LIST, Api.json.encodeToString(ReminderList.serializer(), list)).apply()
        state.value = list
        loaded = true
    }

    private fun laters(ctx: Context): List<Later> = prefs(ctx).getString(LATER, null)?.let {
        runCatching { Api.json.decodeFromString(ListSerializer(Later.serializer()), it) }.getOrNull()
    }.orEmpty()

    /** Changes what this phone put off, one change at a time (two put-off ones may ring together). */
    @SuppressLint("ApplySharedPref")
    private fun putOff(ctx: Context, change: (List<Later>) -> List<Later>) {
        synchronized(this) {
            val all = change(laters(ctx))
            prefs(ctx).edit().putString(LATER, Api.json.encodeToString(ListSerializer(Later.serializer()), all)).commit()
        }
    }

    /** One unique job: a second ask while one waits changes nothing. */
    private fun enqueueWork(app: Context) {
        val req = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(app).enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, req)
    }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** What a phone with no network could not do then: tell the server what it showed, and fetch the list. */
class ReminderWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        if (Session.token(app) == null) return Result.success()
        val done = Reminders.sync(app) && Reminders.pending(app).isEmpty()
        return if (done || runAttemptCount >= Reminders.TRIES) Result.success() else Result.retry()
    }
}
