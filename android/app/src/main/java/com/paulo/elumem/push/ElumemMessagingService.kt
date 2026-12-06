package com.paulo.elumem.push

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.paulo.elumem.data.AppState
import com.paulo.elumem.data.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * FCM: new tokens go to the server; a reply becomes the conversation notification unless the chat is on
 * screen. (With the server's default "data" style this always runs; with the "notification" style Android
 * shows the push itself while the app is in the background, and this only runs in the foreground.)
 */
class ElumemMessagingService : FirebaseMessagingService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNewToken(token: String) {
        val app = applicationContext
        scope.launch { runCatching { Push.onToken(app, token) } }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val msg = PushPayload.parse(message.data, message.notification?.title, message.notification?.body) ?: return
        handle(this, msg)
    }

    companion object {
        /** Shows [msg] unless the chat is on screen right now (it is there already). */
        internal fun handle(ctx: android.content.Context, msg: PushMessage): Boolean {
            if (AppState.chatOnScreen.value && AppState.foreground.value) return false
            if (Session.account(ctx).value == null) return false
            Notifications.showReply(ctx, msg)
            return true
        }
    }
}
