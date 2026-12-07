package com.paulo.elumem.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import coil3.compose.AsyncImage
import com.paulo.elumem.R
import com.paulo.elumem.ui.components.LumenIcons
import com.paulo.elumem.ui.components.RoundButton
import com.paulo.elumem.ui.components.RoundStyle
import com.paulo.elumem.ui.theme.Elumem
import com.paulo.elumem.ui.theme.Motion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.sign

private const val MAX_ZOOM = 4f
private const val TAP_ZOOM = 2.5f

/** The live transform of the viewer. Read only in draw lambdas, so a gesture repaints without recomposing. */
@Stable
private class ViewerState {
    var scale by mutableFloatStateOf(1f)
    var offset by mutableStateOf(Offset.Zero)
    /** Vertical drag at 1x, toward dismissing. */
    var drag by mutableFloatStateOf(0f)
    var armed = false
    var closing = false
    var job: Job? = null
}

/**
 * An image of the conversation, full screen on black: pinch to zoom (1x to 4x) and pan, double tap to zoom in at
 * the finger (or back out), and at 1x a swipe down or up to put it away: the image follows the finger, the black
 * thins out with the distance, a haptic tick marks the point of no return. [model] is what Coil loads.
 */
@Composable
fun ImageViewer(model: Any, description: String?, onDismiss: () -> Unit) {
    val reduced = Elumem.reducedMotion
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val st = remember { ViewerState() }
    val enter = remember { Animatable(0f) }
    val threshold = with(LocalDensity.current) { 120.dp.toPx() }
    LaunchedEffect(Unit) { enter.animateTo(1f, tween(if (reduced) 150 else 260, easing = Motion.EmphasizedDecelerate)) }

    val close: () -> Unit = {
        if (!st.closing) {
            st.closing = true
            st.job?.cancel()
            scope.launch {
                enter.animateTo(0f, tween(160, easing = Motion.EmphasizedAccelerate))
                onDismiss()
            }
        }
    }

    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        // The black is drawn here (it fades with the drag); the window's own dim would stay put.
        val view = LocalView.current
        SideEffect { (view.parent as? DialogWindowProvider)?.window?.setDimAmount(0f) }

        Box(
            Modifier
                .fillMaxSize()
                .drawBehind { drawRect(Color.Black, alpha = enter.value * (1f - 0.8f * dragFraction(st.drag, threshold))) }
                .pointerInput(Unit) {
                    detectTapGestures(onDoubleTap = { p ->
                        if (st.closing) return@detectTapGestures
                        if (st.scale > 1.01f) {
                            scope.settle(st, 1f, Offset.Zero, Motion.gentle())
                        } else {
                            // Zoom in keeping the tapped point under the finger.
                            val c = p - Offset(size.width / 2f, size.height / 2f)
                            scope.settle(st, TAP_ZOOM, clampOffset(c - c * TAP_ZOOM, TAP_ZOOM, size), Motion.gentle())
                        }
                    })
                }
                .pointerInput(Unit) {
                    val slop = viewConfiguration.touchSlop
                    awaitEachGesture {
                        // A press a child already took (the close button) stays the child's.
                        awaitFirstDown(requireUnconsumed = true)
                        if (st.closing) return@awaitEachGesture
                        val half = Offset(size.width / 2f, size.height / 2f)
                        var mode = 0 // 0 undecided, 1 drag to dismiss, 2 zoom and pan
                        var moved = false
                        var travel = Offset.Zero
                        var zoomAcc = 1f
                        while (true) {
                            val event = awaitPointerEvent()
                            val down = event.changes.count { it.pressed }
                            if (down == 0 || event.changes.any { it.isConsumed }) break
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            if (!moved) {
                                // Nothing moves (or is consumed) until the gesture is past the touch slop: a tap's
                                // jitter stays a tap, so the double tap and a running settle are left alone.
                                travel += pan
                                zoomAcc *= zoom
                                if (down < 2 && travel.getDistance() < slop && abs(1f - zoomAcc) < 0.02f) continue
                                moved = true
                                st.job?.cancel()
                            }
                            // Zoomed in or two fingers: the image moves. At 1x with one finger: a drag toward dismissing.
                            if (down > 1 || st.scale > 1.01f) mode = 2 else if (mode == 0) mode = 1
                            if (mode == 1) {
                                st.drag += pan.y
                                val past = abs(st.drag) > threshold
                                if (past && !st.armed) haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                                st.armed = past
                            } else {
                                val c = event.calculateCentroid() - half
                                val s0 = st.scale
                                val s1 = (s0 * zoom).coerceIn(1f, MAX_ZOOM)
                                st.scale = s1
                                st.offset = clampOffset(c - (c - st.offset) * (s1 / s0) + pan, s1, size)
                            }
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                        if (mode == 1 && st.armed) {
                            // Past the threshold: the image leaves the way it was going, then the dialog closes.
                            st.armed = false
                            st.closing = true
                            val to = sign(st.drag) * size.height
                            val from = st.drag
                            scope.launch {
                                animate(from, to, animationSpec = tween(180, easing = Motion.EmphasizedAccelerate)) { v, _ -> st.drag = v }
                                onDismiss()
                            }
                        } else if (moved) {
                            st.armed = false
                            val s = if (st.scale < 1.01f) 1f else st.scale
                            scope.settle(st, s, if (s == 1f) Offset.Zero else clampOffset(st.offset, s, size), Motion.gentle())
                        }
                    }
                },
        ) {
            AsyncImage(
                model, description, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().graphicsLayer {
                    val e = enter.value
                    val pop = if (reduced) 1f else 0.92f + 0.08f * e
                    val away = 1f - 0.12f * dragFraction(st.drag, threshold)
                    scaleX = st.scale * pop * away
                    scaleY = scaleX
                    translationX = st.offset.x
                    translationY = st.offset.y + st.drag
                    alpha = e
                },
            )
            RoundButton(
                LumenIcons.Close, stringResource(R.string.close), close,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(12.dp)
                    .graphicsLayer { alpha = enter.value * (1f - dragFraction(st.drag, threshold)) },
                style = RoundStyle.Glass,
            )
        }
    }
}

/** 0 at rest, 1 once the drag is well past the threshold. */
private fun dragFraction(drag: Float, threshold: Float): Float = (abs(drag) / (threshold * 2.5f)).coerceAtMost(1f)

/** Keeps a zoomed image covering its box: at [scale] it may move (scale - 1) / 2 of the box each way. */
private fun clampOffset(o: Offset, scale: Float, box: IntSize): Offset {
    val mx = (scale - 1f) * box.width / 2f
    val my = (scale - 1f) * box.height / 2f
    return Offset(o.x.coerceIn(-mx, mx), o.y.coerceIn(-my, my))
}

/** Springs the transform to [scale] and [offset], and any dismiss drag back to rest. */
private fun CoroutineScope.settle(st: ViewerState, scale: Float, offset: Offset, spec: AnimationSpec<Float>) {
    st.job?.cancel()
    val s0 = st.scale
    val o0 = st.offset
    val d0 = st.drag
    st.job = launch {
        animate(0f, 1f, animationSpec = spec) { f, _ ->
            st.scale = s0 + (scale - s0) * f
            st.offset = Offset(o0.x + (offset.x - o0.x) * f, o0.y + (offset.y - o0.y) * f)
            st.drag = d0 * (1f - f)
        }
    }
}
