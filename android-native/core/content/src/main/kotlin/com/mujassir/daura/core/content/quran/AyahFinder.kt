package com.mujassir.daura.core.content.quran

/**
 * Finds where words of the Qur'an are from: a line the camera read off a page, or text that was shared with the app.
 * What it is given is never exact, because a camera misreads letters and leaves out words, so it goes by pairs of
 * neighbouring words, and a rare pair says more than a common one.
 *
 * The same as `AyahFinder.swift` of the iPhone app: change both together.
 *
 * @param ayat each ayah's words as they are written, in any script.
 */
class AyahFinder(ayat: List<List<String>>) {
    /** A place the words fit: the first ayah of a run of ayat that have them, as a verse index. */
    data class Match(val verse: Int, val score: Double)

    /** Each pair of neighbouring words, with the ayat that have it, in order. */
    private val places: Map<String, IntArray>
    /** How many different pairs each ayah has. */
    private val sizes = IntArray(ayat.size)

    init {
        val places = HashMap<String, MutableList<Int>>()
        ayat.forEachIndexed { verse, words ->
            val words = skeleton(words.joinToString(" "))
            for (index in 0 until words.size - 1) {
                val verses = places.getOrPut("${words[index]} ${words[index + 1]}") { ArrayList(1) }
                if (verses.lastOrNull() != verse) {
                    verses += verse
                    sizes[verse]++
                }
            }
        }
        this.places = places.mapValuesTo(HashMap(places.size * 2)) { it.value.toIntArray() }
    }

    /** The places that fit, the best first. More than one when the words are in several places, as a repeated ayah is. */
    fun find(text: String, limit: Int = 5): List<Match> {
        val said = skeleton(text)
        val pairs = (0 until said.size - 1).mapTo(HashSet()) { "${said[it]} ${said[it + 1]}" }
        if (said.size < 3 || pairs.size < 2) return emptyList()

        val scores = HashMap<Int, Double>()
        val hits = HashMap<Int, Int>()
        // The pairs that are in the Qur'an at all.
        var known = 0
        for (pair in pairs) {
            val verses = places[pair] ?: continue
            known++
            val weight = 1.0 / verses.size
            for (verse in verses) {
                scores[verse] = (scores[verse] ?: 0.0) + weight
                hits[verse] = (hits[verse] ?: 0) + 1
            }
        }
        fun score(verse: Int) = scores.getValue(verse)
        fun hit(verse: Int) = hits.getValue(verse)
        // One common pair, such as "the heavens and the earth", says nothing about where the words are from.
        val counted = scores.keys.filter { hit(it) >= 2 || score(it) >= 0.5 }.sorted()

        // A page is a run of ayat. A short ayah in the middle of it may have no pair of its own.
        val found = ArrayList<Match>()
        val run = ArrayList<Int>()
        fun close() {
            if (run.isEmpty()) return
            val total = run.sumOf(::score)
            val matched = run.sumOf(::hit)
            val best = run.maxBy(::score)
            // Enough of what was read must be there, or it is not the Qur'an, or too badly read to say.
            if (matched >= 2 && matched >= 0.3 * pairs.size) {
                // The run starts at its first ayah that is mostly there, not at a neighbour that shares a phrase with it
                // or an ayah the top of the page cuts off.
                var first = run.firstOrNull { score(it) >= 0.25 * score(best) && 2 * hit(it) >= sizes[it] } ?: best
                // One ayah has nearly all of it: the words are that ayah, not the one before that is much like it.
                if (5 * hit(best) >= 4 * known) first = best
                found += Match(first, total)
            }
            run.clear()
        }
        for (verse in counted) {
            if (run.isNotEmpty() && verse - run.last() > 3) close()
            run += verse
        }
        close()

        val best = found.maxOfOrNull { it.score } ?: 0.0
        return found.filter { it.score >= best * 0.5 }.sortedWith(compareByDescending<Match> { it.score }.thenBy { it.verse }).take(limit)
    }

    companion object {
        /** The words fit one place and no other: the place can be opened without asking. */
        fun isClear(matches: List<Match>): Boolean {
            val first = matches.firstOrNull() ?: return false
            return matches.size == 1 || first.score >= 2 * matches[1].score
        }

        /**
         * Arabic words without vowels, and without the letters that are written in one spelling and left out in another,
         * so that the Indo-Pak, the Uthmani and the everyday spelling of a word are the same.
         */
        fun skeleton(text: String): List<String> {
            val words = ArrayList<String>()
            val word = StringBuilder()
            fun end() {
                if (word.isNotEmpty()) words += word.toString()
                word.setLength(0)
            }
            for (letter in QuranSearch.fold(text)) when {
                letter.isLetter() -> if (letter in '\u0621'..'\u064A' && letter !in LEFT_OUT) word.append(letter)
                // A mark belongs to its letter and does not end the word.
                Character.getType(letter) == Character.NON_SPACING_MARK.toInt() -> {}
                else -> end()
            }
            end()
            return words
        }

        /** Hamzah, alif, waw and ya. */
        private const val LEFT_OUT = "\u0621\u0627\u0648\u064A"
    }
}
