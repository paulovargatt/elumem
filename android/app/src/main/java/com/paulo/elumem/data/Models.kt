package com.paulo.elumem.data

import kotlinx.serialization.Serializable

/** The signed-in account, as /api/code and /api/app tell it. */
data class Account(val id: String, val login: String, val name: String, val admin: Boolean)

/** GET /api/app: how this server works for this user. */
data class AppInfo(
    val voice: String, // "server" (transcribed by the server) | "device" (server transcription off)
    val push: Boolean,
    val quotaPct: Int?, // share of the monthly limit used; null = unlimited or signed out
    val blocked: Boolean,
)

/** GET /api/push/config: the Firebase client identifiers (public, not secrets). */
data class PushConfig(
    val projectId: String,
    val gcmSenderId: String,
    val applicationId: String,
    val apiKey: String,
    val storageBucket: String?,
    val version: String,
)

/**
 * A pending reminder, as GET /api/reminders lists it. [mode] "say": its [text] is told to the user at [due];
 * "wake": the text is Elumem's note to itself, and what reaches the user then is its reply. [ahead]: its next
 * times, [due] first (one, unless it repeats by [every]: "", "day", "weekday", "week", "month" or "year").
 */
@Serializable
data class Reminder(
    val id: Long = 0,
    val due: Long = 0,
    val every: String = "",
    val mode: String = "say",
    val text: String = "",
    val ahead: List<Long> = emptyList(),
)

/** A reminder the server told and no phone has confirmed showing: [id] is the firing's, [reminder] the reminder's. */
@Serializable
data class Fired(val id: Long = 0, val reminder: Long = 0, val due: Long = 0, val text: String = "", val at: Long = 0)

/** GET /api/reminders, and what the phone keeps of it for its own alarms. */
@Serializable
data class ReminderList(val reminders: List<Reminder> = emptyList(), val unseen: List<Fired> = emptyList())

/** A page Elumem wrote for the user to look at (the server's Pages.ts): its handle, its title, when it was written. */
@Serializable
data class Page(val name: String = "", val title: String = "", val at: Long = 0, val size: Long = 0)

/** GET /api/pages. */
@Serializable
data class PageList(val pages: List<Page> = emptyList())

/**
 * One thing Elumem asks this phone to do (the server's Hands.ts), by its [kind]: "event", to put in the calendar
 * ([title], [start] and [end] in ms, UTC midnights when [allDay], [where], [notes]); "alarm", to set in the clock
 * ([hour], [minute], [label], [days] it repeats on, 0 = Sunday; none: once).
 */
@Serializable
data class PhoneAsk(
    val id: Long = 0, val kind: String = "",
    val title: String = "", val start: Long = 0, val end: Long = 0,
    @kotlinx.serialization.SerialName("all_day") val allDay: Boolean = false,
    val where: String = "", val notes: String = "",
    val hour: Int = 0, val minute: Int = 0, val label: String = "", val days: List<Int> = emptyList(),
)

/** GET /api/hands. */
@Serializable
data class PhoneAsks(val hands: List<PhoneAsk> = emptyList())

/** A page's document as fetched: [Ok], gone from the server, or the server not reached. */
sealed interface PageDoc {
    data class Ok(val html: String) : PageDoc
    data object Gone : PageDoc
    data object Offline : PageDoc
}

/** The outcome of redeeming an access code. [Fail.message] is pt-BR, ready to show. */
sealed interface Redeem {
    data class Ok(val account: Account) : Redeem
    data class Fail(val message: String) : Redeem
}

/** A refusal or failure answered by the server; [message] is the server's (or a pt-BR fallback) text. */
class ApiError(val status: Int, message: String) : Exception(message)

/** A recording's transcription so far: [text] joins the transcribed segments in order. */
data class VoiceProgress(val text: String, val done: Int, val total: Int?, val error: String?)

/** A message waiting in the outbox (not yet accepted by the server), or failed for good ([error]). */
data class PendingItem(
    val id: String,
    val kind: String, // "text" | "voice"
    val preview: String,
    val createdAt: Long,
    val error: String?,
)
