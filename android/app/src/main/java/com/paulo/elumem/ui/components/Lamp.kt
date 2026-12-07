package com.paulo.elumem.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.paulo.elumem.R
import com.paulo.elumem.ui.theme.Elumem
import com.paulo.elumem.ui.theme.LocalThemeReveal
import com.paulo.elumem.ui.theme.Lumen
import com.paulo.elumem.ui.theme.LumenMode
import com.paulo.elumem.ui.theme.Motion
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private fun path(d: String): Path = PathParser().parsePathString(d).toPath()

/** Ray directions around the glass, in degrees (0 = right), drawn in this order as the light comes on. */
private val RAYS = floatArrayOf(-90f, -135f, -45f, 180f, 0f)

/**
 * The lamp of the chat's top bar: lit (rays, a glow, an indigo filament) while the chat is light, a plain bulb
 * while it is dark. A tap switches the mode with a circle spreading from the bulb ([LocalThemeReveal]), a switch
 * click under the finger, and the bulb swinging on its cord until it settles. TalkBack reads it as the
 * "Modo escuro" switch.
 */
@Composable
fun LampButton(modifier: Modifier = Modifier, size: Dp = 48.dp) {
    val reveal = LocalThemeReveal.current
    val ctx = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val reduced = Elumem.reducedMotion
    val scope = rememberCoroutineScope()
    val dark = LumenMode.dark
    val lit by animateFloatAsState(if (dark) 0f else 1f, if (reduced) snap() else Motion.lively(), label = "lit")
    val swing = remember { Animatable(0f) }
    val source = remember { MutableInteractionSource() }
    val where = remember { floatArrayOf(0f, 0f) }
    val glass = remember { path("M12 3a6 6 0 0 0-3.6 10.8c.7.6 1.1 1.3 1.1 2.2h5c0-.9.4-1.6 1.1-2.2A6 6 0 0 0 12 3Z") }
    val base = remember { path("M9 18h6M10 21h4") }
    val filament = remember { path("M10.4 12.6 12 10.6l1.6 2") }

    val cd = stringResource(R.string.cd_dark_mode)
    val state = stringResource(if (dark) R.string.state_on else R.string.state_off)
    val action = stringResource(if (dark) R.string.lamp_on else R.string.lamp_off)

    Box(
        modifier
            .size(size)
            .onGloballyPositioned { c -> c.boundsInRoot().center.let { where[0] = it.x; where[1] = it.y } }
            .pressScale(source, 0.88f)
            .clip(CircleShape)
            .clickable(source, ripple(), role = Role.Switch, onClickLabel = action) {
                haptics.performHapticFeedback(if (dark) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff)
                if (reveal != null) reveal.toggle(Offset(where[0], where[1])) else LumenMode.set(ctx, !dark)
                if (!reduced) scope.launch {
                    swing.snapTo(0f)
                    swing.animateTo(0f, Motion.pendulum(), initialVelocity = if (dark) -300f else 300f)
                }
            }
            .semantics {
                contentDescription = cd
                stateDescription = state
            },
        contentAlignment = Alignment.Center,
    ) {
        val ink = Lumen.Ink
        val accent = Lumen.Accent
        Canvas(Modifier.size(24.dp)) {
            val l = lit.coerceIn(0f, 1.15f)
            val on = l.coerceIn(0f, 1f)
            // `this.size`: the bare name would be LampButton's `size: Dp` parameter (locals win over receiver members)
            scale(this.size.width / 24f, pivot = Offset.Zero) {
                rotate(swing.value, pivot = Offset(12f, -2f)) {
                    // the glow behind the glass
                    if (on > 0f) drawCircle(
                        Brush.radialGradient(listOf(accent.copy(alpha = .30f * on), Color.Transparent), center = Offset(12f, 9.5f), radius = 12f),
                        radius = 12f, center = Offset(12f, 9.5f),
                    )
                    val stroke = Stroke(1.75f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                    if (on > 0f) drawPath(glass, accent.copy(alpha = .16f * on))
                    val line = lerp(ink, accent, on)
                    drawPath(glass, line, style = stroke)
                    drawPath(base, line, style = stroke)
                    if (on > 0f) drawPath(filament, accent.copy(alpha = on), style = Stroke(1.5f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    // rays, one after another
                    RAYS.forEachIndexed { i, deg ->
                        val p = ((l - i * 0.08f) / (1f - 0.32f)).coerceIn(0f, 1.15f)
                        if (p <= 0f) return@forEachIndexed
                        val a = deg * PI.toFloat() / 180f
                        val r0 = 8.4f
                        val r1 = r0 + 2.4f * p
                        val c = Offset(12f, 9.5f)
                        drawLine(
                            accent.copy(alpha = p.coerceAtMost(1f)),
                            Offset(c.x + r0 * cos(a), c.y + r0 * sin(a)),
                            Offset(c.x + r1 * cos(a), c.y + r1 * sin(a)),
                            strokeWidth = 1.75f, cap = StrokeCap.Round,
                        )
                    }
                }
            }
        }
    }
}
