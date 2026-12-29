package com.mujassir.daura.feature.tazkiyah

import android.Manifest
import android.content.Intent
import android.provider.Settings as SystemSettings
import android.text.format.DateFormat
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mujassir.daura.core.design.ConfirmDialog
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.SettingsGroup
import com.mujassir.daura.feature.tazkiyah.ReviewReminders.Often
import com.mujassir.daura.feature.tazkiyah.TazkiyahModel.Companion.today
import com.mujassir.daura.feature.tazkiyah.TazkiyahRecord.Mark
import com.mujassir.daura.feature.tazkiyah.TazkiyahRecord.Right
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** "Today", or "Tue 5 Jan". */
internal fun dayName(day: String): String = LocalDate.parse(day).let { if (it == today()) "Today" else DateTimeFormatter.ofPattern("EEE d MMM", Locale.getDefault()).format(it) }

/** Asks before something that cannot be taken back. */
@Composable
internal fun rememberConfirm(title: String, text: String, confirm: String, onConfirm: () -> Unit): () -> Unit {
    var asks by rememberSaveable { mutableStateOf(false) }
    if (asks) ConfirmDialog(title, text, confirm, onConfirm, { asks = false })
    return { asks = true }
}

/** Asks Android to let notifications show, then says whether they can. */
@Composable
private fun rememberAllow(reminders: ReviewReminders, onAnswer: (Boolean) -> Unit): () -> Unit {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onAnswer(reminders.allowed) }
    return { if (reminders.allowed) onAnswer(true) else ask.launch(Manifest.permission.POST_NOTIFICATIONS) }
}

@Composable
private fun rememberOpenSettings(): () -> Unit {
    val context = LocalContext.current
    return { context.startActivity(Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(SystemSettings.EXTRA_APP_PACKAGE, context.packageName)) }
}

// A plan

@Composable
internal fun PlanScreen(id: String, onBack: () -> Unit, model: TazkiyahModel = hiltViewModel()) = TazkiyahPage("My Plan", onBack, model) { book, record ->
    val entry = book.entry(id) ?: return@TazkiyahPage
    val plan = record.plans[id]
    val day = today()
    Meaning(entry.title, Modifier.padding(horizontal = 16.dp, vertical = 8.dp), MaterialTheme.typography.titleLarge)
    if (plan == null) {
        SettingsGroup {
            Padded { Text("A plan has the steps of repentance, a private note, a good habit and a day to look at it again. Use only what helps you.") }
            Line()
            ActionRow("Start a Plan") { model.change { it.start(id, day) } }
        }
        return@TazkiyahPage DraftNote(book)
    }
    if (plan.isDue(day)) SettingsGroup {
        Padded {
            Text("Time to look at this again", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Daura.colors.goldDeep)
            Text("How has it been? Change anything below, then choose the next day.", style = MaterialTheme.typography.bodyMedium)
        }
    }
    SettingsGroup("Today", "Only for you to see how it goes. It is not a score.") {
        val mark = plan.days[day.toString()]
        TickRow(mark == Mark.Kept, onTap = { model.change { it.mark(id, Mark.Kept, day) } }) { Text("I kept away from it") }
        TickRow(mark == Mark.Slipped, Icons.AutoMirrored.Rounded.Undo, { model.change { it.mark(id, Mark.Slipped, day) } }) { Text("I slipped") }
        if (mark == Mark.Slipped) Padded { Meaning(book.mercy, color = Daura.colors.green) }
        Week(plan, day)
    }
    SettingsGroup("Steps of repentance") {
        for (step in book.steps(entry)) TickRow(step.id in plan.steps, onTap = { model.change { all -> all.edit(id) { it.toggled(step.id) } } }) { Meaning(step.name) }
    }
    SettingsGroup("Does it involve another person’s right?") {
        for (right in Right.entries) ChoiceRow(right.title, plan.right == right) { model.change { all -> all.edit(id) { it.copy(right = right.takeIf { plan.right != right }) } } }
        if (plan.right == Right.Yes || plan.right == Right.Unsure) Padded { Meaning(book.restitution, style = MaterialTheme.typography.bodyMedium) }
    }
    SettingsGroup("Private note") {
        TextBox(plan.note, "What sets it off? What will you do instead?", "Private note") { text -> model.change { all -> all.edit(id) { it.copy(note = text) } } }
    }
    SettingsGroup("Good habit instead", "Tick it each day under Good deeds.") {
        var opens by remember { mutableStateOf(false) }
        Row(Modifier.fillMaxWidth().clickable { opens = true }.heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val habit = plan.habit?.let(book::habit)
            if (habit == null) Text("None", Modifier.weight(1f)) else Meaning(habit.name, Modifier.weight(1f))
            Chevron()
            DropdownMenu(opens, { opens = false }) {
                DropdownMenuItem({ Text("None") }, { opens = false; model.change { all -> all.edit(id) { it.copy(habit = null) } } })
                // Those that fit it come first.
                for (one in book.habits.sortedByDescending { it.id in entry.habits }) DropdownMenuItem({ Text(one.name[LocalMeaning.current]) }, { opens = false; model.change { all -> all.edit(id) { it.copy(habit = one.id) } } })
            }
        }
    }
    LookAgain(plan, day, model.reminders) { next -> model.change { it.lookAgain(id, next, day) } }
    val remove = rememberConfirm("Remove this plan and its notes?", "This cannot be undone.", "Remove Plan") { model.change { it.remove(id) } }
    SettingsGroup { ActionRow("Remove Plan", Daura.colors.red, remove) }
}

@Composable
private fun Week(plan: TazkiyahRecord.Plan, day: LocalDate) = Row(
    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp).clearAndSetSemantics { contentDescription = "Last 7 days: kept away on ${plan.count(Mark.Kept, 7, day)}, slipped on ${plan.count(Mark.Slipped, 7, day)}" },
) {
    for (ago in 6L downTo 0) {
        val one = day.minusDays(ago)
        Column(Modifier.weight(1f), Arrangement.spacedBy(4.dp), Alignment.CenterHorizontally) {
            when (plan.days[one.toString()]) {
                Mark.Kept -> Icon(Icons.Rounded.CheckCircle, null, Modifier.size(22.dp), Daura.colors.green)
                Mark.Slipped -> Icon(Icons.AutoMirrored.Rounded.Undo, null, Modifier.size(22.dp), Daura.colors.goldDeep)
                null -> Icon(Icons.Rounded.RadioButtonUnchecked, null, Modifier.size(22.dp), Daura.colors.line)
            }
            Small(one.dayOfWeek.getDisplayName(TextStyle.NARROW, Locale.getDefault()))
        }
    }
}

@Composable
private fun LookAgain(plan: TazkiyahRecord.Plan, day: LocalDate, reminders: ReviewReminders, onChoose: (LocalDate?) -> Unit) {
    var picks by rememberSaveable { mutableStateOf(false) }
    var blocked by rememberSaveable { mutableStateOf(false) }
    val allow = rememberAllow(reminders) { blocked = !it }
    val settings = rememberOpenSettings()
    val choose = { next: LocalDate -> onChoose(next); allow() }
    SettingsGroup("Look at it again", plan.reviewed.lastOrNull()?.let { "Last looked at: ${dayName(it)}" }) {
        if (plan.review != null) { Padded { Text("Next: ${dayName(plan.review)}", fontWeight = FontWeight.SemiBold) }; Line() }
        ActionRow("Tomorrow") { choose(day.plusDays(1)) }
        ActionRow("In 7 days") { choose(day.plusDays(7)) }
        ActionRow("In 30 days") { choose(day.plusDays(30)) }
        ActionRow("Choose a day…") { picks = true }
        if (plan.review != null) ActionRow("No reminder", Daura.colors.muted) { onChoose(null) }
    }
    if (picks) DayPicker(day.plusDays(1), { picks = false }) { choose(it) }
    if (blocked) AlertDialog(
        { blocked = false }, title = { Text("Notifications are off") }, text = { Text("The day is saved and shows here in Daura. To be reminded, allow notifications for Daura in Settings.") },
        confirmButton = { TextButton({ blocked = false; settings() }) { Text("Open Settings") } }, dismissButton = { TextButton({ blocked = false }) { Text("Not Now") } },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DayPicker(first: LocalDate, onClose: () -> Unit, onChoose: (LocalDate) -> Unit) {
    fun millis(day: LocalDate) = day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val state = rememberDatePickerState(millis(first), selectableDates = remember(first) {
        object : SelectableDates { override fun isSelectableDate(utcTimeMillis: Long) = utcTimeMillis >= millis(first) }
    })
    DatePickerDialog(onClose, {
        TextButton({ state.selectedDateMillis?.let { onChoose(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }; onClose() }) { Text("OK") }
    }, dismissButton = { TextButton(onClose) { Text("Cancel") } }) { DatePicker(state) }
}

/** Keeps what is typed itself, so that the cursor never waits for the file. */
@Composable
private fun TextBox(text: String, hint: String, label: String, onChange: (String) -> Unit) {
    var typed by remember { mutableStateOf(text) }
    OutlinedTextField(typed, { typed = it; onChange(it) }, Modifier.fillMaxWidth().padding(12.dp).semantics { contentDescription = label }, placeholder = { Text(hint) }, minLines = 2)
}

// Every day

/** The day shown, and the way to the one before and after it. Not past today. */
@Composable
private fun DayStepper(day: LocalDate, onChange: (LocalDate) -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    IconButton({ onChange(day.minusDays(1)) }) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Day before") }
    Text(dayName(day.toString()), Modifier.weight(1f).semantics { heading() }, textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
    IconButton({ onChange(day.plusDays(1)) }, enabled = day < today()) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Day after") }
}

@Composable
internal fun DeedsScreen(onBack: () -> Unit, model: TazkiyahModel = hiltViewModel()) = TazkiyahPage("Good Deeds", onBack, model) { book, record ->
    var shown by rememberSaveable { mutableStateOf(today().toString()) }
    val day = LocalDate.parse(shown)
    DayStepper(day) { shown = it.toString() }
    SettingsGroup(footer = "For everyone, whatever else you are working on. Tick only what you want to keep track of.") {
        for (habit in book.habits) TickRow(habit.id in record.habits[shown].orEmpty(), onTap = { model.change { it.toggle(habit.id, day) } }) { Meaning(habit.name) }
    }
}

@Composable
internal fun ReviewScreen(onBack: () -> Unit, model: TazkiyahModel = hiltViewModel()) = TazkiyahPage("Daily Review", onBack, model) { book, record ->
    var shown by rememberSaveable { mutableStateOf(today().toString()) }
    val day = LocalDate.parse(shown)
    DayStepper(day) { shown = it.toString() }
    // A new field for each day, with that day's text.
    androidx.compose.runtime.key(shown) {
        for (prompt in book.prompts) SettingsGroup {
            Meaning(prompt.name, Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp), MaterialTheme.typography.titleSmall)
            TextBox(record.reviews[shown]?.get(prompt.id).orEmpty(), "Write here, or leave it empty", prompt.name.en) { text -> model.change { it.write(prompt.id, text, day) } }
        }
    }
    val earlier = record.reviews.keys.filter { it != shown }.sortedDescending().take(30)
    if (earlier.isNotEmpty()) SettingsGroup("Other days") { for (other in earlier) ActionRow(dayName(other)) { shown = other } }
}

// Settings

@Composable
internal fun TazkiyahSettingsScreen(onBack: () -> Unit, model: TazkiyahModel = hiltViewModel()) = TazkiyahPage("Tazkiyah Settings", onBack, model) { book, record ->
    val context = LocalContext.current
    val activity = LocalActivity.current as? FragmentActivity
    val language by model.language.collectAsStateWithLifecycle()
    val choice by model.reminders.choice.collectAsStateWithLifecycle()
    val locks by model.locks.collectAsStateWithLifecycle()
    var allowed by remember { mutableStateOf(model.reminders.allowed) }
    var picksTime by rememberSaveable { mutableStateOf(false) }
    val allow = rememberAllow(model.reminders) { allowed = it }
    val settings = rememberOpenSettings()
    // It may have been changed in the phone's settings meanwhile.
    LifecycleResumeEffect(model) { allowed = model.reminders.allowed; onPauseOrDispose {} }

    LanguageGroup(language, model::choose)
    SettingsGroup("Reminder", "It only says “${ReviewReminders.TEXT}” The days you choose in a plan use this time too.") {
        for (often in Often.entries) ChoiceRow(often.title, choice.often == often) { model.reminders.choose(choice.copy(often = often)); if (often != Often.Off) allow() }
        Line()
        Row(Modifier.fillMaxWidth().clickable { picksTime = true }.heightIn(min = 52.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Time", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text(clock(choice.time, DateFormat.is24HourFormat(context)), color = Daura.colors.green, fontWeight = FontWeight.Medium)
        }
        if (choice.often != Often.Off && !allowed) {
            Line()
            Padded { Text("Notifications are off for Daura, so no reminder will come.", color = Daura.colors.red, style = MaterialTheme.typography.bodyMedium) }
            ActionRow("Open Settings", onClick = settings)
        }
    }
    val canLock = hasScreenLock(context)
    SettingsGroup("Privacy", "What you write stays on this phone. It is not in your backup, so it does not move to a new phone. Export it first if you want to keep it." + if (canLock) "" else " Set a screen lock on this phone to use the lock.") {
        // Asked for both ways: someone else must not turn it off.
        Row(
            Modifier.fillMaxWidth().toggleable(locks, canLock || locks, Role.Switch) { on -> ask(activity, model.store) { model.store.useLock(on) } }.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Lock with the screen lock", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Switch(locks, null, enabled = canLock || locks)
        }
    }
    val delete = rememberConfirm("Delete everything you wrote in Self Tazkiyah?", "Your answers, plans, notes, good deeds and reviews go. This cannot be undone.", "Delete Everything", model::deleteAll)
    SettingsGroup(footer = "The export is a text that anyone you send it to can read.") {
        if (!record.isEmpty) {
            ActionRow("Export My Notes") {
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, record.exported(book)), null))
            }
            Line()
        }
        ActionRow("Delete Everything", Daura.colors.red, delete)
    }
    DraftNote(book)
    Small("Catalogue version ${book.version}", Modifier.padding(horizontal = 16.dp))
    if (picksTime) Time(choice.time, { picksTime = false }) { model.reminders.choose(choice.copy(time = it)) }
}

private fun clock(minutes: Int, is24: Boolean): String = LocalTime.of(minutes / 60, minutes % 60).format(DateTimeFormatter.ofPattern(if (is24) "HH:mm" else "h:mm a", Locale.getDefault()))

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Time(minutes: Int, onClose: () -> Unit, onChoose: (Int) -> Unit) {
    val state = rememberTimePickerState(minutes / 60, minutes % 60, DateFormat.is24HourFormat(LocalContext.current))
    AlertDialog(onClose, title = { Text("Time") }, text = { TimePicker(state) }, confirmButton = { TextButton({ onChoose(state.hour * 60 + state.minute); onClose() }) { Text("OK") } }, dismissButton = { TextButton(onClose) { Text("Cancel") } })
}
