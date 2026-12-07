package com.paulo.elumem.offers

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * The buttons of an offer's notification, with the app closed: a time (the server schedules it) and "Agora não".
 * (A time that needs the app in front opens MainActivity instead: Offers.action.)
 */
class OfferReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val pending = goAsync()
        scope.launch {
            try {
                handle(app, intent)
            } catch (e: Exception) {
                Log.e("Elumem.Offer", "broadcast not handled", e)
            } finally {
                pending?.finish()
            }
        }
    }

    companion object {
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** True if the broadcast was one of ours and something was done with it. */
        internal suspend fun handle(ctx: Context, intent: Intent): Boolean {
            val id = intent.getLongExtra(Offers.EXTRA_ID, -1)
            if (id < 0) return false
            when (intent.action) {
                Offers.ACTION_TAKE -> {
                    val n = intent.getIntExtra(Offers.EXTRA_PICK, -1)
                    if (n < 0) return false
                    Offers.take(ctx, id, n)
                }
                Offers.ACTION_REFUSE -> Offers.refuse(ctx, id)
                else -> return false
            }
            return true
        }
    }
}
