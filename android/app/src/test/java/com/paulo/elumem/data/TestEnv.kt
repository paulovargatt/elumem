package com.paulo.elumem.data

import android.app.Application
import androidx.room.Room
import com.paulo.elumem.hands.Hands
import com.paulo.elumem.offers.Offers
import com.paulo.elumem.push.Reminders
import com.paulo.elumem.senses.Heard
import com.paulo.elumem.senses.Senses
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockWebServer
import org.robolectric.RuntimeEnvironment

/** A fresh app world per test: in-memory outbox, a mock server, no WorkManager, no reminder work in the background. */
internal class TestEnv {
    val ctx: Application = RuntimeEnvironment.getApplication()
    val server = MockWebServer().apply { start() }
    var scheduled = 0
    /** Reminders: syncs left to the job that waits for the network, and syncs asked for in the background. */
    var deferred = 0
    var kicked = 0
    /** Senses: whether the job that tells the calendar with the app closed is wanted. */
    var sensesJob = false
    /** Heard: whether the job that sends what was overheard is wanted, and whether Android lets the app listen. */
    var heardJob = false
    var heardAllowed = true
    /** Hands: times the phone was told to look for what Elumem asked of it. */
    var handsKicked = 0
    /** Offers: times the list was asked for in the background, and what a tap came to as said off the chat. */
    var offersKicked = 0
    val offerSaid = ArrayList<String>()

    init {
        Session.reset()
        Api.reset()
        OutboxDb.use(Room.inMemoryDatabaseBuilder(ctx, OutboxDb::class.java).allowMainThreadQueries().build())
        Outbox.schedule = { scheduled++ }
        // reminders: nothing runs behind a test's back, and no WorkManager
        Reminders.reset()
        Reminders.schedule = { deferred++ }
        Reminders.background = { kicked++ }
        // what the phone tells by itself: no WorkManager either, and each test puts in its own sources
        Senses.reset()
        Senses.schedule = { _, on -> sensesJob = on }
        // what it overhears on WhatsApp: no WorkManager, and Android's access as the test says
        Heard.reset()
        Heard.schedule = { _, on -> heardJob = on }
        Heard.access = { heardAllowed }
        // what Elumem asks the phone to do: only when a test looks
        Hands.reset()
        Hands.background = { handsKicked++ }
        // what Elumem offers to schedule: fetched only when a test looks, and nothing pops up
        Offers.reset()
        Offers.background = { offersKicked++ }
        Offers.toast = { _, text -> offerSaid += text }
        runBlocking { Session.setServer(ctx, server.url("/").toString()) }
    }

    fun signIn(token: String = "tok-123") = runBlocking {
        Session.store(ctx, token, Account("7", "ana", "Ana", false))
    }

    fun close() {
        server.shutdown()
        OutboxDb.use(null)
        Senses.reset()
        Heard.reset()
        Hands.reset()
        Offers.reset()
        Session.reset()
        Api.reset()
    }
}
