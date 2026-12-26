package com.mujassir.daura.core.content.hadith

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.driver.bundled.SQLITE_OPEN_CREATE
import androidx.sqlite.driver.bundled.SQLITE_OPEN_FULLMUTEX
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READONLY
import androidx.sqlite.driver.bundled.SQLITE_OPEN_READWRITE
import com.mujassir.daura.core.content.prayer.SalahLanguage
import java.io.File
import java.io.IOException
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.tukaani.xz.XZInputStream

// The hadith books in Arabic, English and Urdu: one file with the six of Sihah Sitta, made by ios/tools/hadith_books.py, and a file for each of the
// others, made by ios/tools/hadith_more.py.
// The same as the iPhone app's `HadithBooks.swift`.

data class HadithBook(
    val id: Int, /** "bukhari", as in the ids of Ask AI. */ val slug: String, val en: String, val ar: String, val ur: String, val count: Int,
    /** Only of those that are not in the file of the six. */ val file: File? = null,
) {
    data class File(val name: String, val bytes: Int, val checksum: String)

    /** "Bukhari", as in "Bukhari 52". */
    val short get() = names[slug] ?: en
    /** What is on its cover. */
    val shortArabic get() = covers[slug] ?: ar
    /** What it is made of. */
    val unit get() = if (slug == "hisn") "duas" else "hadith"
    /** The six come first. */
    val isSihahSitta get() = id <= 6

    companion object {
        /** The books after the six, those with more sahih and hasan hadith first. The values are those ios/tools/hadith_more.py prints; change them with those of iOS. */
        val more = listOf(
            HadithBook(7, "riyadussalihin", "Riyad as-Salihin", "رياض الصالحين", "ریاض الصالحین", 1896, File("riyadussalihin-v3", 708608, "7b2e43a544121cc5ef1b1a9c0ad99ee2df5d0ed623137f293c23c69e15e19985")),
            HadithBook(8, "bulugh", "Bulugh al-Maram", "بلوغ المرام", "بلوغ المرام", 1490, File("bulugh-v3", 495616, "3eb23cec2147258788f13a504d7a267930745741216ae50ea9e4ccb613574f1b")),
            HadithBook(9, "forty", "Forty Hadith", "الأربعينات", "اربعین", 122, File("forty-v3", 69632, "2ffd3541ea78ae3a4a938f353d049cc425bc574934784e44361e4b59df7f7ba5")),
            HadithBook(10, "adab", "Al-Adab al-Mufrad", "الأدب المفرد", "الادب المفرد", 1326, File("adab-v3", 704512, "2eb9810a358bce2cbab48a5309892a8e3c27166c755f56ac8fdb62ae7e0b6fa5")),
            HadithBook(11, "mishkat", "Mishkat al-Masabih", "مشكاة المصابيح", "مشکوٰۃ المصابیح", 5014, File("mishkat-v3", 2015232, "a210f63edb89ef03306ed73be3b08c992cfd64ab356c05e069c13d80fe03c296")),
            HadithBook(12, "malik", "Muwatta Malik", "موطأ مالك", "موطا امام مالک", 1829, File("malik-v3", 958464, "52cf2856185257bc37efb4aeb5024661df04bd32d913b5e7a8f15f190ab59142")),
            HadithBook(13, "shamail", "Ash-Shama'il al-Muhammadiyah", "الشمائل المحمدية", "شمائل ترمذی", 400, File("shamail-v3", 290816, "12d879314321107b80ccce5929fe08752a2eb3460cea246e6600f91d42e751fc")),
            HadithBook(14, "hisn", "Hisn al-Muslim", "حصن المسلم", "حصن المسلم", 268, File("hisn-v3", 159744, "38b3a605addbfbbd8c55a05b4caf8fb763ca3a71e4fe6ae28222810409e1840f")),
        )
        private val covers = mapOf("bukhari" to "البخاري", "muslim" to "مسلم", "nasai" to "النسائي", "abudawud" to "أبو داود", "tirmidhi" to "الترمذي", "ibnmajah" to "ابن ماجه",
            "forty" to "الأربعون", "mishkat" to "المشكاة", "malik" to "الموطأ", "shamail" to "الشمائل")
        private val names = mapOf("bukhari" to "Bukhari", "muslim" to "Muslim", "nasai" to "Nasa’i", "abudawud" to "Abu Dawud", "tirmidhi" to "Tirmidhi", "ibnmajah" to "Ibn Majah",
            "mishkat" to "Mishkat", "shamail" to "Shama’il")
    }
}

/** [first]: the id of its first hadith; the others follow it. [span]: the numbers it runs over, "1–7". */
data class HadithChapter(val id: Int, val book: Int, val number: String, val en: String, val ar: String, val first: Int, val count: Int, val span: String)

/**
 * [n]: its number, or numbers: "272, 273". [ur]: null where there is no Urdu for it, or none we could be sure of. [us]: who the Urdu is
 * from, where that must be named beside it. [ca], [ce]: the heading it is under. [g]: who graded it, and how; those of Bukhari and Muslim are not graded one by one. [k]: [strength].
 */
@Serializable
data class FullHadith(val n: String, val ar: String = "", val en: String = "", val ur: String? = null, val us: String? = null, val ca: String? = null, val ce: String? = null, val g: List<List<String>>? = null, val k: Int? = null) {
    enum class Strength(val title: String) { Sahih("Sahih"), Hasan("Hasan"), Weak("Weak"), Fabricated("Fabricated") }
    val strength get() = k?.let(Strength.entries::getOrNull)
    /** In the language chosen, or in English. */
    fun meaning(language: SalahLanguage) = if (language == SalahLanguage.Urdu) ur ?: en else en
}

/** A hadith with where it is. */
data class HadithEntry(val id: Int, val book: HadithBook, val hadith: FullHadith) {
    val name get() = "${book.short}${if (book.slug == "forty") "," else ""} ${hadith.n}"
    /** What to say in the place of a grade. The six say in their introduction, or by their name, how strong they are; Hisn al-Muslim has none at all. */
    val withoutGrade get() = if (hadith.strength != null || book.isSihahSitta || book.slug == "hisn") null else if (hadith.g.isNullOrEmpty()) "Not graded" else "See grade"
    private val number get() = hadith.n.substringBefore(',')
    /** How Ask AI names it: "hadith:bukhari:272". */
    val place get() = "hadith:${book.slug}:$number"
    /** Not one the service would not know as an id, like those of Muslim's introduction. */
    val isAskable get() = askable.matches(number)

    /** A piece of its text for Ask AI to judge it by: all of a short one, else its start and the part around the words looked for. */
    fun piece(searches: List<String>): String {
        val text = hadith.en.ifEmpty { hadith.ar }
        if (text.length <= 600) return text
        val rest = text.drop(280)
        val spot = searches.flatMap(HadithIndex::words).filter { it.length > 3 }.map { rest.indexOf(it, ignoreCase = true) }.filter { it >= 0 }.minOrNull() ?: 0
        return "${text.take(280)} … ${rest.drop((spot - 80).coerceAtLeast(0)).take(300)}"
    }

    fun shared(language: SalahLanguage): String {
        val grade = hadith.g?.firstOrNull()?.let { " (${it[1]}, ${it[0]})" }.orEmpty()
        val source = if (language == SalahLanguage.Urdu && hadith.ur != null) hadith.us?.let { "\nUrdu: $it" }.orEmpty() else ""
        return listOf(hadith.ar, hadith.meaning(language), "— $name$grade$source").filter { it.isNotEmpty() }.joinToString("\n\n")
    }
    private companion object { val askable = Regex("\\d{1,5}[a-z]{0,2}") }
}

/** One connection, for one thread at a time. */
internal class HadithDatabase(file: File, canWrite: Boolean = false) : AutoCloseable {
    private val db: SQLiteConnection = BundledSQLiteDriver().open(file.path, (if (canWrite) SQLITE_OPEN_READWRITE or SQLITE_OPEN_CREATE else SQLITE_OPEN_READONLY) or SQLITE_OPEN_FULLMUTEX)

    @Synchronized fun <T> rows(sql: String, vararg values: Any, read: (SQLiteStatement) -> T): List<T> = db.prepare(sql).use { statement ->
        bind(statement, values)
        buildList { while (statement.step()) add(read(statement)) }
    }
    @Synchronized fun run(sql: String, vararg values: Any) = db.prepare(sql).use { bind(it, values); it.step(); Unit }
    /** The same statement for many rows. */
    @Synchronized fun runAll(sql: String, rows: List<Array<Any>>) = db.prepare(sql).use { statement -> for (values in rows) { bind(statement, values); statement.step(); statement.reset() } }

    private fun bind(statement: SQLiteStatement, values: Array<out Any>) = values.forEachIndexed { index, value ->
        if (value is Int) statement.bindLong(index + 1, value.toLong()) else statement.bindText(index + 1, value.toString())
    }
    @Synchronized override fun close() = db.close()
}
private fun SQLiteStatement.int(column: Int) = getLong(column).toInt()

/** Reads the downloaded files. They are never changed. */
class HadithText private constructor(val books: List<HadithBook>, val chapters: List<HadithChapter>, /** The file each book is in. */ private val files: Map<Int, HadithDatabase>) {
    fun book(id: Int) = books.firstOrNull { it.id == id }
    fun chapter(id: Int) = chapters.firstOrNull { it.id == id }
    fun chapters(book: HadithBook) = chapters.filter { it.book == book.id }
    /** The chapter that has this hadith. */
    fun chapterOf(hadith: Int) = chapters.lastOrNull { it.first <= hadith }?.takeIf { hadith < it.first + it.count }

    fun entries(chapter: HadithChapter): List<HadithEntry> {
        val book = book(chapter.book) ?: return emptyList()
        val packed = files.getValue(book.id).rows("SELECT data FROM chapter WHERE id = ?", chapter.id) { it.getBlob(0) }.firstOrNull() ?: return emptyList()
        return json.decodeFromString<List<FullHadith>>(XZInputStream(packed.inputStream()).use { it.readBytes() }.decodeToString()).mapIndexed { index, one -> HadithEntry(chapter.first + index, book, one) }
    }

    /** Those with these ids, in the same order. One chapter at a time is in memory: a search finds hadith in very many of them. */
    fun entries(ids: List<Int>): List<HadithEntry> {
        val read = HashMap<Int, HadithEntry>()
        for ((chapter, wanted) in ids.groupBy(::chapterOf)) if (chapter != null) entries(chapter).let { all -> for (id in wanted) all.getOrNull(id - chapter.first)?.let { read[id] = it } }
        return ids.mapNotNull(read::get)
    }

    /** The id of "bukhari" "52". */
    private fun id(book: HadithBook, label: String): Int? =
        // Muslim's 8 is 8a when there are several.
        files.getValue(book.id).rows("SELECT hadith FROM place WHERE book = ? AND label IN (?, ?) ORDER BY label LIMIT 1", book.id, label, label + "a") { it.int(0) }.firstOrNull()

    /** The hadith a text names by its book and number: "Bukhari 52". */
    fun named(text: String): Int? {
        val (name, label) = reference.matchEntire(HadithIndex.words(text).joinToString(""))?.destructured ?: return null
        val book = books.firstOrNull { book -> listOf(book.slug, book.short, book.en, book.ar, book.ur).any { HadithIndex.words(it).joinToString("") == name } }
        if (book != null) return id(book, label)
        // "Nawawi 5", of the Forty Hadith.
        return books.firstOrNull { it.slug == "forty" }?.let { id(it, name.replace(forty, "") + label) }
    }

    /** With the books of [other]. The ids of hadith and chapters go up from book to book. */
    operator fun plus(other: HadithText) = HadithText((books + other.books).sortedBy { it.id }, (chapters + other.chapters).sortedBy { it.id }, other.files + files)

    companion object {
        /** Opens a file. One that is broken throws. */
        operator fun invoke(file: File): HadithText {
            val db = HadithDatabase(file)
            try {
                val books = db.rows("SELECT id, slug, en, ar, ur, count FROM book ORDER BY id") { HadithBook(it.int(0), it.getText(1), it.getText(2), it.getText(3), it.getText(4), it.int(5)) }
                val chapters = db.rows("SELECT id, book, number, en, ar, first, count, span FROM chapter ORDER BY id") {
                    HadithChapter(it.int(0), it.int(1), it.getText(2), it.getText(3), it.getText(4), it.int(5), it.int(6), it.getText(7))
                }
                if (books.isEmpty() || chapters.isEmpty()) throw IOException("The hadith books are empty")
                return HadithText(books, chapters, books.associate { it.id to db })
            } catch (error: Exception) { db.close(); throw error }
        }

        private val json = Json { ignoreUnknownKeys = true }
        private val reference = Regex("(\\D+)(\\d+[a-z]{0,2})")
        private val forty = Regex("^forty(hadith)?")
    }
}

/** The search: which hadith have which words. Only the words are kept, not the text a second time. */
object HadithIndex {
    /** One way of writing for every spelling: no marks on the Arabic, and one form of alef, ya, kaf and ha. */
    fun plain(text: String): String = buildString(text.length) {
        for (letter in text) when (letter) {
            in '\u0610'..'\u061A', in '\u064B'..'\u065F', '\u0670', '\u0640', in '\u06D6'..'\u06ED', '\'', '`', in '\u02BB'..'\u02BF', '\u2018', '\u2019' -> {}
            '\u0622', '\u0623', '\u0625', '\u0671' -> append('ا')
            '\u0649', '\u06CC' -> append('ي')
            '\u06A9' -> append('ك')
            '\u0629', '\u06BE', in '\u06C1'..'\u06C3' -> append('ه')
            else -> append(letter)
        }
    }

    /** The words of a text as they are in the index. */
    fun words(text: String): List<String> = plain(text).lowercase(Locale.ROOT).split(between).filter { it.isNotEmpty() }
    private val between = Regex("[^\\p{L}\\p{N}]+")

    /** Goes on from where it stopped: a chapter is in the index with its mark, or not at all. [step] is told how far it is, and may throw to stop. */
    internal fun build(text: HadithText, into: File, step: (Float) -> Unit) = HadithDatabase(into, canWrite = true).use { db ->
        db.rows("PRAGMA journal_mode = TRUNCATE") {}
        db.run("CREATE TABLE IF NOT EXISTS done(chapter INTEGER PRIMARY KEY)")
        db.run("CREATE TABLE IF NOT EXISTS facts(id INTEGER PRIMARY KEY, book INTEGER, strength INTEGER)")
        db.run("CREATE VIRTUAL TABLE IF NOT EXISTS words USING fts5(ar, en, ur, content='', tokenize='unicode61 remove_diacritics 2')")
        val done = db.rows("SELECT chapter FROM done") { it.int(0) }.toSet()
        text.chapters.forEachIndexed { index, chapter ->
            step(index.toFloat() / text.chapters.size)
            if (chapter.id in done) return@forEachIndexed
            val entries = text.entries(chapter)
            if (entries.size != chapter.count) throw IOException("Chapter ${chapter.id} is not whole")
            db.run("BEGIN")
            db.runAll("INSERT INTO words(rowid, ar, en, ur) VALUES(?, ?, ?, ?)", entries.map { (id, _, one) ->
                arrayOf(id, plain("${one.ca.orEmpty()} ${one.ar}"), plain("${one.ce.orEmpty()} ${one.en}"), plain(one.ur.orEmpty()))
            })
            db.runAll("INSERT INTO facts VALUES(?, ?, ?)", entries.map { arrayOf(it.id, it.book.id, it.hadith.k ?: 9) })
            db.run("INSERT INTO done VALUES(?)", chapter.id)
            db.run("COMMIT")
        }
    }

    internal fun isWhole(file: File, text: HadithText): Boolean = file.exists() &&
        try { HadithDatabase(file).use { db -> db.rows("SELECT count(*) FROM done") { it.int(0) }.first() == text.chapters.size } } catch (_: RuntimeException) { false }

    /** What FTS5 looks for: every word, with any ending. An Arabic word also with what is written onto its front ("and", "the", "with"). */
    private fun match(query: String): String? = words(query).joinToString(" AND ") { word ->
        val forms = when {
            word.length > 2 && word.all { it in '\u0621'..'\u06D3' } -> (if (word.length > 4) word.removePrefix("ال") else word).let { bare -> fronts.map { it + bare } }
            word.length > 4 && word.endsWith("s") && !word.endsWith("ss") -> listOf(word.dropLast(1))
            else -> listOf(word)
        }
        forms.joinToString(" OR ", "(", ")") { "\"$it\"" + if (it.length > 2) "*" else "" }
    }.ifEmpty { null }
    private val fronts = listOf("", "ال", "و", "وال", "ب", "بال", "ل", "لل", "ف", "فال")

    /** The ids of the hadith that have all the words of any of the queries, the best first. */
    internal fun find(queries: List<String>, files: List<File>, sahihAndHasanOnly: Boolean = false, limit: Int = 100): List<Int> {
        val match = queries.mapNotNull(::match).joinToString(" OR ") { "($it)" }.ifEmpty { return emptyList() }
        val only = if (sahihAndHasanOnly) "AND facts.strength < 2" else ""
        return files.flatMap { file ->
            HadithDatabase(file).use { db ->
                db.rows("SELECT words.rowid, bm25(words) FROM words JOIN facts ON facts.id = words.rowid WHERE words MATCH ? $only ORDER BY 2 LIMIT ?", match, limit) { it.int(0) to it.getDouble(1) }
            }
        }.sortedWith(compareBy({ it.second }, { it.first })).take(limit).map { it.first }
    }
}
