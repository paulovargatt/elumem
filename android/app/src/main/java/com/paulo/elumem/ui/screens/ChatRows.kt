package com.paulo.elumem.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.foundation.text.appendInlineContent
import coil3.compose.AsyncImage
import com.paulo.elumem.R
import com.paulo.elumem.chat.ChatItem
import com.paulo.elumem.data.PendingItem
import com.paulo.elumem.data.VoiceNote
import com.paulo.elumem.ui.brand.ElumemMark
import com.paulo.elumem.ui.brand.MarkState
import com.paulo.elumem.ui.components.Dates
import com.paulo.elumem.ui.components.LumenIcon
import com.paulo.elumem.ui.components.LumenIcons
import com.paulo.elumem.ui.components.SkeletonBar
import com.paulo.elumem.ui.components.card
import com.paulo.elumem.ui.components.pressScale
import com.paulo.elumem.ui.components.stackedCard
import com.paulo.elumem.ui.theme.Elumem
import com.paulo.elumem.ui.theme.Lumen
import java.time.LocalDate
import kotlin.math.abs

/** Turns an image name of the conversation into something Coil loads (null = not loadable here: tests). */
val LocalImageModel = staticCompositionLocalOf<(String) -> Any?> { { null } }

/** What a chat row can ask for. */
interface RowActions {
    fun open(id: Int, n: Int) {}
    fun shut(id: Int, n: Int) {}
    fun retry(id: String) {}
    fun remove(id: String) {}
    fun openAgent(name: String?) {}
}

private val UserShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp, bottomEnd = 8.dp, bottomStart = 24.dp)
private val UserShadow = RoundedCornerShape(24.dp)

/** True for the AI's side of the conversation (packed closer together: one "article"). */
fun ChatItem.isAiSide() = this is ChatItem.Thought || this is ChatItem.Tool || this is ChatItem.Assistant ||
    this is ChatItem.Streaming || this is ChatItem.AgentReport

/** One row of the conversation. */
@Composable
fun ChatRow(item: ChatItem, actions: RowActions, modifier: Modifier = Modifier, today: LocalDate = LocalDate.now()) {
    val indent = (item.depth * 14).dp
    val m = modifier.fillMaxWidth().padding(start = indent).then(if (item.depth > 0) Modifier.depthGuide() else Modifier)
    when (item) {
        is ChatItem.Summary -> SummaryRow(item, actions, m, today)
        is ChatItem.Day -> DayRow(item, m)
        is ChatItem.User -> UserRow(item.text, item.images, m)
        is ChatItem.Voice -> VoiceRow(item.durationMs, item.transcript, item.date, m)
        is ChatItem.Assistant -> AssistantRow(item, actions, m)
        is ChatItem.Thought -> ThoughtRow(item.text, live = false, m)
        is ChatItem.Tool -> ToolRow(item.label, item.call?.name, item.detail, item.failed, item.running, m)
        is ChatItem.AgentReport -> AgentRow(item, actions, m)
        is ChatItem.Note -> NoteRow(item.text, m)
        is ChatItem.Streaming -> StreamingRow(item, actions, m)
        is ChatItem.Pending -> PendingRow(item.item, actions, m)
    }
}

/** Nested rows of an opened block hang from a thin accent line. */
private fun Modifier.depthGuide() = drawBehind {
    drawLine(Lumen.AccentLine, Offset(-8.dp.toPx(), 0f), Offset(-8.dp.toPx(), size.height), strokeWidth = 1.5.dp.toPx())
}

@Composable
private fun SummaryRow(s: ChatItem.Summary, actions: RowActions, modifier: Modifier, today: LocalDate) {
    val haptics = LocalHapticFeedback.current
    val source = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(18.dp)
    val rot by animateFloatAsState(if (s.open) 1f else 0f, spring(Spring.DampingRatioMediumBouncy), label = "chev")
    val label = stringResource(if (s.open) R.string.chat_close_block else R.string.chat_open_block)
    val count = pluralStringResource(R.plurals.messages_count, s.n, s.n)
    val meta = listOfNotNull("#${s.id}", count, s.date?.let { Dates.short(it, today) }).joinToString(" · ")
    Row(
        modifier
            .padding(bottom = 4.dp)
            .pressScale(source, 0.98f)
            .stackedCard(shape, s.open)
            .clip(shape)
            .clickable(source, ripple(), role = Role.Button, onClickLabel = label) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                if (s.open) actions.shut(s.id, s.n) else actions.open(s.id, s.n)
            }
            .semantics { stateDescription = label }
            .heightIn(min = 60.dp)
            .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            if (s.text == null) {
                SkeletonBar(180.dp, 14.dp, Modifier.padding(vertical = 3.dp))
            } else {
                Text(
                    s.text, style = Elumem.type.rowTitle, color = Lumen.Ink,
                    maxLines = if (s.open) 3 else 1, overflow = TextOverflow.Ellipsis,
                )
            }
            Text(meta, style = Elumem.type.meta, color = Lumen.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(
            Modifier.size(32.dp).background(if (s.open) Lumen.AccentSoft else Lumen.Chip, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            LumenIcon(if (s.open) LumenIcons.Collapse else LumenIcons.Expand, 16.dp, if (s.open) Lumen.Accent else Lumen.Ink2,
                Modifier.graphicsLayer { scaleX = 1f - 0.25f * (1f - abs(rot * 2f - 1f)); scaleY = scaleX })
        }
    }
}

@Composable
private fun DayRow(d: ChatItem.Day, modifier: Modifier) {
    val today = d.label == stringResource(R.string.chat_today) || d.label == stringResource(R.string.chat_yesterday)
    val text = if (today) "${d.label} · ${Dates.longDay(d.date)}" else d.label
    Row(modifier.padding(vertical = 2.dp).semantics(mergeDescendants = true) { heading() }, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.weight(1f).height(1.dp).background(Lumen.Hairline))
        Text(text, style = Elumem.type.meta, color = Lumen.Muted)
        Box(Modifier.weight(1f).height(1.dp).background(Lumen.Hairline))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.copyOnLongPress(text: String): Modifier {
    val clip = LocalClipboardManager.current
    val haptics = LocalHapticFeedback.current
    return combinedClickable(
        interactionSource = remember { MutableInteractionSource() }, indication = null,
        onLongClick = { haptics.performHapticFeedback(HapticFeedbackType.LongPress); clip.setText(AnnotatedString(text)) },
        onClick = {},
    )
}

@Composable
private fun UserRow(text: String, images: List<String>, modifier: Modifier, footer: (@Composable () -> Unit)? = null, dim: Boolean = false) {
    BoxWithConstraints(modifier) {
        val mw = maxWidth
        Column(
            Modifier
                .align(Alignment.CenterEnd)
                .widthIn(max = mw * 0.82f)
                .card(UserShape, shadowShape = UserShadow)
                .clip(UserShape)
                .copyOnLongPress(text)
                .padding(if (images.isNotEmpty()) 6.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (images.isNotEmpty()) ImageGrid(images, mw * 0.82f - 12.dp)
            if (text.isNotEmpty()) Text(
                text, style = Elumem.type.body, color = if (dim) Lumen.Ink2 else Lumen.Ink,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = if (images.isNotEmpty()) 6.dp else 12.dp)
                    .padding(bottom = if (footer != null) 0.dp else 0.dp),
            )
            if (footer != null) Box(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)) { footer() }
        }
    }
}

@Composable
private fun ImageGrid(images: List<String>, width: Dp) {
    val model = LocalImageModel.current
    val cols = if (images.size == 1) 1 else 2
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        images.chunked(cols).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { name ->
                    val m = model(name)
                    val w = (width - 4.dp * (cols - 1)) / cols
                    val shape = RoundedCornerShape(18.dp)
                    Box(Modifier.width(w).aspectRatio(if (cols == 1) 4f / 3f else 1f).clip(shape).background(Lumen.Chip), contentAlignment = Alignment.Center) {
                        LumenIcon(LumenIcons.Image, 24.dp, Lumen.Muted)
                        if (m != null) AsyncImage(m, stringResource(R.string.cd_image), contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
                    }
                }
            }
        }
    }
}

/** A decorative waveform drawn from the note itself (the audio is not kept after transcription). */
@Composable
private fun Waveform(seed: Int, bars: Int, played: Float, modifier: Modifier = Modifier) {
    Row(modifier.height(28.dp), horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
        var x = seed.toLong() and 0xffffffffL
        for (i in 0 until bars) {
            x = (x * 1103515245L + 12345L) and 0x7fffffffL
            val h = 6 + (x % 21).toInt()
            Box(Modifier.width(3.dp).height(h.dp).background(if (i < bars * played) Lumen.Accent else Lumen.AccentBar, RoundedCornerShape(2.dp)))
        }
    }
}

@Composable
fun VoiceRow(durationMs: Long, transcript: String, date: Long?, modifier: Modifier, pending: Boolean = false, error: String? = null) {
    var open by rememberSaveable(transcript) { mutableStateOf(false) }
    val clock = VoiceNote.clock(durationMs)
    BoxWithConstraints(modifier) {
        Column(
            Modifier
                .align(Alignment.CenterEnd)
                .width(minOf(312.dp, maxWidth * 0.86f))
                .card(UserShape, shadowShape = UserShadow)
                .clip(UserShape)
                .semantics(mergeDescendants = true) {}
                .padding(start = 12.dp, end = 16.dp, top = 12.dp, bottom = 14.dp)
                .animateContentSize(spring(stiffness = Spring.StiffnessMediumLow)),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val cd = stringResource(R.string.cd_voice_note, clock)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.semantics { contentDescription = cd }) {
                Box(
                    Modifier.size(44.dp).background(if (pending) Lumen.AccentSoft else Lumen.Accent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { LumenIcon(LumenIcons.Mic, 20.dp, if (pending) Lumen.Accent else Lumen.OnAccent) }
                Waveform(transcript.hashCode() xor durationMs.toInt(), 22, if (pending) 0f else 0.32f, Modifier.weight(1f))
                Text(clock, style = Elumem.type.meta.copy(fontSize = Elumem.type.caption.fontSize), color = Lumen.Ink2)
            }
            Column(
                Modifier.padding(horizontal = 4.dp).then(if (transcript.isNotBlank() && !pending) Modifier.clickable(role = Role.Button) { open = !open } else Modifier),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (transcript.isNotBlank()) Text(
                    transcript, style = Elumem.type.body.copy(fontSize = Elumem.type.rowTitle.fontSize, lineHeight = Elumem.type.body.lineHeight * 0.92f),
                    color = Lumen.Ink, maxLines = if (open) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis,
                )
                val meta = buildAnnotatedString {
                    when {
                        error != null -> withStyle(SpanStyle(color = Lumen.Danger)) { append(error) }
                        pending -> append(stringResource(R.string.voice_transcribing))
                        else -> {
                            append(stringResource(R.string.voice_transcribed, date?.let { Dates.time(it) } ?: clock))
                            if (transcript.isNotBlank()) {
                                append(" · ")
                                withStyle(SpanStyle(color = Lumen.Accent)) { append(stringResource(if (open) R.string.voice_hide else R.string.voice_see)) }
                            }
                        }
                    }
                }
                Text(meta, style = Elumem.type.meta, color = Lumen.Muted)
            }
        }
    }
}

@Composable
private fun AssistantRow(a: ChatItem.Assistant, actions: RowActions, modifier: Modifier) {
    MarkdownBlocks(
        a.blocks, modifier.padding(start = 4.dp, end = 8.dp).copyOnLongPress(a.text),
        onAgent = { actions.openAgent(it) },
    )
}

@Composable
private fun ThoughtRow(text: String, live: Boolean, modifier: Modifier) {
    var open by rememberSaveable(text.take(40)) { mutableStateOf(false) }
    val long = text.length > 180
    Row(modifier.padding(start = 4.dp, end = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (live) ElumemMark(MarkState.Thinking, 20.dp, Modifier.padding(top = 2.dp))
        Column(
            Modifier.weight(1f).animateContentSize().then(if (long) Modifier.clickable(role = Role.Button) { open = !open } else Modifier),
        ) {
            Text(text, style = Elumem.type.thought, color = Lumen.Muted, maxLines = if (open || !long) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
            if (long) Text(
                stringResource(if (open) R.string.thought_less else R.string.thought_more),
                style = Elumem.type.meta, color = Lumen.Accent, modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

private fun toolIcon(name: String?, label: String): ImageVector = when (name) {
    "zoom" -> LumenIcons.Layers
    "web_search", "web_fetch" -> LumenIcons.Globe
    "spawn", "tell" -> LumenIcons.Agent
    "read", "write", "edit" -> LumenIcons.File
    "date" -> LumenIcons.Calendar
    null -> when {
        label.startsWith("Consultou a memória") || label.startsWith("Leu a conversa") -> LumenIcons.Layers
        label.startsWith("Buscou na web") || label.startsWith("Abriu a página") -> LumenIcons.Globe
        else -> LumenIcons.Tool
    }
    else -> LumenIcons.Tool
}

@Composable
private fun ToolRow(label: String, name: String?, detail: String?, failed: Boolean, running: Boolean, modifier: Modifier) {
    var open by rememberSaveable(label) { mutableStateOf(false) }
    val tr = rememberInfiniteTransition(label = "tool")
    val pulse by tr.animateFloat(0.45f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "p")
    Column(modifier.padding(start = 4.dp, end = 8.dp).animateContentSize()) {
        Row(
            Modifier.heightIn(min = 24.dp).then(if (!detail.isNullOrBlank()) Modifier.clickable(role = Role.Button) { open = !open } else Modifier),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            LumenIcon(if (failed) LumenIcons.Alert else toolIcon(name, label), 16.dp, if (failed) Lumen.Danger else Lumen.Muted, Modifier.alpha(if (running) pulse else 1f))
            Text(
                label, style = Elumem.type.tool, color = if (failed) Lumen.Danger else Lumen.Muted,
                maxLines = if (open) 4 else 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            if (!detail.isNullOrBlank()) LumenIcon(if (open) LumenIcons.ChevronUp else LumenIcons.ChevronDown, 14.dp, Lumen.Muted)
        }
        AnimatedVisibility(open && !detail.isNullOrBlank(), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Text(
                detail.orEmpty().take(4000), style = Elumem.type.mono, color = Lumen.Ink2,
                modifier = Modifier.padding(top = 6.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Lumen.Chip).padding(12.dp),
            )
        }
    }
}

@Composable
private fun AgentRow(a: ChatItem.AgentReport, actions: RowActions, modifier: Modifier) {
    Column(modifier.padding(start = 4.dp, end = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            Modifier.clip(CircleShape).background(Lumen.AccentSoft).clickable(role = Role.Button) { actions.openAgent(a.name) }
                .padding(start = 8.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LumenIcon(LumenIcons.Agent, 14.dp, Lumen.Accent)
            Text(a.name, style = Elumem.type.meta, color = Lumen.Accent)
        }
        MarkdownBlocks(com.paulo.elumem.chat.Md.parse(a.text), onAgent = { actions.openAgent(it) })
    }
}

@Composable
private fun NoteRow(text: String, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Text(
            text, style = Elumem.type.meta, color = Lumen.Ink2, textAlign = TextAlign.Center,
            modifier = Modifier.clip(RoundedCornerShape(12.dp)).background(Lumen.Chip).padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun StreamingRow(s: ChatItem.Streaming, actions: RowActions, modifier: Modifier) {
    when (s.kind) {
        "mind" -> ThoughtRow(s.text, live = true, modifier)
        "tool" -> ToolRow(s.text, null, null, failed = false, running = true, modifier)
        else -> Column(modifier.padding(start = 4.dp, end = 8.dp)) {
            val blocks = s.blocks.ifEmpty { com.paulo.elumem.chat.Md.parse(s.text) }
            val last = blocks.lastOrNull() as? com.paulo.elumem.chat.MdBlock.Para
            if (last == null) {
                MarkdownBlocks(blocks, onAgent = { actions.openAgent(it) })
                Caret(Modifier.padding(top = 6.dp))
            } else {
                // The caret rides at the end of the last paragraph, as the text grows.
                if (blocks.size > 1) MarkdownBlocks(blocks.dropLast(1), Modifier.padding(bottom = 8.dp), onAgent = { actions.openAgent(it) })
                val spans = last.lines.flatMapIndexed { i, l -> if (i == 0) l else listOf(com.paulo.elumem.chat.MdInline.Text("\n")) + l }
                val text = androidx.compose.ui.text.buildAnnotatedString {
                    append(inlineText(spans, Lumen.Ink) { actions.openAgent(it) })
                    append(' ')
                    appendInlineContent("caret", "▍")
                }
                val caret = mapOf(
                    "caret" to androidx.compose.foundation.text.InlineTextContent(
                        androidx.compose.ui.text.Placeholder(1.1.em, 1.1.em, androidx.compose.ui.text.PlaceholderVerticalAlign.Center),
                    ) { Caret() },
                )
                Text(text, style = Elumem.type.body, color = Lumen.Ink, inlineContent = caret)
            }
        }
    }
}

/** The streaming caret: an accent dot with a halo, breathing. */
@Composable
fun Caret(modifier: Modifier = Modifier) {
    val reduced = Elumem.reducedMotion
    val tr = rememberInfiniteTransition(label = "caret")
    val a by tr.animateFloat(1f, if (reduced) 1f else 0.2f, infiniteRepeatable(tween(500), RepeatMode.Reverse), label = "a")
    Box(modifier.size(18.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(18.dp).background(Lumen.Accent.copy(alpha = .16f * a), CircleShape))
        Box(Modifier.size(10.dp).scale(0.85f + 0.15f * a).background(Lumen.Accent, CircleShape))
    }
}

@Composable
private fun PendingRow(p: PendingItem, actions: RowActions, modifier: Modifier) {
    val voice = VoiceNote.parse(p.preview)
    if (voice != null || p.kind == "voice") {
        val (ms, text) = voice ?: (0L to "")
        Column(modifier, horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            VoiceRow(ms, text, null, Modifier.fillMaxWidth(), pending = p.error == null, error = p.error)
            if (p.error != null) PendingActions(p, actions)
        }
        return
    }
    Column(modifier, horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        UserRow(p.preview, emptyList(), Modifier.fillMaxWidth().alpha(if (p.error != null) 1f else 0.78f), dim = true)
        if (p.error != null) PendingActions(p, actions)
        else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(end = 8.dp)) {
            LumenIcon(LumenIcons.Clock, 14.dp, Lumen.Muted)
            Text(stringResource(R.string.pending_sending), style = Elumem.type.meta, color = Lumen.Muted)
        }
    }
}

@Composable
private fun PendingActions(p: PendingItem, actions: RowActions) {
    Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(end = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LumenIcon(LumenIcons.Alert, 14.dp, Lumen.Danger)
            Text(p.error.orEmpty(), style = Elumem.type.meta, color = Lumen.Danger, textAlign = TextAlign.End)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            com.paulo.elumem.ui.components.QuietButton(stringResource(R.string.pending_remove), { actions.remove(p.id) }, color = Lumen.Ink2)
            com.paulo.elumem.ui.components.QuietButton(stringResource(R.string.pending_retry), { actions.retry(p.id) }, color = Lumen.Accent) {
                LumenIcon(LumenIcons.Retry, 16.dp, Lumen.Accent)
            }
        }
    }
}

/** The "waiting" row: a small thinking mark and the server's caption. */
@Composable
fun TypingRow(caption: String, modifier: Modifier = Modifier) {
    Row(modifier.padding(start = 4.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        ElumemMark(MarkState.Thinking, 24.dp)
        Text(caption, style = Elumem.type.thought, color = Lumen.Muted)
    }
}

