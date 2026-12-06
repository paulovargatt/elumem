package com.paulo.elumem.data

import android.app.Application
import androidx.room.Room
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockWebServer
import org.robolectric.RuntimeEnvironment

/** A fresh app world per test: in-memory outbox, a mock server, no WorkManager. */
internal class TestEnv {
    val ctx: Application = RuntimeEnvironment.getApplication()
    val server = MockWebServer().apply { start() }
    var scheduled = 0

    init {
        Session.reset()
        Api.reset()
        OutboxDb.use(Room.inMemoryDatabaseBuilder(ctx, OutboxDb::class.java).allowMainThreadQueries().build())
        Outbox.schedule = { scheduled++ }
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
