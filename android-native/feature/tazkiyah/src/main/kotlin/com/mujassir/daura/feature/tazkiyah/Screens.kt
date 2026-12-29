package com.mujassir.daura.feature.tazkiyah

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Flare
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Handshake
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mosque
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.Payments
import androidx.compose.material.icons.rounded.PersonSearch
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Spa
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.design.ArabicLabel
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.FeatureRow
import com.mujassir.daura.core.design.IconTile
import com.mujassir.daura.core.design.SettingsGroup
import com.mujassir.daura.core.design.Tints
import com.mujassir.daura.feature.tazkiyah.TazkiyahModel.Companion.today
import com.mujassir.daura.feature.tazkiyah.TazkiyahRecord.Answer
import com.mujassir.daura.feature.tazkiyah.TazkiyahRecord.Mark

private fun icon(category: String): ImageVector = when (category) {
    "creed" -> Icons.Rounded.Flare
    "worship" -> Icons.Rounded.Mosque
    "heart" -> Icons.Rounded.Favorite
    "tongue" -> Icons.Rounded.ChatBubble
    "chastity" -> Icons.Rounded.Visibility
    "family" -> Icons.Rounded.Home
    "trust" -> Icons.Rounded.Handshake
    "wealth" -> Icons.Rounded.Payments
    "society" -> Icons.Rounded.Groups
    else -> Icons.Rounded.Spa
}

// The first page

@Composable
fun TazkiyahScreen(onBack: () -> Unit, onOpen: (Any) -> Unit, model: TazkiyahModel = hiltViewModel()) {
    val welcomed by model.welcomed.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var level by rememberSaveable { mutableStateOf<String?>(null) }
    var filters by remember { mutableStateOf(false) }
    TazkiyahPage("Self Tazkiyah", onBack, model, {
        if (!welcomed) return@TazkiyahPage
        Box {
            IconButton({ filters = true }) { Icon(Icons.Rounded.FilterList, "Level", tint = if (level == null) Daura.colors.ink else Daura.colors.green) }
            DropdownMenu(filters, { filters = false }) {
                val levels = listOf(null to "All levels") + model.book.value?.levels.orEmpty().map { it.id to it.name.en }
                for ((id, name) in levels) DropdownMenuItem({ Text(name) }, { level = id; filters = false }, leadingIcon = { RadioButton(level == id, null) })
            }
        }
        IconButton({ onOpen(Pages.Settings) }) { Icon(Icons.Rounded.Settings, "Settings") }
    }) { book, record ->
        if (!welcomed) return@TazkiyahPage Welcome(book, model)
        OutlinedTextField(
            query, { query = it }, Modifier.fillMaxWidth().padding(top = 4.dp), placeholder = { Text("Backbiting, anger, salah…") }, singleLine = true, shape = CircleShape,
            leadingIcon = { Icon(Icons.Rounded.Search, null) }, trailingIcon = { if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Rounded.Close, "Clear search") } },
        )
        if (query.isNotBlank() || level != null) {
            val found = remember(query, level) { book.find(query, level = level) }
            book.levels.firstOrNull { it.id == level }?.let { Meaning(it.about, Modifier.padding(horizontal = 16.dp), MaterialTheme.typography.bodySmall, Daura.colors.muted) }
            if (found.isEmpty()) Small("Nothing found.", Modifier.padding(16.dp)) else Entries(book, found, onOpen)
        } else Home(book, record, onOpen)
        DraftNote(book)
    }
}

@Composable
private fun Welcome(book: TazkiyahBook, model: TazkiyahModel) {
    val language by model.language.collectAsStateWithLifecycle()
    SettingsGroup {
        Padded {
            ArabicLabel("تَزْكِيَةُ النَّفْس", Modifier.fillMaxWidth(), 30.sp, Daura.colors.goldDeep)
            Meaning(book.about)
            Point(Icons.Rounded.Lock, "What you write stays on this phone. It is not backed up, synced or sent to anyone.")
            Point(Icons.Rounded.Favorite, "There is no score and no verdict. Skip anything you prefer not to answer.")
            Point(Icons.Rounded.NotificationsOff, "Reminders are off until you turn them on, and never say what they are about.")
            Button(model::begin, Modifier.fillMaxWidth()) { Text("Begin") }
        }
    }
    LanguageGroup(language, model::choose)
    DraftNote(book)
}

@Composable
internal fun LanguageGroup(language: SalahLanguage, onChoose: (SalahLanguage) -> Unit) = SettingsGroup("Meanings") {
    for (one in SalahLanguage.entries) ChoiceRow(one.title, one == language) { onChoose(one) }
}

@Composable
private fun Point(icon: ImageVector, text: String) = Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
    Icon(icon, null, Modifier.size(22.dp), Daura.colors.green)
    Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun Home(book: TazkiyahBook, record: TazkiyahRecord, onOpen: (Any) -> Unit) {
    val day = today()
    SettingsGroup("Today") {
        val done = record.habits[day.toString()].orEmpty().size
        FeatureRow("Daily review", Icons.Rounded.Bedtime, Tints.indigo, subtitle = if (day.toString() in record.reviews) "Written today" else "Four short questions, a minute or two", onClick = { onOpen(Pages.Review) }) { Chevron() }
        Line()
        FeatureRow("Good deeds", Icons.Rounded.CheckCircle, Tints.teal, subtitle = if (done == 0) "Tick what you did today" else "$done today", onClick = { onOpen(Pages.Deeds) }) { Chevron() }
    }
    val working = record.working(book, day)
    if (working.isNotEmpty()) SettingsGroup("Working on") {
        working.forEachIndexed { index, entry ->
            if (index > 0) Line()
            val plan = record.plans.getValue(entry.id)
            Row(Modifier.fillMaxWidth().clickable { onOpen(Pages.Plan(entry.id)) }.heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                    Meaning(entry.title)
                    val kept = plan.count(Mark.Kept, 7, day)
                    if (plan.isDue(day)) Small("Time to look at this again", color = Daura.colors.goldDeep)
                    else Small(if (kept == 0) "Since ${dayName(plan.started)}" else "Kept away on $kept of the last 7 days")
                }
                Chevron()
            }
        }
    }
    val done = record.answered(book)
    val all = book.assessed.size
    SettingsGroup("Look closer") {
        FeatureRow("Look at yourself", Icons.Rounded.PersonSearch, Daura.colors.green, onClick = { onOpen(Pages.Questions) },
            subtitle = when (done) { 0 -> "One question at a time. Stop whenever you like"; all -> "All looked at. Open it to change an answer"; else -> "$done of $all looked at" }) { Chevron() }
        if (done in 1 until all) LinearProgressIndicator({ done.toFloat() / all }, Modifier.fillMaxWidth().padding(start = 64.dp, end = 16.dp, bottom = 12.dp), Daura.colors.green, Daura.colors.line, drawStopIndicator = {})
        Line()
        FeatureRow("How to repent", Icons.AutoMirrored.Rounded.Undo, Tints.orange, subtitle = "The steps of tawbah", onClick = { onOpen(Pages.Repentance) }) { Chevron() }
    }
    SettingsGroup("Learn about") {
        for (category in book.categories) {
            Row(Modifier.fillMaxWidth().clickable { onOpen(Pages.Category(category.id)) }.heightIn(min = 52.dp).padding(horizontal = 16.dp, vertical = 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                IconTile(icon(category.id), Tints.brown)
                Meaning(category.name, Modifier.weight(1f))
                Text("${book.find("", category.id).size}", color = Daura.colors.muted)
                Chevron()
            }
            Line()
        }
        FeatureRow("What the levels mean", Icons.Rounded.BarChart, Tints.gray, onClick = { onOpen(Pages.Levels) }) { Chevron() }
    }
}

@Composable
private fun Entries(book: TazkiyahBook, entries: List<TazkiyahBook.Entry>, onOpen: (Any) -> Unit) = SettingsGroup {
    entries.forEachIndexed { index, entry ->
        if (index > 0) Line()
        Column(Modifier.fillMaxWidth().clickable { onOpen(Pages.Entry(entry.id)) }.padding(horizontal = 16.dp, vertical = 12.dp), Arrangement.spacedBy(8.dp)) {
            Meaning(entry.title)
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                LevelBadge(book, entry)
                ArabicLabel(entry.ar, Modifier.weight(1f, fill = false).padding(start = 12.dp), 17.sp, Daura.colors.green, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun CategoryScreen(id: String, onBack: () -> Unit, onOpen: (Any) -> Unit, model: TazkiyahModel = hiltViewModel()) =
    TazkiyahPage(model.book.value?.categories?.firstOrNull { it.id == id }?.name?.en.orEmpty(), onBack, model) { book, _ -> Entries(book, book.find("", id), onOpen); DraftNote(book) }

@Composable
internal fun LevelScreen(id: String, onBack: () -> Unit, onOpen: (Any) -> Unit, model: TazkiyahModel = hiltViewModel()) =
    TazkiyahPage(model.book.value?.levels?.firstOrNull { it.id == id }?.name?.en.orEmpty(), onBack, model) { book, _ -> Entries(book, book.find("", level = id), onOpen); DraftNote(book) }

@Composable
internal fun LevelsScreen(onBack: () -> Unit, onOpen: (Any) -> Unit, model: TazkiyahModel = hiltViewModel()) = TazkiyahPage("Levels", onBack, model) { book, _ ->
    for (level in book.levels) SettingsGroup {
        Padded {
            Meaning(level.name, style = MaterialTheme.typography.titleMedium, color = levelTint(level))
            Meaning(level.about, style = MaterialTheme.typography.bodyMedium)
        }
        Line()
        OpenRow("${book.find("", level = level.id).size} here") { onOpen(Pages.Level(level.id)) }
    }
    DraftNote(book)
}

// One practice

@Composable
internal fun EntryScreen(id: String, onBack: () -> Unit, onOpen: (Any) -> Unit, model: TazkiyahModel = hiltViewModel()) = TazkiyahPage("About", onBack, model) { book, record ->
    val entry = book.entry(id) ?: return@TazkiyahPage
    if (entry.id in book.supportFor) SettingsGroup("You matter") { Padded { Meaning(book.support) } }
    SettingsGroup {
        Padded {
            ArabicLabel(entry.ar, Modifier.fillMaxWidth(), 26.sp, Daura.colors.goldDeep)
            Meaning(entry.title, style = MaterialTheme.typography.titleLarge)
            // Whoever needs help first is not met with a verdict.
            if (entry.id !in book.supportFor) {
                LevelBadge(book, entry)
                Meaning(entry.ruling, style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted)
            }
        }
    }
    SettingsGroup {
        Padded {
            Meaning(entry.question, style = MaterialTheme.typography.titleMedium)
            Meaning(entry.answer)
            entry.note?.let { NoteLine(it) }
        }
    }
    FromTheQuran(entry.quran, model, onOpen)
    FromTheHadith(entry, model.library)
    if (entry.assess) SettingsGroup("Does this apply to you?", "Only you see this. It stays on this phone.") {
        Answers(entry, record, model)
        Line()
        OpenRow(if (entry.id in record.plans) "Open my plan" else "Make a private plan") { onOpen(Pages.Plan(entry.id)) }
    } else if (entry.level == "creed") SettingsGroup { Padded { Meaning(book.level(entry).about, style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted) } }
    SettingsGroup { OpenRow("How to repent") { onOpen(Pages.Repentance) } }
    DraftNote(book)
}

/** The four answers. The chosen one again takes it back. */
@Composable
private fun Answers(entry: TazkiyahBook.Entry, record: TazkiyahRecord, model: TazkiyahModel, onAnswer: (Answer) -> Unit = {}) {
    val chosen = record.answers[entry.id]
    for (answer in Answer.entries) ChoiceRow(answer.title, answer == chosen) {
        model.change { it.answer(entry.id, answer.takeIf { answer != chosen }) }
        if (answer != chosen) onAnswer(answer)
    }
}

// Looking at oneself

@Composable
internal fun QuestionsScreen(onBack: () -> Unit, onOpen: (Any) -> Unit, model: TazkiyahModel = hiltViewModel()) = TazkiyahPage("Look at Yourself", onBack, model) { book, record ->
    val all = book.assessed
    // Goes on where it stopped.
    var index by rememberSaveable { mutableIntStateOf(record.next(book)?.let(all::indexOf) ?: 0) }
    val entry = all.getOrNull(index)
    if (entry == null) {
        SettingsGroup {
            Padded {
                Text("You have been through all of them", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Daura.colors.green)
                Meaning(book.mercy)
                TextButton({ index = 0 }) { Text("Start from the Beginning") }
            }
        }
        return@TazkiyahPage
    }
    SettingsGroup {
        Padded {
            Small("${index + 1} of ${all.size}")
            Meaning(entry.title, style = MaterialTheme.typography.titleLarge)
            LevelBadge(book, entry)
            Meaning(entry.answer)
            entry.note?.let { Meaning(it, style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted) }
        }
        Line()
        OpenRow("Read the evidence first") { onOpen(Pages.Entry(entry.id)) }
    }
    SettingsGroup("Does this apply to you?") {
        // Goes on by itself, except where there is something to offer.
        Answers(entry, record, model) { if (it == Answer.No || it == Answer.Skip) index++ }
    }
    when (record.answers[entry.id]) {
        Answer.Applies -> SettingsGroup {
            Padded { Meaning(book.mercy) }
            Line()
            OpenRow(if (entry.id in record.plans) "Open my plan" else "Make a private plan") { onOpen(Pages.Plan(entry.id)) }
        }
        Answer.Unsure -> SettingsGroup { Padded { Text("That is fine. Read the evidence, or ask a scholar you trust. Nothing is decided here.") } }
        else -> {}
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.SpaceBetween) {
        TextButton({ index-- }, enabled = index > 0) { Text("Back") }
        Button({ index++ }, Modifier.width(140.dp)) { Text(if (index + 1 == all.size) "Finish" else "Next") }
    }
    DraftNote(book)
}

@Composable
internal fun RepentanceScreen(onBack: () -> Unit, onOpen: (Any) -> Unit, model: TazkiyahModel = hiltViewModel()) = TazkiyahPage("How to Repent", onBack, model) { book, _ ->
    SettingsGroup {
        Padded {
            book.steps.forEachIndexed { index, step ->
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text("${index + 1}", Modifier.width(20.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = Daura.colors.goldDeep)
                    Meaning(step.name, Modifier.weight(1f))
                }
            }
        }
    }
    SettingsGroup { Padded { Meaning(book.mercy, color = Daura.colors.green) } }
    SettingsGroup("The rights of others") { Padded { Meaning(book.restitution) } }
    FromTheQuran(book.tawbahQuran, model, onOpen)
    DraftNote(book)
}
