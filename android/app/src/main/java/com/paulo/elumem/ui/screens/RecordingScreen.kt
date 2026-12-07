package com.paulo.elumem.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateContentSize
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
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.DrawStyle
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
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
import com.paulo.elumem.ui.theme.Motion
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

/**
 * Gravando: the living mark follows the voice; the transcript fills in minute by minute. Haptics: pausing ticks
 * off, resuming ticks on, finishing confirms, and a discard rejects only once the person confirms it.
 */
@Composable
fun RecordingScreen(
    rec: RecState,
    actions: RecordingActions,
    modifier: Modifier = Modifier,
    issue: RecIssue? = null,
    transcript: VoiceProgress? = null,
) {
    val haptics = LocalHapticFeedback.current
    val reduced = Elumem.reducedMotion
    var confirm by rememberSaveable { mutableStateOf(false) }
    val paused = rec.status == RecStatus.Paused
    val finishing = rec.status == RecStatus.Finishing
    val clock = VoiceNote.clock(rec.elapsedMs)
    // the card keeps showing the last issue while it folds away (a plain holder, not state: writing state that
    // this composition already read would force a second pass)
    val heldIssue = remember { arrayOfNulls<RecIssue>(1) }
    if (issue != null) heldIssue[0] = issue
    val shownIssue = issue ?: heldIssue[0]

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
            // one TalkBack stop: the rolling per-digit Texts (old and new, mid-roll) never reach it
            Timer(clock, paused, Modifier.clearAndSetSemantics { contentDescription = cd })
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
        AnimatedVisibility(
            issue != null,
            enter = if (reduced) fadeIn(tween(150)) else expandVertically(Motion.gentle()) + fadeIn(tween(220, delayMillis = 60)),
            exit = if (reduced) fadeOut(tween(100)) else shrinkVertically(Motion.snappy()) + fadeOut(tween(120)),
        ) {
            shownIssue?.let { IssueCard(it, actions) }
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
                haptic = HapticFeedbackType.Confirm,
            )
            // pause and resume trade places with a small pop, so the change of state is seen, not just read
            AnimatedContent(
                paused,
                transitionSpec = {
                    if (reduced) fadeIn(tween(120)) togetherWith fadeOut(tween(90))
                    else (fadeIn(tween(160)) + scaleIn(Motion.lively(), initialScale = .8f)) togetherWith (fadeOut(tween(100)) + scaleOut(tween(100), targetScale = .8f))
                },
                contentAlignment = Alignment.TopCenter,
                label = "pauseResume",
            ) { p ->
                if (p) LabeledRound(
                    LumenIcons.Play, stringResource(R.string.rec_resume_btn), stringResource(R.string.cd_rec_resume),
                    accent = true, enabled = !finishing, haptic = HapticFeedbackType.ToggleOn, onClick = actions::resume,
                )
                else LabeledRound(
                    LumenIcons.Pause, stringResource(R.string.rec_pause_btn), stringResource(R.string.cd_rec_pause),
                    enabled = !finishing, haptic = HapticFeedbackType.ToggleOff, onClick = actions::pause,
                )
            }
        }
    }
    if (confirm) GlassDialog(
        title = stringResource(R.string.rec_discard_title),
        body = stringResource(R.string.rec_discard_body, clock),
        confirm = stringResource(R.string.rec_discard_confirm),
        danger = true,
        onConfirm = {
            confirm = false
            haptics.performHapticFeedback(HapticFeedbackType.Reject)
            actions.discard()
        },
        onDismiss = { confirm = false },
    )
}

@Composable
private fun StatusPill(status: RecStatus) {
    val reduced = Elumem.reducedMotion
    val (text, live) = when (status) {
        RecStatus.Paused -> stringResource(R.string.rec_status_paused) to false
        RecStatus.Finishing -> stringResource(R.string.rec_status_finishing) to true
        else -> stringResource(R.string.rec_status_recording) to true
    }
    Row(
        // TalkBack hears only the current word: the old and new Texts overlap while the word rolls over
        Modifier.height(36.dp).glassChip(CircleShape).padding(start = 12.dp, end = 14.dp).clearAndSetSemantics {
            contentDescription = text
            liveRegion = LiveRegionMode.Polite
        },
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (live) PulseDot(Lumen.Accent, 8.dp, halo = true, periodMs = 1600)
        else Box(Modifier.size(8.dp).background(Lumen.Muted, CircleShape))
        // the word rolls over (and the pill eases to its new width)
        AnimatedContent(
            text,
            transitionSpec = {
                if (reduced) fadeIn(tween(150)) togetherWith fadeOut(tween(100))
                else (fadeIn(tween(200)) + slideInVertically(tween(260, easing = Motion.EmphasizedDecelerate)) { it / 2 }) togetherWith
                    (fadeOut(tween(120)) + slideOutVertically(tween(180, easing = Motion.EmphasizedAccelerate)) { -it / 2 })
            },
            label = "status",
        ) { s ->
            Text(s, style = Elumem.type.caption.copy(fontWeight = Elumem.type.button.fontWeight), color = Lumen.Ink)
        }
    }
}

/**
 * 64 sp tabular timer; each changing digit rolls up (still with animations off). Blinks softly while paused:
 * the blink exists only then, and is read in the draw phase, so the running timer never recomposes for it.
 */
@Composable
private fun Timer(clock: String, paused: Boolean, modifier: Modifier) {
    val frozen = LocalMarkFrozenTime.current != null
    val reduced = Elumem.reducedMotion
    val blink = if (paused && !frozen && !reduced) {
        rememberInfiniteTransition(label = "blink").animateFloat(1f, 0.35f, infiniteRepeatable(tween(800), RepeatMode.Reverse), label = "b")
    } else null
    val rest = if (paused && reduced) 0.6f else 1f
    Row(modifier.graphicsLayer { alpha = blink?.value ?: rest }) {
        // slots keyed from the right, so at 10:00 and 1:00:00 the colons and seconds keep their identity and the
        // new leading digit simply appears (keyed from the left, every slot would roll at once)
        clock.forEachIndexed { i, c ->
            val slot = clock.length - i
            key(slot) {
                AnimatedContent(
                    c,
                    transitionSpec = {
                        if (reduced) EnterTransition.None togetherWith ExitTransition.None
                        else (slideInVertically(tween(280, easing = Motion.EmphasizedDecelerate)) { it / 2 } + fadeIn(tween(160))) togetherWith
                            (slideOutVertically(tween(200, easing = Motion.EmphasizedAccelerate)) { -it / 2 } + fadeOut(tween(120)))
                    },
                    label = "d$slot",
                ) { ch -> Text(ch.toString(), style = Elumem.type.timer, color = Lumen.Ink) }
            }
        }
    }
}

@Composable
private fun Hero(rec: RecState, paused: Boolean, fit: Float) {
    val frozen = LocalMarkFrozenTime.current
    val reduced = Elumem.reducedMotion
    val still = frozen != null || reduced
    val tr = rememberInfiniteTransition(label = "ribbons")
    // no clocks at all when still; when moving they are read in the draw phase only
    val spin = if (still) null else tr.animateFloat(0f, 360f, infiniteRepeatable(tween(14_000, easing = LinearEasing)), label = "a")
    val halo = if (still) null else tr.animateFloat(0f, 1f, infiniteRepeatable(tween(1600), RepeatMode.Reverse), label = "h")
    val level by animateFloatAsState(if (paused) 0f else rec.level, tween(120), label = "lvl")
    val paths = remember { Array(3) { Path() } } // rebuilt in place every frame, never reallocated
    Box(Modifier.requiredSize((360 * fit).dp), contentAlignment = Alignment.Center) {
        // halo + organic ribbons (B) that swell with the voice
        Box(
            // the gradient and the strokes are built once per size and lamp (the accent read here rebuilds them),
            // not every frame: the halo's breath is a scale around the centre
            Modifier.fillMaxSize().drawWithCache {
                val u = size.minDimension / 360f
                val accent = Lumen.Accent
                // centre left unspecified: the gradient centres on the draw area, as the circle does
                val glow = Brush.radialGradient(
                    0f to accent.copy(alpha = .30f), .42f to accent.copy(alpha = .10f), .68f to Color.Transparent,
                    radius = 180f * u,
                )
                val outer = Stroke(1.5f * u)
                val inner = Stroke(1f * u)
                onDrawBehind {
                    val angle = spin?.value ?: 40f
                    val h = halo?.value ?: 0.6f
                    val c = center
                    val hs = 0.9f + 0.18f * h + 0.12f * level
                    scale(hs, pivot = c) {
                        drawCircle(glow, 180f * u, c, alpha = if (paused) 0.5f else 0.55f + 0.45f * h)
                    }
                    // the innermost line is a sheen: white on paper, a soft light line on the dark ground
                    val sheen = if (Elumem.dark) Lumen.Ink.copy(alpha = .30f) else Lumen.Highlight.copy(alpha = .95f)
                    ribbon(paths[0], c, 138f * u * (1f + 0.06f * level), angle, 0.07f, accent.copy(alpha = .14f), Fill)
                    ribbon(paths[1], c, 131f * u * (1f + 0.08f * level), -angle * 1.4f, 0.06f, accent.copy(alpha = .45f), outer)
                    ribbon(paths[2], c, 122f * u * (1f + 0.05f * level), angle * 2f, 0.03f, sheen, inner)
                }
            },
        )
        Box(Modifier.sharedHero(SharedKeys.REC_HERO), contentAlignment = Alignment.Center) {
            ElumemMark(if (paused) MarkState.Idle else MarkState.Listening, (196 * fit).dp, micLevel = { if (paused) 0f else rec.level })
        }
        // frosted lens with the live level bars, resting on the stack's lower edge
        LevelLens(rec.levels, paused, Modifier.offset(y = (112 * fit).dp))
    }
}

/** A soft closed blob into [path]: a circle whose radius wobbles with three harmonics, rotated by [deg]. */
private fun DrawScope.ribbon(path: Path, c: Offset, r: Float, deg: Float, wobble: Float, color: Color, style: DrawStyle) {
    path.reset()
    val steps = 72
    for (i in 0..steps) {
        val a = (i / steps.toFloat()) * 2f * PI.toFloat()
        val k = 1f + wobble * (sin(2 * a) * 0.6f + cos(3 * a + 1f) * 0.4f)
        val x = c.x + r * k * cos(a)
        val y = c.y + r * k * sin(a)
        if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    }
    path.close()
    rotate(deg, c) { drawPath(path, color, style = style) }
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
            val h = animateFloatAsState(target, tween(90), label = "bar$i")
            // fixed box, animated height drawn in the draw phase: the bars never re-measure while they move
            Box(
                Modifier.width(3.dp).height(26.dp).drawBehind {
                    val bh = size.height * h.value
                    drawRoundRect(
                        Lumen.Ink, topLeft = Offset(0f, (size.height - bh) / 2f), size = Size(size.width, bh),
                        cornerRadius = CornerRadius(2.dp.toPx()),
                    )
                },
            )
        }
    }
}

@Composable
private fun LiveTranscript(p: VoiceProgress?, modifier: Modifier) {
    val text = p?.text.orEmpty()
    val reduced = Elumem.reducedMotion
    val shape = RoundedCornerShape(24.dp)
    Column(
        modifier.fillMaxWidth().glass(shape).clip(shape)
            // a new line of transcript grows the card smoothly instead of shoving the hero
            .then(if (reduced) Modifier else Modifier.animateContentSize(Motion.gentle()))
            // no live region: TalkBack reading each update aloud would speak into the open microphone
            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 20.dp),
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

/** A 56 dp round control with its word under it. [haptic] is the button's own tick (no second one here). */
@Composable
private fun LabeledRound(
    icon: ImageVector, text: String, label: String,
    accent: Boolean = false, enabled: Boolean = true, haptic: HapticFeedbackType = HapticFeedbackType.ContextClick, onClick: () -> Unit,
) {
    Column(Modifier.width(72.dp).padding(top = 4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        RoundButton(
            icon, label, onClick, style = if (accent) RoundStyle.AccentSoft else RoundStyle.Glass, size = 56.dp, enabled = enabled,
            haptic = haptic,
        )
        Text(text, style = Elumem.type.meta, color = Lumen.Muted, maxLines = 1)
    }
}
