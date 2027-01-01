package com.mujassir.daura.core.audio

import android.app.Application
import android.net.Uri
import android.os.Looper
import androidx.annotation.OptIn
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.BaseRenderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.RenderersFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mujassir.daura.core.audio.offline.OfflineRecitations
import com.mujassir.daura.core.content.ContentFiles
import com.mujassir.daura.core.content.quran.QuranContent
import com.mujassir.daura.core.content.quran.ReadingPlaces
import com.mujassir.daura.core.content.quran.Translation
import com.mujassir.daura.core.content.quran.TranslationTexts
import com.mujassir.daura.core.data.AppMessages
import com.mujassir.daura.core.data.db.DauraDatabase
import com.mujassir.daura.core.data.db.DocWriter
import com.mujassir.daura.core.data.net.Downloader
import com.mujassir.daura.core.data.people.People
import com.mujassir.daura.core.data.reading.QuranPlayback
import com.mujassir.daura.core.data.settings.AppSettings
import java.io.File
import java.io.IOException
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The real player on made-up recordings of short surahs, saved as downloads: every ayah is 2 s and each of its words 400 ms. No sound, no internet. */
@OptIn(UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class RecitationPlayerTest {
    /** Takes the sound and drops it, at the speed it would be heard. */
    internal class Silence : BaseRenderer(C.TRACK_TYPE_AUDIO) {
        private val buffer = DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_NORMAL)
        override fun getName() = "Silence"
        override fun supportsFormat(format: Format) = RendererCapabilities.create(C.FORMAT_HANDLED)
        override fun isReady() = true
        override fun isEnded() = hasReadStreamToEnd()
        override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
            while (!hasReadStreamToEnd() && readingPositionUs < positionUs + 500_000) { buffer.clear(); if (readSource(formatHolder, buffer, 0) == C.RESULT_NOTHING_READ) break }
        }
    }

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val http = OkHttpClient.Builder().addInterceptor { throw IOException("No internet") }.build()
    private val db = Room.inMemoryDatabaseBuilder(context, DauraDatabase::class.java).build()
    private val settings = AppSettings(PreferenceDataStoreFactory.create { File(context.cacheDir, "settings-${System.nanoTime()}.preferences_pb") }, scope)
    private val quran = QuranContent(ContentFiles(context), scope)
    private val text = runBlocking { quran.text() }
    private val messages = AppMessages()
    private val downloader = Downloader(http)
    private val offline = OfflineRecitations(context, http, downloader, quran, TranslationTexts(context, http, quran), settings, messages, scope)
    private val places = ReadingPlaces(settings, People(db.docs(), DocWriter(db.docs(), scope), settings, db.prayers(), scope), quran)
    private val player = RecitationPlayer(context, http, RecitationSource(context, http, quran, offline), offline, quran, places, settings, messages, ReciterPhotos(context, downloader))
    private val sounds = File(context.noBackupFilesDir, "Recitations")
    private val state get() = player.state.value
    private val place get() = state.verse?.let(text::key)

    @Before fun record() {
        // The service that keeps the app alive is Android's part.
        for (action in listOf("MediaLibraryService", "MediaSessionService")) shadowOf(context).declareActionUnbindable("androidx.media3.session.$action")
        player.renderers = RenderersFactory { _, _, _, _, _ -> arrayOf(Silence()) }
        for (surah in 112..114) for (reciter in listOf(7, 12)) {
            val ayat = text.chapter(surah)!!.ayat
            val timings = (1..ayat).joinToString(",") { ayah ->
                val from = (ayah - 1) * 2000
                val words = text.words(text.verse(surah, ayah)!!).size - 1
                """{"verse_key":"$surah:$ayah","timestamp_from":$from,"timestamp_to":${from + 2000},"segments":[${(1..words).joinToString(",") { "[$it,${from + (it - 1) * 100},${from + it * 100}]" }}]}"""
            }
            save("$reciter/$surah.mp3", mp3(false, ayat * 2000 * 441 / 11520 + 1))
            save("$reciter/$surah.json", """{"audio_files":[{"audio_url":"https://none/x.mp3","verse_timings":[$timings]}]}""".toByteArray())
        }
    }
    private fun save(name: String, bytes: ByteArray) = File(sounds, name).apply { parentFile!!.mkdirs() }.writeBytes(bytes)

    @After fun quiet() { player.stop(); run(100) }

    /** Lets time pass, for the player's own threads too. */
    private fun run(ms: Long) = repeat((ms / 10).toInt()) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(10)); Thread.sleep(1) }
    private fun until(what: String, ms: Long = 20_000, done: () -> Boolean) {
        var left = ms
        while (!done()) { if (left <= 0) error("$what never came: $state"); run(20); left -= 20 }
    }
    private fun verse(key: String) = text.verse(key)!!

    @Test fun `it goes on through the surahs, and stops after the last`() {
        player.play(verse("113:4"))
        assertEquals(Recitation.Status.Loading, state.status)
        until("113:4") { state.status == Recitation.Status.Playing && place == "113:4" }
        assertTrue(state.offline)
        until("a later word") { state.position >= 3 }
        assertEquals("Al-Falaq · Ayah 4", player.now.value.place)
        assertEquals("سورۃ الفلق · آیت 4", player.now.value.placeInUrdu)
        until("113:5") { place == "113:5" }
        until("114:1") { place == "114:1" }
        until("the end", 40_000) { !state.isOn }
        assertNull(messages.message.value)
        assertEquals(QuranPlayback.Status.Idle, player.now.value.status)
    }

    /** A passage of 112 in the preview of a video: what was heard, one after another. */
    private fun hear(passage: Passage, meanings: List<Uri>, stopAt: (Passage.Place) -> Boolean = { false }): Pair<List<Passage.Place>, Throwable?> {
        val heard = mutableListOf<Passage.Place>()
        var end: Result<Unit>? = null
        val audio = runBlocking { RecitationSource(context, http, quran, offline).surah(7, 112) }
        val job = CoroutineScope(Dispatchers.Main).launch {
            end = runCatching { PassagePlayer(context, player).play(audio, passage, meanings, 0.5, {}) { if (it != heard.lastOrNull()) heard += it } }
        }
        until("the end of the passage", 60_000) { if (heard.lastOrNull()?.let(stopAt) == true) job.cancel(); end != null }
        return heard to end!!.exceptionOrNull()
    }
    private fun passage(count: Int) = runBlocking { Passage.of(RecitationSource(context, http, quran, offline).surah(7, 112).timings, verse("112:1"), count, 7, text)!! }

    @Test fun `a passage is heard with its translations, and nothing after it`() {
        val clip = File(context.cacheDir, "clip.mp3").apply { writeBytes(mp3(false, 60)) }
        val (heard, problem) = hear(passage(2), List(2) { Uri.fromFile(clip) })
        assertNull(problem)
        assertEquals("Each ayah and then its translation", listOf(0 to false, 0 to true, 1 to false, 1 to true), heard.filter { it.word != 0 }.map { it.page to (it.word == Passage.MEANING) }.distinct())
        assertTrue("Word by word: $heard", heard.filter { it.page == 0 && it.word > 0 }.map { it.word }.let { it.size > 2 && it == it.sorted() })
        // Without them it is one piece.
        val (alone, _) = hear(passage(2), emptyList())
        assertEquals(listOf(0, 1), alone.map { it.page }.distinct())
        assertTrue(alone.none { it.word == Passage.MEANING })
    }

    @Test fun `a passage that is stopped or cannot be had`() {
        val clip = Uri.fromFile(File(context.cacheDir, "clip.mp3").apply { writeBytes(mp3(false, 60)) })
        val (heard, stopped) = hear(passage(2), listOf(clip, clip)) { it.word == Passage.MEANING }
        assertTrue("$stopped", stopped is kotlinx.coroutines.CancellationException)
        assertTrue(heard.none { it.page == 1 })
        val (_, problem) = hear(passage(1), listOf(Uri.parse("https://none/1.mp3")))
        assertTrue("$problem", problem is IOException)
    }

    @Test fun `listening has a place of its own, which practice leaves`() {
        places.saveFlowing(18, 60)
        player.play(verse("113:4"))
        until("113:5") { place == "113:5" }
        player.stop()
        assertEquals("113:5", runBlocking { text.key(places.listening()!!.verse) })
        assertEquals("18:60", runBlocking { text.key(places.now()!!.verse) })
        // A part asked for, as in practice.
        player.play(verse("112:1"), verse("112:2"), translated = false)
        until("112:2") { place == "112:2" }
        player.stop()
        assertEquals("113:5", runBlocking { text.key(places.listening()!!.verse) })
        // The play button on Today goes on from there.
        runBlocking { player.listenFromPlace() }
        until("113:5 again") { place == "113:5" }
    }

    @Test fun `a part heard to its end is over, a stopped one is not`() {
        player.play(verse("112:1"), verse("112:2"), translated = false)
        until("112:2") { place == "112:2" }
        assertTrue(!player.isOver)
        until("the end") { !state.isOn }
        assertTrue(player.isOver)
        player.play(verse("112:1"), verse("112:2"), translated = false)
        until("112:2 again") { place == "112:2" }
        player.stop()
        assertTrue(!player.isOver)
    }

    @Test fun `next and previous are ayat`() {
        player.play(verse("112:2"))
        until("112:2") { state.status == Recitation.Status.Playing }
        player.skip(1)
        until("112:3") { place == "112:3" }
        player.skip(-1)
        until("112:2 again") { place == "112:2" }
        player.pause()
        until("a pause") { state.status == Recitation.Status.Paused }
        player.resume()
        until("112:4") { place == "112:4" }
        player.skip(1)
        until("the next surah") { place == "113:1" }
    }

    private class Ear : DrillEar {
        val heard = mutableListOf<String>()
        override var isHearing = false
        override fun begin(drill: HifzDrillPlan) { heard += "begin" }
        override suspend fun open() { heard += "open" }
        override fun listen(drill: HifzDrillPlan, again: Boolean) { heard += "${drill.ayah}.${drill.round}${if (again) " again" else ""}"; isHearing = true }
        override fun rest() { heard += "rest"; isHearing = false }
        override fun close() { heard += "close" }
    }

    @Test fun `a drill leaves a silence after each ayah, and goes round`() {
        val ear = Ear().also(player::hearWith)
        places.saveListening("113:4")
        runBlocking { player.play(HifzDrillPlan.of(112, 4, listOf(2, 3), times = 1)) }
        val steps = mutableListOf<Pair<String?, Boolean>>()
        var time = 0
        until("112:2 again", 60_000) {
            time += 20
            if (state.status == Recitation.Status.Playing) (place to state.drill!!.isTurn).let { if (steps.lastOrNull() != it) steps += it }
            steps.size == 5
        }
        assertEquals(listOf("112:2" to false, "112:2" to true, "112:3" to false, "112:3" to true, "112:2" to false), steps)
        // Two ayat of 2 s, each with the shortest silence of 4 s.
        assertTrue("$time", time in 11_000..15_000)
        assertEquals(listOf("begin", "open", "2.1", "rest", "3.1", "rest"), ear.heard)
        assertEquals("Hifz · Al-Ikhlas · Ayah 2", player.now.value.place)
        // Listening keeps its own place.
        assertEquals("113:4", runBlocking { text.key(places.listening()!!.verse) })
        player.stop()
        assertEquals("close", ear.heard.last())
        assertNull(state.drill)
    }

    @Test fun `a drill pauses in a turn, skips by ayat, and goes on where it stopped`() {
        val ear = Ear().also(player::hearWith)
        settings[HifzDrills.ayat(112).of("myself")] = "1,3"
        runBlocking { player.practiseHifz(112) }
        until("the turn") { state.drill?.isTurn == true && state.status == Recitation.Status.Playing }
        player.pause()
        until("a pause") { state.status == Recitation.Status.Paused }
        assertEquals("rest", ear.heard.last())
        runBlocking { player.practiseHifz(112) }
        until("the same turn") { ear.heard.last() == "1.1 again" }
        player.skip(1)
        until("112:3") { place == "112:3" && state.drill?.isTurn == false && state.status == Recitation.Status.Playing }
        player.skip(1)
        until("the first again") { place == "112:1" }
        player.skip(-1)
        until("still the first") { place == "112:1" && state.status == Recitation.Status.Playing }
        player.skip(1)
        until("112:3 once more") { place == "112:3" }
        player.choose(Reciter.find(12))
        until("the other reciter") { state.reciter == 12 && state.status == Recitation.Status.Playing }
        assertEquals("112:3", place)
        player.stop()
        runBlocking { player.practiseHifz(112) }
        until("where it stopped") { place == "112:3" && state.status == Recitation.Status.Playing }
        // Something else ends it, and the microphone with it.
        player.play(verse("113:1"))
        assertEquals("close", ear.heard.last())
        until("113:1") { place == "113:1" && state.status == Recitation.Status.Playing }
        assertNull(state.drill)
    }

    @Test fun `a car chooses, pauses, skips and stops`() {
        assertNull("Nothing for others while nothing plays", player.sessionFor(isBrowsing = false))
        val car = player.sessionFor(isBrowsing = true)!!.player
        fun choose(item: MediaItem) { car.setMediaItem(item); car.prepare(); car.play() }
        choose(MediaItem.Builder().setMediaId("surah/113").build())
        until("113:1") { place == "113:1" && state.status == Recitation.Status.Playing }
        car.pause()
        until("a pause") { state.status == Recitation.Status.Paused }
        car.play()
        until("sound") { state.status == Recitation.Status.Playing }
        car.seekToNext()
        until("113:2") { place == "113:2" }
        choose(MediaItem.Builder().setRequestMetadata(MediaItem.RequestMetadata.Builder().setSearchQuery("hifz surah 112").build()).build())
        until("the drill") { place == "112:1" && state.drill != null && state.status == Recitation.Status.Playing }
        car.seekToNext()
        until("its next ayah") { place == "112:2" }
        assertEquals("Hifz · Al-Ikhlas · Ayah 2", car.mediaMetadata.title)
        car.stop()
        until("the end") { !state.isOn }
        // The play button goes on with the recitation, where it was.
        player.sessionFor(isBrowsing = true)!!.player.play()
        until("113:2 again") { place == "113:2" && state.status == Recitation.Status.Playing }
    }

    @Test fun `an ayah repeats, and goes on when it should not`() {
        player.play(verse("112:2"))
        until("112:2") { state.status == Recitation.Status.Playing }
        player.setRepeat(Repeat.Ayah)
        var starts = 0
        var before = 99
        val end = 7_000 / 20
        repeat(end) { run(20); assertEquals("112:2", place); if (state.position in 1 until before && before > 1) starts++; before = state.position }
        assertTrue("$starts", starts >= 3)
        player.setRepeat(Repeat.Off)
        until("112:3") { place == "112:3" }
    }

    @Test fun `the translation is read after each ayah, and one that is missing is skipped`() {
        for (ayah in listOf(1, 3, 4)) save("1002/112/${Voice.file(112, ayah)}", mp3(false, 40))
        save("1002/112.json", "[]".toByteArray())
        player.choose(Translation.find(234)!!)
        player.play(verse("112:1"))
        val heard = mutableListOf<Pair<String?, Boolean>>()
        until("113:1", 40_000) { (place to state.translating).let { if (state.status == Recitation.Status.Playing && heard.lastOrNull() != it) heard += it }; place == "113:1" }
        assertEquals(listOf("112:1" to false, "112:1" to true, "112:2" to false, "112:3" to false, "112:3" to true, "112:4" to false, "112:4" to true), heard.filter { it.first!!.startsWith("112") })
        assertNull(messages.message.value)
    }

    @Test fun `a lesson is one ayah`() {
        val end = scope.async(Dispatchers.Main) { player.recite(verse("112:2"), Reciter.MUALLIM, 1f) }
        until("the lesson") { state.status == Recitation.Status.Playing }
        assertTrue(state.lesson)
        assertEquals(QuranPlayback.Status.Idle, player.now.value.status)
        until("its end") { end.isCompleted }
        assertEquals(LessonEnd.Heard, runBlocking { end.await() })
        assertTrue(!state.isOn)
        val stopped = scope.async(Dispatchers.Main) { player.recite(verse("112:2"), 7) }
        until("another") { state.status == Recitation.Status.Playing }
        player.play(verse("113:1"))
        until("the answer") { stopped.isCompleted }
        assertEquals(LessonEnd.Stopped, runBlocking { stopped.await() })
        until("113:1") { place == "113:1" && state.status == Recitation.Status.Playing }
    }

    @Test fun `only the quoted words are recited`() {
        val end = scope.async(Dispatchers.Main) { player.recite(112, 1, 3, 1, 4, 12) }
        until("the words") { state.status == Recitation.Status.Playing }
        assertTrue(state.lesson)
        val heard = HashSet<Int?>()
        var time = 0
        while (!end.isCompleted && time < 6000) { if (state.isOn) heard += state.position; run(20); time += 20 }
        assertEquals(LessonEnd.Heard, runBlocking { end.await() })
        assertTrue("$heard", 1 !in heard && 4 in heard)
        // The two words and the ring of the last, not the ayah's two seconds.
        assertTrue("$time", time < 1600)
        val none = scope.async(Dispatchers.Main) { player.recite(112, 1, 1, 1, 40, 12) }
        until("an answer") { none.isCompleted }
        assertTrue((runBlocking { none.await() } as LessonEnd.Failed).reason.contains("Choose another reciter"))
    }

    @Test fun `what is neither saved nor reachable is said`() {
        player.play(verse("2:255"))
        until("a message") { messages.message.value != null }
        assertEquals("The recitation could not load. Check your connection.", messages.message.value!!.text)
        assertTrue(!state.isOn)
        val lesson = scope.async(Dispatchers.Main) { player.recite(verse("2:255"), 7) }
        until("an answer") { lesson.isCompleted }
        assertTrue(runBlocking { lesson.await() } is LessonEnd.Failed)
    }

    @Test fun `another reciter goes on with the same ayah, also when paused`() {
        player.play(verse("112:3"))
        until("112:3") { state.status == Recitation.Status.Playing }
        player.pause()
        until("a pause") { state.status == Recitation.Status.Paused }
        player.choose(Reciter.find(12))
        until("the other") { state.reciter == 12 && state.offline }
        assertEquals("112:3" to Recitation.Status.Paused, place to state.status)
        player.toggle()
        until("sound") { state.status == Recitation.Status.Playing }
        assertEquals("112:3", place)
    }
}
