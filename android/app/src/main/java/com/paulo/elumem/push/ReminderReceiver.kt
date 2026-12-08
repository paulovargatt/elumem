package com.paulo.elumem.push

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * What happens to a reminder on this phone with the app closed: its alarm rings (the notification, shown at
 * once, then the server is told), "Feito" and "Adiar 1h" on its notification, and the phone restarting or the
 * app updated (the alarms are set again).
 */
class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        scope.launch {
            try {
                handle(app, intent)
            } catch (e: Exception) {
                Log.e("Elumem.Remind", "broadcast not handled", e)
            } finally {
                pending?.finish()
            }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** The person gave this app leave to ring at the minute ("Alarmes e lembretes"): the alarms are set again, exact. */
        private const val EXACT_LEAVE = "android.app.action.SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED"

        /** True if the broadcast was one of ours and something was done with it. */
        internal suspend fun handle(ctx: Context, intent: Intent): Boolean {
            val action = intent.action
            if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED || action == EXACT_LEAVE) {
                Reminders.rearm(ctx)
                Reminders.settle(ctx)
                return true
            }
            val rid = intent.getLongExtra(Reminders.EXTRA_RID, -1)
            val due = intent.getLongExtra(Reminders.EXTRA_DUE, -1)
            val text = intent.getStringExtra(Reminders.EXTRA_TEXT).orEmpty()
            if (rid < 0 || due < 0) return false
            when (action) {
                Reminders.ACTION_ALARM -> {
                    // the notification first: telling the server may take what time is left
                    Reminders.rang(ctx, rid, due, text, intent.getBooleanExtra(Reminders.EXTRA_LATER, false))
                    Reminders.settle(ctx)
                }
                Reminders.ACTION_DONE -> {
                    Notifications.clearReminder(ctx, rid, due)
                    Reminders.settle(ctx)
                }
                Reminders.ACTION_SNOOZE -> {
                    Reminders.snooze(ctx, rid, due, text)
                    Reminders.settle(ctx, within = 3_000)
                }
                else -> return false
            }
            return true
        }
    }
}
