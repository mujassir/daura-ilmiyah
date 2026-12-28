package com.mujassir.daura.feature.quiz

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mujassir.daura.core.content.prayer.PrayerBooks
import com.mujassir.daura.core.content.prayer.SalahBook
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.Settings
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the screens of the quiz share. Each visit to a screen has its own, so [busy] and [problem] are that screen's. */
@HiltViewModel
class QuizModel @Inject constructor(internal val quiz: Quiz, internal val live: LiveQuiz, internal val reminders: QuizReminders, private val settings: AppSettings, private val books: PrayerBooks) : ViewModel() {
    val state: StateFlow<QuizState> = quiz.state
    val seen: StateFlow<String> = quiz.seen.stateIn(viewModelScope, SharingStarted.Eagerly, quiz.seenNow)
    /** null until it is known. */
    val isHidden: StateFlow<Boolean?> = quiz.isHidden.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    /** The language chosen in Learn Salah. */
    val language: StateFlow<SalahLanguage> = settings.flow(Settings.salahLanguage).map(SalahLanguage::of).stateIn(viewModelScope, SharingStarted.Eagerly, SalahLanguage.of(settings[Settings.salahLanguage]))
    private val _book = MutableStateFlow(books.salahNow)
    val book: StateFlow<SalahBook?> = _book
    fun openBook() { if (_book.value == null) viewModelScope.launch { _book.value = books.salah() } }

    /** What the server is asked for now. */
    var busy by mutableStateOf<String?>(null)
        private set
    /** Why the last one did not work. */
    var problem by mutableStateOf<QuizError?>(null)

    /** One at a time. [then]: once it worked. */
    fun run(what: String, then: () -> Unit = {}, work: suspend () -> Unit) {
        if (busy != null) return
        busy = what
        problem = null
        viewModelScope.launch {
            try {
                work()
                busy = null
                then()
            } catch (error: QuizError) {
                problem = error
            } finally {
                busy = null
            }
        }
    }

    private val _results = MutableStateFlow<QuizResults?>(null)
    val results: StateFlow<QuizResults?> = _results
    /** They are worked out in the first seconds after the last question. */
    fun loadResults(round: String) {
        if (_results.value?.roundId == round) return
        run("results") {
            var tries = 0
            while (true) try {
                _results.value = quiz.results(round)
                break
            } catch (error: QuizError) {
                if (error.code != "not_ready" || ++tries > 30) throw error
                delay(1_000)
            }
            quiz.sawResults(round)
            // The next round, to register for.
            runCatching { quiz.refresh() }
        }
    }
}

/** Belongs to one visit to the live round: leaving the screen leaves the round, and turning the phone does not. */
@HiltViewModel
class LiveModel @Inject constructor(internal val quiz: Quiz, internal val live: LiveQuiz, settings: AppSettings, private val books: PrayerBooks) : ViewModel() {
    val state: StateFlow<LiveState> = live.state
    val language: StateFlow<SalahLanguage> = settings.flow(Settings.salahLanguage).map(SalahLanguage::of).stateIn(viewModelScope, SharingStarted.Eagerly, SalahLanguage.of(settings[Settings.salahLanguage]))
    val book: StateFlow<SalahBook?> = MutableStateFlow(books.salahNow).also { book -> if (book.value == null) viewModelScope.launch { book.value = books.salah() } }
    val isHidden: StateFlow<Boolean?> = quiz.isHidden.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    override fun onCleared() = live.leave()
}
