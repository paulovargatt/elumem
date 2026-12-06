package com.paulo.elumem.push

/** A push from the server: the end of a turn (a reply or a note), at most ~200 chars of it. */
data class PushMessage(val type: String, val title: String, val body: String, val at: Long)

object PushPayload {
    /**
     * Both styles the server sends: "notification" (the data block repeats title/body) and "data" (only
     * `data {type, title, body, at}`). Null if there is nothing to show.
     */
    fun parse(
        data: Map<String, String>,
        notificationTitle: String? = null,
        notificationBody: String? = null,
        now: Long = System.currentTimeMillis(),
    ): PushMessage? {
        val body = data["body"]?.takeIf { it.isNotBlank() } ?: notificationBody?.takeIf { it.isNotBlank() } ?: return null
        val title = data["title"]?.takeIf { it.isNotBlank() } ?: notificationTitle?.takeIf { it.isNotBlank() } ?: "Elumem"
        val type = data["type"]?.takeIf { it.isNotBlank() } ?: "reply"
        return PushMessage(type, title, body.trim(), data["at"]?.toLongOrNull() ?: now)
    }
}
