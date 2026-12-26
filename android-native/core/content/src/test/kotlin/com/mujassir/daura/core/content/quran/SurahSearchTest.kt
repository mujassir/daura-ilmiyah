package com.mujassir.daura.core.content.quran

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.mujassir.daura.core.content.ContentFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Surahs found however their names are spelled. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class SurahSearchTest {
    private val content = QuranContent(ContentFiles(ApplicationProvider.getApplicationContext()), CoroutineScope(Dispatchers.Default))
    private val text = runBlocking { content.text() }
    private val search = runBlocking { content.surahSearch() }
    private fun find(typed: String) = search.find(typed).map { it.id }
    /** Each of the spellings finds the surah before any other. */
    private fun first(surah: Int, vararg typed: String) { for (one in typed) assertEquals(one, surah, find(one).firstOrNull()) }

    @Test fun `every surah is found by the name it is shown with`() {
        for (chapter in text.chapters) {
            first(chapter.id, chapter.name, chapter.name.lowercase(), chapter.name.replace("-", " "), "Surah ${chapter.name}", chapter.arabic, chapter.urdu)
        }
    }

    @Test fun `one name in many spellings`() {
        first(36, "yaseen", "Ya-sin", "Yaasin", "yasin", "Ya Seen", "surah yaseen", "Surat Yasin", "YASEEN ")
        first(2, "Al Bakara", "baqarah", "baqara", "Al-Baqarah", "albaqarah", "bakra")
        first(1, "fatiha", "Fateha", "al faatihah")
        first(4, "nisa", "annisa", "An-Nisaa")
        first(8, "anfal", "Al Anfaal")
        first(18, "kahf", "al kahf")
        first(24, "noor", "An Nur")
        first(62, "jumma", "Jumuah")
        first(91, "shams", "ashshams", "Ash-Shams")
        first(112, "ikhlas", "Al Iklas")
    }

    @Test fun `other names`() {
        first(111, "Lahab", "tabbat", "لہب")
        first(17, "Bani Israel", "bani israil", "بنی اسرائیل")
        first(9, "Baraat")
        first(40, "Mumin")
        first(67, "Tabarak", "تبارک")
        first(76, "Dahr")
        first(94, "Inshirah", "alam nashrah")
        first(96, "Iqra")
        first(1, "Alhamd", "الحمد")
    }

    @Test fun `Arabic and Urdu`() {
        first(36, "یٰسین", "یاسین", "يس")
        first(2, "البقرة", "البقره", "بقرہ", "سورۃ البقرہ", "سورة البقرة")
        first(1, "الفاتحه", "فاتحہ")
        assertTrue(find("ظظظ").isEmpty())
    }

    @Test fun `numbers and meanings`() {
        assertEquals(listOf(2), find("2"))
        assertEquals(listOf(36), find("٣٦"))
        assertEquals(listOf(36), find("۳۶"))
        assertTrue(find("115").isEmpty())
        first(2, "cow", "The Cow")
        first(16, "bee")
        assertEquals((1..114).toList(), find("  "))
    }

    @Test fun `a wrong letter only when nothing else fits`() {
        first(2, "baqrah", "bakarha")
        first(55, "rehmaan", "rahmn")
        first(12, "yusif")
        // Three letters are too few to guess from, and this is no name at all.
        assertTrue(find("xyz").isEmpty())
        assertTrue(find("blorptix").isEmpty())
    }

    @Test fun `parahs by number and by surah`() {
        val parahs = text.parahs(indoPak = true)
        fun numbers(typed: String) = search.parahs(typed, parahs).map { it.number }
        assertEquals((1..30).toList(), numbers(""))
        assertEquals(listOf(7), numbers("7"))
        assertEquals(listOf(7), numbers("parah 7"))
        assertEquals(listOf(7), numbers("Juz 7"))
        assertEquals(listOf(2, 3), numbers("bakara"))
        assertEquals(listOf(23), numbers("yaseen"))
        assertEquals(listOf(22), search.parahs("ahzab", parahs).map { it.number })
        assertTrue(numbers("31").isEmpty())
    }
}
