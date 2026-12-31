package com.mujassir.daura.core.audio

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import com.mujassir.daura.core.content.ContentFiles
import com.mujassir.daura.core.content.quran.QuranContent
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class RecitationCutTest {
    private val text = runBlocking { QuranContent(ContentFiles(ApplicationProvider.getApplicationContext()), CoroutineScope(Dispatchers.Default)).text() }

    /** A frame of 44.1 kHz, in milliseconds. */
    private val frame = 1152 / 44.1
    private var asked = 0
    private fun cut(file: ByteArray, from: Double, to: Double) = runBlocking {
        asked = 0
        Mp3Part.of(from, to) { at, count -> asked += count; file.copyOfRange(at.toInt().coerceAtMost(file.size), (at + count).toInt().coerceAtMost(file.size)) }
    }
    /** Which frame of the file it is, as [mp3] writes it in each. */
    private fun number(bytes: ByteArray, at: Int = 0) = (0..3).fold(0) { all, one -> all or (bytes[at + 40 + one].toInt() shl (one * 7)) }

    @Test fun `a part of a long recording begins at the frame it says`() {
        val file = mp3(variable = false)
        val tag = "ID3".toByteArray() + byteArrayOf(4, 0, 0, 0, 0, 40, 0) + ByteArray(40 * 128) // a picture, longer than the first bytes read
        for ((name, whole) in listOf("plain" to file, "tagged" to tag + file)) for (from in listOf(0.0, 5_000.0, 321_987.0)) {
            val part = cut(whole, from, from + 20_000)!!
            assertEquals("$name $from", part.start, number(part.bytes) * frame, frame)
            assertTrue("What comes before a frame is there too", from == 0.0 || part.start < from - 200)
            assertTrue("It is whole", part.start + part.bytes.size / 16.0 >= from + 20_000)
            assertTrue("Only the part is asked for", asked < 360_000)
        }
    }

    @Test fun `the end of the file, with a tag after it`() {
        val part = cut(mp3(variable = false, frames = 1000) + "TAG".toByteArray() + ByteArray(125), 24_000.0, 1000 * frame)!!
        assertTrue(abs(part.start + part.bytes.size / 16.0 - 1000 * frame) < frame)
    }

    @Test fun `a recording whose bit rate changes is not guessed at`() {
        assertNull(cut(mp3(variable = true), 200_000.0, 210_000.0))
        // The same without the table that tells.
        val bare = mp3(variable = true).let { it.copyOfRange(417, it.size) }
        assertNull(cut(bare, 260_000.0, 262_500.0))
        assertNull(cut("<html>".toByteArray() + ByteArray(5000), 0.0, 1000.0))
    }

    private fun timings(verses: String) = SurahTimings.parse("""{"audio_files":[{"audio_url":"https://a/1.mp3","verse_timings":[$verses]}]}""", text)!!
    private val ikhlas = timings(
        """{"verse_key":"112:1","timestamp_from":9540,"timestamp_to":12220,"segments":[[1,9500,9880],[4,11220,12220]]},
           {"verse_key":"112:2","timestamp_from":12410,"timestamp_to":15080,"segments":[[1,12100,13880],[2,13880,15080]]},
           {"verse_key":"112:3","timestamp_from":15080,"timestamp_to":18450},
           {"verse_key":"112:4","timestamp_from":19150,"timestamp_to":59500}""",
    )
    private val first = text.verse(112, 1)!!
    private fun passage(ayah: Int, count: Int, reciter: Int = 7) = Passage.of(ikhlas, first + ayah - 1, count, reciter, text)

    @Test fun `ayat are taken whole, and nothing of the ones beside them`() {
        fun times(ayah: Int, count: Int) = passage(ayah, count)!!.let { it.from to it.to }
        assertEquals("From its first word, up to the next ayah", 9500.0 to 12410.0, times(1, 1))
        assertEquals("Not from before the ayah before is over", 12220.0 to 15080.0, times(2, 1))
        assertEquals("The last word rings on where there is room", 12220.0 to 18850.0, times(2, 2))
        assertEquals(listOf(first, first + 1, first + 2), passage(1, 3)!!.verses.map { it.verse })
        assertNull("Not past the end of the surah", passage(3, 3))
        assertNull(Passage.of(ikhlas, 0, 1, 7, text))
        assertTrue(passage(1, 1)!!.hasWords)
        assertEquals(false, passage(3, 1)!!.hasWords)
    }

    @Test fun `ayat are added while they fit, and the first is always allowed`() {
        fun most(ayah: Int, seconds: Double, limit: Int = 10) = Passage.most(ikhlas, first + ayah - 1, limit, seconds, 7, text)
        assertEquals(3, most(1, 30.0))
        assertEquals(4, most(1, 60.0))
        assertEquals(2, most(1, 60.0, limit = 2))
        assertEquals("Longer by itself", 1, most(4, 30.0))
    }

    @Test fun `the pause of the Muallim is not in it`() {
        val slow = timings("""{"verse_key":"112:1","timestamp_from":0,"timestamp_to":9000,"segments":[[1,0,900],[4,2000,4000]]}""")
        assertEquals(4900.0, Passage.of(slow, first, 1, Reciter.MUALLIM, text)!!.to, 0.0)
        assertEquals(9400.0, Passage.of(slow, first, 1, 7, text)!!.to, 0.0)
    }
}
