package com.mujassir.daura.core.data.prayer

import com.mujassir.daura.core.data.db.PrayerDao
import com.mujassir.daura.core.data.db.TasbeehTickEntity
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.setting
import java.time.LocalDate
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** A dhikr to tick off, with how often it is said. The names, words and numbers are those of the iPhone app (TasbeehLog.swift). */
enum class Dhikr(
    /** Kept with the ticks, so it never changes. */
    val id: String, val title: String, val arabic: String, val meaning: String, val source: String,
    /** How often it is said: after each salah, or in the day. */
    val target: Int,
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
    Istighfar("istighfar", "Astaghfirullāh", "أَسْتَغْفِرُ اللَّهَ", "I ask Allah for forgiveness", "100 times a day · Muslim", 100);

    /** A long dhikr's opening words, where the whole of it has no room. */
    val opening get() = arabic.substringBefore(" وَحْدَهُ")

    companion object {
        /** The three said one after the other after each salah. They share one tick for each salah. */
        val afterSalah = listOf(SubhanAllah, Alhamdulillah, AllahuAkbar)
        /** Those said once in the day, each with a tick of its own. The longest is last. */
        val daily = listOf(BiHamdihi, Istighfar, Tahlil)
    }
}

/**
 * The duas said every morning and every evening. [duas] are ids of the set "Morning and evening" of Duas, where their words,
 * meanings and sources are. They are the list until a person adds or removes some: [TasbeehHistory.duas]. The screen puts
 * the shortest first. The same lists are in the iPhone app (TasbeehLog.swift).
 */
enum class Azkar(/** Kept with the ticks, so it never changes. */ val key: String, val title: String, val duas: List<String>) {
    Morning("morning", "Morning azkar", listOf("morning", "day-begins", "best-forgiveness", "protection", "health", "as-many-as-creation", "hundred-tasbih")),
    /** Without "day-begins", whose words are for the morning, and "as-many-as-creation", which is only for the morning. */
    Evening("evening", "Evening azkar", listOf("evening", "best-forgiveness", "protection", "health", "hundred-tasbih"));

    companion object {
        /** The set of Duas that they are all from, until others are added. */
        const val SET = "morning"
    }
}

/** One thing to tick off. [mark] is what is kept, as in the iPhone app. */
sealed interface TasbeehItem {
    val mark: String

    data class AfterSalah(val kind: PrayerKind) : TasbeehItem { override val mark get() = "salah.${kind.key}" }
    data class Daily(val dhikr: Dhikr) : TasbeehItem { override val mark get() = dhikr.id }
    /** [dua]: its id. Many are said both in the morning and in the evening, each with a tick of its own. */
    data class Dua(val azkar: Azkar, val dua: String) : TasbeehItem { override val mark get() = "azkar.${azkar.key}.$dua" }
}

/** What one person ticked on each day. [lists]: the ids of the duas they chose for the morning and the evening, where these are not the app's own. */
data class TasbeehHistory(private val days: Map<LocalDate, Set<String>> = emptyMap(), private val lists: Map<Azkar, List<String>> = emptyMap()) {
    fun duas(azkar: Azkar) = lists[azkar] ?: azkar.duas
    fun isTicked(item: TasbeehItem, day: LocalDate) = days[day]?.contains(item.mark) == true
    fun isTicked(kind: PrayerKind, day: LocalDate) = isTicked(TasbeehItem.AfterSalah(kind), day)
    fun isTicked(dhikr: Dhikr, day: LocalDate) = isTicked(TasbeehItem.Daily(dhikr), day)
    /** After how many of the day's five salah the tasbeeh were said. */
    fun salah(day: LocalDate) = PrayerKind.daily.count { isTicked(it, day) }
    fun daily(day: LocalDate) = Dhikr.daily.count { isTicked(it, day) }
    /** How many of the morning's or the evening's duas were said, of those in the list now. */
    fun azkar(azkar: Azkar, day: LocalDate) = duas(azkar).count { isTicked(TasbeehItem.Dua(azkar, it), day) }
}

/**
 * Which tasbeeh each person ticked (agreed rule A1). Kept on this phone and never synced. A person is
 * [com.mujassir.daura.core.data.people.Who.person], and a day is that of the prayers: [PrayerDay].
 */
@Singleton
class TasbeehLog @Inject constructor(private val dao: PrayerDao, private val settings: AppSettings) {
    fun history(person: String): Flow<TasbeehHistory> = combine(days(person), lists(person), ::TasbeehHistory).distinctUntilChanged()

    private fun days(person: String) = dao.tasbeeh(person).map { rows ->
        rows.mapNotNull { row -> runCatching { LocalDate.parse(row.day) to row.item }.getOrNull() }.groupBy({ it.first }, { it.second }).mapValues { it.value.toSet() }
    }

    /** The ids with commas between them. Not there while the list is the app's own, and empty when every dua was removed. */
    private fun list(person: String, azkar: Azkar) = setting("tasbeeh.azkar.${azkar.key}", azkar.duas.joinToString(",")).of(person)
    private fun ids(kept: String) = kept.split(',').filter { it.isNotEmpty() }
    private fun lists(person: String): Flow<Map<Azkar, List<String>>> =
        combine(Azkar.entries.map { azkar -> settings.flow(list(person, azkar)).map { azkar to ids(it) } }) { it.toMap() }

    /** Adds a dua to a person's morning or evening, or removes it. Its ticks stay, and count again once it is back. */
    fun choose(person: String, azkar: Azkar, dua: String, isIn: Boolean) {
        val setting = list(person, azkar)
        val others = ids(settings[setting]) - dua
        val chosen = if (isIn) others + dua else others
        if (chosen.toSet() == azkar.duas.toSet()) settings.remove(setting) else settings[setting] = chosen.joinToString(",")
    }

    /** Back to the app's own list. */
    fun resetDuas(person: String, azkar: Azkar) = settings.remove(list(person, azkar))

    /** Ticks it, or takes the tick back. */
    suspend fun toggle(person: String, item: TasbeehItem, day: LocalDate) = dao.toggle(TasbeehTickEntity(person, day.toString(), item.mark))

    companion object {
        /** How many days can be looked back on and ticked: two weeks, today among them. */
        const val SHOWN_DAYS = 14
    }
}
