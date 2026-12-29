package com.mujassir.daura.feature.tazkiyah

import com.mujassir.daura.core.content.ContentFiles
import com.mujassir.daura.core.content.prayer.SalahText
import java.text.Normalizer
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * What the app knows about each practice in Self Tazkiyah (issue #59): `tazkiyah.json`, the same file as on iPhone. It judges
 * nobody. There is no score, and the matters of creed have nothing to tick.
 */
@Serializable
data class TazkiyahBook(
    val version: String,
    /** Whether a scholar has approved the texts. Until then every page says that they are a draft. */
    val reviewed: Boolean,
    val review: SalahText, val about: SalahText, val restitution: SalahText, val support: SalahText,
    /** The entries that show [support] first. */
    val supportFor: List<String>,
    val mercy: SalahText, val tawbahQuran: List<Passage>,
    val categories: List<Named>, val levels: List<Level>, val steps: List<Named>, val habits: List<Named>, val prompts: List<Named>, val entries: List<Entry>,
) {
    @Serializable data class Named(val id: String, val name: SalahText)
    /** How grave a practice is, after the catalogue's own wording ([Entry.ruling]). [rank]: 5 is the gravest, 0 is not a sin. */
    @Serializable data class Level(val id: String, val rank: Int, val name: SalahText, val about: SalahText)
    @Serializable data class Passage(val surah: Int, val from: Int, val to: Int, val note: SalahText? = null) {
        val numbers get() = if (from == to) "$surah:$from" else "$surah:$from–$to"
    }
    @Serializable
    data class Entry(
        /** Kept with what a person writes, so it must stay: "TZ-012". */
        val id: String, val category: String, val level: String,
        /** Whether one may ask oneself about it. Not for matters of creed, which are only to read. */
        val assess: Boolean,
        /** Whether it takes something from another person, whose right is then to be restored. */
        val rights: Boolean,
        val ar: String, val title: SalahText,
        /** The classification as the catalogue words it. */
        val ruling: SalahText,
        val question: SalahText, val answer: SalahText,
        /** What it does not mean, and its exceptions. */
        val note: SalahText? = null,
        val quran: List<Passage>,
        /** Book and number, as `HadithLibrary.find` takes them: "Muslim 2589". */
        val hadith: List<String>,
        /** Why there is no hadith, where there is none. */
        @SerialName("hadithNote") val hadithNote: SalahText? = null,
        val habits: List<String>,
    )

    val assessed get() = entries.filter { it.assess }
    fun entry(id: String) = entries.firstOrNull { it.id == id }
    fun level(entry: Entry) = levels.first { it.id == entry.level }
    fun habit(id: String) = habits.firstOrNull { it.id == id }
    /** The steps of repentance for an entry: restoring rights only where there may be some. */
    fun steps(entry: Entry) = steps.filter { it.id != "restore" || entry.rights }

    /** Those with all the words, in any language, in a category and of a level where one is chosen. */
    fun find(query: String, category: String? = null, level: String? = null): List<Entry> {
        val words = plain(query).split(' ').filter { it.isNotEmpty() }
        return entries.filter { entry ->
            if (category != null && entry.category != category || level != null && entry.level != level) return@filter false
            if (words.isEmpty()) return@filter true
            val text = plain((listOf(entry.title, entry.question, entry.answer).flatMap { listOf(it.en, it.ro, it.ur) } + entry.ar).joinToString(" "))
            words.all { it in text }
        }
    }
}

private val marks = Regex("\\p{Mn}+")
/** For the search: without capitals and without the marks above and below letters. */
private fun plain(text: String) = Normalizer.normalize(text, Normalizer.Form.NFD).replace(marks, "").replace('’', '\'').lowercase()

@Singleton
class TazkiyahBooks @Inject constructor(private val files: ContentFiles) {
    @Volatile var now: TazkiyahBook? = null
        private set
    suspend fun book(): TazkiyahBook = now ?: files.json("tazkiyah.json", TazkiyahBook.serializer()).also { now = it }
}
