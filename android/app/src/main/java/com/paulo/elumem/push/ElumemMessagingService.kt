package com.paulo.elumem.push

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.paulo.elumem.data.AppState
import com.paulo.elumem.data.Session
import com.paulo.elumem.hands.Hands
import com.paulo.elumem.offers.Offers
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * FCM: new tokens go to the server; a reply becomes the conversation notification unless the chat is on
 * screen; a reminder come due is always shown, as a notification of its own. (With the server's default "data" style this always runs; with the "notification" style Android
 * shows the push itself while the app is in the background, and this only runs in the foreground.)
 */
class ElumemMessagingService : FirebaseMessagingService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        val app = applicationContext
        scope.launch { runCatching { Push.onToken(app, token) } }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        if (nudge(this, message.data)) return
        // something Elumem offers to schedule: its own notification, with a button per time
        if (Offers.pushed(this, message.data)) return
        val msg = PushPayload.parse(message.data, message.notification?.title, message.notification?.body) ?: return
        handle(this, msg)
    }

    companion object {
        /**
         * A push that shows nothing: the server only says Elumem asked this phone to do something (type "hands"),
         * and the phone looks. True if [data] was one.
         */
        internal fun nudge(ctx: android.content.Context, data: Map<String, String>): Boolean {
            if (data["type"] != "hands") return false
            if (Session.account(ctx).value != null) Hands.kick(ctx)
            return true
        }

        /**
         * Shows [msg]: a reply unless the chat is on screen right now (it is there already); a reminder always
         * (the user asked to be told at that time, wherever they are), but once (Reminders.show). True if it
         * was shown.
         */
        internal fun handle(ctx: android.content.Context, msg: PushMessage): Boolean {
            if (Session.account(ctx).value == null) return false
            if (msg.type == "reminder") {
                val rid = msg.rid
                val due = msg.due
                if (rid == null || due == null) { // an older server: nothing to tell one from another by
                    Notifications.showReminder(ctx, msg)
                    return true
                }
                // once, even if this phone's alarm rang first or the server pushes it again; then the server is told
                val shown = Reminders.show(ctx, rid, due, msg.body, fid = msg.fid, title = msg.title)
                Reminders.kick(ctx)
                return shown
            }
            // a turn ended: it may have made, moved or cancelled a reminder
            Reminders.kick(ctx)
            if (AppState.chatOnScreen.value && AppState.foreground.value) return false
            Notifications.showReply(ctx, msg)
            return true
        }
    }
}
