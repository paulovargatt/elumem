package com.paulo.elumem.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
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
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.paulo.elumem.R
import com.paulo.elumem.chat.ChatItem
import com.paulo.elumem.data.Account
import com.paulo.elumem.data.Intro
import com.paulo.elumem.data.Offer
import com.paulo.elumem.data.OfferOption
import com.paulo.elumem.offers.Offers
import com.paulo.elumem.ui.IntroAnchors
import com.paulo.elumem.ui.brand.LocalMarkFrozenTime
import com.paulo.elumem.ui.brand.MarkState
import com.paulo.elumem.ui.components.Beckon
import com.paulo.elumem.ui.components.BrandStage
import com.paulo.elumem.ui.components.EntrarStage
import com.paulo.elumem.ui.components.LumenIcon
import com.paulo.elumem.ui.components.LumenIcons
import com.paulo.elumem.ui.components.PrimaryButton
import com.paulo.elumem.ui.components.QuietButton
import com.paulo.elumem.ui.components.RevealText
import com.paulo.elumem.ui.components.Satellite
import com.paulo.elumem.ui.components.accentOrb
import com.paulo.elumem.ui.components.card
import com.paulo.elumem.ui.components.glass
import com.paulo.elumem.ui.components.glassChip
import com.paulo.elumem.ui.components.pressScale
import com.paulo.elumem.ui.theme.Elumem
import com.paulo.elumem.ui.theme.Lumen
import com.paulo.elumem.ui.theme.Motion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** The story's scenes, in order; [Night] only when the server reflects at night. */
private enum class Scene { Hello, Pending, Night, Invite }

/** Where the mark rests in each scene (its scale and its rise, dp), and the state it settles on. */
private fun Scene.markScale() = when (this) {
    Scene.Pending -> .72f
    Scene.Invite -> 1.06f
    else -> 1f
}

private fun Scene.markY() = when (this) {
    Scene.Pending -> -70f
    Scene.Invite -> -10f
    else -> 0f
}

private fun Scene.rest() = if (this == Scene.Invite) MarkState.Listening else MarkState.Idle

/**
 * The welcome story, told once to an account that never wrote, over the chat already composed under it. The stage
 * of Entrar stays on screen and its mark narrates four short scenes (three when the server does not reflect at
 * night) with real miniatures of the product; the last one asks what the first message asks. Leaving it ([onDone],
 * at once, with how it was left) the mark flies into the chat's top bar and the dock becomes the composer
 * ([anchors]); [onGone] when that is over and the story can leave the composition.
 *
 * Nothing here asks for a permission, and nothing staged vibrates. With animations off, or the marks frozen
 * (tests), each scene is drawn at its final frame and the story leaves with a plain fade. [now] dates the staged
 * offer's times (tests); [initialStep] is where the story opens (tests).
 */
@Composable
fun IntroOverlay(
    account: Account,
    night: Boolean,
    anchors: IntroAnchors,
    onDone: (Intro) -> Unit,
    modifier: Modifier = Modifier,
    onGone: () -> Unit = {},
    now: Long = System.currentTimeMillis(),
    initialStep: Int = 0,
) {
    val scenes = remember(night) { if (night) Scene.entries.toList() else Scene.entries.filter { it != Scene.Night } }
    var step by rememberSaveable { mutableIntStateOf(initialStep) }
    val at = step.coerceIn(0, scenes.lastIndex)
    val scene = scenes[at]
    val last = at == scenes.lastIndex
    val reduced = Elumem.reducedMotion
    val still = reduced || LocalMarkFrozenTime.current != null
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var dir by remember { mutableIntStateOf(1) }
    var replay by remember { mutableIntStateOf(0) }

    // the mark: where it rests in the scene, and what it is doing
    val markScale = remember { Animatable(scene.markScale()) }
    val markY = remember { Animatable(scene.markY()) }
    var mark by remember { mutableStateOf(if (still) scene.rest() else MarkState.Idle) }
    val dim = remember { Animatable(1f) }
    val cue = remember { SceneCue(dim) { mark = it } }

    // arriving from Entrar, once: its satellites fade as the first scene starts, and its card settles as the dock
    var arrived by rememberSaveable { mutableStateOf(false) }
    val sat = remember { Animatable(if (still || arrived || at > 0) 0f else 1f) }
    val dockIn = remember { Animatable(if (still || arrived) 1f else 0f) }
    LaunchedEffect(Unit) {
        launch { if (sat.value > 0f) sat.animateTo(0f, tween(240)) }
        if (dockIn.value < 1f) dockIn.animateTo(1f, tween(500, easing = Motion.EmphasizedDecelerate))
        arrived = true
    }
    val satellites by remember { derivedStateOf { sat.value > 0f } }
    // and its stage starts where Entrar's is (the crossfade shows one stage), then glides to where this layout
    // wants it: [from] is that start, measured as the stage is first placed; none without an Entrar just seen
    val glide = remember { Animatable(if (still || arrived || at > 0) 1f else 0f) }
    var from by remember { mutableStateOf<Arrival?>(null) }
    LaunchedEffect(from) {
        if (from == null || glide.value >= 1f) return@LaunchedEffect
        // Entrar fades out first (240 ms, fast at the start): the stage moves once it is mostly gone
        delay(GLIDE_AFTER_MS)
        glide.animateTo(1f, tween(620, easing = Motion.Emphasized))
    }

    // each step: the mark settles where its scene wants it (the scene itself plays in its props)
    LaunchedEffect(at, still) {
        if (still) {
            markScale.snapTo(scene.markScale())
            markY.snapTo(scene.markY())
            dim.snapTo(1f)
            mark = scene.rest()
            return@LaunchedEffect
        }
        launch { markScale.animateTo(scene.markScale(), Motion.gentle()) }
        launch { markY.animateTo(scene.markY(), Motion.gentle()) }
    }

    // the finger: a horizontal drag anywhere moves the props (never the mark), and past a threshold turns the page
    var drag by remember { mutableFloatStateOf(0f) }
    var settle by remember { mutableStateOf<Job?>(null) }
    fun settleDrag() {
        settle?.cancel()
        settle = scope.launch { animate(drag, 0f, animationSpec = Motion.gentle()) { v, _ -> drag = v } }
    }

    // leaving: the hand-off to the chat underneath
    var leaving by remember { mutableStateOf(false) }
    val geo = remember { Geo() }
    val fade = remember { Animatable(1f) }
    val ground = remember { Animatable(1f) }
    val ringsOut = remember { Animatable(0f) }
    val land = remember { Animatable(0f) }
    val markOut = remember { Animatable(1f) }
    val dockOut = remember { Animatable(1f) }
    val morphIn = remember { Animatable(0f) }
    val morphOut = remember { Animatable(1f) }
    val all = remember { Animatable(1f) }
    var flight by remember { mutableStateOf<Flight?>(null) }
    var morph by remember { mutableStateOf<Pair<Rect, Rect>?>(null) }

    fun go(to: Int) {
        if (leaving || to !in scenes.indices || to == at) return
        dir = if (to > at) 1 else -1
        step = to
        settleDrag()
    }

    fun leave(kind: Intro) {
        if (leaving) return
        leaving = true
        onDone(kind)
        scope.launch {
            if (still) {
                all.animateTo(0f, tween(220))
                onGone()
                return@launch
            }
            // the stage where it is going: still arriving, it goes on to its place as the mark flies
            val a = from
            val g = glide.value
            val stage = geo.stage?.let { if (a == null) it else it.translate(-a.dx * (1f - g), -a.dy * (1f - g)) }
            val target = anchors.mark
            flight = if (stage != null && target != null && stage.width > 0f) {
                val fit = stage.width / (if (a == null) 1f else lerp(a.scale, 1f, g)) / with(density) { 412.dp.toPx() }
                val s1 = (target.width * 32f / 36f) / (with(density) { 150.dp.toPx() } * fit)
                val toX = (target.center.x - stage.center.x) / fit
                val toY = (target.center.y - stage.center.y) / fit + with(density) { 4.dp.toPx() } * s1
                Flight(markScale.value, markY.value, s1, with(density) { toX.toDp().value }, with(density) { toY.toDp().value })
            } else {
                null
            }
            val dock = geo.dock
            val composer = anchors.composer
            morph = if (dock != null && composer != null) dock to composer else null
            coroutineScope {
                launch { fade.animateTo(0f, tween(180, easing = Motion.EmphasizedAccelerate)) }
                launch { ringsOut.animateTo(1f, tween(380, easing = Motion.EmphasizedAccelerate)) }
                launch { ground.animateTo(0f, tween(420, easing = Motion.Emphasized)) }
                if (flight != null || morph != null) launch {
                    withTimeoutOrNull(LAND_MS) { land.animateTo(1f, spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow)) }
                }
                if (flight != null) launch { delay(400); markOut.animateTo(0f, tween(120)) }
                else launch { markOut.animateTo(0f, tween(220)) }
                if (morph != null) {
                    launch { morphIn.animateTo(1f, tween(120)) }
                    launch { delay(360); morphOut.animateTo(0f, tween(160)) }
                } else {
                    launch { dockOut.animateTo(0f, tween(220)) }
                }
            }
            onGone()
        }
    }

    BackHandler(at > 0 && !leaving) { go(at - 1) }

    val threshold = with(density) { 56.dp.toPx() }
    val fling = with(density) { 800.dp.toPx() }
    val fadeSpan = with(density) { 300.dp.toPx() }
    val dragState = rememberDraggableState { d -> drag += d }
    val replayLabel = stringResource(R.string.intro_cd_replay)
    Box(
        modifier
            .fillMaxSize()
            .onGloballyPositioned { geo.origin = it.boundsInRoot().topLeft }
            .graphicsLayer { alpha = all.value }
            .drawBehind { drawRect(Lumen.Ground, alpha = ground.value) }
            .draggable(
                dragState, Orientation.Horizontal, enabled = !leaving,
                onDragStarted = { settle?.cancel() },
                onDragStopped = { v ->
                    val far = abs(drag) > threshold || abs(v) > fling
                    val forward = if (abs(drag) > threshold) drag < 0f else v < 0f
                    if (far && forward && !last) go(at + 1)
                    else if (far && !forward && at > 0) go(at - 1)
                    else settleDrag()
                },
            ),
    ) {
        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            Row(
                Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 20.dp).graphicsLayer { alpha = fade.value },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RingProgress(at, scenes.size, still)
                Spacer(Modifier.weight(1f))
                AnimatedVisibility(!last, enter = fadeIn(tween(160)), exit = fadeOut(tween(160))) {
                    QuietButton(stringResource(R.string.intro_skip), { leave(Intro.Land) }, color = Lumen.Ink2)
                }
            }

            BoxWithConstraints(
                Modifier.weight(1f).fillMaxWidth().onGloballyPositioned { c ->
                    // first placed, arriving: where Entrar's stage is, from this stage's own centre and size
                    if (from != null || glide.value >= 1f) return@onGloballyPositioned
                    val e = EntrarStage.take()
                    if (e == null) {
                        scope.launch { glide.snapTo(1f) }
                        return@onGloballyPositioned
                    }
                    val own = c.localToRoot(Offset(c.size.width / 2f, c.size.height / 2f))
                    val width = with(density) { 412.dp.toPx() * stageFit(c.size.height.toDp().value) }
                    from = Arrival(e.center.x - own.x, e.center.y - own.y, e.width / width)
                },
                contentAlignment = Alignment.Center,
            ) {
                val fit = stageFit(maxHeight.value)
                val s by animateFloatAsState(fit, spring(stiffness = Spring.StiffnessMediumLow), label = "stage")
                // the props keep inside what the phone shows of the stage (it may be narrower than the stage)
                val half = min(206f, maxWidth.value / 2f / fit) - 10f
                Box(
                    Modifier.requiredSize(412.dp, 328.dp).graphicsLayer {
                        val a = from
                        val g = glide.value
                        val k = if (a == null) 1f else lerp(a.scale, 1f, g)
                        scaleX = s * k
                        scaleY = s * k
                        if (a != null) {
                            translationX = a.dx * (1f - g)
                            translationY = a.dy * (1f - g)
                        }
                    },
                ) {
                    val f = flight
                    BrandStage(
                        mark,
                        markScale = { f?.let { lerp(it.s0, it.s1, land.value) } ?: markScale.value },
                        markY = { (f?.let { lerp(it.y0, it.y1, land.value) } ?: markY.value).dp },
                        dim = { dim.value * (1f - ringsOut.value) },
                        satellites = satellites,
                        modifier = Modifier.onGloballyPositioned { geo.stage = it.boundsInRoot() },
                        markX = { (f?.let { lerp(0f, it.x1, land.value) } ?: 0f).dp },
                        markAlpha = { markOut.value },
                        rings = { 1f + .15f * ringsOut.value },
                        satelliteAlpha = { sat.value * fade.value },
                        // a tap replays the scene: no button where there is none to replay (still, the last step)
                        onMark = if (still || leaving || scene == Scene.Invite) null else ({
                            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                            replay++
                        }),
                        onMarkLabel = replayLabel,
                    ) {
                        // decorative: no semantics, and nothing in them takes a touch
                        Box(
                            Modifier.matchParentSize().clearAndSetSemantics {}.graphicsLayer {
                                translationX = drag * .35f
                                alpha = (1f - abs(drag) / fadeSpan).coerceIn(0f, 1f) * fade.value
                            },
                            contentAlignment = Alignment.Center,
                        ) {
                            AnimatedContent(
                                at,
                                transitionSpec = {
                                    val out = if (still) fadeOut(tween(160))
                                    else fadeOut(tween(180, easing = Motion.EmphasizedAccelerate)) +
                                        slideOutHorizontally(tween(180, easing = Motion.EmphasizedAccelerate)) { -dir * with(density) { 24.dp.roundToPx() } }
                                    val into = if (still) fadeIn(tween(220)) else EnterTransition.None
                                    (into togetherWith out) using SizeTransform(clip = false)
                                },
                                modifier = Modifier.matchParentSize(),
                                contentAlignment = Alignment.Center,
                                label = "props",
                            ) { i ->
                                val active = i == at && !leaving
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    when (scenes[i]) {
                                        Scene.Hello -> HelloProps(active, replay, still, cue, half)
                                        Scene.Pending -> PendingProps(active, replay, still, cue, now, half)
                                        Scene.Night -> NightProps(active, replay, still, cue)
                                        Scene.Invite -> InviteProps(active, still, cue)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            TextBlock(at, scenes[at], account, dir, still, Modifier.graphicsLayer { alpha = fade.value })

            Box(
                Modifier
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 20.dp)
                    .fillMaxWidth()
                    .onGloballyPositioned { geo.dock = it.boundsInRoot() }
                    .graphicsLayer {
                        val a = dockIn.value
                        translationY = (1f - a) * 28.dp.toPx()
                        alpha = a * (if (morph != null) 1f - morphIn.value else dockOut.value)
                        // alpha per draw call, as on Entrar: the glass shadows fade with the dock, never clipped
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    }
                    .glass(RoundedCornerShape(32.dp))
                    .padding(16.dp),
            ) {
                AnimatedContent(
                    last,
                    transitionSpec = {
                        (fadeIn(tween(220)) togetherWith fadeOut(tween(220))) using
                            SizeTransform(clip = false) { _, _ -> if (still) tween(0) else Motion.gentle() }
                    },
                    label = "dock",
                ) { invite ->
                    if (!invite) {
                        PrimaryButton(
                            stringResource(R.string.intro_next), { go(at + 1) }, Modifier.fillMaxWidth(),
                            trailing = LumenIcons.ArrowRight, haptic = HapticFeedbackType.ContextClick,
                        )
                    } else {
                        Invitation(beckon = !still && !leaving, onType = { leave(Intro.Type) }, onTalk = { leave(Intro.Record) }, onLater = { leave(Intro.Land) })
                    }
                }
            }
        }

        // the dock becoming the composer: its glass from where it was to where the composer is, the hint in place
        val m = morph
        if (m != null) {
            val hint = stringResource(R.string.chat_hint)
            Box(
                Modifier
                    .layout { measurable, _ ->
                        val r = lerpRect(m.first, m.second, land.value)
                        val p = measurable.measure(Constraints.fixed(r.width.toInt().coerceAtLeast(0), r.height.toInt().coerceAtLeast(0)))
                        layout(0, 0) { p.place((r.left - geo.origin.x).toInt(), (r.top - geo.origin.y).toInt()) }
                    }
                    .graphicsLayer {
                        alpha = morphIn.value * morphOut.value
                        compositingStrategy = CompositingStrategy.ModulateAlpha
                    }
                    .glass(RoundedCornerShape(32.dp)),
            ) {
                // where the composer's own hint is: past its padding (8), the attach button (48) and the gap (8)
                Box(Modifier.padding(start = 68.dp, top = 8.dp).height(56.dp), contentAlignment = Alignment.CenterStart) {
                    Text(hint, style = Elumem.type.body, color = Lumen.Muted, maxLines = 1)
                }
            }
        }
    }
}

/** How long the mark's landing may take before the story leaves anyway. */
private const val LAND_MS = 700L

/** Arriving from Entrar, the stage waits this long (Entrar mostly faded) before it glides to its own place. */
private const val GLIDE_AFTER_MS = 180L

/** The stage's scale in a box [height] dp tall: whole when it fits, down to .42 (large fonts, small screens). */
private fun stageFit(height: Float) = min(1f, height / 328f).coerceAtLeast(.42f)

/** Where the stage starts, arriving from Entrar: its offset from its own place (root pixels) and its scale there. */
private class Arrival(val dx: Float, val dy: Float, val scale: Float)

/** Where things were measured (root pixels), for the hand-off. Plain fields: read once, as it starts. */
private class Geo {
    var origin = Offset.Zero
    var stage: Rect? = null
    var dock: Rect? = null
}

/** The mark's flight to the top bar, in the stage's own units: scale and rise (dp) from and to, and the slide (dp). */
private class Flight(val s0: Float, val y0: Float, val s1: Float, val x1: Float, val y1: Float)

/** What a scene may change outside its props: the halo's dimming and the mark's state. */
private class SceneCue(val dim: Animatable<Float, *>, val mark: (MarkState) -> Unit)

private fun lerpRect(a: Rect, b: Rect, t: Float) = Rect(lerp(a.topLeft, b.topLeft, t), lerp(a.bottomRight, b.bottomRight, t))

/** A scene's script: waits until [ms] into it (the steps are absolute times, as the script reads). */
private class Script {
    private var t = 0L
    suspend fun at(ms: Long) {
        if (ms > t) delay(ms - t)
        t = ms
    }
}

/** Brings the halo back to full when a scene that does not dim it starts. */
private fun CoroutineScope.undim(cue: SceneCue) {
    if (cue.dim.value != 1f) launch { cue.dim.animateTo(1f, tween(300)) }
}

// ---------------------------------------------------------------- the scenes

/**
 * "Olá": three memories orbit the mark and spiral into its core (it stores them), then one comes back out as the
 * answer to a question.
 */
@Composable
private fun HelloProps(active: Boolean, replay: Int, still: Boolean, cue: SceneCue, half: Float) {
    val chips = remember { List(3) { Animatable(if (still) 1f else 0f) } }
    val spiral = remember { List(3) { Animatable(if (still) 1f else 0f) } }
    val card = remember { Animatable(if (still) 1f else 0f) }
    val cardAlpha = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(active, replay) {
        if (!active || still) return@LaunchedEffect
        (chips + spiral + listOf(card, cardAlpha)).forEach { it.snapTo(0f) }
        val s = Script()
        cue.mark(MarkState.Responding)
        // the halo blooms once, as it speaks the greeting
        launch {
            cue.dim.animateTo(1.25f, tween(300, easing = Motion.Emphasized))
            cue.dim.animateTo(1f, tween(600, easing = Motion.EmphasizedDecelerate))
        }
        s.at(300)
        chips.forEachIndexed { i, a -> launch { delay(i * 120L); a.animateTo(1f, Motion.gentle()) } }
        s.at(1400)
        cue.mark(MarkState.Idle)
        s.at(1600)
        spiral.forEachIndexed { i, a -> launch { delay(i * 220L); a.animateTo(1f, tween(900, easing = Motion.EmphasizedAccelerate)) } }
        s.at(1800)
        cue.mark(MarkState.Thinking)
        s.at(3800)
        cue.mark(MarkState.Responding)
        launch { cardAlpha.animateTo(1f, tween(200)) }
        launch { card.animateTo(1f, Motion.lively()) }
        s.at(5000)
        cue.mark(MarkState.Idle)
    }
    val labels = listOf(R.string.intro_1_chip_a, R.string.intro_1_chip_b, R.string.intro_1_chip_c)
    val icons = listOf(LumenIcons.Bulb, LumenIcons.Message, LumenIcons.Calendar)
    val angles = floatArrayOf(200f, 320f, 80f)
    for (i in 0..2) {
        MemoryChip(
            stringResource(labels[i]), icons[i],
            Modifier.graphicsLayer {
                val v = spiral[i].value
                val a = (angles[i] + 40f * v) / 180f * PI.toFloat()
                val r = 156.dp.toPx() * (1f - v)
                val room = (half.dp.toPx() - size.width / 2f).coerceAtLeast(0f)
                translationX = (r * cos(a)).coerceIn(-room, room)
                translationY = r * sin(a)
                val shown = chips[i].value
                val sc = (.9f + .1f * shown) * (1f - .8f * v)
                scaleX = sc
                scaleY = sc
                alpha = shown.coerceIn(0f, 1f) * (1f - v)
            },
        )
    }
    MiniCard(
        Modifier.width(260.dp).graphicsLayer {
            val v = card.value
            translationY = 128.dp.toPx() * v
            val sc = .2f + .8f * v
            scaleX = sc
            scaleY = sc
            alpha = cardAlpha.value
        },
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(28.dp).background(Lumen.AccentSoft, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                LumenIcon(LumenIcons.Bulb, 16.dp, Lumen.Accent)
            }
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.intro_1_found_kicker), style = Elumem.type.meta, color = Lumen.Accent, maxLines = 1)
                Text(stringResource(R.string.intro_1_found), style = Elumem.type.caption, color = Lumen.Ink)
            }
        }
    }
}

/**
 * "Pendências e sugestões": the person says what they need, the mark thinks, and the real offer card rises with a
 * time for it; a staged tap on the first time turns it into the reminder made.
 */
@Composable
private fun BoxScope.PendingProps(active: Boolean, replay: Int, still: Boolean, cue: SceneCue, now: Long, half: Float) {
    val bubble = remember { Animatable(if (still) 1f else 0f) }
    val card = remember { Animatable(if (still) 1f else 0f) }
    val cardAlpha = remember { Animatable(if (still) 1f else 0f) }
    val tap = remember { Animatable(0f) }
    val dip = remember { Animatable(1f) }
    var done by remember { mutableStateOf(still) }
    LaunchedEffect(active, replay) {
        if (!active || still) return@LaunchedEffect
        listOf(bubble, card, cardAlpha, tap).forEach { it.snapTo(0f) }
        dip.snapTo(1f)
        done = false
        val s = Script()
        cue.mark(MarkState.Idle)
        undim(cue)
        s.at(200)
        launch { bubble.animateTo(1f, Motion.gentle()) }
        s.at(800)
        cue.mark(MarkState.Thinking)
        s.at(1600)
        cue.mark(MarkState.Responding)
        launch { cardAlpha.animateTo(1f, tween(220)) }
        launch { card.animateTo(1f, Motion.gentle()) }
        s.at(2800)
        // the staged tap: no haptic, nothing is scheduled
        launch { tap.animateTo(1f, tween(380, easing = Motion.EmphasizedDecelerate)) }
        launch { dip.animateTo(.985f, tween(120)); dip.animateTo(1f, Motion.lively()) }
        s.at(3300)
        done = true
        s.at(4000)
        cue.mark(MarkState.Idle)
    }
    val ctx = LocalContext.current
    val what = stringResource(R.string.intro_2_offer)
    val offer = remember(now, what) {
        Offer(id = -1, kind = "remind", text = what, options = introTimes(now).mapIndexed { i, t -> OfferOption(n = i, at = t) })
    }
    val first = remember(offer, now) { Offers.label(ctx, offer, offer.options.first(), now) }

    UserBubbleMini(
        stringResource(R.string.intro_2_said),
        Modifier.align(Alignment.CenterEnd).padding(end = 28.dp).graphicsLayer {
            val v = bubble.value
            // its right edge 178 dp from the centre, or 16 dp inside what a narrower phone shows ([half] keeps 10)
            translationX = -(178f - (half - 6f)).coerceAtLeast(0f).dp.toPx()
            translationY = 6.dp.toPx() + (1f - v) * 16.dp.toPx()
            alpha = v.coerceIn(0f, 1f)
        },
    )
    // the card only once it shows: unseen, small and over the mark, it would take the tap that replays the scene
    val cardOn by remember { derivedStateOf { cardAlpha.value > 0f } }
    if (cardOn) Box(
        Modifier.width(360.dp).graphicsLayer {
            val v = card.value
            translationY = lerp((-70).dp.toPx(), 104.dp.toPx(), v)
            val sc = (.4f + .6f * v) * dip.value
            scaleX = sc
            scaleY = sc
            alpha = cardAlpha.value
        },
        contentAlignment = Alignment.Center,
    ) {
        AnimatedContent(
            done,
            transitionSpec = {
                (fadeIn(tween(160)) + scaleIn(Motion.snappy(), initialScale = .9f)) togetherWith
                    (fadeOut(tween(120)) + scaleOut(Motion.snappy(), targetScale = .9f)) using SizeTransform(clip = false)
            },
            contentAlignment = Alignment.Center,
            label = "offer",
        ) { made ->
            if (!made) {
                Box(
                    Modifier.graphicsLayer { scaleX = .86f; scaleY = .86f }
                        .drawWithContent {
                            drawContent()
                            // the staged tap on the first time: a circle growing where the finger would be
                            val v = tap.value
                            if (v > 0f && v < 1f) {
                                drawCircle(
                                    // the pill under the finger is Accent: the touch reads on it in its ink
                                    Lumen.OnAccent.copy(alpha = .28f), 20.dp.toPx() * v,
                                    Offset(96.dp.toPx(), size.height - 50.dp.toPx()),
                                )
                            }
                        },
                ) {
                    OfferCards(listOf(offer), object : OfferActions {}, now = now)
                    // the real card's buttons stay out of reach: a staged card is only looked at
                    Box(Modifier.matchParentSize().pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } })
                }
            } else {
                Row(
                    Modifier.glassChip(CircleShape).padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LumenIcon(LumenIcons.Check, 18.dp, Lumen.Positive)
                    Text(
                        stringResource(R.string.intro_2_done, first.replaceFirstChar { it.lowercase() }),
                        style = Elumem.type.label, color = Lumen.Ink, maxLines = 1,
                    )
                }
            }
        }
    }
}

/**
 * "A noite": the moon crosses the orbit while the halo dims and the mark re-reads its layers (the day); at dawn a
 * bell takes its place and the morning's message rises.
 */
@Composable
private fun NightProps(active: Boolean, replay: Int, still: Boolean, cue: SceneCue) {
    val moon = remember { Animatable(if (still) 1f else 0f) }
    val moonOut = remember { Animatable(if (still) 1f else 0f) }
    val bell = remember { Animatable(if (still) 1f else 0f) }
    val card = remember { Animatable(if (still) 1f else 0f) }
    val cardAlpha = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(active, replay) {
        if (!active || still) return@LaunchedEffect
        listOf(moon, moonOut, bell, card, cardAlpha).forEach { it.snapTo(0f) }
        val s = Script()
        cue.mark(MarkState.Idle)
        launch { moon.animateTo(1f, tween(1600, easing = Motion.EmphasizedDecelerate)) }
        launch { cue.dim.animateTo(.45f, tween(900, easing = Motion.Emphasized)) }
        s.at(400)
        cue.mark(MarkState.Thinking)
        s.at(3000)
        launch { moonOut.animateTo(1f, tween(300)) }
        launch { bell.animateTo(1f, Motion.gentle()) }
        launch { cue.dim.animateTo(1f, tween(700, easing = Motion.EmphasizedDecelerate)) }
        cue.mark(MarkState.Responding)
        s.at(3300)
        launch { cardAlpha.animateTo(1f, tween(200)) }
        launch { card.animateTo(1f, Motion.lively()) }
        s.at(4600)
        cue.mark(MarkState.Idle)
    }
    Satellite(
        LumenIcons.Moon, 156f, { 160f + 90f * moon.value },
        alpha = { min(1f, moon.value * 4f) * (1f - moonOut.value) },
        scale = { 1f - .4f * moonOut.value },
    )
    Satellite(LumenIcons.Bell, 156f, { 20f }, alpha = { bell.value.coerceIn(0f, 1f) }, scale = { .6f + .4f * bell.value })
    MiniCard(
        Modifier.width(280.dp).graphicsLayer {
            val v = card.value
            translationY = 128.dp.toPx() * v
            val sc = .2f + .8f * v
            scaleX = sc
            scaleY = sc
            alpha = cardAlpha.value
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LumenIcon(LumenIcons.Bell, 14.dp, Lumen.Accent)
                Text(stringResource(R.string.intro_3_kicker), style = Elumem.type.meta, color = Lumen.Accent, maxLines = 1)
            }
            Text(stringResource(R.string.intro_3_morning), style = Elumem.type.caption, color = Lumen.Ink)
        }
    }
}

/** "Agora é com você": the mark listens, the microphone in orbit around it, as on Entrar. */
@Composable
private fun InviteProps(active: Boolean, still: Boolean, cue: SceneCue) {
    val shown = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(active) {
        if (!active || still) return@LaunchedEffect
        cue.mark(MarkState.Listening)
        undim(cue)
        shown.animateTo(1f, Motion.gentle())
    }
    val orbit = if (still) null else {
        rememberInfiniteTransition(label = "mic").animateFloat(0f, 1f, infiniteRepeatable(tween(90_000, easing = LinearEasing)), label = "orbit")
    }
    Satellite(LumenIcons.Mic, 122f, { 29.5f - 360f * (orbit?.value ?: 0f) * 1.6f }, alpha = { shown.value.coerceIn(0f, 1f) })
}

// ---------------------------------------------------------------- the pieces

/** A memory in orbit: a frosted pill with its icon and a few words. */
@Composable
private fun MemoryChip(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier) {
    Row(
        modifier.height(36.dp).glassChip(CircleShape).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        LumenIcon(icon, 16.dp, Lumen.Accent)
        Text(label, style = Elumem.type.caption, color = Lumen.Ink2, maxLines = 1)
    }
}

/** A small card the mark brings out: what it found, what it says in the morning. */
@Composable
private fun MiniCard(modifier: Modifier, content: @Composable () -> Unit) {
    Box(modifier.card(RoundedCornerShape(18.dp)).padding(12.dp)) { content() }
}

/** The person's own message, as the chat shows it. */
@Composable
private fun UserBubbleMini(text: String, modifier: Modifier) {
    val shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomEnd = 8.dp, bottomStart = 22.dp)
    Box(modifier.card(shape, shadowShape = RoundedCornerShape(22.dp))) {
        Text(text, style = Elumem.type.body, color = Lumen.Ink, modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
    }
}

/**
 * Where the story is: one ring per step around the lit core, the outermost first, converging on it. The rings
 * reached are lit; the current one lights as an arc sweeping round (and unsweeps, going back).
 */
@Composable
private fun RingProgress(step: Int, count: Int, still: Boolean) {
    val radii = if (count >= 4) floatArrayOf(13f, 10f, 7f, 4f) else floatArrayOf(13f, 9f, 5f)
    val sweeps = remember(count) { List(count) { i -> Animatable(if (i <= step) 1f else 0f) } }
    LaunchedEffect(step, count) {
        sweeps.forEachIndexed { i, a ->
            val target = if (i <= step) 1f else 0f
            if (a.value == target) return@forEachIndexed
            when {
                still -> a.snapTo(target)
                target == 1f -> launch { a.animateTo(1f, tween(600, easing = Motion.Emphasized)) }
                else -> launch { a.animateTo(0f, tween(300)) }
            }
        }
    }
    val cd = stringResource(R.string.intro_step, step + 1, count)
    Canvas(Modifier.size(28.dp).semantics { contentDescription = cd }) {
        val w = 1.5.dp.toPx()
        for (i in 0 until min(count, radii.size)) {
            val r = radii[i].dp.toPx()
            drawCircle(Lumen.AccentLine, r, style = Stroke(w))
            val v = sweeps[i].value
            if (v > 0f) {
                drawArc(
                    Lumen.Accent, -90f, 360f * v, useCenter = false,
                    topLeft = Offset(center.x - r, center.y - r), size = Size(2 * r, 2 * r), style = Stroke(w, cap = StrokeCap.Round),
                )
            }
        }
        drawCircle(Lumen.Accent, 2.5.dp.toPx())
    }
}

/** The step's title and line; forward, the new one slides in from the right (back: from the left). */
@Composable
private fun TextBlock(step: Int, scene: Scene, account: Account, dir: Int, still: Boolean, modifier: Modifier) {
    val shift = with(LocalDensity.current) { 24.dp.roundToPx() }
    val name = remember(account) { firstName(account) }
    Box(
        // at least 16 dp above the dock, also when the text is taller than the least height
        modifier.fillMaxWidth().padding(horizontal = 28.dp).heightIn(min = 104.dp).padding(bottom = 16.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        contentAlignment = Alignment.TopCenter,
    ) {
        AnimatedContent(
            step to scene,
            transitionSpec = {
                val swap: ContentTransform = if (still) {
                    fadeIn(tween(220)) togetherWith fadeOut(tween(160))
                } else {
                    val d = dir
                    (slideInHorizontally(tween(320, delayMillis = 60, easing = Motion.EmphasizedDecelerate)) { d * shift } +
                        fadeIn(tween(320, delayMillis = 60, easing = Motion.EmphasizedDecelerate))) togetherWith
                        (slideOutHorizontally(tween(160, easing = Motion.EmphasizedAccelerate)) { -d * shift } +
                            fadeOut(tween(160, easing = Motion.EmphasizedAccelerate)))
                }
                swap using SizeTransform(clip = false)
            },
            contentKey = { it.first },
            label = "text",
        ) { (_, sc) ->
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                val title = when (sc) {
                    Scene.Hello -> if (name != null) stringResource(R.string.intro_1_title_named, name) else stringResource(R.string.intro_1_title)
                    Scene.Pending -> stringResource(R.string.intro_2_title)
                    Scene.Night -> stringResource(R.string.intro_3_title)
                    Scene.Invite -> stringResource(R.string.intro_4_title)
                }
                val body = when (sc) {
                    Scene.Hello -> stringResource(R.string.intro_1_body)
                    Scene.Pending -> stringResource(R.string.intro_2_body)
                    Scene.Night -> stringResource(R.string.intro_3_body)
                    Scene.Invite -> stringResource(R.string.intro_4_body)
                }
                val head = Modifier.semantics { heading() }
                // the name takes the wordmark's place, with the wordmark's own sweep
                if (sc == Scene.Hello) RevealText(title, Elumem.type.title, Lumen.Ink, head)
                else Text(title, style = Elumem.type.title, color = Lumen.Ink, textAlign = TextAlign.Center, modifier = head)
                Spacer(Modifier.height(8.dp))
                // never cut: with a large font the line takes what it needs, and the stage above shrinks to fit
                Text(
                    body, style = Elumem.type.lead, color = Lumen.Ink2, textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 320.dp),
                )
            }
        }
    }
}

/**
 * The last step's dock, laid out as the chat's composer is: a field to write (its hint the composer's own) and the
 * lit microphone, beckoning; under them the quiet way out.
 */
@Composable
private fun Invitation(beckon: Boolean, onType: () -> Unit, onTalk: () -> Unit, onLater: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val fieldCd = stringResource(R.string.intro_cd_field)
    val micCd = stringResource(R.string.intro_cd_mic)
    val source = remember { MutableInteractionSource() }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(
                Modifier.weight(1f).heightIn(min = 56.dp).clip(RoundedCornerShape(20.dp))
                    .clickable(role = Role.Button) { haptics.performHapticFeedback(HapticFeedbackType.Confirm); onType() }
                    .semantics { contentDescription = fieldCd }
                    .padding(horizontal = 4.dp, vertical = 16.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(stringResource(R.string.chat_hint), style = Elumem.type.body, color = Lumen.Muted, maxLines = 1, modifier = Modifier.clearAndSetSemantics {})
            }
            Box(Modifier.size(56.dp)) {
                Beckon(beckon, Modifier.matchParentSize(), delayMs = 900, everyMs = 4000)
                Box(
                    Modifier.matchParentSize().pressScale(source, 0.9f).accentOrb().clip(CircleShape)
                        .clickable(source, ripple(color = Color.White), role = Role.Button) {
                            haptics.performHapticFeedback(HapticFeedbackType.Confirm); onTalk()
                        }
                        .semantics { contentDescription = micCd },
                    contentAlignment = Alignment.Center,
                ) { LumenIcon(LumenIcons.Mic, 28.dp, Lumen.OnAccent) }
            }
        }
        QuietButton(stringResource(R.string.intro_4_later), { haptics.performHapticFeedback(HapticFeedbackType.Confirm); onLater() }, color = Lumen.Ink2)
    }
}

// ---------------------------------------------------------------- logic (tested)

/**
 * The name the story greets with, as the server's hello does (Chat.first): the first word, 2 to 24 letters and no
 * abbreviation ("Dr."); else the whole name if it is short; else none. None either when the account has no name of
 * its own (the server shows the login then).
 */
internal fun firstName(account: Account): String? {
    val name = account.name.replace(Regex("\\s+"), " ").trim()
    if (name.isEmpty() || name == account.login) return null
    val word = name.substringBefore(' ')
    return when {
        word.length in 2..24 && !word.endsWith(".") -> word
        name.length <= 24 -> name
        else -> null
    }
}

/** The staged offer's two times: the next of today 18:00 or tomorrow 9:00, then the one after it. */
internal fun introTimes(now: Long, zone: ZoneId = ZoneId.systemDefault()): List<Long> {
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val all = listOf(today.atTime(18, 0), today.plusDays(1).atTime(9, 0), today.plusDays(1).atTime(18, 0), today.plusDays(2).atTime(9, 0))
        .map { it.atZone(zone).toInstant().toEpochMilli() }
    val i = all.indexOfFirst { it > now }.coerceIn(0, all.size - 2)
    return all.subList(i, i + 2)
}

/**
 * The chat while the story hands over to it: the lone hello (the first message, Elumem's, before anything the person
 * said) as if it were being said right now, [said] of it so far. The items unchanged while the hello isn't there yet;
 * null when the person already wrote (elsewhere): nothing to stage then.
 */
internal fun greeting(items: List<ChatItem>, said: String): List<ChatItem>? {
    if (items.any { it is ChatItem.User || it is ChatItem.Voice || it is ChatItem.Pending }) return null
    val i = items.indexOfFirst { it !is ChatItem.Day }
    if (i < 0 || items[i] !is ChatItem.Assistant) return items
    return items.toMutableList().also { it[i] = ChatItem.Streaming(-1, said, "unii") }
}

/** The lone hello's text (see [greeting]), or null while it isn't there, or when the person already wrote. */
internal fun helloOf(items: List<ChatItem>): String? {
    if (items.any { it is ChatItem.User || it is ChatItem.Voice || it is ChatItem.Pending }) return null
    val hello = items.firstOrNull { it !is ChatItem.Day } as? ChatItem.Assistant ?: return null
    return hello.text.ifBlank { null }
}

/** Where each word of [text] ends: the hello is said a word at a time. */
internal fun wordEnds(text: String): List<Int> {
    val out = ArrayList<Int>()
    for (i in text.indices) if (!text[i].isWhitespace() && (i == text.lastIndex || text[i + 1].isWhitespace())) out += i + 1
    if (out.lastOrNull() != text.length && text.isNotEmpty()) out += text.length
    return out
}
