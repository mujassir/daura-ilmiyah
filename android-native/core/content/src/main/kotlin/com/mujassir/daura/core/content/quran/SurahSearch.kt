package com.mujassir.daura.core.content.quran

import java.text.Normalizer

/**
 * Finds surahs by name however it is spelled: Ya-sin, Yaasin and yaseen are one name, and so are Al Bakara and Al-Baqarah.
 * Also by number, by the English meaning, in Arabic or Urdu, and by the other names people use. For the Qur'an screen; the
 * rules and names are those of the iPhone app's `SurahSearch.swift`. Made once, by [QuranContent.surahSearch].
 */
class SurahSearch internal constructor(chapters: List<Chapter>) {
    private class Entry(
        val chapter: Chapter,
        /** The names as they sound, see [sound]. */ val sounds: List<String>,
        /** The names in Arabic letters, without vowels. */ val arabic: List<String>,
    )

    private val entries = chapters.map { chapter ->
        val (arabic, latin) = otherNames[chapter.id].orEmpty().partition(::isArabic)
        Entry(chapter, (listOf(chapter.name) + latin).map(::sound), (listOf(chapter.arabic) + arabic).map(QuranSearch::fold))
    }

    /** The surahs that fit, the best first. All of them for nothing typed. */
    fun find(query: String): List<Chapter> {
        val typed = query.trim()
        if (typed.isEmpty()) return entries.map { it.chapter }
        typed.toIntOrNull()?.let { number -> return entries.filter { it.chapter.id == number }.map { it.chapter } }
        if (isArabic(typed)) return findArabic(typed)
        return findLatin(typed).ifEmpty {
            // The article written on to the name, such as "almulk" or "annisa".
            val name = withoutJoinedArticle(typed) ?: return findTypos(sound(typed))
            findLatin(name).ifEmpty { findTypos(sound(name)) }
        }
    }

    /** Those of [parahs] that fit: by the surah they start in, or by their own number, as "7", "Parah 7" or "Juz 7". */
    fun parahs(query: String, parahs: List<Juz>): List<Juz> {
        val typed = query.trim()
        if (typed.isEmpty()) return parahs
        typed.toIntOrNull()?.let { number -> return parahs.filter { it.number == number } }
        // First, or a guess at a misspelled name would find Baraah for "Parah".
        parahs.filter { "Parah ${it.number}".equals(typed, true) || "Juz ${it.number}".equals(typed, true) }.let { if (it.isNotEmpty()) return it }
        val surahs = find(typed).map { it.id }.toSet()
        return parahs.filter { it.surah in surahs }
    }

    // Ways to match

    private fun findLatin(query: String): List<Chapter> {
        val word = query.lowercase()
        val sound = sound(query)
        return ranked { entry ->
            val meaning = entry.chapter.meaning.lowercase()
            when {
                sound.isNotEmpty() && sound in entry.sounds -> 0
                // "cow" is the surah that means it, before names that only begin alike.
                word in words(meaning) -> 1
                sound.isNotEmpty() && entry.sounds.any { it.startsWith(sound) } -> 2
                entry.chapter.name.contains(query, ignoreCase = true) || meaning.contains(word) -> 3
                sound.length >= 3 && entry.sounds.any { sound in it } -> 3
                else -> null
            }
        }
    }

    private fun findArabic(query: String): List<Chapter> {
        val plain = QuranSearch.fold(query).removePrefix("سوره ")
        if (plain.isEmpty()) return emptyList()
        val named = "ال$plain"
        return ranked { entry ->
            when {
                entry.arabic.any { it == plain || it == named } -> 0
                entry.arabic.any { it.startsWith(plain) || it.startsWith(named) } -> 1
                entry.arabic.any { plain in it } -> 2
                else -> null
            }
        }
    }

    /** Only when nothing else fits: a wrong, missing or extra letter, two in a long name. Also in a name not yet typed to its end. */
    private fun findTypos(sound: String): List<Chapter> {
        if (sound.length < 4) return emptyList()
        val allowed = if (sound.length < 7) 1 else 2
        return ranked { entry ->
            entry.sounds.mapNotNull { name ->
                val (whole, start) = distances(sound, name)
                if (whole <= allowed) whole else if (start <= allowed) 10 + start else null
            }.minOrNull()
        }
    }

    /** The entries with a rank, the lowest first, and in the Qur'an's order where it is the same. */
    private fun ranked(rank: (Entry) -> Int?): List<Chapter> =
        entries.mapNotNull { entry -> rank(entry)?.let { it to entry.chapter } }.sortedBy { it.first }.map { it.second }

    private companion object {
        fun isArabic(text: String) = text.any { it in '\u0600'..'\u06FF' }
        fun words(text: String) = text.split(notLetters).filter { it.isNotEmpty() }
        val notLetters = Regex("\\P{L}+")
        val marks = Regex("\\p{M}+")

        val articles = setOf("al", "an", "ar", "as", "ash", "at", "ath", "ad", "adh", "az", "ul", "el")
        val titles = setOf("surah", "surat", "sura", "surath", "soorah", "soora", "soorat")

        /** Letters that are written for the same sound, in the order they are replaced. */
        val same = listOf(
            "ee" to "i", "oo" to "u", "ou" to "u", "aa" to "a", "ei" to "ai", "ay" to "ai", "ey" to "ai", "aw" to "au", "ow" to "au",
            "dh" to "z", "th" to "s", "kh" to "k", "gh" to "g", "sh" to "$", "ph" to "f",
            "q" to "k", "c" to "k", "w" to "v", "o" to "u", "e" to "i", "y" to "i",
        )

        /** A name in one spelling for all the ways it is written: "Yaseen" and "Ya-Sin" are "iasin". Without "Surah" and the article. */
        fun sound(name: String): String {
            val plain = Normalizer.normalize(name, Normalizer.Form.NFD).replace(marks, "").lowercase().filter { it !in "'’‘`ʿʾʼ" }
            var words = words(plain)
            if (words.size > 1 && words[0] in titles) words = words.drop(1)
            if (words.size > 1 && words[0] in articles) words = words.drop(1)
            val text = same.fold(words.joinToString("")) { text, (written, sound) -> text.replace(written, sound) }
            val letters = buildString { for (letter in text) if (letter != lastOrNull()) append(letter) }
            return if (letters.length > 2) letters.removeSuffix("h") else letters
        }

        fun withoutJoinedArticle(query: String): String? {
            val plain = query.lowercase()
            for (article in listOf("ash", "adh", "ath", "al", "an", "ar", "as", "at", "ad", "az")) {
                if (!plain.startsWith(article)) continue
                val name = plain.drop(article.length)
                // "annisa" has the article, "anfal" does not.
                if (name.length >= 3 && (article == "al" || name.first() == article.last() || name.startsWith(article.drop(1)))) return name
            }
            return null
        }

        /** How many letters differ between [a] and [b], and between [a] and the start of [b] that is nearest to it. */
        fun distances(a: String, b: String): Pair<Int, Int> {
            var previous = IntArray(b.length + 1) { it }
            for ((i, x) in a.withIndex()) {
                val row = IntArray(b.length + 1)
                row[0] = i + 1
                for ((j, y) in b.withIndex()) row[j + 1] = minOf(previous[j + 1] + 1, row[j] + 1, previous[j] + if (x == y) 0 else 1)
                previous = row
            }
            return previous.last() to previous.min()
        }

        /** Names in use besides the one the app shows, which no spelling rule would find. */
        val otherNames = mapOf(
            1 to listOf("Alhamd", "Hamd", "الحمد"),
            9 to listOf("Baraah", "Baraat", "براءة"),
            17 to listOf("Bani Israel", "Bani Israil", "بنی اسرائیل"),
            20 to listOf("طٰہٰ"),
            36 to listOf("یٰسین", "یاسین"),
            40 to listOf("Al-Mumin", "المؤمن"),
            41 to listOf("Ha Meem Sajdah", "Ha Mim Sajda", "حم السجدہ"),
            47 to listOf("Qital", "القتال"),
            67 to listOf("Tabarak", "تبارک"),
            68 to listOf("Noon", "ن"),
            76 to listOf("Ad-Dahr", "الدھر"),
            94 to listOf("Inshirah", "Alam Nashrah", "الانشراح", "الم نشرح"),
            96 to listOf("Iqra", "اقرا"),
            97 to listOf("Qadar"),
            99 to listOf("Zilzal", "الزلزال"),
            111 to listOf("Lahab", "Abi Lahab", "Tabbat", "اللہب", "لہب", "تبت"),
        )
    }
}
