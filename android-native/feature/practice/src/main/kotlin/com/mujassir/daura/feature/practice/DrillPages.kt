package com.mujassir.daura.feature.practice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.navigation.NavController
import com.mujassir.daura.core.audio.HifzDrills
import com.mujassir.daura.core.audio.Recitation
import com.mujassir.daura.core.audio.RecitationPlayer
import com.mujassir.daura.core.content.quran.QuranContent
import com.mujassir.daura.core.content.quran.QuranText
import com.mujassir.daura.core.data.lessons.percent
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.DauraCard
import com.mujassir.daura.core.design.DauraScreen
import com.mujassir.daura.recitemodel.RecitationChecker
import com.mujassir.daura.recitemodel.ReciteModel
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable internal data object DrillRoute
@Serializable internal data class DrillRecordRoute(val id: String)

@HiltViewModel
class DrillViewModel @Inject constructor(
    val player: RecitationPlayer, val log: DrillLog, val settings: AppSettings, val quran: QuranContent, val checker: RecitationChecker, val model: ReciteModel, private val ears: DrillEars,
) : ViewModel() {
    val microphone = MicrophoneAsk()
    private val _ready = MutableStateFlow(ears.isReady)
    /** It can listen: the microphone is allowed and the speech checker is there. */
    val ready: StateFlow<Boolean> = _ready
    private val _refused = MutableStateFlow(false)
    val refused: StateFlow<Boolean> = _refused

    fun look() { _ready.value = ears.isReady }
    fun setUp() {
        viewModelScope.launch {
            _refused.value = !microphone.ask()
            if (!_refused.value && !model.state.value.ready) model.download()
            look()
        }
    }
    fun start() { viewModelScope.launch { player.practiseHifz() } }
}

/** Hifz in the car, on the phone: how often each ayah comes, whether it listens, and how the drills went. */
@Composable
internal fun DrillScreen(nav: NavController, model: DrillViewModel = hiltViewModel()) {
    val records by model.log.records.collectAsStateWithLifecycle()
    DauraScreen("Hifz in the Car", { nav.popBackStack() }) { padding ->
        Form(padding) {
            DrillStart(model)
            DrillSettings(model)
            if (records.isEmpty()) Note("After a drill, how each word went is listed here.", Modifier.padding(16.dp))
            else DauraCard(padding = 0.dp) {
                Column {
                    records.forEachIndexed { index, record ->
                        if (index > 0) Hairline()
                        val name = surahName(model.quran, record.surah)
                        Line(onClick = { nav.navigate(DrillRecordRoute(record.id.toString())) }) {
                            Words("$name · ${ayatTitle(record.ayat)}", day.format(record.date.atZone(ZoneId.systemDefault())), Modifier.weight(1f))
                            Text(percent(record.score), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = scoreColor(record.score))
                            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = Daura.colors.muted)
                        }
                    }
                }
            }
        }
    }
    MicrophonePermission(model.microphone)
}

/** Android opens the microphone only for an app that is on the phone's screen, so a drill that should listen starts here. */
@Composable
private fun DrillStart(model: DrillViewModel) {
    val state by model.player.state.collectAsStateWithLifecycle()
    val text by produceState<QuranText?>(null) { value = model.quran.text() }
    val drill = state.drill
    val plan = text?.let { HifzDrills.plan(it, model.settings) } ?: return
    val name = text?.chapter(drill?.surah ?: plan.surah)?.name.orEmpty()
    DauraCard(padding = 16.dp) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(if (drill != null) drill.title(name) else "$name · ${if (plan.ayat.size == text?.chapter(plan.surah)?.ayat) "All ${ayatCount(plan.ayat.size)}" else ayatTitle(plan.ayat)}",
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Daura.colors.ink)
            Note(
                if (drill?.isTurn == true && state.status == Recitation.Status.Playing) "Your turn · ${drill.round} of ${drill.times}"
                else "The reciter recites each ayah you chose in Practice Hifz, then it is your turn. Start here before you drive, and Daura can hear you with the phone locked. Started on the car's screen, it goes on without listening unless Daura is open on your phone.",
            )
            if (drill != null && state.status == Recitation.Status.Playing) LessonButton("Pause", Icons.Rounded.Pause, Daura.colors.green, Modifier.fillMaxWidth()) { model.player.pause() }
            else LessonButton(if (drill != null) "Continue" else "Start", Icons.Rounded.PlayArrow, Daura.colors.green, Modifier.fillMaxWidth(), state.status != Recitation.Status.Loading) { model.start() }
        }
    }
}

@Composable
private fun DrillSettings(model: DrillViewModel) {
    val turns by model.settings.flow(HifzDrills.times).collectAsStateWithLifecycle(model.settings[HifzDrills.times])
    val listens by model.settings.flow(HifzDrills.listens).collectAsStateWithLifecycle(model.settings[HifzDrills.listens])
    val speech by model.model.state.collectAsStateWithLifecycle()
    val ready by model.ready.collectAsStateWithLifecycle()
    val refused by model.refused.collectAsStateWithLifecycle()
    LaunchedEffect(speech.ready) { model.look() }
    DauraCard(padding = 0.dp) {
        Column {
            StepLine("Turns for each ayah", turns, 1..20, { model.settings[HifzDrills.times] = it })
            Hairline()
            SwitchLine("Listen to me", listens, { model.settings[HifzDrills.listens] = it }, "The phone's microphone hears your turns and keeps how each word went, here on your phone. It never stops the drill, and your voice is not kept.")
            if (listens && !ready) Column(Modifier.padding(16.dp), Arrangement.spacedBy(10.dp)) {
                val progress = speech.progress
                if (progress != null) Note("Downloading the speech checker… ${(progress * 100).toInt()}%")
                else {
                    LessonButton("Set Up Listening", Icons.Rounded.Mic, Daura.colors.green, Modifier.fillMaxWidth()) { model.setUp() }
                    Problem(if (refused) MIC_OFF else speech.error)
                    if (refused) SettingsButton()
                }
            }
        }
    }
}

/** One drill, with the words of every turn. */
@Composable
internal fun DrillRecordScreen(nav: NavController, id: String, model: DrillViewModel = hiltViewModel()) {
    val records by model.log.records.collectAsStateWithLifecycle()
    val record = records.firstOrNull { it.id.toString() == id } ?: return
    val name = surahName(model.quran, record.surah)
    DauraScreen(name, { nav.popBackStack() }, actions = { IconButton({ nav.popBackStack(); model.log.delete(record.id) }) { Icon(Icons.Rounded.Delete, "Delete") } }) { padding ->
        Form(padding) {
            val words by produceState<List<List<String>>?>(null, record.surah) { value = model.checker.surah(record.surah).ayat }
            val spell = rememberSpelling(model.quran, record.surah)
            val report = words?.let { remember(record, it, spell) { PracticeReport.of(record, name, it, spell) } } ?: return@Form
            ReportCard(report)
            for (row in report.rows) DauraCard {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(row.note.orEmpty(), style = MaterialTheme.typography.titleSmall, color = Daura.colors.green)
                    AyahWords(row.words, row.ayah, row.levels)
                }
            }
            MarkLegend(report.mode)
        }
    }
}

@Composable
private fun surahName(quran: QuranContent, surah: Int): String = produceState("Surah $surah", surah) { value = quran.text().chapter(surah)?.name ?: value }.value

private val day = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
