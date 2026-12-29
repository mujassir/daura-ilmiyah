package com.mujassir.daura.feature.quiz

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.provider.CalendarContract.Events
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.DauraCard
import com.mujassir.daura.core.design.DauraScreen
import com.mujassir.daura.core.design.Links
import com.mujassir.daura.core.design.LoadingState
import kotlinx.coroutines.launch

/** Whether reminders can show, and in the right minute. */
internal enum class MayRemind { Yes, Late, No }

@Composable
internal fun rememberMayRemind(reminders: QuizReminders): MayRemind {
    fun look() = if (!reminders.allowed) MayRemind.No else if (!reminders.exact) MayRemind.Late else MayRemind.Yes
    var may by remember(reminders) { mutableStateOf(look()) }
    // The phone's settings may have changed meanwhile.
    LifecycleResumeEffect(reminders) { may = look(); onPauseOrDispose {} }
    return may
}

@Composable
internal fun MayRemindNote(may: MayRemind) {
    if (may == MayRemind.Yes) return
    val context = LocalContext.current
    Note(if (may == MayRemind.No) "Notifications are turned off for Daura, so no reminder can show." else "Reminders may come a few minutes early or late.", Modifier.padding(top = 8.dp))
    TextButton({ context.open(if (may == MayRemind.No) notificationSettings(context) else alarmSettings(context)) }) { Text(if (may == MayRemind.No) "Open Settings" else "Allow exact times") }
}

private fun Context.open(intent: Intent) { try { startActivity(intent) } catch (_: ActivityNotFoundException) { runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) } } }
private fun notificationSettings(context: Context) = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
/** Never needed before Android 12: exact times are always allowed there. */
@SuppressLint("InlinedApi")
private fun alarmSettings(context: Context) = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.fromParts("package", context.packageName, null))

/** The event as the person's own calendar app shows it before it is saved. No permission is needed for that. */
internal fun calendarEvent(round: RemindedRound, minutes: Long, joining: String) = Intent(Intent.ACTION_INSERT, Events.CONTENT_URI).putExtra(Events.TITLE, round.title)
    .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, round.startsAt).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, round.startsAt + minutes * RemindedRound.MINUTE)
    .putExtra(Events.DESCRIPTION, "Joining opens at $joining. Nobody can join after the quiz starts.\n${Links.to(Links.QUIZ)}")

/** When to be reminded of a round. [isStep]: the last step of registering. */
@Composable
internal fun RemindersScreen(round: String, isStep: Boolean, onDone: () -> Unit, model: QuizModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val times = rememberTimes(model.quiz.clock)
    val reminders = model.reminders
    val kept by reminders.choices.collectAsStateWithLifecycle()
    val now by rememberQuizNow(model.quiz.clock)
    val target = state.next?.target(round)
    var hour by rememberSaveable { mutableStateOf(kept.hour) }
    var ten by rememberSaveable { mutableStateOf(kept.ten) }
    var joining by rememberSaveable { mutableStateOf(kept.joining) }
    var sound by rememberSaveable { mutableStateOf(kept.sound) }
    var calendar by rememberSaveable { mutableStateOf(false) }
    var isBlocked by rememberSaveable { mutableStateOf(false) }
    var isLate by rememberSaveable { mutableStateOf(false) }

    val leave = {
        if (calendar && target != null) context.open(calendarEvent(target.reminded(state.next!!.name), ((state.next?.round?.length ?: 0) / RemindedRound.MINUTE + 1).coerceAtLeast(10), times.time(target.joinOpensAt)))
        onDone()
    }
    val save = {
        if (target != null) scope.launch {
            val choices = ReminderChoices(hour, ten, joining, sound)
            reminders.set(target.reminded(state.next!!.name), choices)
            reminders.follow(state.next)
            // They are kept also when Android does not let them show yet.
            if (!choices.any) leave() else if (!reminders.allowed) isBlocked = true else if (!reminders.exact) isLate = true else leave()
        }
        Unit
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { save() }

    DauraScreen("Reminders", onDone) { padding ->
        if (target == null) return@DauraScreen if (state.next == null) LoadingState("One moment…") else LaunchedEffect(Unit) { onDone() }
        Page(padding, end = { MainButton("Save reminders") { if (hour || ten || joining) ask.launch(Manifest.permission.POST_NOTIFICATIONS) else save() } }) {
            if (isStep) Steps(3)
            BigTitle("When should we remind you?")
            Note("Be here when joining opens. Nobody can join after the quiz starts.")
            DauraCard {
                CardTitle(times.comingDay(target.startsAt), Modifier.padding(bottom = 4.dp))
                Choice("1 hour before", target.startsAt - RemindedRound.HOUR, now, times, hour) { hour = it }
                Line()
                Choice("10 minutes before", target.startsAt - 10 * RemindedRound.MINUTE, now, times, ten) { ten = it }
                Line()
                Choice("When joining opens", target.joinOpensAt, now, times, joining) { joining = it }
                Line()
                Choice("Add to my calendar", "With a link to the quiz", calendar) { calendar = it }
                Line()
                Choice("With sound", "Off sends a silent notification", sound, hour || ten || joining) { sound = it }
            }
            // As a step it asks for the permission first.
            MayRemindNote(if (!isStep && reminders.rounds.collectAsStateWithLifecycle().value.any { it.id == round }) rememberMayRemind(reminders) else MayRemind.Yes)
        }
    }

    if (isBlocked) AlertDialog(
        { isBlocked = false; leave() }, title = { Text("Notifications are off") },
        text = { Text("Your reminders are saved, but they cannot show until you allow notifications for Daura in Settings.") },
        confirmButton = { TextButton({ isBlocked = false; leave(); context.open(notificationSettings(context)) }) { Text("Open Settings") } },
        dismissButton = { TextButton({ isBlocked = false; leave() }) { Text("Not Now") } },
    )
    if (isLate) AlertDialog(
        { isLate = false; leave() }, title = { Text("On the minute") },
        text = { Text("Your reminders are set. For them to come exactly on time, allow Daura to set alarms. Without that they may come a few minutes early or late, and nobody can join after the quiz starts.") },
        confirmButton = { TextButton({ isLate = false; leave(); context.open(alarmSettings(context)) }) { Text("Open Settings") } },
        dismissButton = { TextButton({ isLate = false; leave() }) { Text("Not Now") } },
    )
}

@Composable private fun Line() = HorizontalDivider(color = Daura.colors.line)

@Composable
private fun Choice(title: String, at: Long, now: Long, times: QuizTimes, on: Boolean, onChange: (Boolean) -> Unit) =
    Choice(title, times.time(at) + if (at <= now) ", already past" else "", on, at > now, onChange)

@Composable
private fun Choice(title: String, text: String, on: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) = Row(
    Modifier.fillMaxWidth().toggleable(on, enabled, Role.Checkbox, onValueChange = onChange).heightIn(min = 56.dp).padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = if (enabled) Daura.colors.ink else Daura.colors.muted)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted)
    }
    Checkbox(on, null, enabled = enabled)
}
