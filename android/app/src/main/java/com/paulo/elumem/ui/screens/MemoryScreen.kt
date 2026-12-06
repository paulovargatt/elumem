package com.paulo.elumem.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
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
import androidx.compose.ui.unit.dp
import com.paulo.elumem.R
import com.paulo.elumem.chat.MemoryBlock
import com.paulo.elumem.chat.MemoryGroup
import com.paulo.elumem.chat.MemoryUi
import com.paulo.elumem.data.VoiceNote
import com.paulo.elumem.ui.brand.ElumemMark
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
import com.paulo.elumem.ui.theme.Elumem
import com.paulo.elumem.ui.theme.Lumen
import kotlinx.coroutines.launch
import java.time.LocalDate

interface MemoryActions {
    fun back() {}
    fun ask(question: String) {}
    fun askByVoice() {}
    fun open(id: Int, n: Int) {}
    fun shut(id: Int, n: Int) {}
}

/** Memória: the conversation's blocks by period, newest first; a block zooms into its halves in place. */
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
        when {
            memory.loading -> MemorySkeleton()
            groups.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(stringResource(R.string.memory_empty_title), stringResource(R.string.memory_empty_body), mark = { ElumemMark(MarkState.Idle, 120.dp) })
            }
            else -> LazyColumn(
                state = list,
                modifier = Modifier.fillMaxSize().fadeBottom(with(density) { 24.dp.toPx() }),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 20.dp + nav),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                groups.forEachIndexed { gi, g ->
                    if (fold && g in middle) {
                        if (g === middle.first()) item(key = "fold") {
                            FoldPill(middle.first().label, middle.last().label, middle.size, Modifier.animateItem()) { unfolded = true }
                        }
                    } else item(key = "g:${g.label}:$gi") {
                        GroupSection(g, actions, today, Modifier.animateItem())
                    }
                }
            }
        }
    }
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
    val label = stringResource(R.string.memory_ask)
    fun submit() {
        val q = state.text.toString().trim()
        if (q.isEmpty()) return
        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
        actions.ask(q)
        state.clearText()
    }
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier.fillMaxWidth().heightIn(min = 56.dp)
            // the accent glow under the field (B: 0 10px 28px -12px accent 40%)
            .dropShadow(shape, androidx.compose.ui.graphics.shadow.Shadow(radius = 28.dp, color = Lumen.Accent.copy(alpha = .40f), spread = (-12).dp, offset = androidx.compose.ui.unit.DpOffset(0.dp, 10.dp)))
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
            onKeyboardAction = { submit() },
            modifier = Modifier.weight(1f).semantics { contentDescription = label },
            decorator = { inner ->
                Box(Modifier.heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                    if (state.text.isEmpty()) Text(label, style = Elumem.type.body, color = Lumen.Muted, maxLines = 1)
                    inner()
                }
            },
        )
        if (state.text.isNotBlank()) {
            RoundButton(LumenIcons.ArrowUp, stringResource(R.string.cd_send), ::submit, style = RoundStyle.Accent, size = 44.dp, iconSize = 20.dp)
        } else {
            val voice = stringResource(R.string.cd_ask_voice)
            Box(
                Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(Lumen.AccentSoft)
                    .clickable(role = Role.Button, onClickLabel = voice) { haptics.performHapticFeedback(HapticFeedbackType.ContextClick); actions.askByVoice() }
                    .semantics { contentDescription = voice },
                contentAlignment = Alignment.Center,
            ) { LumenIcon(LumenIcons.Mic, 22.dp, Lumen.Accent) }
        }
    }
}

@Composable
private fun GroupSection(g: MemoryGroup, actions: MemoryActions, today: LocalDate, modifier: Modifier) {
    val total = g.blocks.sumOf { it.n }
    val anyOpen = g.blocks.any { it.open }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).semantics(mergeDescendants = true) { heading() }, verticalAlignment = Alignment.Bottom) {
            Text(g.label, style = Elumem.type.section, color = Lumen.Ink, modifier = Modifier.weight(1f))
            Text(pluralStringResource(R.plurals.messages_count, total, total), style = Elumem.type.meta, color = Lumen.Muted)
        }
        val shape = RoundedCornerShape(22.dp)
        Column(
            Modifier.fillMaxWidth().card(shape).then(if (anyOpen) Modifier.border(1.5.dp, Lumen.Accent.copy(alpha = .24f), shape) else Modifier)
                .clip(shape).animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
        ) {
            g.blocks.forEachIndexed { i, b ->
                if (i > 0) Box(Modifier.padding(start = 64.dp).fillMaxWidth().height(1.dp).background(Lumen.Divider))
                BlockRow(b, actions, today)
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

@Composable
private fun BlockRow(b: MemoryBlock, actions: MemoryActions, today: LocalDate) {
    val haptics = LocalHapticFeedback.current
    val zoomable = b.n > 1
    val (icon, accent) = iconFor(b)
    val state = stringResource(if (b.open) R.string.chat_close_block else R.string.chat_open_block)
    val rot by animateFloatAsState(if (b.open) -90f else 0f, spring(Spring.DampingRatioMediumBouncy), label = "chev")
    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 58.dp)
                .then(if (zoomable) Modifier.clickable(role = Role.Button, onClickLabel = state) {
                    haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    if (b.open) actions.shut(b.id, b.n) else actions.open(b.id, b.n)
                }.semantics { stateDescription = state } else Modifier)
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
            if (zoomable) LumenIcon(LumenIcons.ChevronRight, 18.dp, if (b.open) Lumen.Accent else Lumen.Muted, Modifier.rotate(rot))
        }
        AnimatedVisibility(b.open && b.children.isNotEmpty(), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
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
    val haptics = LocalHapticFeedback.current
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Lumen.AccentWash)
            .drawBehind {
                val x = 23.dp.toPx()
                drawLine(Lumen.AccentLine, Offset(x, 0f), Offset(x, size.height - 28.dp.toPx()), strokeWidth = 1.5.dp.toPx())
            }
            .padding(start = 48.dp, top = 4.dp, bottom = 4.dp),
    ) {
        children.forEach { c ->
            val zoomable = c.n > 1
            Column {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .then(if (zoomable) Modifier.clickable(role = Role.Button) {
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            if (c.open) actions.shut(c.id, c.n) else actions.open(c.id, c.n)
                        } else Modifier)
                        .drawBehind {
                            val cy = size.height / 2f
                            val cx = -25.dp.toPx()
                            drawCircle(Lumen.Surface, 4.5.dp.toPx(), Offset(cx, cy))
                            drawCircle(Lumen.Accent, 4.5.dp.toPx(), Offset(cx, cy), style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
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
                    if (zoomable) LumenIcon(if (c.open) LumenIcons.ChevronUp else LumenIcons.ChevronRight, 18.dp, if (c.open) Lumen.Accent else Lumen.Muted)
                }
                AnimatedVisibility(c.open && c.children.isNotEmpty(), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                    ZoomPanel(c.children, actions, today, Modifier.padding(end = 8.dp, bottom = 6.dp))
                }
            }
        }
    }
}

@Composable
private fun FoldPill(newest: String, oldest: String, count: Int, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().height(48.dp).clip(CircleShape).background(Lumen.Chip).clickable(role = Role.Button, onClick = onClick)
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
    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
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
