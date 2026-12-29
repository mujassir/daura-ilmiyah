package com.mujassir.daura.feature.quiz

import android.content.Context
import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.coroutines.delay

/** The times of a round in the player's own zone and the phone's own form. [now] is the server's time. */
class QuizTimes(private val locale: Locale, private val is24: Boolean, private val zone: ZoneId = ZoneId.systemDefault(), private val now: () -> Long) {
    private val clock = DateTimeFormatter.ofPattern(if (is24) "HH:mm" else "h:mm a", locale)
    private val long = DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMM"), locale)
    private val weekday = DateTimeFormatter.ofPattern("EEEE", locale)
    private fun at(time: Long) = Instant.ofEpochMilli(time).atZone(zone)

    fun time(time: Long): String = clock.format(at(time))
    /** Such as "Friday". */
    fun weekday(time: Long): String = weekday.format(at(time))
    /** The weekday within the next days, and the whole date for a quiz that is further away. */
    fun soon(time: Long) = if (ChronoUnit.DAYS.between(at(now()).toLocalDate(), at(time).toLocalDate()) in 0..6) weekday(time) else day(time)
    // A quiz still to come is "Today" or "Tomorrow" on those two days, by the player's own calendar, and its date before that.
    // Not for what is read later: results, the PDF, notifications and emails keep the date.

    /** "Today" or "Tomorrow", or null for any other day. */
    fun near(time: Long): String? = when (ChronoUnit.DAYS.between(at(now()).toLocalDate(), at(time).toLocalDate())) { 0L -> "Today"; 1L -> "Tomorrow"; else -> null }
    /** "Today", or such as "Friday, 8 January". [inSentence]: "today". */
    fun comingDay(time: Long, inSentence: Boolean = false) = near(time)?.let { if (inSentence) it.lowercase() else it } ?: day(time)
    /** "Today, 9:00 PM", or such as "Friday, 8 January, 9:00 PM". */
    fun coming(time: Long, inSentence: Boolean = false) = "${comingDay(time, inSentence)}, ${time(time)}"
    /** After a time: "today", or "on Friday". */
    fun comingOn(time: Long) = near(time)?.lowercase() ?: "on ${soon(time)}"
    /** After "Join": "today at 8:59 PM", or "on Friday at 8:59 PM". */
    fun comingShort(time: Long) = "${comingOn(time)} at ${time(time)}"
    /** Such as "Friday, 8 January". */
    fun day(time: Long): String = long.format(at(time))
    /** With the year, for what is kept: such as "Friday, 8 January 2027, 9:00 PM". */
    fun date(time: Long): String = "${DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "EEEEdMMMMyyyy"), locale).format(at(time))}, ${time(time)}"
    /** Such as "Friday, 8 January, 9:00 PM". */
    fun dayAndTime(time: Long) = "${day(time)}, ${time(time)}"

    /** Such as "in 2 days": days from a full day on, then hours, then minutes. */
    fun until(time: Long): String {
        val left = time - now()
        if (left < DAY) return within(left)
        return "in " + count(ChronoUnit.DAYS.between(at(now()).toLocalDate(), at(time).toLocalDate()), "day")
    }
    /** Such as "in 10 minutes". */
    fun within(left: Long): String {
        val minutes = (left + 30_000) / 60_000
        return when {
            minutes < 1 -> "in less than a minute"
            minutes < 60 -> "in " + count(minutes, "minute")
            else -> "in " + count(minutes / 60, "hour")
        }
    }
    private fun count(number: Long, name: String) = "$number $name${if (number == 1L) "" else "s"}"

    companion object {
        private const val DAY = 24 * 3_600_000L
        fun of(context: Context, clock: QuizClock) = QuizTimes(context.resources.configuration.locales[0], DateFormat.is24HourFormat(context), now = clock::now)
        /** "0:42". The last second counts as a whole one. */
        fun countdown(left: Long): String = ((left.coerceAtLeast(0) + 999) / 1000).let { "%d:%02d".format(Locale.ROOT, it / 60, it % 60) }
    }
}

@Composable
internal fun rememberTimes(clock: QuizClock): QuizTimes {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val is24 = DateFormat.is24HourFormat(context)
    val zone = ZoneId.systemDefault()
    return remember(locale, is24, zone) { QuizTimes(locale, is24, zone, clock::now) }
}

/** The server's time, at each of its full seconds while the screen shows. Read it where it is drawn. */
@Composable
internal fun rememberQuizNow(clock: QuizClock): State<Long> = rememberQuizNow(clock::now)

/** The same by another time: the demo counts by the phone's own. */
@Composable
internal fun rememberQuizNow(time: () -> Long): State<Long> {
    val now = remember { mutableLongStateOf(time()) }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner) {
        owner.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                now.longValue = time()
                delay(1000L - Math.floorMod(now.longValue, 1000L))
            }
        }
    }
    return now
}
