package com.paulo.elumem.chat

import android.content.Context
import com.paulo.elumem.data.Api
import com.paulo.elumem.data.Session
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.math.min
import kotlin.random.Random

/** One open socket, as the connection sees it. */
interface ChatSocket {
    fun send(text: String): Boolean
    fun close(code: Int, reason: String?)
    fun cancel()
}

/** What a socket reports; may be called from any thread. */
interface SocketListener {
    fun onOpen()
    fun onText(text: String)
    /** The server closed it (close frame received). */
    fun onClosed(code: Int, reason: String)
    /** Handshake refused ([httpCode]: its status) or the connection broke (null). */
    fun onFailure(httpCode: Int?, error: Throwable?)
}

/** Opens a socket for the signed-in session; null when there is no session. */
fun interface SocketOpener {
    suspend fun open(tab: String, listener: SocketListener): ChatSocket?
}

/** The raw link state. */
enum class LinkStatus { Stopped, Connecting, Up, Waiting, SignedOut, Outdated }

/**
 * The chat's WebSocket (protocol §4, §10.3, §14): one socket at a time, identified by a generation so late
 * callbacks of an old socket are ignored; "up" from the first `view`; a 10 s silence watchdog; backoff
 * 1, 2, 4… 30 s ±20 % (reset on join); MOVE (4001) reopens at once; 401 / 4003 sign out; a wire mismatch
 * (`{"$":"error"}`) stops for good. All state lives in one event loop on [scope] (use a single-threaded
 * dispatcher): handler calls happen there, in frame order.
 */
class ChatConnection(
    private val scope: CoroutineScope,
    private val opener: SocketOpener,
    private val handler: Handler,
    private val now: () -> Long = System::currentTimeMillis,
    private val random: Random = Random.Default,
    /** One id per app process, reused across reconnects. */
    val tab: String = UUID.randomUUID().toString(),
) {
    interface Handler {
        /** Every server message but ticks, in order. The first `view` of a socket comes with [isUp] already true. */
        fun onMessage(msg: ServerMsg)
        /** The first `view` on this socket arrived (after its [onMessage]): flush and re-issue reads. */
        fun onJoin()
        /** A socket that had joined was lost (or stopped). */
        fun onDown()
        /** The session is gone (handshake 401, or closed as revoked). */
        fun onSignedOut()
    }

    private sealed interface Ev {
        data object Start : Ev
        data object Stop : Ev
        data object Now : Ev
        data class Opened(val gen: Int) : Ev
        data class Text(val gen: Int, val text: String) : Ev
        data class Closed(val gen: Int, val code: Int) : Ev
        data class Failed(val gen: Int, val http: Int?) : Ev
        data class Silent(val gen: Int) : Ev
        data class Retry(val gen: Int) : Ev
    }

    private val events = Channel<Ev>(Channel.UNLIMITED)
    private val _status = MutableStateFlow(LinkStatus.Stopped)
    val status: StateFlow<LinkStatus> = _status.asStateFlow()

    @Volatile private var sock: ChatSocket? = null
    @Volatile var isUp: Boolean = false
        private set
    private var gen = 0
    private var wanted = false
    private var attempt = 0
    /** MOVE closes in a row on sockets that never joined (the chat still on its way to another process). */
    private var moves = 0
    private var heard = 0L
    private var watchdog: Job? = null
    private var retry: Job? = null

    init {
        scope.launch { for (ev in events) handle(ev) }
    }

    /** Keep a socket open (no-op once outdated). */
    fun start() { events.trySend(Ev.Start) }

    /** Close the socket (1000) and stop reconnecting. */
    fun stop() { events.trySend(Ev.Stop) }

    /** Reconnect now if waiting (network back, foreground, a tap on "Reconectando…"). */
    fun reconnectNow() { events.trySend(Ev.Now) }

    /** Sends one frame; false if the link is not up (the act was not sent). */
    fun send(text: String): Boolean = isUp && sock?.send(text) == true

    private suspend fun handle(ev: Ev) {
        when (ev) {
            Ev.Start -> {
                if (_status.value == LinkStatus.Outdated) return
                wanted = true
                if (sock == null && retry?.isActive != true) connect()
            }
            Ev.Stop -> {
                wanted = false
                retry?.cancel()
                drop(1000)
                if (_status.value != LinkStatus.Outdated && _status.value != LinkStatus.SignedOut) _status.value = LinkStatus.Stopped
            }
            Ev.Now -> if (wanted && sock == null) connect()
            is Ev.Retry -> if (ev.gen == gen && wanted && sock == null) connect()
            is Ev.Opened -> if (ev.gen == gen) heard = now()
            is Ev.Text -> if (ev.gen == gen) text(ev.text)
            is Ev.Closed -> if (ev.gen == gen) lost(ev.code, null)
            is Ev.Failed -> if (ev.gen == gen) lost(null, ev.http)
            is Ev.Silent -> if (ev.gen == gen && sock != null) lost(null, null)
        }
    }

    private suspend fun connect() {
        retry?.cancel()
        val g = ++gen
        _status.value = LinkStatus.Connecting
        heard = now()
        val s = runCatching { opener.open(tab, listener(g)) }.getOrElse {
            lost(null, null)
            return
        }
        if (s == null) {
            wanted = false
            _status.value = LinkStatus.SignedOut
            return
        }
        if (g != gen) { s.cancel(); return } // stopped meanwhile
        sock = s
        watchdog?.cancel()
        watchdog = scope.launch {
            while (true) {
                delay(WATCH_MS)
                if (now() - heard > Wire.PING_MS) { events.trySend(Ev.Silent(g)); return@launch }
            }
        }
    }

    private fun text(t: String) {
        heard = now()
        if (t == Wire.TICK) return
        val msg = ServerMsg.parse(t) ?: return
        if (msg is ServerMsg.Error) {
            handler.onMessage(msg)
            wanted = false
            retry?.cancel()
            drop(1000)
            _status.value = LinkStatus.Outdated
            return
        }
        val join = msg is ServerMsg.View && !isUp
        if (join) {
            isUp = true
            attempt = 0
            moves = 0
            _status.value = LinkStatus.Up
        }
        handler.onMessage(msg)
        if (join) handler.onJoin()
    }

    /** The current socket is gone: [code] from a close frame, or [http] from a refused handshake. */
    private fun lost(code: Int?, http: Int?) {
        val joined = isUp
        drop(null)
        when {
            http == 401 || code == Wire.REVOKED -> {
                wanted = false
                _status.value = LinkStatus.SignedOut
                handler.onSignedOut()
            }
            !wanted -> _status.value = LinkStatus.Stopped
            code == Wire.MOVE -> {
                // the chat moved to another process: nothing lost, reopen at once, silently. A MOVE again before
                // the new socket joined means the hand-off isn't over: back off (still silently), no tight loop.
                _status.value = LinkStatus.Connecting
                if (joined) moves = 0
                if (moves++ == 0) events.trySend(Ev.Retry(gen))
                else later(backoff(attempt++))
            }
            else -> {
                val floor = when {
                    http == 429 -> 5_000L
                    code == Wire.FLOOD -> 2_000L
                    else -> 0L
                }
                val wait = maxOf(floor, backoff(attempt++))
                _status.value = LinkStatus.Waiting
                later(wait)
            }
        }
    }

    /** Reconnects after [wait] ms, unless something else opened or stopped the link meanwhile. */
    private fun later(wait: Long) {
        val g = gen
        retry = scope.launch {
            delay(wait)
            events.trySend(Ev.Retry(g))
        }
    }

    /** Closes the current socket (or cancels it when [code] is null) and forgets it. */
    private fun drop(code: Int?) {
        watchdog?.cancel()
        val s = sock
        sock = null
        gen++
        val wasUp = isUp
        isUp = false
        if (s != null) runCatching { if (code != null) s.close(code, null) else s.cancel() }
        if (wasUp) handler.onDown()
    }

    /** 1 s, 2 s, 4 s … 30 s, ±20 %. */
    internal fun backoff(n: Int): Long {
        val base = min(MAX_MS, BASE_MS shl min(n, 5))
        return (base * (0.8 + random.nextDouble() * 0.4)).toLong()
    }

    private fun listener(g: Int) = object : SocketListener {
        override fun onOpen() { events.trySend(Ev.Opened(g)) }
        override fun onText(text: String) { events.trySend(Ev.Text(g, text)) }
        override fun onClosed(code: Int, reason: String) { events.trySend(Ev.Closed(g, code)) }
        override fun onFailure(httpCode: Int?, error: Throwable?) { events.trySend(Ev.Failed(g, httpCode)) }
    }

    companion object {
        private const val BASE_MS = 1_000L
        private const val MAX_MS = 30_000L
        private const val WATCH_MS = 2_500L
    }
}

/**
 * The real socket: OkHttp, `GET /ws?tab=<uuid>&wire=2&tz=<zone>` with the Bearer header (protocol §4.1). Never a
 * device. `tz` is the phone's time zone (an IANA id): the server tells Elumem the time there and keeps reminders in it.
 */
class OkSocketOpener(private val ctx: Context) : SocketOpener {
    @Volatile private var client: OkHttpClient? = null

    private fun client(): OkHttpClient = client ?: synchronized(this) {
        client ?: Api.client(ctx).newBuilder()
            .readTimeout(0, TimeUnit.MILLISECONDS) // the app-level watchdog decides when a socket is dead
            .pingInterval(0, TimeUnit.MILLISECONDS)
            .build().also { client = it }
    }

    override suspend fun open(tab: String, listener: SocketListener): ChatSocket? {
        val token = Session.token(ctx) ?: return null
        val base = Session.server(ctx).toHttpUrlOrNull() ?: return null
        val url = base.newBuilder()
            .addPathSegment("ws")
            .addQueryParameter("tab", tab)
            .addQueryParameter("wire", Wire.VERSION.toString())
            .addQueryParameter("tz", java.util.TimeZone.getDefault().id)
            .build()
        val req = Request.Builder().url(url).header("Authorization", "Bearer $token").build()
        val ws = client().newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) = listener.onOpen()
            override fun onMessage(webSocket: WebSocket, text: String) = listener.onText(text)
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                listener.onClosed(code, reason)
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) =
                listener.onFailure(response?.code, t)
        })
        return object : ChatSocket {
            override fun send(text: String) = ws.send(text)
            override fun close(code: Int, reason: String?) { ws.close(code, reason) }
            override fun cancel() = ws.cancel()
        }
    }
}
