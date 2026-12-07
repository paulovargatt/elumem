package com.paulo.elumem.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import com.paulo.elumem.BuildConfig
import com.paulo.elumem.capture.Recorder
import com.paulo.elumem.push.Notifications
import com.paulo.elumem.push.Push
import com.paulo.elumem.push.Reminders
import com.paulo.elumem.hands.Hands
import com.paulo.elumem.offers.Offers
import com.paulo.elumem.senses.Heard
import com.paulo.elumem.senses.Senses
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** The signed-in session (token + account) and the server address, kept in DataStore. */
object Session {
    private val TOKEN = stringPreferencesKey("token")
    private val ACCOUNT = stringPreferencesKey("account")
    private val SERVER = stringPreferencesKey("server")

    @Serializable
    private data class Saved(val id: String, val login: String, val name: String, val admin: Boolean)

    /** Everything loaded once per process; reads after the first are from memory. */
    private class Held(val store: DataStore<Preferences>, val scope: CoroutineScope, first: Preferences) {
        val account = MutableStateFlow(first[ACCOUNT]?.let(::decode))
        @Volatile var token: String? = first[TOKEN]
        // an override only in debug builds; a release talks to BuildConfig.SERVER alone
        @Volatile var server: String = (if (BuildConfig.DEBUG) first[SERVER] else null) ?: BuildConfig.SERVER
    }

    @Volatile private var held: Held? = null

    private fun held(ctx: Context): Held = held ?: synchronized(this) {
        held ?: run {
            val app = ctx.applicationContext
            val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
            val store = PreferenceDataStoreFactory.create(scope = scope) { app.preferencesDataStoreFile("session") }
            // one blocking read per process, so the StateFlow starts with the truth (not a false "signed out")
            Held(store, scope, runBlocking { store.data.first() }).also { held = it }
        }
    }

    /** Hot; null = signed out. */
    fun account(ctx: Context): StateFlow<Account?> = held(ctx).account.asStateFlow()

    suspend fun token(ctx: Context): String? = held(ctx).token

    /** The server base URL (no trailing slash): BuildConfig.SERVER unless overridden. */
    suspend fun server(ctx: Context): String = held(ctx).server

    suspend fun setServer(ctx: Context, url: String) {
        if (!BuildConfig.DEBUG) return
        val h = held(ctx)
        val clean = url.trim().trimEnd('/')
        h.store.edit { if (clean.isEmpty()) it.remove(SERVER) else it[SERVER] = clean }
        h.server = clean.ifEmpty { BuildConfig.SERVER }
    }

    /**
     * Best-effort: unregisters push and ends the session on the server, then clears local state. Not cancellable:
     * the screen that asked goes away as the account does (or is recreated meanwhile), and a sign-out must finish.
     */
    suspend fun signOut(ctx: Context) = withContext(NonCancellable) {
        if (held(ctx).token != null) {
            withTimeoutOrNull(6_000) {
                runCatching { Push.off(ctx) }
                runCatching { Api.logout(ctx) }
            }
        }
        clear(ctx)
    }

    // ---- internal ----

    /** Blocking-free reads for the OkHttp interceptor (loads on first use). */
    internal fun tokenNow(ctx: Context): String? = held(ctx).token
    internal fun serverNow(ctx: Context): String = held(ctx).server

    internal suspend fun store(ctx: Context, token: String, account: Account) {
        val h = held(ctx)
        h.store.edit {
            it[TOKEN] = token
            it[ACCOUNT] = encode(account)
        }
        h.token = token
        h.account.value = account
    }

    /** Keeps the stored account in step with what the server says (a renamed user). */
    internal suspend fun refresh(ctx: Context, account: Account) {
        val h = held(ctx)
        if (h.token == null || h.account.value == account || h.account.value?.id != account.id) return
        h.store.edit { it[ACCOUNT] = encode(account) }
        h.account.value = account
    }

    /** The server said 401 for [token]: drop the session locally (once, and only if it is still the current one). */
    internal fun expire(ctx: Context, token: String) {
        val h = held(ctx)
        if (h.token != token) return
        h.token = null
        h.scope.launch { clear(ctx) }
    }

    internal suspend fun clear(ctx: Context) {
        val h = held(ctx)
        h.store.edit {
            it.remove(TOKEN)
            it.remove(ACCOUNT)
        }
        h.token = null
        h.account.value = null
        // a recording going on belongs to this account too: never let it reach the next one to sign in
        runCatching { Recorder.discard(ctx) }
        runCatching { Outbox.clear(ctx) }
        runCatching { Push.forget(ctx) }
        runCatching { Notifications.clearReplies(ctx) }
        // nor do its reminders ring here: their alarms, their notifications, and what was kept of the list
        runCatching { Reminders.clear(ctx) }
        // nor does this phone go on telling where it is and what its calendar holds
        runCatching { Senses.clear(ctx) }
        // nor telling what reaches it on WhatsApp
        runCatching { Heard.clear(ctx) }
        // nor does it do what Elumem asked of the account that left
        runCatching { Hands.clear(ctx) }
        // nor does it show what Elumem offered to it
        runCatching { Offers.clear(ctx) }
    }

    /** Tests only: forget the process-wide state (each Robolectric test has its own files). */
    internal fun reset() = synchronized(this) {
        held?.scope?.cancel()
        held = null
    }

    private val json = Json { ignoreUnknownKeys = true }
    private fun encode(a: Account) = json.encodeToString(Saved.serializer(), Saved(a.id, a.login, a.name, a.admin))
    private fun decode(s: String): Account? =
        runCatching { json.decodeFromString(Saved.serializer(), s) }.getOrNull()?.let { Account(it.id, it.login, it.name, it.admin) }
}
