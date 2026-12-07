package com.paulo.elumem.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.paulo.elumem.R
import com.paulo.elumem.data.Reminder
import com.paulo.elumem.ui.brand.ElumemMark
import com.paulo.elumem.ui.brand.MarkState
import com.paulo.elumem.ui.components.Dates
import com.paulo.elumem.ui.components.EmptyState
import com.paulo.elumem.ui.components.GlassDialog
import com.paulo.elumem.ui.components.LumenIcon
import com.paulo.elumem.ui.components.LumenIcons
import com.paulo.elumem.ui.components.RoundButton
import com.paulo.elumem.ui.components.SkeletonBar
import com.paulo.elumem.ui.components.card
import com.paulo.elumem.ui.theme.Elumem
import com.paulo.elumem.ui.theme.Lumen
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

interface RemindersActions {
    fun back() {}
    fun cancel(id: Long) {}
}

private val WEEK = arrayOf("dom", "seg", "ter", "qua", "qui", "sex", "sáb")
private val MONTHS = arrayOf("jan", "fev", "mar", "abr", "mai", "jun", "jul", "ago", "set", "out", "nov", "dez")

/**
 * When a reminder is due, for its row, in pt-BR: "hoje, 14:30", "amanhã, 9:00", "qua, 9:00" within the week,
 * then "12 jan, 9:00" and, in another year, "12 jan 2028, 9:00".
 */
internal fun reminderWhen(due: Long, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): String {
    val d = Instant.ofEpochMilli(due).atZone(zone).toLocalDate()
    val days = ChronoUnit.DAYS.between(today, d)
    val day = when {
        days == 0L -> "hoje"
        days == 1L -> "amanhã"
        days in 2..6 -> WEEK[d.dayOfWeek.value % 7]
        d.year == today.year -> "${d.dayOfMonth} ${MONTHS[d.monthValue - 1]}"
        else -> "${d.dayOfMonth} ${MONTHS[d.monthValue - 1]} ${d.year}"
    }
    return "$day, ${Dates.time(due, zone)}"
}

/**
 * Lembretes: what is pending, each with its time and a way to cancel it. Reminders are made in the conversation,
 * not here. [reminders] null: not fetched yet. [offline]: the server wasn't reached, and the list is the one the
 * phone kept.
 */
@Composable
fun RemindersScreen(
    reminders: List<Reminder>?,
    offline: Boolean,
    actions: RemindersActions,
    modifier: Modifier = Modifier,
    today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
) {
    var asking by remember { mutableStateOf<Reminder?>(null) }
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Column(modifier.fillMaxSize().background(Lumen.Ground).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 8.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            RoundButton(LumenIcons.ArrowLeft, stringResource(R.string.cd_back_chat), actions::back)
            Text(stringResource(R.string.reminders_title), style = Elumem.type.title, color = Lumen.Ink, modifier = Modifier.weight(1f).semantics { heading() })
        }
        if (offline) {
            Text(
                stringResource(if (reminders == null) R.string.reminders_offline_none else R.string.reminders_offline),
                style = Elumem.type.caption, color = Lumen.Muted, modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
            )
        }
        when {
            reminders == null && offline -> {}
            reminders == null -> RemindersSkeleton()
            reminders.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(stringResource(R.string.reminders_empty_title), stringResource(R.string.reminders_empty_body), mark = { ElumemMark(MarkState.Idle, 120.dp) })
            }
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp + nav),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(reminders, key = { it.id }) { r -> ReminderRow(r, today, zone) { asking = r } }
            }
        }
    }
    val r = asking
    if (r != null) {
        GlassDialog(
            stringResource(R.string.reminders_cancel_title), r.text, stringResource(R.string.reminders_cancel),
            onConfirm = { asking = null; actions.cancel(r.id) }, onDismiss = { asking = null },
            danger = true, dismiss = stringResource(R.string.reminders_keep),
        )
    }
}

/** One reminder: what it says, when, how it repeats, and the bin that cancels it (after asking). */
@Composable
private fun ReminderRow(r: Reminder, today: LocalDate, zone: ZoneId, onCancel: () -> Unit) {
    val wake = r.mode != "say"
    val every = when (r.every) {
        "day" -> R.string.reminders_every_day
        "weekday" -> R.string.reminders_every_weekday
        "week" -> R.string.reminders_every_week
        "month" -> R.string.reminders_every_month
        "year" -> R.string.reminders_every_year
        else -> null
    }
    val meta = listOfNotNull(
        reminderWhen(r.due, today, zone),
        if (every != null) stringResource(every) else null,
        // not told as it is: at that time Elumem itself comes back to it, in its own words
        if (wake) stringResource(R.string.reminders_wake) else null,
    ).joinToString(" · ")
    Row(
        Modifier.fillMaxWidth().card(RoundedCornerShape(22.dp)).padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).background(Lumen.Chip, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
            LumenIcon(if (wake) LumenIcons.Message else LumenIcons.Bell, 20.dp, Lumen.Ink2)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(r.text, style = Elumem.type.rowTitle, color = Lumen.Ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(meta, style = Elumem.type.meta, color = Lumen.Muted)
        }
        RoundButton(LumenIcons.Trash, stringResource(R.string.reminders_cancel), onCancel, iconSize = 20.dp)
    }
}

@Composable
private fun RemindersSkeleton() {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (w in listOf(220, 180, 240)) {
            Column(Modifier.fillMaxWidth().card(RoundedCornerShape(22.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SkeletonBar(w.dp)
                SkeletonBar(96.dp, 10.dp)
            }
        }
    }
}
