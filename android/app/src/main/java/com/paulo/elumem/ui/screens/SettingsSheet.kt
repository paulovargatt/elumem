package com.paulo.elumem.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.paulo.elumem.R
import com.paulo.elumem.data.Account
import com.paulo.elumem.data.AppInfo
import com.paulo.elumem.ui.brand.ElumemMark
import com.paulo.elumem.ui.brand.MarkState
import com.paulo.elumem.ui.components.GlassDialog
import com.paulo.elumem.ui.components.LumenIcon
import com.paulo.elumem.senses.Senses
import com.paulo.elumem.ui.components.LumenIcons
import com.paulo.elumem.ui.components.accentLit
import com.paulo.elumem.ui.components.card
import com.paulo.elumem.ui.components.pressScale
import com.paulo.elumem.ui.theme.Elumem
import com.paulo.elumem.ui.theme.Lumen
import com.paulo.elumem.ui.theme.Motion

interface SettingsActions {
    fun notifications() {}
    fun reminders() {}
    /** The system's page where the person lets reminders ring at their minute. */
    fun exactAlarms() {}
    fun todos() {}
    fun pages() {}
    /** The switch of what the phone tells: the city it is in, its calendar's next days. */
    fun place() {}
    fun calendar() {}
    /** The switch of what the phone overhears on WhatsApp. */
    fun whatsapp() {}
    /** The privacy policy, the server's page, in the phone's browser. */
    fun privacy() {}
    fun signOut() {}
    fun dismiss() {}
}

/**
 * Ajustes as a bottom sheet over the conversation. On dark the sheet has the same ground as the chat, so the scrim
 * is deeper there: it is what sets the sheet apart. There is no theme switch here: the lamp in the chat is the one.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    account: Account?, app: AppInfo?, notificationsOn: Boolean, server: String, version: String, actions: SettingsActions, reminders: Int? = null,
    senses: Senses.Choice = Senses.Choice(), heard: Boolean = false, exact: Boolean = true,
) {
    ModalBottomSheet(
        onDismissRequest = actions::dismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = Lumen.Ground,
        contentColor = Lumen.Ink,
        scrimColor = Lumen.Shadow.copy(alpha = if (Elumem.dark) .56f else .32f),
        shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
        dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(36.dp, 4.dp).background(Lumen.Muted.copy(alpha = .35f), CircleShape)) },
    ) {
        SettingsContent(account, app, notificationsOn, server, version, actions, Modifier.navigationBarsPadding().verticalScroll(rememberScrollState()), reminders, senses, heard, exact)
    }
}

@Composable
fun SettingsContent(
    account: Account?, app: AppInfo?, notificationsOn: Boolean, server: String, version: String, actions: SettingsActions,
    modifier: Modifier = Modifier,
    /** How many reminders are pending, for the row that opens Lembretes; null: not known yet. */
    reminders: Int? = null,
    /** What the person lets the phone tell Elumem by itself. */
    senses: Senses.Choice = Senses.Choice(),
    /** Whether the phone overhears WhatsApp for Elumem. */
    heard: Boolean = false,
    /** Whether reminders ring at their minute; false: a row asks for the system's leave (Android 14+ denies it). */
    exact: Boolean = true,
) {
    var confirm by remember { mutableStateOf(false) }
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(stringResource(R.string.settings_title), style = Elumem.type.title, color = Lumen.Ink, modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp).semantics { heading() })
        // account
        Row(
            Modifier.fillMaxWidth().card(RoundedCornerShape(22.dp)).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.size(48.dp).accentLit(RoundedCornerShape(16.dp)), contentAlignment = Alignment.Center) {
                Text(account?.name?.firstOrNull()?.uppercase() ?: "·", style = Elumem.type.title, color = Lumen.OnAccent)
            }
            Column(Modifier.weight(1f)) {
                Text(account?.name.orEmpty(), style = Elumem.type.rowTitle, color = Lumen.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    listOfNotNull(account?.login?.let { "@$it" }, if (account?.admin == true) stringResource(R.string.settings_admin) else null).joinToString(" · "),
                    style = Elumem.type.meta, color = Lumen.Muted,
                )
            }
            ElumemMark(MarkState.Static, 32.dp)
        }
        Group {
            Usage(app)
            Divider()
            SettingRow(LumenIcons.Bell, stringResource(R.string.settings_notifications),
                stringResource(if (notificationsOn) R.string.settings_notifications_on else R.string.settings_notifications_off), actions::notifications,
                checked = notificationsOn) {
                Toggle(notificationsOn)
            }
            Divider()
            SettingRow(
                LumenIcons.Clock, stringResource(R.string.settings_reminders),
                when (reminders) {
                    null -> null
                    0 -> stringResource(R.string.settings_reminders_none)
                    else -> pluralStringResource(R.plurals.settings_reminders_count, reminders, reminders)
                },
                actions::reminders,
            ) { LumenIcon(LumenIcons.ChevronRight, 20.dp, Lumen.Muted) }
            if (!exact) {
                Divider()
                SettingRow(LumenIcons.Bell, stringResource(R.string.settings_exact), stringResource(R.string.settings_exact_hint), actions::exactAlarms) {
                    LumenIcon(LumenIcons.ChevronRight, 20.dp, Lumen.Muted)
                }
            }
            Divider()
            SettingRow(LumenIcons.Check, stringResource(R.string.settings_todos), stringResource(R.string.settings_todos_hint), actions::todos) {
                LumenIcon(LumenIcons.ChevronRight, 20.dp, Lumen.Muted)
            }
            Divider()
            SettingRow(LumenIcons.File, stringResource(R.string.settings_pages), stringResource(R.string.settings_pages_hint), actions::pages) {
                LumenIcon(LumenIcons.ChevronRight, 20.dp, Lumen.Muted)
            }
            Divider()
            SettingRow(LumenIcons.Server, stringResource(R.string.settings_server), server.removePrefix("https://").removePrefix("http://"), null)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(stringResource(R.string.settings_senses), style = Elumem.type.meta, color = Lumen.Muted, modifier = Modifier.padding(horizontal = 8.dp).semantics { heading() })
            Group {
                SettingRow(LumenIcons.Globe, stringResource(R.string.settings_place), stringResource(R.string.settings_place_hint), actions::place, checked = senses.place) { Toggle(senses.place) }
                Divider()
                SettingRow(LumenIcons.Calendar, stringResource(R.string.settings_calendar), stringResource(R.string.settings_calendar_hint), actions::calendar, checked = senses.calendar) { Toggle(senses.calendar) }
                Divider()
                SettingRow(LumenIcons.Message, stringResource(R.string.settings_heard), stringResource(R.string.settings_heard_hint), actions::whatsapp, checked = heard) { Toggle(heard) }
            }
        }
        Group {
            SettingRow(LumenIcons.File, stringResource(R.string.settings_privacy), null, actions::privacy) {
                LumenIcon(LumenIcons.ChevronRight, 20.dp, Lumen.Muted)
            }
            Divider()
            SettingRow(LumenIcons.LogOut, stringResource(R.string.settings_signout), null, { confirm = true }, tint = Lumen.Danger)
        }
        Text(stringResource(R.string.settings_version, version), style = Elumem.type.meta, color = Lumen.Muted, modifier = Modifier.align(Alignment.CenterHorizontally))
    }
    if (confirm) GlassDialog(
        stringResource(R.string.settings_signout_title), stringResource(R.string.settings_signout_body),
        stringResource(R.string.settings_signout), onConfirm = { confirm = false; actions.signOut() }, onDismiss = { confirm = false }, danger = true,
    )
}

/** Only an indicator: the whole row is the switch (one target, one tick, one TalkBack stop). */
@Composable
private fun Toggle(on: Boolean) = Switch(
    on, null,
    colors = SwitchDefaults.colors(checkedTrackColor = Lumen.Accent, checkedThumbColor = Lumen.OnAccent, uncheckedTrackColor = Lumen.Chip, uncheckedBorderColor = Lumen.Hairline, uncheckedThumbColor = Lumen.Muted),
)

@Composable
private fun Group(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().card(RoundedCornerShape(22.dp)).clip(RoundedCornerShape(22.dp)), content = content)
}

@Composable
private fun Divider() = Box(Modifier.padding(start = 64.dp).fillMaxWidth().height(1.dp).background(Lumen.Divider))

@Composable
private fun Usage(app: AppInfo?) {
    val pct = app?.quotaPct
    val shown by animateFloatAsState(((pct ?: 0) / 100f).coerceIn(0f, 1f), tween(900, easing = Motion.Emphasized), label = "usage")
    val color = when {
        app?.blocked == true || (pct ?: 0) >= 100 -> Lumen.Danger
        // amber has no token: lifted on dark like the rest of the palette
        (pct ?: 0) >= 80 -> if (Elumem.dark) Color(0xFFF2AE55) else Color(0xFFDB8A1F)
        else -> Lumen.Accent
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(40.dp).background(Lumen.Chip, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) { LumenIcon(LumenIcons.Gauge, 20.dp, Lumen.Ink2) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.settings_usage), style = Elumem.type.rowTitle, color = Lumen.Ink, modifier = Modifier.weight(1f))
                Text(
                    when {
                        app == null -> stringResource(R.string.settings_usage_unknown)
                        pct == null -> stringResource(R.string.settings_usage_unlimited)
                        else -> stringResource(R.string.settings_usage_value, pct)
                    },
                    style = Elumem.type.meta, color = if (pct != null && pct >= 80) color else Lumen.Muted,
                )
            }
            if (pct != null) Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(Lumen.Chip)) {
                Box(Modifier.fillMaxWidth(shown).height(8.dp).background(color, CircleShape))
            }
        }
    }
}

/**
 * A row of a settings group. Pressable rows squeeze a little and tick under the finger. With [checked] the row is
 * a switch: it toggles as a whole and ticks on or off.
 */
@Composable
private fun SettingRow(
    icon: ImageVector, title: String, value: String?, onClick: (() -> Unit)?, tint: Color = Lumen.Ink2, checked: Boolean? = null,
    trailing: @Composable () -> Unit = {},
) {
    val haptics = LocalHapticFeedback.current
    val source = remember { MutableInteractionSource() }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp)
            .then(
                when {
                    onClick == null -> Modifier
                    checked != null -> Modifier.pressScale(source, 0.98f).toggleable(checked, source, ripple(), role = Role.Switch) { on ->
                        haptics.performHapticFeedback(if (on) HapticFeedbackType.ToggleOn else HapticFeedbackType.ToggleOff); onClick()
                    }
                    else -> Modifier.pressScale(source, 0.98f).clickable(source, ripple(), role = Role.Button) {
                        haptics.performHapticFeedback(HapticFeedbackType.ContextClick); onClick()
                    }
                },
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(40.dp).background(if (tint == Lumen.Danger) Lumen.DangerSoft else Lumen.Chip, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
            LumenIcon(icon, 20.dp, tint)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = Elumem.type.rowTitle, color = if (tint == Lumen.Danger) Lumen.Danger else Lumen.Ink)
            if (value != null) Text(value, style = Elumem.type.meta, color = Lumen.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        trailing()
    }
}

