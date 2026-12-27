package com.mujassir.daura.feature.prayer

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mujassir.daura.core.data.place.Place
import com.mujassir.daura.core.data.prayer.PrayerMoment
import com.mujassir.daura.core.data.prayer.PrayerTimes
import com.mujassir.daura.core.data.prayer.SalahAlertPlan
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.DauraScreen
import com.mujassir.daura.core.design.SettingsGroup
import com.mujassir.daura.core.design.rememberHaptics
import java.time.ZoneId

/** The switch, and under it the way to the iqamah times while it is on. Turning it on for the first time opens them. */
@Composable
fun ColumnScope.SalahAlertRows(title: String, times: String, reminders: Reminders, onOpen: () -> Unit) {
    val state by reminders.state.collectAsStateWithLifecycle()
    val plan by reminders.plan.collectAsStateWithLifecycle()
    ReminderSwitch(title, reminders, onFirst = onOpen)
    if (!state.on) return
    HorizontalDivider(Modifier.padding(start = 64.dp), color = Daura.colors.line)
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).heightIn(min = 56.dp).padding(start = 64.dp, end = 16.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(times, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = Daura.colors.ink)
            Text(
                if (!plan.usesIqamah) "Alert at the salah time only" else if (plan.isUsual) "15 min after, Maghrib 5" else "Your own times",
                style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted,
            )
        }
        Chevron()
    }
}

/** When to be alerted, and the minutes between each salah time and its iqamah. */
@Composable
fun SalahAlertScreen(onBack: () -> Unit, model: PrayerControls = hiltViewModel()) {
    val place by model.place.collectAsStateWithLifecycle()
    SalahAlertScreen(onBack, place, model.reminders)
}

@Composable
internal fun SalahAlertScreen(onBack: () -> Unit, place: Place?, reminders: Reminders) {
    val state by reminders.state.collectAsStateWithLifecycle()
    val plan by reminders.plan.collectAsStateWithLifecycle()
    val haptics = rememberHaptics()
    LaunchedEffect(reminders) { reminders.seen() }
    val on = state.on
    val usesIqamah = on && plan.usesIqamah
    DauraScreen("Salah alert", onBack) { padding ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(horizontal = 16.dp).padding(top = 4.dp, bottom = 24.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            SettingsGroup { ReminderSwitch("Salah alert", reminders) }
            Column {
                SettingsTitle("Alert me at")
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) { // all as high as one with two lines
                    SalahAlertPlan.Moment.entries.forEachIndexed { index, one ->
                        SegmentedButton(
                            one == plan.moment, { haptics.tick(); reminders.change { it.copy(moment = one) } }, SegmentedButtonDefaults.itemShape(index, SalahAlertPlan.Moment.entries.size),
                            Modifier.heightIn(min = 48.dp).fillMaxHeight(), enabled = on, icon = {},
                        ) { Text(one.title, textAlign = TextAlign.Center, maxLines = 2) }
                    }
                }
            }
            place?.let { IqamahTimes(it, plan, usesIqamah) { edit -> haptics.tick(); reminders.change(edit) } }
            SettingsGroup(footer = "In your notifications and on the Lock Screen, a bar fills from the salah time to iqamah.") {
                Row(
                    Modifier.fillMaxWidth().toggleable(plan.progress, usesIqamah, Role.Switch) { yes -> reminders.change { it.copy(progress = yes) } }
                        .alpha(if (usesIqamah) 1f else FADED).heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
                    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
                ) {
                    Text("Progress bar until iqamah", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = Daura.colors.ink)
                    Switch(plan.progress, null, enabled = usesIqamah)
                }
            }
            TextButton({ reminders.change { it.reset() } }, Modifier.align(Alignment.CenterHorizontally), enabled = usesIqamah && !plan.isUsual) { Text("Reset to 15 min, Maghrib 5") }
        }
    }
}

private const val FADED = 0.45f

@Composable
private fun IqamahTimes(place: Place, plan: SalahAlertPlan, enabled: Boolean, onChange: ((SalahAlertPlan) -> SalahAlertPlan) -> Unit) {
    val now = rememberSeconds()
    val zone = ZoneId.systemDefault()
    val today by remember(now, zone) { derivedStateOf { now.value.atZone(zone).toLocalDate() } }
    val times = remember(today, place, zone) { PrayerTimes.on(today, place, zone).filter { it.kind.isPrayer } }
    val format = rememberTimeFormat()
    SettingsGroup(
        footer = if (place.isEstimate) "Times shown are for ${place.name}, from your time zone. Use your location on the Prayer screen for the times where you are."
        else "Iqamah moves with the salah time each day. Times shown are for today in ${place.name.ifEmpty { "your location" }}.",
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp), Arrangement.spacedBy(8.dp)) {
            Text("Minutes after salah time", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.labelMedium, color = Daura.colors.muted)
            Text("Iqamah", style = MaterialTheme.typography.labelMedium, color = Daura.colors.muted)
        }
        times.forEachIndexed { index, prayer ->
            if (index > 0) HorizontalDivider(Modifier.padding(start = 16.dp), color = Daura.colors.line)
            IqamahRow(prayer, plan, enabled, format) { minutes -> onChange { it.with(prayer.kind, minutes) } }
        }
    }
}

@Composable
private fun IqamahRow(prayer: PrayerMoment, plan: SalahAlertPlan, enabled: Boolean, format: TimeFormat, onSet: (Int) -> Unit) {
    val minutes = plan.minutes(prayer.kind)
    val name = prayer.kind.title
    val salah: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier.semantics(mergeDescendants = true) {}) {
            Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold, color = Daura.colors.ink)
            Text(format.time(prayer.at), style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"), color = Daura.colors.muted)
        }
    }
    val change: @Composable () -> Unit = {
        Row(Modifier.background(Daura.colors.canvas, MaterialTheme.shapes.medium), verticalAlignment = Alignment.CenterVertically) {
            val colors = IconButtonDefaults.iconButtonColors(contentColor = Daura.colors.green)
            IconButton({ onSet(minutes - SalahAlertPlan.STEP) }, enabled = enabled && minutes > 0, colors = colors) { Icon(Icons.Rounded.Remove, "$name iqamah, 5 minutes earlier") }
            Text(
                "+$minutes", Modifier.widthIn(min = 36.dp).semantics { contentDescription = "$minutes minutes after $name" }, textAlign = TextAlign.Center, maxLines = 1,
                style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.SemiBold, color = Daura.colors.ink,
            )
            IconButton({ onSet(minutes + SalahAlertPlan.STEP) }, enabled = enabled && minutes < SalahAlertPlan.LONGEST, colors = colors) { Icon(Icons.Rounded.Add, "$name iqamah, 5 minutes later") }
        }
    }
    val iqamah: @Composable () -> Unit = {
        val at = format.time(plan.iqamah(prayer))
        Text(
            at, Modifier.widthIn(min = 80.dp).semantics { contentDescription = "Iqamah at $at" }, textAlign = TextAlign.End, maxLines = 1,
            style = MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.Bold, color = Daura.colors.green,
        )
    }
    BoxWithConstraints(Modifier.fillMaxWidth().alpha(if (enabled) 1f else FADED).padding(horizontal = 16.dp, vertical = 8.dp)) {
        // A small phone or large text: the name above, the rest below.
        if (largeText || maxWidth < 304.dp) Column(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
            salah(Modifier)
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { change(); iqamah() }
        } else Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) { salah(Modifier.weight(1f)); change(); iqamah() }
    }
}
