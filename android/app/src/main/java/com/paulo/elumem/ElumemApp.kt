package com.paulo.elumem

import android.app.Application
import com.paulo.elumem.capture.Recorder
import com.paulo.elumem.data.AppState
import com.paulo.elumem.data.Outbox
import com.paulo.elumem.data.Session
import com.paulo.elumem.hands.Hands
import com.paulo.elumem.offers.Offers
import com.paulo.elumem.push.Notifications
import com.paulo.elumem.push.Push
import com.paulo.elumem.push.Reminders
import com.paulo.elumem.senses.Heard
import com.paulo.elumem.senses.Senses
import com.paulo.elumem.ui.theme.LumenMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class ElumemApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onCreate() {
        super.onCreate()
        LumenMode.init(this) // the lamp's light or dark, before any window draws
        AppState.attach()
        Notifications.createChannels(this)
        Push.init(this) // before any FCM message is handled
        val app = this
        // a recording cut short by the death of the last process (nothing can be recording yet in this one):
        // its finished segments become a voice note now, not at the next recording
        scope.launch(Dispatchers.IO) { Recorder.recover(app) }
        scope.launch {
            // first read of the session happens here, off the main thread
            Session.account(app).map { it?.id }.distinctUntilChanged().collect { id ->
                if (id != null) {
                    launch { runCatching { Push.sync(app) } }
                    Outbox.kick(app)
                    // the reminders' alarms: from what is kept at once (this start may be the phone's own, with
                    // no network yet), then from the server's list
                    runCatching { Reminders.rearm(app) }
                    Reminders.kick(app)
                    Senses.kick(app)
                    Heard.kick(app)
                    Hands.kick(app)
                    // and it may have offered something meanwhile (its night, or another phone's chat)
                    Offers.kick(app)
                }
            }
        }
        scope.launch {
            // back in the foreground: retry the outbox now, not at the end of its backoff; and the reminders
            // may have changed elsewhere meanwhile
            AppState.foreground.filter { it }.collect {
                if (Session.account(app).value != null) {
                    Outbox.kick(app)
                    Reminders.kick(app)
                    // and the phone may be somewhere else by now
                    Senses.kick(app)
                    // and what it overheard meanwhile need not wait for its job
                    Heard.kick(app)
                    // and Elumem may have asked for something only an app in front can do (an alarm)
                    Hands.kick(app)
                    // and it may have offered something meanwhile (its night, or another phone's chat)
                    Offers.kick(app)
                }
            }
        }
        scope.launch {
            // the chat is on screen: its reply notification is read
            combine(AppState.foreground, AppState.chatOnScreen) { fore, chat -> fore && chat }
                .filter { it }
                .collect { Notifications.clearReplies(app) }
        }
    }
}
