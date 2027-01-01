package com.mujassir.daura.core.share

import android.content.Context
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.graphics.toAndroidRectF
import com.mujassir.daura.core.audio.Passage
import com.mujassir.daura.core.audio.RecitationCut
import com.mujassir.daura.core.audio.SurahAudio
import com.mujassir.daura.core.media.SharedFiles
import com.mujassir.daura.core.media.Slide
import com.mujassir.daura.core.media.SoundFiles
import com.mujassir.daura.core.media.VideoMaker
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// The card of an ayah, or of a dua from the Qur'an, as a video, with the reciter's voice. The same as the iPhone app's `ShareVideo.swift`: change both.

/** An ayah in one spelling. [words]: the letters of each word in [text]; empty for one that is not drawn. */
internal class SpelledAyah(words: List<String>) {
    val text: String
    val words: List<IntRange>

    init {
        val all = StringBuilder()
        this.words = words.map { word ->
            if (word.isEmpty()) return@map IntRange.EMPTY
            if (all.isNotEmpty()) all.append(' ')
            all.length until all.append(word).length
        }
        text = all.toString()
    }
}

/** When each ayah and each word shows. Times are in seconds, from the start of the video. */
internal class ShareVideoPlan(passage: Passage, /** How many seconds the translation of each ayah is read aloud after it; empty for none. */ meanings: List<Double> = emptyList()) {
    /** [words]: from when on, and which word is said then, as the reciter's times count it. 0: none; [Passage.MEANING]: the translation is read aloud. */
    class Page(val verse: Int, val seconds: Double, val words: List<Pair<Double, Int>>)

    val pages: List<Page>
    val seconds: Double

    init {
        pages = passage.verses.zip(passage.stretches).mapIndexed { index, (verse, stretch) ->
            val (from, to) = stretch
            val start = if (index == 0) LEAD else 0.0
            val end = start + (to - from) / 1000
            val isLast = index == passage.verses.lastIndex
            val meaning = meanings.getOrNull(index)
            val length = end + (if (meaning != null) PAUSE + meaning + (if (isLast) 0.0 else PAUSE) else 0.0) + if (isLast) TAIL else 0.0
            val words = mutableListOf<Pair<Double, Int>>()
            // In the order they are said: a reciter may go back to say some again.
            for (word in verse.segments.sortedBy { it.from }) if (words.lastOrNull()?.second != word.position) words += (start + (word.from - from) / 1000).coerceAtLeast(0.0) to word.position
            if (words.isNotEmpty()) words += end to 0
            if (meaning != null) { words += end + PAUSE to Passage.MEANING; words += end + PAUSE + meaning to 0 }
            Page(verse.verse, length, words.filter { it.first < length })
        }
        seconds = pages.sumOf { it.seconds }
    }

    companion object {
        /** Quiet before and after the recitation, so that no player cuts into it. */
        const val LEAD = 0.3
        const val TAIL = 0.7
        /** Quiet before and after a translation that is read aloud. */
        const val PAUSE = 0.5
        /** How long a video of several ayat may be, with the translation where that is read aloud, and how many they may be. One is never too long. */
        const val MOST_SECONDS = 60.0
        const val MOST_AYAT = 10

        /** How many of these ayat a video has time for: [passages] are the first alone, the first two, and so on. [meanings]: as above, or as many as are known; null for none. */
        fun most(passages: List<Passage>, meanings: List<Double>?): Int = passages.takeWhile { passage ->
            val count = passage.verses.size
            if (meanings == null) ShareVideoPlan(passage).seconds <= MOST_SECONDS
            else meanings.size >= count && ShareVideoPlan(passage, meanings.take(count)).seconds <= MOST_SECONDS
        }.size.coerceAtLeast(1)
    }
}

/** One ayah of the video, or its dua: its card, and the letters of the word that the reciter's times call by a number. */
internal class ShareVideoCard(val content: ShareContent, val letters: (Int) -> IntRange?)

/** Makes the videos, on this device. */
@Singleton
class ShareVideos @Inject constructor(@ApplicationContext private val context: Context, private val cards: ShareCards, private val cut: RecitationCut, private val loops: ShareClips) {
    /** The last recitation, as the look of the card changes more often. */
    private var heard: Pair<String, FloatArray>? = null

    /** [all]: for each ayah of [passage]. [meanings]: a recording to hear after each of them; empty for none. Cancelling stops it and leaves no file. */
    @Throws(IOException::class)
    internal suspend fun make(all: List<ShareVideoCard>, design: ShareDesign, photo: SharePhoto, audio: SurahAudio, passage: Passage, meanings: List<File>, progress: (Float) -> Unit): File = withContext(Dispatchers.Default) {
        val folder = SharedFiles.folder(context)
        try {
            val voice = voice(audio, passage, folder) { progress(it * SOUND) }
            val read = meanings.map { SoundFiles.read(it, rate = RATE) ?: throw IOException("The translation could not be read") }
            progress(SOUND)
            val plan = ShareVideoPlan(passage, read.map { it.size / RATE.toDouble() })
            val sound = sound(passage, voice, read)
            val moves = photo.isMoving && design.style != ShareStyle.Plain
            val copied = mutableMapOf<String, File>()
            // A video is never made without the clip that was chosen: it waits for it. One that comes with the app is copied, as the decoder reads a file; it goes with the sounds, once the video is made.
            val clip: suspend (ShareSpace) -> File = { space ->
                photo.fetched(space.width, space.height)?.let { loops.get(it) } ?: photo.asset(space.width, space.height).let { name ->
                    copied.getOrPut(name) { File(folder, "ground-${copied.size}.part").also { file -> context.assets.open(name).use { from -> file.outputStream().use(from::copyTo) } } }
                }
            }
            val slides = plan.pages.zip(all) { page, card -> slide(page, card, design, photo, clip.takeIf { moves }) }
            val form = VideoMaker.Form(design.shape.width, design.shape.height, if (moves) 3_000_000 else 1_500_000, RATE, 128_000, if (moves) MOVING else STILL)
            VideoMaker.make(slides, File(folder, "Daura.mp4"), { progress(SOUND + it * (1 - SOUND)) }, form, sound)
        } catch (error: Throwable) {
            folder.deleteRecursively()
            throw error
        } finally {
            folder.listFiles()?.filter { it.extension == "mp3" || it.extension == "part" }?.forEach { it.delete() }
        }
    }

    private suspend fun voice(audio: SurahAudio, passage: Passage, folder: File, progress: (Float) -> Unit): FloatArray {
        val key = "${audio.reciter}-${passage.verses.first().verse}-${passage.from}-${passage.to}"
        heard?.let { (last, sound) -> if (last == key) return sound }
        val part = cut.part(audio, passage.from, passage.to, folder, progress)
        val sound = SoundFiles.read(part.file, passage.from / 1000 - part.start, passage.to / 1000 - part.start, RATE, exact = true)
        // A recitation that is not all there is not sent: it would stop in the middle of an ayah.
        if (sound == null || sound.size < (passage.seconds - MISSING) * RATE) throw IOException("The recitation could not be read")
        return sound.also { heard = key to it }
    }

    private suspend fun slide(page: ShareVideoPlan.Page, card: ShareVideoCard, design: ShareDesign, photo: SharePhoto, clip: (suspend (ShareSpace) -> File)?): Slide {
        // The words keep their size while they are marked.
        val fitted by lazy { cards.fit(card.content, design) ?: throw IOException("The ayah does not fit on the card") }
        fun draw(word: Int): (android.graphics.Canvas) -> Unit = { canvas ->
            val picture = cards.draw(card.content, design, photo, scale = fitted.scale, marked = if (word > 0) card.letters(word) else null, marksMeaning = word == Passage.MEANING, clear = clip != null).bitmap
            canvas.drawBitmap(picture, null, RectF(0f, 0f, design.shape.width.toFloat(), design.shape.height.toFloat()), smooth)
            picture.recycle()
        }
        val words = if (design.look.marksWords) page.words else emptyList()
        val ground = clip?.let {
            val space = cards.space(design, fitted, photo)!!
            val (wide, high) = SharePhoto.clipSize(space.width, space.height)
            Slide.Ground(it(space), RectF(space.left, space.top, space.left + space.width, space.top + space.height), space.place(wide, high).toAndroidRectF())
        }
        return Slide(page.seconds, later = words.map { (from, word) -> Slide.Later(from, draw(word)) }, ground = ground, draw = draw(0))
    }

    internal companion object {
        /** Better than a lesson's voice needs, as it is a reciter's. */
        const val RATE = 44_100
        /** Pictures a second: as many as the clips have, and fewer where only the words change. */
        private const val MOVING = 24
        private const val STILL = 15
        /** How much of the work the sound is. */
        private const val SOUND = 0.2f
        /** How many seconds a recording may be shorter than its times say: the end of a file. */
        private const val MISSING = 0.5
        private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)

        /** All that is heard. [voice]: the passage as it was recorded. Without [meanings] it is one piece from the first ayah to the last. */
        fun sound(passage: Passage, voice: FloatArray, meanings: List<FloatArray>): FloatArray {
            val plan = ShareVideoPlan(passage, meanings.map { it.size / RATE.toDouble() })
            val all = FloatArray((plan.seconds * RATE).roundToInt())
            fun put(sound: FloatArray, at: Double) { (at * RATE).roundToInt().let { sound.copyInto(all, it, 0, min(sound.size, all.size - it)) } }
            var start = ShareVideoPlan.LEAD
            for ((index, stretch) in (if (meanings.isEmpty()) listOf(passage.from to passage.to) else passage.stretches).withIndex()) {
                val (from, to) = stretch.toList().map { ((it - passage.from) / 1000 * RATE).roundToInt().coerceAtMost(voice.size) }
                put(quietEnds(voice.copyOfRange(from, to)), start)
                val meaning = meanings.getOrNull(index) ?: break
                start += (stretch.second - stretch.first) / 1000 + ShareVideoPlan.PAUSE
                put(meaning, start)
                start += meaning.size / RATE.toDouble() + ShareVideoPlan.PAUSE
            }
            return all
        }

        /** Comes up and goes down within a hundredth of a second, so that it does not click where it was cut. */
        fun quietEnds(sound: FloatArray): FloatArray {
            val edge = min(RATE / 100, sound.size / 2)
            for (at in 0 until edge) { sound[at] *= at / edge.toFloat(); sound[sound.size - 1 - at] *= at / edge.toFloat() }
            return sound
        }
    }
}
