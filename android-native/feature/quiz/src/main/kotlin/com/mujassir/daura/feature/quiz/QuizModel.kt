package com.mujassir.daura.feature.quiz

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mujassir.daura.core.content.prayer.PrayerBooks
import com.mujassir.daura.core.content.prayer.SalahBook
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** What the screens of the quiz share. Each visit to a screen has its own, so [busy] and [problem] are that screen's. */
@HiltViewModel
class QuizModel @Inject constructor(internal val quiz: Quiz, internal val live: LiveQuiz, internal val reminders: QuizReminders, private val books: PrayerBooks, internal val parent: QuizParent) : ViewModel() {
    val state: StateFlow<QuizState> = quiz.state
    val seen: StateFlow<String> = quiz.seen.stateIn(viewModelScope, SharingStarted.Eagerly, quiz.seenNow)
    /** null until it is known. */
    val isHidden: StateFlow<Boolean?> = quiz.isHidden.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val wish: StateFlow<LanguageWish> = quiz.wish.stateIn(viewModelScope, SharingStarted.Eagerly, quiz.wishNow)
    val declined: StateFlow<Set<String>> = quiz.declined.stateIn(viewModelScope, SharingStarted.Eagerly, quiz.declinedNow)
    private val _book = MutableStateFlow(books.salahNow)
    val book: StateFlow<SalahBook?> = _book
    /** null if the book cannot be read; the report then has no chapter names. */
    internal suspend fun salah(): SalahBook? = _book.value ?: runCatching { books.salah() }.getOrNull()?.also { _book.value = it }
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

    /** Both are done on this phone at once, and never wait for the server. */
    fun deleteNamed(round: String) { viewModelScope.launch { quiz.deleteNamed(round) } }
    fun deleteReminders(round: String) { viewModelScope.launch { reminders.clear(round) } }

    private val _results = MutableStateFlow<QuizResults?>(null)
    val results: StateFlow<QuizResults?> = _results
    /** The place of a winner who opens the results for the first time, until they go on to them. */
    var winner by mutableStateOf<Int?>(null)
        private set
    fun celebrated() { winner = null }
    /** The results are not for this phone. There is nothing to show but the card, as it is without them. */
    var isRefused by mutableStateOf(false)
        private set
    /** They are worked out in the first seconds after the last question. */
    /** [isEarlier]: looking at an old one does not make the last one news again. */
    fun loadResults(round: String, isEarlier: Boolean = false) {
        if (_results.value?.roundId == round) return
        run("results") {
            var tries = 0
            while (true) try {
                val new = quiz.results(round)
                // Looked at before the results are shown, and before they count as seen.
                if ((!isEarlier || quiz.now.next?.lastResults == round) && quiz.seenNow != round) winner = new.winnerPlace
                _results.value = new
                break
            } catch (error: QuizError) {
                if (error.isUnknownPlayer && !isEarlier) {
                    quiz.sawResults(round)
                    // It also tells whether the server still knows the player.
                    runCatching { quiz.refresh() }
                    isRefused = true
                    return@run
                }
                if (error.code != "not_ready" || ++tries > 30) throw error
                delay(1_000)
            }
            if (!isEarlier || quiz.now.next?.lastResults == round) quiz.sawResults(round)
            // The next round, to register for.
            runCatching { quiz.refresh() }
        }
    }
}

/** Belongs to one visit to the live round: leaving the screen leaves the round, and turning the phone does not. */
@HiltViewModel
class LiveModel @Inject constructor(internal val quiz: Quiz, internal val live: LiveQuiz) : ViewModel() {
    val state: StateFlow<LiveState> = live.state
    val wish: StateFlow<LanguageWish> = quiz.wish.stateIn(viewModelScope, SharingStarted.Eagerly, quiz.wishNow)
    val isHidden: StateFlow<Boolean?> = quiz.isHidden.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    override fun onCleared() = live.leave()
}
