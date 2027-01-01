package com.mujassir.daura.core.audio

import android.app.Application
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mujassir.daura.core.audio.CarLibrary.Wish
import com.mujassir.daura.core.content.ContentFiles
import com.mujassir.daura.core.content.quran.QuranContent
import com.mujassir.daura.core.content.quran.ReadingPlaces
import com.mujassir.daura.core.data.db.DauraDatabase
import com.mujassir.daura.core.data.db.DocWriter
import com.mujassir.daura.core.data.people.People
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.Settings
import java.io.File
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
class CarLibraryTest {
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(Dispatchers.Default)
    private val db = Room.inMemoryDatabaseBuilder(context, DauraDatabase::class.java).build()
    private val settings = AppSettings(PreferenceDataStoreFactory.create { File(context.cacheDir, "settings-${System.nanoTime()}.preferences_pb") }, scope)
    private val quran = QuranContent(ContentFiles(context), scope)
    private val places = ReadingPlaces(settings, People(db.docs(), DocWriter(db.docs(), scope), settings, db.prayers(), scope), quran)
    private val library = CarLibrary(context, quran, places, settings)
    private fun rows(id: String) = runBlocking { library.children(id)!! }
    private fun said(words: String) = runBlocking { library.said(words) }
    private fun from(key: String) = Wish.From(runBlocking { quran.text() }.verse(key)!!)

    @Test fun `the lists of the car`() {
        assertEquals(listOf("Daura", "Surahs", "Parahs"), rows("root").map { it.mediaMetadata.title })
        assertTrue(rows("root").all { it.mediaMetadata.isBrowsable == true && it.mediaMetadata.artworkUri!!.scheme == "android.resource" })
        settings[Settings.lastSurah.of("myself")] = 67
        settings[HifzDrills.ayat(67).of("myself")] = "1,2,3"
        places.saveListening("18:10")
        assertEquals(listOf("Hifz" to "Al-Mulk · 3 ayat", "Continue Recite" to "Al-Kahf · Ayah 10"), rows("home").map { it.mediaMetadata.title to it.mediaMetadata.subtitle })
        assertEquals(114, rows("surahs").size)
        assertEquals("67. Al-Mulk", rows("surahs")[66].mediaMetadata.title)
        assertEquals(30, rows("parahs").size)
        assertNull(runBlocking { library.children("else") })
    }

    @Test fun `every row plays something`() {
        for (list in listOf("home", "surahs", "parahs")) for (row in rows(list)) {
            assertTrue(row.mediaId, runBlocking { library.wish(row.mediaId) } != null)
            assertEquals(row.mediaId, runBlocking { library.item(row.mediaId) }?.mediaId)
        }
        assertEquals(from("67:1"), runBlocking { library.wish("surah/67") })
        assertNull(runBlocking { library.wish("surah/115") })
        assertNull(runBlocking { library.wish("7-67--1-false") })
    }

    @Test fun `what is said`() {
        assertEquals(Wish.Hifz(), said("Hifz"))
        assertEquals(Wish.Hifz(), said("play hifz on Daura"))
        assertEquals(Wish.Hifz(67), said("practise Al-Mulk in Daura"))
        assertEquals(Wish.Hifz(67), said("Hifz surah 67"))
        assertEquals(from("36:1"), said("play Surah Yaseen"))
        assertEquals(from("18:1"), said("surah al kahf"))
        assertEquals(from("78:1"), said("play parah 30"))
        assertEquals(Wish.Continue, said(""))
        assertEquals(Wish.Continue, said("play Daura"))
        assertNull(said("play some jazz music"))
    }
}
