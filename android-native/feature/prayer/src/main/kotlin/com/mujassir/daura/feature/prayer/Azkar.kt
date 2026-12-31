package com.mujassir.daura.feature.prayer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.RemoveCircle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mujassir.daura.core.content.prayer.LearnDua
import com.mujassir.daura.core.content.prayer.LearnDuas
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.data.people.Who
import com.mujassir.daura.core.data.prayer.Azkar
import com.mujassir.daura.core.data.prayer.TasbeehHistory
import com.mujassir.daura.core.data.prayer.TasbeehItem
import com.mujassir.daura.core.design.ArabicText
import com.mujassir.daura.core.design.Badge
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.DauraCard
import com.mujassir.daura.core.design.DauraScreen
import com.mujassir.daura.core.design.HeroCard
import com.mujassir.daura.core.design.IconTile
import com.mujassir.daura.core.design.LoadingState
import com.mujassir.daura.core.design.Routes
import com.mujassir.daura.core.design.rememberHaptics
import com.mujassir.daura.core.design.side
import java.time.LocalDate
import kotlinx.coroutines.launch

// The morning and evening azkar: the duas of "Morning and evening" in Duas, to tick off each day. The ticks are kept with the
// tasbeeh. A child's view keeps the earlier list of duas, so there they don't open the dua's own page.

internal fun Azkar.route(day: LocalDate) = Routes.Azkar(this == Azkar.Evening, day.toString())

/** The two of a day, each with how many of its duas are ticked. */
@Composable
internal fun AzkarCard(history: TasbeehHistory, day: LocalDate, onOpen: (Any) -> Unit) = DauraCard(padding = 0.dp) {
    for (azkar in Azkar.entries) {
        if (azkar != Azkar.entries.first()) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = Daura.colors.line)
        val count = history.azkar(azkar, day)
        val all = history.duas(azkar).size
        Row(
            Modifier.fillMaxWidth().clickable(role = Role.Button) { onOpen(azkar.route(day)) }.semantics(mergeDescendants = true) {}.heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 8.dp),
            Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
        ) {
            val isMorning = azkar == Azkar.Morning
            IconTile(if (isMorning) Icons.Rounded.WbSunny else Icons.Rounded.NightsStay, if (isMorning) Daura.colors.goldDeep else Daura.colors.green, size = 40.dp)
            Column(Modifier.weight(1f)) { Name(azkar.title, if (all == 0) "No duas" else "$count of $all") }
            if (count > 0 && count == all) TickCircle(true, 28.dp)
            Chevron()
        }
    }
}

/** Today's two, on the page of their duas. */
@Composable
internal fun AzkarToday(onOpen: (Any) -> Unit, model: TasbeehViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    state?.let { AzkarCard(it.history, it.today.day, onOpen) }
}

/** The duas of one morning or evening. [day] is empty for today. */
@Composable
fun AzkarScreen(azkar: Azkar, day: String, onBack: () -> Unit, onOpen: (Any) -> Unit, ticks: TasbeehViewModel = hiltViewModel(), model: LearnDuaModel = hiltViewModel()) {
    val state by ticks.state.collectAsStateWithLifecycle()
    val library by model.duas.collectAsStateWithLifecycle()
    val options by model.options.collectAsStateWithLifecycle()
    val format = rememberTimeFormat()
    var edits by rememberSaveable { mutableStateOf(false) }
    DauraScreen(azkar.title, onBack, {
        IconButton({ edits = true }) { Icon(Icons.Rounded.Edit, "Add or remove duas") }
        DuaMenu(model)
    }) { padding ->
        val shown = state
        val duas = library?.let { all -> state?.history?.duas(azkar)?.let { ids -> remember(all, ids) { all.shortestFirst(ids) } } }
        if (shown == null || duas == null) return@DauraScreen LoadingState("Opening the duas…")
        val today = shown.today.day
        val date = if (day.isEmpty()) today else LocalDate.parse(day)
        val count = shown.history.azkar(azkar, date)
        LazyColumn(
            Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp),
            contentPadding = PaddingValues(padding.side + 16.dp, padding.calculateTopPadding() + 8.dp, padding.side + 16.dp, padding.calculateBottomPadding() + 24.dp),
        ) {
            item("count") {
                HeroCard(isClear = true) {
                    Text(if (date == today && !shown.today.isLastNight) "Today, ${format.dayMonth(date)}" else format.shortDay(date), style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.88f))
                    Text(if (duas.isEmpty()) "No duas in this list" else if (count == duas.size) "All ${duas.size} said" else "$count of ${duas.size} said", Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                }
            }
            items(duas, { it.id }) { dua ->
                val item = TasbeehItem.Dua(azkar, dua.id)
                DuaTick(dua, options, shown.history.isTicked(item, date), { ticks.toggle(item, date) }, if (shown.person == Who.MYSELF) ({ onOpen(Routes.LearnDua(dua.id)) }) else null)
            }
            item("edit") { OutlinedButton({ edits = true }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Add or Remove Duas") } }
        }
    }
    val all = library
    val ids = state?.history?.duas(azkar)
    if (edits && all != null && ids != null) AzkarSheet(azkar, all, ids, options.language, { dua, isIn -> ticks.choose(azkar, dua, isIn) }, { ticks.resetDuas(azkar) }) { edits = false }
}

/** The duas of a morning or evening, to remove, and under them all the others of Duas, to add. Changes count at once. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AzkarSheet(azkar: Azkar, library: LearnDuas, ids: List<String>, language: SalahLanguage, onChoose: (String, Boolean) -> Unit, onReset: () -> Unit, onClose: () -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var searches by rememberSaveable { mutableStateOf(false) }
    val found = remember(library, query) { library.find(query) }
    val chosen = remember(library, ids, found) { library.shortestFirst(ids).filter { it in found } }
    val others = remember(library, ids, found) { found.filter { it.id !in ids }.groupBy { it.set } }
    ModalBottomSheet(onClose, sheetState = sheet, containerColor = Daura.colors.canvas) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(azkar.title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            if (!searches) IconButton({ searches = true }) { Icon(Icons.Rounded.Search, "Search") }
            TextButton({ scope.launch { sheet.hide(); onClose() } }) { Text("Done") }
        }
        if (searches) LearnSearchField(query, "Search duas", Modifier.padding(horizontal = 16.dp, vertical = 4.dp), { query = it }) { query = ""; searches = false }
        LazyColumn(Modifier.fillMaxWidth().imePadding(), contentPadding = PaddingValues(bottom = 24.dp)) {
            if (query.isBlank() || chosen.isNotEmpty()) item("in") { SheetTitle("In this list") }
            if (query.isBlank() && chosen.isEmpty()) item("none") { Text("No duas. Add some from below.", Modifier.padding(horizontal = 24.dp, vertical = 8.dp), color = Daura.colors.muted) }
            // The keys differ, so that the list stays where it is when a dua changes sides.
            items(chosen, { "in ${it.id}" }) { ChooseRow(it, language, true) { onChoose(it.id, false) } }
            if (query.isBlank()) item("reset") {
                TextButton(onReset, Modifier.padding(horizontal = 12.dp), enabled = ids.toSet() != azkar.duas.toSet()) { Text("Reset to Default") }
            }
            for (set in library.sets) {
                val duas = others[set.id] ?: continue
                item("set ${set.id}") { SheetTitle(set.en) }
                items(duas, { "add ${it.id}" }) { ChooseRow(it, language, false) { onChoose(it.id, true) } }
            }
            if (found.isEmpty()) item("nothing") { Text("No results for “${query.trim()}”", Modifier.padding(24.dp), color = Daura.colors.muted) }
        }
    }
}

@Composable
private fun SheetTitle(text: String) =
    Text(text, Modifier.padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Daura.colors.goldDeep)

@Composable
private fun ChooseRow(dua: LearnDua, language: SalahLanguage, isIn: Boolean, onChoose: () -> Unit) {
    val haptics = rememberHaptics()
    val action = if (isIn) "Remove" else "Add"
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button) { haptics.tick(); onChoose() }.semantics(mergeDescendants = true) { contentDescription = "$action ${dua.title.en}" }
            .heightIn(min = 60.dp).padding(horizontal = 24.dp, vertical = 8.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Icon(if (isIn) Icons.Rounded.RemoveCircle else Icons.Rounded.AddCircle, null, tint = if (isIn) Daura.colors.red else Daura.colors.green)
        Column(Modifier.weight(1f)) {
            SalahRichText(dua.title, language, weight = FontWeight.Medium)
            Text(dua.source.first(), style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted)
        }
    }
}

/** A dua with its tick. [onOpen] shows its own page, where it can be heard. */
@Composable
private fun DuaTick(dua: LearnDua, options: DuaOptions, isOn: Boolean, onToggle: () -> Unit, onOpen: (() -> Unit)?) = DauraCard(padding = 0.dp) {
    val haptics = rememberHaptics()
    val times = dua.lines.singleOrNull()?.times
    Row(
        Modifier.fillMaxWidth().toggleable(isOn, role = Role.Checkbox) { haptics.tick(); onToggle() }
            .spoken(dua.title.en + if (times != null) ", $times times" else "", if (isOn) "Ticked" else "Not ticked")
            .heightIn(min = 60.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        TickCircle(isOn, 30.dp)
        SalahRichText(dua.title, options.language, Modifier.weight(1f), weight = FontWeight.SemiBold)
        if (times != null) Badge("$times times", Daura.colors.goldDeep)
    }
    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = Daura.colors.line)
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp), Arrangement.spacedBy(8.dp)) {
        for (line in dua.lines) {
            ArabicText(line.ar, size = 24.sp)
            if (options.pronunciation) Text(line.tr, style = MaterialTheme.typography.bodyMedium, fontStyle = FontStyle.Italic, color = Daura.colors.goldDeep)
            SalahRichText(line.meaning, options.language, color = Daura.colors.muted)
        }
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text(dua.source.joinToString(", "), Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted)
            if (onOpen != null) TextButton(onOpen, Modifier.semantics(mergeDescendants = true) {}) { Text("Listen and more") }
        }
    }
}
