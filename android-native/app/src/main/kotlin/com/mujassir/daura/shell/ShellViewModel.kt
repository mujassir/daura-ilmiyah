package com.mujassir.daura.shell

import android.app.Activity
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.mujassir.daura.core.content.arabic.ArabicContent
import com.mujassir.daura.core.content.arabic.ArabicPlace
import com.mujassir.daura.core.content.arabic.hasArabicCourse
import com.mujassir.daura.core.content.quran.MushafKind
import com.mujassir.daura.core.content.quran.ReadingPlaces
import com.mujassir.daura.core.data.AppMessages
import com.mujassir.daura.core.data.BuildConfig
import com.mujassir.daura.core.data.json.uuidOrNull
import com.mujassir.daura.core.data.people.FamilyRole
import com.mujassir.daura.core.data.people.ParentCheck
import com.mujassir.daura.core.data.people.People
import com.mujassir.daura.core.data.people.Profile
import com.mujassir.daura.core.data.people.Who
import com.mujassir.daura.core.data.place.Place as PrayerPlace
import com.mujassir.daura.core.data.place.PlaceStore
import com.mujassir.daura.core.data.prayer.PrayerKind
import com.mujassir.daura.core.data.prayer.PrayerTimes
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.Settings
import com.mujassir.daura.core.data.settings.SupportLanguages
import com.mujassir.daura.core.design.Links
import com.mujassir.daura.core.content.prayer.LearnBook
import com.mujassir.daura.core.content.prayer.PrayerBooks
import com.mujassir.daura.core.data.reading.DailyVerse
import com.mujassir.daura.core.share.SharePiece
import com.mujassir.daura.core.share.SharePreviews
import com.mujassir.daura.core.design.Routes
import com.mujassir.daura.feature.prayer.minutes
import com.mujassir.daura.feature.settings.AppUpdate
import com.mujassir.daura.feature.settings.AppUpdates
import com.mujassir.daura.feature.settings.LatestNews
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.LocalDate
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** A page of the Qur'an has fewer letters than this. What is shared may be anything. */
private const val FIND_AYAH_MOST = 4000

/** Something to open: a tab, and a screen on top of it. */
data class Place(val tab: Tab, val route: Any? = null)

@HiltViewModel
class ShellViewModel @Inject constructor(
    private val saved: SavedStateHandle, val people: People, val messages: AppMessages, private val settings: AppSettings, private val check: ParentCheck, val support: SupportLanguages, private val places: ReadingPlaces,
    private val place: PlaceStore, private val arabic: ArabicContent, private val books: PrayerBooks, private val updates: AppUpdates,
) : ViewModel() {
    val ready = people.ready
    val who = people.who
    /** The time of day the Today tab shows. Looked at again every minute. */
    val nowIn: StateFlow<PrayerKind> = combine(place.place, minutes()) { here, now -> timeOfDay(here, now) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), timeOfDay(place.place.value, Instant.now()))
    private fun timeOfDay(here: PrayerPlace?, now: Instant) = here?.let { PrayerTimes.span(now, it).from.kind } ?: PrayerKind.Sunrise
    val fontNow get() = settings[Settings.arabicFont]
    val font = settings.flow(Settings.arabicFont)

    /** What a link asked for. The shell opens it once somebody is chosen, and clears it. */
    private val _asked = MutableStateFlow<Place?>(null)
    val asked: StateFlow<Place?> = _asked
    fun opened() { _asked.value = null }
    fun openSettings() { support.answered(); _asked.value = Place(Tab.Settings) }

    /** Whether the app reopened in Reading Mode; null until that is known. */
    private val reopened = MutableStateFlow<Boolean?>(null)
    val isDecided get() = reopened.value != null
    /** What is new in this version: once, for the parent, and not while the app reopened in Reading Mode. */
    val showsNews: StateFlow<Boolean> = combine(people.who, reopened, settings.flow(Settings.newsSeen), settings.flow(Settings.readingOpen.of(Who.MYSELF))) { who, reopened, seen, isReading ->
        LatestNews.VERSION == BuildConfig.VERSION_NAME && seen != LatestNews.VERSION && reopened != null && !(reopened && isReading) && !who.isChoosing && !who.isChildView
    }.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    fun newsSeen() { settings[Settings.newsSeen] = LatestNews.VERSION }

    /** For the parent, once it is known what the app opens with, and after the news. */
    private val mayTellOfUpdate = combine(people.who, reopened, showsNews) { who, reopened, news -> reopened != null && !news && !who.isChoosing && !who.isChildView }
    /** A new version to offer, once. */
    val offersUpdate: StateFlow<Boolean> = combine(mayTellOfUpdate, updates.update, settings.flow(Settings.updateAsked)) { may, update, asked -> may && update?.isOffered(asked) == true }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    fun offerUpdate(activity: Activity) {
        settings[Settings.updateAsked] = updates.update.value?.version ?: return
        viewModelScope.launch { updates.start(activity) }
    }
    /** Downloaded, and not put off since the app started. Settings has it too. */
    private val isPutOff = MutableStateFlow(false)
    val hasUpdateReady: StateFlow<Boolean> = combine(mayTellOfUpdate, updates.update, isPutOff) { may, update, off -> may && !off && update?.stage == AppUpdate.Stage.Ready }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    fun putOffUpdate() { isPutOff.value = true }
    fun restartUpdated() = updates.restart()

    var tab: Tab
        get() = Tab.entries.firstOrNull { it.key == saved.get<String>("tab") } ?: Tab.Today
        set(value) { saved["tab"] = value.key }

    init {
        val isNew = saved.get<String>("tab") == null
        viewModelScope.launch {
            people.ready.first { it }
            // Closed in Reading Mode with an ayah marked, the app opens there. A link says itself where to go.
            val reader = if (isNew && _asked.value == null && messages.forParent.value == null && !people.now.isChoosing) places.again() else null
            if (reader != null)
                _asked.value = Place(Tab.Today, MushafKind.of(reader)?.let { Routes.Mushaf(it.key, reading = true) } ?: Routes.FlowingReader(reading = true))
            reopened.value = reader != null
            // Android stopped the app and brings the same task back.
            people.restore(uuidOrNull(saved.get<String>("child")))
            people.who.collect { saved["child"] = (it.profile as? Profile.OfChild)?.id?.toString() }
        }
        viewModelScope.launch { messages.forParent.collect { if (it != null) forParent(it) } }
    }

    /** A `daura://` link, or that of a shared Arabic conversation. Unknown ones are ignored. */
    fun open(link: String) {
        val place = place(link)
        if (place != null) _asked.value = place
        else if (host(link) == Links.READ) viewModelScope.launch { continueReading() }
        else if (host(link) == Links.SHARE_VERSE || host(link) == Links.SHARE_HADITH) viewModelScope.launch { shareDaily(link) }
        else if (host(link) == "pair" || host(link) == "result" || host(link) == Links.QUIZ || ArabicPlace.isLink(link)) messages.openForParent(link)
    }

    /** Words shared with the app, or chosen in another app's text: the ayah they are from, in the Qur'an tab. With no words, it says so. */
    fun findAyah(words: String) {
        _asked.value = Place(Tab.Quran, Routes.FindAyah(words.trim().take(FIND_AYAH_MOST)))
    }

    /** The launcher's Continue Reading: the mushaf or the flowing text, whichever was read last, where it stopped. */
    private suspend fun continueReading() {
        people.ready.first { it }
        people.who.first { !it.isChoosing }
        _asked.value = Place(Tab.Quran, places.now()?.mushaf?.let { Routes.Mushaf(it.key) } ?: Routes.FlowingReader())
    }

    /** The share icon of the verse and the hadith widget. Once somebody is chosen, over Today. */
    private suspend fun shareDaily(link: String) {
        val day = query(link, "day")?.toLongOrNull()?.let { runCatching { LocalDate.ofEpochDay(it) }.getOrNull() } ?: LocalDate.now()
        val piece = if (host(link) == Links.SHARE_VERSE) SharePiece.daily(DailyVerse.on(day)) else SharePiece.learn(books.learn(LearnBook.Hadith).on(day))
        _asked.value = Place(Tab.Today)
        people.ready.first { it }
        people.who.first { !it.isChoosing }
        SharePreviews.open(piece)
    }

    private fun host(link: String) = link.takeIf { it.startsWith("${Links.SCHEME}://") }?.substringAfter("://")?.substringBefore('?')?.trimEnd('/')
    private fun query(link: String, name: String) =
        link.substringAfter('?', "").split('&').firstOrNull { it.startsWith("$name=") }?.substringAfter('=')?.let(android.net.Uri::decode)

    private fun place(link: String): Place? = when (host(link)) {
        "today" -> Place(Tab.Today)
        "quran" -> Place(Tab.Quran)
        "learn" -> Place(Tab.Learn)
        "qaida" -> Place(Tab.Learn, Routes.Qaida())
        "nazra" -> Place(Tab.Learn, Routes.Nazra())
        "hifz" -> Place(Tab.Learn, Routes.Hifz())
        "ask" -> Place(Tab.Today, Routes.Ask)
        // Prayer times open from Today.
        "prayer" -> Place(Tab.Today, Routes.Prayer)
        "tracker" -> Place(Tab.Today, Routes.Tracker)
        "qibla" -> Place(Tab.Today, Routes.Qibla)
        else -> null
    }

    /** A pairing link, a tapped result, the quiz or an Arabic conversation is for the parent: at once in Myself, after the check in a child's profile. */
    private suspend fun forParent(link: String) {
        people.ready.first { it }
        val somebody = people.who.first { !it.isChoosing }
        if (somebody.isOn && !somebody.isMyself) {
            // Chosen on the profile screen while the link waited, or opened behind the parent's check now.
            if (waited || !check.ask()) { waited = false; messages.handled(); return }
            people.openMyself()
        }
        waited = false
        messages.handled()
        if (ArabicPlace.isLink(link)) return openArabic(ArabicPlace.of(link))
        when (host(link)) {
            // Not on a child's own device.
            Links.QUIZ -> if (!people.now.isChildView) _asked.value = Place(Tab.Learn, Routes.Quiz)
            "pair" -> if (somebody.role == FamilyRole.None && BuildConfig.FAMILY_API_URL.isNotEmpty()) _asked.value = Place(Tab.Settings, Routes.Pair(query(link, "code").orEmpty()))
            "result" -> {
                val lesson = query(link, "lesson") ?: return
                _asked.value = Place(Tab.Learn, Routes.FinishedLesson(query(link, "kind") ?: "qaida", lesson, query(link, "attempt")))
            }
        }
    }

    /** A lesson this version does not have opens the course. A child's own device has neither. */
    private suspend fun openArabic(place: ArabicPlace?) {
        if (!people.now.hasArabicCourse) return messages.show("Learn Arabic", "Learn Arabic is not available on this device.")
        val lesson = place?.takeIf { arabic.course().lesson(it) != null }
        // A lesson without a dialogue opens at its first part.
        _asked.value = Place(Tab.Learn, if (lesson == null) Routes.LearnArabic else Routes.ArabicLesson(lesson.unit, lesson.lesson, "Dialogue"))
    }

    private var waited = false
    /** The profile screen is showing: what is for the parent waits for Myself. */
    fun choosing() { waited = messages.forParent.value != null }
}
