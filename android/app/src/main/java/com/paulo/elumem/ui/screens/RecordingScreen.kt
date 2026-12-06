package com.paulo.elumem.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.paulo.elumem.R
import com.paulo.elumem.capture.RecIssue
import com.paulo.elumem.capture.RecState
import com.paulo.elumem.capture.RecStatus
import com.paulo.elumem.data.VoiceNote
import com.paulo.elumem.data.VoiceProgress
import com.paulo.elumem.ui.SharedKeys
import com.paulo.elumem.ui.brand.ElumemMark
import com.paulo.elumem.ui.brand.LocalMarkFrozenTime
import com.paulo.elumem.ui.brand.MarkState
import com.paulo.elumem.ui.components.GlassDialog
import com.paulo.elumem.ui.components.LumenIcon
import com.paulo.elumem.ui.components.LumenIcons
import com.paulo.elumem.ui.components.PrimaryButton
import com.paulo.elumem.ui.components.PulseDot
import com.paulo.elumem.ui.components.RoundButton
import com.paulo.elumem.ui.components.RoundStyle
import com.paulo.elumem.ui.components.glass
import com.paulo.elumem.ui.components.glassChip
import com.paulo.elumem.ui.sharedHero
import com.paulo.elumem.ui.theme.Elumem
import com.paulo.elumem.ui.theme.Lumen
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

interface RecordingActions {
    fun minimize() {}
    fun pause() {}
    fun resume() {}
    fun finish() {}
    fun discard() {}
    fun fixIssue(issue: RecIssue) {}
}

/** Gravando: the living mark follows the voice; the transcript fills in minute by minute. */
@Composable
fun RecordingScreen(
    rec: RecState,
    actions: RecordingActions,
    modifier: Modifier = Modifier,
    issue: RecIssue? = null,
    transcript: VoiceProgress? = null,
) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    val paused = rec.status == RecStatus.Paused
    val finishing = rec.status == RecStatus.Finishing
    val clock = VoiceNote.clock(rec.elapsedMs)

    Column(modifier.fillMaxSize().background(Lumen.Ground).statusBarsPadding().navigationBarsPadding()) {
        // top bar
        Row(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            RoundButton(LumenIcons.ChevronDown, stringResource(R.string.cd_rec_minimize), actions::minimize, style = RoundStyle.Glass)
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { StatusPill(rec.status) }
            Spacer(Modifier.size(48.dp))
        }
        // timer
        Column(Modifier.fillMaxWidth().padding(top = 20.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val cd = stringResource(R.string.cd_rec_timer, clock)
            Timer(clock, paused, Modifier.semantics { contentDescription = cd })
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LumenIcon(LumenIcons.Moon, 16.dp, Lumen.Muted)
                Text(stringResource(R.string.rec_screen_off), style = Elumem.type.caption, color = Lumen.Muted)
            }
        }
        // hero: the mark listening, inside the B halo and ribbons
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val fit = min(1f, maxHeight.value / 360f).coerceAtLeast(0.5f)
            Hero(rec, paused, fit)
        }
        // issue (interruption, mic busy…)
        AnimatedVisibility(issue != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            if (issue != null) IssueCard(issue, actions)
        }
        LiveTranscript(transcript, Modifier.padding(horizontal = 16.dp))
        // controls
        Row(
            Modifier.fillMaxWidth().heightIn(min = 112.dp).padding(start = 32.dp, end = 32.dp, top = 16.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top,
        ) {
            LabeledRound(LumenIcons.Trash, stringResource(R.string.rec_discard_btn), stringResource(R.string.cd_rec_discard), enabled = !finishing) { confirm = true }
            PrimaryButton(
                stringResource(R.string.rec_finish_btn), actions::finish, leading = LumenIcons.Check, big = true, busy = finishing,
            )
            if (paused) LabeledRound(LumenIcons.Play, stringResource(R.string.rec_resume_btn), stringResource(R.string.cd_rec_resume), accent = true, enabled = !finishing, onClick = actions::resume)
            else LabeledRound(LumenIcons.Pause, stringResource(R.string.rec_pause_btn), stringResource(R.string.cd_rec_pause), enabled = !finishing, onClick = actions::pause)
        }
    }
    if (confirm) GlassDialog(
        title = stringResource(R.string.rec_discard_title),
        body = stringResource(R.string.rec_discard_body, clock),
        confirm = stringResource(R.string.rec_discard_confirm),
        danger = true,
        onConfirm = { confirm = false; actions.discard() },
        onDismiss = { confirm = false },
    )
}

@Composable
private fun StatusPill(status: RecStatus) {
    Row(
        Modifier.height(36.dp).glassChip(CircleShape).padding(start = 12.dp, end = 14.dp).semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val (text, live) = when (status) {
            RecStatus.Paused -> stringResource(R.string.rec_status_paused) to false
            RecStatus.Finishing -> stringResource(R.string.rec_status_finishing) to true
            else -> stringResource(R.string.rec_status_recording) to true
        }
        if (live) PulseDot(Lumen.Accent, 8.dp, halo = true, periodMs = 1600)
        else Box(Modifier.size(8.dp).background(Lumen.Muted, CircleShape))
        Text(text, style = Elumem.type.caption.copy(fontWeight = Elumem.type.button.fontWeight), color = Lumen.Ink)
    }
}

/** 64 sp tabular timer; each changing digit rolls up. Blinks softly while paused. */
@Composable
private fun Timer(clock: String, paused: Boolean, modifier: Modifier) {
    val frozen = LocalMarkFrozenTime.current != null
    val tr = rememberInfiniteTransition(label = "blink")
    val blink by tr.animateFloat(1f, 0.35f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "b")
    val a = if (paused && !frozen) blink else 1f
    Row(modifier) {
        clock.forEachIndexed { i, c ->
            AnimatedContent(
                c,
                transitionSpec = { (slideInVertically { it / 2 } + fadeIn(tween(160))) togetherWith (slideOutVertically { -it / 2 } + fadeOut(tween(120))) },
                label = "d$i",
            ) { ch -> Text(ch.toString(), style = Elumem.type.timer, color = Lumen.Ink.copy(alpha = a)) }
        }
    }
}

@Composable
private fun Hero(rec: RecState, paused: Boolean, fit: Float) {
    val frozen = LocalMarkFrozenTime.current
    val reduced = Elumem.reducedMotion
    val tr = rememberInfiniteTransition(label = "ribbons")
    val spin by tr.animateFloat(0f, 360f, infiniteRepeatable(tween(14_000, easing = LinearEasing)), label = "a")
    val halo by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(1600), RepeatMode.Reverse), label = "h")
    val still = frozen != null || reduced
    val angle = if (still) 40f else spin
    val h = if (still) 0.6f else halo
    val level by animateFloatAsState(if (paused) 0f else rec.level, tween(120), label = "lvl")
    Box(Modifier.requiredSize((360 * fit).dp), contentAlignment = Alignment.Center) {
        // halo + organic ribbons (B) that swell with the voice
        Box(
            Modifier.fillMaxSize().drawBehind {
                val c = center
                val u = size.minDimension / 360f
                val hs = 0.9f + 0.18f * h + 0.12f * level
                drawCircle(
                    Brush.radialGradient(
                        0f to Lumen.Accent.copy(alpha = .30f), .42f to Lumen.Accent.copy(alpha = .10f), .68f to Color.Transparent,
                        center = c, radius = 180f * u * hs,
                    ),
                    180f * u * hs, c, alpha = if (paused) 0.5f else 0.55f + 0.45f * h,
                )
                ribbon(c, 138f * u * (1f + 0.06f * level), angle, 0.07f, Lumen.Accent.copy(alpha = .14f), fill = true)
                ribbon(c, 131f * u * (1f + 0.08f * level), -angle * 1.4f, 0.06f, Color(0xFFA7AEFA), stroke = 1.5f * u)
                ribbon(c, 122f * u * (1f + 0.05f * level), angle * 2f, 0.03f, Color.White.copy(alpha = .95f), stroke = 1f * u)
            },
        )
        Box(Modifier.sharedHero(SharedKeys.REC_HERO), contentAlignment = Alignment.Center) {
            ElumemMark(if (paused) MarkState.Idle else MarkState.Listening, (196 * fit).dp, micLevel = { if (paused) 0f else rec.level })
        }
        // frosted lens with the live level bars, resting on the stack's lower edge
        LevelLens(rec.levels, paused, Modifier.offset(y = (112 * fit).dp))
    }
}

/** A soft closed blob: a circle whose radius wobbles with three harmonics, rotated by [deg]. */
private fun DrawScope.ribbon(c: Offset, r: Float, deg: Float, wobble: Float, color: Color, fill: Boolean = false, stroke: Float = 0f) {
    val path = Path()
    val steps = 72
    for (i in 0..steps) {
        val a = (i / steps.toFloat()) * 2f * PI.toFloat()
        val k = 1f + wobble * (sin(2 * a) * 0.6f + cos(3 * a + 1f) * 0.4f)
        val x = c.x + r * k * cos(a)
        val y = c.y + r * k * sin(a)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    rotate(deg, c) { if (fill) drawPath(path, color) else drawPath(path, color, style = Stroke(stroke)) }
}

@Composable
private fun LevelLens(levels: List<Float>, paused: Boolean, modifier: Modifier) {
    val bars = 11
    val recent = levels.takeLast(bars).let { List(bars - it.size) { 0f } + it }
    Row(
        modifier.width(120.dp).height(44.dp).glassChip(CircleShape),
        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        recent.forEachIndexed { i, l ->
            val shape = 0.55f + 0.45f * sin(i * 1.7f).let { it * it }
            val target = if (paused) 0.18f else (0.18f + 0.82f * l * shape).coerceIn(0.18f, 1f)
            val h by animateFloatAsState(target, tween(90), label = "bar$i")
            Box(Modifier.width(3.dp).height((26 * h).dp).background(Lumen.Ink, RoundedCornerShape(2.dp)))
        }
    }
}

@Composable
private fun LiveTranscript(p: VoiceProgress?, modifier: Modifier) {
    val text = p?.text.orEmpty()
    Column(
        modifier.fillMaxWidth().glass(RoundedCornerShape(24.dp)).padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 20.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.rec_live), style = Elumem.type.meta.copy(fontWeight = Elumem.type.button.fontWeight), color = Lumen.Accent)
        if (text.isBlank()) {
            Text(stringResource(R.string.rec_live_empty), style = Elumem.type.body, color = Lumen.Muted)
        } else {
            // the tail of what was said: the newest words a little dimmer, like they are still settling
            val tail = text.takeLast(220).let { if (text.length > 220) "…" + it.substringAfter(' ') else it }
            val cut = (tail.length * 0.72f).toInt().let { i -> tail.lastIndexOf(' ', i).takeIf { it > 0 } ?: i }
            Text(
                buildAnnotatedString {
                    append(tail.substring(0, cut))
                    withStyle(SpanStyle(color = Lumen.Muted)) { append(tail.substring(cut)) }
                },
                style = Elumem.type.body, color = Lumen.Ink, maxLines = 4, overflow = TextOverflow.Ellipsis,
            )
        }
        if (p?.error != null) Text(p.error, style = Elumem.type.meta, color = Lumen.Danger)
    }
}

@Composable
private fun IssueCard(issue: RecIssue, actions: RecordingActions) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp).glassChip(RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp).semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Assertive },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        LumenIcon(LumenIcons.Alert, 18.dp, Lumen.Danger)
        Text(issue.message, style = Elumem.type.caption, color = Lumen.Ink2, modifier = Modifier.weight(1f))
        if (issue.kind == RecIssue.Kind.Permission) {
            com.paulo.elumem.ui.components.QuietButton(stringResource(R.string.open_settings), { actions.fixIssue(issue) }, color = Lumen.Accent)
        }
    }
}

@Composable
private fun LabeledRound(
    icon: androidx.compose.ui.graphics.vector.ImageVector, text: String, label: String,
    accent: Boolean = false, enabled: Boolean = true, onClick: () -> Unit,
) {
    Column(Modifier.width(72.dp).padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RoundButton(
            icon, label, onClick, style = if (accent) RoundStyle.AccentSoft else RoundStyle.Glass, size = 56.dp, enabled = enabled,
            haptic = HapticFeedbackType.ContextClick,
        )
        Text(text, style = Elumem.type.meta, color = Lumen.Muted, maxLines = 1)
    }
}
