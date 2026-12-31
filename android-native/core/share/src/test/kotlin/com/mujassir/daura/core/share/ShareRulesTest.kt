package com.mujassir.daura.core.share

import com.mujassir.daura.core.audio.Passage
import com.mujassir.daura.core.audio.SurahTimings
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
        ShareState(piece, look, ArabicFont.IndoPak, support, look.translation(support, english.id), library = listOf(photo))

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
        val words = mapOf(5 to spelled("ع", "ح", "س"))
        assertFalse(state(piece).isReady)
        assertFalse(state(piece).copy(arabic = words).isReady)
        assertTrue(state(piece, ShareLook(showsMeaning = false)).copy(arabic = words).isReady)
        val ready = state(piece).copy(arabic = words, translated = mapOf(english.id to mapOf(5 to "Meaning")))
        assertTrue(ready.isReady)
        assertEquals("ع\n\nMeaning\n\n— a", ready.content.plain)
        // The Mushaf's own spelling is drawn, and not sent as text.
        val part = ready.copy(font = ArabicFont.Madinah).content.parts.single()
        assertEquals("س" to "ح", part.arabic to part.hafs)
        assertNull(ready.content.parts.single().hafs)
    }

    private fun spelled(indoPak: String, madinah: String, system: String) =
        mapOf(ArabicFont.IndoPak to indoPak, ArabicFont.Madinah to madinah, ArabicFont.System to system).mapValues { SpelledAyah(it.value.split(' ')) }

    @Test fun `the words of an ayah are found in what is drawn`() {
        val ayah = SpelledAyah(listOf("اب", "", "ج د", "ه"))
        assertEquals("اب ج د ه", ayah.text)
        assertEquals(listOf("اب", "", "ج د", "ه"), ayah.words.map { ayah.text.substring(it) })
    }

    @Test fun `the cards and the marks keep the recitation's own time`() {
        fun word(position: Int, from: Double) = SurahTimings.Segment(position, from, from + 400)
        fun verse(index: Int, from: Double, to: Double, vararg words: SurahTimings.Segment) = SurahTimings.Verse(index, from, to, words.toList())
        val passage = Passage(9_500.0, 20_000.0, listOf(
            verse(5, 9_540.0, 12_000.0, word(1, 9_500.0), word(2, 10_000.0), word(2, 10_500.0), word(1, 11_000.0)), // some said again
            verse(6, 12_500.0, 15_000.0), // no times
            verse(7, 15_000.0, 19_600.0, word(1, 14_990.0), word(2, 17_000.0)),
        ))
        val plan = ShareVideoPlan(passage)
        assertEquals(0.3 + 10.5 + 0.7, plan.seconds, 1e-9)
        assertEquals(plan.seconds, plan.pages.sumOf { it.seconds }, 1e-9)
        assertEquals("The first card stays until the second ayah begins", 0.3 + 3.0, plan.pages[0].seconds, 1e-9)
        fun marks(page: Int) = plan.pages[page].words.map { (from, word) -> Math.round(from * 1000) to word }
        assertEquals(listOf(300L to 1, 800L to 2, 1800L to 1), marks(0))
        assertEquals(emptyList<Pair<Long, Int>>(), marks(1))
        assertEquals("None is marked once it is over", listOf(0L to 1, 2000L to 2, 5000L to 0), marks(2))
    }

    private val fourAyat = SurahTimings("", listOf(
        SurahTimings.Verse(0, 9_540.0, 12_220.0, listOf(SurahTimings.Segment(1, 9_500.0, 9_880.0), SurahTimings.Segment(4, 11_220.0, 12_220.0))),
        SurahTimings.Verse(1, 12_410.0, 15_080.0, listOf(SurahTimings.Segment(1, 12_100.0, 13_880.0), SurahTimings.Segment(2, 13_880.0, 15_080.0))),
        SurahTimings.Verse(2, 15_080.0, 18_450.0, emptyList()), SurahTimings.Verse(3, 19_150.0, 59_500.0, emptyList()),
    ))
    private val passages = (1..4).map { Passage(9_500.0, fourAyat.verses[it - 1].to, fourAyat.verses.take(it)) }

    @Test fun `the minute of a video counts the translation too`() {
        fun most(vararg meanings: Double) = ShareVideoPlan.most(passages, meanings.toList())
        assertEquals(4, ShareVideoPlan.most(passages, null))
        assertEquals(4, most(1.0, 1.0, 1.0, 1.0))
        assertEquals("The recitation alone would have had room", 3, most(4.0, 4.0, 4.0, 4.0))
        assertEquals(2, most(20.0, 20.0, 20.0, 20.0))
        assertEquals("One is never too long", 1, most(90.0, 4.0, 4.0, 4.0))
        assertEquals("Not past a translation whose length is not known", 2, most(4.0, 4.0))
        assertEquals(1, most())
    }

    @Test fun `a translation read aloud comes after its ayah`() {
        val plan = ShareVideoPlan(passages[1], listOf(4.0, 6.0))
        assertEquals(0.3 + 2.72 + 0.5 + 4 + 0.5, plan.pages[0].seconds, 1e-9)
        assertEquals(2.86 + 0.5 + 6 + 0.7, plan.pages[1].seconds, 1e-9)
        assertEquals(plan.pages.sumOf { it.seconds }, plan.seconds, 1e-9)
        fun marks(page: Int) = plan.pages[page].words.takeLast(3).map { (from, word) -> Math.round(from * 1000) to word }
        assertEquals("The translation is marked while it is read, and no word", listOf(3020L to 0, 3520L to Passage.MEANING, 7520L to 0), marks(0))
        assertEquals(listOf(2860L to 0, 3360L to Passage.MEANING, 9360L to 0), marks(1))
    }

    @Test fun `the sound is where the cards say it is`() {
        val rate = ShareVideos.RATE
        val voice = FloatArray((passages[1].seconds * rate).toInt()) { 0.5f }
        val meanings = listOf(FloatArray(4 * rate) { 0.25f }, FloatArray(6 * rate) { 0.25f })
        val sound = ShareVideos.sound(passages[1], voice, meanings)
        val plan = ShareVideoPlan(passages[1], listOf(4.0, 6.0))
        assertEquals(plan.seconds, sound.size / rate.toDouble(), 0.001)
        fun at(second: Double) = sound[(second * rate).toInt()]
        val second = plan.pages[0].seconds
        assertEquals("Quiet, the ayah, quiet, its translation, quiet, the next", listOf(0f, 0.5f, 0f, 0.25f, 0f, 0.5f), listOf(0.2, 1.0, 3.2, 5.0, second - 0.2, second + 1).map(::at))
        assertEquals(listOf(0f, 0.25f, 0f), listOf(second + 3.0, second + 5, plan.seconds - 0.3).map(::at))
        // Without one it is a single piece, as it was recorded.
        val alone = ShareVideos.sound(passages[1], voice, emptyList())
        assertEquals(1.0 + passages[1].seconds, alone.size / rate.toDouble(), 0.001)
        assertTrue((rate..5 * rate).all { alone[it] == 0.5f })
    }

    @Test fun `the words are at the top, the middle or the bottom`() {
        fun place(style: ShareStyle, shape: ShareShape = ShareShape.Vertical, chosen: SharePlace? = null) = ShareDesign(ShareLook(style = style, shape = shape, place = chosen), ArabicFont.IndoPak).place
        assertEquals("As before there was a choice", listOf(SharePlace.Top, SharePlace.Bottom, SharePlace.Middle, SharePlace.Middle), ShareStyle.entries.map { place(it) })
        assertEquals("A panel has no middle", SharePlace.Bottom, place(ShareStyle.Panel, chosen = SharePlace.Middle))
        assertEquals("But beside its photo", SharePlace.Middle, place(ShareStyle.Panel, ShareShape.Horizontal, SharePlace.Middle))
        fun top(chosen: SharePlace, high: Float) = ShareDesign(ShareLook(place = chosen), ArabicFont.IndoPak).wordsTop(high)
        assertEquals(listOf(56f, 220f, 384f), SharePlace.entries.map { top(it, 200f) })
        assertEquals("Never above the edge", listOf(56f, 56f, 56f), SharePlace.entries.map { top(it, 600f) })
    }

    @Test fun `the translation is read aloud only in a video, and only one that has a recording`() {
        val piece = SharePiece(parts = listOf(SharePiece.Part(arabic = "")), source = com.mujassir.daura.core.content.prayer.SalahText("a", "b", "a"), verse = 5)
        val video = state(piece, ShareLook(readsMeaning = true)).copy(film = ShareFilm())
        assertEquals("Ibrahim Walk", video.voice?.name)
        assertNull(video.copy(film = null).voice)
        assertNull(video.copy(look = ShareLook()).voice)
        assertNull(video.copy(look = ShareLook(readsMeaning = true, showsMeaning = false)).voice)
        assertNull(video.copy(translation = Translation.find(203)!!).voice)
        assertEquals(listOf(20, 234, 9001), voiced.map { it.id }.sorted())
    }

    @Test fun `a look kept before there were videos`() {
        val look = Json.decodeFromString<ShareLook>("{\"shape\":\"Square\",\"ink\":2}")
        assertEquals(Triple(ShareShape.Square, null, true), Triple(look.shape, look.reciter, look.marksWords))
        assertEquals(null to false, look.place to look.readsMeaning)
        // The word being said is never in the colour of the others.
        for (ground in ShareGround.entries) for (ink in 0..2) ShareDesign(look.copy(style = ShareStyle.Plain, ground = ground, ink = ink), ArabicFont.IndoPak).let { assertTrue(it.mark != it.ink) }
    }

    @Test fun `a cut sound does not click`() {
        val sound = ShareVideos.quietEnds(FloatArray(ShareVideos.RATE) { 1f })
        assertEquals(listOf(0f, 1f, 0f), listOf(sound.first(), sound[ShareVideos.RATE / 2], sound.last()))
        assertTrue(sound.count { it < 1 } < ShareVideos.RATE / 40)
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
