package com.paulo.elumem.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.paulo.elumem.R
import com.paulo.elumem.data.Page
import com.paulo.elumem.ui.brand.ElumemMark
import com.paulo.elumem.ui.brand.MarkState
import com.paulo.elumem.ui.components.EmptyState
import com.paulo.elumem.ui.components.GlassDialog
import com.paulo.elumem.ui.components.LumenIcon
import com.paulo.elumem.ui.components.LumenIcons
import com.paulo.elumem.ui.components.RoundButton
import com.paulo.elumem.ui.components.SkeletonBar
import com.paulo.elumem.ui.components.card
import com.paulo.elumem.ui.theme.Elumem
import com.paulo.elumem.ui.theme.Lumen
import java.time.LocalDate
import java.time.ZoneId

interface PagesActions {
    fun back() {}
    fun open(page: Page) {}
    fun delete(name: String) {}
}

/**
 * Páginas: what Elumem wrote for the user to look at, the newest first; a tap opens one, the bin deletes it (after
 * asking). Pages are made in the conversation, not here. [pages] null: not fetched yet. [offline]: the server
 * wasn't reached.
 */
@Composable
fun PagesScreen(
    pages: List<Page>?,
    offline: Boolean,
    actions: PagesActions,
    modifier: Modifier = Modifier,
    today: LocalDate = LocalDate.now(),
    zone: ZoneId = ZoneId.systemDefault(),
) {
    var asking by remember { mutableStateOf<Page?>(null) }
    val nav = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Column(modifier.fillMaxSize().background(Lumen.Ground).statusBarsPadding()) {
        Row(Modifier.fillMaxWidth().height(64.dp).padding(start = 8.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            RoundButton(LumenIcons.ArrowLeft, stringResource(R.string.cd_back_chat), actions::back)
            Text(stringResource(R.string.pages_title), style = Elumem.type.title, color = Lumen.Ink, modifier = Modifier.weight(1f).semantics { heading() })
        }
        if (offline) {
            Text(
                stringResource(R.string.pages_offline), style = Elumem.type.caption, color = Lumen.Muted,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 12.dp),
            )
        }
        when {
            pages == null && offline -> {}
            pages == null -> PagesSkeleton()
            pages.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                EmptyState(stringResource(R.string.pages_empty_title), stringResource(R.string.pages_empty_body), mark = { ElumemMark(MarkState.Idle, 120.dp) })
            }
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 20.dp + nav),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                items(pages, key = { it.name }) { p -> PageRow(p, today, zone, onOpen = { actions.open(p) }, onDelete = { asking = p }) }
            }
        }
    }
    val p = asking
    if (p != null) {
        GlassDialog(
            stringResource(R.string.pages_delete_title), p.title, stringResource(R.string.pages_delete),
            onConfirm = { asking = null; actions.delete(p.name) }, onDismiss = { asking = null },
            danger = true, dismiss = stringResource(R.string.pages_keep),
        )
    }
}

/** One page: its title and when it was written; the row opens it, the bin deletes it. */
@Composable
private fun PageRow(p: Page, today: LocalDate, zone: ZoneId, onOpen: () -> Unit, onDelete: () -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    Row(
        Modifier.fillMaxWidth().card(shape).clip(shape)
            .clickable(role = Role.Button, onClickLabel = stringResource(R.string.page_open), onClick = onOpen)
            .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).background(Lumen.AccentSoft, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
            LumenIcon(LumenIcons.File, 20.dp, Lumen.Accent)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(p.title, style = Elumem.type.rowTitle, color = Lumen.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(reminderWhen(p.at, today, zone), style = Elumem.type.meta, color = Lumen.Muted)
        }
        RoundButton(LumenIcons.Trash, stringResource(R.string.pages_delete), onDelete, iconSize = 20.dp)
    }
}

@Composable
private fun PagesSkeleton() {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (w in listOf(200, 240, 160)) {
            Column(Modifier.fillMaxWidth().card(RoundedCornerShape(22.dp)).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SkeletonBar(w.dp)
                SkeletonBar(96.dp, 10.dp)
            }
        }
    }
}
