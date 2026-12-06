package com.paulo.elumem.data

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
