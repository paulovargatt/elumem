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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.paulo.elumem.R
import com.paulo.elumem.data.Todo
import com.paulo.elumem.ui.brand.ElumemMark
import com.paulo.elumem.ui.brand.MarkState
import com.paulo.elumem.ui.components.EmptyState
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

interface TodosActions {
    fun back() {}
    fun done(id: Long) {}
}

private val WEEK = arrayOf("dom", "seg", "ter", "qua", "qui", "sex", "sáb")
private val MONTHS = arrayOf("jan", "fev", "mar", "abr", "mai", "jun", "jul", "ago", "set", "out", "nov", "dez")

/**
 * The day an item is due by ([due] as the server keeps it, YYYY-MM-DD), for its row, in pt-BR: "até hoje", "até
 * amanhã", "até sex" within the week, then "até 12 jan"; one whose day passed: "era para 5 dez". null: no day, or
 * not a date.
 */
internal fun todoDue(due: String, today: LocalDate = LocalDate.now()): String? {
    val d = runCatching { LocalDate.parse(due) }.getOrNull() ?: return null
    val days = ChronoUnit.DAYS.between(today, d)
    val day = if (d.year == today.year) "${d.dayOfMonth} ${MONTHS[d.monthValue - 1]}" else "${d.dayOfMonth} ${MONTHS[d.monthValue - 1]} ${d.year}"
    return when {
        days < 0L -> "era para $day"
        days == 0L -> "até hoje"
        days == 1L -> "até amanhã"
        days in 2..6 -> "até ${WEEK[d.dayOfWeek.value % 7]}"
        else -> "até $day"
    }
}

/** Since when an item waits ([made] in ms), for its row: "anotada hoje", "anotada ontem", "anotada há 6 dias". */
internal fun todoSince(made: Long, today: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): String {
    val days = ChronoUnit.DAYS.between(Instant.ofEpochMilli(made).atZone(zone).toLocalDate(), today)
    return when {
        days <= 0L -> "anotada hoje"
        days == 1L -> "anotada ontem"
        else -> "anotada há $days dias"
    }
}

/**
 * Pendências: what the person needs to do and gave no time to, the oldest first, each with a tick that takes it
 * off. Elumem keeps the list from the conversation; nothing is typed here. [todos] null: not fetched yet.
 * [offline]: the server wasn't reached.
 */
@Composable
fun TodosScreen(
    todos: List<Todo>?,
    offline: Boolean,
    actions: TodosActions,
    modifier: Modifier = Modifier,
    today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
) {
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Column(modifier.fillMaxSize().background(Lumen.Ground).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 8.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            RoundButton(LumenIcons.ArrowLeft, stringResource(R.string.cd_back_chat), actions::back)
            Text(stringResource(R.string.todos_title), style = Elumem.type.title, color = Lumen.Ink, modifier = Modifier.weight(1f).semantics { heading() })
        }
        if (offline) {
            Text(
                stringResource(R.string.todos_offline), style = Elumem.type.caption, color = Lumen.Muted,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
            )
        }
        when {
            todos == null && offline -> {}
            todos == null -> TodosSkeleton()
            todos.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(stringResource(R.string.todos_empty_title), stringResource(R.string.todos_empty_body), mark = { ElumemMark(MarkState.Idle, 120.dp) })
            }
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp + nav),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(todos, key = { it.id }) { t -> TodoRow(t, today, zone) { actions.done(t.id) } }
            }
        }
    }
}

/** One item: what there is to do, the day it is due by and since when it waits, and the tick that takes it off. */
@Composable
private fun TodoRow(t: Todo, today: LocalDate, zone: ZoneId, onDone: () -> Unit) {
    val due = todoDue(t.due, today)
    val late = due != null && due.startsWith("era")
    Row(
        Modifier.fillMaxWidth().card(RoundedCornerShape(22.dp)).padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).background(Lumen.Chip, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
            LumenIcon(if (due != null) LumenIcons.Calendar else LumenIcons.Target, 20.dp, Lumen.Ink2)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(t.text, style = Elumem.type.rowTitle, color = Lumen.Ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (due != null) Text(due, style = Elumem.type.meta, color = if (late) Lumen.Accent else Lumen.Ink2)
                if (due != null) Text("·", style = Elumem.type.meta, color = Lumen.Muted)
                Text(todoSince(t.made, today, zone), style = Elumem.type.meta, color = Lumen.Muted)
            }
        }
        RoundButton(LumenIcons.Check, stringResource(R.string.todos_done), onDone, iconSize = 20.dp)
    }
}

@Composable
private fun TodosSkeleton() {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (w in listOf(220, 180, 240)) {
            Column(Modifier.fillMaxWidth().card(RoundedCornerShape(22.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SkeletonBar(w.dp)
                SkeletonBar(96.dp, 10.dp)
            }
        }
    }
}
