package com.mujassir.daura.widgets

import com.mujassir.daura.core.content.prayer.LearnDua
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.data.place.Place
import com.mujassir.daura.core.data.prayer.Hijri
import com.mujassir.daura.core.data.prayer.PrayerDay
import com.mujassir.daura.core.data.prayer.PrayerHistory
import com.mujassir.daura.core.data.prayer.PrayerKind
import com.mujassir.daura.core.data.prayer.PrayerSpan
import com.mujassir.daura.core.data.prayer.PrayerTimes
import com.mujassir.daura.core.data.prayer.Qibla
import com.mujassir.daura.core.data.reading.DailyVerse
import com.mujassir.daura.core.data.reading.QuranPlayback
import com.mujassir.daura.core.data.settings.SupportLanguage
import com.mujassir.daura.core.design.Links
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable

// What each widget says, worked out without Android. Two equal ones look the same, so nothing is drawn again.

/** A widget's content, or why there is none. */
sealed interface Shown<out T> {
    data class Of<T>(val content: T) : Shown<T>
    /** The app was never opened. */
    data object SetUp : Shown<Nothing>
    /** The profile screen is waiting: nothing of anybody shows. */
    data object Choose : Shown<Nothing>
    /** The Qibla needs a real place, not the time zone's city. */
    data object NoLocation : Shown<Nothing>
}

/** The time that is now and the next. Sunrise counts as a time here, because Fajr ends with it. */
data class PrayerView(
    /** Such as "Sun, 27 Dec". */ val day: String, /** Without the year, in [language]: "18 Rajab". */ val hijri: String,
    /** The time that is now. */
    val from: PrayerKind, val since: String,
    /** The one that comes next. */
    val kind: PrayerKind, val time: String,
    /** When it comes in, for the countdown; null in a preview, which stands still. */
    val at: Instant?,
    /** How much of the time between the two has passed, 0 to 1, in the steps of [Bar]. */
    val progress: Float,
    /** Three of today's five: neither [from] nor [kind]. Beside sunrise there are four, and the one farthest from now is left out. */
    val others: List<Line>,
    /** The names show in it too, unless it is English. */
    val language: SupportLanguage = SupportLanguage.English,
) {
    data class Line(val kind: PrayerKind, val time: String)

    val isUrdu get() = language == SupportLanguage.Urdu
    val spoken get() = "$day, $hijri. Now ${from.title}, since $since. Next ${kind.title} at $time. " + others.joinToString { "${it.kind.title} ${it.time}" }

    companion object {
        fun of(now: Instant, place: Place, zone: ZoneId, time: (Instant) -> String, day: (LocalDate) -> String = LocalDate::toString, language: SupportLanguage = SupportLanguage.English): PrayerView {
            val today = now.atZone(zone).toLocalDate()
            val span = PrayerTimes.span(now, place, zone)
            // Isha can fall after midnight and still belongs to the day before.
            val times = PrayerTimes.on(today.minusDays(1), place, zone).takeIf { span.to in it } ?: PrayerTimes.on(today, place, zone)
            val left = if (span.to.kind == PrayerKind.Sunrise) PrayerKind.Isha else if (span.from.kind == PrayerKind.Sunrise) PrayerKind.Fajr else null
            return PrayerView(
                day(today), if (language == SupportLanguage.Urdu) Hijri.urduDay(today) else Hijri.englishDay(today),
                span.from.kind, time(span.from.at), span.to.kind, time(span.to.at), span.to.at, Bar.progress(span, now),
                times.filter { it.kind.isPrayer && it.kind !in listOf(span.from.kind, span.to.kind, left) }.map { Line(it.kind, time(it.at)) }, language,
            )
        }
    }
}

/**
 * The bar from one prayer to the next. A home screen cannot move it by itself, so it goes on in steps: small enough to look
 * right, and few enough to cost nothing.
 */
object Bar {
    private fun step(span: PrayerSpan) = maxOf(Duration.ofMinutes(5), Duration.between(span.from.at, span.to.at).dividedBy(40)).toMillis()
    private fun steps(span: PrayerSpan, now: Instant) = Duration.between(span.from.at, now).toMillis() / step(span)
    fun progress(span: PrayerSpan, now: Instant) = span.progress(span.from.at.plusMillis(steps(span, now) * step(span)))
    /** When it moves next, or the next prayer comes in. */
    fun next(span: PrayerSpan, now: Instant): Instant = minOf(span.to.at, span.from.at.plusMillis((steps(span, now) + 1) * step(span)))
}

data class TrackerView(
    /** Whose ticks these are; a tap changes theirs and nobody else's. */
    val person: String, val day: LocalDate, val isLastNight: Boolean, val ticks: List<Tick>, val streak: Int, val isExcused: Boolean,
) {
    data class Tick(val kind: PrayerKind, val time: String, val isPrayed: Boolean, val isOpen: Boolean) {
        val state get() = if (isPrayed) "Prayed" else if (isOpen) "Not ticked" else "Not time yet"
    }

    val count = ticks.count { it.isPrayed }
    val status get() = if (isExcused) "Excused today" else if (count == ticks.size) "All five prayed" else "$count of 5 prayed"
    val streakText get() = "$streak ${if (streak == 1) "day" else "days"} streak"
    /** An excused day keeps its ticks, but there is nothing to do. */
    fun canTap(tick: Tick) = !isExcused && (tick.isPrayed || tick.isOpen)

    companion object {
        fun of(now: Instant, place: Place, zone: ZoneId, person: String, history: PrayerHistory, time: (Instant) -> String): TrackerView {
            val today = PrayerDay.at(now, place, zone)
            val times = PrayerTimes.on(today.day, place, zone).filter { it.kind.isPrayer }
            return TrackerView(
                person, today.day, today.isLastNight,
                times.map { Tick(it.kind, time(it.at), history.isPrayed(it.kind, today.day), today.isOpen(it.kind, now)) },
                history.streak(today.day), history.isExcused(today.day),
            )
        }
    }
}

/** Where somebody stopped reading, in words, kept so that a widget never has to load the Qur'an's text. */
@Serializable
data class ReadingText(/** What it was made from. */ val key: String, val title: String, val detail: String)

data class QuranView(val label: String, val title: String, val reciter: String, /** Something is playing or paused. */ val isOn: Boolean, val canPause: Boolean) {
    companion object {
        /** [reading]: null for somebody who has not read yet. */
        fun of(now: QuranPlayback.Now, reading: ReadingText?): QuranView = when (now.status) {
            QuranPlayback.Status.Idle ->
                if (reading == null) QuranView("Read the Qur'an", "By surah, or page by page in a mushaf", now.reciter, isOn = false, canPause = false)
                else QuranView(reading.title, reading.detail, now.reciter, isOn = false, canPause = false)
            QuranPlayback.Status.Paused -> QuranView("Paused", now.place ?: "Starting…", now.reciter, isOn = true, canPause = false)
            QuranPlayback.Status.Loading, QuranPlayback.Status.Playing -> QuranView("Now Playing", now.place ?: "Starting…", now.reciter, isOn = true, canPause = true)
        }
    }
}

/** The verse or the hadith of a [day]. [font]: the key of the Arabic font chosen in the app. [language]: of the translation and the reference. */
data class DailyView(
    val kind: Kind, val arabic: String, val english: String, val urdu: String, val reference: String, val urduReference: String,
    val day: LocalDate, val font: String, val language: SupportLanguage = SupportLanguage.English,
) {
    enum class Kind(val title: String, val share: String) {
        Verse("Verse of the day", "Share verse"), Hadith("Hadith of the day", "Share hadith")
    }

    val isUrdu get() = language == SupportLanguage.Urdu
    /** Opens the app on the share preview of what is shown, which can still be yesterday's just after midnight. */
    val link get() = (if (kind == Kind.Verse) Links.SHARE_VERSE else Links.SHARE_HADITH) + "?day=${day.toEpochDay()}"

    companion object {
        fun of(verse: DailyVerse, day: LocalDate, font: String, language: SupportLanguage = SupportLanguage.English) =
            DailyView(Kind.Verse, verse.arabic, verse.english, verse.urdu, verse.reference, verse.urduReference, day, font, language)

        fun of(hadith: LearnDua, day: LocalDate, font: String, language: SupportLanguage = SupportLanguage.English) = hadith.lines.first().let {
            DailyView(Kind.Hadith, it.ar, it.en, it.ur, hadith.reference(SalahLanguage.English), hadith.reference(SalahLanguage.Urdu), day, font, language)
        }
    }
}

data class QiblaView(val degrees: Int, val point: String) {
    val text get() = "$degrees° $point"
    val spoken get() = "Qibla: $degrees degrees clockwise from true north"

    companion object {
        fun of(place: Place): QiblaView {
            val bearing = Qibla.bearing(place.latitude, place.longitude)
            return QiblaView(bearing.roundToInt() % 360, Qibla.compassPoint(bearing))
        }
    }
}

/** When a widget changes by itself. */
enum class Turns {
    /** With each step of the [Bar], at each prayer and sunrise, and at midnight. */
    Steps,
    /** At each prayer, which includes the tracker's new day at Fajr, and at midnight. */
    Prayers,
    /** At midnight. */
    Days,
    /** Only when something in the app does. */
    Never;

    companion object {
        /** The next moment that any of these change; null when none will. */
        fun next(turns: Collection<Turns>, now: Instant, place: Place, zone: ZoneId): Instant? {
            val midnight = now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant()
            return when {
                Steps in turns -> minOf(midnight, Bar.next(PrayerTimes.span(now, place, zone), now))
                Prayers in turns -> minOf(midnight, PrayerTimes.next(now, place, zone).at)
                Days in turns -> midnight
                else -> null
            }
        }
    }
}

/** For the widget picker: an afternoon in Lahore, and nobody's own data. */
object Samples {
    private val times = listOf("5:32 AM", "12:01 PM", "3:20 PM", "5:05 PM", "6:35 PM")
    val prayer = PrayerView("Sun, 27 Dec", "18 Rajab", PrayerKind.Dhuhr, "12:01 PM", PrayerKind.Asr, "3:20 PM", null, 0.5f,
        PrayerKind.daily.mapIndexed { i, kind -> PrayerView.Line(kind, times[i]) }.filter { it.kind != PrayerKind.Dhuhr && it.kind != PrayerKind.Asr })
    val tracker = TrackerView("", LocalDate.ofEpochDay(0), false, PrayerKind.daily.mapIndexed { i, kind -> TrackerView.Tick(kind, times[i], i < 2, i < 2) }, 6, false)
    val quran = QuranView("15-Line Mushaf", "Page 293 · Al-Kahf 18:10", "Mishary Rashid Alafasy", isOn = false, canPause = false)
    val verse = DailyView.of(DailyVerse.all[1], LocalDate.ofEpochDay(0), "indopak")
    val hadith = DailyView(
        DailyView.Kind.Hadith, "خَيْرُكُمْ مَنْ تَعَلَّمَ الْقُرْآنَ وَعَلَّمَهُ", "The best of you are those who learn the Qur’an and teach it.",
        "تم میں سب سے بہتر وہ ہے جو قرآن سیکھے اور سکھائے۔", "Bukhari 5027 · Sahih", "صحیح بخاری \u20685027\u2069", LocalDate.ofEpochDay(0), "indopak",
    )
    val qibla = QiblaView(260, "W")
}
