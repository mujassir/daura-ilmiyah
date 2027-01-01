package com.mujassir.daura.feature.prayer

import android.app.Application
import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mujassir.daura.core.audio.RecitationPlayer
import com.mujassir.daura.core.audio.RecitationSource
import com.mujassir.daura.core.audio.ReciterPhotos
import com.mujassir.daura.core.audio.arabic.ArabicClips
import com.mujassir.daura.core.audio.arabic.ArabicPlayer
import com.mujassir.daura.core.audio.arabic.ArabicVoice
import com.mujassir.daura.core.audio.arabic.Heard
import com.mujassir.daura.core.audio.offline.OfflineRecitations
import com.mujassir.daura.core.content.ContentFiles
import com.mujassir.daura.core.content.arabic.ArabicContent
import com.mujassir.daura.core.content.hadith.HadithBook
import com.mujassir.daura.core.content.hadith.HadithLibrary
import com.mujassir.daura.core.content.prayer.LearnBook
import com.mujassir.daura.core.content.prayer.PrayerBooks
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.content.quran.QuranContent
import com.mujassir.daura.core.content.quran.ReadingPlaces
import com.mujassir.daura.core.content.quran.TranslationTexts
import com.mujassir.daura.core.data.AppMessages
import com.mujassir.daura.core.data.db.DauraDatabase
import com.mujassir.daura.core.data.db.DocWriter
import com.mujassir.daura.core.data.net.Downloader
import com.mujassir.daura.core.data.people.People
import com.mujassir.daura.core.data.people.FamilyRole
import com.mujassir.daura.core.data.place.PlaceStore
import com.mujassir.daura.core.data.prayer.Azkar
import com.mujassir.daura.core.data.prayer.TasbeehLog
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.Settings
import com.mujassir.daura.core.data.settings.SupportLanguage
import com.mujassir.daura.core.data.settings.SupportLanguages
import com.mujassir.daura.core.design.DauraTheme
import com.mujassir.daura.core.design.LocalSupportLanguage
import com.mujassir.daura.core.design.Routes
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h891dp-420dpi")
class LearnDuaScreensTest {
    @get:Rule val compose = createComposeRule()
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val http = OkHttpClient.Builder().addInterceptor { throw IOException("No internet") }.build()
    private val db = Room.inMemoryDatabaseBuilder(context, DauraDatabase::class.java).build()
    private val settings = AppSettings(PreferenceDataStoreFactory.create { File(context.cacheDir, "settings-${System.nanoTime()}.preferences_pb") }, scope)
    private val files = ContentFiles(context)
    private val downloader = Downloader(http)
    private val quran = QuranContent(files, scope)
    private val messages = AppMessages()
    private val offline = OfflineRecitations(context, http, downloader, quran, TranslationTexts(context, http, quran), settings, messages, scope)
    private val places = ReadingPlaces(settings, People(db.docs(), DocWriter(db.docs(), scope), settings, db.prayers(), scope), quran)
    private val recitation = RecitationPlayer(context, http, RecitationSource(context, http, quran, offline), offline, quran, places, settings, messages, ReciterPhotos(context, downloader))
    private val voice = object : ArabicVoice { override suspend fun speak(text: String) = Heard.Failed; override fun stop() {} }
    private val player = ArabicPlayer(context, ArabicClips(context, downloader, ArabicContent(files), scope), voice, recitation, settings)
    private val texts = PrayerBooks(files)
    private val duas = runBlocking { texts.learnDuas() }
    private val support = SupportLanguages(settings)
    private val model = LearnDuaModel(texts, player, settings, support)
    private val sample = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "core/content/src/test/hadith-sample.db") }.first { it.exists() }.readBytes()
    private var isOnline = false
    private val web = OkHttpClient.Builder().addInterceptor {
        if (!isOnline) throw IOException("No internet")
        Response.Builder().request(it.request()).protocol(Protocol.HTTP_1_1).code(200).message("").body(sample.toResponseBody()).build()
    }.build()
    private val library = HadithLibrary(context, Downloader(web), scope, "https://books.test/books.db", MessageDigest.getInstance("SHA-256").digest(sample).joinToString("") { "%02x".format(it) })
    private val hadith = LearnHadithModel(texts, player, settings, support, library)
    private val opened = mutableListOf<Any>()

    private fun show(dark: Boolean = false, fontScale: Float = 1f, screen: @Composable () -> Unit) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale), LocalSupportLanguage provides support.now) { DauraTheme(dark) { Surface { screen() } } }
    }
    private fun wait(until: () -> Boolean) = compose.waitUntil(20_000) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)); until() }
    private fun wait(text: String) = wait { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private fun save(name: String, ofSheet: Boolean = false) {
        val folder = System.getenv("DAURA_PAGES") ?: return
        compose.waitForIdle()
        File(folder, "dua-$name.png").outputStream().use { (if (ofSheet) compose.onNode(isDialog()) else compose.onAllNodes(isRoot()).onFirst()).captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    @Test fun `the morning azkar, ticked and opened`() {
        val people = People(db.docs(), DocWriter(db.docs(), scope), settings, db.prayers(), scope).apply { start(FamilyRole.None, emptySet(), null) }
        val ticks = TasbeehViewModel(people, TasbeehLog(db.prayers(), settings), PlaceStore(context, settings, scope), scope)
        show { AzkarScreen(Azkar.Morning, "", {}, opened::add, ticks, model) }
        wait("0 of 7 said")
        compose.onNodeWithContentDescription("In the morning").performClick()
        wait("1 of 7 said")
        compose.onNodeWithContentDescription("In the morning").assertIsOn()
        save("azkar")
        // The shortest is on top.
        compose.onAllNodesWithText("Listen and more").onFirst().performClick()
        assertEquals(Routes.LearnDua("hundred-tasbih"), opened.last())
    }

    @Test fun `adding and removing a dua of the morning, the shortest first`() {
        val ids = duas.shortestFirst(Azkar.Morning.duas).map { it.id }
        assertEquals(listOf("hundred-tasbih", "morning", "as-many-as-creation", "protection", "health", "best-forgiveness", "day-begins"), ids)
        val people = People(db.docs(), DocWriter(db.docs(), scope), settings, db.prayers(), scope).apply { start(FamilyRole.None, emptySet(), null) }
        val ticks = TasbeehViewModel(people, TasbeehLog(db.prayers(), settings), PlaceStore(context, settings, scope), scope)
        show { AzkarScreen(Azkar.Morning, "", {}, opened::add, ticks, model) }
        wait("0 of 7 said")
        compose.onNodeWithContentDescription("Add or remove duas").performClick()
        wait("In this list")
        compose.onNodeWithContentDescription("Remove In the morning").performClick()
        wait("0 of 6 said")
        save("azkar-sheet", ofSheet = true)
        compose.onNodeWithContentDescription("Search").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("On waking up")
        wait { compose.onAllNodesWithContentDescription("Add On waking up").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithContentDescription("Add On waking up").performClick()
        wait("0 of 7 said")
        compose.onNodeWithContentDescription("Remove On waking up").assertExists()
    }

    @Test fun `the evening azkar in the dark look with large text`() {
        val people = People(db.docs(), DocWriter(db.docs(), scope), settings, db.prayers(), scope).apply { start(FamilyRole.None, emptySet(), null) }
        val ticks = TasbeehViewModel(people, TasbeehLog(db.prayers(), settings), PlaceStore(context, settings, scope), scope)
        show(dark = true, fontScale = 1.6f) { AzkarScreen(Azkar.Evening, "2026-12-29", {}, opened::add, ticks, model) }
        wait("0 of 5 said")
        save("azkar-evening")
    }

    @Test fun `the sets, and searching`() {
        show { LearnDuasScreen({}, { opened += it }, model) }
        wait("Duas for every day")
        save("sets")
        compose.onNodeWithText("Start here").performClick()
        assertEquals(Routes.LearnDua("morning"), opened.last())
        compose.onNodeWithContentDescription("Close Qur’an card").performClick()
        wait { compose.onAllNodesWithContentDescription("Close Qur’an card").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithContentDescription("Search").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Muslim 1342")
        wait("Riding or setting off")
        compose.onNodeWithText("Riding or setting off", substring = true).performClick()
        assertEquals(Routes.LearnDua("riding"), opened.last())
        save("search")
        compose.onNodeWithContentDescription("Close search").performClick()
        wait("Duas for every day")
        // Closed for Duas only, and the pronunciation is off until it is chosen.
        assertTrue(!model.showsCover.value && hadith.showsCover.value && !model.options.value.pronunciation)
    }

    @Test fun `the older list shows the pronunciation until its menu turns it off`() {
        val dua = runBlocking { texts.duas() }.first()
        val list = BooksViewModel(Books(context, texts), settings)
        show { DuasScreen({}, dua.title, list) }
        wait(dua.translit)
        compose.onNodeWithContentDescription("More").performClick()
        save("list-menu")
        compose.onNodeWithText("Pronunciation").performClick()
        wait { !list.pronunciation.value && compose.onAllNodesWithText(dua.translit, substring = true).fetchSemanticsNodes().isEmpty() }
        assertTrue(!model.options.value.pronunciation)
        compose.onNodeWithText("Pronunciation").performClick()
        wait(dua.translit)
        // One choice for both lists of duas.
        wait { model.options.value.pronunciation && !hadith.options.value.pronunciation }
    }

    @Test fun `a set in Urdu`() {
        support.choose(SupportLanguage.Urdu)
        show { LearnDuaSetScreen("quran", {}, { opened += it }, model) }
        wait("54 duas")
        save("set-ur")
    }

    @Test fun `going on to the next dua marks this one as read`() {
        val dua = duas.dua("after-salam")!!
        val next = duas.duas[duas.duas.indexOf(dua) + 1]
        show { LearnDuaScreen(dua.id, false, {}, model) }
        wait("Reference")
        save("page")
        compose.onNodeWithContentDescription("Play ${dua.title.en}").assertExists()
        compose.onAllNodesWithText("Next Dua").onFirst().performClick()
        wait { model.read.value.topics == setOf(dua.id) && model.last.value == next.id }
        assertNullOffer()
        model.choose(SalahLanguage.Urdu)
        assertEquals(SupportLanguage.Urdu, support.offer.value)
    }
    private fun assertNullOffer() = assertTrue(support.offer.value == null)

    @Test fun `hadith, with places read and options of their own`() {
        val book = runBlocking { texts.learn(LearnBook.Hadith) }
        show { LearnDuasScreen({}, { opened += it }, hadith) }
        wait("sets · ${book.duas.size} hadith")
        save("hadith-sets")
        compose.onAllNodesWithText("Start here").assertCountEquals(0)
        compose.onNodeWithContentDescription("Search").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("Muslim 482")
        wait("Closest to Allah in sajdah")
        compose.onNodeWithText("Muslim 482 · Sahih").assertExists()
        hadith.mark(listOf("intentions"), true)
        wait { hadith.read.value.topics == setOf("intentions") }
        assertTrue(model.read.value.topics.isEmpty())
    }

    @Test fun `the six books, their download and their search`() {
        show { LearnDuasScreen({}, { opened += it }, hadith) }
        wait { library.state.value.error != null }
        compose.onNodeWithText("Books").performClick()
        compose.onAllNodesWithContentDescription("Close Qur’an card").assertCountEquals(0)
        wait("The download did not finish")
        save("books-offline")
        isOnline = true
        compose.onNodeWithText("Try Again").performClick()
        wait { library.state.value.canSearch }
        wait { compose.onAllNodesWithContentDescription("Riyad as-Salihin, 1,896 hadith, not downloaded yet").fetchSemanticsNodes().isNotEmpty() }
        for (heading in listOf("Sihah Sitta", "More books")) compose.onAllNodesWithText(heading).assertCountEquals(0)
        save("books")
        compose.onNodeWithContentDescription("Bukhari, 58 hadith").performClick()
        assertEquals(Routes.HadithBook(1), opened.last())
        compose.onNodeWithContentDescription("Search").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("intentions")
        wait("Bukhari 1")
        save("books-search")
        compose.onNodeWithText("Bukhari 1").performClick()
        assertEquals(Routes.HadithChapter(1, 1), opened.last())
        compose.onNodeWithContentDescription("Close search").performClick()
        compose.onNodeWithText("Day to Day").performClick()
        wait("sets ·")
    }

    private fun shelves(name: String, dark: Boolean = false, fontScale: Float = 1f) {
        val six = listOf("bukhari", "muslim", "nasai", "abudawud", "tirmidhi", "ibnmajah").mapIndexed { index, slug -> HadithBook(index + 1, slug, slug, "", "", 7277) }
        show(dark, fontScale) {
            BoxWithConstraints {
                val columns = bookColumns(maxWidth, LocalDensity.current.fontScale)
                LazyColumn { shelves(six + HadithBook.more, columns, HadithLibrary.State(getting = setOf(8))) { opened += it.id } }
            }
        }
        val first = "Riyad as-Salihin, 1,896 hadith, not downloaded yet"
        wait { compose.onAllNodesWithContentDescription(first).fetchSemanticsNodes().isNotEmpty() }
        save("shelves-$name")
        compose.onNodeWithContentDescription(first).performClick()
        assertEquals(7, opened.last())
    }

    @Test fun `every book has a cover of its own`() {
        val slugs = listOf("bukhari", "muslim", "nasai", "abudawud", "tirmidhi", "ibnmajah") + HadithBook.more.map { it.slug }
        assertEquals(14, slugs.mapNotNull(::bookCover).toSet().size)
    }

    @Test fun `books after the six are on the same shelf`() = shelves("phone")
    @Test @Config(qualifiers = "w1000dp-h800dp-240dpi") fun `the shelves on a tablet, dark`() = shelves("tablet-dark", dark = true)
    @Test @Config(qualifiers = "w411dp-h1600dp-420dpi") fun `the shelves with the largest text`() = shelves("large", fontScale = 2f)

    @Test fun `a book that is a file of its own, and cannot be downloaded`() {
        isOnline = true
        library.prepare()
        wait { library.state.value.canSearch }
        isOnline = false
        show { HadithBookScreen(14, {}, { opened += it }, books) }
        wait("The download did not finish")
        compose.onNodeWithText("268 duas").assertExists()
        save("book-offline")
        // What comes now is another file than the one expected.
        isOnline = true
        compose.onNodeWithText("Try Again").performClick()
        wait("This book could not be downloaded")
    }

    @Test fun `six across where there is room, and fewer with large text`() {
        assertEquals(listOf(3, 2, 6, 3), listOf(bookColumns(379.dp, 1f), bookColumns(379.dp, 2f), bookColumns(768.dp, 1f), bookColumns(768.dp, 2f)))
    }

    private val books by lazy { HadithBooksModel(library, settings, support) }

    @Test fun `the chapters of a book`() {
        isOnline = true
        show { HadithBookScreen(1, {}, { opened += it }, books) }
        wait("Revelation")
        save("book")
        compose.onNodeWithText("Revelation", substring = true).performClick()
        assertEquals(Routes.HadithChapter(1), opened.last())
    }

    @Test fun `a chapter, from the hadith that was asked for`() {
        isOnline = true
        show { HadithChapterScreen(1, 3, {}, books) }
        wait("Bukhari 3")
        assertEquals(3, books.last.value)
        save("chapter")
        books.choose(SalahLanguage.Urdu)
        wait { books.language.value == SalahLanguage.Urdu }
        save("chapter-ur")
    }

    @Test fun `a chapter with weak hadith, dark, with large text`() {
        isOnline = true
        support.choose(SupportLanguage.Urdu)
        show(dark = true, fontScale = 1.4f) { HadithChapterScreen(9, 0, {}, books) }
        wait("Tirmidhi")
        save("chapter-dark-large")
    }

    @Test fun `a hadith graded one by one`() {
        val one = runBlocking { texts.learn(LearnBook.Hadith) }.dua("tie-your-camel")!!
        show { LearnDuaScreen(one.id, false, {}, hadith) }
        wait("Reference")
        save("hadith-page")
        compose.onAllNodesWithText("Sunnah.com: hasan", substring = true).onFirst().assertExists()
        compose.onAllNodesWithText("Next Hadith").onFirst().assertExists()
    }

    @Test fun `hadith takes the app's language until one is chosen`() {
        support.choose(SupportLanguage.Urdu)
        show(dark = true, fontScale = 1.4f) { LearnDuaSetScreen("faith", {}, { opened += it }, hadith) }
        wait(runBlocking { texts.learn(LearnBook.Hadith) }.dua("intentions")!!.title.ur)
        save("hadith-set-ur-dark-large")
    }

    @Test fun `a dua of the Qur'an in Urdu, dark, with large text`() {
        support.choose(SupportLanguage.Urdu)
        show(dark = true, fontScale = 1.4f) { LearnDuaScreen("trusting-allah", true, {}, model) }
        wait(duas.dua("trusting-allah")!!.title.ur)
        save("page-ur-dark-large")
    }
}
