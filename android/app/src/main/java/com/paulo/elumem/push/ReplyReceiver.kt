package com.paulo.elumem.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.RemoteInput
import com.paulo.elumem.data.Outbox
import com.paulo.elumem.data.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** "Responder" on the reply notification: queues the text as a message and shows it in the notification. */
class ReplyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        scope.launch {
            try {
                handle(app, intent)
            } catch (e: Exception) {
                Log.e("Elumem.Reply", "reply not queued", e)
            } finally {
                pending?.finish()
            }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** Returns the act id, or null if there was nothing to send. */
        internal suspend fun handle(ctx: Context, intent: Intent): String? {
            val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Notifications.KEY_REPLY)?.toString()?.trim()
            if (text.isNullOrEmpty() || Session.token(ctx) == null) {
                Notifications.clearReplies(ctx)
                return null
            }
            val id = Outbox.enqueueText(ctx, text)
            Notifications.showOwnReply(ctx, text)
            return id
        }
    }
}
