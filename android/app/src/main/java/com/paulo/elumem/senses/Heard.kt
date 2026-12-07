package com.paulo.elumem.senses

import android.annotation.SuppressLint
import android.app.Notification
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.paulo.elumem.data.Api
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
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.concurrent.TimeUnit

/** One line of a conversation as its notification shows it. [from] null: the person themself, answering from the notification. */
data class HeardLine(val from: String?, val text: String, val at: Long)

/** A conversation's notification, read. [key] names the conversation on this phone only: it never leaves it. */
data class HeardNote(val key: String, val title: String, val group: Boolean, val lines: List<HeardLine>)

/** A conversation this phone has heard: the time of the last line taken from it, so none is taken twice. */
@Serializable
internal data class HeardSeen(val key: String, val last: Long)

@Serializable
internal data class HeardMsg(val chat: String, val group: Boolean, val from: String, val me: Boolean, val text: String, val at: Long)

/**
 * What the phone overhears for Elumem (the server's Heard.ts, POST /api/heard): the messages that reach the person
 * on WhatsApp, read off the notifications WhatsApp itself shows. Off until the person turns it on in Ajustes and
 * gives Android's "acesso a notificações"; from then on every conversation that notifies is heard, groups too,
 * with nothing more to choose (one muted in WhatsApp shows no notification, so it is never heard).
 *
 * Only what a notification shows is known: who wrote, in which conversation, the words and the time. Never what
 * the person writes in WhatsApp itself, nor a voice message or a photo (only its label), nor a conversation that
 * is muted or open on screen. Nothing is read of any other app.
 *
 * What is heard waits here (at most [QUEUE] lines) and goes to the server in batches, a while after it came or
 * when the app comes to the front. There only the night's reflection reads it, and then it is forgotten.
 */
object Heard {
    private const val TAG = "Heard"
    private const val PREFS = "heard"
    private const val ON = "on"
    private const val FORGET = "forget"
    private const val CHATS = "chats"
    private const val LINES = "queue"
    private const val WORK = "heard"

    /** The apps whose notifications are read. */
    internal val APPS = setOf("com.whatsapp", "com.whatsapp.w4b")

    /** The most lines that wait to be sent, conversations whose last line is remembered, lines in a post, and characters of a line. */
    internal const val QUEUE = 300
    internal const val SEEN = 200
    internal const val BATCH = 50
    internal const val TEXT = 400

    /** How long what was heard waits before it is sent, so a busy hour is a post or two. */
    internal const val WAIT_MIN = 15L

    /** Whether Android lets this app read notifications. */
    internal var access: (Context) -> Boolean = ::listening

    /** Keeps (true) or drops (false) the job that sends what waits (tests: no WorkManager). */
    internal var schedule: (Context, Boolean) -> Unit = ::work

    private val json = Json { ignoreUnknownKeys = true }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Mutex()
    private val state = MutableStateFlow(false)
    @Volatile private var loaded = false

    /** Whether it is on, for Ajustes. */
    fun on(ctx: Context): StateFlow<Boolean> {
        if (!loaded) {
            state.value = read(ctx)
            loaded = true
        }
        return state.asStateFlow()
    }

    /** Tests only: forget the process-wide state and the hooks a test put in. */
    internal fun reset() {
        loaded = false
        state.value = false
        access = ::listening
        schedule = ::work
    }

    /** Whether Android's "acesso a notificações" is given to this app. */
    fun allowed(ctx: Context): Boolean = runCatching { access(ctx.applicationContext) }.getOrDefault(false)

    private fun listening(ctx: Context) = NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)

    private fun read(ctx: Context): Boolean = prefs(ctx).getBoolean(ON, false)

    private fun seen(ctx: Context): List<HeardSeen> = runCatching {
        json.decodeFromString(ListSerializer(HeardSeen.serializer()), prefs(ctx).getString(CHATS, null) ?: "[]")
    }.getOrDefault(emptyList())

    private fun lines(ctx: Context): List<HeardMsg> = runCatching {
        json.decodeFromString(ListSerializer(HeardMsg.serializer()), prefs(ctx).getString(LINES, null) ?: "[]")
    }.getOrDefault(emptyList())

    /** Lines waiting to be sent (tests). */
    internal fun waiting(ctx: Context): Int = lines(ctx).size

    /**
     * Turns it on (Android's access already given) or off. Off: what waits here is dropped, and the server is told
     * to forget what it holds, now or at the next send if it can't be reached.
     */
    suspend fun set(ctx: Context, on: Boolean) {
        val app = ctx.applicationContext
        lock.withLock {
            prefs(app).edit().putBoolean(ON, on).also {
                if (on) it.remove(FORGET) else it.putBoolean(FORGET, true).remove(LINES)
            }.apply()
            state.value = read(app)
        }
        send(app)
    }

    /** A notification came (HeardService): taken in off the caller's thread. */
    fun heard(ctx: Context, note: HeardNote) {
        val app = ctx.applicationContext
        scope.launch { runCatching { take(app, note) }.onFailure { Log.w(TAG, "not taken", it) } }
    }

    /**
     * What a notification shows, taken in: of its conversation, the lines not taken before wait to be sent. A
     * notification repeats the lines before it each time one more comes: a line is new when it is later than the
     * last taken of its conversation. Past [QUEUE] a group's oldest lines give way first, so a loud group never
     * pushes out what was written to the person alone.
     */
    internal suspend fun take(ctx: Context, note: HeardNote) {
        val app = ctx.applicationContext
        lock.withLock {
            val p = prefs(app)
            if (!p.getBoolean(ON, false) || Session.tokenNow(app) == null) return
            val name = note.title.trim().take(60)
            if (name.isEmpty()) return
            val all = seen(app)
            val last = all.firstOrNull { it.key == note.key }?.last ?: 0
            val fresh = note.lines.filter { it.at > last && it.text.isNotBlank() }.sortedBy { it.at }
            if (fresh.isEmpty()) return
            val add = fresh.map { HeardMsg(name, note.group, it.from?.trim()?.take(60).orEmpty(), it.from == null, it.text.trim().take(TEXT), it.at) }
            p.edit()
                .putString(CHATS, json.encodeToString(ListSerializer(HeardSeen.serializer()), (listOf(HeardSeen(note.key, fresh.last().at)) + all.filterNot { it.key == note.key }).take(SEEN)))
                .putString(LINES, json.encodeToString(ListSerializer(HeardMsg.serializer()), fit(lines(app) + add)))
                .apply()
        }
        runCatching { schedule(app, true) }.onFailure { Log.w(TAG, "job not set", it) }
    }

    /** The lines that wait, oldest first, cut to [QUEUE]: a group's oldest go first, then the oldest of all. */
    private fun fit(all: List<HeardMsg>): List<HeardMsg> {
        var over = all.size - QUEUE
        if (over <= 0) return all
        return all.filterNot { it.group && over-- > 0 }.takeLast(QUEUE)
    }

    /** [send] from where nothing can wait for it (the app's start, its return to the front). */
    fun kick(ctx: Context) {
        val app = ctx.applicationContext
        scope.launch { runCatching { send(app) }.onFailure { Log.w(TAG, "not sent", it) } }
    }

    /**
     * Sends what waits, and tells the server to forget when it was turned off. False when there was something to
     * send and the server didn't take it. Android's access taken away in the system's settings is the choice
     * turned off.
     */
    internal suspend fun send(ctx: Context): Boolean = lock.withLock {
        val app = ctx.applicationContext
        val token = Session.token(app) ?: return@withLock false
        val p = prefs(app)
        if (p.getBoolean(ON, false) && !allowed(app)) {
            p.edit().putBoolean(ON, false).putBoolean(FORGET, true).remove(LINES).apply()
            state.value = read(app)
        }
        if (p.getBoolean(FORGET, false)) {
            if (Session.tokenNow(app) != token || !Api.heard(app, buildJsonObject { put("messages", JsonNull) }.toString())) return@withLock false
            p.edit().remove(FORGET).apply()
        }
        if (!p.getBoolean(ON, false)) return@withLock true
        var left = lines(app)
        while (left.isNotEmpty()) {
            val batch = left.take(BATCH)
            val body = buildJsonObject {
                put("messages", buildJsonArray {
                    for (m in batch) add(buildJsonObject {
                        put("chat", m.chat); put("group", m.group); put("from", m.from); put("me", m.me); put("text", m.text); put("at", m.at)
                    })
                })
            }
            // the account changed meanwhile: what was heard is not the new one's to tell
            if (Session.tokenNow(app) != token || !Api.heard(app, body.toString())) return@withLock false
            left = left.drop(batch.size)
            p.edit().putString(LINES, json.encodeToString(ListSerializer(HeardMsg.serializer()), left)).apply()
        }
        true
    }

    private fun work(app: Context, on: Boolean) {
        val work = WorkManager.getInstance(app)
        if (on) {
            val req = OneTimeWorkRequestBuilder<HeardWorker>()
                .setInitialDelay(WAIT_MIN, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            work.enqueueUniqueWork(WORK, ExistingWorkPolicy.KEEP, req)
        } else {
            work.cancelUniqueWork(WORK)
        }
    }

    /** Signing out: the choice is the account's, and what waited is not the next one's. */
    @SuppressLint("ApplySharedPref")
    internal suspend fun clear(ctx: Context) = lock.withLock {
        val app = ctx.applicationContext
        prefs(app).edit().clear().commit()
        state.value = false
        runCatching { schedule(app, false) }
        Unit
    }

    /**
     * What a notification of WhatsApp shows of one conversation; null when it is not one (another app's, the
     * summary of several conversations, a call, a backup going on). [tag] and [posted] are the notification's own.
     */
    internal fun read(pkg: String, tag: String?, n: Notification, posted: Long): HeardNote? {
        if (pkg !in APPS) return null
        if (n.flags and (Notification.FLAG_GROUP_SUMMARY or Notification.FLAG_ONGOING_EVENT) != 0) return null
        if (n.category != null && n.category != Notification.CATEGORY_MESSAGE) return null
        val extras = n.extras ?: return null
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val id = n.shortcutId?.takeIf { it.isNotBlank() } ?: tag?.takeIf { it.isNotBlank() }
        val style = runCatching { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(n) }.getOrNull()
        if (style != null && style.messages.isNotEmpty()) {
            val me = style.user
            fun mine(m: NotificationCompat.MessagingStyle.Message): Boolean {
                val who = m.person ?: return true
                return (who.key != null && who.key == me.key) || (who.key == null && who.name?.toString() == me.name?.toString())
            }
            val group = style.isGroupConversation
            val other = style.messages.lastOrNull { !mine(it) }?.person?.name?.toString()
            val name = clean(style.conversationTitle?.toString() ?: (if (group) title else other ?: title))
            val lines = style.messages.mapNotNull { m ->
                val text = m.text?.toString()?.trim().orEmpty()
                if (text.isEmpty()) null else HeardLine(if (mine(m)) null else (m.person?.name?.toString()?.trim() ?: name), text, if (m.timestamp > 0) m.timestamp else posted)
            }
            if (name.isEmpty() || lines.isEmpty()) return null
            return HeardNote(id ?: name, name, group, lines)
        }
        // no conversation in it: one message, by its title and its text
        if (n.category != Notification.CATEGORY_MESSAGE) return null
        val name = clean(title)
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim().orEmpty()
        if (name.isEmpty() || text.isEmpty()) return null
        return HeardNote(id ?: name, name, false, listOf(HeardLine(name, text, posted)))
    }

    /** A conversation's name without what WhatsApp adds to it: "Família (3 mensagens): Tio Zé" is "Família". */
    internal fun clean(title: String): String = title.replace(Regex("\\s*\\(\\d+\\s[^)]*\\)(\\s*:.*)?$"), "").trim()

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** What was heard, sent a while after it came, with the app closed. */
class HeardWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext
        if (Session.token(app) == null) return Result.success()
        return if (Heard.send(app) || runAttemptCount >= 3) Result.success() else Result.retry()
    }
}

/**
 * Android hands this every notification the phone shows, once the person gave the app "acesso a notificações".
 * All but WhatsApp's are dropped at the first line, unread; and WhatsApp's too while the choice is off (Heard.take).
 */
class HeardService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null || sbn.packageName !in Heard.APPS) return
        val note = runCatching { Heard.read(sbn.packageName, sbn.tag, sbn.notification, sbn.postTime) }.getOrNull() ?: return
        Heard.heard(applicationContext, note)
    }
}
