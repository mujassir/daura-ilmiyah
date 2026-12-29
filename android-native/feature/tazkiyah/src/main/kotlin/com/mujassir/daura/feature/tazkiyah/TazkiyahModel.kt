package com.mujassir.daura.feature.tazkiyah

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mujassir.daura.core.audio.ListenSettings
import com.mujassir.daura.core.content.hadith.HadithLibrary
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.content.quran.QuranContent
import com.mujassir.daura.core.content.quran.Translation
import com.mujassir.daura.core.content.quran.TranslationTexts
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.SupportLanguages
import com.mujassir.daura.core.data.settings.setting
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.IOException
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What every screen of Self Tazkiyah needs. */
@HiltViewModel
class TazkiyahModel @Inject constructor(
    private val books: TazkiyahBooks, val store: TazkiyahStore, val reminders: ReviewReminders, val library: HadithLibrary,
    private val quran: QuranContent, private val translations: TranslationTexts, private val settings: AppSettings, private val support: SupportLanguages,
) : ViewModel() {
    private val _book = MutableStateFlow(books.now)
    val book: StateFlow<TazkiyahBook?> = _book

    private fun language(key: String) = SalahLanguage.of(key.ifEmpty { support.now.key })
    val language: StateFlow<SalahLanguage> = settings.flow(MEANING).map(::language).stateIn(viewModelScope, SharingStarted.Eagerly, language(settings[MEANING]))
    val welcomed: StateFlow<Boolean> = settings.flow(WELCOMED).stateIn(viewModelScope, SharingStarted.Eagerly, settings[WELCOMED])
    val locks: StateFlow<Boolean> = settings.flow(TazkiyahStore.LOCK).stateIn(viewModelScope, SharingStarted.Eagerly, settings[TazkiyahStore.LOCK])

    init { viewModelScope.launch { _book.value = books.book() } }

    fun open() { viewModelScope.launch { store.open() } }
    fun choose(language: SalahLanguage) { settings[MEANING] = language.key }
    fun begin() { settings[WELCOMED] = true }
    fun change(edit: (TazkiyahRecord) -> TazkiyahRecord) = store.change(edit)
    fun deleteAll() { viewModelScope.launch { store.deleteAll(); reminders.clear() } }

    /** Some ayat as they are shown. [meaning] is empty where the translation is not on the phone and cannot be fetched. */
    data class Ayat(val title: String, val words: List<String>, val meaning: List<String> = emptyList(), val translator: String = "")

    suspend fun ayat(passage: TazkiyahBook.Passage): Ayat {
        val text = quran.text()
        val name = text.chapter(passage.surah)?.name.orEmpty()
        return Ayat("$name ${passage.numbers}", (passage.from..passage.to).mapNotNull { text.verse(passage.surah, it) }.map { text.words(it).joinToString(" ") })
    }

    /** With the translation: the reader's own where it is in the language of these pages. */
    suspend fun translated(ayat: Ayat, passage: TazkiyahBook.Passage, language: SalahLanguage): Ayat {
        val wanted = if (language == SalahLanguage.Urdu) "Urdu" else "English"
        val chosen = Translation.find(settings[ListenSettings.translation])?.takeIf { it.language == wanted }
            ?: Translation.offered.first { it.language == wanted }
        val surah = try { translations.surah(passage.surah, chosen.id) } catch (_: IOException) { return ayat }
        return ayat.copy(meaning = (passage.from..passage.to).mapNotNull { surah.getOrNull(it - 1) }, translator = chosen.translator)
    }

    companion object {
        private val MEANING = setting("tazkiyah.language", "")
        internal val WELCOMED = setting("tazkiyah.welcomed", false)
        internal fun today(): LocalDate = LocalDate.now()
    }
}
