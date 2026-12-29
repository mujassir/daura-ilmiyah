package com.mujassir.daura.core.content.quran

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.mujassir.daura.core.content.ContentFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Finding the ayah that words are from, as a camera or a share gives them: never exactly as they are written.
 * The same cases as `AyahFinderTests.swift` of the iPhone app.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class AyahFinderTest {
    private val content = QuranContent(ContentFiles(ApplicationProvider.getApplicationContext()), CoroutineScope(Dispatchers.Default))
    private val text = runBlocking { content.text() }
    private val finder = runBlocking { content.ayahFinder() }

    private fun place(words: String) = finder.find(words).map { text.key(it.verse) }
    private fun written(verse: Int) = text.words(verse).joinToString(" ")

    @Test fun `words without vowels`() {
        // Ayat al-Kursi as it is typed, in the everyday spelling.
        assertEquals(listOf("2:255"), place("الله لا إله إلا هو الحي القيوم لا تأخذه سنة ولا نوم"))
    }

    @Test fun `the Uthmani spelling`() {
        assertEquals(listOf("2:255"), place("ٱللَّهُ لَآ إِلَـٰهَ إِلَّا هُوَ ٱلْحَىُّ ٱلْقَيُّومُ ۚ لَا تَأْخُذُهُۥ سِنَةٌۭ وَلَا نَوْمٌۭ"))
        // The words the recitation is checked against, which are Quran.com's.
        assertEquals("2:255", place(text.uthmani(text.verse("2:255")!!).joinToString(" ")).first())
    }

    @Test fun `the app's own text`() {
        // Every ayah that is long enough to be told from the others finds itself.
        val missed = text.verses.filter { verse ->
            val words = AyahFinder.skeleton(written(verse))
            // An ayah that is word for word in other places too is found at one of them.
            words.size >= 8 && finder.find(written(verse), limit = 40).none { AyahFinder.skeleton(written(it.verse)) == words }
        }
        assertEquals(emptyList<String>(), missed.map(text::reference))
    }

    @Test fun `misread and missing words`() {
        // A camera drops a word, misreads another and adds the ayah's number.
        assertEquals("2:185", place("شهر رمضان الذي انزل فيه القران هدي للناس وبينت من الهدي ١٨٥ والفرقان فمن شهد منكم الشهر فليصمه").first())
    }

    @Test fun `a page starts at its first ayah`() {
        val start = text.verse(18, 10)!!
        val found = finder.find((start until start + 6).joinToString("\n", transform = ::written))
        assertEquals(start, found.first().verse)
        assertTrue(AyahFinder.isClear(found))
    }

    @Test fun `a repeated ayah is in many places`() {
        // The refrain of Ash-Shu'ara, after each of its stories.
        val refrain = "ان في ذلك لايه وما كان اكثرهم مومنين"
        val found = place(refrain)
        assertTrue(found.size > 1)
        assertTrue(found.all { it.startsWith("26:") })
        assertFalse(AyahFinder.isClear(finder.find(refrain)))
        // An ayah that comes back every few lines is one stretch of the page: its first place.
        assertEquals(listOf("55:13"), place("فباي الاء ربكما تكذبان"))
    }

    @Test fun `what is not the Qur'an`() {
        assertEquals(emptyList<String>(), place("ذهب الولد الى المدرسة صباح اليوم مع صديقه"))
        assertEquals(emptyList<String>(), place("The quick brown fox jumps over the lazy dog"))
        assertEquals(emptyList<String>(), place("الله"))
        assertEquals(emptyList<String>(), place(""))
        assertFalse(AyahFinder.isClear(emptyList()))
    }
}
