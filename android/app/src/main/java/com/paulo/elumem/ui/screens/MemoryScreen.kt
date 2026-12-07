package com.paulo.elumem.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.paulo.elumem.R
import com.paulo.elumem.chat.MemoryBlock
import com.paulo.elumem.chat.MemoryGroup
import com.paulo.elumem.chat.MemoryUi
import com.paulo.elumem.data.VoiceNote
import com.paulo.elumem.ui.brand.ElumemMark
import com.paulo.elumem.ui.brand.LocalMarkFrozenTime
import com.paulo.elumem.ui.brand.MarkState
import com.paulo.elumem.ui.components.Dates
import com.paulo.elumem.ui.components.EmptyState
import com.paulo.elumem.ui.components.LumenIcon
import com.paulo.elumem.ui.components.LumenIcons
import com.paulo.elumem.ui.components.RoundButton
import com.paulo.elumem.ui.components.RoundStyle
import com.paulo.elumem.ui.components.SkeletonBar
import com.paulo.elumem.ui.components.accentLit
import com.paulo.elumem.ui.components.card
import com.paulo.elumem.ui.components.fadeBottom
import com.paulo.elumem.ui.components.pressScale
import com.paulo.elumem.ui.theme.Elumem
import com.paulo.elumem.ui.theme.Lumen
import com.paulo.elumem.ui.theme.Motion
import kotlinx.coroutines.launch
import java.time.LocalDate

interface MemoryActions {
    fun back() {}
    fun ask(question: String) {}
    fun askByVoice() {}
    fun open(id: Int, n: Int) {}
    fun shut(id: Int, n: Int) {}
}

/** How long one row takes to rise into place on the first load (ms). */
private const val RISE_MS = 420
/** Delay between period sections on the first load, and how many sections get their own step. */
private const val GROUP_STEP_MS = Motion.STAGGER_MS * 2
private const val GROUP_STEPS = 4
/** When the first-load cascade is over for every row, however long the list. */
private const val INTRO_END_MS = GROUP_STEPS * GROUP_STEP_MS + Motion.STAGGER_MAX * Motion.STAGGER_MS + RISE_MS

/**
 * Memória: the conversation's blocks by period, newest first; a block zooms into its halves in place.
 * The first load cascades in once (sections, then their rows); rows scrolled into view later are already in place.
 */
@Composable
fun MemoryScreen(
    memory: MemoryUi,
    actions: MemoryActions,
    modifier: Modifier = Modifier,
    ask: TextFieldState = rememberTextFieldState(),
    list: LazyListState = rememberLazyListState(),
    today: LocalDate = LocalDate.now(),
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var unfolded by rememberSaveable { mutableStateOf(false) }
    var jump by remember { mutableStateOf(false) }
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    // fold the middle periods into one pill (the newest two and the oldest stay)
    val groups = memory.groups
    val middle = if (groups.size > 4) groups.subList(2, groups.size - 1).filter { g -> g.blocks.none { it.open } } else emptyList()
    val fold = !unfolded && middle.size >= 2

    // the first-load cascade: one clock for the whole list, each row reads it in its draw phase
    val still = Elumem.reducedMotion || LocalMarkFrozenTime.current != null
    var introDone by rememberSaveable { mutableStateOf(false) }
    val intro = remember { Animatable(if (introDone || still) INTRO_END_MS.toFloat() else 0f) }
    val ready = !memory.loading && groups.isNotEmpty()
    LaunchedEffect(ready) {
        if (!ready) return@LaunchedEffect
        if (intro.value < INTRO_END_MS) intro.animateTo(INTRO_END_MS.toFloat(), tween(INTRO_END_MS, easing = LinearEasing))
        introDone = true
    }
    val clock: () -> Float = remember(intro) { { intro.value } }

    // a hairline under the ask field once the list scrolls beneath it
    val scrolled by remember(list) { derivedStateOf { list.firstVisibleItemIndex > 0 || list.firstVisibleItemScrollOffset > 0 } }
    val edge by animateFloatAsState(if (scrolled && ready) 1f else 0f, tween(180), label = "edge")

    Column(modifier.fillMaxSize().background(Lumen.Ground).statusBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 8.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            RoundButton(LumenIcons.ArrowLeft, stringResource(R.string.cd_back_chat), actions::back)
            Text(stringResource(R.string.memory_title), style = Elumem.type.title, color = Lumen.Ink, modifier = Modifier.weight(1f).semantics { heading() })
            Box {
                RoundButton(LumenIcons.Calendar, stringResource(R.string.cd_jump_period), { jump = true }, style = RoundStyle.Chip, iconSize = 22.dp, enabled = groups.isNotEmpty())
                DropdownMenu(jump, { jump = false }, shape = RoundedCornerShape(18.dp), containerColor = Lumen.Surface) {
                    groups.forEachIndexed { gi, g ->
                        DropdownMenuItem(
                            text = { Text(g.label, style = Elumem.type.rowTitle, color = Lumen.Ink) },
                            onClick = {
                                jump = false
                                if (g in middle) unfolded = true
                                scope.launch { list.animateScrollToItem(indexOfGroup(groups, gi, !unfolded && middle.size >= 2 && g !in middle, middle)) }
                            },
                        )
                    }
                }
            }
        }
        AskField(ask, actions, Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp))
        Box(Modifier.padding(top = 12.dp).fillMaxWidth().height(1.dp).graphicsLayer { alpha = edge }.background(Lumen.Divider))
        when {
            memory.loading -> MemorySkeleton()
            groups.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(stringResource(R.string.memory_empty_title), stringResource(R.string.memory_empty_body), mark = { ElumemMark(MarkState.Idle, 120.dp) })
            }
            else -> LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize().fadeBottom(with(density) { 24.dp.toPx() }),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp + nav),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                var slot = 0 // position on screen, for the cascade
                groups.forEachIndexed { gi, g ->
                    if (fold && g in middle) {
                        if (g === middle.first()) {
                            val delay = minOf(slot++, GROUP_STEPS) * GROUP_STEP_MS
                            item(key = "fold") {
                                FoldPill(middle.first().label, middle.last().label, middle.size, (if (still) Modifier else Modifier.animateItem()).rise(clock, delay, 16.dp)) { unfolded = true }
                            }
                        }
                    } else {
                        val delay = minOf(slot++, GROUP_STEPS) * GROUP_STEP_MS
                        item(key = "g:${g.label}:$gi") {
                            GroupSection(g, actions, today, clock, delay, if (still) Modifier else Modifier.animateItem())
                        }
                    }
                }
            }
        }
    }
}

/**
 * Rises 8–16 dp and fades in, [delayMs] into the first-load [clock] (ms). Read in the draw phase: once the
 * cascade is over it is a no-op layer, and nothing recomposes while it plays.
 */
private fun Modifier.rise(clock: () -> Float, delayMs: Int, distance: Dp): Modifier = graphicsLayer {
    val t = ((clock() - delayMs) / RISE_MS).coerceIn(0f, 1f)
    val e = Motion.EmphasizedDecelerate.transform(t)
    alpha = e
    translationY = (1f - e) * distance.toPx()
}

private fun indexOfGroup(groups: List<MemoryGroup>, gi: Int, folded: Boolean, middle: List<MemoryGroup>): Int {
    if (!folded || middle.size < 2) return gi
    var idx = 0
    for (i in 0 until gi) {
        val g = groups[i]
        if (g in middle) { if (g === middle.first()) idx++ } else idx++
    }
    return idx
}

@Composable
private fun AskField(state: TextFieldState, actions: MemoryActions, modifier: Modifier) {
    val haptics = LocalHapticFeedback.current
    val reduced = Elumem.reducedMotion
    val label = stringResource(R.string.memory_ask)
    // the send button gives its own Confirm tick; the keyboard's send needs one from here
    fun submit(tick: Boolean) {
        val q = state.text.toString().trim()
        if (q.isEmpty()) return
        if (tick) haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        actions.ask(q)
        state.clearText()
    }
    // flips only between empty and not: a keystroke alone doesn't recompose the field
    val hasText by remember(state) { derivedStateOf { state.text.isNotBlank() } }
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp)
            // the accent glow under the field (B: 0 10px 28px -12px accent 40%)
            .dropShadow(shape, Shadow(radius = 28.dp, color = Lumen.Accent.copy(alpha = .40f), spread = (-12).dp, offset = DpOffset(0.dp, 10.dp)))
            .card(shape)
            .border(1.5.dp, Lumen.Accent.copy(alpha = .22f), shape)
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LumenIcon(LumenIcons.Search, 22.dp, Lumen.Accent)
        BasicTextField(
            state = state,
            lineLimits = TextFieldLineLimits.SingleLine,
            textStyle = Elumem.type.body.copy(color = Lumen.Ink),
            cursorBrush = SolidColor(Lumen.Accent),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Send),
            onKeyboardAction = { submit(tick = true) },
            modifier = Modifier.weight(1f).semantics { contentDescription = label },
            decorator = { inner ->
                Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                    if (state.text.isEmpty()) Text(label, style = Elumem.type.body, color = Lumen.Muted, maxLines = 1)
                    inner()
                }
            },
        )
        // voice while empty, send once there is a question: the two swap with a small pop
        AnimatedContent(
            hasText,
            transitionSpec = {
                if (reduced) fadeIn(tween(120)) togetherWith fadeOut(tween(90))
                else (fadeIn(tween(140)) + scaleIn(Motion.lively(), initialScale = .7f)) togetherWith (fadeOut(tween(90)) + scaleOut(tween(90), targetScale = .7f))
            },
            contentAlignment = Alignment.Center,
            label = "askAction",
        ) { typed ->
            // the outgoing button stays composed while it shrinks away: it must not take a quick second tap
            val leaving = transition.targetState != EnterExitState.Visible
            if (typed) {
                RoundButton(
                    LumenIcons.ArrowUp, stringResource(R.string.cd_send), { submit(tick = false) },
                    style = RoundStyle.Accent, size = 44.dp, iconSize = 20.dp, enabled = !leaving, haptic = HapticFeedbackType.Confirm,
                )
            } else {
                val voice = stringResource(R.string.cd_ask_voice)
                val source = remember { MutableInteractionSource() }
                Box(
                    Modifier.size(48.dp).pressScale(source, 0.92f).clip(RoundedCornerShape(16.dp)).background(Lumen.AccentSoft)
                        .clickable(source, ripple(), enabled = !leaving, role = Role.Button, onClickLabel = voice) {
                            haptics.performHapticFeedback(HapticFeedbackType.ContextClick); actions.askByVoice()
                        }
                        .semantics { contentDescription = voice },
                    contentAlignment = Alignment.Center,
                ) { LumenIcon(LumenIcons.Mic, 22.dp, Lumen.Accent) }
            }
        }
    }
}

@Composable
private fun GroupSection(g: MemoryGroup, actions: MemoryActions, today: LocalDate, clock: () -> Float, delayMs: Int, modifier: Modifier) {
    val total = g.blocks.sumOf { it.n }
    val anyOpen = g.blocks.any { it.open }
    Column(modifier.rise(clock, delayMs, 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).semantics(mergeDescendants = true) { heading() }, verticalAlignment = Alignment.Bottom) {
            Text(g.label, style = Elumem.type.section, color = Lumen.Ink, modifier = Modifier.weight(1f))
            Text(pluralStringResource(R.plurals.messages_count, total, total), style = Elumem.type.meta, color = Lumen.Muted)
        }
        val shape = RoundedCornerShape(22.dp)
        // no animateContentSize here: the opening panel animates its own height, and a second, lagging
        // animation on the card would clip it while it grows
        Column(
            Modifier.fillMaxWidth().card(shape).then(if (anyOpen) Modifier.border(1.5.dp, Lumen.Accent.copy(alpha = .24f), shape) else Modifier)
                .clip(shape),
        ) {
            g.blocks.forEachIndexed { i, b ->
                key(b.id) {
                    if (i > 0) Box(Modifier.padding(start = 64.dp).fillMaxWidth().height(1.dp).background(Lumen.Divider))
                    BlockRow(b, actions, today, Modifier.rise(clock, delayMs + minOf(i + 1, Motion.STAGGER_MAX) * Motion.STAGGER_MS, 8.dp))
                }
            }
        }
    }
}

private fun iconFor(b: MemoryBlock): Pair<ImageVector, Boolean> {
    val text = b.text.orEmpty()
    return when {
        b.open -> LumenIcons.Layers to true
        VoiceNote.parse(text) != null -> LumenIcons.Mic to true
        b.images.isNotEmpty() -> LumenIcons.Image to false
        b.kind == "tool" -> LumenIcons.Tool to false
        b.kind == "work" -> LumenIcons.Agent to false
        text.contains("http://") || text.contains("https://") || text.startsWith("Link") -> LumenIcons.Link to false
        text.contains("meta", ignoreCase = true) || text.contains("objetivo", ignoreCase = true) -> LumenIcons.Target to false
        text.contains("ideia", ignoreCase = true) -> LumenIcons.Bulb to false
        else -> LumenIcons.Message to false
    }
}

@Composable
private fun metaLine(b: MemoryBlock, today: LocalDate, withDate: Boolean = true): String {
    val count = pluralStringResource(R.plurals.messages_count, b.n, b.n)
    val voice = VoiceNote.parse(b.text.orEmpty())?.let { stringResource(R.string.memory_voice_meta, VoiceNote.clock(it.first)) }
    val date = if (withDate) b.to?.let { Dates.dayMonth(it, today) } else null
    return listOfNotNull("#${b.id}", count, voice ?: date).joinToString(" · ")
}

private fun title(b: MemoryBlock): String? {
    val t = b.text ?: return null
    return VoiceNote.parse(t)?.second?.lineSequence()?.firstOrNull()?.ifBlank { null } ?: t.lineSequence().firstOrNull()
}

/** The opened panel grows and fades in on the same gentle spring; closing is quicker than opening. */
@Composable
private fun PanelVisibility(visible: Boolean, content: @Composable () -> Unit) {
    val reduced = Elumem.reducedMotion
    AnimatedVisibility(
        visible,
        enter = if (reduced) fadeIn(tween(150)) else expandVertically(Motion.gentle()) + fadeIn(tween(220, delayMillis = 60)),
        exit = if (reduced) fadeOut(tween(100)) else shrinkVertically(Motion.snappy()) + fadeOut(tween(120)),
    ) { content() }
}

@Composable
private fun BlockRow(b: MemoryBlock, actions: MemoryActions, today: LocalDate, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    val zoomable = b.n > 1
    val (icon, accent) = iconFor(b)
    val action = stringResource(if (b.open) R.string.chat_close_block else R.string.chat_open_block)
    val state = stringResource(if (b.open) R.string.memory_block_opened else R.string.memory_block_closed)
    val rot by animateFloatAsState(if (b.open) -90f else 0f, if (Elumem.reducedMotion) snap() else Motion.lively(), label = "chev")
    val source = remember { MutableInteractionSource() }
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 58.dp)
                .then(
                    if (zoomable) Modifier.pressScale(source, 0.98f).clickable(source, ripple(), role = Role.Button, onClickLabel = action) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        if (b.open) actions.shut(b.id, b.n) else actions.open(b.id, b.n)
                    }.semantics { stateDescription = state } else Modifier,
                )
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Tile(icon, open = b.open, accent = accent)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val t = title(b)
                if (t == null) SkeletonBar(170.dp, 14.dp, Modifier.padding(vertical = 3.dp))
                else Text(t, style = Elumem.type.rowTitle, color = Lumen.Ink, maxLines = if (zoomable) 1 else 3, overflow = TextOverflow.Ellipsis)
                Text(metaLine(b, today), style = Elumem.type.meta, color = Lumen.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (zoomable) LumenIcon(LumenIcons.ChevronRight, 18.dp, if (b.open) Lumen.Accent else Lumen.Muted, Modifier.graphicsLayer { rotationZ = rot })
        }
        PanelVisibility(b.open && b.children.isNotEmpty()) {
            ZoomPanel(b.children, actions, today, Modifier.padding(start = 8.dp, end = 8.dp, bottom = 8.dp))
        }
    }
}

@Composable
private fun Tile(icon: ImageVector, open: Boolean, accent: Boolean, size: Dp = 40.dp) {
    val shape = RoundedCornerShape(14.dp)
    val m = when {
        open -> Modifier.size(size).accentLit(shape)
        accent -> Modifier.size(size).background(Lumen.AccentSoft, shape)
        else -> Modifier.size(size).background(Lumen.Chip, shape)
    }
    Box(m, contentAlignment = Alignment.Center) {
        LumenIcon(icon, 20.dp, when { open -> Lumen.OnAccent; accent -> Lumen.Accent; else -> Lumen.Ink2 })
    }
}

/** The opened block's halves on a timeline: a hairline with a ring per message group. */
@Composable
private fun ZoomPanel(children: List<MemoryBlock>, actions: MemoryActions, today: LocalDate, modifier: Modifier) {
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Lumen.AccentWash)
            .drawBehind {
                val x = 23.dp.toPx()
                drawLine(Lumen.AccentLine, Offset(x, 0f), Offset(x, size.height - 28.dp.toPx()), strokeWidth = 1.5.dp.toPx())
            }
            .padding(start = 48.dp, top = 4.dp, bottom = 4.dp),
    ) {
        children.forEach { c ->
            key(c.id) { ZoomRow(c, actions, today) }
        }
    }
}

@Composable
private fun ZoomRow(c: MemoryBlock, actions: MemoryActions, today: LocalDate) {
    val haptics = LocalHapticFeedback.current
    val zoomable = c.n > 1
    val action = stringResource(if (c.open) R.string.chat_close_block else R.string.chat_open_block)
    val state = stringResource(if (c.open) R.string.memory_block_opened else R.string.memory_block_closed)
    // the chevron turns to point up while open (the same gesture as the rows above)
    val rot by animateFloatAsState(if (c.open) -90f else 0f, if (Elumem.reducedMotion) snap() else Motion.lively(), label = "chev")
    val source = remember { MutableInteractionSource() }
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .then(
                    if (zoomable) Modifier.pressScale(source, 0.98f).clickable(source, ripple(), role = Role.Button, onClickLabel = action) {
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        if (c.open) actions.shut(c.id, c.n) else actions.open(c.id, c.n)
                    }.semantics { stateDescription = state } else Modifier,
                )
                .drawBehind {
                    val cy = size.height / 2f
                    val cx = -25.dp.toPx()
                    drawCircle(Lumen.Surface, 4.5.dp.toPx(), Offset(cx, cy))
                    drawCircle(Lumen.Accent, 4.5.dp.toPx(), Offset(cx, cy), style = Stroke(1.5.dp.toPx()))
                }
                .padding(top = 5.dp, bottom = 5.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val t = title(c)
                if (t == null) SkeletonBar(150.dp, 12.dp, Modifier.padding(vertical = 4.dp))
                else Text(t, style = Elumem.type.label, color = Lumen.Ink, maxLines = if (zoomable) 1 else 4, overflow = TextOverflow.Ellipsis)
                Text(metaLine(c, today, withDate = false), style = Elumem.type.meta, color = Lumen.Muted, maxLines = 1)
            }
            if (zoomable) LumenIcon(LumenIcons.ChevronRight, 18.dp, if (c.open) Lumen.Accent else Lumen.Muted, Modifier.graphicsLayer { rotationZ = rot })
        }
        PanelVisibility(c.open && c.children.isNotEmpty()) {
            ZoomPanel(c.children, actions, today, Modifier.padding(end = 8.dp, bottom = 6.dp))
        }
    }
}

@Composable
private fun FoldPill(newest: String, oldest: String, count: Int, modifier: Modifier, onClick: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val source = remember { MutableInteractionSource() }
    val expand = stringResource(R.string.memory_fold_expand)
    Row(
        modifier.fillMaxWidth().height(48.dp).pressScale(source, 0.98f).clip(CircleShape).background(Lumen.Chip)
            .clickable(source, ripple(), role = Role.Button, onClickLabel = expand) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick); onClick()
            }
            .padding(start = 16.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // newest first on screen, so the range reads oldest → newest like the B mockup ("Abril a novembro")
        Text(stringResource(R.string.memory_fold, oldest, newest.lowercase()), style = Elumem.type.label, color = Lumen.Ink2, modifier = Modifier.weight(1f))
        Text(pluralStringResource(R.plurals.memory_fold_count, count, count), style = Elumem.type.meta, color = Lumen.Muted)
        LumenIcon(LumenIcons.ChevronDown, 18.dp, Lumen.Ink2)
    }
}

@Composable
private fun MemorySkeleton() {
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        repeat(2) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SkeletonBar(90.dp, 14.dp, Modifier.padding(horizontal = 4.dp))
                Column(Modifier.fillMaxWidth().card(RoundedCornerShape(22.dp)).padding(12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    repeat(3) {
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(40.dp).background(Lumen.Chip, RoundedCornerShape(14.dp)))
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { SkeletonBar(200.dp, 12.dp); SkeletonBar(120.dp, 10.dp) }
                        }
                    }
                }
            }
        }
    }
}
