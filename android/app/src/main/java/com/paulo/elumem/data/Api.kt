package com.paulo.elumem.data

import android.content.Context
import android.os.Build
import com.paulo.elumem.R
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import okio.source
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** The server's HTTP routes. Network failures throw IOException; refusals come back as [ApiError] or [Redeem.Fail]. */
object Api {
    private val JSON = "application/json; charset=utf-8".toMediaType()
    private val BYTES = "application/octet-stream".toMediaType()

    internal val json = Json {
        ignoreUnknownKeys = true
        explicitNulls = false
        coerceInputValues = true
    }

    @Volatile private var shared: OkHttpClient? = null

    /** Shared client: adds "Authorization: Bearer <token>" to requests for the server; a 401 there ends the session. */
    fun client(ctx: Context): OkHttpClient = shared ?: synchronized(this) {
        shared ?: OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .addInterceptor(Bearer(ctx.applicationContext))
            .build()
            .also { shared = it }
    }

    /**
     * Redeems an admin-issued access code; stores the session on success. Not cancellable: the server spends the
     * code as it answers, so a caller going away mid-request (the activity recreated) must not lose the session.
     */
    suspend fun redeem(ctx: Context, code: String): Redeem = withContext(NonCancellable) { redeemNow(ctx, code) }

    private suspend fun redeemNow(ctx: Context, code: String): Redeem {
        val body = buildJsonObject {
            put("code", code.trim())
            put("device", deviceName())
        }.toString().toRequestBody(JSON)
        val res = try {
            call(ctx, Request.Builder().url(url(ctx, "api/code")).post(body).build())
        } catch (e: IOException) {
            return Redeem.Fail(ctx.getString(R.string.err_network))
        }
        res.use {
            val text = it.body.string()
            if (!it.isSuccessful) return Redeem.Fail(errorOf(text) ?: ctx.getString(R.string.err_server))
            val ok = runCatching { json.decodeFromString(CodeOk.serializer(), text) }.getOrNull()
                ?: return Redeem.Fail(ctx.getString(R.string.err_server))
            val account = ok.user.account()
            // the welcome story, for an account that never wrote and never saw it on this phone (an older server
            // says neither: no story); whether the server reflects at night, for the story to promise it or not
            val intro = ok.fresh && account.id !in Session.introSeen(ctx)
            ui(ctx).edit().putBoolean("night", ok.night).apply()
            Session.store(ctx, ok.token, account, intro)
            return Redeem.Ok(account)
        }
    }

    /** GET /api/app; null when the server can't be reached or answers oddly. */
    suspend fun app(ctx: Context): AppInfo? = runCatching {
        call(ctx, Request.Builder().url(url(ctx, "api/app")).build()).use {
            if (!it.isSuccessful) return null
            val dto = json.decodeFromString(AppDto.serializer(), it.body.string())
            dto.user?.let { u ->
                Session.refresh(ctx, u.account())
                // they wrote meanwhile (on the web): the story still pending here is no longer theirs to hear
                if (dto.fresh == false && Session.intro(ctx).value == u.account().id) Session.introDone(ctx)
            }
            dto.night?.let { ui(ctx).edit().putBoolean("night", it).apply() }
            AppInfo(dto.voice, dto.push, dto.quota?.pct, dto.quota?.blocked ?: false)
        }
    }.getOrNull()

    /** GET /api/push/config; null when push isn't configured (404) or unreachable. */
    suspend fun pushConfig(ctx: Context): PushConfig? = runCatching {
        call(ctx, Request.Builder().url(url(ctx, "api/push/config")).build()).use {
            if (!it.isSuccessful) return null
            val d = json.decodeFromString(PushConfigDto.serializer(), it.body.string())
            if (d.projectId.isBlank() || d.applicationId.isBlank() || d.apiKey.isBlank()) return null
            PushConfig(d.projectId, d.gcmSenderId, d.applicationId, d.apiKey, d.storageBucket?.ifBlank { null }, d.version)
        }
    }.getOrNull()

    suspend fun registerPush(ctx: Context, token: String): Boolean =
        postOk(ctx, "api/push", buildJsonObject { put("platform", "fcm"); put("token", token) }.toString())

    suspend fun unregisterPush(ctx: Context, token: String): Boolean =
        postOk(ctx, "api/push/off", buildJsonObject { put("token", token) }.toString())

    /**
     * GET /api/reminders: the pending reminders and the ones told that no phone confirmed; null when the server
     * can't be reached or refuses. Asking is also what tells the server this user's app confirms what it shows.
     */
    suspend fun reminders(ctx: Context): ReminderList? = runCatching {
        call(ctx, Request.Builder().url(url(ctx, "api/reminders")).build()).use {
            if (!it.isSuccessful) return null
            json.decodeFromString(ReminderList.serializer(), it.body.string())
        }
    }.getOrNull()

    /**
     * This phone showed a reminder: by its firing ([fid]) when the server told it, else by the reminder and its
     * time (the phone's own alarm). True once the server has answered, whatever it said (nothing to try again);
     * false when it wasn't reached, or something on the way answered for it for now ([BUSY]).
     */
    suspend fun reminderSeen(ctx: Context, fid: Long?, reminder: Long, due: Long): Boolean {
        val body = buildJsonObject {
            if (fid != null) put("id", fid) else { put("reminder", reminder); put("due", due) }
        }
        val status = postStatus(ctx, "api/reminders/seen", body.toString())
        return status != null && status < 500 && status !in BUSY
    }

    /** Statuses below 500 that are no answer to what was asked: try again later (as the outbox does). */
    private val BUSY = setOf(408, 421, 425, 429)

    /** A reminder that was shown, told again in [minutes] (a new reminder on the server). */
    suspend fun reminderSnooze(ctx: Context, reminder: Long, due: Long, minutes: Int): Boolean =
        postOk(ctx, "api/reminders/snooze", buildJsonObject { put("reminder", reminder); put("due", due); put("minutes", minutes) }.toString())

    suspend fun reminderCancel(ctx: Context, id: Long): Boolean =
        postOk(ctx, "api/reminders/cancel", buildJsonObject { put("id", id) }.toString())

    /** GET /api/pages: the pages Elumem wrote, the newest first; null when the server can't be reached or refuses. */
    suspend fun pages(ctx: Context): List<Page>? = runCatching {
        call(ctx, Request.Builder().url(url(ctx, "api/pages")).build()).use {
            if (!it.isSuccessful) return null
            json.decodeFromString(PageList.serializer(), it.body.string()).pages
        }
    }.getOrNull()

    /**
     * GET /api/pages/<name>: a page's HTML, as text for the app's shut-in viewer (PageScreen). The session goes
     * with this request only: the viewer itself never talks to the server. Asked as JSON, because a proxy on the
     * way may rewrite the scripts of an HTML answer (Cloudflare's Rocket Loader) and never touches JSON; a server
     * from before that answers the document itself, taken as it comes.
     */
    suspend fun page(ctx: Context, name: String): PageDoc = runCatching {
        val u = url(ctx, "api/pages").newBuilder().addPathSegment(name).build()
        call(ctx, Request.Builder().url(u).header("Accept", "application/json").build()).use {
            when {
                it.isSuccessful && it.body.contentType()?.subtype == "json" ->
                    json.decodeFromString(PageJson.serializer(), it.body.string()).html?.let(PageDoc::Ok) ?: PageDoc.Offline
                it.isSuccessful -> PageDoc.Ok(it.body.string())
                it.code == 404 -> PageDoc.Gone
                else -> PageDoc.Offline
            }
        }
    }.getOrDefault(PageDoc.Offline)

    suspend fun pageDelete(ctx: Context, name: String): Boolean =
        postOk(ctx, "api/pages/delete", buildJsonObject { put("name", name) }.toString())

    /** GET /api/todos: what is pending, the oldest first; null when the server can't be reached or refuses. */
    suspend fun todos(ctx: Context): List<Todo>? = runCatching {
        call(ctx, Request.Builder().url(url(ctx, "api/todos")).build()).use {
            if (!it.isSuccessful) return null
            json.decodeFromString(TodoList.serializer(), it.body.string()).todos
        }
    }.getOrNull()

    /** POST /api/todos/done: the person ticked an item. */
    suspend fun todoDone(ctx: Context, id: Long): Boolean =
        postOk(ctx, "api/todos/done", buildJsonObject { put("id", id) }.toString())

    /** POST /api/senses: what the phone tells by itself (the city, the calendar's next days), or to forget them. */
    suspend fun senses(ctx: Context, body: String): Boolean = postOk(ctx, "api/senses", body)

    /** POST /api/heard: what the phone overheard on WhatsApp since it last told, or to forget it all. */
    suspend fun heard(ctx: Context, body: String): Boolean = postOk(ctx, "api/heard", body)

    /** GET /api/hands: what Elumem asked this phone to do and nobody did yet; null when the server can't be reached or refuses. */
    suspend fun hands(ctx: Context): List<PhoneAsk>? = runCatching {
        call(ctx, Request.Builder().url(url(ctx, "api/hands")).build()).use {
            if (!it.isSuccessful) return null
            json.decodeFromString(PhoneAsks.serializer(), it.body.string()).hands
        }
    }.getOrNull()

    /** How an ask went. True once the server has answered, whatever it said; false when it wasn't reached ([BUSY] too). */
    suspend fun handDone(ctx: Context, id: Long, ok: Boolean, note: String): Boolean {
        val status = postStatus(ctx, "api/hands/done", buildJsonObject { put("id", id); put("ok", ok); put("note", note) }.toString())
        return status != null && status < 500 && status !in BUSY
    }

    /** GET /api/offers: what Elumem offered to do and waits for a tap; null when the server can't be reached or refuses. */
    suspend fun offers(ctx: Context): List<Offer>? = runCatching {
        call(ctx, Request.Builder().url(url(ctx, "api/offers")).build()).use {
            if (!it.isSuccessful) return null
            json.decodeFromString(OfferList.serializer(), it.body.string()).offers
        }
    }.getOrNull()

    /** A tap on time [n] of the offer [id]: the server schedules it, or says why not. */
    suspend fun offerTake(ctx: Context, id: Long, n: Int): OfferTap = runCatching {
        val body = buildJsonObject { put("id", id); put("pick", n) }.toString()
        call(ctx, Request.Builder().url(url(ctx, "api/offers/take")).post(body.toRequestBody(JSON)).build()).use {
            val text = it.body.string()
            when {
                it.isSuccessful -> OfferTap.Done(runCatching { json.decodeFromString(Took.serializer(), text).kind }.getOrDefault(""))
                it.code == 409 || it.code == 400 -> OfferTap.Gone(errorOf(text) ?: ctx.getString(R.string.offer_gone))
                else -> OfferTap.Offline
            }
        }
    }.getOrDefault(OfferTap.Offline)

    /** "Agora não" to the offer [id]. True once the server has answered, whatever it said; false when it wasn't reached ([BUSY] too). */
    suspend fun offerRefuse(ctx: Context, id: Long): Boolean {
        val status = postStatus(ctx, "api/offers/refuse", buildJsonObject { put("id", id) }.toString())
        return status != null && status < 500 && status !in BUSY
    }

    /**
     * The server's "voice" act: the recording in, its transcription out ("" if nothing was heard).
     * Pass a stable [id] when retrying: the server answers a repeated id from its record, without transcribing again.
     */
    suspend fun transcribe(ctx: Context, file: File, mime: String, id: String = UUID.randomUUID().toString()): String {
        val u = url(ctx, "api/act").newBuilder()
            .addQueryParameter("$", "voice")
            .addQueryParameter("id", id)
            .addQueryParameter("type", mime)
            .build()
        val req = Request.Builder().url(u).post(file.asRequestBody(BYTES)).build()
        val slow = client(ctx).newBuilder().readTimeout(5, TimeUnit.MINUTES).writeTimeout(5, TimeUnit.MINUTES).build()
        return answer(ctx, slow.newCall(req).await()).text ?: ""
    }

    // ---- internal ----

    /** Tests: drop the shared client (it holds the Application of the first caller). */
    internal fun reset() = synchronized(this) { shared = null }

    /** The "say" act: images (in order) then the UTF-8 text, as one body; throws ApiError / IOException. */
    internal suspend fun say(ctx: Context, id: String, images: List<File>, text: String) {
        val u = url(ctx, "api/act").newBuilder()
            .addQueryParameter("$", "say")
            .addQueryParameter("id", id)
            .addQueryParameter("sizes", images.joinToString(",") { it.length().toString() })
            .build()
        val body = Concat(images, text.toByteArray(Charsets.UTF_8))
        val slow = client(ctx).newBuilder().writeTimeout(5, TimeUnit.MINUTES).build()
        answer(ctx, slow.newCall(Request.Builder().url(u).post(body).build()).await())
    }

    internal suspend fun logout(ctx: Context) {
        call(ctx, Request.Builder().url(url(ctx, "api/logout")).post("{}".toRequestBody(JSON)).build()).close()
    }

    private suspend fun postOk(ctx: Context, path: String, body: String): Boolean = runCatching {
        call(ctx, Request.Builder().url(url(ctx, path)).post(body.toRequestBody(JSON)).build()).use { it.isSuccessful }
    }.getOrDefault(false)

    /** The HTTP status of a JSON POST; null when the server wasn't reached. */
    private suspend fun postStatus(ctx: Context, path: String, body: String): Int? = runCatching {
        call(ctx, Request.Builder().url(url(ctx, path)).post(body.toRequestBody(JSON)).build()).use { it.code }
    }.getOrNull()

    private suspend fun answer(ctx: Context, res: Response): Answer = res.use {
        val text = it.body.string()
        val a = runCatching { json.decodeFromString(Answer.serializer(), text) }.getOrNull()
        if (!it.isSuccessful || a?.error != null) {
            val fallback = ctx.getString(if (it.code == 401) R.string.err_session else R.string.err_server)
            throw ApiError(if (it.isSuccessful) (a?.status ?: 400) else it.code, a?.error ?: fallback)
        }
        a ?: throw ApiError(it.code, ctx.getString(R.string.err_server))
    }

    private suspend fun call(ctx: Context, req: Request): Response = client(ctx).newCall(req).await()

    private fun ui(ctx: Context) = ctx.applicationContext.getSharedPreferences("ui", Context.MODE_PRIVATE)

    private suspend fun url(ctx: Context, path: String): HttpUrl =
        Session.server(ctx).toHttpUrl().newBuilder().addPathSegments(path).build()

    private fun errorOf(body: String): String? =
        runCatching { json.decodeFromString(Answer.serializer(), body).error }.getOrNull()?.takeIf { it.isNotBlank() }

    internal fun deviceName(): String {
        val maker = Build.MANUFACTURER.orEmpty().replaceFirstChar { it.uppercase() }
        val model = Build.MODEL.orEmpty()
        val name = if (model.startsWith(maker, ignoreCase = true)) model else "$maker $model".trim()
        return "${name.ifBlank { "Android" }} · Android ${Build.VERSION.RELEASE}".take(100)
    }

    /** Bearer on requests to the current server only (never leaks the token to another host). */
    private class Bearer(private val app: Context) : Interceptor {
        override fun intercept(chain: Interceptor.Chain): Response {
            val req = chain.request()
            val base = Session.serverNow(app).toHttpUrlOrNull()
            val token = Session.tokenNow(app)
            val ours = base != null && req.url.host == base.host && req.url.port == base.port
            if (!ours || token == null || req.header("Authorization") != null) return chain.proceed(req)
            val res = chain.proceed(req.newBuilder().header("Authorization", "Bearer $token").build())
            if (res.code == 401) Session.expire(app, token)
            return res
        }
    }

    private class Concat(private val files: List<File>, private val tail: ByteArray) : RequestBody() {
        override fun contentType() = BYTES
        override fun contentLength() = files.sumOf { it.length() } + tail.size
        override fun writeTo(sink: BufferedSink) {
            for (f in files) f.source().use { sink.writeAll(it) }
            sink.write(tail)
        }
    }

    @Serializable internal data class UserDto(val id: JsonPrimitive, val login: String = "", val name: String = "", val admin: Boolean = false) {
        fun account() = Account(id.content, login, name.ifBlank { login }, admin)
    }
    /** [fresh]: the account never wrote (the welcome story); [night]: the server reflects at night. */
    @Serializable private data class CodeOk(val token: String, val user: UserDto, val fresh: Boolean = false, val night: Boolean = true)
    @Serializable private data class QuotaDto(val blocked: Boolean = false, val pct: Int? = null)
    @Serializable private data class AppDto(
        val voice: String = "server", val push: Boolean = false, val user: UserDto? = null, val quota: QuotaDto? = null,
        val fresh: Boolean? = null, val night: Boolean? = null,
    )
    @Serializable private data class PushConfigDto(
        val projectId: String = "", val gcmSenderId: String = "", val applicationId: String = "",
        val apiKey: String = "", val storageBucket: String? = null, val version: String = "",
    )
    @Serializable private data class Took(val kind: String = "")
    /** A page as JSON: its document as served (its name and title too, which the caller already has). */
    @Serializable private data class PageJson(val html: String? = null)
    @Serializable internal data class Answer(val error: String? = null, val status: Int? = null, val text: String? = null)
}

/** OkHttp's async call as a cancellable suspension. */
internal suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            cont.resume(response) { _, r, _ -> r.close() }
        }
        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) cont.resumeWithException(e)
        }
    })
}
