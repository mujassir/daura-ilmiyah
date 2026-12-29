package com.mujassir.daura.feature.arabic

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Man
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Woman
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mujassir.daura.core.content.arabic.ArabicLine
import com.mujassir.daura.core.content.arabic.ArabicPart
import com.mujassir.daura.core.content.arabic.ArabicSide
import com.mujassir.daura.core.design.ArabicLabel
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.DauraCard
import com.mujassir.daura.core.design.DauraColors
import com.mujassir.daura.core.design.IconTile
import com.mujassir.daura.core.design.Tints
import com.mujassir.daura.recitemodel.ReciteModel

/** A colour for each side, also for two by name; null is the app. */
internal fun DauraColors.of(side: ArabicSide?) = if (side == null) { if (isDark) Color(0xFF9A98F0) else Tints.indigo } else if (side.isOther) goldDeep else green

/** How to practise a dialogue: alone, or with a partner where it has two sides. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PracticeSheet(lines: List<ArabicLine>, model: ArabicModel, onClose: () -> Unit, onChoose: (PracticeWay) -> Unit) =
    ModalBottomSheet(onClose, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = Daura.colors.canvas) {
        PracticeChoice(lines, model) { onClose(); onChoose(it) }
    }

@Composable
internal fun PracticeChoice(lines: List<ArabicLine>, model: ArabicModel, onChoose: (PracticeWay) -> Unit) {
    val playsFirst by model.playsFirst.collectAsStateWithLifecycle()
    val checks by model.checksWords.collectAsStateWithLifecycle()
    val repeats by model.repeatsWrong.collectAsStateWithLifecycle()
    val speech by model.speech.state.collectAsStateWithLifecycle()
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).padding(bottom = 24.dp), Arrangement.spacedBy(10.dp)) {
        Text("Practice", Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = Daura.colors.ink)
        DauraCard(padding = 0.dp) {
            Choice("Play My Line First", playsFirst, "The app says each of your lines once, then listens to you.", model::playsFirst)
            Choice("Check My Words", checks, "Shows your words in green (right), brown (not sure) or red (different).", model::checksWords)
            if (checks) Choice("Repeat Red Words", repeats, "Stays on a line with a red word: the app says it, and you say it again, up to ${Practice.REPEATS} times.", model::repeatsWrong)
            if (checks && !speech.ready) SpeechDownload(speech, model.speech.size, model.speech::download)
        }
        Heading("On My Own")
        val sides = ArabicSide.both(lines)
        val alone = ArabicSide.alone(lines)
        if (sides.isNotEmpty()) {
            for (side in alone) {
                val who = side.who
                // With several speakers some have only a line or two, so that is said.
                val detail = if (who == null) "The app says the ${if (side.part == ArabicPart.Male) "female" else "male"} part."
                    else if (alone.size == 2) "The app says the other part."
                    else lines.count(side::says).let { "$it ${if (it == 1) "line" else "lines"}. The app says the other parts." }
                Way(side.title.takeIf { who == null }, who ?: names(lines, side.part), detail, side.part.icon, Daura.colors.of(side)) { onChoose(PracticeWay.Side(side)) }
            }
            Heading("With a Partner")
            if (alone.size > 2) Shared(sides)
            Way("Side by Side", null, "Sit together. One microphone hears you both.", Icons.Rounded.Groups, Tints.indigo) { onChoose(PracticeWay.SideBySide) }
            val isTablet = LocalConfiguration.current.smallestScreenWidthDp >= 600
            Way("Face to Face", null, "Lay the ${if (isTablet) "tablet" else "phone"} between you. Each of you gets half of the screen${if (isTablet) "" else " and the nearest microphone"}.",
                Icons.Rounded.SwapVert, Tints.teal) { onChoose(PracticeWay.FaceToFace) }
        } else Way("Myself", null, "Say every line. The app follows and moves on.", Icons.Rounded.RecordVoiceOver, Daura.colors.green) { onChoose(PracticeWay.Myself) }
    }
}

private fun names(lines: List<ArabicLine>, part: ArabicPart) = lines.filter { it.part == part }.mapNotNull { it.who }.distinct().joinToString("، ")

@Composable
private fun Heading(text: String) = Text(text, Modifier.padding(top = 10.dp).semantics { heading() }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Daura.colors.ink)

private val ArabicPart.icon get() = if (this == ArabicPart.Female) Icons.Rounded.Woman else Icons.Rounded.Man

/** Which speakers each of the partners has. */
@Composable
private fun Shared(sides: List<ArabicSide>) = Column(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(8.dp)) {
    Text("Each of you says these parts:", style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted)
    for (side in sides) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        val tint = Daura.colors.of(side)
        Icon(side.part.icon, null, tint = tint)
        ArabicLabel(side.title, size = 18.sp, color = tint)
    }
}

/** [title] null: the row goes by its [names] alone, which are larger then. */
@Composable
private fun Way(title: String?, names: String?, detail: String, icon: ImageVector, tint: Color, onChoose: () -> Unit) = DauraCard(onClick = onChoose, padding = 14.dp) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
        IconTile(icon, tint, size = 48.dp)
        Column(Modifier.weight(1f)) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), itemVerticalAlignment = Alignment.CenterVertically) {
                if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (!names.isNullOrEmpty()) ArabicLabel(names, size = if (title == null) 21.sp else 16.sp, color = tint)
            }
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted)
        }
        Chevron()
    }
}

/** Offers the speech checker, which colours the words. Practice works without it. */
@Composable
private fun SpeechDownload(state: ReciteModel.State, size: String, onDownload: () -> Unit) = Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 14.dp), Arrangement.spacedBy(8.dp)) {
    val progress = state.progress
    if (progress != null) {
        Text("Downloading the speech checker… ${(progress * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted)
        LinearProgressIndicator({ progress }, Modifier.fillMaxWidth())
    } else {
        state.error?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium, color = Daura.colors.red) }
            ?: Text("For this, Daura needs its speech checker. It is downloaded once. Your voice never leaves your phone.", style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted)
        OutlinedButton(onDownload) {
            Icon(Icons.Rounded.Download, null)
            Text(if (state.error == null) "Download ($size)" else "Try Again", Modifier.padding(start = 6.dp))
        }
    }
}
