package com.paulo.elumem.ui.screens

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import coil3.compose.AsyncImage
import com.paulo.elumem.R
import com.paulo.elumem.chat.ChatItem
import com.paulo.elumem.chat.Md
import com.paulo.elumem.chat.MdBlock
import com.paulo.elumem.chat.MdInline
import com.paulo.elumem.data.PendingItem
import com.paulo.elumem.data.VoiceNote
import com.paulo.elumem.ui.brand.ElumemMark
import com.paulo.elumem.ui.brand.MarkState
import com.paulo.elumem.ui.components.Dates
import com.paulo.elumem.ui.components.LumenIcon
import com.paulo.elumem.ui.components.LumenIcons
import com.paulo.elumem.ui.components.QuietButton
import com.paulo.elumem.ui.components.SkeletonBar
import com.paulo.elumem.ui.components.card
import com.paulo.elumem.ui.components.pressScale
import com.paulo.elumem.ui.theme.Elumem
import com.paulo.elumem.ui.theme.Lumen
import com.paulo.elumem.ui.theme.Motion
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sin

/** Turns an image name of the conversation into something Coil loads (null = not loadable here: tests). */
val LocalImageModel = staticCompositionLocalOf<(String) -> Any?> { { null } }

/**
 * Opens an image full screen from a screen that outlives the row (a row scrolled out of the list would take its
 * viewer with it). null = the row hosts the viewer itself (tests, previews).
 */
val LocalImageOpener = staticCompositionLocalOf<((model: Any, description: String?) -> Unit)?> { null }

/** What a chat row can ask for. */
interface RowActions {
    fun open(id: Int, n: Int) {}
    fun shut(id: Int, n: Int) {}
    fun retry(id: String) {}
    fun remove(id: String) {}
    fun openAgent(name: String?) {}
    /** A page Elumem wrote, from its card. */
    fun openPage(name: String, title: String) {}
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
        is ChatItem.Tool -> {
            // a page written shows as its card: the call's own label and answer say nothing more
            val page = item.page
            if (page == null) ToolRow(item.label, item.call?.name, item.detail, item.failed, item.running, m)
            else PageCard(page.title, m) { actions.openPage(page.name, page.title) }
        }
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

/**
 * The summary block's card: [com.paulo.elumem.ui.components.stackedCard] with the open state as a fraction, so the
 * peeking sheet, the shadow under it and the border ease between closed (0) and open (1) instead of jumping.
 * [open] must already be clamped to 0..1 (a spring overshoots, and Color rejects an alpha outside it).
 */
private fun Modifier.summaryCard(shape: Shape, open: Float, border: Color) = this
    .dropShadow(shape, Shadow(radius = 20.dp, color = Lumen.Shadow.copy(alpha = .14f), spread = (-12).dp, offset = DpOffset(0.dp, 8.dp)))
    .dropShadow(shape, Shadow(radius = 0.dp, color = Lumen.Shadow.copy(alpha = .06f * (1f - open)), spread = 0.dp, offset = DpOffset(0.dp, 4.dp)))
    .dropShadow(shape, Shadow(radius = 0.dp, color = Lumen.Sheet2.copy(alpha = 1f - open), spread = (-1).dp, offset = DpOffset(0.dp, 4.dp)))
    .dropShadow(shape, Shadow(radius = 2.dp, color = Lumen.Shadow.copy(alpha = .04f), spread = 0.dp, offset = DpOffset(0.dp, 1.dp)))
    .background(Lumen.Surface, shape)
    .border(1.dp + 0.5.dp * open, border, shape)

@Composable
private fun SummaryRow(s: ChatItem.Summary, actions: RowActions, modifier: Modifier, today: LocalDate) {
    val haptics = LocalHapticFeedback.current
    val source = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(18.dp)
    val rot by animateFloatAsState(if (s.open) 1f else 0f, spring(Spring.DampingRatioMediumBouncy), label = "chev")
    val openAnim by animateFloatAsState(if (s.open) 1f else 0f, Motion.gentle(), label = "open")
    // The spring overshoots a hair past 0 and 1; the colors below need a true fraction.
    val opened = openAnim.coerceIn(0f, 1f)
    // Colors follow the animated fraction over fresh Lumen reads (not animateColorAsState): a lamp switch repaints
    // them at once in the new palette instead of crossfading from the old one, while open and close still ease.
    val border = lerp(Lumen.Ring, Lumen.Accent.copy(alpha = .24f), opened)
    val tint = lerp(Lumen.Ink2, Lumen.Accent, opened)
    val label = stringResource(if (s.open) R.string.chat_close_block else R.string.chat_open_block)
    val count = pluralStringResource(R.plurals.messages_count, s.n, s.n)
    val meta = listOfNotNull("#${s.id}", count, s.date?.let { Dates.short(it, today) }).joinToString(" · ")
    Row(
        modifier
            .padding(bottom = 4.dp)
            .pressScale(source, 0.98f)
            .summaryCard(shape, opened, border)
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
            Modifier.size(32.dp).drawBehind { drawCircle(lerp(Lumen.Chip, Lumen.AccentSoft, opened)) },
            contentAlignment = Alignment.Center,
        ) {
            LumenIcon(if (s.open) LumenIcons.Collapse else LumenIcons.Expand, 16.dp, tint,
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

/** One row's copy-on-long-press feedback: the press squeeze, an accent flash and the "Copiado" chip. */
@Stable
private class CopyFeedback {
    val source = MutableInteractionSource()
    var shown by mutableStateOf(false)
    var count by mutableIntStateOf(0)
    val flash = Animatable(0f)
}

@Composable
private fun rememberCopyFeedback(): CopyFeedback {
    val c = remember { CopyFeedback() }
    val reduced = Elumem.reducedMotion
    LaunchedEffect(c.count) {
        if (c.count == 0) return@LaunchedEffect
        c.shown = true
        launch {
            c.flash.snapTo(1f)
            c.flash.animateTo(0f, tween(if (reduced) 250 else 700, easing = Motion.EmphasizedDecelerate))
        }
        delay(1300)
        c.shown = false
    }
    return c
}

/**
 * Long press copies [text]. A gesture plus a long-click semantics action, not combinedClickable: that one needs an
 * onClick, and TalkBack would offer "double-tap to activate" on every message for a click that does nothing. The
 * row stays one focus stop, as before. The press interaction drives the squeeze.
 */
@Composable
private fun Modifier.copyOnLongPress(text: String, copy: CopyFeedback): Modifier {
    val clip = LocalClipboardManager.current
    val haptics = LocalHapticFeedback.current
    val label = stringResource(R.string.rows_copy)
    val doCopy: () -> Unit = {
        clip.setText(AnnotatedString(text))
        copy.count++
    }
    return this
        .semantics(mergeDescendants = true) { onLongClick(label) { doCopy(); true } }
        .pointerInput(text, copy) {
            detectTapGestures(
                onPress = { at ->
                    // As clickable does in a scrolling list: the squeeze waits a moment, so a scroll that starts on
                    // a message (or a quick tap) never squeezes it.
                    if (withTimeoutOrNull(PRESS_DELAY_MS) { tryAwaitRelease() } == null) {
                        val press = PressInteraction.Press(at)
                        copy.source.emit(press)
                        copy.source.emit(if (tryAwaitRelease()) PressInteraction.Release(press) else PressInteraction.Cancel(press))
                    }
                },
                onLongPress = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    doCopy()
                },
            )
        }
}

/** Android's tap timeout: how long a press waits before it shows. */
private const val PRESS_DELAY_MS = 100L

/** The bubble's border lights up in the accent and fades, after a copy. Read at draw time: no recomposition. */
private fun Modifier.copyRing(copy: CopyFeedback, shape: Shape) = drawWithContent {
    drawContent()
    val a = copy.flash.value
    if (a > 0f) drawOutline(shape.createOutline(size, layoutDirection, this), Lumen.Accent.copy(alpha = .75f * a), style = Stroke(1.5.dp.toPx()))
}

/** A reply has no bubble: a soft accent wash behind it flashes instead. */
private fun Modifier.copyWash(copy: CopyFeedback) = drawBehind {
    val a = copy.flash.value
    if (a > 0f) {
        val x = 8.dp.toPx()
        val y = 6.dp.toPx()
        drawRoundRect(
            Lumen.AccentSoft.copy(alpha = a), topLeft = Offset(-x, -y), size = Size(size.width + 2 * x, size.height + 2 * y),
            cornerRadius = CornerRadius(14.dp.toPx()),
        )
    }
}

/**
 * "Copiado" with a check, popping in by the row for a moment; TalkBack reads it out. Only before Android 13: from
 * 13 on the system confirms every copy itself (and reads it out), so the row keeps just its flash.
 */
@Composable
private fun CopiedChip(visible: Boolean, end: Boolean, modifier: Modifier) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) return
    val reduced = Elumem.reducedMotion
    val origin = TransformOrigin(if (end) 1f else 0f, 0.5f)
    // On dark the white-on-accent pill is under 4.5:1 for 12 sp text: a soft accent pill with ink instead.
    val dark = Elumem.dark
    val fill = if (dark) Lumen.AccentSoft else Lumen.Accent
    val ink = if (dark) Lumen.Ink else Lumen.OnAccent
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = if (reduced) fadeIn(tween(120)) else fadeIn(tween(120)) + scaleIn(Motion.lively(), initialScale = 0.6f, transformOrigin = origin),
        exit = if (reduced) fadeOut(tween(160)) else fadeOut(tween(180)) + scaleOut(tween(180), targetScale = 0.9f, transformOrigin = origin),
        label = "copied",
    ) {
        Row(
            Modifier
                .semantics { liveRegion = LiveRegionMode.Polite }
                .background(fill, CircleShape)
                .padding(start = 8.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LumenIcon(LumenIcons.Check, 14.dp, ink)
            Text(stringResource(R.string.rows_copied), style = Elumem.type.meta, color = ink)
        }
    }
}

@Composable
private fun UserRow(text: String, images: List<String>, modifier: Modifier, dim: Boolean = false) {
    val copy = rememberCopyFeedback()
    BoxWithConstraints(modifier) {
        val mw = maxWidth
        Column(
            Modifier
                .align(Alignment.CenterEnd)
                .widthIn(max = mw * 0.82f)
                .pressScale(copy.source, 0.97f)
                .card(UserShape, shadowShape = UserShadow)
                .copyRing(copy, UserShape)
                .clip(UserShape)
                .then(if (text.isNotEmpty()) Modifier.copyOnLongPress(text, copy) else Modifier)
                .padding(if (images.isNotEmpty()) 6.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (images.isNotEmpty()) ImageGrid(images, mw * 0.82f - 12.dp)
            if (text.isNotEmpty()) Text(
                text, style = Elumem.type.body, color = if (dim) Lumen.Ink2 else Lumen.Ink,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = if (images.isNotEmpty()) 6.dp else 12.dp),
            )
        }
        // Hangs off the bubble's bottom edge into the gap (the newer row below is drawn first, so the chip stays on top).
        CopiedChip(copy.shown, end = true, modifier = Modifier.align(Alignment.BottomEnd).offset(y = 14.dp).padding(end = 10.dp))
    }
}

@Composable
private fun ImageGrid(images: List<String>, width: Dp) {
    val model = LocalImageModel.current
    val opener = LocalImageOpener.current
    var viewing by remember { mutableStateOf<Any?>(null) }
    val cd = stringResource(R.string.cd_image)
    val openLabel = stringResource(R.string.rows_open_image)
    val cols = if (images.size == 1) 1 else 2
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        images.chunked(cols).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                row.forEach { name ->
                    val m = model(name)
                    val w = (width - 4.dp * (cols - 1)) / cols
                    val shape = RoundedCornerShape(18.dp)
                    Box(
                        Modifier.width(w).aspectRatio(if (cols == 1) 4f / 3f else 1f).clip(shape).background(Lumen.Chip)
                            .then(if (m != null) Modifier.clickable(role = Role.Image, onClickLabel = openLabel) { if (opener != null) opener(m, cd) else viewing = m } else Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        LumenIcon(LumenIcons.Image, 24.dp, Lumen.Muted)
                        if (m != null) AsyncImage(m, cd, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
                    }
                }
            }
        }
    }
    viewing?.let { v -> ImageViewer(v, cd, onDismiss = { viewing = null }) }
}

/**
 * A decorative waveform drawn from the note itself (the audio is not kept after transcription). One canvas, not a
 * box per bar. [grow] 0..1 raises the bars left to right (a fresh note); null = drawn whole.
 */
@Composable
private fun Waveform(seed: Int, bars: Int, played: Float, grow: Animatable<Float, AnimationVector1D>?, modifier: Modifier = Modifier) {
    val heights = remember(seed, bars) {
        var x = seed.toLong() and 0xffffffffL
        IntArray(bars) {
            x = (x * 1103515245L + 12345L) and 0x7fffffffL
            6 + (x % 21).toInt()
        }
    }
    Canvas(modifier.height(28.dp)) {
        val w = 3.dp.toPx()
        val step = w + 3.dp.toPx()
        val corner = CornerRadius(2.dp.toPx())
        val g = grow?.value ?: 1f
        for (i in 0 until bars) {
            // Each bar rises over half the run, starting a little after the one to its left.
            val start = if (bars > 1) 0.5f * i / (bars - 1) else 0f
            val p = if (g >= 1f) 1f else Motion.EmphasizedDecelerate.transform(((g - start) / 0.5f).coerceIn(0f, 1f))
            val h = heights[i].dp.toPx() * (0.3f + 0.7f * p)
            drawRoundRect(
                if (i < bars * played) Lumen.Accent else Lumen.AccentBar,
                topLeft = Offset(i * step, (size.height - h) / 2f), size = Size(w, h), cornerRadius = corner,
            )
        }
    }
}

@Composable
fun VoiceRow(
    durationMs: Long, transcript: String, date: Long?, modifier: Modifier, pending: Boolean = false, error: String? = null,
    fresh: Boolean = false,
) {
    var open by rememberSaveable(transcript) { mutableStateOf(false) }
    val clock = VoiceNote.clock(durationMs)
    val reduced = Elumem.reducedMotion
    // A note just recorded ([fresh]) grows its bars in once; one still in the outbox from before (the chat reopened,
    // the row scrolled back into view) is drawn whole.
    val grow = remember { Animatable(if (pending && fresh && !reduced) 0f else 1f) }
    LaunchedEffect(Unit) { if (grow.value < 1f) grow.animateTo(1f, tween(400, easing = LinearEasing)) }
    BoxWithConstraints(modifier) {
        Column(
            Modifier
                .align(Alignment.CenterEnd)
                .width(minOf(312.dp, maxWidth * 0.86f))
                .card(UserShape, shadowShape = UserShadow)
                .clip(UserShape)
                .semantics(mergeDescendants = true) {}
                .padding(start = 12.dp, end = 16.dp, top = 12.dp, bottom = 14.dp)
                .animateContentSize(Motion.gentle()),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val cd = stringResource(R.string.cd_voice_note, clock)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.semantics { contentDescription = cd }) {
                Box(
                    Modifier.size(44.dp).background(if (pending) Lumen.AccentSoft else Lumen.Accent, CircleShape),
                    contentAlignment = Alignment.Center,
                ) { LumenIcon(LumenIcons.Mic, 20.dp, if (pending) Lumen.Accent else Lumen.OnAccent) }
                Waveform(transcript.hashCode() xor durationMs.toInt(), 22, if (pending) 0f else 0.32f, grow, Modifier.weight(1f))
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
    // The answer a live row was still revealing when it was logged goes on from there, once; read only when the
    // row is first composed, so scrolling back to it (or a new process) shows it whole.
    val paces = LocalPaces.current
    val reduced = Elumem.reducedMotion
    val pace = remember { if (paces == null || reduced) null else paces.claim(a.text) }
    // read through derivedStateOf: the row recomposes when the reveal ends, not every frame of it
    val revealing by remember(pace) { derivedStateOf { pace != null && pace.shown < pace.target } }
    if (paces != null && pace != null && revealing) {
        DrivePace(pace, paces, key = a.key)
        val cuts = remember(a.text) { Md.cuts(a.text) }
        val end by remember(pace, a.text) { derivedStateOf { revealEnd(a.text, pace.shown, final = true) } }
        val blocks = remember(a.text, end) { revealed(a.text, a.blocks, cuts, end) }
        Column(modifier.padding(start = 4.dp, end = 8.dp)) {
            LiveReply(blocks, actions, fade = false)
        }
        return
    }
    val copy = rememberCopyFeedback()
    Box(modifier) {
        MarkdownBlocks(
            a.blocks,
            Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 8.dp)
                .pressScale(copy.source, 0.99f)
                .copyWash(copy)
                .copyOnLongPress(a.text, copy),
            style = Elumem.type.reading,
            onAgent = { actions.openAgent(it) },
        )
        CopiedChip(copy.shown, end = false, modifier = Modifier.align(Alignment.BottomStart).offset(y = 14.dp).padding(start = 4.dp))
    }
}

@Composable
private fun ThoughtRow(text: String, live: Boolean, modifier: Modifier) {
    val haptics = LocalHapticFeedback.current
    var open by rememberSaveable(text.take(40)) { mutableStateOf(false) }
    val long = text.length > 180
    Row(modifier.padding(start = 4.dp, end = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (live) ElumemMark(MarkState.Thinking, 20.dp, Modifier.padding(top = 2.dp))
        Column(
            Modifier
                .weight(1f)
                .animateContentSize(Motion.gentle())
                .then(
                    if (long) Modifier.clickable(role = Role.Button) {
                        if (!open) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        open = !open
                    } else Modifier,
                ),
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
    "read", "write", "edit", "page", "pages" -> LumenIcons.File
    "date" -> LumenIcons.Calendar
    "todo", "done" -> LumenIcons.Check
    null -> when {
        label.startsWith("Consultou a memória") || label.startsWith("Leu a conversa") -> LumenIcons.Layers
        label.startsWith("Buscou na web") || label.startsWith("Abriu a página") -> LumenIcons.Globe
        else -> LumenIcons.Tool
    }
    else -> LumenIcons.Tool
}

/** An icon that breathes while something is under way. Static under reduced motion; the pulse lives only while shown. */
@Composable
private fun PulsingIcon(icon: ImageVector, size: Dp, tint: Color, periodMs: Int = 700, low: Float = 0.45f) {
    if (Elumem.reducedMotion) {
        LumenIcon(icon, size, tint)
    } else {
        val tr = rememberInfiniteTransition(label = "pulse")
        val a = tr.animateFloat(1f, low, infiniteRepeatable(tween(periodMs, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "a")
        LumenIcon(icon, size, tint, Modifier.graphicsLayer { alpha = a.value })
    }
}

@Composable
private fun ToolRow(label: String, name: String?, detail: String?, failed: Boolean, running: Boolean, modifier: Modifier) {
    val haptics = LocalHapticFeedback.current
    var open by rememberSaveable(label) { mutableStateOf(false) }
    val hasDetail = !detail.isNullOrBlank()
    val turn by animateFloatAsState(if (open) 180f else 0f, Motion.snappy(), label = "chev")
    Column(modifier.padding(start = 4.dp, end = 8.dp).animateContentSize(Motion.gentle())) {
        Row(
            Modifier.heightIn(min = 24.dp).then(
                if (hasDetail) Modifier.clickable(role = Role.Button) {
                    if (!open) haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    open = !open
                } else Modifier,
            ),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val icon = if (failed) LumenIcons.Alert else toolIcon(name, label)
            val tint = if (failed) Lumen.Danger else Lumen.Muted
            if (running) PulsingIcon(icon, 16.dp, tint) else LumenIcon(icon, 16.dp, tint)
            Text(
                label, style = Elumem.type.tool, color = if (failed) Lumen.Danger else Lumen.Muted,
                maxLines = if (open) 4 else 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
            )
            if (hasDetail) LumenIcon(LumenIcons.ChevronDown, 14.dp, Lumen.Muted, Modifier.graphicsLayer { rotationZ = turn })
        }
        // The column's animateContentSize carries the height; the detail only fades.
        AnimatedVisibility(open && hasDetail, enter = fadeIn(tween(220, delayMillis = 60)), exit = fadeOut(tween(120))) {
            Text(
                detail.orEmpty().take(4000), style = Elumem.type.mono, color = Lumen.Ink2,
                modifier = Modifier.padding(top = 6.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Lumen.Code).padding(12.dp),
            )
        }
    }
}

/** A page Elumem wrote: its title on a card that opens it, full screen. */
@Composable
private fun PageCard(title: String, modifier: Modifier, onOpen: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    Row(
        modifier.padding(start = 4.dp, end = 8.dp, top = 4.dp, bottom = 4.dp).fillMaxWidth().card(shape).clip(shape)
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.page_open), onClick = onOpen)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).background(Lumen.AccentSoft, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
            LumenIcon(LumenIcons.File, 20.dp, Lumen.Accent)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = Elumem.type.rowTitle, color = Lumen.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(stringResource(R.string.page_card_hint), style = Elumem.type.meta, color = Lumen.Muted)
        }
        LumenIcon(LumenIcons.ChevronRight, 20.dp, Lumen.Muted)
    }
}

@Composable
private fun AgentRow(a: ChatItem.AgentReport, actions: RowActions, modifier: Modifier) {
    val blocks = remember(a.text) { Md.parse(a.text) }
    Column(modifier.padding(start = 4.dp, end = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            Modifier.clip(CircleShape).background(Lumen.AccentSoft).clickable(role = Role.Button) { actions.openAgent(a.name) }
                .padding(start = 8.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LumenIcon(LumenIcons.Agent, 14.dp, Lumen.Accent)
            Text(a.name, style = Elumem.type.meta, color = Lumen.Accent)
        }
        MarkdownBlocks(blocks, style = Elumem.type.reading, onAgent = { actions.openAgent(it) })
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

/**
 * The streaming reply's fresh characters: everything from [from] on is drawn at [alpha], rising to 1 over 200 ms.
 * One Animatable per streaming row. A chunk arriving mid-fade joins the running fade; once that fade is mostly
 * done, the old tail is settled and the fade restarts for the new one, so a fast stream never stays faint.
 */
@Stable
private class TailFade(start: Int) {
    var from by mutableIntStateOf(start)
    var last = start
    val alpha = Animatable(1f)
}

@Composable
private fun rememberTailFade(length: Int): TailFade {
    val reduced = Elumem.reducedMotion
    // Text already there when the row appears (scrolled back into view, a test) shows at once.
    val fade = remember { TailFade(length) }
    LaunchedEffect(length, reduced) {
        val prev = fade.last
        fade.last = length
        when {
            reduced || length < fade.from -> {
                fade.from = length
                fade.alpha.snapTo(1f)
            }
            length != prev -> {
                if (fade.alpha.value >= 0.6f) {
                    fade.from = minOf(prev, length)
                    fade.alpha.snapTo(0f)
                }
                fade.alpha.animateTo(1f, tween(200, easing = LinearEasing))
                fade.from = length
            }
        }
    }
    return fade
}

@Composable
private fun StreamingRow(s: ChatItem.Streaming, actions: RowActions, modifier: Modifier) {
    when (s.kind) {
        "mind" -> ThoughtRow(s.text, live = true, modifier)
        "tool" -> ToolRow(s.text, null, null, failed = false, running = true, modifier)
        else -> Column(modifier.padding(start = 4.dp, end = 8.dp)) {
            // the answer walks in at a reading pace (Pace); anything else streams as it comes
            val paces = LocalPaces.current
            val pace = if (paces == null || Elumem.reducedMotion || s.kind != "unii") null else rememberLivePace(s, paces)
            if (pace == null) {
                LiveReply(s.blocks.ifEmpty { Md.parse(s.text) }, actions, fade = true)
            } else {
                // recomposed a word at a time, not a frame at a time
                // what shows never goes back as more of the text comes (the text only grows)
                val kept = remember(pace) { intArrayOf(0) }
                val end by remember(pace, s.text) {
                    derivedStateOf {
                        val now = revealEnd(s.text, pace.shown, final = false)
                        (if (kept[0] <= s.text.length) max(now, kept[0]) else now).also { kept[0] = it }
                    }
                }
                val blocks = remember(s, end) { revealed(s.text, s.blocks, s.cuts, end) }
                LiveReply(blocks, actions, fade = false)
            }
        }
    }
}

/** A live answer's pace: what is there when the row first shows counts as shown (never replayed). */
@Composable
private fun rememberLivePace(s: ChatItem.Streaming, paces: Paces): Pace {
    val pace = remember { Pace(s.text.length) }
    val key = s.key
    val text = s.text
    SideEffect {
        pace.target = text.length
        paces.live(key, text, pace)
    }
    DisposableEffect(pace) { onDispose { paces.left(key, pace) } }
    DrivePace(pace, paces, key = null)
    return pace
}

/**
 * A reply still coming in: its blocks, with the caret at the end of the last one. [fade]: its fresh tail fades in
 * (a reply revealed at a reading pace already walks in, and a fade restarted every word would flicker).
 */
@Composable
private fun LiveReply(blocks: List<MdBlock>, actions: RowActions, fade: Boolean) {
    val style = Elumem.type.reading
    val onAgent: (String) -> Unit = { actions.openAgent(it) }
    val last = blocks.lastOrNull() as? MdBlock.Para
    if (last == null) {
        MarkdownBlocks(blocks, style = style, onAgent = onAgent)
        Caret(Modifier.padding(top = 6.dp))
    } else {
        // The caret rides at the end of the last paragraph, as the text grows.
        if (blocks.size > 1) {
            // The same instance while the earlier blocks are unchanged (keys compare by equals), so they
            // skip when a chunk only grows the last paragraph.
            val headNow = blocks.dropLast(1)
            val head = remember(headNow) { headNow }
            MarkdownBlocks(head, style = style, onAgent = onAgent)
        }
        val ink = Lumen.Ink
        val body = remember(last, ink, actions) {
            inlineText(last.lines.flatMapIndexed { i, l -> if (i == 0) l else listOf(MdInline.Text("\n")) + l }, ink, onAgent)
        }
        StreamingTail(
            body, ink, style,
            if (blocks.size > 1) Modifier.padding(top = mdGap(blocks[blocks.size - 2], last)) else Modifier,
            fade,
        )
    }
}

/**
 * The last paragraph of a streaming reply: its fresh tail fading in and the caret at its end. Its own restart
 * scope, so the fade's per-frame reads recompose only this text, not the blocks above it.
 */
@Composable
private fun StreamingTail(body: AnnotatedString, ink: Color, style: TextStyle, modifier: Modifier, fade: Boolean = true) {
    // not fading: a length that never changes, so nothing animates unseen
    val tail = rememberTailFade(if (fade) body.length else 0)
    val from = tail.from.coerceIn(0, body.length)
    val alpha = if (fade) tail.alpha.value else 1f
    val text = buildAnnotatedString {
        append(body)
        // Added last, so it wins over the spans' own colors while the tail fades in.
        if (from < body.length && alpha < 1f) addStyle(SpanStyle(color = ink.copy(alpha = alpha)), from, body.length)
        append(' ')
        appendInlineContent("caret", "▍")
    }
    val caret = remember {
        mapOf("caret" to InlineTextContent(Placeholder(1.1.em, 1.1.em, PlaceholderVerticalAlign.Center)) { Caret() })
    }
    Text(text, style = style, color = ink, inlineContent = caret, modifier = modifier)
}

/** The streaming caret: an accent dot with a halo, breathing. Drawn, so the breath never recomposes. */
@Composable
fun Caret(modifier: Modifier = Modifier) {
    if (Elumem.reducedMotion) {
        Box(modifier.size(18.dp).drawBehind { caretDots(1f) })
    } else {
        val tr = rememberInfiniteTransition(label = "caret")
        val a = tr.animateFloat(1f, 0.2f, infiniteRepeatable(tween(500), RepeatMode.Reverse), label = "a")
        Box(modifier.size(18.dp).drawBehind { caretDots(a.value) })
    }
}

private fun DrawScope.caretDots(a: Float) {
    drawCircle(Lumen.Accent.copy(alpha = .16f * a))
    drawCircle(Lumen.Accent, radius = 5.dp.toPx() * (0.85f + 0.15f * a))
}

@Composable
private fun PendingRow(p: PendingItem, actions: RowActions, modifier: Modifier) {
    val failed = p.error != null
    val reduced = Elumem.reducedMotion
    // One short shake when a message that was sending fails (visual only). A row that appears failed stays still.
    val shake = remember { Animatable(0f) }
    val wasSending = remember { booleanArrayOf(!failed) }
    LaunchedEffect(failed) {
        if (!failed) {
            wasSending[0] = true
        } else {
            if (wasSending[0] && !reduced) {
                shake.snapTo(0f)
                shake.animateTo(1f, tween(360, easing = LinearEasing))
            }
            wasSending[0] = false
        }
    }
    val m = modifier.graphicsLayer {
        val t = shake.value
        translationX = if (t <= 0f || t >= 1f) 0f else sin(t * 6f * PI.toFloat()) * 8.dp.toPx() * (1f - t)
    }
    val voice = VoiceNote.parse(p.preview)
    if (voice != null || p.kind == "voice") {
        val (ms, text) = voice ?: (0L to "")
        Column(m, horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            val fresh = remember(p.id) { System.currentTimeMillis() - p.createdAt < FRESH_MS }
            VoiceRow(ms, text, null, Modifier.fillMaxWidth(), pending = !failed, error = p.error, fresh = fresh)
            if (failed) PendingActions(p, actions)
        }
    } else {
        Column(m, horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            UserRow(p.preview, emptyList(), Modifier.fillMaxWidth().graphicsLayer { alpha = if (failed) 1f else 0.78f }, dim = true)
            if (failed) PendingActions(p, actions)
            else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(end = 8.dp)) {
                PulsingIcon(LumenIcons.Clock, 14.dp, Lumen.Muted, periodMs = 900, low = 0.35f)
                Text(stringResource(R.string.pending_sending), style = Elumem.type.meta, color = Lumen.Muted)
            }
        }
    }
}

/** A pending voice note younger than this was just recorded: its waveform grows in. */
private const val FRESH_MS = 3_000L

@Composable
private fun PendingActions(p: PendingItem, actions: RowActions) {
    Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(end = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LumenIcon(LumenIcons.Alert, 14.dp, Lumen.Danger)
            Text(p.error.orEmpty(), style = Elumem.type.meta, color = Lumen.Danger, textAlign = TextAlign.End)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            QuietButton(stringResource(R.string.pending_remove), { actions.remove(p.id) }, color = Lumen.Ink2)
            QuietButton(stringResource(R.string.pending_retry), { actions.retry(p.id) }, color = Lumen.Accent) {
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
