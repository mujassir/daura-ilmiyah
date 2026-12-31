package com.mujassir.daura.core.share

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import android.provider.Settings.Global
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.mujassir.daura.core.audio.Reciter
import com.mujassir.daura.core.audio.ListenSettings
import com.mujassir.daura.core.audio.Passage
import com.mujassir.daura.core.audio.RecitationCut
import com.mujassir.daura.core.audio.RecitationSource
import com.mujassir.daura.core.audio.ReciterPhotos
import com.mujassir.daura.core.audio.SurahAudio
import com.mujassir.daura.core.audio.SurahTimings
import com.mujassir.daura.core.audio.offline.OfflineRecitations
import com.mujassir.daura.core.content.ContentFiles
import com.mujassir.daura.core.content.prayer.LearnBook
import com.mujassir.daura.core.content.prayer.LearnDuas
import com.mujassir.daura.core.content.prayer.PrayerBooks
import com.mujassir.daura.core.content.prayer.SalahText
import com.mujassir.daura.core.content.quran.QuranContent
import com.mujassir.daura.core.content.quran.Translation
import com.mujassir.daura.core.content.quran.TranslationTexts
import com.mujassir.daura.core.data.AppMessages
import com.mujassir.daura.core.data.net.Downloader
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.SupportLanguage
import com.mujassir.daura.core.data.settings.SupportLanguages
import com.mujassir.daura.core.design.ArabicFont
import com.mujassir.daura.core.design.DauraTheme
import java.io.File
import java.io.IOException
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The cards of a video and the preview it is made in, all but the making itself, which needs a phone. With DAURA_PAGES set, they are saved there to look at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h891dp-420dpi")
class ShareVideoTest {
    @get:Rule val compose = createComposeRule()
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val http = OkHttpClient.Builder().addInterceptor { throw IOException("No internet") }.build()
    private val settings = AppSettings(PreferenceDataStoreFactory.create { File(context.cacheDir, "settings-${System.nanoTime()}.preferences_pb") }, scope)
    private val files = ContentFiles(context)
    private val quran = QuranContent(files, scope)
    private val text = runBlocking { quran.text() }
    private val photos = SharePhotos(context, files)
    private val cards = ShareCards(context, photos)
    private val english = Translation.offered.first()

    @After fun close() { SharePreviews.close(); shadowOf(Looper.getMainLooper()).idle() }

    private fun save(name: String, bitmap: Bitmap) { System.getenv("DAURA_PAGES")?.let { folder -> File(folder, "share-$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 90, it) } } }

    private fun spelled(indoPak: String, madinah: String, system: String) =
        mapOf(ArabicFont.IndoPak to indoPak, ArabicFont.Madinah to madinah, ArabicFont.System to system).mapValues { SpelledAyah(it.value.split(' ')) }

    @Test fun `a video has a card for each of its ayat, with the reciter's name`() {
        val name = SalahText("Al-Fil 105:1", "الفیل", "")
        val words = (5..7).associateWith { spelled("ع$it", "ح$it", "س$it") }
        val timings = SurahTimings("https://a/1.mp3", emptyList())
        val audio = SurahAudio(7, 105, Uri.EMPTY, false, timings)
        val picture = ShareState(SharePiece(parts = listOf(SharePiece.Part(arabic = "")), source = name, verse = 5), ShareLook(), ArabicFont.IndoPak, SupportLanguage.English, english, library = listOf(SharePhoto("sea", "Sea", "nature")))
            .copy(arabic = words, translated = mapOf(english.id to mapOf(5 to "One", 6 to "Two")), ayat = mapOf(5 to name, 6 to name.copy(en = "Al-Fil 105:2")))
        assertEquals("The picture is as it was", listOf(picture.content), picture.cards)
        assertEquals(emptyList<String>(), picture.content.credits)
        val video = picture.copy(film = ShareFilm(audio, most = 2, wanted = 2))
        assertTrue(video.canFilm)
        assertEquals(listOf("Al-Fil 105:1", "Al-Fil 105:2"), video.cards.map { it.source })
        assertEquals(listOf("One", "Two"), video.cards.map { it.parts.single().meaning })
        assertTrue(video.cards.all { it.credits == listOf("Recited by Mishary Rashid Alafasy") })
        assertEquals("As text, the ayat and no reciter", "ع5\n\nOne\n\n— Al-Fil 105:1\n\nع6\n\nTwo\n\n— Al-Fil 105:2", video.plain)
        assertFalse("The recitation is not here", video.copy(film = ShareFilm()).canFilm)
        assertEquals("No more than there is time for", 1, ShareFilm(audio, most = 1, wanted = 4).ayat)
        val urdu = video.copy(translation = Translation.find(54)!!, translated = mapOf(54 to mapOf(5 to "ایک", 6 to "دو")))
        assertEquals(listOf("تلاوت: مشاري راشد العفاسي"), urdu.cards.first().credits)
    }

    @Test fun `only the word being said changes`() = runBlocking {
        val verse = text.verse(13, 28)!!
        val ids = text.firstWord(verse) until text.lastWord(verse)
        val madinah = quran.madinah()
        val all = mapOf(
            ArabicFont.IndoPak to SpelledAyah(text.words(verse).dropLast(1)), ArabicFont.Madinah to SpelledAyah(ids.map { madinah.hafs(it) }), ArabicFont.System to SpelledAyah(text.uthmani(verse)),
        )
        // The photos are of a kind that only a phone can read.
        for ((font, ayah) in all) {
            val part = ShareContent.Part(null, ayah.text, ayah.text.takeIf { font == ArabicFont.Madinah }, null, "Those who believe and whose hearts find rest in the remembrance of Allah.")
            val content = ShareContent(null, listOf(part), "Ar-Ra'd 13:28", null, null, listOf("Recited by Mishary Rashid Alafasy"), "en", false)
            val design = ShareDesign(ShareLook(style = ShareStyle.Plain), font)
            val sea = photos.find("sea")
            val scale = cards.fit(content, design)!!.scale
            fun pixels(marked: IntRange?) = cards.draw(content, design, sea, scale = scale, marked = marked).bitmap.also { save("card-$font-${marked?.first ?: "none"}", it) }
                .let { IntArray(it.width * it.height).also { all -> it.getPixels(all, 0, it.width, 0, 0, it.width, it.height) } }
            val plain = pixels(null)
            val marked = pixels(ayah.words[3])
            val changed = plain.indices.count { plain[it] != marked[it] }
            assertTrue("$font: $changed", changed in 200..plain.size / 20)
        }
    }

    private fun has(words: String) = compose.onAllNodesWithText(words, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun wait(words: String) = compose.waitUntil(20_000) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)); has(words) }

    /** A recitation that is on the phone. */
    private fun download(reciter: Int, surah: Int, ayat: String) {
        val folder = File(context.noBackupFilesDir, "Recitations/$reciter").apply { mkdirs() }
        File(folder, "$surah.mp3").writeBytes(ByteArray(10))
        File(folder, "$surah.json").writeText("""{"audio_files":[{"audio_url":"https://none/x.mp3","verse_timings":[$ayat]}]}""")
    }

    private fun page(name: String) { compose.waitForIdle(); Thread.sleep(1500); shadowOf(Looper.getMainLooper()).idle(); compose.waitForIdle(); save(name, compose.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap()) }

    /** The preview with nothing from the internet. */
    private fun preview(piece: SharePiece): SharePreviewModel {
        Global.putFloat(context.contentResolver, Global.ANIMATOR_DURATION_SCALE, 0f)
        val downloader = Downloader(http)
        val texts = TranslationTexts(context, http, quran)
        val offline = OfflineRecitations(context, http, downloader, quran, texts, settings, AppMessages(), scope)
        val model = SharePreviewModel(
            context, settings, SupportLanguages(settings), quran, texts, photos, cards, RecitationSource(context, http, quran, offline), ShareVideos(context, cards, RecitationCut(http, downloader)),
            ReciterPhotos(context, downloader),
        )
        compose.setContent { DauraTheme(false) { Surface { SharePreviewHost(model) } } }
        settings[ShareLook.setting] = """{"style":"Plain"}"""
        SharePreviews.open(piece)
        compose.waitUntil(20_000) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)); model.picture.value != null }
        return model
    }

    private val duas = runBlocking { PrayerBooks(files).learn(LearnBook.Duas) }

    @Test fun `the reciters' words are those of each dua from the Qur'an`() {
        val all = duas.of(LearnDuas.QURAN)
        assertEquals(54, all.size)
        for (dua in all) {
            val quote = dua.quran!!
            var at = 0.0
            val verses = (quote.from[0]..quote.to[0]).map { text.verse(quote.s, it)!! }.map { verse ->
                val from = at
                SurahTimings.Verse(verse, from, from + 100_000, (1 until text.words(verse).size).map { SurahTimings.Segment(it, at, at + 1000).also { at += 1000 } }).also { at = from + 100_000 }
            }
            val said = Passage.of(SurahTimings("", verses), quote, text)!!.verses.single().segments.map { it.position }
            val words = SpelledAyah(dua.lines.single().ar.split(' '))
            assertEquals("${dua.id}: the letters are counted in what is drawn", dua.lines.single().ar, words.text)
            assertEquals(dua.id, (1..words.words.size).toList(), said)
        }
    }

    @Test fun `the preview of a dua from the Qur'an`() {
        download(7, 2, """{"verse_key":"2:201","timestamp_from":1000,"timestamp_to":15000,"segments":[${(1..14).joinToString(",") { "[$it,${it * 1000},${it * 1000 + 1000}]" }}]}""")
        download(12, 2, """{"verse_key":"2:201","timestamp_from":1000,"timestamp_to":15000}""")
        val dua = duas.dua("2-201")!!
        val model = preview(SharePiece.learn(dua))
        page("dua-picture")
        val credits = model.state.value!!.cards.single().credits
        compose.onNodeWithText("Video").performClick()
        wait("Mishary")
        compose.waitUntil(5_000) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)); model.state.value!!.canFilm }
        val state = model.state.value!!
        assertEquals("Its own title, words and source, and one line more", state.content.copy(credits = credits + "Recited by Mishary Rashid Alafasy"), state.cards.single())
        assertEquals("As text it is what it was", state.content.plain, state.plain)
        assertFalse("It is one card", has("ayah"))
        page("dua-video")
        // As in the video, at its sixth word.
        val content = state.cards.single()
        val design = state.design
        save("dua-card", cards.draw(content, design, runBlocking { photos.find("sea") }, scale = cards.fit(content, design)!!.scale, marked = SpelledAyah(dua.lines.single().ar.split(' ')).words[5]).bitmap)
        // Al-Husary's times, here without those of the words.
        model.change { it.copy(reciter = 12) }
        wait("cannot be cut to these words")
        assertFalse(model.state.value!!.canFilm)
        assertFalse(has("Try Again"))
        page("dua-other")
    }

    @Test fun `a dua from a hadith is only a picture`() {
        val model = preview(SharePiece.learn(duas.duas.first { it.quran == null }))
        wait("Preview")
        assertFalse(has("Video"))
        assertTrue(model.state.value!!.isReady)
    }

    @Test fun `the preview of a video`() {
        download(7, 112, (1..4).joinToString(",") { """{"verse_key":"112:$it","timestamp_from":${it * 18_000},"timestamp_to":${it * 18_000 + 17_000}}""" })
        val model = preview(SharePiece.ayah(text.verse(112, 1)!!, text))
        wait("Video")
        page("picture")
        assertFalse(has("1 ayah"))
        compose.onNodeWithText("Video").performClick()
        wait("1 ayah")
        assertEquals("Four would be longer than a minute", 3, model.state.value!!.film!!.most)
        page("video")
        compose.onNodeWithText("1 ayah").performClick()
        compose.onNodeWithText("3 ayat").performClick()
        wait("3 ayat")
        compose.onNodeWithText("Text").performClick()
        wait("Mark Each Word")
        page("video-text")
        // The translator, from the readers' list. Theirs stays as it is.
        val readers = settings[ListenSettings.translation]
        compose.onAllNodesWithText("Translation").onFirst().performClick()
        wait("Saheeh International")
        page("video-translator")
        compose.onNodeWithText("Saheeh International").performClick()
        wait("Al-Hilali & Khan")
        assertFalse("There is a switch for that", has("Arabic Only"))
        assertFalse("The video does not read it aloud", has("Audio"))
        page("translators")
        compose.onNodeWithText("Al-Hilali & Khan").performClick()
        compose.waitUntil(5_000) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)); model.state.value!!.translation.id == 203 }
        assertEquals(readers, settings[ListenSettings.translation])
        // Another reciter, whose recitation is not here.
        compose.onNodeWithText("Mishary Rashid Alafasy").performClick()
        val other = Reciter.all[1]
        wait(other.name)
        page("reciters")
        compose.onAllNodesWithText(other.name).onFirst().performClick()
        compose.waitUntil(5_000) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)); model.state.value!!.reciter == other }
        wait("This recitation needs the internet")
        page("video-offline")
        assertFalse(model.state.value!!.canFilm)
        compose.onNodeWithText("Picture").performClick()
        compose.waitUntil(5_000) { !has("This recitation needs") }
    }
}
