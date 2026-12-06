package com.paulo.elumem.ui.brand

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import com.paulo.elumem.ui.theme.LocalReducedMotion
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** The living states of the mark (brand-spec §4). [Static] draws once and runs no clock (use it in lists). */
enum class MarkState { Static, Idle, Listening, Thinking, Responding }

/**
 * Freezes every mark at this many seconds with its state weights settled (screenshot tests, previews).
 * null = live.
 */
val LocalMarkFrozenTime = staticCompositionLocalOf<Float?> { null }

/**
 * The Elumem mark, "Anéis de luz": a stack of glass discs whose newest layer is on top, with the lume in the core.
 * Built only from circles, crescents and gradients, so it is identical on every API level (no shader, blur or
 * RenderEffect: see brand-spec §5.3). [micLevel] (0..1) is read in the draw phase only; null = the board's demo
 * curves for [MarkState.Listening]. Shadows and rings overflow the [size] box by ~0.14 D: leave room around it.
 */
@Composable
fun ElumemMark(
    state: MarkState,
    size: Dp,
    modifier: Modifier = Modifier,
    micLevel: (() -> Float)? = null,
    showGround: Boolean = true,
) {
    val detailed = size >= 56.dp
    val geo = remember(detailed) { MarkGeometry(detailed) }
    val reduced = LocalReducedMotion.current
    val frozen = LocalMarkFrozenTime.current
    val clock = rememberMarkClock(running = state != MarkState.Static && frozen == null)
    val motion = remember { MarkMotion(geo.n) }
    val level by rememberUpdatedState(micLevel)

    // state weights (400 ms crossfade, §4.5)
    val weights = remember { MarkState.entries.associateWith { Animatable(0f) } }
    LaunchedEffect(state, frozen) {
        val now = clock.t
        motion.enter(state, now)
        if (frozen != null) {
            weights.forEach { (s, a) -> a.snapTo(if (s == state) 1f else 0f) }
            return@LaunchedEffect
        }
        weights.forEach { (s, a) ->
            val target = if (s == state) 1f else 0f
            if (a.value != target) launch { a.animateTo(target, tween(400, easing = EASE_STANDARD)) }
        }
    }

    Spacer(
        modifier
            .size(size)
            .drawBehind {
                val t = frozen ?: clock.t
                val dt = if (frozen != null) 1f else clock.dt
                val w = FloatArray(5) { weights.getValue(MarkState.entries[it]).value }
                if (frozen != null) for (i in w.indices) w[i] = if (MarkState.entries[i] == state) 1f else 0f
                val mic = level
                val l = if (mic != null) mic().coerceIn(0f, 1f) else 0f
                motion.update(l, dt, if (frozen != null) 1 else 0)
                val u = this.size.minDimension / 100f
                scale(u, u, pivot = Offset.Zero) {
                    drawMark(geo, motion, t, w, mic == null, reduced, showGround)
                }
            },
    )
}

@Stable
private class MarkClock {
    var t by mutableFloatStateOf(0f)
    var dt = 1f / 60f
}

@Composable
private fun rememberMarkClock(running: Boolean): MarkClock {
    val clock = remember { MarkClock() }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var last = withInfiniteAnimationFrameNanos { it }
            while (true) withInfiniteAnimationFrameNanos { now ->
                clock.dt = ((now - last) / 1e9f).coerceIn(0f, 0.1f)
                last = now
                clock.t += clock.dt
            }
        }
    }
    return clock
}

// ---------------------------------------------------------------- geometry

private sealed interface PrimGeo {
    class Disc(val c: Offset, val r: Float, val brush: Brush) : PrimGeo
    class Ring(val c: Offset, val r: Float, val w: Float, val color: Color) : PrimGeo
    class Shape(val path: Path, val brush: Brush) : PrimGeo
    class Ellipse(val c: Offset, val rx: Float, val ry: Float, val brush: Brush) : PrimGeo
}

private class LayerGeo(val cy: Float, val r: Float, val halo: Float, val prims: List<PrimGeo>, val comet: Brush)

/** The spec's data converted once into Paths and Brushes, in mark units (the same for every size). */
private class MarkGeometry(val detailed: Boolean) {
    private val spec = if (detailed) ElumemMarkSpec.DETAILED else ElumemMarkSpec.COMPACT
    val n = spec.size
    val layers = spec.map { l ->
        LayerGeo(l.cy, l.diameter / 2f, l.halo, l.prims.map(::prim), cometBrush(Offset(50f, l.cy)))
    }
    val glow = prim(if (detailed) ElumemMarkSpec.GLOW_DETAILED else ElumemMarkSpec.GLOW_COMPACT) as PrimGeo.Disc
    val ground = ElumemMarkSpec.GROUND.map(::prim)
    val amp = if (detailed) floatArrayOf(0.30f, 0.80f, 1.00f, 1.15f, 0.90f) else floatArrayOf(0.30f, 0.80f, 1.00f, 0.90f)
    val demoDur = if (detailed) floatArrayOf(1.9f, 1.07f, 0.83f, 0.69f, 0.97f) else floatArrayOf(1.9f, 1.07f, 0.83f, 0.97f)
    val cycle = if (detailed) 2.8f else 2.2f
    val cometWidth = if (detailed) 1.7f else 2.4f
    val core get() = layers.last()

    private fun brush(p: ElumemMarkSpec.Paint): Brush = when (p) {
        is ElumemMarkSpec.Solid -> SolidColor(p.color)
        is ElumemMarkSpec.Linear -> Brush.linearGradient(
            *p.stops.map { it.offset to it.color }.toTypedArray(), start = Offset(p.x1, p.y1), end = Offset(p.x2, p.y2),
        )
        is ElumemMarkSpec.Radial -> Brush.radialGradient(
            *p.stops.map { it.offset to it.color }.toTypedArray(), center = Offset(p.cx, p.cy), radius = p.r,
        )
    }

    private fun prim(p: ElumemMarkSpec.Prim): PrimGeo = when (val s = p.shape) {
        is ElumemMarkSpec.Circle -> PrimGeo.Disc(Offset(s.cx, s.cy), s.r, brush(p.paint))
        is ElumemMarkSpec.Ring -> PrimGeo.Ring(Offset(s.cx, s.cy), s.r, s.width, (p.paint as ElumemMarkSpec.Solid).color)
        is ElumemMarkSpec.Crescent -> PrimGeo.Shape(
            Path().apply { op(circle(s.cx, s.cy, s.r), circle(s.cx + s.dx, s.cy + s.dy, s.r), PathOperation.Difference) },
            brush(p.paint),
        )
        is ElumemMarkSpec.Ellipse -> PrimGeo.Ellipse(Offset(s.cx, s.cy), s.rx, s.ry, brush(p.paint))
    }

    private fun circle(x: Float, y: Float, r: Float) = Path().apply { addOval(Rect(Offset(x, y), r)) }

    private fun cometBrush(c: Offset) = Brush.sweepGradient(
        0f to ACCENT.copy(alpha = 0f), (230f / 360) to ACCENT.copy(alpha = 0f), (276f / 360) to ACCENT.copy(alpha = .12f),
        (314f / 360) to ACCENT.copy(alpha = .30f), (344f / 360) to ACCENT.copy(alpha = .60f), 0.999f to ACCENT.copy(alpha = .95f),
        1f to ACCENT.copy(alpha = .95f), center = c,
    )
}

private val ACCENT = ElumemMarkSpec.ACCENT

// ---------------------------------------------------------------- motion

/** Per-mark motion memory: when each state began, and the smoothed mic level per layer (+ 2 echoes). */
private class MarkMotion(val n: Int) {
    val ls = FloatArray(n + 2)
    var thinkAt = 0f
    var respondAt = -100f
    var respondEnd = -100f // never responded: no rings in the air
    var foundAt = -10f
    var current = MarkState.Static

    fun enter(s: MarkState, t: Float) {
        if (s == current) return
        if (current == MarkState.Responding) respondEnd = t
        if (s == MarkState.Thinking) thinkAt = t
        if (s == MarkState.Responding) {
            respondAt = t; respondEnd = Float.MAX_VALUE
            if (current == MarkState.Thinking) foundAt = t // the first answer is born from the discovery (§4.5)
        }
        current = s
    }

    /** 1-pole smoothing per layer; the core reacts first (§4.2). [snap] = settle at once. */
    fun update(level: Float, dt: Float, snap: Int) {
        for (j in ls.indices) {
            val i = if (j < n) j else 0 // echoes follow the outer layer
            val k = (n - 1 - i).toFloat()
            val tau = if (level > ls[j]) 0.045f + 0.02f * k else 0.16f + 0.06f * k
            ls[j] = if (snap == 1) level else ls[j] + (level - ls[j]) * (1f - exp(-dt / tau))
        }
    }
}

private val EASE_STANDARD = CubicBezierEasing(.4f, 0f, .2f, 1f)
private val EASE_BREATH = CubicBezierEasing(.45f, 0f, .55f, 1f)
private val EASE_DEMO = CubicBezierEasing(.3f, 0f, .2f, 1f)
private val EASE_COMET = CubicBezierEasing(.45f, 0f, .25f, 1f)
private val EASE_DIVE = CubicBezierEasing(.65f, 0f, .35f, 1f)
private val EASE_WAVE = CubicBezierEasing(.2f, .7f, .3f, 1f)
private val EASE_RING = CubicBezierEasing(.22f, .7f, .3f, 1f)

private fun tri(x: Float): Float { val m = x - 2f * floor(x / 2f); return if (m < 1f) m else 2f - m }
private fun mod(a: Float, b: Float) = a - b * floor(a / b)

/** CSS-like keyframes: [easing] applied inside each segment. */
private fun keys(p: Float, at: FloatArray, v: FloatArray, easing: Easing): Float {
    if (p <= at[0]) return v[0]
    for (i in 1 until at.size) if (p <= at[i]) {
        val f = (p - at[i - 1]) / (at[i] - at[i - 1])
        return v[i - 1] + (v[i] - v[i - 1]) * easing.transform(f)
    }
    return v.last()
}

private val DEMO_AT = floatArrayOf(0f, .14f, .30f, .46f, .62f, .80f, 1f)
private val DEMO_V = floatArrayOf(0f, .10f, .015f, .15f, .03f, .08f, 0f)
private val RING_AT = floatArrayOf(0f, .10f, .65f, 1f)
private val RING_V = floatArrayOf(0f, 1f, .5f, 0f)

private const val IDLE = 1
private const val LISTEN = 2
private const val THINK = 3
private const val RESPOND = 4

private fun DrawScope.drawMark(g: MarkGeometry, m: MarkMotion, t: Float, w: FloatArray, demo: Boolean, reduced: Boolean, ground: Boolean) {
    val n = g.n
    val live = !reduced
    // Idle
    val breath = if (live) EASE_BREATH.transform(tri(t / 6.4f)) else 0f
    val markScale = 1f + 0.018f * breath * w[IDLE]
    val driftW = if (live) max(w[IDLE], if (w[MarkState.Static.ordinal] > 0.99f) 0f else 0.35f) else 0f
    val ang = (2 * PI * t / 9f).toFloat()
    // Thinking
    val tk = t - m.thinkAt
    val cyc = mod(tk, g.cycle)
    val dive = if (cyc < g.cycle / 2) EASE_DIVE.transform(cyc / (g.cycle / 2)) else 1f - EASE_DIVE.transform((cyc - g.cycle / 2) / (g.cycle / 2))
    val foundP = cyc - (g.cycle - 0.4f)
    val found = when {
        foundP < 0f -> 0f
        foundP < 0.084f -> foundP / 0.084f
        else -> 1f - (foundP - 0.084f) / (0.4f - 0.084f)
    }
    // Responding
    val rt = t - m.respondAt
    val rm = mod(rt, 0.9f)
    val firstFound = (t - m.foundAt).let { if (it in 0f..0.4f) (if (it < 0.084f) it / 0.084f else 1f - (it - 0.084f) / 0.316f) else 0f }

    // lume (glow): weighted blend of each state's (alpha, scale)
    var ga = 0f; var gs = 0f; var gw = 0f
    fun glow(weight: Float, a: Float, s: Float) { ga += weight * a; gs += weight * s; gw += weight }
    val lc = m.ls[n - 1]
    glow(w[0], 1f, 1f)
    val ib = if (live) EASE_BREATH.transform(tri(t / 3.2f)) else 0.5f
    glow(w[IDLE], 0.62f + 0.38f * ib, 0.96f + 0.09f * ib)
    glow(w[LISTEN], 0.6f + 0.4f * lc, 0.95f + 0.21f * lc)
    glow(w[THINK], 0.5f + 0.5f * found, 0.96f + 0.22f * found)
    val rg = if (rm < 0.36f && live) EASE_WAVE.transform(rm / 0.36f) else 1f
    glow(w[RESPOND], 1f - 0.4f * rg, 1.14f - 0.14f * rg)
    var glowA = if (gw > 0f) ga / gw else 1f
    var glowS = if (gw > 0f) gs / gw else 1f
    if (firstFound > 0f) { glowA = max(glowA, 0.5f + 0.5f * firstFound); glowS = max(glowS, 0.96f + 0.22f * firstFound) }
    val flash = max(
        w[THINK] * 0.3f * found,
        if (live) w[RESPOND] * 0.22f * (1f - EASE_WAVE.transform(min(1f, rm / 0.36f))) else 0f,
    ).let { max(it, 0.3f * firstFound) }

    scale(markScale, markScale, pivot = Offset(50f, 50f)) {
        if (ground) {
            val gsc = 1f + 0.04f * breath * w[IDLE]
            val gal = 1f - 0.2f * breath * w[IDLE]
            scale(gsc, gsc, pivot = Offset(50f, 98f)) { for (p in g.ground) drawPrim(p, gal) }
        }
        // listening echoes, behind the stack
        if (w[LISTEN] > 0f) {
            val d0 = if (demo) demoScale(g, 0, t) / g.amp[0] else 0f
            val s1 = when { reduced -> 1f + 0.1f * m.ls[n]; demo -> 1f + d0; else -> 1f + 0.15f * m.ls[n] }
            val s2 = when { reduced -> 1f + 0.1f * m.ls[n]; demo -> 1f + 1.7f * d0; else -> 1f + 0.15f * 1.7f * m.ls[n + 1] }
            drawCircle(ACCENT, 50.6f * s1, Offset(50f, 50f), alpha = 0.30f * w[LISTEN], style = Stroke(0.6f))
            drawCircle(ACCENT, 50.6f * s2, Offset(50f, 50f), alpha = 0.16f * w[LISTEN], style = Stroke(0.6f))
        }
        for (i in 0 until n) {
            val L = g.layers[i]
            val k = i / (n - 1f)
            val dx = driftW * 2.2f * k * cos(ang)
            var dy = driftW * 1.56f * k * sin(ang)
            if (live) dy += w[THINK] * -1.6f * k * dive
            var s = 1f
            // listening
            if (live) s += w[LISTEN] * (if (demo) demoScale(g, i, t) else 0.15f * g.amp[i] * m.ls[i])
            // responding wave
            if (live) {
                val ph = mod(rt - 0.07f * (n - 1 - i), 0.9f)
                val wave = if (ph < 0.198f) EASE_WAVE.transform(ph / 0.198f) else 1f - EASE_WAVE.transform((ph - 0.198f) / 0.702f)
                s += w[RESPOND] * 0.035f * wave
            }
            withTransform({
                translate(dx, dy)
                scale(s, s, pivot = Offset(50f, L.cy))
            }) {
                if (i == n - 1) {
                    scale(glowS, glowS, pivot = g.glow.c) { drawCircle(g.glow.brush, g.glow.r, g.glow.c, alpha = glowA.coerceIn(0f, 1f)) }
                }
                for (p in L.prims) drawPrim(p)
                if (i == n - 1 && flash > 0f) drawCircle(Color.White, L.r, Offset(50f, L.cy), alpha = flash.coerceIn(0f, 1f))
                // thinking comet: one lap per layer, outside in
                if (i < n - 1 && w[THINK] > 0f) {
                    if (reduced) {
                        if (i == 1) drawComet(L, g.cometWidth, 40f, w[THINK])
                    } else {
                        val start = i * 0.6f
                        if (cyc in start..start + 0.6f) {
                            val p = (cyc - start) / 0.6f
                            val local = cyc - start
                            val a = when {
                                local < 0.12f -> local / 0.12f
                                local > 0.48f -> (0.6f - local) / 0.12f
                                else -> 1f
                            }
                            drawComet(L, g.cometWidth, -90f + 360f * EASE_COMET.transform(p), a * w[THINK])
                        }
                    }
                }
            }
        }
        // responding: a ring leaves the core every 0.9 s and lives 2.7 s
        if (reduced) {
            if (w[RESPOND] > 0f) drawCircle(ACCENT, 55f, Offset(50f, 50f), alpha = 0.4f * w[RESPOND], style = Stroke(0.9f))
        } else if (rt >= 0f && (w[RESPOND] > 0f || t - m.respondEnd < 2.7f)) {
            val s0 = g.core.r * 2f / 100f
            val newest = floor(rt / 0.9f).toInt()
            for (j in newest downTo max(0, newest - 3)) {
                val born = m.respondAt + j * 0.9f
                if (born > m.respondEnd) continue
                val age = (t - born) / 2.7f
                if (age !in 0f..1f) continue
                val e = EASE_RING.transform(age)
                val sc = s0 + (1.24f - s0) * e
                val a = keys(age, RING_AT, RING_V, EASE_RING) * (if (w[RESPOND] > 0f) min(1f, w[RESPOND] * 2f) else 1f)
                translate(0f, (g.core.cy - 50f) * (1f - e)) {
                    drawCircle(ACCENT, 50f * sc, Offset(50f, 50f), alpha = a, style = Stroke(0.9f * sc))
                }
            }
        }
    }
}

/** The board's demo curve for Listening without a microphone: the scale delta of layer [i]. */
private fun demoScale(g: MarkGeometry, i: Int, t: Float): Float {
    val d = g.demoDur[i]
    val p = mod(t + 0.37f * i, d) / d
    return keys(p, DEMO_AT, DEMO_V, EASE_DEMO) * g.amp[i]
}

private fun DrawScope.drawPrim(p: PrimGeo, alpha: Float = 1f) {
    when (p) {
        is PrimGeo.Disc -> drawCircle(p.brush, p.r, p.c, alpha = alpha)
        is PrimGeo.Ring -> drawCircle(p.color, p.r, p.c, alpha = alpha, style = Stroke(p.w))
        is PrimGeo.Shape -> drawPath(p.path, p.brush, alpha = alpha)
        is PrimGeo.Ellipse -> scale(1f, p.ry / p.rx, pivot = p.c) { drawCircle(p.brush, p.rx, p.c, alpha = alpha) }
    }
}

private fun DrawScope.drawComet(L: LayerGeo, width: Float, headDeg: Float, a: Float) {
    if (a <= 0f) return
    val c = Offset(50f, L.cy)
    val r = L.r + L.halo / 2f
    rotate(headDeg, pivot = c) {
        drawArc(
            L.comet, startAngle = -130f, sweepAngle = 130f, useCenter = false,
            topLeft = Offset(c.x - r, c.y - r), size = Size(2 * r, 2 * r), alpha = a.coerceIn(0f, 1f),
            style = Stroke(width, cap = StrokeCap.Round),
        )
        drawCircle(Color.White, 0.55f * width, Offset(c.x + r, c.y), alpha = a.coerceIn(0f, 1f))
    }
}
