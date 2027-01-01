package com.mujassir.daura.core.audio

import com.mujassir.daura.core.content.quran.QuranText
import com.mujassir.daura.core.data.people.Who
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.Settings
import com.mujassir.daura.core.data.settings.setting

/**
 * A step of a Hifz drill, without any sound: an ayah, a silence to recite it from memory, both some times over, then the next
 * ayah. After the last one it starts again from the first. The same as `HifzDrillPlan.swift`.
 */
data class HifzDrillPlan(
    val surah: Int, /** The ayat to go through, in order. Never empty. */ val ayat: List<Int>,
    /** How often each ayah is recited, with a silence after each time. */ val times: Int = TIMES,
    private val place: Int = 0, /** Which time the ayah is being recited, from 1. */ val round: Int = 1,
    /** The silence, when it is the listener's turn. */ val isTurn: Boolean = false,
) {
    val ayah get() = ayat[place]

    /** From the ayah to its silence, and from the silence to what is recited next. */
    fun advanced(): HifzDrillPlan = if (!isTurn) copy(isTurn = true) else if (round < times) copy(round = round + 1, isTurn = false) else next()

    fun next() = at((place + 1) % ayat.size)
    /** At the first ayah it starts that one again. */
    fun previous() = at(maxOf(0, place - 1))
    /** The same ayah from its first time. */
    fun again() = at(place)
    private fun at(place: Int) = copy(place = place, round = 1, isTurn = false)

    fun isSame(other: HifzDrillPlan) = surah == other.surah && ayat == other.ayat && times == other.times

    /** What to remember to go on from this ayah another time. */
    val kept get() = "$surah:${ayat.joinToString(",")}:$ayah"

    /** What the car and the lock screen show. */
    fun title(surahName: String) = "Hifz · $surahName · Ayah $ayah"
    /** Under it: the reciter while he recites, then whose turn it is, and whether the microphone hears it. */
    fun subtitle(reciter: String, listening: Boolean) = if (isTurn) "Your turn · $round of $times${if (listening) " · Listening" else ""}" else reciter

    companion object {
        const val TIMES = 3

        /** [count]: how many ayat the surah has. [chosen]: those ticked in Hifz practice, or none for all. [kept]: where an earlier drill stopped; it goes on from there if it had the same ayat. */
        fun of(surah: Int, count: Int, chosen: Collection<Int> = emptyList(), times: Int = TIMES, kept: String = ""): HifzDrillPlan {
            val all = 1..maxOf(1, count)
            val plan = HifzDrillPlan(surah, chosen.filter { it in all }.distinct().sorted().ifEmpty { all.toList() }, maxOf(1, times))
            val place = plan.ayat.indexOf(kept.substringAfterLast(':').toIntOrNull())
            return if (place > 0) plan.at(place).takeIf { it.kept == kept } ?: plan else plan
        }

        /** How long the silence is, in milliseconds: a fifth longer than the ayah, as remembering takes time. */
        fun silence(ayah: Double): Double = maxOf(4_000.0, ayah * 1.2)
    }
}

/** What is chosen for Hifz in the car. Only for "Myself": it has nothing of a child's lessons, and saves no score. */
object HifzDrills {
    val times = setting("hifz.carTurns", HifzDrillPlan.TIMES)
    val listens = setting("hifz.carListens", true)
    /** Its own place, apart from where somebody listens or reads. */
    val place = setting("hifz.drill", "")
    /** The ayat ticked in Hifz practice, with commas; empty for all. */
    fun ayat(surah: Int) = setting("hifz.ayat.$surah", "")

    /** The drill to start: the surah asked for, or the one of Hifz practice, with the ayat ticked there. */
    fun plan(text: QuranText, settings: AppSettings, asked: Int? = null): HifzDrillPlan {
        val surah = (asked ?: settings[Settings.lastSurah.of(Who.MYSELF)]).takeIf { it in 1..114 } ?: 1
        val ticked = settings[ayat(surah).of(Who.MYSELF)].split(',').mapNotNull { it.trim().toIntOrNull() }
        return HifzDrillPlan.of(surah, text.chapter(surah)!!.ayat, ticked, settings[times], settings[place])
    }
}

/** Hears the listener in the silences of a drill. What it hears never changes the drill. The feature that checks recitations has it. */
interface DrillEar {
    /** It hears something now, and not only the silence an app gets that may not listen. */
    val isHearing: Boolean
    /** A new drill, which gets a record of its own. */
    fun begin(drill: HifzDrillPlan)
    /** Opens the phone's own microphone, if it was set up and Android allows it now. Otherwise the drill goes on without it. */
    suspend fun open()
    /** The listener's turn, until [rest]. [again]: the same turn goes on after a pause. */
    fun listen(drill: HifzDrillPlan, again: Boolean)
    fun rest()
    fun close()
}
