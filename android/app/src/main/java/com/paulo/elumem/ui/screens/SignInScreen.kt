package com.paulo.elumem.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.insert
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.paulo.elumem.BuildConfig
import com.paulo.elumem.R
import com.paulo.elumem.data.Api
import com.paulo.elumem.data.Redeem
import com.paulo.elumem.data.Session
import com.paulo.elumem.ui.brand.ElumemMark
import com.paulo.elumem.ui.brand.LocalMarkFrozenTime
import com.paulo.elumem.ui.brand.MarkState
import com.paulo.elumem.ui.components.ElumemWordmark
import com.paulo.elumem.ui.components.LumenIcon
import com.paulo.elumem.ui.components.LumenIcons
import com.paulo.elumem.ui.components.PrimaryButton
import com.paulo.elumem.ui.components.QuietButton
import com.paulo.elumem.ui.components.glass
import com.paulo.elumem.ui.components.glassChip
import com.paulo.elumem.ui.theme.Elumem
import com.paulo.elumem.ui.theme.Lumen
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** Keeps A–Z and 0–9 (upper-cased), at most 8: paste "k7p2-9xqm" and get K7P29XQM. */
internal val CodeInput = InputTransformation {
    val clean = buildString {
        for (c in asCharSequence()) {
            val u = c.uppercaseChar()
            if (u in 'A'..'Z' || u in '0'..'9') append(u)
        }
    }.take(8)
    if (clean != asCharSequence().toString()) replace(0, length, clean)
}

/** Shows XXXX-XXXX: the dash is display-only, never typed. */
internal val CodeOutput = OutputTransformation { if (length > 4) insert(4, "-") }

/**
 * Entrar: the living mark, the logotype and the access-code card. Long-press the mark to reveal the
 * development "Servidor" field. [redeem] is injectable for tests.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SignInScreen(
    modifier: Modifier = Modifier,
    initialCode: String = "",
    initialError: String? = null,
    redeem: (suspend (String) -> Redeem)? = null,
) {
    val ctx = LocalContext.current
    val doRedeem: suspend (String) -> Redeem = redeem ?: { c -> Api.redeem(ctx.applicationContext, c) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val focus = LocalFocusManager.current
    val code = rememberTextFieldState(initialCode)
    var error by rememberSaveable { mutableStateOf(initialError) }
    var busy by remember { mutableStateOf(false) }
    var devServer by rememberSaveable { mutableStateOf(false) }
    val shake = remember { Animatable(0f) }
    val tooShort = stringResource(R.string.signin_code_short)
    val imeOpen = WindowInsets.isImeVisible

    fun submit() {
        if (busy) return
        val c = code.text.toString()
        if (c.length != 8) {
            error = tooShort
            haptics.performHapticFeedback(HapticFeedbackType.Reject)
            scope.launch { shakeIt(shake) }
            return
        }
        busy = true
        error = null
        scope.launch {
            when (val r = doRedeem(c)) {
                is Redeem.Ok -> { haptics.performHapticFeedback(HapticFeedbackType.Confirm); focus.clearFocus() }
                is Redeem.Fail -> {
                    error = r.message
                    haptics.performHapticFeedback(HapticFeedbackType.Reject)
                    shakeIt(shake)
                }
            }
            busy = false
        }
    }

    Column(
        modifier.fillMaxSize().background(Lumen.Ground).statusBarsPadding().navigationBarsPadding().imePadding(),
    ) {
        // the hero shrinks to fit when the keyboard takes the bottom of the screen
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            val natural = 470f
            val fit = min(1f, maxHeight.value / natural).coerceAtLeast(0.42f)
            val s by animateFloatAsState(fit, spring(stiffness = Spring.StiffnessMediumLow), label = "hero")
            Column(
                Modifier.requiredSize(412.dp, natural.dp).graphicsLayer { scaleX = s; scaleY = s },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Stage(
                    busy = busy,
                    // the server field exists in debug builds only: in a release, the code and the session
                    // go nowhere but BuildConfig.SERVER
                    onLongPress = {
                        if (BuildConfig.DEBUG) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            devServer = !devServer
                        }
                    },
                )
                Spacer(Modifier.height(16.dp))
                ElumemWordmark(164.dp, reveal = true)
                Spacer(Modifier.height(14.dp))
                AnimatedVisibility(!imeOpen, enter = fadeIn(), exit = fadeOut()) {
                    Text(
                        stringResource(R.string.signin_tagline),
                        style = Elumem.type.lead,
                        color = Lumen.Ink2,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.widthIn(max = 300.dp),
                    )
                }
            }
        }
        Column(
            Modifier
                .padding(horizontal = 12.dp)
                .padding(bottom = 20.dp)
                .fillMaxWidth()
                .offset { IntOffset((shake.value * 10.dp.toPx()).roundToInt(), 0) }
                .glass(RoundedCornerShape(32.dp))
                .padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
        ) {
            AnimatedVisibility(devServer, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
                ServerField()
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.signin_code_label), style = Elumem.type.label, color = Lumen.Ink, modifier = Modifier.padding(horizontal = 4.dp))
                CodeField(code, error != null, onSubmit = ::submit, onEdit = { error = null })
                val help = error ?: stringResource(R.string.signin_code_help)
                Text(
                    help,
                    style = Elumem.type.meta.copy(fontWeight = Elumem.type.caption.fontWeight),
                    color = if (error != null) Lumen.Danger else Lumen.Muted,
                    modifier = Modifier.padding(horizontal = 4.dp).semantics {
                        liveRegion = LiveRegionMode.Polite
                        if (error != null) error(help)
                    },
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                PrimaryButton(
                    stringResource(R.string.signin_enter), ::submit, Modifier.fillMaxWidth(),
                    trailing = LumenIcons.ArrowRight, busy = busy,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    LumenIcon(LumenIcons.Key, 16.dp, Lumen.Muted)
                    Text(stringResource(R.string.signin_hint), style = Elumem.type.caption, color = Lumen.Muted)
                }
            }
        }
    }
}

private suspend fun shakeIt(a: Animatable<Float, *>) {
    for (x in listOf(1f, -0.8f, 0.6f, -0.4f, 0.2f, 0f)) a.animateTo(x, tween(55))
}

/** The orb stage: two hairline orbits, the breathing halo, the mark and two frosted satellites in slow orbit. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Stage(busy: Boolean, onLongPress: () -> Unit) {
    val frozen = LocalMarkFrozenTime.current
    val reduced = Elumem.reducedMotion
    val tr = rememberInfiniteTransition(label = "stage")
    val halo by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(2500), RepeatMode.Reverse), label = "halo")
    val orbit by tr.animateFloat(0f, 1f, infiniteRepeatable(tween(90_000, easing = LinearEasing)), label = "orbit")
    val h = if (frozen != null || reduced) 0.5f else halo
    val o = if (frozen != null || reduced) 0f else orbit
    Box(Modifier.size(412.dp, 328.dp), contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(312.dp).drawBehind {
                val c = center
                drawCircle(Lumen.Accent.copy(alpha = .12f), size.minDimension / 2f, c, style = Stroke(1.dp.toPx()))
                drawCircle(Lumen.Accent.copy(alpha = .18f), 122.dp.toPx(), c, style = Stroke(1.dp.toPx()))
                val hs = 0.94f + 0.10f * h
                drawCircle(
                    Brush.radialGradient(
                        0f to Lumen.Accent.copy(alpha = .26f), .45f to Lumen.Accent.copy(alpha = .08f), .7f to Color.Transparent,
                        center = c, radius = 130.dp.toPx() * hs,
                    ),
                    130.dp.toPx() * hs, c, alpha = 0.7f + 0.3f * h,
                )
            },
        )
        Box(
            Modifier
                .size(176.dp)
                .semantics { contentDescription = "Elumem" }
                .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onLongClick = onLongPress, onClick = {}),
            contentAlignment = Alignment.Center,
        ) {
            ElumemMark(if (busy) MarkState.Thinking else MarkState.Idle, 150.dp, Modifier.offset(y = (-4).dp))
        }
        Satellite(LumenIcons.Layers, 156f, 193.4f + 360f * o)
        Satellite(LumenIcons.Mic, 122f, 29.5f - 360f * o * 1.6f)
    }
}

@Composable
private fun Satellite(icon: androidx.compose.ui.graphics.vector.ImageVector, radius: Float, deg: Float) {
    val a = deg / 180f * PI.toFloat()
    Box(
        Modifier
            .offset(x = (radius * cos(a)).dp, y = (radius * sin(a)).dp)
            .size(40.dp)
            .glassChip(CircleShape),
        contentAlignment = Alignment.Center,
    ) { LumenIcon(icon, 20.dp, Lumen.Accent) }
}

@Composable
private fun CodeField(state: TextFieldState, error: Boolean, onSubmit: () -> Unit, onEdit: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val accent = if (error) Lumen.Danger else Lumen.Accent
    val ring by animateFloatAsState(if (focused || error) 1f else 0f, label = "ring")
    // Editing clears the error; the first run (the initial text) is not an edit.
    var seen by remember { mutableStateOf(state.text.toString()) }
    LaunchedEffect(state.text) {
        val now = state.text.toString()
        if (now != seen) { seen = now; onEdit() }
    }
    val cd = stringResource(R.string.signin_code_label)
    BasicTextField(
        state = state,
        inputTransformation = CodeInput,
        outputTransformation = CodeOutput,
        lineLimits = TextFieldLineLimits.SingleLine,
        textStyle = Elumem.type.code.copy(color = Lumen.Ink, textAlign = TextAlign.Center),
        cursorBrush = SolidColor(Lumen.Accent),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false,
            keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Go,
        ),
        onKeyboardAction = { onSubmit() },
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .drawBehind {
                if (ring > 0f) {
                    val r = 20.dp.toPx() + 4.dp.toPx()
                    drawRoundRect(
                        accent.copy(alpha = .14f * ring),
                        topLeft = Offset(-4.dp.toPx(), -4.dp.toPx()),
                        size = androidx.compose.ui.geometry.Size(size.width + 8.dp.toPx(), size.height + 8.dp.toPx()),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r),
                    )
                }
            }
            .background(Lumen.Surface, RoundedCornerShape(20.dp))
            .border(1.5.dp, if (focused || error) accent else Lumen.Hairline, RoundedCornerShape(20.dp))
            .onFocus { focused = it }
            .semantics { contentDescription = cd },
        decorator = { inner ->
            Box(Modifier.padding(horizontal = 16.dp, vertical = 16.dp), contentAlignment = Alignment.Center) {
                if (state.text.isEmpty()) {
                    Text("XXXX-XXXX", style = Elumem.type.code.copy(textAlign = TextAlign.Center), color = Lumen.Muted.copy(alpha = .35f), modifier = Modifier.fillMaxWidth())
                }
                inner()
            }
        },
    )
}

private fun Modifier.onFocus(set: (Boolean) -> Unit) = onFocusChanged { set(it.isFocused) }

/** The development server field (hidden by default). */
@Composable
private fun ServerField() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val state = rememberTextFieldState()
    var note by remember { mutableStateOf<String?>(null) }
    var bad by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { state.setTextAndPlaceCursorAtEnd(Session.server(ctx)) }
    val saved = stringResource(R.string.signin_server_saved)
    val invalid = stringResource(R.string.signin_server_invalid)
    val label = stringResource(R.string.signin_server_label)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = Elumem.type.label, color = Lumen.Ink, modifier = Modifier.padding(horizontal = 4.dp))
        BasicTextField(
            state = state,
            lineLimits = TextFieldLineLimits.SingleLine,
            textStyle = Elumem.type.body.copy(color = Lumen.Ink),
            cursorBrush = SolidColor(Lumen.Accent),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp)
                .background(Lumen.Surface, RoundedCornerShape(16.dp))
                .border(1.dp, Lumen.Hairline, RoundedCornerShape(16.dp))
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .semantics { contentDescription = label },
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                note ?: stringResource(R.string.signin_server_help),
                style = Elumem.type.meta, color = if (bad) Lumen.Danger else Lumen.Muted,
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
            )
            QuietButton(stringResource(R.string.signin_server_save), {
                val url = state.text.toString().trim().trimEnd('/')
                if (!url.startsWith("http://") && !url.startsWith("https://")) { bad = true; note = invalid }
                else scope.launch { Session.setServer(ctx, url); bad = false; note = saved }
            }, color = Lumen.Accent)
        }
    }
}

