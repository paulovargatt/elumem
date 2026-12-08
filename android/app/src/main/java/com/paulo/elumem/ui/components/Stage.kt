package com.paulo.elumem.ui.components

import android.os.SystemClock
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.paulo.elumem.ui.brand.ElumemMark
import com.paulo.elumem.ui.brand.LocalMarkFrozenTime
import com.paulo.elumem.ui.brand.MarkState
import com.paulo.elumem.ui.theme.Elumem
import com.paulo.elumem.ui.theme.Lumen
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The brand stage of Entrar and of the welcome story: two hairline orbits, the breathing halo, the 150 dp mark and
 * (on Entrar) two frosted satellites in slow orbit, in a 412 x 328 dp box. Everything that moves is read in the draw
 * phase or a graphicsLayer, so the stage never recomposes while it breathes.
 *
 * [dim] multiplies the halo's and the orbits' alpha (the story's night, its bloom); [rings] scales them (the story
 * dissolving). [markScale], [markX], [markY] and [markAlpha] move the mark in its own layer, in the stage's
 * coordinates (before any scale a parent applies). [onMark] is a tap on the mark (what it does: [onMarkLabel], for
 * TalkBack), [onLongPress] a long press (both absent: the mark is no button at all). [props] are drawn above the
 * mark, centred on it.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BrandStage(
    mark: MarkState,
    markScale: () -> Float = { 1f },
    markY: () -> Dp = { 0.dp },
    dim: () -> Float = { 1f },
    satellites: Boolean = true,
    onLongPress: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    markX: () -> Dp = { 0.dp },
    markAlpha: () -> Float = { 1f },
    rings: () -> Float = { 1f },
    satelliteAlpha: () -> Float = { 1f },
    onMark: (() -> Unit)? = null,
    onMarkLabel: String? = null,
    props: @Composable BoxScope.() -> Unit = {},
) {
    val still = LocalMarkFrozenTime.current != null || Elumem.reducedMotion
    val tr = rememberInfiniteTransition(label = "stage")
    val halo = if (still) null else tr.animateFloat(0f, 1f, infiniteRepeatable(tween(2500), RepeatMode.Reverse), label = "halo")
    val orbit = if (still || !satellites) null else tr.animateFloat(0f, 1f, infiniteRepeatable(tween(90_000, easing = LinearEasing)), label = "orbit")
    val press = remember { MutableInteractionSource() }
    Box(modifier.size(412.dp, 328.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(312.dp).drawBehind {
                val r = rings()
                if (r == 1f) stageRings(halo?.value ?: 0.5f, dim())
                else scale(r, r) { stageRings(halo?.value ?: 0.5f, dim()) }
            },
        )
        Box(
            Modifier
                .size(176.dp)
                .graphicsLayer {
                    val s = markScale()
                    scaleX = s
                    scaleY = s
                    translationX = markX().toPx()
                    translationY = markY().toPx()
                    alpha = markAlpha()
                }
                .semantics { contentDescription = "Elumem" }
                // only a stage that asks for it reads as a button (Entrar's long press exists in debug builds only)
                .then(
                    if (onLongPress != null || onMark != null) {
                        Modifier.combinedClickable(
                            interactionSource = press, indication = null, onClickLabel = onMarkLabel.takeIf { onMark != null },
                            onLongClick = onLongPress, onClick = onMark ?: {},
                        )
                    } else {
                        Modifier
                    },
                ),
            contentAlignment = Alignment.Center,
        ) {
            ElumemMark(mark, 150.dp, Modifier.offset(y = (-4).dp))
        }
        if (satellites) {
            Satellite(LumenIcons.Layers, 156f, { 193.4f + 360f * (orbit?.value ?: 0f) }, satelliteAlpha)
            Satellite(LumenIcons.Mic, 122f, { 29.5f - 360f * (orbit?.value ?: 0f) * 1.6f }, satelliteAlpha)
        }
        props()
    }
}

/**
 * Where Entrar's stage was last seen on screen, and when: its centre and its width as drawn (root pixels, after the
 * scale that fits it above the keyboard). The welcome story crossfades in over Entrar and starts its own stage
 * there, so that the two read as one stage, then settles it where its own layout puts it. Plain fields: written as
 * Entrar is laid out, taken once by the story as it first is.
 */
internal object EntrarStage {
    class Spot(val center: Offset, val width: Float, val at: Long)

    private var spot: Spot? = null

    /** Entrar's stage was laid out at [coords]. */
    fun seen(coords: LayoutCoordinates, now: Long = SystemClock.uptimeMillis()) {
        val w = coords.size.width.toFloat()
        val h = coords.size.height.toFloat()
        val left = coords.localToRoot(Offset(0f, h / 2f))
        val right = coords.localToRoot(Offset(w, h / 2f))
        spot = Spot(coords.localToRoot(Offset(w / 2f, h / 2f)), right.x - left.x, now)
    }

    /** Sets the spot directly (tests). */
    fun seen(spot: Spot?) {
        this.spot = spot
    }

    /** Where Entrar's stage is, if it was on screen a moment ago; once. */
    fun take(now: Long = SystemClock.uptimeMillis()): Spot? {
        val s = spot ?: return null
        spot = null
        return if (now - s.at in 0..FRESH_MS) s else null
    }

    /** Older than this, the spot is from an Entrar no longer on screen. */
    private const val FRESH_MS = 1_500L
}

/** The two hairline orbits and the halo, breathing at [h] (0..1); [dim] multiplies their alpha. */
private fun DrawScope.stageRings(h: Float, dim: Float) {
    val c = center
    drawCircle(Lumen.Accent.copy(alpha = (.12f * dim).coerceIn(0f, 1f)), size.minDimension / 2f, c, style = Stroke(1.dp.toPx()))
    drawCircle(Lumen.Accent.copy(alpha = (.18f * dim).coerceIn(0f, 1f)), 122.dp.toPx(), c, style = Stroke(1.dp.toPx()))
    val hs = 0.94f + 0.10f * h
    drawCircle(
        Brush.radialGradient(
            0f to Lumen.Accent.copy(alpha = (.26f * dim).coerceIn(0f, 1f)), .45f to Lumen.Accent.copy(alpha = (.08f * dim).coerceIn(0f, 1f)), .7f to Color.Transparent,
            center = c, radius = 130.dp.toPx() * hs,
        ),
        130.dp.toPx() * hs, c, alpha = ((0.7f + 0.3f * h) * dim).coerceIn(0f, 1f),
    )
}

/**
 * A frosted chip [radius] dp from the stage's centre at the angle [deg] gives (degrees clockwise from the right;
 * read in the draw phase), with its [alpha] and [scale].
 */
@Composable
internal fun Satellite(icon: ImageVector, radius: Float, deg: () -> Float, alpha: () -> Float = { 1f }, scale: () -> Float = { 1f }) {
    Box(
        Modifier
            .graphicsLayer {
                val a = deg() / 180f * PI.toFloat()
                translationX = radius.dp.toPx() * cos(a)
                translationY = radius.dp.toPx() * sin(a)
                this.alpha = alpha()
                val s = scale()
                scaleX = s
                scaleY = s
            }
            .size(40.dp)
            .glassChip(CircleShape),
        contentAlignment = Alignment.Center,
    ) { LumenIcon(icon, 20.dp, Lumen.Accent) }
}
