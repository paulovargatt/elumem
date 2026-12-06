package com.paulo.elumem.chat

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.util.Log
import com.paulo.elumem.R
import com.paulo.elumem.data.AppState
import com.paulo.elumem.data.Outbox
import com.paulo.elumem.data.PendingItem
import com.paulo.elumem.data.Session
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.util.UUID

/** The chat repository, one per process. */
object Chat {
    @Volatile private var repo: ChatRepository? = null

    fun get(ctx: Context): ChatRepository = repo ?: synchronized(this) {
        repo ?: ChatRepository(ctx.applicationContext).also { it.bind(); repo = it }
    }

    /** Tests: drop the singleton. */
    internal fun reset() = synchronized(this) {
        repo?.close()
        repo = null
    }
}

/**
 * The chat for the UI: the socket (kept while the app is in the foreground, closed [graceMs] after it leaves),
 * the view state, the outbox's pending messages, and the Memória timeline. All state is confined to one
 * thread ([dispatcher]); the public methods may be called from any thread.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatRepository internal constructor(
    private val app: Context,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default.limitedParallelism(1),
    opener: SocketOpener = OkSocketOpener(app),
    private val now: () -> Long = System::currentTimeMillis,
    private val frameMs: Long = 33,
    private val graceMs: Long = 30_000,
    private val offlineAfterMs: Long = 2_000,
    zone: () -> ZoneId = { ZoneId.systemDefault() },
) {
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val texts = ChatTexts.from(app)
    private val tr = Translate(texts)
    private val view = ChatView()
    private val rows = ChatItems(texts, zone)
    private val timeline = MemoryTimeline(texts, zone)

    private val _ui = MutableStateFlow(ChatUi())
    private val _memory = MutableStateFlow(MemoryUi())
    private val _toasts = MutableSharedFlow<String>(extraBufferCapacity = 32)

    /** The chat screen's state. */
    val ui: StateFlow<ChatUi> = _ui.asStateFlow()

    /** The Memória screen's state (filled while [memoryShown] is on). */
    val memory: StateFlow<MemoryUi> = _memory.asStateFlow()

    /** Ephemeral notices (pt-BR) for a snackbar: server notes, refused acts. */
    val toasts: SharedFlow<String> = _toasts.asSharedFlow()

    // confined state
    private var outbox: List<PendingItem> = emptyList()
    private val optimistic = LinkedHashMap<String, PendingItem>()
    private var conn = Conn.Offline
    private var downSince: Long? = null
    private var joinedOnce = false
    private var publishing: Job? = null
    private var account: String? = null

    private val connection = ChatConnection(scope, opener, object : ChatConnection.Handler {
        override fun onMessage(msg: ServerMsg) {
            send(view.hear(msg))
            drainNotes()
            if (msg !is ServerMsg.Know || joinedOnce) publish() // the join's flood of knows: one publish at its view
        }
        override fun onJoin() {
            joinedOnce = true
            send(view.joined())
            Outbox.kick(app)
            publish()
        }
        override fun onDown() = publish()
        override fun onSignedOut() {
            scope.launch(Dispatchers.IO) { runCatching { Session.signOut(app) } }
        }
    }, now)

    /** Starts following the session, the app's foreground and the network. Called once by [Chat.get]. */
    internal fun bind() {
        scope.launch {
            Session.account(app).map { it?.id }.distinctUntilChanged().collect { id ->
                if (account != null && id != account) reset()
                account = id
            }
        }
        scope.launch {
            combine(AppState.foreground, Session.account(app).map { it != null }) { fore, signed -> fore to signed }
                .distinctUntilChanged()
                .collectLatest { (fore, signed) ->
                    when {
                        !signed -> connection.stop()
                        fore -> { connection.start(); connection.reconnectNow() }
                        else -> { delay(graceMs); connection.stop() }
                    }
                }
        }
        scope.launch { connection.status.collectLatest(::onStatus) }
        scope.launch {
            Outbox.pending(app).collect { list ->
                outbox = list
                list.forEach { optimistic.remove(it.id) }
                publish()
            }
        }
        runCatching {
            val cm = app.getSystemService(ConnectivityManager::class.java)
            cm?.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) = connection.reconnectNow()
            })
        }.onFailure { Log.w(TAG, "no network callback", it) }
    }

    // ---- the person's acts ----

    /** Opens a summary block (zooms into its halves). */
    fun open(id: Int, n: Int) = confined { send(view.openPart(id, n)) }

    /** Shuts an open block (local only). */
    fun shut(id: Int, n: Int) = confined { view.shutPart(id, n) }

    /** Fold-all overview on / off. */
    fun foldAll(on: Boolean) = confined { send(view.foldAll(on)) }

    /** Shows an agent's page (read-only), or the chat again with null. */
    fun openAgent(name: String?) = confined { send(view.goto(name)) }

    /**
     * Stops the main reply (default), an agent ([name]), or all work (null). Never queued: false when offline
     * (a replayed stop could stop newer work).
     */
    fun stopWork(name: String? = Wire.TURN): Boolean {
        if (!connection.isUp) return false
        scope.launch { send(listOf(view.stop(name))) }
        return true
    }

    /**
     * Sends a message (text and/or images) through the durable outbox; it shows at once as a pending row until
     * the server logs it. Returns the act id, or null when there is nothing to send.
     */
    fun send(text: String, images: List<Uri> = emptyList()): String? {
        val said = text.trim()
        if (said.isEmpty() && images.isEmpty()) return null
        val id = UUID.randomUUID().toString()
        val preview = said.ifEmpty { app.resources.getQuantityString(R.plurals.pending_images, images.size, images.size) }
        val item = PendingItem(id, "text", preview, now(), null)
        scope.launch {
            optimistic[id] = item
            view.sent()
            publish()
        }
        // UNDISPATCHED: the act is queued in the outbox in call order, before this returns
        scope.launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            runCatching { Outbox.enqueueText(app, text, images, id) }.onFailure { Log.e(TAG, "enqueue failed", it) }
            withContext(dispatcher) {
                // the outbox has it now (or already sent it): its flow takes over shortly
                delay(OPTIMISTIC_GRACE_MS)
                if (optimistic.remove(id) != null) publish()
            }
        }
        return id
    }

    /** Reconnects now and pushes the outbox (a tap on "Reconectando…", pull to refresh). */
    fun retry() {
        connection.reconnectNow()
        Outbox.kick(app)
    }

    /** Tries a failed pending message again (as a new act). */
    fun retry(id: String) {
        scope.launch(Dispatchers.IO) { Outbox.retry(app, id) }
    }

    /** Drops a pending message. */
    fun remove(id: String) {
        scope.launch(Dispatchers.IO) { Outbox.remove(app, id) }
    }

    /** The Memória screen is shown (asks the server for the tree's roots) or left. */
    fun memoryShown(on: Boolean) = confined { send(view.memory(on)) }

    fun memoryOpen(id: Int, n: Int) = confined { send(view.memoryOpenPart(id, n)) }

    fun memoryShut(id: Int, n: Int) = confined { view.memoryShutPart(id, n) }

    /** The URL of a message's image (load it with [com.paulo.elumem.data.Api.client], which adds the Bearer header). */
    suspend fun imageUrl(name: String): String = Session.server(app).trimEnd('/') + "/image/" + name

    // ---- internals ----

    private fun confined(op: () -> Unit) {
        scope.launch {
            op()
            publish()
        }
    }

    /** Sends socket acts while the link is up; reads lost meanwhile are asked again on the next join. */
    private fun send(acts: List<SocketAct>) {
        for (a in acts) if (connection.send(a.json())) view.sending(a)
    }

    private fun drainNotes() {
        if (view.notes.isEmpty()) return
        view.notes.forEach { _toasts.tryEmit(tr.note(it)) }
        view.notes.clear()
    }

    private suspend fun onStatus(s: LinkStatus) {
        when (s) {
            LinkStatus.Up -> { downSince = null; setConn(Conn.Online) }
            LinkStatus.Stopped, LinkStatus.SignedOut -> { downSince = null; setConn(Conn.Offline) }
            LinkStatus.Outdated -> setConn(Conn.Outdated)
            LinkStatus.Connecting, LinkStatus.Waiting -> {
                val since = downSince ?: now().also { downSince = it }
                val left = offlineAfterMs - (now() - since)
                if (left > 0) {
                    setConn(Conn.Connecting)
                    delay(left)
                }
                setConn(Conn.Reconnecting)
            }
        }
    }

    private fun setConn(c: Conn) {
        if (conn == c) return
        conn = c
        publish()
    }

    private fun reset() {
        view.clear()
        optimistic.clear()
        outbox = emptyList()
        joinedOnce = false
        publish()
    }

    /** At most one rebuild per frame. */
    private fun publish() {
        if (publishing?.isActive == true) return
        publishing = scope.launch {
            delay(frameMs)
            render()
        }
    }

    private fun render() {
        val pending = (outbox + optimistic.values.filter { o -> outbox.none { it.id == o.id } }).sortedBy { it.createdAt }
            .map { p -> p.error?.let(tr::note)?.takeIf { it != p.error }?.let { p.copy(error = it) } ?: p }
        val built = rows.build(view, pending)
        _ui.value = ChatUi(
            connection = conn,
            items = built.items,
            busy = view.state.busy,
            wait = built.wait,
            pending = pending,
            agents = view.state.agents,
            agentPage = built.agentPage,
            outdated = view.outdated,
            loading = !joinedOnce && view.parts.isEmpty(),
        )
        if (view.memoryWanted) _memory.value = timeline.build(view, conn)
    }

    internal fun close() = scope.cancel()

    /** Tests: run [op] on the confined thread. */
    internal suspend fun <T> inside(op: (ChatView) -> T): T = withContext(dispatcher) { op(view) }

    companion object {
        private const val TAG = "Elumem.Chat"
        private const val OPTIMISTIC_GRACE_MS = 3_000L
    }
}
