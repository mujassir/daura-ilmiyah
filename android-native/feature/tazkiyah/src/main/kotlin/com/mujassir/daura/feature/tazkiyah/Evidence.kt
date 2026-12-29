package com.mujassir.daura.feature.tazkiyah

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mujassir.daura.core.content.hadith.HadithEntry
import com.mujassir.daura.core.content.hadith.HadithLibrary
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.design.ArabicFont
import com.mujassir.daura.core.design.ArabicText
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.HadithGrade
import com.mujassir.daura.core.design.Nastaliq
import com.mujassir.daura.core.design.Routes
import com.mujassir.daura.core.design.SettingsGroup

@Composable
internal fun FromTheQuran(passages: List<TazkiyahBook.Passage>, model: TazkiyahModel, onOpen: (Any) -> Unit) = SettingsGroup("From the Qur'an") {
    passages.forEachIndexed { index, passage -> if (index > 0) Line(); Passage(passage, model, onOpen) }
}

/** Some ayat in Arabic, which comes with the app, and in translation where that is on the phone or can be fetched. */
@Composable
private fun Passage(passage: TazkiyahBook.Passage, model: TazkiyahModel, onOpen: (Any) -> Unit) = Padded {
    val language = LocalMeaning.current
    val ayat by produceState<TazkiyahModel.Ayat?>(null, passage, language) {
        val arabic = model.ayat(passage)
        value = arabic
        value = model.translated(arabic, passage, language)
    }
    val shown = ayat ?: return@Padded CircularProgressIndicator()
    Text(shown.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Daura.colors.goldDeep)
    shown.words.forEachIndexed { index, words ->
        // The words are in the Indo-Pak spelling, which its own font draws.
        ArabicText(words, size = 24.sp, font = ArabicFont.IndoPak)
        shown.meaning.getOrNull(index)?.let {
            if (language == SalahLanguage.Urdu) Nastaliq(it, Modifier.fillMaxWidth(), MaterialTheme.typography.bodyLarge, Daura.colors.ink) else Text(it, style = MaterialTheme.typography.bodyMedium, color = Daura.colors.ink)
        }
    }
    if (shown.meaning.isNotEmpty()) Small(shown.translator)
    passage.note?.let { Meaning(it, style = MaterialTheme.typography.bodySmall, color = Daura.colors.muted) }
    TextButton({ onOpen(Routes.FlowingReader(passage.surah, passage.from)) }) { Text("Read in the Qur'an") }
}

@Composable
internal fun FromTheHadith(entry: TazkiyahBook.Entry, library: HadithLibrary) = SettingsGroup("From the hadith") {
    entry.hadith.forEachIndexed { index, reference -> if (index > 0) Line(); Hadith(reference, library) }
    entry.hadithNote?.let { Padded { Meaning(it, style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted) } }
}

/** A hadith in full once the six books are on the phone; until then its book and number. */
@Composable
private fun Hadith(reference: String, library: HadithLibrary) = Padded {
    val state by library.state.collectAsStateWithLifecycle()
    val language = LocalMeaning.current
    var isOpen by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(library) { if (library.isDownloaded) library.prepare() }
    val found by produceState<List<HadithEntry>?>(null, reference, state.text != null) { if (state.text != null) value = library.find(reference) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(reference, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = Daura.colors.goldDeep)
        // The two books of sahih hadith are not graded one by one.
        HadithGrade("Sahih", 0)
    }
    val hadith = found?.firstOrNull()?.hadith
    val progress = state.progress
    val error = state.error
    when {
        hadith != null -> {
            if (hadith.ar.isNotEmpty()) if (isOpen) ArabicText(hadith.ar, size = 21.sp) else ArabicText(hadith.ar.split(' ').let { if (it.size > SHORT) it.take(SHORT).joinToString(" ") + " …" else hadith.ar }, size = 21.sp)
            val urdu = hadith.ur
            val lines = if (isOpen) Int.MAX_VALUE else 6
            if (language == SalahLanguage.Urdu && urdu != null) {
                Nastaliq(urdu, Modifier.fillMaxWidth(), MaterialTheme.typography.bodyLarge, Daura.colors.ink, maxLines = lines)
                hadith.us?.let { Small("Urdu: $it") }
            } else Text(hadith.en, style = MaterialTheme.typography.bodyMedium, color = Daura.colors.ink, maxLines = lines, overflow = TextOverflow.Ellipsis)
            TextButton({ isOpen = !isOpen }) { Text(if (isOpen) "Show Less" else "Show All") }
        }
        found != null -> Small("This number was not found in the hadith books.")
        progress != null -> { Small("Getting the hadith books"); LinearProgressIndicator({ progress }, Modifier.fillMaxWidth(), Daura.colors.gold, Daura.colors.line, drawStopIndicator = {}) }
        state.text != null || error == null && library.isDownloaded -> CircularProgressIndicator()
        else -> {
            if (error != null) Small(error)
            TextButton({ library.prepare() }) { Text("Get the Hadith Books to Read It (${HadithLibrary.MEGABYTES} MB)") }
        }
    }
}
private const val SHORT = 40
