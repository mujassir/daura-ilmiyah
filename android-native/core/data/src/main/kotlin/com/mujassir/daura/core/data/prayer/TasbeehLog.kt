package com.mujassir.daura.core.data.prayer

import com.mujassir.daura.core.data.db.PrayerDao
import com.mujassir.daura.core.data.db.TasbeehEntity
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.setting
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Something to count: a dhikr with a target, or the free counter without one. The names, words and targets are those of
 * the iPhone app (TasbeehLog.swift).
 */
enum class Dhikr(
    /** Kept with the counts, so it never changes. */
    val id: String, val title: String, val arabic: String = "", val meaning: String = "", val source: String = "",
    /** How often it is said in one round; null for the free counter. */
    val target: Int? = null,
) {
    SubhanAllah("subhanallah", "Subḥānallāh", "سُبْحَانَ اللَّهِ", "Glory be to Allah", "After salah · Muslim", 33),
    Alhamdulillah("alhamdulillah", "Alḥamdulillāh", "الْحَمْدُ لِلَّهِ", "All praise is for Allah", "After salah · Muslim", 33),
    AllahuAkbar("allahuakbar", "Allāhu akbar", "اللَّهُ أَكْبَرُ", "Allah is the Greatest", "After salah · Muslim", 34),
    BiHamdihi("bihamdihi", "Subḥānallāhi wa biḥamdih", "سُبْحَانَ اللَّهِ وَبِحَمْدِهِ", "Glory be to Allah, and praise is His", "100 times a day · Bukhari, Muslim", 100),
    Tahlil(
        "tahlil", "Lā ilāha illallāh",
        "لَا إِلَهَ إِلَّا اللَّهُ وَحْدَهُ لَا شَرِيكَ لَهُ، لَهُ الْمُلْكُ وَلَهُ الْحَمْدُ، وَهُوَ عَلَى كُلِّ شَيْءٍ قَدِيرٌ",
        "There is no god but Allah alone, without partner; His is the dominion and His is the praise, and He has power over all things",
        "100 times a day · Bukhari, Muslim", 100,
    ),
    Istighfar("istighfar", "Astaghfirullāh", "أَسْتَغْفِرُ اللَّهَ", "I ask Allah for forgiveness", "100 times a day · Muslim", 100),
    Free("free", "Free Counter");

    /** The dhikr that comes after a full round, for those said one after the other after salah. */
    val next: Dhikr? get() = when (this) { SubhanAllah -> Alhamdulillah; Alhamdulillah -> AllahuAkbar; AllahuAkbar -> SubhanAllah; else -> null }

    /** What the ring shows after [total] in the day: a full round starts again from 0. */
    fun inRound(total: Int) = if (target == null) total else total % target

    /** The full rounds in [total]. */
    fun rounds(total: Int) = if (target == null) 0 else total / target

    companion object { fun of(id: String?) = entries.firstOrNull { it.id == id } ?: SubhanAllah }
}

/** What one person counted on each day. */
data class TasbeehHistory(private val days: Map<LocalDate, Map<Dhikr, Int>> = emptyMap()) {
    fun count(dhikr: Dhikr, day: LocalDate) = days[day]?.get(dhikr) ?: 0
    fun total(day: LocalDate) = days[day]?.values?.sum() ?: 0
    /** Every full round of the day, whichever dhikr it was of. */
    fun rounds(day: LocalDate) = days[day]?.entries?.sumOf { (dhikr, count) -> dhikr.rounds(count) } ?: 0
}

/**
 * How often each person said each dhikr (agreed rule A1). Kept on this phone and never synced. A person is
 * [com.mujassir.daura.core.data.people.Who.person], and a day is that of the prayers: [PrayerDay].
 */
@Singleton
class TasbeehLog @Inject constructor(private val dao: PrayerDao, private val settings: AppSettings) {
    private val lock = Mutex()
    /** The dhikr each person counted last since the app started, for [undo]. Choosing another forgets it. */
    private val last = MutableStateFlow<Map<String, Dhikr>>(emptyMap())

    fun history(person: String): Flow<TasbeehHistory> = dao.tasbeeh(person).map { rows ->
        TasbeehHistory(
            rows.mapNotNull { row ->
                // One of a later version is kept, and does not show.
                val dhikr = Dhikr.entries.firstOrNull { it.id == row.dhikr } ?: return@mapNotNull null
                runCatching { Triple(LocalDate.parse(row.day), dhikr, row.count) }.getOrNull()
            }.groupBy({ it.first }, { it.second to it.third }).mapValues { it.value.toMap() },
        )
    }.distinctUntilChanged()

    /** The dhikr this person is counting. */
    fun chosen(person: String): Flow<Dhikr> = settings.flow(CHOSEN.of(person)).map(Dhikr::of)

    /** The dhikr whose count [undo] takes back. */
    fun undoes(person: String): Flow<Dhikr> = combine(last, chosen(person)) { last, chosen -> last[person] ?: chosen }.distinctUntilChanged()

    private fun now(person: String) = Dhikr.of(settings[CHOSEN.of(person)])

    /** Counts one of the chosen dhikr. After a full round, those said after salah go on to the next one. */
    suspend fun add(person: String, day: LocalDate) = lock.withLock {
        val dhikr = now(person)
        val count = change(person, day, dhikr) { it + 1 }
        last.update { it + (person to dhikr) }
        dhikr.next?.let { if (dhikr.inRound(count) == 0) settings[CHOSEN.of(person)] = it.id }
    }

    /** Takes the last count back, and goes back to its dhikr if that round was full. */
    suspend fun undo(person: String, day: LocalDate) = lock.withLock {
        val dhikr = last.value[person] ?: now(person)
        change(person, day, dhikr) { it - 1 }
        settings[CHOSEN.of(person)] = dhikr.id
    }

    /** Clears the chosen dhikr's count of the day. */
    suspend fun reset(person: String, day: LocalDate) = lock.withLock {
        change(person, day, now(person)) { 0 }
        last.update { it - person }
    }

    suspend fun choose(person: String, dhikr: Dhikr) = lock.withLock {
        last.update { it - person }
        settings[CHOSEN.of(person)] = dhikr.id
    }

    private suspend fun change(person: String, day: LocalDate, dhikr: Dhikr, edit: (Int) -> Int): Int {
        val count = maxOf(0, edit(dao.tasbeeh(person, day.toString(), dhikr.id) ?: 0))
        if (count == 0) dao.deleteTasbeeh(person, day.toString(), dhikr.id) else dao.put(TasbeehEntity(person, day.toString(), dhikr.id, count))
        return count
    }

    companion object {
        const val SHOWN_DAYS = 14
        private val CHOSEN = setting("tasbeeh.dhikr", Dhikr.SubhanAllah.id)
    }
}
