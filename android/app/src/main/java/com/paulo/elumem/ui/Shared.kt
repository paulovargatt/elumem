package com.paulo.elumem.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect

/** The shared-transition scopes of the current navigation destination (null outside the NavHost: tests). */
val LocalSharedScope = compositionLocalOf<SharedTransitionScope?> { null }
val LocalDestinationScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/** Shared element keys between Conversa and Gravando. */
object SharedKeys {
    const val REC_HERO = "rec-hero"
    const val REC_TITLE = "rec-title"
}

@OptIn(ExperimentalSharedTransitionApi::class)
private val heroSpring = BoundsTransform { _: Rect, _: Rect -> spring(Spring.DampingRatioLowBouncy, Spring.StiffnessMediumLow) }

/** Morphs this element's bounds into the element with the same [key] on the other screen (a no-op outside the NavHost). */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedHero(key: String): Modifier {
    val shared = LocalSharedScope.current ?: return this
    val dest = LocalDestinationScope.current ?: return this
    return with(shared) {
        this@sharedHero.sharedBounds(
            rememberSharedContentState(key),
            animatedVisibilityScope = dest,
            boundsTransform = heroSpring,
            resizeMode = SharedTransitionScope.ResizeMode.RemeasureToBounds,
        )
    }
}
