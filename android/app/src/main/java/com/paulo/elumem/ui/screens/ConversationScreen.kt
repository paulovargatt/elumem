package com.paulo.elumem.ui.screens

import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import com.paulo.elumem.R
import com.paulo.elumem.capture.RecState
import com.paulo.elumem.capture.RecStatus
import com.paulo.elumem.chat.AgentPageUi
import com.paulo.elumem.chat.ChatItem
import com.paulo.elumem.chat.ChatUi
import com.paulo.elumem.chat.Conn
import com.paulo.elumem.data.AppInfo
import com.paulo.elumem.data.Images
import com.paulo.elumem.data.Offer
import com.paulo.elumem.data.VoiceNote
import com.paulo.elumem.ui.SharedKeys
import com.paulo.elumem.ui.introAnchor
import com.paulo.elumem.ui.brand.ElumemMark
import com.paulo.elumem.ui.brand.MarkState
import com.paulo.elumem.ui.components.Beckon
import com.paulo.elumem.ui.components.EmptyState
import com.paulo.elumem.ui.components.LampButton
import com.paulo.elumem.ui.components.LumenIcon
import com.paulo.elumem.ui.components.LumenIcons
import com.paulo.elumem.ui.components.PulseDot
import com.paulo.elumem.ui.components.QuietButton
import com.paulo.elumem.ui.components.RoundButton
import com.paulo.elumem.ui.components.RoundStyle
import com.paulo.elumem.ui.components.SkeletonBar
import com.paulo.elumem.ui.components.accentOrb
import com.paulo.elumem.ui.components.card
import com.paulo.elumem.ui.components.fadeTop
import com.paulo.elumem.ui.components.glass
import com.paulo.elumem.ui.components.glassChip
import com.paulo.elumem.ui.components.pressScale
import com.paulo.elumem.ui.sharedHero
import com.paulo.elumem.ui.theme.Elumem
import com.paulo.elumem.ui.theme.LocalThemeReveal
import com.paulo.elumem.ui.theme.Lumen
import com.paulo.elumem.ui.theme.Motion
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.min

/** Everything the Conversa screen can ask for. */
interface ConversationActions : RowActions, OfferActions {
    fun send(text: String, images: List<Uri>) {}
    fun stop() {}
    fun memory() {}
    fun record() {}
    fun openRecording() {}
    fun settings() {}
    fun notifications(enable: Boolean) {}
}

/**
 * What the chat does as the welcome story hands over to it: the microphone [beckon]s (the story was skipped, or left
 * to look), or the field takes the [focus] (the person chose to write).
 */
data class Greet(val beckon: Boolean, val focus: Boolean) {
    companion object {
        val None = Greet(beckon = false, focus = false)
    }
}

/** What the top bar's mark and status line show. [answering]: an answer is still being revealed ([Paces]). */
internal fun markState(ui: ChatUi, recording: Boolean, answering: Boolean = false): MarkState = when {
    recording -> MarkState.Listening
    answering || ui.items.any { it is ChatItem.Streaming && it.kind == "unii" } -> MarkState.Responding
    ui.busy -> MarkState.Thinking
    else -> MarkState.Idle
}

@Composable
private fun statusLine(ui: ChatUi, recording: Boolean, answering: Boolean): Pair<String, Boolean> {
    val live = ui.items.lastOrNull { it is ChatItem.Streaming } as ChatItem.Streaming?
    return when (ui.connection) {
        Conn.Connecting -> stringResource(R.string.chat_status_connecting) to false
        Conn.Reconnecting -> stringResource(R.string.chat_status_reconnecting) to false
        Conn.Offline -> stringResource(R.string.chat_status_offline) to false
        Conn.Outdated -> stringResource(R.string.outdated_title) to false
        Conn.Online -> when {
            live?.kind == "unii" || answering -> stringResource(R.string.chat_status_answering) to true
            live?.kind == "tool" && (live.text.startsWith("Consultou a memória") || live.text.startsWith("Leu a conversa")) ->
                stringResource(R.string.chat_status_memory) to true
            ui.busy -> (ui.wait ?: stringResource(R.string.chat_status_thinking)) to true
            recording -> stringResource(R.string.chat_status_listening) to true
            else -> stringResource(R.string.chat_status_ready) to false
        }
    }
}

/**
 * An answer is on its way to the screen: it streams, or the part already in is still being revealed ([Paces]).
 * Held a moment past its end, so the hand-over from the live row to the logged one (a frame or two apart) never
 * flickers the status.
 */
@Composable
private fun answering(ui: ChatUi, paces: Paces): Boolean {
    val now = paces.pacing || ui.items.any { it is ChatItem.Streaming && it.kind == "unii" }
    var held by remember { mutableStateOf(now) }
    LaunchedEffect(now) {
        if (now) {
            held = true
        } else {
            delay(ANSWER_HOLD_MS)
            held = false
        }
    }
    return now || held
}

/** How long the status keeps saying "respondendo" after the answer is all on screen. */
private const val ANSWER_HOLD_MS = 150L

/**
 * Conversa: one endless conversation. Older memory sits on top as summary blocks that open in place; the
 * newest is at the bottom, above the composer. Stateless: the route feeds [ui] and wires [actions].
 */
@Composable
fun ConversationScreen(
    ui: ChatUi,
    actions: ConversationActions,
    modifier: Modifier = Modifier,
    app: AppInfo? = null,
    rec: RecState = RecState.IDLE,
    askNotifications: Boolean = false,
    toast: String? = null,
    offers: List<Offer> = emptyList(),
    listState: LazyListState = rememberLazyListState(),
    composer: TextFieldState = rememberTextFieldState(),
    today: LocalDate = LocalDate.now(),
    greet: Greet = Greet.None,
) {
    val density = LocalDensity.current
    val recording = rec.status != RecStatus.Idle
    val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    var composerH by remember { mutableIntStateOf(0) }
    val bottomInset = WindowInsets.ime.union(WindowInsets.navigationBars).asPaddingValues().calculateBottomPadding()
    val barBottom = status + 4.dp + 64.dp
    val showQuota = app != null && (app.blocked || (app.quotaPct ?: 0) >= 80)

    if (ui.connection == Conn.Outdated) {
        Outdated(ui.outdated, modifier)
        return
    }

    // the image viewer belongs to the screen, not to its row: streaming can push the row out of the list
    var image by remember { mutableStateOf<Pair<Any, String?>?>(null) }
    val openImage = remember { { m: Any, d: String? -> image = m to d } }
    // the answers' reading pace: a live row hands its pace to the logged row that replaces it
    val paces = remember { Paces() }
    // told before the rows compose, so the logged reply composed in this same frame finds the live one gone (cheap
    // and idempotent: plain fields, nothing to do while no answer is live)
    paces.rows(ui.items, ui.agentPage?.items.orEmpty())
    val answering = answering(ui, paces)

    Box(modifier.fillMaxSize().background(Lumen.Ground)) {
        CompositionLocalProvider(LocalImageOpener provides openImage, LocalPaces provides paces) {
            AnimatedContent(
                ui.agentPage,
                transitionSpec = {
                    if (targetState != null) (slideInHorizontally { it / 3 } + fadeIn()) togetherWith fadeOut()
                    else fadeIn() togetherWith (slideOutHorizontally { it / 3 } + fadeOut())
                },
                contentKey = { it?.name },
                label = "agent",
            ) { page ->
                val topPad = barBottom + 16.dp + if (showQuota && page == null) 52.dp else 0.dp
                val bottomPad = with(density) { composerH.toDp() } + bottomInset + 32.dp
                // the list scrolls full width; on wide windows its content stays a readable column in the middle
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val side = readingSide(maxWidth)
                    val pad = PaddingValues(start = side, end = side, top = topPad, bottom = bottomPad)
                    if (page == null) {
                        Messages(ui, actions, listState, pad, barBottom, today)
                    } else {
                        AgentPage(page, actions, pad, barBottom, today)
                    }
                }
            }
        }

        TopBar(ui, recording, answering, rec, actions, Modifier.padding(top = status + 4.dp, start = 12.dp, end = 12.dp))

        AnimatedVisibility(
            showQuota && ui.agentPage == null,
            enter = fadeIn() + slideInVertically { -it / 2 }, exit = fadeOut(),
            modifier = Modifier.padding(top = barBottom + 8.dp, start = 20.dp, end = 20.dp),
        ) { if (app != null) QuotaBanner(app) }

        // the toast keeps its last text while it slides away (toast is already null during the exit)
        val lastToast = remember { arrayOf("") }
        if (toast != null) lastToast[0] = toast
        // a captured String, not the array: a new text must re-create the content lambda (strong skipping)
        val toastText = lastToast[0]
        AnimatedVisibility(
            toast != null, enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier.align(Alignment.TopCenter).padding(top = barBottom + 8.dp, start = 24.dp, end = 24.dp),
        ) {
            Text(
                toastText, style = Elumem.type.caption, color = Lumen.Ink,
                modifier = Modifier.glassChip(RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 10.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }

        Column(
            Modifier.align(Alignment.BottomCenter).widthIn(max = READING_MAX + 32.dp).fillMaxWidth().padding(bottom = bottomInset)
                .onSizeChanged { composerH = it.height },
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Floaters(ui, rec, listState, askNotifications, actions)
            Column {
                // what Elumem offers to schedule: answered by a tap, right where the thumb is
                OfferCards(if (ui.agentPage == null) offers else emptyList(), actions, Modifier.padding(horizontal = 16.dp))
                Composer(
                    composer, ui.busy, actions, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                    beckon = greet.beckon && !recording, focus = greet.focus,
                )
            }
        }
        BackHandler(ui.agentPage != null) { actions.openAgent(null) }
        image?.let { (m, d) -> ImageViewer(m, d, onDismiss = { image = null }) }
    }
}

/** Widest the conversation column gets (tablets, landscape): about 70 characters of reading text. */
private val READING_MAX = 680.dp

/** Side padding that keeps the conversation a readable column on wide windows; phones keep 16 dp. */
private fun readingSide(width: Dp): Dp = maxOf(16.dp, (width - READING_MAX) / 2)

private const val TYPING = "typing"

/** A committed row replacing a live or pending one that left within this window appears in place. */
private const val CONTINUITY_MS = 4000L

/** A cue its row did not claim within this window is dropped: the row was off screen when it arrived. */
private const val CUE_TTL_MS = 700L

private fun now(): Long = SystemClock.uptimeMillis()

/**
 * Rows from the other side the person reads (what the "new messages" badge counts): not their own messages (the
 * server's echo of what they just sent, or sent from the web), tools, thoughts, separators or live text.
 */
private fun ChatItem.incoming() = this is ChatItem.Assistant || this is ChatItem.AgentReport || this is ChatItem.Note

/** How a row that just arrived comes in: rising from the composer, fading up, or in place (it replaced itself). */
private enum class Entrance { Rise, Fade, Still }

/** One row's entrance: its kind, its delay in a cascade, and when it was decided. */
private class Cue(val kind: Entrance, val delayMs: Int, val at: Long)

/**
 * Which rows ARRIVED (new in the data) while the conversation was on screen, as opposed to rows only now being
 * composed (the first load, scrolled into view, a lamp flip, back from an agent page): only arrivals animate in.
 * A live reply committed to the log, or a pending message echoed by the server, changes key but is the same row
 * on screen, so it appears in place. Plain fields, not state: each row reads its cue once, when first composed.
 */
private class Arrivals {
    private var known = HashSet<String>()
    private var next = HashSet<String>()
    private var seeded = false
    private val live = ArrayList<String>()
    private val pending = ArrayList<String>()
    private val cues = HashMap<String, Cue>()
    private var liveGone = 0
    private var liveGoneAt = 0L
    private var pendingGone = 0
    private var pendingGoneAt = 0L

    /** Takes in the new rows (oldest first). True when the person's own new message just arrived at the newest end. */
    fun update(items: List<ChatItem>, typing: Boolean, ready: Boolean, now: Long): Boolean {
        if (!ready) return false
        next.clear()
        for (item in items) next.add(item.key)
        if (typing) next.add(TYPING)
        if (!seeded) {
            seeded = true
            keep(items)
            return false
        }
        val goneLive = live.count { it !in next }
        if (goneLive > 0) { liveGone += goneLive; liveGoneAt = now } else if (now - liveGoneAt > CONTINUITY_MS) liveGone = 0
        val gonePending = pending.count { it !in next }
        if (gonePending > 0) { pendingGone += gonePending; pendingGoneAt = now } else if (now - pendingGoneAt > CONTINUITY_MS) pendingGone = 0
        cues.entries.removeAll { now - it.value.at > CUE_TTL_MS }

        var sent = false
        var order = 0
        for (i in items.indices) {
            val item = items[i]
            if (item.key in known) continue
            val kind = when (item) {
                is ChatItem.Pending -> { sent = true; Entrance.Rise }
                is ChatItem.User, is ChatItem.Voice -> when {
                    pendingGone > 0 -> { pendingGone--; Entrance.Still }
                    item.depth > 0 -> Entrance.Fade
                    else -> { if (i == items.lastIndex) sent = true; Entrance.Rise }
                }
                is ChatItem.Assistant, is ChatItem.Thought, is ChatItem.Tool ->
                    if (liveGone > 0) { liveGone--; Entrance.Still } else Entrance.Fade
                else -> Entrance.Fade
            }
            val wait = if (kind == Entrance.Still) 0 else min(order++, Motion.STAGGER_MAX) * Motion.STAGGER_MS
            cues[item.key] = Cue(kind, wait, now)
        }
        if (typing && TYPING !in known) cues[TYPING] = Cue(Entrance.Fade, 0, now)
        keep(items)
        return sent
    }

    /** The entrance of the row [key], once (null: it was already there, or arrived too long ago). */
    fun take(key: String, now: Long): Cue? {
        val c = cues.remove(key) ?: return null
        return if (now - c.at <= CUE_TTL_MS) c else null
    }

    private fun keep(items: List<ChatItem>) {
        val t = known
        known = next
        next = t
        live.clear()
        pending.clear()
        for (item in items) when (item) {
            is ChatItem.Streaming -> live.add(item.key)
            is ChatItem.Pending -> pending.add(item.key)
            else -> Unit
        }
    }
}

/** How long the completion tick waits for a reply still being revealed to say so. */
private const val TICK_SETTLE_MS = 100L

/** When a streamed reply finished (for the completion tick): -1 = nothing to confirm. */
private class Tick {
    var live = false
    var dueAt = -1L
}

/**
 * Placement springs for every row. A row with an entrance (or one that replaced itself) skips the list's own
 * fade-in; live rows leave without fading, so a committed reply takes their place without a cross-fade. While the
 * lamp's reveal runs ([revealing]) rows do not slide: the dark type re-wraps long replies, and their neighbours must
 * not spring into place inside the growing circle.
 */
private fun LazyItemScope.rowPlacement(cue: Cue?, live: Boolean, revealing: Boolean): Modifier {
    val fade = spring<Float>(stiffness = Spring.StiffnessMediumLow)
    val place = if (revealing) null else spring(stiffness = Spring.StiffnessMediumLow, visibilityThreshold = IntOffset.VisibilityThreshold)
    return Modifier.animateItem(fadeInSpec = if (cue != null) null else fade, placementSpec = place, fadeOutSpec = if (live) null else fade)
}

/**
 * Plays a row's entrance once, in the draw phase only. The person's own message rises from the composer and
 * settles with a small overshoot (growing from its bottom-end corner, where the send button is); the AI's side
 * fades up a little.
 */
@Composable
private fun Modifier.arrival(cue: Cue): Modifier {
    if (cue.kind == Entrance.Still) return this
    val p = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        if (cue.delayMs > 0) delay(cue.delayMs.toLong())
        p.animateTo(1f, if (cue.kind == Entrance.Rise) Motion.lively() else Motion.gentle())
    }
    val mine = cue.kind == Entrance.Rise
    val rise = with(LocalDensity.current) { (if (mine) 28.dp else 12.dp).toPx() }
    return graphicsLayer {
        val v = p.value
        translationY = (1f - v) * rise
        alpha = (v * 1.5f).coerceIn(0f, 1f)
        if (mine) {
            val s = .94f + .06f * v
            scaleX = s
            scaleY = s
            transformOrigin = TransformOrigin(1f, 1f)
        }
    }
}

/** Brings the newest row into view without animating through hundreds of rows on the way. */
private suspend fun LazyListState.glideToLatest(reduced: Boolean) {
    if (reduced) {
        scrollToItem(0)
        return
    }
    if (firstVisibleItemIndex > 12) scrollToItem(6)
    animateScrollToItem(0)
}

@Composable
private fun Messages(ui: ChatUi, actions: ConversationActions, list: LazyListState, pad: PaddingValues, barBottom: Dp, today: LocalDate) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val reduced = Elumem.reducedMotion
    val scope = rememberCoroutineScope()
    val rows = remember(ui.items, ui.wait) { ui.items.asReversed() }
    val showTyping = ui.wait != null && ui.items.none { it is ChatItem.Streaming }

    val arrivals = remember { Arrivals() }
    val ready = !ui.loading || ui.items.isNotEmpty()
    val sent = remember(ui.items, showTyping, ready) { arrivals.update(ui.items, showTyping, ready, now()) }

    // keep the newest in view while the person is at the bottom; after they send, bring it into view from anywhere
    val newest = rows.firstOrNull()?.key
    LaunchedEffect(newest, showTyping) {
        // its own scope: the typing row showing up a moment later must not cancel the glide halfway
        if (sent) scope.launch { list.glideToLatest(reduced) }
        else if (list.firstVisibleItemIndex <= 1) list.animateScrollToItem(0)
    }

    // one soft tick when a streamed reply has finished and is all on screen to read (never while it streams or is
    // still being revealed)
    val tick = remember { Tick() }
    val pacing = LocalPaces.current?.pacing == true
    LaunchedEffect(ui.items, ui.busy, pacing) {
        val live = pacing || ui.items.any { it is ChatItem.Streaming && it.kind == "unii" }
        val t = now()
        if (tick.live && !live) tick.dueAt = t
        tick.live = live
        if (live || tick.dueAt < 0 || ui.busy) return@LaunchedEffect
        if (ui.items.lastOrNull() is ChatItem.Assistant) {
            // the logged reply takes over the live row's reveal as it is drawn, a frame later: let it say so
            // (pacing then restarts this effect, and the tick waits for the reveal's end)
            delay(TICK_SETTLE_MS)
            tick.dueAt = -1
            if (list.firstVisibleItemIndex <= 1) haptics.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
        } else if (t - tick.dueAt > CONTINUITY_MS * 2) {
            tick.dueAt = -1
        }
    }

    if (ui.loading && ui.items.isEmpty()) {
        LoadingSkeleton(pad)
        return
    }
    if (!ui.loading && ui.items.isEmpty()) {
        Box(Modifier.fillMaxSize().padding(pad), contentAlignment = Alignment.Center) {
            EmptyState(
                stringResource(R.string.chat_empty_title), stringResource(R.string.chat_empty_body),
                mark = { ElumemMark(MarkState.Idle, 132.dp) },
            )
        }
        return
    }

    // pull down at the oldest end: open the newest block still closed (walks back in time)
    val pull = remember { Animatable(0f) }
    val threshold = with(density) { 72.dp.toPx() }
    var armed by remember { mutableStateOf(false) }
    val target = rows.firstOrNull { it is ChatItem.Summary && !it.open && it.depth == 0 } as ChatItem.Summary?
    val connection = remember(list, target) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (pull.value > 0f && available.y < 0f && source == NestedScrollSource.UserInput) {
                    val take = max(available.y, -pull.value)
                    scope.launch { pull.snapTo(pull.value + take) }
                    return Offset(0f, take)
                }
                return Offset.Zero
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (target != null && available.y > 0f && source == NestedScrollSource.UserInput && !list.canScrollForward) {
                    val next = min(threshold * 1.6f, pull.value + available.y * 0.5f)
                    if (!armed && next >= threshold) { armed = true; haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }
                    if (armed && next < threshold) armed = false
                    scope.launch { pull.snapTo(next) }
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pull.value <= 0f) return Velocity.Zero
                if (armed && target != null) { actions.open(target.id, target.n) }
                armed = false
                pull.animateTo(0f, spring(Spring.DampingRatioMediumBouncy))
                return available
            }
        }
    }

    // read the pull only where it is drawn: composition only learns whether the chip shows at all
    val pulling by remember { derivedStateOf { pull.value > 0f } }
    // true in the same frame the lamp flips the mode (the reveal sets its frame and the mode together)
    val revealing = LocalThemeReveal.current?.running == true
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = list,
            reverseLayout = true,
            contentPadding = pad,
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(connection)
                .graphicsLayer { translationY = pull.value * 0.6f }
                .fadeTop(with(density) { barBottom.toPx() - 4.dp.toPx() }, with(density) { barBottom.toPx() + 14.dp.toPx() }),
        ) {
            if (showTyping) item(key = TYPING, contentType = TYPING) {
                val cue = remember { if (reduced) null else arrivals.take(TYPING, now()) }
                val enter = if (cue != null) Modifier.arrival(cue) else Modifier
                TypingRow(ui.wait.orEmpty(), rowPlacement(cue, live = false, revealing = revealing).then(enter).padding(top = 8.dp))
            }
            itemsIndexed(rows, key = { _, it -> it.key }, contentType = { _, it -> it::class }) { i, item ->
                val older = rows.getOrNull(i + 1)
                val gap = when {
                    older == null -> 0.dp
                    older.isAiSide() && item.isAiSide() -> 8.dp
                    else -> 16.dp
                }
                val cue = remember { if (reduced) null else arrivals.take(item.key, now()) }
                val enter = if (cue != null) Modifier.arrival(cue) else Modifier
                ChatRow(item, actions, rowPlacement(cue, live = item is ChatItem.Streaming, revealing = revealing).then(enter).padding(top = gap), today)
            }
        }
        if (pulling && target != null) {
            PullChip({ pull.value }, threshold, armed, Modifier.align(Alignment.TopCenter).padding(top = barBottom + 8.dp))
        }
    }
}

/**
 * "Puxe para abrir mais antigas": follows the pull on a spring (so it trails the finger a touch, alive rather
 * than glued) and swells a little once letting go would open the block.
 */
@Composable
private fun PullChip(pull: () -> Float, threshold: Float, armed: Boolean, modifier: Modifier) {
    val reduced = Elumem.reducedMotion
    val follow = remember { Animatable(pull() * 0.3f) }
    LaunchedEffect(reduced) {
        snapshotFlow { pull() * 0.3f }.collectLatest { y -> if (reduced) follow.snapTo(y) else follow.animateTo(y, Motion.lively()) }
    }
    val swell by animateFloatAsState(if (armed && !reduced) 1.06f else 1f, Motion.lively(), label = "armed")
    Row(
        modifier
            .graphicsLayer {
                alpha = min(1f, pull() / threshold)
                translationY = follow.value
                scaleX = swell
                scaleY = swell
            }
            .glassChip(CircleShape).padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ElumemMark(if (armed) MarkState.Thinking else MarkState.Idle, 24.dp)
        Text(stringResource(if (armed) R.string.chat_release_older else R.string.chat_pull_older), style = Elumem.type.meta, color = Lumen.Ink2)
    }
}

@Composable
private fun LoadingSkeleton(pad: PaddingValues) {
    Column(Modifier.fillMaxSize().padding(pad), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.Bottom)) {
        repeat(2) {
            Column(Modifier.fillMaxWidth().card(RoundedCornerShape(18.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SkeletonBar(220.dp); SkeletonBar(120.dp, 10.dp)
            }
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
            Box(Modifier.width(220.dp).height(48.dp).card(RoundedCornerShape(24.dp, 24.dp, 8.dp, 24.dp)))
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { SkeletonBar(300.dp); SkeletonBar(260.dp); SkeletonBar(180.dp) }
    }
}

@Composable
private fun TopBar(ui: ChatUi, recording: Boolean, answering: Boolean, rec: RecState, actions: ConversationActions, modifier: Modifier) {
    val (status, active) = statusLine(ui, recording, answering)
    val settingsLabel = stringResource(R.string.cd_settings)
    Row(
        modifier.fillMaxWidth().height(64.dp).glass(RoundedCornerShape(24.dp)).padding(start = 12.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(18.dp))
                .clickable(role = Role.Button, onClickLabel = settingsLabel) { actions.settings() }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // where the welcome story's mark lands
            Box(Modifier.size(36.dp).introAnchor { mark = it }, contentAlignment = Alignment.Center) {
                ElumemMark(markState(ui, recording, answering), 32.dp, micLevel = if (recording) ({ rec.level }) else null)
            }
            Column(Modifier.padding(start = 10.dp).weight(1f)) {
                Text(stringResource(R.string.assistant_name), style = Elumem.type.brand, color = Lumen.Ink)
                AnimatedContent(status to active, transitionSpec = { (fadeIn() + slideInVertically { it / 2 }) togetherWith (fadeOut() + slideOutVertically { -it / 2 }) }, label = "status") { (s, a) ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) {
                        if (a) PulseDot()
                        Text(s, style = Elumem.type.meta.copy(letterSpacing = Elumem.type.caption.letterSpacing), color = if (a) Lumen.Accent else Lumen.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        LampButton()
        RoundButton(LumenIcons.Layers, stringResource(R.string.cd_memory), actions::memory)
        RoundButton(
            LumenIcons.Waveform, stringResource(R.string.cd_record), actions::record,
            style = if (recording) RoundStyle.AccentSoft else RoundStyle.Chip,
            modifier = Modifier.padding(start = 4.dp),
        )
    }
}

@Composable
private fun QuotaBanner(app: AppInfo) {
    val text = if (app.blocked) stringResource(R.string.quota_blocked) else stringResource(R.string.quota_near, app.quotaPct ?: 0)
    Row(
        Modifier.fillMaxWidth().glassChip(RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 10.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LumenIcon(if (app.blocked) LumenIcons.Alert else LumenIcons.Gauge, 18.dp, if (app.blocked) Lumen.Danger else Lumen.Accent)
        Text(text, style = Elumem.type.caption, color = if (app.blocked) Lumen.Danger else Lumen.Ink2, modifier = Modifier.weight(1f))
        if (!app.blocked && app.quotaPct != null) {
            Box(Modifier.width(44.dp).height(6.dp).clip(CircleShape).background(Lumen.Chip)) {
                Box(Modifier.fillMaxWidth(min(1f, app.quotaPct / 100f)).height(6.dp).background(Lumen.Accent, CircleShape))
            }
        }
    }
}

/**
 * Counts incoming rows that arrive at the newest end: walks back from the end until a row it already knew, so
 * blocks opening at the oldest end, or a live reply being committed, are not counted as new.
 */
private class Unseen {
    private var known = HashSet<String>()
    private var next = HashSet<String>()
    private var size = 0
    private var tail: String? = null

    fun fresh(items: List<ChatItem>): Int {
        val last = items.lastOrNull()?.key
        if (items.size == size && last == tail) return 0 // a streamed token: same rows
        var n = 0
        if (size > 0) {
            for (i in items.indices.reversed()) {
                val item = items[i]
                if (item.key in known) break
                if (item.incoming()) n++
            }
        }
        next.clear()
        for (item in items) next.add(item.key)
        val t = known
        known = next
        next = t
        size = items.size
        tail = last
        return n
    }
}

@Composable
private fun Floaters(ui: ChatUi, rec: RecState, list: LazyListState, askNotifications: Boolean, actions: ConversationActions) {
    val scope = rememberCoroutineScope()
    val reduced = Elumem.reducedMotion
    val away by remember { derivedStateOf { list.firstVisibleItemIndex > 2 } }
    // what arrived while the person was reading further up (cleared when they are back at the bottom)
    val counter = remember { Unseen() }
    var unseen by remember { mutableIntStateOf(0) }
    LaunchedEffect(ui.items) {
        val n = counter.fresh(ui.items)
        if (n > 0 && away) unseen += n
    }
    LaunchedEffect(away) { if (!away) unseen = 0 }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        AnimatedVisibility(askNotifications, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            NotificationPrime(actions)
        }
        Box(Modifier.fillMaxWidth()) {
            Column(Modifier.align(Alignment.BottomStart), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AnimatedVisibility(ui.agents.isNotEmpty() && ui.agentPage == null, enter = fadeIn() + scaleIn(initialScale = .9f), exit = fadeOut()) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(ui.agents) { name ->
                            Row(
                                Modifier.glassChip(CircleShape).clip(CircleShape).clickable(role = Role.Button) { actions.openAgent(name) }
                                    .padding(start = 8.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                ElumemMark(MarkState.Thinking, 20.dp)
                                Text(stringResource(R.string.agent_working, name), style = Elumem.type.meta, color = Lumen.Ink2)
                            }
                        }
                    }
                }
                AnimatedVisibility(rec.status != RecStatus.Idle, enter = fadeIn() + scaleIn(initialScale = .8f), exit = fadeOut() + scaleOut(targetScale = .8f)) {
                    RecordingPill(rec, actions::openRecording)
                }
            }
            // it floats over the list's slack: coming or going must not resize the list's bottom padding (every row would jump)
            JumpToLatest(away, unseen, Modifier.align(Alignment.BottomEnd).floating()) { scope.launch { list.glideToLatest(reduced) } }
        }
    }
}

/** Lays out at zero height and draws upward from its bottom edge, so it never changes the height measured around it. */
private fun Modifier.floating(): Modifier = layout { measurable, constraints ->
    val p = measurable.measure(constraints)
    layout(p.width, 0) { p.place(0, -p.height) }
}

/** The round "go to the newest" button, with an accent badge counting what arrived meanwhile. */
@Composable
private fun JumpToLatest(visible: Boolean, unseen: Int, modifier: Modifier, onClick: () -> Unit) {
    val reduced = Elumem.reducedMotion
    val res = LocalContext.current.resources
    // the badge keeps showing its last count while it shrinks away
    val last = remember { IntArray(1) { 1 } }
    if (unseen > 0) last[0] = unseen
    val shown = if (unseen > 0) unseen else last[0]
    val jump = stringResource(R.string.chat_jump_latest)
    val label = if (unseen > 0) jump + ", " + res.getQuantityString(R.plurals.chat_unseen, unseen, unseen) else jump
    AnimatedVisibility(visible, modifier, enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut()) {
        Box {
            RoundButton(
                LumenIcons.ArrowDown, label, onClick,
                style = RoundStyle.Glass, size = 44.dp, iconSize = 20.dp, haptic = HapticFeedbackType.ContextClick,
            )
            AnimatedVisibility(
                unseen > 0,
                Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp),
                enter = fadeIn() + scaleIn(Motion.lively()),
                exit = fadeOut() + scaleOut(targetScale = .6f),
            ) {
                Box(
                    Modifier.heightIn(min = 20.dp).widthIn(min = 20.dp).clip(CircleShape)
                        .background(Lumen.Accent).border(1.5.dp, Lumen.Ground, CircleShape)
                        .padding(horizontal = 6.dp).clearAndSetSemantics {},
                    contentAlignment = Alignment.Center,
                ) {
                    AnimatedContent(
                        shown,
                        transitionSpec = {
                            val up = targetState > initialState
                            val roll: ContentTransform = if (reduced) {
                                fadeIn() togetherWith fadeOut()
                            } else {
                                // an odometer: a higher count rolls in from below
                                (slideInVertically(Motion.snappy()) { if (up) it else -it } + fadeIn()) togetherWith
                                    (slideOutVertically(Motion.snappy()) { if (up) -it else it } + fadeOut())
                            }
                            roll using SizeTransform(clip = true)
                        },
                        label = "unseen",
                    ) { n ->
                        Text(if (n > 99) "99+" else n.toString(), style = Elumem.type.meta, color = Lumen.OnAccent, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** "Ouvindo · 12:48": the recording, from anywhere in the chat (brand-spec §5.5). */
@Composable
fun RecordingPill(rec: RecState, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val clock = VoiceNote.clock(rec.elapsedMs)
    val paused = rec.status == RecStatus.Paused
    val cd = stringResource(R.string.cd_rec_pill, clock)
    val source = remember { MutableInteractionSource() }
    Row(
        modifier.pressScale(source).glassChip(CircleShape).clip(CircleShape)
            .clickable(source, ripple(), role = Role.Button) { onClick() }
            .semantics { contentDescription = cd }
            .padding(start = 8.dp, end = 16.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            ElumemMark(if (paused) MarkState.Static else MarkState.Listening, 24.dp, micLevel = { if (paused) 0f else rec.level })
        }
        Text(
            stringResource(if (paused) R.string.rec_pill_paused else R.string.rec_pill, clock),
            style = Elumem.type.label.copy(fontFeatureSettings = "tnum", fontWeight = Elumem.type.button.fontWeight), color = Lumen.Ink,
        )
    }
}

@Composable
private fun NotificationPrime(actions: ConversationActions) {
    Column(
        Modifier.fillMaxWidth().glass(RoundedCornerShape(24.dp)).padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(40.dp).background(Lumen.AccentSoft, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                LumenIcon(LumenIcons.Bell, 20.dp, Lumen.Accent)
            }
            Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.notif_prime_title), style = Elumem.type.rowTitle, color = Lumen.Ink)
                Text(stringResource(R.string.notif_prime_body), style = Elumem.type.caption, color = Lumen.Ink2)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            QuietButton(stringResource(R.string.notif_prime_no), { actions.notifications(false) })
            QuietButton(stringResource(R.string.notif_prime_yes), { actions.notifications(true) }, color = Lumen.Accent)
        }
    }
}

private enum class ComposerMode { Mic, Send, Stop }

@Composable
private fun Composer(
    state: TextFieldState,
    busy: Boolean,
    actions: ConversationActions,
    modifier: Modifier,
    beckon: Boolean = false,
    focus: Boolean = false,
) {
    val haptics = LocalHapticFeedback.current
    // the welcome story left to write: the field takes the focus, and the keyboard rises
    val field = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(focus) {
        if (focus) {
            runCatching { field.requestFocus() }
            keyboard?.show()
        }
    }
    val images = remember { mutableStateListOf<Uri>() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(8)) { picked ->
        picked.forEach { if (it !in images && images.size < Images.MAX) images += it }
    }
    val hasText = state.text.isNotBlank()
    // right after sending, busy only turns true one round trip later: hold the busy look meanwhile, so the button
    // goes straight from send to stop instead of flashing the microphone in between
    var justSent by remember { mutableStateOf(false) }
    LaunchedEffect(justSent, busy) {
        if (!justSent) return@LaunchedEffect
        if (!busy) delay(1500)
        justSent = false
    }
    val mode = when {
        hasText || images.isNotEmpty() -> ComposerMode.Send
        busy || justSent -> ComposerMode.Stop
        else -> ComposerMode.Mic
    }
    fun send() {
        val text = state.text.toString().trim()
        if (text.isEmpty() && images.isEmpty()) return
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        actions.send(text, images.toList())
        justSent = true
        state.clearText()
        images.clear()
    }
    val fieldLabel = stringResource(R.string.cd_message_field)
    val reduced = Elumem.reducedMotion
    val density = LocalDensity.current
    // writing: the glass edge warms toward the accent and the composer lifts a hair off the conversation
    var focused by remember { mutableStateOf(false) }
    // a fraction, not a color: the edge's color is read where it is drawn, so a lamp flip never springs between the
    // two palettes and focusing only redraws the edge (no recomposition of the composer per frame)
    val edge by animateFloatAsState(if (focused) 1f else 0f, if (reduced) tween(0) else Motion.gentle(), label = "edge")
    val lift by animateFloatAsState(if (focused && !reduced) 1f else 0f, Motion.gentle(), label = "lift")
    val liftPx = with(density) { 2.dp.toPx() }
    val shape = RoundedCornerShape(32.dp)
    Column(
        modifier.graphicsLayer { translationY = -lift * liftPx }
            .fillMaxWidth()
            // where the welcome story's dock lands
            .introAnchor { composer = it }
            .glass(shape)
            .drawWithCache {
                // drawn inside the bounds, like border(): the outline is inset by half the stroke
                val w = 1.dp.toPx()
                val outline = shape.createOutline(Size(size.width - w, size.height - w), layoutDirection, this)
                val stroke = Stroke(w)
                onDrawWithContent {
                    drawContent()
                    val a = edge * (if (Elumem.dark) .55f else .36f)
                    if (a > 0f) translate(w / 2f, w / 2f) { drawOutline(outline, Lumen.Accent.copy(alpha = a), style = stroke) }
                }
            }
            .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        AnimatedVisibility(images.isNotEmpty(), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)) {
                items(images.toList(), key = { it.toString() }) { uri ->
                    Box(Modifier.size(64.dp)) {
                        AsyncImage(uri, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)).background(Lumen.Chip))
                        RoundButton(
                            LumenIcons.Close, stringResource(R.string.cd_remove_image), { images.remove(uri) },
                            style = RoundStyle.Glass, size = 24.dp, iconSize = 14.dp,
                            modifier = Modifier.align(Alignment.TopEnd).offset(x = 6.dp, y = (-6).dp),
                        )
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            RoundButton(
                LumenIcons.Paperclip, stringResource(R.string.cd_attach),
                { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                style = RoundStyle.Chip, iconSize = 22.dp, modifier = Modifier.padding(bottom = 4.dp),
            )
            BasicTextField(
                state = state,
                lineLimits = TextFieldLineLimits.MultiLine(1, 6),
                textStyle = Elumem.type.body.copy(color = Lumen.Ink),
                cursorBrush = SolidColor(Lumen.Accent),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.weight(1f).heightIn(min = 56.dp).focusRequester(field).onFocusChanged { focused = it.isFocused }
                    .semantics { contentDescription = fieldLabel },
                decorator = { inner ->
                    Box(Modifier.heightIn(min = 56.dp).padding(horizontal = 4.dp, vertical = 16.dp), contentAlignment = Alignment.CenterStart) {
                        if (state.text.isEmpty()) Text(stringResource(R.string.chat_hint), style = Elumem.type.body, color = Lumen.Muted, maxLines = 1)
                        inner()
                    }
                },
            )
            AnimatedContent(
                mode,
                transitionSpec = {
                    val arrive = scaleIn(initialScale = .6f, animationSpec = spring(Spring.DampingRatioMediumBouncy)) + fadeIn()
                    val swap: ContentTransform = when {
                        reduced -> fadeIn(tween(120)) togetherWith fadeOut(tween(120))
                        // the arrow leaves upward, as if it carried the message off
                        initialState == ComposerMode.Send && targetState != ComposerMode.Send ->
                            arrive togetherWith (slideOutVertically(tween(240, easing = Motion.EmphasizedAccelerate)) { -it } + fadeOut(tween(200)))
                        else -> arrive togetherWith (scaleOut(targetScale = .6f) + fadeOut())
                    }
                    swap using SizeTransform(clip = false)
                },
                label = "action",
            ) { m ->
                when (m) {
                    ComposerMode.Mic -> Box(Modifier.sharedHero(SharedKeys.REC_HERO)) {
                        // once, after the welcome story: the microphone asks to be tapped
                        Beckon(beckon && !hasText, Modifier.matchParentSize())
                        OrbButton(LumenIcons.Mic, stringResource(R.string.cd_mic), actions::record)
                    }
                    ComposerMode.Send -> OrbButton(LumenIcons.ArrowUp, stringResource(R.string.cd_send), ::send, iconSize = 26.dp, haptic = false)
                    // a plain click under the finger: stopping is a choice, not a failure (Reject would say so)
                    ComposerMode.Stop -> RoundButton(
                        LumenIcons.Stop, stringResource(R.string.cd_stop), actions::stop,
                        style = RoundStyle.Chip, size = 56.dp, iconSize = 22.dp, haptic = HapticFeedbackType.ContextClick,
                    )
                }
            }
        }
        Text(
            stringResource(R.string.chat_disclaimer), style = Elumem.type.tiny, color = Lumen.Muted,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** The 56 dp lit sphere button (microphone, send). */
@Composable
private fun OrbButton(icon: ImageVector, label: String, onClick: () -> Unit, iconSize: Dp = 28.dp, haptic: Boolean = true) {
    val source = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    Box(
        Modifier.size(56.dp).pressScale(source, 0.9f).accentOrb().clip(CircleShape)
            .clickable(source, ripple(color = Color.White), role = Role.Button) {
                if (haptic) haptics.performHapticFeedback(HapticFeedbackType.ContextClick); onClick()
            }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { LumenIcon(icon, iconSize, Lumen.OnAccent) }
}

@Composable
private fun AgentPage(page: AgentPageUi, actions: ConversationActions, pad: PaddingValues, barBottom: Dp, today: LocalDate) {
    val density = LocalDensity.current
    val rows = remember(page.items) { page.items.asReversed() }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            reverseLayout = true, contentPadding = pad,
            modifier = Modifier.fillMaxSize().fadeTop(with(density) { barBottom.toPx() }, with(density) { barBottom.toPx() + 14.dp.toPx() }),
        ) {
            itemsIndexed(rows, key = { _, it -> it.key }) { i, item ->
                val older = rows.getOrNull(i + 1)
                ChatRow(item, actions, Modifier.padding(top = if (older == null) 0.dp else if (older.isAiSide() && item.isAiSide()) 8.dp else 16.dp), today)
            }
            item(key = "agent-head") {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 16.dp).card(RoundedCornerShape(20.dp)).padding(start = 4.dp, end = 16.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RoundButton(LumenIcons.ArrowLeft, stringResource(R.string.agent_back), { actions.openAgent(null) })
                    Column(Modifier.weight(1f)) {
                        Text(page.name, style = Elumem.type.rowTitle, color = Lumen.Ink)
                        Text(page.caption, style = Elumem.type.meta, color = if (page.working) Lumen.Accent else Lumen.Muted)
                    }
                    if (page.working) ElumemMark(MarkState.Thinking, 24.dp)
                }
            }
        }
    }
}

@Composable
private fun Outdated(detail: String?, modifier: Modifier) {
    Box(modifier.fillMaxSize().background(Lumen.Ground), contentAlignment = Alignment.Center) {
        EmptyState(
            stringResource(R.string.outdated_title),
            stringResource(R.string.outdated_body) + (detail?.let { "\n\n$it" } ?: ""),
            mark = { ElumemMark(MarkState.Static, 120.dp) },
        )
    }
}

