package com.paulo.elumem.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RadialGradientShader
import androidx.compose.ui.graphics.Shader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.paulo.elumem.ui.theme.Elumem
import com.paulo.elumem.ui.theme.Lumen
import com.paulo.elumem.ui.theme.Motion

@Composable
fun LumenIcon(icon: ImageVector, size: Dp = 24.dp, tint: Color = LocalContentColor.current, modifier: Modifier = Modifier) =
    Icon(icon, contentDescription = null, modifier = modifier.size(size), tint = tint)

enum class RoundStyle { Plain, Chip, Glass, Accent, AccentSoft }

/**
 * A round icon button: 48 dp touch target, spring press, a light haptic tick. [label] is what TalkBack says.
 * Enabling and disabling fades rather than jumps.
 */
@Composable
fun RoundButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    style: RoundStyle = RoundStyle.Plain,
    size: Dp = 48.dp,
    iconSize: Dp = 24.dp,
    enabled: Boolean = true,
    haptic: HapticFeedbackType = HapticFeedbackType.ContextClick,
) {
    val source = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    val dim by animateFloatAsState(if (enabled) 1f else 0.4f, Motion.gentle(), label = "enabled")
    val base = modifier.size(size).pressScale(source, 0.92f)
    val styled = when (style) {
        RoundStyle.Plain -> base
        RoundStyle.Chip -> base.background(Lumen.Chip, CircleShape)
        RoundStyle.Glass -> base.glassChip(CircleShape)
        RoundStyle.Accent -> base.accentLit(CircleShape)
        RoundStyle.AccentSoft -> base.background(Lumen.AccentSoft, CircleShape)
    }
    val tint = when (style) {
        RoundStyle.Accent -> Lumen.OnAccent
        RoundStyle.AccentSoft -> Lumen.Accent
        else -> Lumen.Ink
    }
    Box(
        styled
            .clip(CircleShape)
            .clickable(source, ripple(), enabled = enabled, role = Role.Button, onClickLabel = label) {
                haptics.performHapticFeedback(haptic); onClick()
            }
            .semantics { contentDescription = label }
            .graphicsLayer { alpha = dim },
        contentAlignment = Alignment.Center,
    ) { LumenIcon(icon, iconSize, tint) }
}

/**
 * The pill CTA (Entrar, Concluir). [busy] swaps the label for three breathing dots. Becoming enabled lights it
 * up (color and glow ease in together); a press sinks the glow a little, as if pushed into the page.
 */
@Composable
fun PrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leading: ImageVector? = null,
    trailing: ImageVector? = null,
    enabled: Boolean = true,
    busy: Boolean = false,
    big: Boolean = false,
    haptic: HapticFeedbackType = HapticFeedbackType.Confirm,
) {
    val source = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    val active = enabled && !busy
    val t = Elumem.type
    val down by source.collectIsPressedAsState()
    // fractions, not colors: the accent itself is read fresh, so the lamp flips it with no lag
    val on by animateFloatAsState(if (enabled) 1f else 0f, Motion.gentle(), label = "enabled")
    val sink by animateFloatAsState(if (down && active) 0.55f else 1f, Motion.snappy(), label = "sink")
    Box(
        modifier
            .heightIn(min = if (big) 64.dp else 56.dp)
            .pressScale(source, 0.97f)
            .accentLit(CircleShape, Lumen.Accent.copy(alpha = .45f + .55f * on), on * sink)
            .clip(CircleShape)
            .clickable(source, ripple(color = Color.White), enabled = active, role = Role.Button) {
                haptics.performHapticFeedback(haptic); onClick()
            }
            // the dots carry no text: keep the label for TalkBack while busy (only then, or it is read twice)
            .semantics { if (busy) contentDescription = text }
            .padding(horizontal = if (big) 28.dp else 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(LocalContentColor provides Lumen.OnAccent) {
            AnimatedContent(
                busy,
                transitionSpec = {
                    (fadeIn(tween(180)) + scaleIn(Motion.lively(), initialScale = .9f)) togetherWith
                        (fadeOut(tween(120)) + scaleOut(tween(120), targetScale = .9f))
                },
                label = "busy",
            ) { b ->
                if (b) BusyDots(Lumen.OnAccent)
                else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (leading != null) LumenIcon(leading, 24.dp)
                    Text(text, style = if (big) t.buttonBig else t.button, color = Lumen.OnAccent)
                    if (trailing != null) LumenIcon(trailing, 20.dp)
                }
            }
        }
    }
}

/** A quiet text button ("Agora não", "Cancelar"). Its label dims to 70 % under the finger. */
@Composable
fun QuietButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, color: Color = Lumen.Ink2, content: @Composable RowScope.() -> Unit = {}) {
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val dim by animateFloatAsState(if (down) 0.7f else 1f, Motion.snappy(), label = "quiet")
    Row(
        modifier
            .heightIn(min = 48.dp)
            .pressScale(source)
            .clip(CircleShape)
            .clickable(source, ripple(), role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        content()
        Text(text, style = Elumem.type.label, color = color, modifier = Modifier.graphicsLayer { alpha = dim })
    }
}

/**
 * Three dots breathing in turn (read in the draw phase: no recomposition per frame). The stagger is a start
 * offset, not a delay, so all three keep the same period and stay in turn. Still, graded dots with animations off.
 */
@Composable
fun BusyDots(color: Color, modifier: Modifier = Modifier) {
    val tr = if (Elumem.reducedMotion) null else rememberInfiniteTransition(label = "dots")
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(3) { i ->
            val anim = tr?.animateFloat(
                0.3f, 1f,
                infiniteRepeatable(tween(560), RepeatMode.Reverse, initialStartOffset = StartOffset(i * 140)),
                label = "d$i",
            )
            Box(
                Modifier.size(7.dp)
                    .graphicsLayer { val a = anim?.value ?: (0.4f + 0.3f * i); val s = 0.8f + 0.2f * a; scaleX = s; scaleY = s; alpha = a }
                    .background(color, CircleShape),
            )
        }
    }
}

/** A small live dot that pulses (status lines, the recording pill). Still with animations off. */
@Composable
fun PulseDot(color: Color = Lumen.Accent, size: Dp = 6.dp, halo: Boolean = false, periodMs: Int = 1400, modifier: Modifier = Modifier) {
    val pulse = if (Elumem.reducedMotion) null else {
        rememberInfiniteTransition(label = "pulse").animateFloat(1f, 0.6f, infiniteRepeatable(tween(periodMs / 2), RepeatMode.Reverse), label = "p")
    }
    Box(
        modifier
            .size(size + if (halo) 6.dp else 0.dp)
            .then(if (halo) Modifier.background(color.copy(alpha = .18f), CircleShape) else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(size)
                .graphicsLayer { val p = pulse?.value ?: 1f; scaleX = p; scaleY = p; alpha = 0.5f + 0.5f * p }
                .background(color, CircleShape),
        )
    }
}

/** The lit accent sphere behind the composer's microphone. On dark its light and edge come from the lifted accent. */
fun Modifier.accentOrb(): Modifier {
    val light = if (Elumem.dark) lerp(Lumen.Accent, Color.White, .38f) else Color(0xFF9AA2FA)
    val edge = if (Elumem.dark) lerp(Lumen.Accent, Color.Black, .22f) else Color(0xFF3540CF)
    return this
        .accentLit(CircleShape)
        .background(sphereBrush(light, Lumen.Accent, edge, cx = .38f, cy = .28f, mid = .55f), CircleShape)
}

/**
 * A radial "lit sphere" gradient with the light at ([cx], [cy]) of the box. Equal inputs give an equal brush,
 * so a recomposition with the same colors does not rebuild the background's shader.
 */
fun sphereBrush(light: Color, body: Color, edge: Color, cx: Float = .36f, cy: Float = .30f, mid: Float = .6f): Brush =
    SphereBrush(light, body, edge, cx, cy, mid)

private data class SphereBrush(
    val light: Color,
    val body: Color,
    val edge: Color,
    val cx: Float,
    val cy: Float,
    val mid: Float,
) : ShaderBrush() {
    override fun createShader(size: Size): Shader = RadialGradientShader(
        center = Offset(size.width * cx, size.height * cy),
        radius = size.maxDimension * 0.78f,
        colors = listOf(light, body, edge),
        colorStops = listOf(0f, mid, 1f),
    )
}
