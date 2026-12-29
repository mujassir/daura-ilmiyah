package com.mujassir.daura.feature.prayer

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.BlurCircular
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.mujassir.daura.core.data.db.AppScope
import com.mujassir.daura.core.data.people.People
import com.mujassir.daura.core.data.place.PlaceStore
import com.mujassir.daura.core.data.prayer.Dhikr
import com.mujassir.daura.core.data.prayer.PrayerDay
import com.mujassir.daura.core.data.prayer.TasbeehHistory
import com.mujassir.daura.core.data.prayer.TasbeehLog
import com.mujassir.daura.core.design.ArabicText
import com.mujassir.daura.core.design.ConfirmDialog
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.DauraCard
import com.mujassir.daura.core.design.DauraScreen
import com.mujassir.daura.core.design.FeatureRow
import com.mujassir.daura.core.design.IconTile
import com.mujassir.daura.core.design.ProgressRing
import com.mujassir.daura.core.design.rememberHaptics
import com.mujassir.daura.core.design.side
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** The tasbeeh of whoever is using the app. The day is that of the prayer tracker: it turns over at Fajr. */
@HiltViewModel
class TasbeehViewModel @Inject constructor(private val people: People, private val log: TasbeehLog, places: PlaceStore, @AppScope private val scope: CoroutineScope) : ViewModel() {
    data class State(val person: String, val day: LocalDate, val isLastNight: Boolean, val history: TasbeehHistory, val dhikr: Dhikr, private val undoes: Dhikr) {
        val count = history.count(dhikr, day)
        val total = history.total(day)
        val canUndo = history.count(undoes, day) > 0
    }

    private data class Own(val person: String, val history: TasbeehHistory, val dhikr: Dhikr, val undoes: Dhikr)

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<State?> = combine(
        people.who.map { it.person }.distinctUntilChanged().flatMapLatest { person ->
            combine(log.history(person), log.chosen(person), log.undoes(person)) { history, dhikr, undoes -> Own(person, history, dhikr, undoes) }
        },
        combine(places.place.filterNotNull(), minutes()) { place, now -> PrayerDay.at(now, place).let { it.day to it.isLastNight } }.distinctUntilChanged(),
    ) { own, (day, isLastNight) -> State(own.person, day, isLastNight, own.history, own.dhikr, own.undoes) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** A count just tapped is saved even when the screen closes at once. */
    private fun change(edit: suspend (State) -> Unit) { state.value?.let { scope.launch { edit(it) } } }
    fun add() = change { log.add(it.person, it.day) }
    fun undo() = change { log.undo(it.person, it.day) }
    fun reset() = change { log.reset(it.person, it.day) }
    fun choose(dhikr: Dhikr) = change { log.choose(it.person, dhikr) }
}

private fun rounds(count: Int) = "$count ${if (count == 1) "round" else "rounds"}"

/** The way to the counter from the Prayer screen. */
@Composable
internal fun TasbeehRow(onOpen: () -> Unit) =
    FeatureRow("Tasbeeh", Icons.Rounded.BlurCircular, Daura.colors.goldDeep, subtitle = "Count your dhikr", onClick = onOpen) { Chevron() }

/** Today's count on Today. It opens the counter. */
@Composable
fun TasbeehCard(onOpen: () -> Unit, model: TasbeehViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    DauraCard(Modifier.fillMaxWidth(), onOpen, 14.dp) {
        Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            IconTile(Icons.Rounded.BlurCircular, Daura.colors.goldDeep, size = 56.dp)
            Column(Modifier.weight(1f), Arrangement.spacedBy(5.dp)) {
                Text("Tasbeeh", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                val total = state?.total
                Text(
                    if (total == null) "" else if (total == 0) "Nothing counted yet today" else "$total counted today",
                    style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted,
                )
            }
            Chevron()
        }
    }
}

/** The counter: choose a dhikr, and tap the ring for each one said. The calendar opens the earlier days. */
@Composable
fun TasbeehScreen(onBack: () -> Unit, model: TasbeehViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    var earlier by rememberSaveable { mutableStateOf(false) }
    val shown = state
    if (earlier) {
        androidx.activity.compose.BackHandler { earlier = false }
        return EarlierDays(shown) { earlier = false }
    }
    DauraScreen("Tasbeeh", onBack, actions = { IconButton({ earlier = true }) { Icon(Icons.Rounded.CalendarMonth, "Earlier days") } }) { padding ->
        if (shown != null) Counter(shown, model, padding)
    }
}

@Composable
private fun Counter(state: TasbeehViewModel.State, model: TasbeehViewModel, padding: PaddingValues) {
    var asksReset by rememberSaveable { mutableStateOf(false) }
    CelebrateRound(state)
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        Arrangement.spacedBy(20.dp), Alignment.CenterHorizontally,
    ) {
        Choices(state, model::choose, padding)
        Words(state.dhikr, Modifier.padding(horizontal = padding.side + 24.dp))
        Ring(state, model::add)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilledTonalButton(model::undo, enabled = state.canUndo) {
                Icon(Icons.AutoMirrored.Rounded.Undo, null, Modifier.size(18.dp))
                Text("Undo", Modifier.padding(start = 8.dp))
            }
            FilledTonalButton({ asksReset = true }, enabled = state.count > 0) {
                Icon(Icons.Rounded.RestartAlt, null, Modifier.size(18.dp))
                Text("Reset", Modifier.padding(start = 8.dp))
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("${state.total} counted today", style = MaterialTheme.typography.titleSmall, color = Daura.colors.ink)
            if (state.isLastNight) Text("Counts for yesterday, until Fajr", style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted)
        }
    }
    if (asksReset) ConfirmDialog("Reset ${state.dhikr.title}?", "Today's count of ${state.count} goes back to 0.", "Reset", model::reset, { asksReset = false })
}

/** A touch of success when a round is full; not when the screen opens. */
@Composable
private fun CelebrateRound(state: TasbeehViewModel.State) {
    val haptics = rememberHaptics()
    val rounds = state.history.rounds(state.day)
    val before = remember(state.person, state.day) { intArrayOf(rounds) }
    LaunchedEffect(state.person, state.day, rounds) {
        if (rounds > before[0]) haptics.success()
        before[0] = rounds
    }
}

@Composable
private fun Choices(state: TasbeehViewModel.State, onChoose: (Dhikr) -> Unit, padding: PaddingValues) {
    val list = rememberLazyListState(initialFirstVisibleItemIndex = state.dhikr.ordinal)
    // The next dhikr after salah comes into view by itself.
    LaunchedEffect(state.dhikr) { if (list.layoutInfo.visibleItemsInfo.none { it.index == state.dhikr.ordinal && it.offset >= 0 && it.offset + it.size <= list.layoutInfo.viewportEndOffset }) list.animateScrollToItem(state.dhikr.ordinal) }
    LazyRow(state = list, contentPadding = PaddingValues(horizontal = padding.side + 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(Dhikr.entries, { it.id }) { dhikr ->
            val count = state.history.count(dhikr, state.day)
            FilterChip(
                dhikr == state.dhikr, { onChoose(dhikr) }, { Text(if (count > 0) "${dhikr.title}  $count" else dhikr.title) },
                Modifier.semantics { if (count > 0) contentDescription = "${dhikr.title}, $count today" },
            )
        }
    }
}

@Composable
private fun Words(dhikr: Dhikr, modifier: Modifier) = Column(modifier, Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) {
    if (dhikr.arabic.isEmpty()) return@Column Text("Count anything, with no target.", style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted)
    ArabicText(dhikr.arabic, size = if (dhikr.arabic.length > 60) 24.sp else 34.sp, align = TextAlign.Center)
    Text(dhikr.meaning, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = Daura.colors.ink)
    Text(dhikr.source, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, color = Daura.colors.muted)
}

@Composable
private fun Ring(state: TasbeehViewModel.State, onCount: () -> Unit) {
    val haptics = rememberHaptics()
    val dhikr = state.dhikr
    val target = dhikr.target
    val shown = dhikr.inRound(state.count)
    val rounds = dhikr.rounds(state.count)
    val filled by animateFloatAsState(if (target == null) 0f else shown.toFloat() / target, label = "round")
    val count = { haptics.tick(); onCount() }
    ProgressRing(
        filled, Daura.colors.green,
        Modifier.size(260.dp).clip(CircleShape).background(Daura.colors.card).clickable(onClick = count).clearAndSetSemantics {
            contentDescription = "Count ${dhikr.title}"
            stateDescription = if (target == null) "$shown" else "$shown of $target, ${rounds(rounds)} today"
            role = Role.Button
            onClick { count(); true }
        },
        width = 14.dp,
    ) {
        Column(Modifier.widthIn(max = 190.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                "$shown", maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(28.sp, 72.sp),
                style = MaterialTheme.typography.displayLarge.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.Bold, color = Daura.colors.ink,
            )
            if (target != null) Text("of $target", style = MaterialTheme.typography.titleMedium, color = Daura.colors.muted)
            if (rounds > 0) Row(Modifier.padding(top = 4.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                Icon(Icons.Rounded.CheckCircle, null, Modifier.size(16.dp), tint = Daura.colors.goldDeep)
                Text(rounds(rounds), maxLines = 1, softWrap = false, autoSize = TextAutoSize.StepBased(10.sp, MaterialTheme.typography.labelMedium.fontSize), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = Daura.colors.goldDeep)
            }
        }
    }
}

/** What was counted on each of the last two weeks. */
@Composable
private fun EarlierDays(state: TasbeehViewModel.State?, onBack: () -> Unit) {
    val format = rememberTimeFormat()
    DauraScreen("Earlier Days", onBack) { padding ->
        val shown = state ?: return@DauraScreen
        val rows = remember(shown.day) { List(TasbeehLog.SHOWN_DAYS) { shown.day.minusDays(it.toLong()) } }
        LazyColumn(contentPadding = PaddingValues(padding.side + 16.dp, padding.calculateTopPadding(), padding.side + 16.dp, padding.calculateBottomPadding() + 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item("title") { SettingsTitle("Last two weeks") }
            items(rows, { it.toEpochDay() }) { day ->
                val total = shown.history.total(day)
                DauraCard {
                    Row(Modifier.fillMaxWidth().semantics(mergeDescendants = true) {}, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
                            Text(format.shortDay(day), style = MaterialTheme.typography.titleSmall)
                            val counted = Dhikr.entries.filter { shown.history.count(it, day) > 0 }
                            if (counted.isNotEmpty()) Text(counted.joinToString(" · ") { "${it.title} ${shown.history.count(it, day)}" }, style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted)
                        }
                        Box(Modifier.semantics { if (total == 0) contentDescription = "Nothing counted" }) {
                            Text(if (total == 0) "–" else "$total", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = if (total == 0) Daura.colors.muted else Daura.colors.goldDeep)
                        }
                    }
                }
            }
            item("note") {
                Text(
                    "A day lasts until Fajr, as in the Prayer Tracker. Your counts are kept on this phone and are not sent to Daura.",
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp), style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted,
                )
            }
        }
    }
}
