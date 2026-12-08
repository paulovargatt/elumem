package com.paulo.elumem.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned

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

/**
 * Where the welcome story lands on the chat under it (in root pixels): the top bar's mark and the composer. null
 * until measured; the story then fades that part instead of flying it there.
 */
@Stable
class IntroAnchors {
    var mark by mutableStateOf<Rect?>(null)
    var composer by mutableStateOf<Rect?>(null)
}

/** The anchors while the welcome story is up (null otherwise: nothing is measured). */
val LocalIntroAnchors = staticCompositionLocalOf<IntroAnchors?> { null }

/** Tells the welcome story where this element is, through [set] (a no-op while no story is up). */
fun Modifier.introAnchor(set: IntroAnchors.(Rect) -> Unit): Modifier = composed {
    val anchors = LocalIntroAnchors.current
    if (anchors == null) Modifier else Modifier.onGloballyPositioned { anchors.set(it.boundsInRoot()) }
}
