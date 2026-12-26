package com.mujassir.daura.core.share

import com.mujassir.daura.core.content.hadith.FullHadith
import com.mujassir.daura.core.content.hadith.HadithEntry
import com.mujassir.daura.core.content.prayer.Dua
import com.mujassir.daura.core.content.prayer.LearnBook
import com.mujassir.daura.core.content.prayer.LearnDua
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.content.prayer.SalahText
import com.mujassir.daura.core.content.quran.QuranText
import com.mujassir.daura.core.data.reading.DailyVerse
import com.mujassir.daura.core.data.settings.SupportLanguage

// Share for an ayah, a hadith or a dua: a preview of the picture it is sent as, with its choices. The same as the iPhone app's
// `SharePreview.swift` and `SharePhoto.swift`: change both.

/** An ayah, a hadith or a dua, as the card and the text show it. */
data class SharePiece(
    val kind: Kind, val title: SalahText? = null, val parts: List<Part>, val source: SalahText,
    /** "Sahih", and who said so. */
    val grade: String? = null, val gradeBy: SalahText? = null, val strength: FullHadith.Strength? = null,
    /** Its verse index, for a whole ayah: its translations are the reader's. */
    val verse: Int? = null,
    /** The meaning it is read with in the app. */
    val language: SalahLanguage = SalahLanguage.English,
) {
    enum class Kind { Ayah, Hadith, Dua }

    /** A part said by itself; most have one. */
    data class Part(val who: SalahText? = null, val times: String? = null, val arabic: String, val pronunciation: String? = null, val meaning: SalahText = SalahText("", "", ""))

    /** The languages there is a meaning in. */
    val languages get() = listOf(SalahLanguage.English, SalahLanguage.Roman, SalahLanguage.Urdu).filter { language -> parts.any { it.meaning[language].isNotEmpty() } }
    val hasPronunciation get() = parts.any { !it.pronunciation.isNullOrEmpty() }

    companion object {
        /** A whole ayah, by its verse index. */
        fun ayah(verse: Int, text: QuranText): SharePiece {
            val name = text.reference(verse)
            return SharePiece(Kind.Ayah, parts = listOf(Part(arabic = "")), source = SalahText(name, "${text.chapterOf(verse).urdu} \u2068${text.key(verse)}\u2069", name), verse = verse)
        }

        /** The verse of the day, often a part of its ayah, with the translations it comes with. */
        fun daily(verse: DailyVerse, language: SupportLanguage) = SharePiece(
            Kind.Ayah, parts = listOf(Part(arabic = verse.arabic, meaning = SalahText(verse.english, verse.urdu, ""))), source = SalahText(verse.reference, verse.urduReference, verse.reference),
            language = if (language == SupportLanguage.Urdu) SalahLanguage.Urdu else SalahLanguage.English,
        )

        fun hadith(entry: HadithEntry, language: SalahLanguage): SharePiece {
            val hadith = entry.hadith
            val first = hadith.g?.firstOrNull { it.size > 1 }
            return SharePiece(
                Kind.Hadith, parts = listOf(Part(arabic = hadith.ar, meaning = SalahText(hadith.en, hadith.ur.orEmpty(), ""))),
                source = SalahText(entry.name, "${entry.book.ur} \u2068${hadith.n}\u2069", entry.name),
                // The grade the app shows beside the hadith, or else the first scholar's own words.
                grade = hadith.strength?.title ?: first?.get(1), gradeBy = first?.let { same("${it[1]}, by ${it[0]}") }, strength = hadith.strength, language = language,
            )
        }

        /** From Duas in Learn, or its Hadith. */
        fun learn(dua: LearnDua, book: LearnBook, language: SalahLanguage): SharePiece {
            fun by(language: SalahLanguage) = dua.judged(language).joinToString(" · ") { (who, how) -> "$who: $how" }
            return SharePiece(
                if (book == LearnBook.Duas) Kind.Dua else Kind.Hadith, dua.title,
                dua.lines.map { Part(it.who, it.times?.let { times -> "$times times" }, it.ar, it.tr, it.meaning) },
                SalahText(dua.source.joinToString(", "), dua.sourceUr.joinToString("، "), dua.source.joinToString(", ")),
                gradeBy = if (dua.grades.isEmpty()) null else SalahText(by(SalahLanguage.English), by(SalahLanguage.Urdu), by(SalahLanguage.Roman)), language = language,
            )
        }

        fun dua(dua: Dua) = SharePiece(Kind.Dua, english(dua.title), listOf(Part(times = dua.times, arabic = dua.arabic, pronunciation = dua.translit, meaning = english(dua.meaning))), english(dua.source))

        private fun same(text: String) = SalahText(text, text, text)
        private fun english(text: String) = SalahText(text, "", "")
    }
}

/** Everything on the card, ready to be drawn. */
data class ShareContent(
    val title: String?, val parts: List<Part>, val source: String, val grade: String?, val strength: FullHadith.Strength?,
    /** The scholar who graded it, and the translator. */
    val credits: List<String>,
    /** The language of the meaning, for its letters and direction. */
    val code: String,
    /** The title, the source and the headings are in Urdu. */
    val isUrdu: Boolean,
) {
    data class Part(
        val heading: String?, val arabic: String,
        /** The same in the spelling of the Madinah Mushaf, which only its own font can draw. */
        val hafs: String?, val pronunciation: String?, val meaning: String?,
    )

    /** The same as text, for sharing it without a picture. */
    val plain: String get() {
        val words = parts.map { listOfNotNull(it.heading, it.arabic, it.pronunciation, it.meaning).filter(String::isNotEmpty).joinToString("\n\n") }
        val foot = listOf("— $source" + (grade?.let { " ($it)" } ?: "")) + credits
        // The space that keeps a pause mark with its word is only for drawing.
        return (listOfNotNull(title) + words + foot.joinToString("\n")).joinToString("\n\n").replace('\u00A0', ' ')
    }
}
