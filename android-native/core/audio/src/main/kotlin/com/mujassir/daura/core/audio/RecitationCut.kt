package com.mujassir.daura.core.audio

import com.mujassir.daura.core.content.arabic.ArabicQuote
import com.mujassir.daura.core.content.quran.QuranText
import com.mujassir.daura.core.content.quran.Script
import com.mujassir.daura.core.data.net.Downloader
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request

/** Ayat that follow each other, as a reciter says them in one go. [from] and [to]: milliseconds of the surah's recording. */
class Passage(val from: Double, val to: Double, val verses: List<SurahTimings.Verse>) {
    val seconds get() = (to - from) / 1000
    /** The reciter's words have times. */
    val hasWords get() = verses.any { it.segments.isNotEmpty() }

    /** Where each of its ayat begins and ends in the recording. Together they are all of it. */
    val stretches: List<Pair<Double, Double>> by lazy {
        val starts = verses.mapIndexed { index, verse -> if (index == 0) from else maxOf(verses[index - 1].to, minOf(verse.from, verse.segments.firstOrNull()?.from ?: Double.MAX_VALUE)) }
        (starts + to).zipWithNext()
    }

    /** What is heard: which of its ayat, and which word of it, as the reciter's times count it. 0: none; [MEANING]: the translation. */
    data class Place(val page: Int, val word: Int)

    /** What is heard at a moment of the recording, in milliseconds. */
    fun place(moment: Double): Place {
        val page = stretches.indexOfLast { it.first <= moment }.coerceAtLeast(0)
        return Place(page, verses[page].segments.filter { it.from <= moment }.maxByOrNull { it.from }?.position ?: 0)
    }

    /** The same while one ayah is heard alone. Its end is the moment the next one begins, and a player stops at it or a little after. */
    fun place(moment: Double, page: Int): Place = stretches[page].let { (from, to) -> place(moment.coerceAtMost(to - 1).coerceAtLeast(from)) }

    companion object {
        /** In place of a word: the translation, read aloud after its ayah. Its recordings do not tell when each word is said. */
        const val MEANING = -1

        /** A word may begin a little before its ayah, or ring on a little after it, in milliseconds. */
        private const val EARLY = 200.0
        private const val LATE = 400.0

        /** [count] ayat from [verse] on, all of them whole. null: the recording does not have them one after another. */
        fun of(timings: SurahTimings, verse: Int, count: Int, reciter: Int, text: QuranText): Passage? {
            val first = timings.verses.indexOfFirst { it.verse == verse }
            val last = first + count - 1
            if (first < 0 || last !in timings.verses.indices) return null
            val verses = timings.verses.subList(first, last + 1)
            if (verses.withIndex().any { (index, one) -> one.verse != verse + index }) return null
            // Nothing of the ayah before is heard, nor of the one after.
            val begin = verses[0].from
            val word = verses[0].segments.firstOrNull()?.from ?: begin
            val from = minOf(begin, maxOf(word, begin - EARLY, timings.verses.getOrNull(first - 1)?.to ?: 0.0))
            val said = timings.endOfLesson(last, reciter, text)
            val end = if (said < verses.last().to) said else maxOf(said, minOf(said + LATE, timings.verses.getOrNull(last + 1)?.from ?: Double.MAX_VALUE))
            return if (end > from) Passage(from, end, verses) else null
        }

        /**
         * A dua from the Qur'an: only its own words, as one piece, also where they are of several ayat. Its words are counted from 1
         * through all of it. null: the reciter's times do not tell when they are said.
         */
        fun of(timings: SurahTimings, quote: ArabicQuote, text: QuranText): Passage? {
            val (first, firstWord) = quote.from
            val (last, lastWord) = quote.to
            val verses = (first..last).map { text.verse(quote.s, it) ?: return null }
            val said = timings.span(verses.first(), firstWord, verses.last(), lastWord) ?: return null
            var before = 1 - text.wordAt(verses.first(), firstWord, Script.IndoPak)
            val words = verses.flatMap { verse ->
                val start = before
                before += text.words(verse).size - 1 // without the sign that ends it
                timings.verses.firstOrNull { it.verse == verse }?.segments.orEmpty().filter { it.from >= said.start && it.from < said.endInclusive }
                    .map { it.copy(position = start + text.wordAt(verse, it.position, Script.IndoPak)) }
            }
            return Passage(said.start, said.endInclusive, listOf(SurahTimings.Verse(verses.first(), said.start, said.endInclusive, words)))
        }

        /** How many ayat from [verse] on may be asked for: as many as take [seconds], but always the first, however long it is. */
        fun most(timings: SurahTimings, verse: Int, limit: Int, seconds: Double, reciter: Int, text: QuranText): Int =
            (2..limit).takeWhile { count -> of(timings, verse, count, reciter, text)?.let { it.seconds <= seconds } == true }.lastOrNull() ?: 1
    }
}

/**
 * Takes a part of a surah's recording. A surah can be more than a hundred megabytes and a video needs a minute of it: where the
 * recording has one bit rate, as most do, the place of any moment is known and only that part is fetched.
 */
@Singleton
class RecitationCut @Inject constructor(private val http: OkHttpClient, private val downloader: Downloader) {
    /** [start]: which second of the surah the file begins at. */
    class Part(val file: File, val start: Double)

    /** [from] and [to] in milliseconds. A little more than that is in the file. It is made in [folder], if the surah is not on this phone. */
    @Throws(IOException::class)
    suspend fun part(audio: SurahAudio, from: Double, to: Double, folder: File, progress: (Float) -> Unit = {}): Part = withContext(Dispatchers.IO) {
        val saved = if (audio.offline) File(audio.uri.path!!) else null
        val bytes: suspend (Long, Int) -> ByteArray? = { at, count -> if (saved != null) read(saved, at, count) else fetch(audio.uri.toString(), at, count) }
        Mp3Part.of(from, to, bytes)?.let { part ->
            folder.mkdirs()
            return@withContext Part(File(folder, "voice.mp3").apply { writeBytes(part.bytes) }, part.start / 1000)
        }
        // Its bit rate changes: the place is only known by reading all of it.
        Part(saved ?: downloader.download(audio.uri.toString(), File(folder, "surah.mp3"), progress = progress), 0.0)
    }

    private fun read(file: File, at: Long, count: Int): ByteArray = RandomAccessFile(file, "r").use {
        it.seek(at)
        ByteArray(minOf(count.toLong(), (it.length() - at).coerceAtLeast(0)).toInt()).also(it::readFully)
    }

    /** null: the server only gives the whole file. */
    private suspend fun fetch(url: String, at: Long, count: Int): ByteArray? = runInterruptible {
        http.newCall(Request.Builder().url(url).header("Range", "bytes=$at-${at + count - 1}").build()).execute().use {
            when (it.code) { 206 -> it.body.bytes(); 200 -> null; else -> throw IOException("The server answered ${it.code}") }
        }
    }
}

/** Whole frames of an MP3 with one bit rate. [start]: the moment the first begins, in milliseconds. */
internal class Mp3Part(val bytes: ByteArray, val start: Double) {
    /** What a frame's header says. [kind]: all but what may differ from frame to frame. */
    private class Frame(val kind: Int, /** Bits in a millisecond. */ val rate: Int, val size: Int, val seconds: Double)

    companion object {
        /** Before the moment asked for, in milliseconds: a frame needs what is kept in the ones before it. */
        private const val EARLIER = 300.0
        private const val LATER = 150.0
        private const val HEAD = 4096

        /** The part from [from] to [to] and a little more. null when it cannot be told where that is, or [read] cannot give a part. */
        suspend fun of(from: Double, to: Double, read: suspend (at: Long, count: Int) -> ByteArray?): Mp3Part? {
            var sound = 0L
            var head = read(0, HEAD) ?: return null
            while (head.size > 10 && head.decodeToString(0, 3) == "ID3") {
                sound += 10 + (6..9).fold(0) { total, at -> total shl 7 or (head[at].toInt() and 0x7F) }
                head = read(sound, HEAD) ?: return null
            }
            val at = begin(head) ?: return null
            sound += at
            val first = frame(head, at) ?: return null
            // A table of a variable rate; "Info" is the same table for a constant one, in a frame without sound.
            // The frame with the table can have a rate of its own, and is then before the first of those that follow each other.
            val table = String(head, at, minOf(190, head.size - at), Charsets.ISO_8859_1)
            val before = String(head, 0, at, Charsets.ISO_8859_1) + table
            if ("Xing" in before || "VBRI" in before) return null
            if ("Info" in table) sound += first.size
            val begin = sound + (maxOf(from - EARLIER, 0.0) * first.rate / 8).toLong()
            val end = sound + ((to + LATER) * first.rate / 8).toLong()
            if (end - begin > Int.MAX_VALUE / 2) return null
            val part = read(begin, (end - begin).toInt()) ?: return null
            val whole = begin(part, first.kind) ?: return null
            // A file that keeps no table can still change its rate: then the place is wrong.
            var next = whole
            while (true) {
                val one = frame(part, next) ?: break
                if (one.kind != first.kind) return null
                next += one.size
            }
            // Only a tag at the end of the file may come before all of it was there.
            if (next + 4 <= part.size && (begin + next - sound) * 8.0 / first.rate < to - EARLIER) return null
            return Mp3Part(part.copyOfRange(whole, minOf(next, part.size)), (begin + whole - sound) * 8.0 / first.rate)
        }

        /** How long a whole recording is, whatever its bit rate: its frames are counted. null: it is no MP3. */
        fun seconds(bytes: ByteArray): Double? {
            var at = 0
            while (at + 10 <= bytes.size && bytes.decodeToString(at, at + 3) == "ID3") at += 10 + (6..9).fold(0) { total, one -> total shl 7 or (bytes[at + one].toInt() and 0x7F) }
            var total = 0.0
            var isFirst = true
            while (at + 4 <= bytes.size) {
                val one = frame(bytes, at)
                // What only looks like a frame has none after it.
                if (one == null || at + one.size + 4 <= bytes.size && frame(bytes, at + one.size) == null && !isTag(bytes, at + one.size)) { at++; continue }
                // The first may only have a table, and no sound.
                val table = if (isFirst) String(bytes, at, minOf(190, bytes.size - at), Charsets.ISO_8859_1) else ""
                if (listOf("Xing", "Info", "VBRI").none { it in table }) total += one.seconds
                isFirst = false
                at += one.size
            }
            return total.takeIf { it > 0 }
        }

        private fun isTag(bytes: ByteArray, at: Int) = bytes.decodeToString(at, at + 3) == "TAG"

        /** Where the first frame begins: one that others follow. */
        private fun begin(bytes: ByteArray, kind: Int? = null): Int? = (0..bytes.size - 4).firstOrNull { at ->
            var next = at
            var like = kind
            (1..3).all {
                val one = frame(bytes, next)
                // The end of the bytes, after one at least.
                if (one == null) return@all it > 1 && next + 4 > bytes.size
                if (like != null && one.kind != like) return@all false
                like = like ?: one.kind
                next += one.size
                true
            }
        }

        private val rates1 = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320)
        private val rates2 = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160)

        /** The header of a frame of layer 3 there; null if there is none. */
        private fun frame(bytes: ByteArray, at: Int): Frame? {
            if (at + 4 > bytes.size) return null
            val header = (0..3).fold(0) { all, one -> all shl 8 or (bytes[at + one].toInt() and 0xFF) }
            val version = header shr 19 and 3
            val rate = header shr 12 and 15
            val samples = header shr 10 and 3
            if (header ushr 21 != 0x7FF || version == 1 || header shr 17 and 3 != 1 || rate == 0 || rate == 15 || samples == 3) return null
            val kilobits = (if (version == 3) rates1 else rates2)[rate]
            val hertz = intArrayOf(44_100, 48_000, 32_000)[samples] / when (version) { 3 -> 1; 2 -> 2; else -> 4 }
            val size = (if (version == 3) 144_000 else 72_000) * kilobits / hertz + (header shr 9 and 1)
            // Without the padding, and how two channels are kept together.
            return Frame(header and 0xFFFEFC00.toInt(), kilobits, size, (if (version == 3) 1152.0 else 576.0) / hertz)
        }
    }
}
