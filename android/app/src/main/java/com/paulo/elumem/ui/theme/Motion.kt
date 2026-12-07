package com.paulo.elumem.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring

/**
 * The motion of direction B, one vocabulary for every screen. Springs for anything the finger touches (they keep
 * velocity when interrupted), eased tweens only for things that just happen. Check [Elumem.reducedMotion] before
 * running anything decorative.
 */
object Motion {
    /** Material 3 emphasized: things that arrive. */
    val Emphasized: Easing = CubicBezierEasing(.2f, 0f, 0f, 1f)
    val EmphasizedDecelerate: Easing = CubicBezierEasing(.05f, .7f, .1f, 1f)
    val EmphasizedAccelerate: Easing = CubicBezierEasing(.3f, 0f, .8f, .15f)

    /** Rows, cards and sheets settling into place: no visible bounce. */
    fun <T> gentle(): SpringSpec<T> = spring(dampingRatio = 0.9f, stiffness = 420f)

    /** Pressed things springing back, icons swapping: one small overshoot. */
    fun <T> lively(): SpringSpec<T> = spring(dampingRatio = 0.62f, stiffness = 520f)

    /** Quick state flips (toggles, chevrons, counters). */
    fun <T> snappy(): SpringSpec<T> = spring(dampingRatio = 0.85f, stiffness = 1100f)

    /** A hanging thing swinging back to rest (the lamp). */
    fun <T> pendulum(): SpringSpec<T> = spring(dampingRatio = 0.28f, stiffness = 220f)

    /** Delay between rows that enter together (a block of memory opening), capped by [STAGGER_MAX]. */
    const val STAGGER_MS = 28
    const val STAGGER_MAX = 8
}
