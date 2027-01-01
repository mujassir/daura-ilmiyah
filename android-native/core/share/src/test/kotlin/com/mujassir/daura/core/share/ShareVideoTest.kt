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
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.mujassir.daura.core.audio.Reciter
import com.mujassir.daura.core.audio.ListenSettings
import com.mujassir.daura.core.audio.Passage
import com.mujassir.daura.core.audio.PassagePlayer
import com.mujassir.daura.core.audio.RecitationCut
import com.mujassir.daura.core.audio.RecitationPlayer
import com.mujassir.daura.core.audio.RecitationSource
import com.mujassir.daura.core.audio.ReciterPhotos
import com.mujassir.daura.core.audio.SurahAudio
import com.mujassir.daura.core.audio.SurahTimings
import com.mujassir.daura.core.audio.TranslationClips
import com.mujassir.daura.core.audio.Voice
import com.mujassir.daura.core.audio.offline.OfflineRecitations
import com.mujassir.daura.core.content.ContentFiles
import com.mujassir.daura.core.content.prayer.LearnBook
import com.mujassir.daura.core.content.prayer.LearnDuas
import com.mujassir.daura.core.content.prayer.PrayerBooks
import com.mujassir.daura.core.content.prayer.SalahText
import com.mujassir.daura.core.content.quran.QuranContent
import com.mujassir.daura.core.content.quran.ReadingPlaces
import com.mujassir.daura.core.content.quran.Translation
import com.mujassir.daura.core.content.quran.TranslationTexts
import androidx.room.Room
import com.mujassir.daura.core.data.db.DauraDatabase
import com.mujassir.daura.core.data.db.DocWriter
import com.mujassir.daura.core.data.people.People
import com.mujassir.daura.core.data.AppMessages
import com.mujassir.daura.core.data.net.Downloader
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.SupportLanguage
import com.mujassir.daura.core.data.settings.SupportLanguages
import com.mujassir.daura.core.design.ArabicFont
import com.mujassir.daura.core.design.DauraTheme
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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

    @Test fun `a moving background shows through every card that has a photo`() = runBlocking {
        val loops = photos.loops()
        assertEquals(15, loops.size)
        assertTrue(loops.all { it.isMoving })
        assertTrue("An id is one of a photo or of a clip", (loops + photos.library()).groupBy { it.id }.all { it.value.size == 1 })
        val content = ShareContent(null, listOf(ShareContent.Part(null, "بِسْمِ اللّٰهِ", null, null, "In the name of Allah")), "Al-Fatihah 1:1", null, null, listOf("Recited by Mishary Rashid Alafasy"), "en", false)
        for (loop in loops) for (shape in ShareShape.entries) {
            val clip = loop.fetched(shape.width.toFloat(), shape.height.toFloat())
            assertEquals("One comes with the app, for where there is no internet", loop.id == "shooting-stars", clip == null)
            if (clip == null) context.assets.open(loop.asset(shape.width.toFloat(), shape.height.toFloat())).close() else assertTrue(clip.name, clip.name.startsWith("${loop.id}-") && clip.sha256.length == 64)
            val design = ShareDesign(ShareLook(style = ShareStyle.Photo, shape = shape), ArabicFont.IndoPak)
            val card = cards.draw(content, design, loop)
            save("moving-${loop.id}-$shape", card.bitmap)
            assertEquals("As a picture it has its first picture", null, card.space)
        }
        for (style in ShareStyle.entries) for (shape in ShareShape.entries) for (place in SharePlace.entries) {
            val design = ShareDesign(ShareLook(style = style, shape = shape, place = place), ArabicFont.IndoPak)
            val card = cards.draw(content, design, loops.first(), clear = true)
            save("clear-$style-$shape-$place", card.bitmap)
            fun alpha(x: Float, y: Float) = card.bitmap.getPixel((x * 3).toInt(), (y * 3).toInt()) ushr 24
            val space = card.space
            if (style == ShareStyle.Plain) { assertEquals(null, space); assertEquals(255, alpha(5f, 5f)); continue }
            space!!
            val (wide, high) = SharePhoto.clipSize(space.width, space.height)
            val clip = space.place(wide, high)
            assertTrue("$style $shape $place: the clip fills its space", clip.left <= space.left + 0.01f && clip.top <= space.top + 0.01f && clip.right >= space.left + space.width - 0.01f && clip.bottom >= space.top + space.height - 0.01f)
            assertEquals("Not stretched", wide / high.toFloat(), clip.width / clip.height, 0.01f)
            // Clear to its edge, with the shade over it in a full photo.
            for (y in listOf(space.top + 2, space.top + space.height - 2)) assertTrue("$style $shape $place", alpha(space.left + 2, y).let { if (style == ShareStyle.Photo) it < 255 else it == 0 })
            if (style == ShareStyle.Panel) assertEquals("Beside it there is paper", 255, if (design.isSideBySide) alpha(space.width + 6, 4f) else alpha(4f, if (space.top > 0) space.top - 6 else space.height + 6))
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

    private fun player(downloader: Downloader, offline: OfflineRecitations): PassagePlayer {
        val db = Room.inMemoryDatabaseBuilder(context, DauraDatabase::class.java).build()
        val places = ReadingPlaces(settings, People(db.docs(), DocWriter(db.docs(), scope), settings, db.prayers(), scope), quran)
        return PassagePlayer(context, RecitationPlayer(context, http, RecitationSource(context, http, quran, offline), offline, quran, places, settings, AppMessages(), ReciterPhotos(context, downloader)))
    }

    /** The translation of an ayah read aloud, without a sound, as if it had been fetched. */
    private fun clip(voice: Int, surah: Int, ayah: Int, seconds: Double) = File(context.cacheDir, "translation-clips/$voice/${Voice.file(surah, ayah)}").apply { parentFile!!.mkdirs() }.writeBytes(
        ByteArray((seconds * 44_100 / 1152).toInt() * 417).also { all -> for (at in all.indices step 417) byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0).copyInto(all, at) },
    )
    private fun hasDescription(words: String) = compose.onAllNodesWithContentDescription(words, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun until(done: () -> Boolean) = compose.waitUntil(10_000) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)); done() }

    /** The preview with nothing from the internet. */
    private fun preview(piece: SharePiece): SharePreviewModel {
        Global.putFloat(context.contentResolver, Global.ANIMATOR_DURATION_SCALE, 0f)
        val downloader = Downloader(http)
        val texts = TranslationTexts(context, http, quran)
        val offline = OfflineRecitations(context, http, downloader, quran, texts, settings, AppMessages(), scope)
        val loops = ShareClips(context, downloader)
        val model = SharePreviewModel(
            context, settings, SupportLanguages(settings), quran, texts, photos, cards, RecitationSource(context, http, quran, offline), ShareVideos(context, cards, RecitationCut(http, downloader), loops),
            TranslationClips(context, downloader, offline), loops, player(downloader, offline), ReciterPhotos(context, downloader),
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
        compose.onNodeWithContentDescription("Video").performClick()
        wait("Mishary")
        compose.waitUntil(5_000) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)); model.state.value!!.canFilm }
        val state = model.state.value!!
        assertEquals("Its own title, words and source, and one line more", state.content.copy(credits = credits + "Recited by Mishary Rashid Alafasy"), state.cards.single())
        assertEquals("As text it is what it was", state.content.plain, state.plain)
        assertFalse("It is one card", hasDescription("1 ayah"))
        assertFalse("It has no translator to read aloud", has("Translation Audio"))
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

    @Test fun `only a video has a moving background`() {
        download(7, 112, (1..4).joinToString(",") { """{"verse_key":"112:$it","timestamp_from":${it * 18_000},"timestamp_to":${it * 18_000 + 17_000}}""" })
        val model = preview(SharePiece.ayah(text.verse(112, 1)!!, text))
        until { hasDescription("Video") }
        compose.onNodeWithText("Sky").performClick()
        assertFalse("A picture does not move", has("Moving"))
        compose.onNodeWithContentDescription("Video").performClick()
        until { model.state.value!!.film?.audio != null }
        compose.onNodeWithText("Background").performClick()
        compose.onNodeWithText("Moving").performClick()
        until { has("Moonlit Clouds") }
        val photo = model.state.value!!.look.photo
        compose.onNodeWithText("Moonlit Clouds").performClick()
        until { model.picture.value?.space?.photo?.id == "moonlit-clouds" }
        val state = model.state.value!!
        assertEquals("moonlit-clouds" to ShareStyle.Photo, state.photo?.id to state.look.style)
        assertEquals("The photo stays chosen", photo, state.look.photo)
        assertFalse("A clip is not blurred", has("Blur"))
        assertTrue(has("Shade"))
        // There is no internet here: it says so, and the one that comes with the app needs none.
        model.change { it.copy(showsMeaning = false) } // or it would say so of the translation
        until { has("This moving background needs the internet") }
        page("moving")
        compose.onNodeWithText("Shooting Stars").performScrollTo().performClick()
        until { model.picture.value?.space?.photo?.id == "shooting-stars" && !has("This moving background needs the internet") }
        compose.onNodeWithText("Moonlit Clouds").performScrollTo().performClick()
        until { model.picture.value?.space?.photo?.id == "moonlit-clouds" }
        compose.onNodeWithContentDescription("Picture").performClick()
        until { model.state.value!!.group == ShareGroup.All }
        assertEquals(photo, model.state.value!!.photo?.id)
        compose.onNodeWithContentDescription("Video").performClick()
        until { model.state.value!!.photo?.id == "moonlit-clouds" }
        // A photo takes its place.
        model.use(model.state.value!!.library.last())
        assertEquals(null, model.state.value!!.moving)
        assertEquals(model.state.value!!.library.last(), model.state.value!!.photo)
    }

    @Test fun `a clip is fetched once, and only kept when it is the file it should be`() = runBlocking {
        var asked = 0
        val file = "A clip".encodeToByteArray()
        val server = OkHttpClient.Builder().addInterceptor { chain ->
            asked++
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body(file.toResponseBody()).build()
        }.build()
        val clips = ShareClips(context, Downloader(server))
        val sum = MessageDigest.getInstance("SHA-256").digest(file).joinToString("") { "%02x".format(it) }
        val clip = ShareClip("test-${System.nanoTime()}", sum)
        assertEquals(null, clips.kept(clip))
        val both = listOf(async(Dispatchers.IO) { clips.get(clip) }, async(Dispatchers.IO) { clips.get(clip) }).awaitAll()
        assertEquals(both[0], both[1])
        assertEquals("A clip", clips.kept(clip)!!.readText())
        assertEquals(1, asked)
        val wrong = ShareClip("test-${System.nanoTime()}", "0".repeat(64))
        assertTrue(runCatching { clips.get(wrong) }.exceptionOrNull() is IOException)
        assertEquals(null, clips.kept(wrong))
        assertEquals(ShareClips.Now(failed = setOf(wrong.name)), clips.now.value)
    }

    @Test fun `a dua from a hadith is only a picture`() {
        val model = preview(SharePiece.learn(duas.duas.first { it.quran == null }))
        until { model.state.value!!.isReady }
        assertFalse(hasDescription("Video"))
        assertTrue(model.state.value!!.isReady)
    }

    @Test fun `the preview of a video`() {
        download(7, 112, (1..4).joinToString(",") { """{"verse_key":"112:$it","timestamp_from":${it * 18_000},"timestamp_to":${it * 18_000 + 17_000}}""" })
        val model = preview(SharePiece.ayah(text.verse(112, 1)!!, text))
        until { hasDescription("Video") }
        page("picture")
        assertFalse(has("ayah"))
        assertFalse("There is nothing to hear in a picture", has("Audio"))
        compose.onNodeWithContentDescription("Video").performClick()
        until { hasDescription("1 ayah") }
        assertEquals("Four would be longer than a minute", 3, model.state.value!!.film!!.most)
        // Quiet, 17 and what the last word rings on, quiet.
        until { hasDescription("Video length 0:18") }
        page("video")
        compose.onNodeWithContentDescription("1 ayah").performClick()
        compose.onNodeWithText("3 ayat").performClick()
        until { hasDescription("3 ayat") && hasDescription("Video length 0:54") }
        // With the translation there is less time.
        for (ayah in 1..4) clip(1001, 112, ayah, 5.0)
        compose.onNodeWithText("Translation Audio").performClick()
        until { hasDescription("2 ayat") && hasDescription("Video length 0:4") }
        assertEquals("Ibrahim Walk", model.state.value!!.voice?.name)
        page("video-audio")
        val readers = settings[ListenSettings.translation]
        compose.onNodeWithText("Read aloud by Ibrahim Walk", substring = true).performClick()
        wait("Fateh Muhammad Jalandhari")
        assertFalse("It has no recording", has("Al-Hilali & Khan"))
        page("voices")
        for (ayah in 1..4) clip(1002, 112, ayah, 30.0)
        compose.onNodeWithText("Fateh Muhammad Jalandhari").performClick()
        until { model.state.value!!.translation.id == 234 }
        assertEquals("The readers' own stays as it is", readers, settings[ListenSettings.translation])
        // What is heard is changed in Audio only.
        until { model.state.value!!.film!!.length != null }
        assertEquals("Two would be longer than a minute", 1, model.state.value!!.film!!.most)
        compose.onNodeWithText("Text").performClick()
        wait("Read aloud, so change it in Audio")
        page("video-text")
        compose.onNodeWithText("Audio").performClick()
        compose.onNodeWithText("Translation Audio").performClick()
        until { model.state.value!!.voice == null }
        compose.onNodeWithText("Text").performClick()
        until { !has("Read aloud, so") }
        // One without a recording can be on the card, and Yes changes it for one that has it.
        compose.onNodeWithText("Fateh Muhammad Jalandhari").performClick()
        wait("Al-Hilali & Khan")
        assertFalse("There is a switch for that", has("Arabic Only"))
        page("translators")
        compose.onNodeWithText("Al-Hilali & Khan").performClick()
        until { model.state.value!!.translation.id == 203 }
        compose.onNodeWithText("Audio").performClick()
        compose.onNodeWithText("Translation Audio").performClick()
        until { model.state.value!!.translation.id == 20 && model.state.value!!.voice != null }
        // Another reciter, whose recitation is not here.
        compose.onNodeWithText("Mishary Rashid Alafasy").performClick()
        val other = Reciter.all[1]
        wait(other.name)
        page("reciters")
        compose.onAllNodesWithText(other.name).onFirst().performClick()
        until { model.state.value!!.reciter == other }
        wait("This recitation needs the internet")
        page("video-offline")
        assertFalse(model.state.value!!.canFilm)
        compose.onNodeWithContentDescription("Picture").performClick()
        compose.waitUntil(5_000) { !has("This recitation needs") }
        assertFalse(has("Translation Audio"))
        compose.onNodeWithText("Layout").performClick()
        wait("Text Position")
        compose.onNodeWithText("Bottom").performSemanticsAction(SemanticsActions.OnClick)
        until { model.state.value!!.design.place == SharePlace.Bottom }
        page("layout")
    }

    /** What is beside, under and over the card, in each shape of it. */
    private fun shapes(name: String, isPlayUnder: Map<ShareShape, Boolean>) {
        download(7, 112, (1..4).joinToString(",") { """{"verse_key":"112:$it","timestamp_from":${it * 9_000},"timestamp_to":${it * 9_000 + 8_000}}""" })
        for (ayah in 1..4) clip(1001, 112, ayah, 5.0)
        val model = preview(SharePiece.ayah(text.verse(112, 1)!!, text))
        until { hasDescription("Video") }
        compose.onNodeWithContentDescription("Video").performScrollTo().performClick()
        until { hasDescription("1 ayah") }
        model.read(true)
        for ((shape, isUnder) in isPlayUnder) {
            model.change { it.copy(shape = shape) }
            until { model.picture.value!!.bitmap.let { it.width == shape.width * 3 && it.height == shape.height * 3 } && model.state.value!!.film!!.length != null }
            compose.waitForIdle()
            page("$name-$shape")
            val card = compose.onNodeWithContentDescription("Video card", substring = true).getUnclippedBoundsInRoot()
            val play = compose.onNodeWithContentDescription("Play the Recitation").getUnclippedBoundsInRoot()
            val rail = compose.onNodeWithContentDescription("1 ayah").getUnclippedBoundsInRoot()
            assertTrue("$shape: beside the card, not over it: $rail $card", rail.right <= card.left)
            assertEquals("$shape: its own shape", shape.width / shape.height.toFloat(), (card.right - card.left) / (card.bottom - card.top), 0.02f)
            assertEquals("$shape: $play $card", isUnder, play.top >= card.bottom)
            val share = compose.onNodeWithText("Share").getUnclippedBoundsInRoot()
            assertTrue("$shape: nothing over the buttons", play.bottom <= share.top || play.right <= share.left)
        }
    }

    @Test fun `on a phone`() = shapes("phone", mapOf(ShareShape.Vertical to false, ShareShape.Portrait to false, ShareShape.Horizontal to true))
    @Test @Config(qualifiers = "w891dp-h411dp-land-420dpi") fun `on a phone on its side`() = shapes("phone-side", mapOf(ShareShape.Vertical to false, ShareShape.Horizontal to true))
    @Test @Config(qualifiers = "w800dp-h1280dp-240dpi") fun `on a tablet`() = shapes("tablet", mapOf(ShareShape.Vertical to false, ShareShape.Horizontal to true))
    @Test @Config(qualifiers = "w1280dp-h800dp-land-240dpi") fun `on a tablet on its side`() = shapes("tablet-side", mapOf(ShareShape.Vertical to false, ShareShape.Horizontal to true))
    @Test @Config(qualifiers = "w360dp-h640dp-320dpi", fontScale = 2f) fun `on a small phone with the largest text`() = shapes("small", mapOf(ShareShape.Vertical to false, ShareShape.Horizontal to false))

    @Test fun `the words of a card are where they are asked for`() = runBlocking {
        val content = ShareContent(null, listOf(ShareContent.Part(null, "بِسْمِ اللّٰهِ الرَّحْمٰنِ الرَّحِیْمِ", null, null, "In the name of Allah, the Entirely Merciful, the Especially Merciful.")), "Al-Fatihah 1:1", null, null, emptyList(), "en", false)
        val sea = photos.find("sea")
        fun rows(design: ShareDesign, marksMeaning: Boolean = false): IntArray {
            val bitmap = cards.draw(content, design, sea, scale = 1f, marksMeaning = marksMeaning).bitmap
            save("place-${design.look.shape}-${design.place}-$marksMeaning", bitmap)
            return IntArray(bitmap.width * bitmap.height).also { bitmap.getPixels(it, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height) }
        }
        for (shape in listOf(ShareShape.Vertical, ShareShape.Portrait)) {
            val wide = shape.width * 3
            val centres = SharePlace.entries.map { place ->
                val design = ShareDesign(ShareLook(style = ShareStyle.Plain, shape = shape, place = place), ArabicFont.IndoPak)
                val pixels = rows(design)
                // The first and the last row with a letter, inside the gold line.
                val lit = (45 until shape.height * 3 - 45).filter { y -> (60 until wide - 60).any { x -> pixels[y * wide + x] != pixels[45 * wide + 60] } }
                (lit.first() + lit.last()) / 2
            }
            assertTrue("$centres", centres[0] < centres[1] - 60 && centres[1] < centres[2] - 60)
            assertEquals("$centres", shape.height * 1.5f, centres[1].toFloat(), 40f)
        }
        // All of the translation changes while it is read aloud, and nothing else.
        val design = ShareDesign(ShareLook(style = ShareStyle.Plain), ArabicFont.IndoPak)
        val plain = rows(design)
        val read = rows(design, marksMeaning = true)
        val changed = plain.indices.filter { plain[it] != read[it] }.map { it / (360 * 3) }
        assertTrue(changed.size > 2000 && changed.first() > 640 * 1.5f - 60)
    }
}
