package com.mujassir.daura.core.share

import com.mujassir.daura.core.content.hadith.FullHadith
import com.mujassir.daura.core.content.hadith.HadithBook
import com.mujassir.daura.core.content.hadith.HadithEntry
import com.mujassir.daura.core.content.prayer.Dua
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.content.quran.Translation
import com.mujassir.daura.core.data.reading.DailyVerse
import com.mujassir.daura.core.data.settings.SupportLanguage
import com.mujassir.daura.core.design.ArabicFont
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareRulesTest {
    private val photo = SharePhoto("sea", "Sea", "nature", focus = mapOf("vertical" to 0.75f, "horizontal" to 0.75f))
    private val english = Translation.offered.first()
    private fun state(piece: SharePiece, look: ShareLook = ShareLook(), support: SupportLanguage = SupportLanguage.English) =
        ShareState(piece, look, ArabicFont.IndoPak, support, look.translation(support, english.id), listOf(photo))

    @Test fun `it starts with a full photo, and keeps what is chosen`() {
        assertEquals(ShareStyle.Photo, ShareLook().style)
        val look = ShareLook(style = ShareStyle.Page, shape = ShareShape.Square, meaningSize = 1.3f)
        assertEquals(look, Json.decodeFromString<ShareLook>(Json.encodeToString(look)))
    }

    @Test fun `the translation is in the supporting language until another is chosen`() {
        val (english, urdu) = SupportLanguage.entries
        fun Translation.isIn(language: String) = assertEquals(language, this.language)
        val look = ShareLook()
        assertEquals(20, look.translation(english, 20).id)
        assertEquals("The reader's own, where it is in the language", 54, look.translation(urdu, 54).id)
        look.translation(urdu, 20).isIn("Urdu")
        look.translation(english, 9001).isIn("English")
        assertEquals(SalahLanguage.Urdu to SalahLanguage.English, look.language(urdu) to look.language(english))

        val chosen = look.choose(Translation.find(9001)!!, urdu).choose(SalahLanguage.Roman, urdu)
        assertEquals(9001 to SalahLanguage.Roman, chosen.translation(urdu, 20).id to chosen.language(urdu))
        // Another supporting language starts afresh, for both.
        assertEquals(20 to SalahLanguage.English, chosen.translation(english, 20).id to chosen.language(english))
        assertEquals(20, chosen.choose(SalahLanguage.Urdu, english).translation(english, 20).id)
    }

    @Test fun `the photo stays in the same part of the day, and is that time's in another`() {
        assertEquals("sunrise", ShareLook(photo = "forest").openedAt(6).photo) // the first time
        val morning = ShareLook().openedAt(6).copy(photo = "forest", arabicSize = 1.2f)
        for (hour in 5..10) assertEquals("forest", morning.openedAt(hour).photo)
        assertEquals(listOf("sea", "sunset", "night", "night"), listOf(11, 17, 20, 4).map { morning.openedAt(it).photo })
        assertEquals("The rest is kept", 1.2f, morning.openedAt(17).arabicSize)
        assertEquals("Past midnight is the same night", "forest", ShareLook().openedAt(22).copy(photo = "forest").openedAt(1).photo)
        assertEquals("forest", Json.decodeFromString<ShareLook>(Json.encodeToString(morning)).openedAt(9).photo)
        // The look of the version before this one, which kept no time.
        assertEquals("night", Json.decodeFromString<ShareLook>("{\"photo\":\"forest\"}").openedAt(23).photo)
    }

    @Test fun `the verse of the day in the supporting language`() {
        val verse = DailyVerse.all.first()
        val urdu = state(SharePiece.daily(verse), support = SupportLanguage.Urdu)
        assertEquals("${verse.arabic}\n\n${verse.urdu}\n\n— ${verse.urduReference}", urdu.content.plain)
        assertTrue(urdu.isReady)
        val other = state(SharePiece.daily(verse))
        assertEquals("${verse.arabic}\n\n${verse.english}\n\n— Al-Baqarah 2:152", other.content.plain)
    }

    @Test fun `a hadith with its grade and who gave it`() {
        val book = HadithBook(1, "ibnmajah", "Sunan Ibn Majah", "ع", "ابن ماجہ", 1)
        val piece = SharePiece.hadith(HadithEntry(1, book, FullHadith("224", "ع", "Meaning", null, g = listOf(listOf("Zubair", "Daif")), k = 2)))
        // There is no Urdu for it, so it goes in English.
        assertEquals("ع\n\nMeaning\n\n— Ibn Majah 224 (Weak)\nDaif, by Zubair", state(piece, support = SupportLanguage.Urdu).content.plain)
        assertFalse(state(piece, support = SupportLanguage.Urdu).content.isUrdu)
    }

    @Test fun `an ayah waits for its words and its translation`() {
        val piece = SharePiece(parts = listOf(SharePiece.Part(arabic = "")), source = com.mujassir.daura.core.content.prayer.SalahText("a", "b", "a"), verse = 5)
        val words = mapOf(ArabicFont.IndoPak to "ع", ArabicFont.Madinah to "ح", ArabicFont.System to "س")
        assertFalse(state(piece).isReady)
        assertFalse(state(piece).copy(arabic = words).isReady)
        assertTrue(state(piece, ShareLook(showsMeaning = false)).copy(arabic = words).isReady)
        val ready = state(piece).copy(arabic = words, translated = mapOf(english.id to "Meaning"))
        assertTrue(ready.isReady)
        assertEquals("ع\n\nMeaning\n\n— a", ready.content.plain)
        // The Mushaf's own spelling is drawn, and not sent as text.
        val part = ready.copy(font = ArabicFont.Madinah).content.parts.single()
        assertEquals("س" to "ح", part.arabic to part.hafs)
        assertNull(ready.content.parts.single().hafs)
    }

    @Test fun `a dua without what is not asked for`() {
        val piece = SharePiece.dua(Dua("Title", "Food", "ع", "Said", "Meaning", "Source", "3 times"))
        assertEquals("Title\n\n3 times\n\nع\n\nMeaning\n\n— Source", state(piece).content.plain)
        assertEquals("Title\n\n3 times\n\nع\n\nSaid\n\n— Source", state(piece, ShareLook(showsMeaning = false, showsPronunciation = true)).content.plain)
    }

    @Test fun `the photo fills its space, with the subject where it is asked for`() {
        for ((width, height) in listOf(360f to 640f, 360f to 360f, 640f to 360f, 230f to 360f)) {
            val (wide, high) = if (SharePhoto.cut(width, height) == "horizontal") 2160 to 1215 else 1215 to 2160
            val place = photo.place(wide, high, width, height, 0.6f)
            assertTrue(place.left <= 0.01f && place.top <= 0.01f && place.right >= width - 0.01f && place.bottom >= height - 0.01f)
        }
        val place = photo.place(1215, 2160, 360f, 360f, 0.6f)
        assertEquals(0.6f * 360, place.top + 0.75f * (place.bottom - place.top), 0.5f)
    }

    @Test fun `the shade is as dark as the brightest spot behind the text needs`() {
        fun light(vararg rows: Int) = ShareLight(rows)
        assertEquals(0f, light(0xFF000000.toInt()).shade(0f, 4f), 0f)
        val white = light(0xFFFFFFFF.toInt(), 0xFF000000.toInt())
        val shade = white.shade(0f, 4f)
        assertTrue((ShareLight.luminance(0xE4BF71) + 0.05f) / (ShareLight.luminance(0xFFFFFF, 1 - shade) + 0.05f) >= 4.5f)
        assertEquals("Only the rows behind the text count", 0f, white.shade(4f, 8f), 0f)
    }

    @Test fun `a blur keeps an even colour, and spreads a spot`() {
        val even = IntArray(12 * 9) { 0xFF336699.toInt() }
        blur(even, 12, 9, 2f)
        assertTrue(even.all { it == 0xFF336699.toInt() })
        val spot = IntArray(21 * 21) { 0xFF000000.toInt() }.also { it[10 * 21 + 10] = 0xFFFFFFFF.toInt() }
        blur(spot, 21, 21, 1f)
        assertTrue(spot[10 * 21 + 10] and 0xFF in 1..200 && spot[10 * 21 + 11] and 0xFF > 0 && spot[0] and 0xFF == 0)
    }

    @Test fun `every photo has its two cuts, and its photographer in the credits`() {
        val folder = File("../../../ios/Daura/Resources/share-photos")
        val credits = File("../../feature/settings/src/main/kotlin/com/mujassir/daura/feature/settings/AboutScreens.kt").readText()
        val photos = Json.parseToJsonElement(File(folder, "photos.json").readText()).jsonObject.getValue("photos").jsonArray.map { it.jsonObject }
        assertEquals(9, photos.size)
        assertTrue(photos.map { it.getValue("id").jsonPrimitive.content }.containsAll(PartOfDay.entries.map { it.photo }))
        for (one in photos) {
            fun text(name: String) = one.getValue(name).jsonPrimitive.content
            for (cut in listOf("vertical", "horizontal")) assertTrue(File(folder, "${text("id")}-$cut.heic").exists())
            assertTrue("${text("name")} by ${text("by")}" in credits)
        }
    }
}
