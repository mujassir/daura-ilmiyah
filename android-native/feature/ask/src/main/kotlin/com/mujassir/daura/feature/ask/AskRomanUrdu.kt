package com.mujassir.daura.feature.ask

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A question in Latin letters, written in Urdu: "walidain ke bare mein ayat" is والدین کے بارے میں آیات.
 *
 * The words are from the app's own lessons (`ios/tools/roman_urdu.py`), so it works on the phone. A word spelled in another way is
 * matched by its sound. The same as the iPhone app's `AskRomanUrdu.swift`: change both together.
 */
@Singleton
class AskRomanUrdu @Inject constructor(@ApplicationContext private val context: Context) {
    private class Entry(val sound: String, val urdu: String, val count: Int)

    private val entries: Map<String, Entry> by lazy {
        context.assets.open("ask-roman-urdu.txt").bufferedReader().useLines { lines ->
            lines.map { it.split('\t') }.filter { it.size == 3 }.associate { (roman, urdu, count) -> roman to Entry(sound(roman), urdu, count.toIntOrNull() ?: 0) }
        }
    }
    /** The words by their consonants, which are heard more surely than the vowels. */
    private val byFrame by lazy { entries.values.groupBy { frame(it.sound) } }

    /** Reads the words, so that the first question does not wait for them. Not on the main thread. */
    fun prepare() { byFrame }

    /** Something typed. null when a word is not known, or the question is in English. */
    fun urdu(question: String): String? {
        val words = split(question)
        if (words.isEmpty() || words.any { !isLatin(it) }) return null
        topic(words)?.let { return it }
        if (words.any { it in english } || words.none { word -> word.any(Char::isLetter) }) return null
        // Without one of the small words of Urdu, an English word could be taken for an Urdu one that sounds like it.
        val isUrdu = words.any { it in particles }
        return words.map { word -> if (word.all(Char::isDigit)) word else known(word) ?: (if (isUrdu) near(word) else null) ?: return null }.joinToString(" ")
    }

    /**
     * Something spoken in Urdu, when the recogniser wrote it in Latin letters. A word that is not known stays as it was heard, and
     * Urdu letters stay as they are.
     */
    fun heard(text: String): String {
        val words = split(text)
        val urdu = words.map { word -> if (isLatin(word) && word.any(Char::isLetter)) known(word) ?: near(word) else word }
        if (words.isEmpty() || urdu.count { it != null } * 2 < words.size) return text
        return urdu.zip(words) { one, word -> one ?: word }.joinToString(" ")
    }

    /** As it is spelled in the lessons, or in another way that sounds the same and can only be one word. */
    private fun known(word: String): String? {
        entries[word]?.let { return it.urdu }
        val sound = sound(word)
        return byFrame[frame(sound)].orEmpty().filter { it.sound == sound }.map { it.urdu }.distinct().singleOrNull()
    }

    /** The word that sounds most like it; the one used most, when several do. */
    private fun near(word: String): String? {
        val sound = sound(word)
        val alike = byFrame[frame(sound)].orEmpty()
        if (sound.length < 3) return alike.filter { it.sound == sound }.maxByOrNull { it.count }?.urdu
        val limit = minOf(1.5, 0.3 * sound.length)
        return alike.map { it to distance(sound, it.sound) }.filter { it.second <= limit }.minWithOrNull(compareBy({ it.second }, { -it.first.count }))?.first?.urdu
    }

    private companion object {
        fun isLatin(word: String) = word.all { it.code < 128 }

        fun split(text: String): List<String> = text.lowercase().filter { it !in "'’ʼ" }.split(between).filter { it.isNotEmpty() }
        val between = Regex("[^\\p{L}\\p{N}\\p{Mn}]+")

        // Sound

        val spellings = listOf(
            "sh" to "S", "kh" to "K", "gh" to "G", "ch" to "C", "ph" to "f", "aa" to "a", "ee" to "i", "oo" to "u", "ou" to "u", "au" to "o",
            "ay" to "e", "ey" to "e", "ei" to "e", "ai" to "e", "w" to "v",
        )
        /** "baray" and "baare" are "bare": long and double letters are written in many ways. S, K, G and C are sh, kh, gh and ch. */
        fun sound(word: String): String = single(spellings.fold(word) { sound, (letters, one) -> sound.replace(letters, one) })
        fun single(text: String) = buildString { for (letter in text) if (isEmpty() || last() != letter) append(letter) }

        val alike = mapOf('S' to 's', 'K' to 'k', 'q' to 'k', 'G' to 'g', 'x' to 'k')
        const val SOFT = "aeiouhy"
        fun plain(letter: Char) = alike[letter] ?: letter
        fun frame(sound: String): String = single(sound.map(::plain).filter { it !in SOFT }.joinToString(""))

        /** How differently two words with the same consonants are said: half for a vowel more, less or changed. */
        fun distance(a: String, b: String): Double {
            val row = DoubleArray(b.length + 1) { it.toDouble() }
            for (one in a) {
                var last = row[0]
                row[0] += 1.0 // the first sound of a word is heard well
                b.forEachIndexed { at, other ->
                    val change = when {
                        one == other -> 0.0
                        plain(one) == plain(other) -> if (one in "SKG" || other in "SKG") 0.75 else 0.25
                        one in SOFT && other in SOFT -> 0.5
                        else -> 2.0
                    }
                    val best = minOf(last + change, row[at + 1] + (if (one in SOFT) 0.5 else 1.0), row[at] + (if (other in SOFT) 0.5 else 1.0))
                    last = row[at + 1]
                    row[at + 1] = best
                }
            }
            return row[b.length]
        }

        val particles = setOf("ke", "kay", "ki", "ka", "ko", "mein", "bare", "baare", "barey", "baray", "hai", "hain", "aur", "kya", "se", "kahan", "kaise")
        /** Words that make a question English, though some are also Urdu words in Latin letters. */
        val english = setOf("the", "about", "what", "where", "when", "how", "who", "why", "does", "of", "and", "with", "for", "show", "open", "my", "are", "from", "tell", "find", "good")

        /** "Ayat about patience", which Daura suggests itself, has its Urdu here. */
        fun topic(words: List<String>): String? {
            val topic = if (words.size >= 3 && words[1] == "about") topics[words.drop(2).joinToString(" ")] else null
            return when (words[0]) {
                "ayat", "ayah", "verses", "verse" -> topic?.let { "$it کے بارے میں آیات" }
                "hadith", "hadees", "ahadith" -> topic?.let { "$it کے بارے میں احادیث" }
                else -> null
            }
        }
        val topics = mapOf(
            "patience" to "صبر", "prayer" to "نماز", "parents" to "والدین", "paradise" to "جنت", "gratitude" to "شکر", "good character" to "اچھے اخلاق",
            "charity" to "صدقہ", "forgiveness" to "معافی", "fasting" to "روزے", "friendship" to "دوستی", "kindness" to "حسن سلوک", "kindness to parents" to "والدین سے حسن سلوک",
            "knowledge" to "علم", "marriage" to "نکاح", "death" to "موت", "honesty" to "سچائی", "hope" to "امید", "hardship" to "مشکلات", "anger" to "غصے",
            "backbiting" to "غیبت", "trust in allah" to "اللہ پر توکل", "repentance" to "توبہ", "neighbours" to "پڑوسیوں", "orphans" to "یتیموں",
            "the day of judgement" to "قیامت کے دن", "zakat" to "زکوٰۃ", "hajj" to "حج", "sabr" to "صبر", "shukr" to "شکر", "tawakkul" to "توکل",
            "tasbeeh" to "تسبیح",
        )
    }
}
