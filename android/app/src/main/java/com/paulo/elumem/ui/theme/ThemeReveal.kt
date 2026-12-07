package com.paulo.elumem.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.drawable.ColorDrawable
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.paulo.elumem.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.hypot
import kotlin.math.max

/**
 * Switches light and dark the way a lamp does: the frame on screen is frozen, the new mode is painted under it,
 * and a circle of the new mode grows from the lamp until it fills the window (darkness spreads from the bulb when
 * it goes off, light when it comes on). One recomposition, then only a clip animates, so it stays smooth even
 * over a long conversation. With animations off it is a short fade instead.
 */
@Stable
class ThemeReveal internal constructor(
    private val capture: suspend () -> ImageBitmap?,
    private val scope: CoroutineScope,
    private val ctx: Context,
    private val reduced: Boolean,
) {
    internal var shot by mutableStateOf<ImageBitmap?>(null)
        private set
    internal var origin by mutableStateOf(Offset.Zero)
        private set
    internal var fade by mutableStateOf(false)
        private set
    internal val progress = Animatable(0f)
    private var job: Job? = null
    private var generation = 0

    /** True while the switch animates. */
    val running: Boolean get() = shot != null

    /**
     * Switches to the other mode, revealing it from [from] (window coordinates, px): the lamp's centre.
     * A tap during the animation starts over from what is on screen, so quick taps never get lost.
     */
    fun toggle(from: Offset) {
        job?.cancel()
        val mine = ++generation
        job = scope.launch {
            try {
                // the layer holds the frame as drawn, a running reveal included: the new run starts from it
                val img = runCatching { capture() }.getOrNull()
                // the capture first: drawn with the old origin and progress it still matches the screen, so a frame
                // while snapTo waits for the cancelled animation shows nothing new; origin and mode then change together
                shot = img
                progress.snapTo(0f)
                origin = from
                fade = reduced
                LumenMode.set(ctx, !LumenMode.dark)
                if (img != null) {
                    progress.animateTo(1f, if (reduced) tween(220) else tween(560, easing = RevealEasing))
                }
            } finally {
                // a cancelled run must not clear the frame of the run that replaced it
                if (generation == mine) shot = null
            }
        }
    }

    private companion object {
        /** quick off the bulb, long settle at the edges */
        val RevealEasing = CubicBezierEasing(.32f, 0f, .12f, 1f)
    }
}

/** The switch of the app's window (null in tests and previews: the lamp then just flips the mode). */
val LocalThemeReveal = staticCompositionLocalOf<ThemeReveal?> { null }

/**
 * Hosts [ThemeReveal] over the whole window: put it once, right inside [ElumemTheme], around the main activity's
 * app. It also keeps that window in step with the mode (not the share sheet's, which floats over other apps).
 */
@Composable
fun ThemeRevealHost(content: @Composable () -> Unit) = ThemeRevealHost(null, content)

/**
 * [capture]: tests only, the frozen frame handed over instead of the layer's own capture, which only a phone's
 * GPU gives (so the overlay's drawing runs on the JVM too).
 */
@Composable
internal fun ThemeRevealHost(capture: (suspend () -> ImageBitmap?)?, content: @Composable () -> Unit) {
    WindowFollowsMode(LumenMode.dark)
    val layer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current.applicationContext
    val reduced = Elumem.reducedMotion
    val reveal = remember(layer, reduced, capture) { ThemeReveal(capture ?: { layer.toImageBitmap() }, scope, ctx, reduced) }
    // measured here, not while drawing: inside layer.record the scope's own density resolves to itself, and
    // a toPx() there never returns (StackOverflowError on the first frame of the circle, app 0.2.0)
    val rim = with(LocalDensity.current) { 2.dp.toPx() }
    Box(
        Modifier.fillMaxSize().drawWithContent {
            // the overlay is recorded too, so a capture is exactly what is on screen
            layer.record {
                this@drawWithContent.drawContent()
                drawRevealOverlay(reveal, rim)
            }
            drawLayer(layer)
        },
    ) {
        CompositionLocalProvider(LocalThemeReveal provides reveal, content = content)
    }
}

/**
 * The frozen frame of the old mode over the new one: faded out, or cut by the growing circle with a rim [rim] px
 * wide. Called inside layer.record: nothing here may read the scope's density (no toPx, no dp).
 */
private fun DrawScope.drawRevealOverlay(reveal: ThemeReveal, rim: Float) {
    val img = reveal.shot ?: return
    val p = reveal.progress.value
    if (reveal.fade) {
        drawImage(img, alpha = 1f - p)
        return
    }
    val o = reveal.origin
    val far = max(max(hypot(o.x, o.y), hypot(size.width - o.x, o.y)), max(hypot(o.x, size.height - o.y), hypot(size.width - o.x, size.height - o.y)))
    val r = far * p
    val hole = Path().apply { addOval(Rect(o, r)) }
    clipPath(hole, ClipOp.Difference) { drawImage(img) }
    // a thin rim of light on the moving edge, fading as it travels
    if (r > 0f) drawCircle(Lumen.Accent, r, o, alpha = .45f * (1f - p), style = Stroke(rim))
}

/**
 * Bar icons dark on light and light on dark, the window behind Compose in the ground color (seen while the
 * keyboard slides), and on Android 13+ the next launch's splash on the same ground, so a dark chat never
 * opens with a white flash.
 */
@Composable
private fun WindowFollowsMode(dark: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return
    val ground = (if (dark) Lumen.Dark else Lumen.Light).ground.toArgb()
    LaunchedEffect(dark) {
        var c = view.context
        while (c is ContextWrapper && c !is Activity) c = c.baseContext
        val activity = c as? Activity ?: return@LaunchedEffect
        val window = activity.window
        WindowCompat.getInsetsController(window, view).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
        window.setBackgroundDrawable(ColorDrawable(ground))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runCatching { activity.splashScreen.setSplashScreenTheme(if (dark) R.style.Theme_Elumem_Splash_Dark else 0) }
        }
    }
}
