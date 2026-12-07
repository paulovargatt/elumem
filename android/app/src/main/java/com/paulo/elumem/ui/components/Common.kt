package com.paulo.elumem.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.paulo.elumem.R
import com.paulo.elumem.ui.brand.LocalMarkFrozenTime
import com.paulo.elumem.ui.theme.Elumem
import com.paulo.elumem.ui.theme.Lumen
import com.paulo.elumem.ui.theme.Motion
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * The "elumem" logotype (always the vector, never text: brand-spec §7). [reveal] draws it in left to right
 * with a small rise, the way the layers stack up. The vector is drawn in ink, tinted with [Lumen.Ink] so it
 * reads on the dark ground too.
 */
@Composable
fun ElumemWordmark(width: Dp, modifier: Modifier = Modifier, reveal: Boolean = false) {
    val frozen = LocalMarkFrozenTime.current != null
    val reduced = Elumem.reducedMotion
    val p = remember { Animatable(if (reveal && !frozen && !reduced) 0f else 1f) }
    LaunchedEffect(Unit) { if (p.value < 1f) p.animateTo(1f, tween(1100, delayMillis = 250, easing = CubicBezierEasing(.2f, .8f, .2f, 1f))) }
    Image(
        painterResource(R.drawable.ic_elumem_wordmark),
        contentDescription = "elumem",
        contentScale = ContentScale.FillWidth,
        colorFilter = ColorFilter.tint(Lumen.Ink),
        modifier = modifier
            .width(width)
            .height(width * (148f / 720f))
            .semantics { heading() }
            .graphicsLayer {
                translationY = (1f - p.value) * 8.dp.toPx()
                alpha = (p.value * 1.6f).coerceAtMost(1f)
            }
            .drawWithContent {
                val scope = this
                if (p.value >= 1f) scope.drawContent()
                else clipRect(right = size.width * p.value) { scope.drawContent() }
            },
    )
}

/**
 * A centred modal on glass: title, body, and two actions (the right one is the confirm). It settles in with a
 * small spring from 94 %, on top of the window's own fade.
 */
@Composable
fun GlassDialog(
    title: String,
    body: String,
    confirm: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    danger: Boolean = false,
    dismiss: String? = null,
) {
    val still = Elumem.reducedMotion || LocalMarkFrozenTime.current != null
    val grow = remember { Animatable(if (still) 1f else 0.94f) }
    LaunchedEffect(Unit) { if (grow.value < 1f) grow.animateTo(1f, Motion.lively()) }
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth()
                .graphicsLayer { scaleX = grow.value; scaleY = grow.value }
                .glass(RoundedCornerShape(28.dp), Lumen.Surface).padding(start = 24.dp, end = 16.dp, top = 24.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(title, style = Elumem.type.title.copy(fontSize = Elumem.type.title.fontSize * 0.9f), color = Lumen.Ink, modifier = Modifier.padding(end = 8.dp).semantics { heading() })
            Text(body, style = Elumem.type.body, color = Lumen.Ink2, modifier = Modifier.padding(end = 8.dp))
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                QuietButton(dismiss ?: androidx.compose.ui.res.stringResource(R.string.cancel), onDismiss)
                QuietButton(confirm, onConfirm, color = if (danger) Lumen.Danger else Lumen.Accent)
            }
        }
    }
}

/**
 * A loading placeholder bar with a slow light sweep ([Lumen.Shimmer]), clipped to its pill so the sweep never
 * shows square corners. With animations off it is a still bar. The sweep is read in the draw phase only.
 */
@Composable
fun SkeletonBar(width: Dp, height: Dp = 14.dp, modifier: Modifier = Modifier) {
    val sweep = if (Elumem.reducedMotion) null else {
        rememberInfiniteTransition(label = "sk").animateFloat(-1f, 2f, infiniteRepeatable(tween(1400, easing = LinearEasing), RepeatMode.Restart), label = "x")
    }
    Box(
        modifier.width(width).height(height).clip(RoundedCornerShape(height / 2)).background(Lumen.Chip)
            // the band is built once per size and mode (reading Lumen.Shimmer here keys the cache on the lamp);
            // each frame only moves it
            .drawWithCache {
                val w = size.width
                val band = Brush.horizontalGradient(
                    0f to Color.Transparent, 0.5f to Lumen.Shimmer, 1f to Color.Transparent,
                    startX = -w * .4f, endX = w * .4f,
                )
                onDrawWithContent {
                    drawContent()
                    val x = sweep?.value ?: return@onDrawWithContent
                    translate(left = w * x) {
                        drawRect(band, topLeft = Offset(-w * .4f, 0f), size = Size(w * .8f, size.height))
                    }
                }
            },
    )
}

/** Fades the content out under a floating bar: transparent above [from], opaque below [to] (px). */
fun Modifier.fadeTop(from: Float, to: Float): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, startY = from, endY = to), blendMode = BlendMode.DstIn)
    }

/** Fades the content out at the bottom edge over [px]. */
fun Modifier.fadeBottom(px: Float): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(Brush.verticalGradient(0f to Color.Black, 1f to Color.Transparent, startY = size.height - px, endY = size.height), blendMode = BlendMode.DstIn)
    }

/** Short dates for metadata lines ("10:24", "qua", "3 dez", "3 dez 2024"), in pt-BR. */
object Dates {
    private val pt = Locale.forLanguageTag("pt-BR")
    private val WEEK = arrayOf("dom", "seg", "ter", "qua", "qui", "sex", "sáb")
    private val MONTHS = arrayOf("jan", "fev", "mar", "abr", "mai", "jun", "jul", "ago", "set", "out", "nov", "dez")
    private val long = DateTimeFormatter.ofPattern("EEEE, d 'de' MMMM", pt)

    fun time(ms: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        Instant.ofEpochMilli(ms).atZone(zone).toLocalTime().let { "%d:%02d".format(it.hour, it.minute) }

    fun short(ms: Long, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): String {
        val d = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
        val days = ChronoUnit.DAYS.between(d, today)
        return when {
            days == 0L -> time(ms, zone)
            days in 1..6 -> WEEK[d.dayOfWeek.value % 7]
            d.year == today.year -> "${d.dayOfMonth} ${MONTHS[d.monthValue - 1]}"
            else -> "${d.dayOfMonth} ${MONTHS[d.monthValue - 1]} ${d.year}"
        }
    }

    /** "qua, 2 dez" (weekday and day) for the memory rows. */
    fun dayMonth(ms: Long, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): String {
        val d = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
        val days = ChronoUnit.DAYS.between(d, today)
        return when {
            days == 0L -> time(ms, zone)
            days in 1..6 -> "${WEEK[d.dayOfWeek.value % 7]}, ${d.dayOfMonth} ${MONTHS[d.monthValue - 1]}"
            d.year == today.year -> "${d.dayOfMonth} ${MONTHS[d.monthValue - 1]}"
            else -> "${d.dayOfMonth} ${MONTHS[d.monthValue - 1]} ${d.year}"
        }
    }

    /** "domingo, 6 de dezembro". */
    fun longDay(d: LocalDate): String = long.format(d)
}

/** A centered empty or blocking state: a living mark, a title and a body. */
@Composable
fun EmptyState(title: String, body: String, modifier: Modifier = Modifier, mark: @Composable () -> Unit, extra: @Composable () -> Unit = {}) {
    Column(modifier.padding(horizontal = 32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.padding(bottom = 16.dp)) { mark() }
        Text(title, style = Elumem.type.title, color = Lumen.Ink, textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() })
        Text(body, style = Elumem.type.body, color = Lumen.Ink2, textAlign = TextAlign.Center)
        extra()
    }
}
