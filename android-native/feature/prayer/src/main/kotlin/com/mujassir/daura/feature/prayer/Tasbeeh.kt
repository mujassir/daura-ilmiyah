package com.mujassir.daura.feature.prayer

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.BlurCircular
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.mujassir.daura.core.data.db.AppScope
import com.mujassir.daura.core.data.people.People
import com.mujassir.daura.core.data.place.PlaceStore
import com.mujassir.daura.core.data.prayer.Azkar
import com.mujassir.daura.core.data.prayer.Dhikr
import com.mujassir.daura.core.data.prayer.PrayerDay
import com.mujassir.daura.core.data.prayer.PrayerKind
import com.mujassir.daura.core.data.prayer.TasbeehHistory
import com.mujassir.daura.core.data.prayer.TasbeehItem
import com.mujassir.daura.core.data.prayer.TasbeehLog
import com.mujassir.daura.core.design.ArabicText
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.DauraCard
import com.mujassir.daura.core.design.DauraScreen
import com.mujassir.daura.core.design.FeatureRow
import com.mujassir.daura.core.design.HeroCard
import com.mujassir.daura.core.design.IconTile
import com.mujassir.daura.core.design.ProgressRing
import com.mujassir.daura.core.design.rememberHaptics
import com.mujassir.daura.core.design.side
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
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
class TasbeehViewModel @Inject constructor(people: People, private val log: TasbeehLog, places: PlaceStore, @AppScope private val scope: CoroutineScope) : ViewModel() {
    data class State(val person: String, val today: PrayerDay, val history: TasbeehHistory, private val now: Instant) {
        fun isOpen(kind: PrayerKind, day: LocalDate) = today.isOpen(kind, now, day)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<State?> = combine(
        people.who.map { it.person }.distinctUntilChanged().flatMapLatest { person -> log.history(person).map { person to it } },
        places.place.filterNotNull(), minutes(),
    ) { (person, history), place, now -> State(person, PrayerDay.at(now, place), history, now) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** A tick just tapped is saved even when the screen closes at once. */
    fun toggle(item: TasbeehItem, day: LocalDate) { state.value?.let { scope.launch { log.toggle(it.person, item, day) } } }

    /** Adds a dua to the morning's or the evening's, or removes it. */
    fun choose(azkar: Azkar, dua: String, isIn: Boolean) { state.value?.let { log.choose(it.person, azkar, dua, isIn) } }
    fun resetDuas(azkar: Azkar) { state.value?.let { log.resetDuas(it.person, azkar) } }
}

/** The way to the tasbeeh from the Prayer screen. */
@Composable
internal fun TasbeehRow(onOpen: () -> Unit) =
    FeatureRow("Tasbeeh", Icons.Rounded.BlurCircular, Daura.colors.goldDeep, subtitle = "Tick off your dhikr", onClick = onOpen) { Chevron() }

/** What is ticked today, on Today. It opens the ticks. */
@Composable
fun TasbeehCard(onOpen: () -> Unit, model: TasbeehViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    DauraCard(Modifier.fillMaxWidth(), onOpen, 14.dp) {
        Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
            IconTile(Icons.Rounded.BlurCircular, Daura.colors.goldDeep, size = 56.dp)
            Column(Modifier.weight(1f), Arrangement.spacedBy(5.dp)) {
                Text("Tasbeeh", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(state?.let { with(it.history) { val day = it.today.day; summary(salah(day), daily(day), Azkar.entries.sumOf { one -> azkar(one, day) }) } }.orEmpty(), style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted)
            }
            Chevron()
        }
    }
}

internal fun summary(salah: Int, daily: Int, azkar: Int = 0) =
    if (salah + daily + azkar == 0) "Nothing ticked yet today"
    else listOfNotNull("$salah of 5 salah", if (daily > 0) "$daily of ${Dhikr.daily.size} daily" else null, if (azkar > 0) "$azkar azkar" else null).joinToString(" · ")

/** Ticks for the tasbeeh after each salah, the morning and evening azkar and those said once a day: one day at a time, or a week at a glance. */
@Composable
fun TasbeehScreen(onBack: () -> Unit, onOpen: (Any) -> Unit, model: TasbeehViewModel = hiltViewModel()) {
    val state by model.state.collectAsStateWithLifecycle()
    var isWeek by rememberSaveable { mutableStateOf(false) }
    // How many days before today the day shown is, and how many weeks before the last seven days the week.
    var daysBack by rememberSaveable { mutableIntStateOf(0) }
    var weeksBack by rememberSaveable { mutableIntStateOf(0) }
    DauraScreen("Tasbeeh", onBack) { padding ->
        val shown = state ?: return@DauraScreen
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 24.dp).padding(horizontal = padding.side + 16.dp),
            Arrangement.spacedBy(12.dp),
        ) {
            // The switch always goes to today, or to the last seven days.
            ModePicker(isWeek) { isWeek = it; daysBack = 0; weeksBack = 0 }
            if (isWeek) Week(shown, weeksBack, { weeksBack = it }, model, onOpen) { daysBack = it; isWeek = false }
            else Day(shown, daysBack, { daysBack = it }, model, onOpen)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModePicker(isWeek: Boolean, onChoose: (Boolean) -> Unit) = SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
    listOf(false to "Day", true to "Week").forEachIndexed { index, (one, title) ->
        SegmentedButton(one == isWeek, { onChoose(one) }, SegmentedButtonDefaults.itemShape(index, 2), Modifier.heightIn(min = 48.dp), icon = {}) { Text(title) }
    }
}

/** The day or week shown, with arrows to the ones before and after it. */
@Composable
private fun Dates(title: String, unit: String, back: Int, last: Int, onBack: (Int) -> Unit) = Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    IconButton({ onBack(back + 1) }, enabled = back < last) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, "Previous $unit") }
    Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, color = Daura.colors.ink)
    IconButton({ onBack(back - 1) }, enabled = back > 0) { Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, "Next $unit") }
}

// The day

@Composable
private fun Day(state: TasbeehViewModel.State, back: Int, onBack: (Int) -> Unit, model: TasbeehViewModel, onOpen: (Any) -> Unit) {
    val format = rememberTimeFormat()
    val day = state.today.day.minusDays(back.toLong())
    val isLastNight = back == 0 && state.today.isLastNight
    Dates(if (back == 0 && !isLastNight) "Today, ${format.dayMonth(day)}" else format.shortDay(day), "day", back, TasbeehLog.SHOWN_DAYS - 1, onBack)
    if (isLastNight) Text("Ticks count for yesterday, until Fajr", Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, color = Daura.colors.muted)
    AfterSalahCard(state, day) { model.toggle(TasbeehItem.AfterSalah(it), day) }
    Section("Morning and evening")
    AzkarCard(state.history, day, onOpen)
    Section("Once a day")
    DauraCard(padding = 0.dp) {
        for (dhikr in Dhikr.daily) {
            if (dhikr != Dhikr.daily.first()) HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = Daura.colors.line)
            DailyRow(dhikr, state.history.isTicked(dhikr, day)) { model.toggle(TasbeehItem.Daily(dhikr), day) }
        }
    }
}

@Composable
private fun Section(title: String) =
    Text(title, Modifier.padding(start = 6.dp, top = 4.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Daura.colors.ink)

/** The gold of the green card, which stays dark in the light theme too. */
private val GoldOnGreen = Color(0xFFE4BF71)

/** The three dhikr said after salah, and a tick for each of the five. A salah can't be ticked before its time comes in. */
@Composable
private fun AfterSalahCard(state: TasbeehViewModel.State, day: LocalDate, onToggle: (PrayerKind) -> Unit) {
    val count = state.history.salah(day)
    CelebrateFive(state.person, day, count)
    HeroCard(isClear = true) {
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text("After each salah", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text("$count of 5", style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f))
        }
        // From left to right in the order they are said, as the prayers below are.
        if (largeText) Column(Modifier.padding(vertical = 8.dp)) { Dhikr.afterSalah.forEach { Said(it, Modifier.fillMaxWidth()) } }
        else Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), Arrangement.spacedBy(4.dp)) { Dhikr.afterSalah.forEach { Said(it, Modifier.weight(1f)) } }
        HorizontalDivider(color = Color.White.copy(alpha = 0.18f))
        val tick: @Composable (PrayerKind, Modifier) -> Unit = { kind, place -> SalahTick(kind, state.history.isTicked(kind, day), state.isOpen(kind, day), place) { onToggle(kind) } }
        if (largeText) Column(Modifier.padding(top = 8.dp)) { PrayerKind.daily.forEach { tick(it, Modifier.fillMaxWidth()) } }
        else Row(Modifier.fillMaxWidth().padding(top = 10.dp)) { PrayerKind.daily.forEach { tick(it, Modifier.weight(1f)) } }
    }
}

@Composable
private fun Said(dhikr: Dhikr, modifier: Modifier) = Column(
    modifier.clearAndSetSemantics { contentDescription = "${dhikr.title}, ${dhikr.meaning}, ${dhikr.target} times" }, horizontalAlignment = Alignment.CenterHorizontally,
) {
    ArabicText(dhikr.arabic, size = 21.sp, color = Color.White, align = TextAlign.Center)
    Text("${dhikr.target} times", style = MaterialTheme.typography.labelLarge, color = GoldOnGreen)
}

@Composable
private fun SalahTick(kind: PrayerKind, isOn: Boolean, isOpen: Boolean, modifier: Modifier, onToggle: () -> Unit) {
    val haptics = rememberHaptics()
    val touch = modifier.clip(MaterialTheme.shapes.medium)
        .toggleable(isOn, enabled = isOpen || isOn, role = Role.Checkbox) { haptics.tick(); onToggle() }
        .spoken("After ${kind.title}", if (isOn) "Ticked" else if (isOpen) "Not ticked" else "Not time yet")
        .heightIn(min = 48.dp).alpha(if (isOpen || isOn) 1f else 0.4f).padding(vertical = 6.dp)
    val circle = @Composable { TickCircle(isOn, 42.dp, GoldOnGreen, Daura.colors.greenDeep, Color.White.copy(alpha = 0.6f)) }
    val name = @Composable { Text(kind.title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, maxLines = 1) }
    if (largeText) Row(touch, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { circle(); name() }
    else Column(touch, Arrangement.spacedBy(6.dp), Alignment.CenterHorizontally) { circle(); name() }
}

/** A dhikr said once in the day. The whole row ticks it. */
@Composable
private fun DailyRow(dhikr: Dhikr, isOn: Boolean, onToggle: () -> Unit) {
    val haptics = rememberHaptics()
    Row(
        Modifier.fillMaxWidth().toggleable(isOn, role = Role.Checkbox) { haptics.tick(); onToggle() }
            .spoken("${dhikr.title}, ${dhikr.meaning}, ${dhikr.target} times", if (isOn) "Ticked" else "Not ticked")
            .heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 8.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        TickCircle(isOn, 30.dp)
        BesideOrBelow(Modifier.weight(1f), { Name(dhikr.title, "${dhikr.target} times") }) { ArabicText(dhikr.arabic, size = 21.sp, color = Daura.colors.green) }
    }
}

// The week

@Composable
private fun Week(state: TasbeehViewModel.State, back: Int, onBack: (Int) -> Unit, model: TasbeehViewModel, onOpen: (Any) -> Unit, onOpenDay: (Int) -> Unit) {
    val format = rememberTimeFormat()
    val haptics = rememberHaptics()
    // Days before today, today last.
    val days = (6 downTo 0).map { back * 7 + it }
    fun date(daysBack: Int) = state.today.day.minusDays(daysBack.toLong())
    fun spoken(daysBack: Int) = if (daysBack == 0 && !state.today.isLastNight) "Today" else format.day(date(daysBack))
    Dates("${format.dayMonth(date(days.first()))} – ${format.dayMonth(date(days.last()))}", "week", back, TasbeehLog.SHOWN_DAYS / 7 - 1, onBack)
    WeekCard("After each salah", "Tap a day to open it", null, days) { daysBack, place ->
        val count = state.history.salah(date(daysBack))
        WeekDay(
            format.weekday(date(daysBack)), daysBack == 0,
            place.clickable(onClickLabel = "Open the day", role = Role.Button) { onOpenDay(daysBack) }.semantics(mergeDescendants = true) { contentDescription = "${spoken(daysBack)}, $count of 5 salah" },
        ) { CountRing(count, 5) }
    }
    for (azkar in Azkar.entries) WeekCard(azkar.title, "Tap a day to open them", null, days) { daysBack, place ->
        val count = state.history.azkar(azkar, date(daysBack))
        val all = state.history.duas(azkar).size
        WeekDay(
            format.weekday(date(daysBack)), daysBack == 0,
            place.clickable(onClickLabel = "Open them", role = Role.Button) { onOpen(azkar.route(date(daysBack))) }
                .semantics(mergeDescendants = true) { contentDescription = "${azkar.title}, ${spoken(daysBack)}, $count of $all" },
        ) { CountRing(count, all) }
    }
    for (dhikr in Dhikr.daily) WeekCard(dhikr.title, "${dhikr.target} times", dhikr.opening, days) { daysBack, place ->
        val isOn = state.history.isTicked(dhikr, date(daysBack))
        WeekDay(
            format.weekday(date(daysBack)), daysBack == 0,
            place.toggleable(isOn, role = Role.Checkbox) { haptics.tick(); model.toggle(TasbeehItem.Daily(dhikr), date(daysBack)) }
                .spoken("${dhikr.title}, ${spoken(daysBack)}", if (isOn) "Ticked" else "Not ticked"),
        ) { TickCircle(isOn, 28.dp) }
    }
}

/** One line of the week: what it is, and its seven days. */
@Composable
private fun WeekCard(title: String, detail: String, arabic: String?, days: List<Int>, day: @Composable (Int, Modifier) -> Unit) = DauraCard(padding = 0.dp) {
    Column(Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 8.dp), Arrangement.spacedBy(6.dp)) {
        BesideOrBelow(Modifier.fillMaxWidth().padding(horizontal = 4.dp), { Name(title, detail) }) {
            if (arabic != null) ArabicText(arabic, Modifier.clearAndSetSemantics {}, 19.sp, Daura.colors.green)
        }
        // Seven of them share the width, so their names can't grow without end.
        val density = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale.coerceAtMost(1.3f))) {
            Row(Modifier.fillMaxWidth()) { days.forEach { day(it, Modifier.weight(1f).clip(RoundedCornerShape(14.dp))) } }
        }
    }
}

/** A day's name above its tick. Today stands out. */
@Composable
private fun WeekDay(name: String, isToday: Boolean, modifier: Modifier, mark: @Composable () -> Unit) = Column(
    modifier.background(if (isToday) Daura.colors.green.copy(alpha = 0.12f) else Color.Transparent).heightIn(min = 66.dp).padding(vertical = 6.dp),
    Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
) {
    Text(name, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = if (isToday) Daura.colors.green else Daura.colors.muted, maxLines = 1, softWrap = false)
    mark()
}

/** How many of the day's five salah were followed by the tasbeeh, or how many azkar were said: a ring, and a full tick once all are. */
@Composable
private fun CountRing(count: Int, all: Int) {
    // Without a dua in the list there is nothing to say, and no full tick.
    if (count == 0 || count == all) return TickCircle(count > 0, 28.dp)
    ProgressRing(count / all.toFloat(), Daura.colors.green, Modifier.size(28.dp), width = 4.dp) {
        // It has to fit in the ring, whatever the text size.
        val size = with(LocalDensity.current) { 12.dp.toSp() }
        Text("$count", fontSize = size, lineHeight = size, fontWeight = FontWeight.Bold, color = Daura.colors.ink)
    }
}

// Parts

/** One node with its own words. Unlike `clearAndSetSemantics`, it keeps the tick and the tap of the `toggleable` before it. */
internal fun Modifier.spoken(name: String, state: String) = semantics(mergeDescendants = true) { contentDescription = name; stateDescription = state }

/** A round tick: filled when it is on. */
@Composable
internal fun TickCircle(isOn: Boolean, size: Dp, fill: Color = Daura.colors.green, mark: Color = Daura.colors.card, outline: Color = Daura.colors.muted.copy(alpha = 0.7f)) {
    val color by animateColorAsState(if (isOn) fill else fill.copy(alpha = 0f), label = "tick")
    Box(Modifier.size(size).background(color, CircleShape).then(if (isOn) Modifier else Modifier.border(2.dp, outline, CircleShape)), Alignment.Center) {
        if (isOn) Icon(Icons.Rounded.Check, null, Modifier.size(size * 0.62f), tint = mark)
    }
}

@Composable
internal fun Name(title: String, detail: String) = Column {
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Daura.colors.ink)
    Text(detail, style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted)
}

/** A name with its Arabic at the other side, or below it where both don't fit on one line. */
@Composable
private fun BesideOrBelow(modifier: Modifier, name: @Composable () -> Unit, arabic: @Composable () -> Unit) = Layout({ Box { name() }; Box { arabic() } }, modifier) { (first, second), limits ->
    val width = limits.maxWidth
    val gap = 10.dp.roundToPx()
    val words = second.maxIntrinsicWidth(Constraints.Infinity)
    val fits = first.maxIntrinsicWidth(Constraints.Infinity) + gap + words <= width
    // The Arabic takes all the width it is given.
    val end = second.measure(Constraints(maxWidth = if (fits) words else width))
    val start = first.measure(Constraints(maxWidth = if (fits) width - end.width else width))
    val height = if (fits) maxOf(start.height, end.height) else start.height + end.height
    layout(width, maxOf(height, limits.minHeight)) {
        start.place(0, if (fits) (height - start.height) / 2 else 0)
        end.place(width - end.width, if (fits) (height - end.height) / 2 else start.height)
    }
}
