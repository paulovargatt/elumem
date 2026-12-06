package com.paulo.elumem.ui.screens

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import com.paulo.elumem.data.VoiceNote
import com.paulo.elumem.ui.SharedKeys
import com.paulo.elumem.ui.brand.ElumemMark
import com.paulo.elumem.ui.brand.MarkState
import com.paulo.elumem.ui.components.EmptyState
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
import com.paulo.elumem.ui.theme.Lumen
import kotlinx.coroutines.launch
import java.time.LocalDate
import kotlin.math.max
import kotlin.math.min

/** Everything the Conversa screen can ask for. */
interface ConversationActions : RowActions {
    fun send(text: String, images: List<Uri>) {}
    fun stop() {}
    fun memory() {}
    fun record() {}
    fun openRecording() {}
    fun settings() {}
    fun notifications(enable: Boolean) {}
}

/** What the top bar's mark and status line show. */
internal fun markState(ui: ChatUi, recording: Boolean): MarkState = when {
    recording -> MarkState.Listening
    ui.items.any { it is ChatItem.Streaming && it.kind == "unii" } -> MarkState.Responding
    ui.busy -> MarkState.Thinking
    else -> MarkState.Idle
}

@Composable
private fun statusLine(ui: ChatUi, recording: Boolean): Pair<String, Boolean> {
    val live = ui.items.lastOrNull { it is ChatItem.Streaming } as ChatItem.Streaming?
    return when (ui.connection) {
        Conn.Connecting -> stringResource(R.string.chat_status_connecting) to false
        Conn.Reconnecting -> stringResource(R.string.chat_status_reconnecting) to false
        Conn.Offline -> stringResource(R.string.chat_status_offline) to false
        Conn.Outdated -> stringResource(R.string.outdated_title) to false
        Conn.Online -> when {
            live?.kind == "unii" -> stringResource(R.string.chat_status_answering) to true
            live?.kind == "tool" && (live.text.startsWith("Consultou a memória") || live.text.startsWith("Leu a conversa")) ->
                stringResource(R.string.chat_status_memory) to true
            ui.busy -> (ui.wait ?: stringResource(R.string.chat_status_thinking)) to true
            recording -> stringResource(R.string.chat_status_listening) to true
            else -> stringResource(R.string.chat_status_ready) to false
        }
    }
}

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
    listState: LazyListState = rememberLazyListState(),
    composer: TextFieldState = rememberTextFieldState(),
    today: LocalDate = LocalDate.now(),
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

    Box(modifier.fillMaxSize().background(Lumen.Ground)) {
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
            if (page == null) {
                Messages(ui, actions, listState, PaddingValues(start = 16.dp, end = 16.dp, top = topPad, bottom = bottomPad), barBottom, today)
            } else {
                AgentPage(page, actions, PaddingValues(start = 16.dp, end = 16.dp, top = topPad, bottom = bottomPad), barBottom, today)
            }
        }

        TopBar(ui, recording, rec, actions, Modifier.padding(top = status + 4.dp, start = 12.dp, end = 12.dp))

        AnimatedVisibility(
            showQuota && ui.agentPage == null,
            enter = fadeIn() + slideInVertically { -it / 2 }, exit = fadeOut(),
            modifier = Modifier.padding(top = barBottom + 8.dp, start = 20.dp, end = 20.dp),
        ) { if (app != null) QuotaBanner(app) }

        AnimatedVisibility(
            toast != null, enter = fadeIn() + slideInVertically { -it }, exit = fadeOut() + slideOutVertically { -it },
            modifier = Modifier.align(Alignment.TopCenter).padding(top = barBottom + 8.dp, start = 24.dp, end = 24.dp),
        ) {
            Text(
                toast.orEmpty(), style = Elumem.type.caption, color = Lumen.Ink,
                modifier = Modifier.glassChip(RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 10.dp)
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = bottomInset)
                .onSizeChanged { composerH = it.height },
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Floaters(ui, rec, listState, askNotifications, actions)
            Composer(composer, ui.busy, actions, Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp))
        }
        BackHandler(ui.agentPage != null) { actions.openAgent(null) }
    }
}

@Composable
private fun Messages(ui: ChatUi, actions: ConversationActions, list: LazyListState, pad: PaddingValues, barBottom: androidx.compose.ui.unit.Dp, today: LocalDate) {
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val rows = remember(ui.items, ui.wait) { ui.items.asReversed() }
    val showTyping = ui.wait != null && ui.items.none { it is ChatItem.Streaming }

    // keep the newest in view while the person is at the bottom
    val newest = rows.firstOrNull()?.key
    LaunchedEffect(newest, showTyping) {
        if (list.firstVisibleItemIndex <= 1) list.animateScrollToItem(0)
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
            if (showTyping) item(key = "typing") { TypingRow(ui.wait.orEmpty(), Modifier.animateItem().padding(top = 8.dp)) }
            itemsIndexed(rows, key = { _, it -> it.key }, contentType = { _, it -> it::class }) { i, item ->
                val older = rows.getOrNull(i + 1)
                val gap = when {
                    older == null -> 0.dp
                    older.isAiSide() && item.isAiSide() -> 8.dp
                    else -> 16.dp
                }
                ChatRow(item, actions, Modifier.animateItem().padding(top = gap), today)
            }
        }
        if (pull.value > 0f && target != null) {
            Row(
                Modifier.align(Alignment.TopCenter).padding(top = barBottom + 8.dp)
                    .graphicsLayer { alpha = min(1f, pull.value / threshold); translationY = pull.value * 0.3f }
                    .glassChip(CircleShape).padding(start = 6.dp, end = 14.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ElumemMark(if (armed) MarkState.Thinking else MarkState.Idle, 24.dp)
                Text(stringResource(if (armed) R.string.chat_release_older else R.string.chat_pull_older), style = Elumem.type.meta, color = Lumen.Ink2)
            }
        }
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
private fun TopBar(ui: ChatUi, recording: Boolean, rec: RecState, actions: ConversationActions, modifier: Modifier) {
    val (status, active) = statusLine(ui, recording)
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
            Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                ElumemMark(markState(ui, recording), 32.dp, micLevel = if (recording) ({ rec.level }) else null)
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

@Composable
private fun Floaters(ui: ChatUi, rec: RecState, list: LazyListState, askNotifications: Boolean, actions: ConversationActions) {
    val scope = rememberCoroutineScope()
    val away by remember { derivedStateOf { list.firstVisibleItemIndex > 2 } }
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
            JumpToLatest(away, Modifier.align(Alignment.BottomEnd)) { scope.launch { list.animateScrollToItem(0) } }
        }
    }
}

@Composable
private fun JumpToLatest(visible: Boolean, modifier: Modifier, onClick: () -> Unit) {
    AnimatedVisibility(visible, modifier, enter = fadeIn() + scaleIn(), exit = fadeOut() + scaleOut()) {
        RoundButton(LumenIcons.ArrowDown, stringResource(R.string.chat_jump_latest), onClick, style = RoundStyle.Glass, size = 44.dp, iconSize = 20.dp)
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
private fun Composer(state: TextFieldState, busy: Boolean, actions: ConversationActions, modifier: Modifier) {
    val haptics = LocalHapticFeedback.current
    val images = remember { mutableStateListOf<Uri>() }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(8)) { picked ->
        picked.forEach { if (it !in images) images += it }
    }
    val hasText = state.text.isNotBlank()
    val mode = when {
        hasText || images.isNotEmpty() -> ComposerMode.Send
        busy -> ComposerMode.Stop
        else -> ComposerMode.Mic
    }
    fun send() {
        val text = state.text.toString().trim()
        if (text.isEmpty() && images.isEmpty()) return
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        actions.send(text, images.toList())
        state.clearText()
        images.clear()
    }
    val fieldLabel = stringResource(R.string.cd_message_field)
    Column(
        modifier.fillMaxWidth().glass(RoundedCornerShape(32.dp)).padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 10.dp),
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
                modifier = Modifier.weight(1f).heightIn(min = 56.dp).semantics { contentDescription = fieldLabel },
                decorator = { inner ->
                    Box(Modifier.heightIn(min = 56.dp).padding(horizontal = 4.dp, vertical = 16.dp), contentAlignment = Alignment.CenterStart) {
                        if (state.text.isEmpty()) Text(stringResource(R.string.chat_hint), style = Elumem.type.body, color = Lumen.Muted, maxLines = 1)
                        inner()
                    }
                },
            )
            AnimatedContent(
                mode,
                transitionSpec = { (scaleIn(initialScale = .6f, animationSpec = spring(Spring.DampingRatioMediumBouncy)) + fadeIn()) togetherWith (scaleOut(targetScale = .6f) + fadeOut()) using SizeTransform(clip = false) },
                label = "action",
            ) { m ->
                when (m) {
                    ComposerMode.Mic -> Box(Modifier.sharedHero(SharedKeys.REC_HERO)) {
                        OrbButton(LumenIcons.Mic, stringResource(R.string.cd_mic), actions::record)
                    }
                    ComposerMode.Send -> OrbButton(LumenIcons.ArrowUp, stringResource(R.string.cd_send), ::send, iconSize = 26.dp, haptic = false)
                    ComposerMode.Stop -> RoundButton(
                        LumenIcons.Stop, stringResource(R.string.cd_stop), actions::stop,
                        style = RoundStyle.Chip, size = 56.dp, iconSize = 22.dp,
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
private fun OrbButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit, iconSize: androidx.compose.ui.unit.Dp = 28.dp, haptic: Boolean = true) {
    val source = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    Box(
        Modifier.size(56.dp).pressScale(source, 0.9f).accentOrb().clip(CircleShape)
            .clickable(source, ripple(color = androidx.compose.ui.graphics.Color.White), role = Role.Button) {
                if (haptic) haptics.performHapticFeedback(HapticFeedbackType.ContextClick); onClick()
            }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) { LumenIcon(icon, iconSize, Lumen.OnAccent) }
}

@Composable
private fun AgentPage(page: AgentPageUi, actions: ConversationActions, pad: PaddingValues, barBottom: androidx.compose.ui.unit.Dp, today: LocalDate) {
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

