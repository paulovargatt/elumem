package com.paulo.elumem.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.paulo.elumem.R
import com.paulo.elumem.data.Offer
import com.paulo.elumem.offers.Offers
import com.paulo.elumem.ui.components.BusyDots
import com.paulo.elumem.ui.components.LumenIcon
import com.paulo.elumem.ui.components.LumenIcons
import com.paulo.elumem.ui.components.RoundButton
import com.paulo.elumem.ui.components.glass
import com.paulo.elumem.ui.components.pressScale
import com.paulo.elumem.ui.theme.Elumem
import com.paulo.elumem.ui.theme.Lumen

/** What the person can do with what Elumem offers to schedule. */
interface OfferActions {
    /** A tap on time [n] of the offer [id]; [done] is called once it is answered, or the server wasn't reached. */
    fun takeOffer(id: Long, n: Int, done: () -> Unit) {}
    /** "Agora não". */
    fun refuseOffer(id: Long) {}
}

/** No more than this many cards stand above the composer; the others come as these are answered. */
private const val SHOWN = 2

/**
 * What Elumem offers to schedule, above the composer: a card each, with what it would schedule, a button per time
 * it proposes and a way to say no. Nothing is typed: a tap does it.
 */
@Composable
internal fun OfferCards(offers: List<Offer>, actions: OfferActions, modifier: Modifier = Modifier, now: Long = System.currentTimeMillis()) {
    // the cards keep their last content while they fold away (offers is already empty during the exit)
    val last = remember { arrayOf(emptyList<Offer>()) }
    if (offers.isNotEmpty()) last[0] = offers
    val shown = last[0].take(SHOWN)
    // unclipped: a card's soft shadow reaches past its own bounds
    AnimatedVisibility(offers.isNotEmpty(), enter = expandVertically(clip = false) + fadeIn(), exit = shrinkVertically(clip = false) + fadeOut(), modifier = modifier) {
        Column(Modifier.padding(bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            shown.forEach { key(it.id) { OfferCard(it, actions, now) } }
        }
    }
}

@Composable
private fun OfferCard(offer: Offer, actions: OfferActions, now: Long) {
    val ctx = LocalContext.current
    // the time being told to the server: its button waits, the others rest
    var taking by remember(offer.id) { mutableStateOf<Int?>(null) }
    val detail = remember(offer) { Offers.detail(ctx, offer) }
    val icon = when (offer.kind) {
        "event" -> LumenIcons.Calendar
        "alarm" -> LumenIcons.Clock
        else -> LumenIcons.Bell
    }
    Column(
        Modifier.fillMaxWidth().glass(RoundedCornerShape(24.dp)).padding(start = 16.dp, top = 8.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.padding(top = 8.dp).size(40.dp).background(Lumen.AccentSoft, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                LumenIcon(icon, 20.dp, Lumen.Accent)
            }
            Column(Modifier.weight(1f).padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(Offers.title(offer.kind)), style = Elumem.type.meta, color = Lumen.Accent)
                Text(offer.text, style = Elumem.type.rowTitle, color = Lumen.Ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (detail.isNotEmpty()) Text(detail, style = Elumem.type.caption, color = Lumen.Ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            RoundButton(LumenIcons.Close, stringResource(R.string.offer_no), { actions.refuseOffer(offer.id) }, Modifier.padding(end = 4.dp), iconSize = 18.dp)
        }
        Row(Modifier.fillMaxWidth().padding(end = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            offer.options.take(2).forEachIndexed { i, option ->
                TimePill(
                    Offers.label(ctx, offer, option, now), primary = i == 0, busy = taking == option.n, enabled = taking == null,
                ) {
                    taking = option.n
                    actions.takeOffer(offer.id, option.n) { taking = null }
                }
            }
        }
    }
}

/** One time's button: the first is the one Elumem thinks best, and looks it. */
@Composable
private fun RowScope.TimePill(label: String, primary: Boolean, busy: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val haptics = LocalHapticFeedback.current
    val ink = if (primary) Lumen.OnAccent else Lumen.Accent
    Box(
        Modifier.weight(1f).heightIn(min = 48.dp).pressScale(source, 0.97f)
            .background(if (primary) Lumen.Accent else Lumen.AccentSoft, CircleShape)
            .clip(CircleShape)
            .clickable(source, ripple(), enabled = enabled, role = Role.Button, onClickLabel = stringResource(R.string.offer_pick, label)) {
                haptics.performHapticFeedback(HapticFeedbackType.Confirm); onClick()
            }
            .graphicsLayer { alpha = if (enabled || busy) 1f else 0.5f }
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (busy) BusyDots(ink) else Text(label, style = Elumem.type.label, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
