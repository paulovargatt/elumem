package com.paulo.elumem.push

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import com.google.android.gms.tasks.Task
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.messaging.FirebaseMessaging
import com.paulo.elumem.data.Api
import com.paulo.elumem.data.PushConfig
import com.paulo.elumem.data.Session
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Firebase without the google-services plugin: the client config comes from the server (/api/push/config),
 * is cached, and initialises Firebase at every start (before any FCM message is handled).
 */
object Push {
    private const val TAG = "Elumem.Push"
    private const val PREFS = "push"
    private val lock = Mutex()

    /** Firebase init from the cached config. Synchronous: call in Application.onCreate. */
    fun init(ctx: Context) {
        val cfg = cached(ctx) ?: return
        runCatching { start(ctx, cfg) }.onFailure { Log.w(TAG, "Firebase init failed", it) }
    }

    /**
     * After sign-in and at each start while signed in: refresh the config, start Firebase if it wasn't, and
     * register this phone's FCM token with the server. A changed config is applied at the next start.
     */
    suspend fun sync(ctx: Context) = lock.withLock {
        val app = ctx.applicationContext
        if (Session.token(app) == null) return@withLock
        val fresh = Api.pushConfig(app)
        if (fresh != null && fresh != cached(app)) save(app, fresh)
        val cfg = fresh ?: cached(app) ?: return@withLock
        if (FirebaseApp.getApps(app).isEmpty()) {
            runCatching { start(app, cfg) }.onFailure { Log.w(TAG, "Firebase init failed", it); return@withLock }
        }
        val token = runCatching { FirebaseMessaging.getInstance().token.await() }
            .onFailure { Log.w(TAG, "no FCM token", it) }.getOrNull() ?: return@withLock
        register(app, token)
    }

    /** A new FCM token (FirebaseMessagingService.onNewToken). */
    suspend fun onToken(ctx: Context, token: String) {
        val app = ctx.applicationContext
        if (Session.token(app) != null) register(app, token)
    }

    /** Sign-out: tell the server to stop pushing to this phone. */
    internal suspend fun off(ctx: Context) {
        val token = prefs(ctx).getString("token", null) ?: return
        Api.unregisterPush(ctx, token)
    }

    /** Sign-out, local part. */
    internal fun forget(ctx: Context) {
        prefs(ctx).edit().remove("token").apply()
    }

    private suspend fun register(app: Context, token: String) {
        if (Api.registerPush(app, token)) prefs(app).edit().putString("token", token).apply()
    }

    private fun start(ctx: Context, c: PushConfig) {
        if (FirebaseApp.getApps(ctx).isNotEmpty()) return
        val options = FirebaseOptions.Builder()
            .setProjectId(c.projectId)
            .setGcmSenderId(c.gcmSenderId)
            .setApplicationId(c.applicationId)
            .setApiKey(c.apiKey)
            .apply { c.storageBucket?.let { setStorageBucket(it) } }
            .build()
        FirebaseApp.initializeApp(ctx.applicationContext, options)
    }

    internal fun cached(ctx: Context): PushConfig? {
        val p = prefs(ctx)
        val project = p.getString("projectId", null) ?: return null
        return PushConfig(
            projectId = project,
            gcmSenderId = p.getString("gcmSenderId", "").orEmpty(),
            applicationId = p.getString("applicationId", "").orEmpty(),
            apiKey = p.getString("apiKey", "").orEmpty(),
            storageBucket = p.getString("storageBucket", null),
            version = p.getString("version", "").orEmpty(),
        )
    }

    /**
     * On disk before the token is registered (commit, not apply): once the server may push, a process started
     * by that push must find the config in Application.onCreate, or Firebase isn't there to take it.
     */
    @SuppressLint("ApplySharedPref")
    internal fun save(ctx: Context, c: PushConfig) {
        prefs(ctx).edit()
            .putString("projectId", c.projectId)
            .putString("gcmSenderId", c.gcmSenderId)
            .putString("applicationId", c.applicationId)
            .putString("apiKey", c.apiKey)
            .putString("storageBucket", c.storageBucket)
            .putString("version", c.version)
            .commit()
    }

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

/** Play services Task as a suspension (no extra dependency). */
internal suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnCompleteListener { t ->
        val e = t.exception
        when {
            e != null -> cont.resumeWithException(e)
            t.isCanceled -> cont.cancel()
            else -> cont.resume(t.result)
        }
    }
}
