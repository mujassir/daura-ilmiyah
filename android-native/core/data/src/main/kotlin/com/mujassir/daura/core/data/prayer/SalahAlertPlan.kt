package com.mujassir.daura.core.data.prayer

import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.Settings
import com.mujassir.daura.core.data.settings.setting
import java.time.Duration
import java.time.Instant

/** When the Salah alert goes off, and how long after each salah time its iqamah is. The same rules as on iOS. */
data class SalahAlertPlan(
    val moment: Moment = Moment.Both,
    /** The bar from the salah time to iqamah, when iqamah is used. */
    val progress: Boolean = true,
    private val own: Map<PrayerKind, Int> = emptyMap(),
) {
    enum class Moment(val key: String, val title: String) { Salah("salah", "Salah time"), Iqamah("iqamah", "Iqamah"), Both("both", "Both") }

    /** Something to show at a set time: that a salah came in, or its iqamah. */
    data class Alert(val at: Instant, val kind: PrayerKind, /** The salah time it belongs to. */ val salah: Instant, val isIqamah: Boolean)

    val usesIqamah get() = moment != Moment.Salah
    /** Whether something should sound at the salah time. Otherwise the bar starts silently. */
    val announcesSalah get() = moment != Moment.Iqamah
    val isUsual get() = own.all { (kind, minutes) -> minutes == usual(kind) }

    fun minutes(kind: PrayerKind) = own[kind] ?: usual(kind)
    fun iqamah(prayer: PrayerMoment): Instant = prayer.at + Duration.ofMinutes(minutes(prayer.kind).toLong())
    fun with(kind: PrayerKind, minutes: Int) = copy(own = own + (kind to minutes.coerceIn(0, LONGEST)))
    fun reset() = copy(own = emptyMap())

    private fun hasBar(kind: PrayerKind) = progress && usesIqamah && minutes(kind) > 0

    /** Everything that happens for [prayers], soonest first. */
    fun alerts(prayers: List<PrayerMoment>): List<Alert> = prayers.filter { it.kind.isPrayer }.flatMap { prayer ->
        listOfNotNull(
            Alert(prayer.at, prayer.kind, prayer.at, false).takeIf { announcesSalah || hasBar(prayer.kind) },
            // With no wait the two would arrive together.
            Alert(iqamah(prayer), prayer.kind, prayer.at, true).takeIf { usesIqamah && (minutes(prayer.kind) > 0 || !announcesSalah) },
        )
    }.sortedBy { it.at }

    /** The salah whose bar fills now. */
    fun running(prayers: List<PrayerMoment>, now: Instant): PrayerMoment? = prayers.lastOrNull { it.kind.isPrayer && hasBar(it.kind) && it.at <= now && now < iqamah(it) }

    fun save(settings: AppSettings) {
        settings[MOMENT] = moment.key
        settings[PROGRESS] = progress
        for (kind in PrayerKind.daily) own[kind]?.let { settings[minutesOf(kind)] = it } ?: settings.remove(minutesOf(kind))
    }

    companion object {
        const val STEP = 5
        const val LONGEST = 60
        private val MOMENT = setting("salah-alert.at", "")
        private val PROGRESS = setting("salah-alert.progress", true)
        private fun minutesOf(kind: PrayerKind) = setting("salah-alert.iqamah.${kind.key}", 0)

        fun usual(kind: PrayerKind) = if (kind == PrayerKind.Maghrib) 5 else 15

        /** Someone who had reminders on before there was an iqamah keeps one alert, at the salah time. */
        fun load(settings: AppSettings) = SalahAlertPlan(
            Moment.entries.firstOrNull { it.key == settings[MOMENT] } ?: if (settings[Settings.azan]) Moment.Salah else Moment.Both,
            settings[PROGRESS],
            PrayerKind.daily.filter { settings.has(minutesOf(it)) }.associateWith { settings[minutesOf(it)].coerceIn(0, LONGEST) },
        )
    }
}
