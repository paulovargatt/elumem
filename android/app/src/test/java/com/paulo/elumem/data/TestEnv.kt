package com.paulo.elumem.data

import android.app.Application
import androidx.room.Room
import com.paulo.elumem.push.Reminders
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

    init {
        Session.reset()
        Api.reset()
        OutboxDb.use(Room.inMemoryDatabaseBuilder(ctx, OutboxDb::class.java).allowMainThreadQueries().build())
        Outbox.schedule = { scheduled++ }
        // reminders: nothing runs behind a test's back, and no WorkManager
        Reminders.reset()
        Reminders.schedule = { deferred++ }
        Reminders.background = { kicked++ }
        runBlocking { Session.setServer(ctx, server.url("/").toString()) }
    }

    fun signIn(token: String = "tok-123") = runBlocking {
        Session.store(ctx, token, Account("7", "ana", "Ana", false))
    }

    fun close() {
        server.shutdown()
        OutboxDb.use(null)
        Session.reset()
        Api.reset()
    }
}
