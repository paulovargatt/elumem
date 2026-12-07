package com.paulo.elumem.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import com.paulo.elumem.ui.theme.Lumen

/** A CSS box-shadow: `0 y blur spread color`. */
private fun Modifier.css(shape: Shape, y: Dp, blur: Dp, spread: Dp, color: Color) =
    dropShadow(shape, Shadow(radius = blur, color = color, spread = spread, offset = DpOffset(0.dp, y)))

/**
 * The light top line of glass and lit buttons (`inset 0 1px 0`): the shape minus itself moved down 1 dp.
 * Drawn as a plain path, not with `innerShadow`, which leaves what is under the surface showing through.
 * [color] is read where the modifier is built (in composition), so it follows the lamp.
 */
private fun Modifier.topLight(shape: Shape, color: Color = Lumen.Highlight) = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val body = Path().apply { addOutline(outline) }
    val moved = Path().apply { addOutline(outline); translate(Offset(0f, 1.dp.toPx())) }
    val sliver = Path().apply { op(body, moved, PathOperation.Difference) }
    onDrawWithContent {
        drawPath(sliver, color)
        drawContent()
    }
}

/**
 * Cards and bubbles: hairline ring, contact shadow and a soft drop below (on dark the shadows all but vanish,
 * so the ring and the lighter surface over the ground carry the edge). [shadowShape] lets an asymmetric
 * (path-outlined) shape cast the shadow of a plain rounded rect: path shadows are rasterised as a whole
 * bitmap and render as a hard box on some pipelines, and the blur hides the corner difference anyway.
 */
fun Modifier.card(shape: Shape, color: Color = Lumen.Surface, shadowShape: Shape = shape) = this
    .css(shadowShape, 8.dp, 20.dp, (-12).dp, Lumen.Shadow.copy(alpha = .14f))
    .css(shadowShape, 1.dp, 2.dp, 0.dp, Lumen.Shadow.copy(alpha = .04f))
    .background(color, shape)
    .border(1.dp, Lumen.Ring, shape)

/** A summary block: a card with a second sheet peeking under it (a stack of messages). */
fun Modifier.stackedCard(shape: Shape, open: Boolean) = this
    .css(shape, 8.dp, 20.dp, (-12).dp, Lumen.Shadow.copy(alpha = .14f))
    .css(shape, 4.dp, 0.dp, 0.dp, Lumen.Shadow.copy(alpha = if (open) 0f else .06f))
    .css(shape, 4.dp, 0.dp, (-1).dp, if (open) Color.Transparent else Lumen.Sheet2)
    .css(shape, 1.dp, 2.dp, 0.dp, Lumen.Shadow.copy(alpha = .04f))
    .background(Lumen.Surface, shape)
    .border(if (open) 1.5.dp else 1.dp, if (open) Lumen.Accent.copy(alpha = .24f) else Lumen.Ring, shape)

/** Floating glass (top bar, composer, transcript, access card). */
fun Modifier.glass(shape: Shape, color: Color = Lumen.Glass) = this
    .css(shape, 32.dp, 64.dp, (-32).dp, Lumen.Shadow.copy(alpha = .18f))
    .css(shape, 12.dp, 32.dp, (-12).dp, Lumen.Shadow.copy(alpha = .14f))
    .css(shape, 1.dp, 2.dp, 0.dp, Lumen.Shadow.copy(alpha = .04f))
    .background(color, shape)
    .topLight(shape)
    .border(1.dp, Lumen.RingGlass, shape)

/** Small glass chips and round buttons. */
fun Modifier.glassChip(shape: Shape) = this
    .css(shape, 8.dp, 20.dp, (-12).dp, Lumen.Shadow.copy(alpha = .14f))
    .css(shape, 1.dp, 2.dp, 0.dp, Lumen.Shadow.copy(alpha = .04f))
    .background(Lumen.Glass, shape)
    .topLight(shape)
    .border(1.dp, Lumen.RingGlass, shape)

/** The accent's lit look (primary buttons). */
fun Modifier.accentLit(shape: Shape, color: Color = Lumen.Accent, glow: Float = 1f) = this
    .css(shape, 14.dp, 28.dp, (-10).dp, Lumen.Accent.copy(alpha = .75f * glow))
    .css(shape, 1.dp, 2.dp, 0.dp, Lumen.Accent.copy(alpha = .35f * glow))
    .background(color, shape)
    .topLight(shape, Color.White.copy(alpha = .28f))

/** Squeezes a pressable a little on press, springing back (the B "soft depth" touch). */
@Composable
fun Modifier.pressScale(source: MutableInteractionSource, pressed: Float = 0.96f): Modifier {
    val down by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (down) pressed else 1f, spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMedium), label = "press")
    return graphicsLayer { scaleX = s; scaleY = s }
}
