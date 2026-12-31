package com.mujassir.daura.core.share

import android.content.Context
import android.graphics.Paint
import android.graphics.RectF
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
internal class ShareVideoPlan(passage: Passage) {
    /** [words]: from when on, and which word is said then, as the reciter's times count it. 0: none. */
    class Page(val verse: Int, val seconds: Double, val words: List<Pair<Double, Int>>)

    val pages: List<Page>
    val seconds = LEAD + passage.seconds + TAIL

    init {
        fun at(ms: Double) = LEAD + (ms - passage.from) / 1000
        val starts = passage.verses.mapIndexed { index, verse -> if (index == 0) 0.0 else at(verse.from) } + seconds
        pages = passage.verses.mapIndexed { index, verse ->
            val start = starts[index]
            val end = starts[index + 1]
            val words = mutableListOf<Pair<Double, Int>>()
            // In the order they are said: a reciter may go back to say some again.
            for (word in verse.segments.sortedBy { it.from }) if (words.lastOrNull()?.second != word.position) words += (at(word.from) - start).coerceAtLeast(0.0) to word.position
            if (words.isNotEmpty() && index == passage.verses.lastIndex) words += seconds - TAIL - start to 0
            Page(verse.verse, end - start, words.filter { it.first < end - start })
        }
    }

    companion object {
        /** Quiet before and after the recitation, so that no player cuts into it. */
        const val LEAD = 0.3
        const val TAIL = 0.7
        /** How long several ayat may take together, and how many they may be. One is never too long. */
        const val MOST_SECONDS = 60.0
        const val MOST_AYAT = 10
    }
}

/** One ayah of the video, or its dua: its card, and the letters of the word that the reciter's times call by a number. */
internal class ShareVideoCard(val content: ShareContent, val letters: (Int) -> IntRange?)

/** Makes the videos, on this device. */
@Singleton
class ShareVideos @Inject constructor(@ApplicationContext private val context: Context, private val cards: ShareCards, private val cut: RecitationCut) {
    /** The last recitation, as the look of the card changes more often. */
    private var heard: Pair<String, FloatArray>? = null

    /** [cards]: for each ayah of [passage]. Cancelling stops it and leaves no file. */
    @Throws(IOException::class)
    internal suspend fun make(all: List<ShareVideoCard>, design: ShareDesign, photo: SharePhoto, audio: SurahAudio, passage: Passage, progress: (Float) -> Unit): File = withContext(Dispatchers.Default) {
        val folder = SharedFiles.folder(context)
        try {
            val voice = voice(audio, passage, folder) { progress(it * SOUND) }
            progress(SOUND)
            val plan = ShareVideoPlan(passage)
            // The recitation is one piece from the first ayah to the last, as it was recorded.
            val sound = FloatArray((plan.seconds * RATE).roundToInt())
            val lead = (ShareVideoPlan.LEAD * RATE).roundToInt()
            voice.copyInto(sound, lead, 0, min(voice.size, sound.size - lead))
            val slides = plan.pages.zip(all) { page, card -> slide(page, card, design, photo) }
            val form = VideoMaker.Form(design.shape.width, design.shape.height, 1_500_000, RATE, 128_000)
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
        return quietEnds(sound).also { heard = key to it }
    }

    private fun slide(page: ShareVideoPlan.Page, card: ShareVideoCard, design: ShareDesign, photo: SharePhoto): Slide {
        // The words keep their size while they are marked.
        val scale by lazy { cards.fit(card.content, design)?.scale ?: throw IOException("The ayah does not fit on the card") }
        fun draw(word: Int): (android.graphics.Canvas) -> Unit = { canvas ->
            val picture = cards.draw(card.content, design, photo, scale = scale, marked = if (word > 0) card.letters(word) else null).bitmap
            canvas.drawBitmap(picture, null, RectF(0f, 0f, design.shape.width.toFloat(), design.shape.height.toFloat()), smooth)
            picture.recycle()
        }
        val words = if (design.look.marksWords) page.words else emptyList()
        return Slide(page.seconds, later = words.map { (from, word) -> Slide.Later(from, draw(word)) }, draw = draw(0))
    }

    internal companion object {
        /** Better than a lesson's voice needs, as it is a reciter's. */
        const val RATE = 44_100
        /** How much of the work the sound is. */
        private const val SOUND = 0.2f
        /** How many seconds a recording may be shorter than its times say: the end of a file. */
        private const val MISSING = 0.5
        private val smooth = Paint(Paint.FILTER_BITMAP_FLAG)

        /** Comes up and goes down within a hundredth of a second, so that it does not click where it was cut. */
        fun quietEnds(sound: FloatArray): FloatArray {
            val edge = min(RATE / 100, sound.size / 2)
            for (at in 0 until edge) { sound[at] *= at / edge.toFloat(); sound[sound.size - 1 - at] *= at / edge.toFloat() }
            return sound
        }
    }
}
