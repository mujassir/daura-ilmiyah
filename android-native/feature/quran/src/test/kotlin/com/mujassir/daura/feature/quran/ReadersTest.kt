package com.mujassir.daura.feature.quran

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.swipeUp
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import android.os.Looper
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import com.mujassir.daura.recitemodel.ReciteModel
import com.mujassir.daura.core.content.quran.Script
import androidx.compose.ui.test.hasContentDescription
import com.mujassir.daura.core.audio.ListenSettings as LS
import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import androidx.navigation.compose.rememberNavController
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mujassir.daura.core.audio.Recitation
import com.mujassir.daura.core.audio.RecitationPlayer
import com.mujassir.daura.core.audio.RecitationSource
import com.mujassir.daura.core.audio.ReciterPhotos
import com.mujassir.daura.core.audio.offline.OfflineRecitations
import com.mujassir.daura.core.content.ContentFiles
import com.mujassir.daura.core.content.quran.MadinahFonts
import com.mujassir.daura.core.content.quran.MushafKind
import com.mujassir.daura.core.content.quran.MushafLayout
import com.mujassir.daura.core.content.quran.QuranContent
import com.mujassir.daura.core.content.quran.QuranSearch
import com.mujassir.daura.core.content.quran.ReadingPlaces
import com.mujassir.daura.core.content.quran.TranslationTexts
import com.mujassir.daura.core.data.AppMessages
import com.mujassir.daura.core.data.db.DauraDatabase
import com.mujassir.daura.core.data.db.DocWriter
import com.mujassir.daura.core.data.net.Downloader
import com.mujassir.daura.core.data.people.People
import com.mujassir.daura.core.data.people.Who
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.Settings
import com.mujassir.daura.core.data.settings.SupportLanguage
import com.mujassir.daura.core.design.ArabicFont
import com.mujassir.daura.core.design.DauraTheme
import com.mujassir.daura.core.design.LocalArabicFont
import com.mujassir.daura.core.design.LocalSidebar
import com.mujassir.daura.core.design.LocalSupportLanguage
import com.mujassir.daura.core.design.Sidebar
import java.io.File
import java.io.IOException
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
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The readers with the bundled texts and no internet but one translation. With DAURA_PAGES set, the screens are saved there to look at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h891dp-420dpi")
class ReadersTest {
    @get:Rule val compose = createComposeRule()

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var online = true
    private val files = ContentFiles(context)
    private val quran = QuranContent(files, scope)
    private val http = OkHttpClient.Builder().addInterceptor { chain ->
        val url = chain.request().url
        if (online && url.host == "quranenc.com") {
            val (key, surah) = url.pathSegments.takeLast(2)
            val rows = (1..runBlocking { quran.text() }.chapter(surah.toInt())!!.ayat).joinToString(",") { """{"aya":"$it","translation":" அல்லாஹ்[1] $key $it. ","footnotes":"[1] A note."}""" }
            return@addInterceptor Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body("""{"result":[$rows]}""".toResponseBody()).build()
        }
        if (!online || "translations" !in url.encodedPath) throw IOException("No internet")
        val surah = url.queryParameter("chapter_number")!!.toInt()
        val rows = (1..runBlocking { quran.text() }.chapter(surah)!!.ayat).joinToString(",") { """{"text":"This is the translation of ayah $it, as long as a line or two on a phone usually is.<sup foot_note=1>1</sup>"}""" }
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK").body("""{"translations":[$rows]}""".toResponseBody()).build()
    }.build()
    private val db = Room.inMemoryDatabaseBuilder(context, DauraDatabase::class.java).build()
    private val settings = AppSettings(PreferenceDataStoreFactory.create { File(context.cacheDir, "settings-${System.nanoTime()}.preferences_pb") }, scope)
    private val people = People(db.docs(), DocWriter(db.docs(), scope), settings, db.prayers(), scope)
    private val places = ReadingPlaces(settings, people, quran)
    private val texts = TranslationTexts(context, http, quran)
    private val downloader = Downloader(http)
    private val fonts = MadinahFonts(context, downloader, scope)
    private val messages = AppMessages()
    private val offline = OfflineRecitations(context, http, downloader, quran, texts, settings, messages, scope)
    private val photos = ReciterPhotos(context, downloader)
    private val player = RecitationPlayer(context, http, RecitationSource(context, http, quran, offline), offline, quran, places, settings, messages, photos)
    private val listen = ListenViewModel(player, photos, settings, quran, texts, places, people)

    init { settings[LS.showTranslation] = true; settings[LS.continuous] = false }

    /** The reciter is at a word. */
    private fun recite(verse: Int, position: Int) {
        @Suppress("UNCHECKED_CAST")
        val state = RecitationPlayer::class.java.getDeclaredField("_state").apply { isAccessible = true }.get(player) as MutableStateFlow<Recitation>
        state.value = Recitation(Recitation.Status.Playing, verse, position)
        compose.waitForIdle()
    }

    /** A reader who says a word of the Qur'an with every piece of sound, from where they are expected to begin. */
    private inner class Reader : Hearing {
        override val model = MutableStateFlow(ReciteModel.State(ready = true))
        override val size = "41 MB"
        override fun download() { model.value = ReciteModel.State(ready = true) }
        override var isAllowed = true
        override val trouble = MutableSharedFlow<Any>()
        var isOpen = false
        /** What is said in place of the next word. */
        var next = 0
        private var words = 0
        private var asked = 0
        override suspend fun ayat(surah: Int) = quran.text().let { text -> text.chapter(surah)!!.let { (0 until it.ayat).map { ayah -> text.uthmani(it.firstVerse + ayah).size } } }
        override suspend fun begin(surah: Int, from: Int): Int { words = ayat(surah).sum(); next = from; return ++asked }
        override suspend fun feed(sound: ShortArray, id: Int) = Hearing.Place(next.coerceAtMost(words - 1), true, next >= words).also { next++ }
        override suspend fun open() { isOpen = true }
        /** Asked every 50 ms, there is a word in every 0.3 s. */
        override fun take() = if (isOpen && ++waited % 6 == 0) ShortArray(4_800) else null
        private var waited = 0
        override fun close() { isOpen = false }
    }
    private val reader = Reader()
    private val ear by lazy { ReadingEar(reader, settings) }

    private val tajweed by lazy { TajweedViewModel(settings, quran, files).also { runBlocking { it.letters() } } }

    private fun show(dark: Boolean = false, font: ArabicFont = ArabicFont.IndoPak, language: SupportLanguage = SupportLanguage.English, content: @Composable () -> Unit) = compose.setContent {
        dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
        DauraTheme(dark) { CompositionLocalProvider(LocalArabicFont provides font, LocalSupportLanguage provides language) { Surface { content() } } }
    }
    private fun wait(text: String) = compose.waitUntil(20_000) { compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    /** The titles of a parah and a surah are read out as one. */
    private fun waitSaid(text: String) = compose.waitUntil(20_000) { compose.onAllNodesWithContentDescription(text).fetchSemanticsNodes().isNotEmpty() }
    private fun save(name: String) {
        val folder = System.getenv("DAURA_PAGES") ?: return
        compose.waitForIdle()
        File(folder, "screen-$name.png").outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 90, it) }
    }
    private fun flowing(surah: Int, ayah: Int) = FlowingViewModel(SavedStateHandle(mapOf("surah" to surah, "ayah" to ayah)), quran, texts, fonts, places)
    private fun mushaf(kind: String, page: Int = 0, verse: Int = -1) = MushafViewModel(SavedStateHandle(mapOf("kind" to kind, "page" to page, "verse" to verse)), quran, files, fonts, places)
    private fun <T : Any> own(setting: com.mujassir.daura.core.data.settings.Setting<T>) = settings[setting.of(Who.MYSELF)]

    @Test fun `the list finds surahs offline`() {
        val model = QuranViewModel(SavedStateHandle(), quran, places, settings)
        show { QuranScreen(rememberNavController(), model) }
        wait("Al-Fatihah")
        save("list")
        compose.onNodeWithText("Read").assertDoesNotExist()
        compose.onNodeWithText("Surahs").assertDoesNotExist()
        // The field opens from its button.
        compose.onNodeWithText("Surah name or number").assertDoesNotExist()
        compose.onNodeWithContentDescription("Search").performClick()
        val field = compose.onNodeWithText("Surah name or number")
        field.performTextInput("cow")
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Al-Fatihah").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("Al-Baqarah").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextReplacement("yaseen")
        wait("Ya-Sin")
        save("list-search")
        compose.onNodeWithContentDescription("Close search").performClick()
        wait("Al-Fatihah")
        compose.onNodeWithText("15-Line Mushaf").assertIsDisplayed()
        compose.onNodeWithContentDescription("Search").assertExists()
    }

    @Test fun `the parahs, and a search that starts with the surahs`() {
        val model = QuranViewModel(SavedStateHandle(), quran, places, settings)
        show { QuranScreen(rememberNavController(), model) }
        wait("Al-Fatihah")
        compose.onNodeWithText("Parah (Juz)").performClick()
        wait("Al-Baqarah · Ayah 142")
        compose.onNodeWithText("Ali 'Imran · Ayah 92").assertExists()
        compose.onNodeWithText("Makkah · 7 ayat").assertDoesNotExist()
        save("list-parah")
        compose.onNodeWithContentDescription("Search").performClick()
        wait("Makkah · 7 ayat")
        // The parahs are searched too, once they are chosen.
        compose.onNodeWithText("Parah (Juz)").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("bakara")
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Parah 1").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("Parah 2").assertIsDisplayed()
        compose.onNodeWithText("Parah 3").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).performTextReplacement("xyz")
        wait("No Results")
        compose.onNodeWithText("Surah").assertIsDisplayed()
    }

    @Test fun `the parahs start as in the Madinah Mushaf with its font, unless the language is Urdu`() {
        val language = mutableStateOf(SupportLanguage.English)
        compose.setContent { DauraTheme(false) { CompositionLocalProvider(LocalArabicFont provides ArabicFont.Madinah, LocalSupportLanguage provides language.value) { Surface { key(language.value) { QuranScreen(rememberNavController(), QuranViewModel(SavedStateHandle(), quran, places, settings)) } } } } }
        wait("Makkah · 7 ayat")
        compose.onNodeWithText("Parah (Juz)").performClick()
        wait("Ali 'Imran · Ayah 93")
        assertTrue(left("Surah") < left("Parah (Juz)"))
        language.value = SupportLanguage.Urdu
        wait("Ali 'Imran · Ayah 92")
        assertTrue(left("Parah (Juz)") < left("Surah"))
    }

    private fun left(tab: String) = compose.onNodeWithText(tab).getUnclippedBoundsInRoot().left

    @Test fun `the first tab shows, and then the one last chosen, whatever a search shows`() {
        show(font = ArabicFont.IndoPak) { QuranScreen(rememberNavController(), QuranViewModel(SavedStateHandle(), quran, places, settings)) }
        wait("Al-Baqarah · Ayah 142")
        assertTrue(left("Parah (Juz)") < left("Surah"))
        save("list-indopak")
        compose.onNodeWithContentDescription("Search").performClick()
        wait("Makkah · 7 ayat")
        compose.onNodeWithContentDescription("Close search").performClick()
        wait("Al-Baqarah · Ayah 142")
        assertEquals("", settings[LS.quranList])
        compose.onNodeWithText("Surah").performClick()
        wait("Makkah · 7 ayat")
        assertEquals("Surah", settings[LS.quranList])
        assertEquals("the next time", QuranList.Surah, QuranViewModel(SavedStateHandle(), quran, places, settings).list.value)
    }

    @Test fun `the line recited is the second one, in the running text`() {
        assertTrue("until somebody chooses", LS.continuous.default)
        settings[LS.continuous] = true
        show { FlowingReader(rememberNavController(), parah(3, 2, 253), listen, tajweed, ear) }
        val text = runBlocking { quran.text() }
        val verse = text.verse(2, 253)!!
        waitSaid("Parah 3, تلك الرسل, Al-Baqarah 253 – Ali 'Imran 91, 125 ayat")
        fun title() = compose.onAllNodesWithContentDescription("Parah 3, تلك الرسل, Al-Baqarah 253 – Ali 'Imran 91, 125 ayat")
        recite(verse, 1)
        title().assertCountEquals(1)
        save("recited-title")
        val tops = listOf(20, 30, 40).map { position ->
            recite(verse, position)
            val said = text.words(verse).slice(position - 1..position).joinToString(" ")
            title().assertCountEquals(0)
            val lines = compose.onAllNodes(hasContentDescription(said, substring = true))
            if (lines.fetchSemanticsNodes().isEmpty()) null else lines[0].getUnclippedBoundsInRoot().top.value
        }.filterNotNull()
        assertTrue("$tops", tops.size >= 2 && tops.all { kotlin.math.abs(it - tops[0]) < 2 })
        save("recited-continuous")
    }

    @Test fun `the page moves within a long ayah, and shows the line before the one recited`() {
        val text = runBlocking { quran.text() }
        val verse = text.verse(2, 282)!!
        settings[LS.showTranslation] = false
        show { FlowingReader(rememberNavController(), flowing(2, 281), listen, tajweed, ear) }
        wait("Ayah 281")
        fun top() = compose.onNodeWithContentDescription(text.plain(verse)).getUnclippedBoundsInRoot().top.value
        recite(verse, 1)
        val first = top()
        save("recited-new-line")
        recite(verse, 40)
        val later = top()
        save("recited-new-line-later")
        recite(verse, 80)
        assertTrue("$first $later ${top()}", first > 100 && later < first - 100 && top() < later - 100)
        // The second row: the ayah before it is above its first line.
        recite(verse + 1, 1)
        assertEquals(first, compose.onNodeWithContentDescription(text.plain(verse + 1)).getUnclippedBoundsInRoot().top.value, 2f)
    }

    @Test fun `opening a surah is the reading place at once`() {
        show { FlowingReader(rememberNavController(), flowing(67, 1), listen, tajweed, ear) }
        wait("translation of ayah 1,")
        save("flowing")
        assertEquals("67:1", own(Settings.lastPlace))
        assertEquals("flowing", own(Settings.lastReader))
        assertEquals("The Sovereignty · Ayah 1", runBlocking { places.now() }!!.detail)
    }

    private fun parah(number: Int, surah: Int, ayah: Int) = FlowingViewModel(SavedStateHandle(mapOf("surah" to surah, "ayah" to ayah, "parah" to number)), quran, texts, fonts, places)

    @Test fun `a parah is a page of its own, with its card`() {
        show(font = ArabicFont.IndoPak) { FlowingReader(rememberNavController(), parah(4, 3, 92), listen, tajweed, ear) }
        waitSaid("Parah 4, لن تنالوا, Ali 'Imran 92 – An-Nisa 23, 132 ayat")
        wait("translation of ayah 92,")
        compose.onNodeWithText("Parah 4 · Ali 'Imran").assertIsDisplayed()
        // Not the surah's card, which would have its Bismillah in the middle of the surah.
        compose.onNodeWithContentDescription("Surah 3, Ali 'Imran, Family of Imran, Madani, 200 ayat").assertDoesNotExist()
        save("parah")
        assertEquals("3:92", own(Settings.lastPlace))
    }

    @Test fun `a parah that starts with a surah has both cards`() {
        show(font = ArabicFont.IndoPak) { FlowingReader(rememberNavController(), parah(30, 78, 1), listen, tajweed, ear) }
        waitSaid("Parah 30, عم, An-Naba 1 – An-Nas 6, 564 ayat")
        compose.onNodeWithContentDescription("Surah 78, An-Naba, The Tidings, Makki, 40 ayat").assertIsDisplayed()
    }

    @Test fun `the rows of a parah begin with its first ayah`() {
        val chapter = runBlocking { quran.text() }.chapter(3)!!
        val rows = FlowingRows(chapter, first = 92)
        assertEquals(109, rows.size)
        assertEquals(listOf(0, 92, 93, 200), listOf(0, 1, 2, 109).map(rows::ayahAt))
        assertEquals(listOf(0, 0, 2), listOf(91, 92, 93).map { rows.rowOf(it) })
        assertEquals(null, rows.rowOf(chapter.firstVerse + 90, 1))
        assertTrue(rows.has(1, chapter.firstVerse + 91))
    }

    /** The pages of a parah from here on, as far as an ayah. */
    private fun page(from: Pair<Int, Int>, to: Pair<Int, Int>, indoPak: Boolean = true, setting: FlowingSetting? = null) = runBlocking {
        val text = quran.text()
        FlowingPage(buildList { do add(partOf(lastOrNull()?.let { it.lastVerse + 1 } ?: text.verse(from.first, from.second)!!, text, indoPak, setting, null, context)) while (last().lastVerse < text.verse(to.first, to.second)!!) })
    }

    @Test fun `a parah runs on through the surahs, and into the next parah`() {
        val text = runBlocking { quran.text() }
        fun FlowingPage.said() = parts.map { "${it.chapter.id}:${it.first}-${it.last} ${it.parah}" }
        // The rest of a surah, the next surah up to the parah within it, and then that parah.
        assertEquals(listOf("3:92-200 4", "4:1-23 0", "4:24-147 5", "4:148-176 6", "5:1-82 0"), page(3 to 92, 5 to 1).said())
        // A parah that starts with a surah.
        assertEquals(listOf("77:1-50 0", "78:1-40 30", "79:1-46 0"), page(77 to 1, 79 to 1).said())
        // To the end of the Qur'an, every ayah once.
        val whole = page(1 to 1, 114 to 6)
        assertEquals((0 until text.verseCount).toList(), whole.parts.flatMap { it.firstVerse..it.lastVerse })
        assertEquals((1..30).toList(), whole.parts.map { it.parah }.filter { it > 0 })
        assertEquals((1..114).toList(), whole.parts.filter { it.first == 1 }.map { it.chapter.id })
        for (verse in 0 until text.verseCount) assertEquals(verse, whole.verseAt(whole.rowOf(verse)!!))
    }

    @Test fun `the lines of the running text go with their part`() {
        val setting = FlowingSetting(ArabicFont.IndoPak, 70f, 1000f, coloured = false, hasMadinah = false)
        val page = page(3 to 92, 5 to 1, setting = setting)
        for (part in page.parts) for (line in part.lines!!) for (word in line.words) {
            assertTrue(word.verse in part.firstVerse..part.lastVerse)
            val row = page.rowOf(word.verse, word.place)!!
            assertTrue(page.at(row).first === part)
            assertTrue(page.has(row, word.verse))
        }
        for (part in page.parts) for (verse in part.firstVerse..part.lastVerse) assertTrue(part.lines!!.any { line -> line.words.any { it.verse == verse } })
    }

    /** Down the page until a title is there. */
    private fun goTo(title: String) {
        repeat(40) {
            if (compose.onAllNodesWithContentDescription(title).fetchSemanticsNodes().isNotEmpty()) return
            compose.onRoot().performTouchInput { swipe(center + Offset(0f, height * 0.25f), center - Offset(0f, height * 0.25f), 400) }
            compose.waitForIdle()
        }
        waitSaid(title)
    }

    @Test fun `the next surah follows on a parah's page, with no buttons`() {
        show(font = ArabicFont.IndoPak) { FlowingReader(rememberNavController(), parah(25, 41, 47), listen, tajweed, ear) }
        wait("translation of ayah 47,")
        goTo("Surah 42, Ash-Shuraa, The Consultation, Makki, 53 ayat")
        compose.onNodeWithContentDescription("Next surah").assertDoesNotExist()
        compose.onNodeWithContentDescription("Previous surah").assertDoesNotExist()
        save("parah-next-surah")
        repeat(3) { compose.onRoot().performTouchInput { swipe(center + Offset(0f, height * 0.25f), center - Offset(0f, height * 0.25f), 400) }; compose.waitForIdle() }
        // The place is in the surah that was reached.
        compose.waitUntil(10_000) { own(Settings.lastPlace).startsWith("42:") }
    }

    @Test fun `a parah's page opens again where it was, and the next parah follows within the surah`() {
        val saved = SavedStateHandle(mapOf("surah" to 3, "ayah" to 92, "parah" to 4, "shown.surah" to 4, "shown.ayah" to 20))
        show(font = ArabicFont.IndoPak) { FlowingReader(rememberNavController(), FlowingViewModel(saved, quran, texts, fonts, places), listen, tajweed, ear) }
        wait("An-Nisa · Ayah 20")
        goTo("Parah 5, والمحصنات, An-Nisa 24–147, 124 ayat")
        // Its own title alone, as the surah began before it.
        compose.onNodeWithContentDescription("Surah 4, An-Nisa, The Women, Madani, 176 ayat").assertDoesNotExist()
        save("parah-next-parah")
    }

    @Test fun `it opens at an ayah, in the Madinah words`() {
        show(dark = true, font = ArabicFont.Madinah) { FlowingReader(rememberNavController(), flowing(18, 60), listen, tajweed, ear) }
        wait("Ayah 60")
        wait("translation of ayah 60,")
        save("flowing-madinah")
        assertEquals("18:60", own(Settings.lastPlace))
    }

    @Test fun `one menu, with the view options and practice`() {
        show { FlowingReader(rememberNavController(), flowing(2, 1), listen, tajweed, ear) }
        wait("Al-Baqarah")
        compose.onNodeWithContentDescription("More").performClick()
        wait("Practice Hifz")
        compose.onAllNodesWithText("Reading Mode").assertCountEquals(0)
        save("menu")
        compose.onNodeWithText("View Options").performClick()
        compose.onNodeWithContentDescription("Arabic size").assertIsDisplayed()
        save("size")
    }

    @Test fun `the ayat start without numbers and translation, which the options bring`() {
        settings[LS.showTranslation] = LS.showTranslation.default
        show { FlowingReader(rememberNavController(), flowing(67, 1), listen, tajweed, ear) }
        waitSaid("Surah 67, Al-Mulk, The Sovereignty, Makki, 30 ayat")
        compose.onAllNodesWithContentDescription("Ayah 1").assertCountEquals(0)
        assertEquals(0, compose.onAllNodesWithText("translation of ayah 1,", substring = true).fetchSemanticsNodes().size)
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("View Options").performClick()
        compose.onNodeWithText("Roman Ayah Number").performClick()
        compose.onNodeWithText("Translation").performClick()
        wait("translation of ayah 1,")
        compose.onNodeWithContentDescription("Ayah 1").assertExists()
        save("options-new-line")
        // They are of no use in a running text.
        compose.onNodeWithText("Continuous").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Roman Ayah Number").fetchSemanticsNodes().isEmpty() }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("translation of ayah 1,", substring = true).fetchSemanticsNodes().isEmpty() }
        save("options-continuous")
        // The options stay open while the text is set anew.
        compose.onNodeWithText("View Options").assertIsDisplayed()
        settings[LS.arabicSize] = 34
        compose.waitForIdle()
        compose.onNodeWithText("View Options").assertIsDisplayed()
        assertEquals(true, settings[LS.continuous])
    }

    @Test fun `the running text keeps the ayah, and a touch finds one`() {
        settings[LS.continuous] = true
        settings[LS.lineHeight] = 1
        show { FlowingReader(rememberNavController(), flowing(2, 255), listen, tajweed, ear) }
        wait("Ayah 255")
        val word = runBlocking { quran.text() }.let { it.word(it.firstWord(it.verse(2, 255)!!) + 3) }
        compose.onAllNodes(hasContentDescription(word, substring = true))[0].performTouchInput { click(center) }
        wait("From Al-Baqarah 2:255")
        save("continuous")
        assertEquals("2:255", own(Settings.lastPlace))
        settings[LS.arabicSize] = 40
        settings[LS.lineHeight] = 4
        Thread.sleep(500)
        compose.waitForIdle()
        wait("Ayah 255")
        save("continuous-large")
        settings[LS.continuous] = false
        wait("translation of ayah 255,")
    }

    @Test fun `the running text in the Madinah words, coloured`() {
        settings[LS.continuous] = true
        tajweed.turn(true)
        show(dark = true, font = ArabicFont.Madinah) { FlowingReader(rememberNavController(), flowing(36, 1), listen, tajweed, ear) }
        compose.waitUntil(20_000) { compose.onAllNodes(hasContentDescription("وَ", substring = true)).fetchSemanticsNodes().size > 3 }
        save("continuous-madinah")
    }

    @Test fun `a ruku's sign ends its last ayah in every font`() {
        val label = runBlocking { quran.text() }.let { it.rukuEndingAt(it.verse(108, 3)!!)!!.label }
        val font = androidx.compose.runtime.mutableStateOf(ArabicFont.IndoPak)
        show {
            // The font is chosen in Settings, so the reader opens anew.
            androidx.compose.runtime.key(font.value) {
                val model = androidx.compose.runtime.remember { flowing(108, 1) }
                CompositionLocalProvider(LocalArabicFont provides font.value) { FlowingReader(rememberNavController(), model, listen, tajweed, ear) }
            }
        }
        for (coloured in listOf(false, true)) for (continuous in listOf(true, false)) for (one in ArabicFont.entries) {
            tajweed.turn(coloured)
            settings[LS.continuous] = continuous
            font.value = one
            val sign = when (one) { ArabicFont.IndoPak -> "\u06DF"; ArabicFont.Madinah -> "٢"; ArabicFont.System -> "﴿٢﴾" }
            val isSet = androidx.compose.ui.test.hasStateDescription(label)
            compose.waitUntil("$one, continuous: $continuous, coloured: $coloured", 8_000) {
                compose.onAllNodes(isSet).fetchSemanticsNodes().isNotEmpty() && (!continuous || compose.onAllNodes(hasContentDescription(sign, substring = true)).fetchSemanticsNodes().isNotEmpty())
            }
            save("ruku-${if (continuous) "running" else "new-line"}-$one${if (coloured) "-coloured" else ""}")
        }
    }

    @Test fun `the small letter of a ruku takes the place of the font's own`() {
        val text = runBlocking { quran.text() }
        val verses = (0 until 6236).filter { text.rukuEndingAt(it) != null }
        val pen = paint(ArabicFont.IndoPak.typeface(context.assets), 100f)
        val signs = verses.map { com.mujassir.daura.core.content.quran.Ruku.withoutLetter(text.word(text.lastWord(it))) }
        assertTrue(signs.none { '\u06E0' in it })
        val above = signs.map { RukuSign.above(it, pen, true) }
        assertEquals(558 to 6, above.size to above.count { it == null })
        // Over a pause mark it is higher.
        val circle = above.first()!!.top
        assertTrue(above.filterNotNull().all { it.top >= circle - 1 })
        val shown = listOf(2 to 46, 2 to 141, 12 to 42, 96 to 19).map { (surah, ayah) -> text.verse(surah, ayah)!! }
        show { Column { for (verse in shown) AyahText(setAyah(verse, text, ArabicFont.IndoPak, 30.sp, ArabicFont.IndoPak.family(context.assets), null, null), 30.sp, text, androidx.compose.runtime.remember { mutableIntStateOf(0) }) } }
        save("ruku-marks")
    }

    @Test fun `the last line of every surah fits`() {
        val text = runBlocking { quran.text() }
        val madinah = runBlocking { quran.madinah() }
        for (font in ArabicFont.entries) for (surah in 1..114) {
            val setting = FlowingSetting(font, 70f, 1000f, coloured = false, hasMadinah = true)
            val line = setLines(text.chapter(surah)!!, text, madinah, font.typeface(context.assets), setting).last()
            assertTrue("$font $surah", line.words.map { it.width }.sum() + line.gap * (line.words.size - 1) <= 1001f)
        }
    }

    @Test fun `the lines hold every word, and fit`() {
        val text = runBlocking { quran.text() }
        val madinah = runBlocking { quran.madinah() }
        for (font in ArabicFont.entries) for (surah in listOf(1, 2, 37, 112)) {
            val chapter = text.chapter(surah)!!
            val setting = FlowingSetting(font, 70f, 1000f, coloured = false, hasMadinah = true)
            val lines = setLines(chapter, text, madinah, font.typeface(context.assets), setting)
            val rows = FlowingRows(chapter, setting, lines)
            val words = lines.flatMap { it.words }
            val all = (chapter.firstVerse until chapter.firstVerse + chapter.ayat).sumOf { verse -> when (setting.script) {
                Script.IndoPak -> text.words(verse).size
                Script.Madinah -> (text.firstWord(verse)..text.lastWord(verse)).count { madinah.hafs(it).isNotEmpty() }
                Script.Uthmani -> text.uthmani(verse).size + 1
            } }
            assertEquals(all, words.size)
            for ((at, line) in lines.dropLast(1).withIndex())
                assertEquals("$font $surah line $at", 1000f, line.words.map { it.width }.sum() + line.gap * (line.words.size - 1), 1f)
            for (ayah in 2..chapter.ayat) {
                val verse = chapter.firstVerse + ayah - 1
                assertEquals("$font $surah:$ayah", true, lines[rows.rowOf(ayah) - 1].words.any { it.verse == verse && it.place == 1 })
            }
            for ((at, line) in lines.withIndex()) for (word in line.words) assertEquals("$font ${word.verse} ${word.place}", at + 1, rows.rowOf(word.verse, word.place))
        }
    }

    @Test fun `reading mode moves through the running text`() {
        settings[LS.continuous] = true
        show { FlowingReader(rememberNavController(), flowing(111, 1), listen, tajweed, ear) }
        wait("Al-Masad")
        waitSaid("Reading Mode")
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("Reading Mode").performClick()
        // The lines are set beside the clock of the test.
        repeat(100) { if (compose.onAllNodesWithContentDescription("Faster").fetchSemanticsNodes().isEmpty()) { Thread.sleep(50); compose.mainClock.advanceTimeByFrame() } }
        run(3)
        save("reading-continuous")
        repeat(7) { compose.onNodeWithContentDescription("Faster").performClick(); run(1) }
        run(25)
        // It has moved on. Which surah is at the top when the Qur'an ends depends on the height of the titles.
        assertTrue(own(Settings.lastPlace), own(Settings.lastPlace).substringBefore(':').toInt() in 112..114)
    }

    /** Reading Mode from its button, with the clock moved by hand. */
    private fun read() {
        // The text is set anew once its letters are read; a tap in that moment is lost.
        repeat(15) { Thread.sleep(50); compose.waitForIdle() }
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("Reading Mode").performClick()
        run(3)
    }
    /** The phone's Back. */
    private fun back() = compose.runOnUiThread { dispatcher!!.onBackPressed() }
    private var dispatcher: OnBackPressedDispatcher? = null
    private val said get() = runBlocking { quran.text() }.let { text -> ear.reading.value.verse?.let(text::key) }

    @Test fun `reading mode follows the voice in place of a speed`() {
        show { FlowingReader(rememberNavController(), flowing(112, 1), listen, tajweed, ear) }
        wait("translation of ayah 1,")
        read()
        assertEquals("it is off until it is chosen", false, reader.isOpen)
        compose.onNodeWithContentDescription("Faster").assertExists()
        compose.onNodeWithContentDescription(HIGHLIGHT).performClick()
        run(2)
        assertEquals(true, reader.isOpen)
        assertEquals(true, settings[LS.readingMic])
        compose.onAllNodesWithContentDescription("Faster").assertCountEquals(0)
        save("mic-new-line")
        run(4)
        assertEquals("the next surah comes by itself", "113", said!!.substringBefore(':'))
        run(3)
        save("mic-next-surah")
        // The page went along.
        assertEquals("113", own(Settings.lastPlace).substringBefore(':'))
        // A tap closes the microphone, and the word stays marked.
        compose.onRoot().performTouchInput { click(center) }
        run(1)
        assertEquals(false, reader.isOpen)
        val stopped = ear.reading.value
        run(2)
        assertEquals(stopped, ear.reading.value)
        compose.onNodeWithText(HIGHLIGHT).assertExists()
        save("mic-stopped")
        // Without it the page has a speed again.
        compose.onNodeWithContentDescription(HIGHLIGHT).performClick()
        run(1)
        assertEquals(false, settings[LS.readingMic])
        assertEquals(null, ear.reading.value.verse)
        compose.onNodeWithContentDescription("Faster").assertExists()
    }

    @Test fun `the voice is followed in the running text, coloured, and stops at the end of the Qur'an`() {
        settings[LS.continuous] = true
        settings[LS.readingMic] = true
        tajweed.turn(true)
        show { FlowingReader(rememberNavController(), flowing(113, 1), listen, tajweed, ear) }
        wait("Al-Falaq")
        read()
        run(2)
        save("mic-continuous")
        // Another setting of the text, as when the tablet is turned, does not end it.
        settings[LS.arabicSize] = 24
        run(28)
        assertEquals("114:6", said)
        assertEquals(false, reader.isOpen)
        compose.onNodeWithContentDescription("Close Reading Mode").assertExists()
    }

    @Test fun `the voice is followed over the mushaf's pages, and from where a finger moves them to`() {
        settings[LS.readingMic] = true
        show { MushafReader(rememberNavController(), mushaf("15", 604), listen, ear) }
        wait("Page 604 of 610")
        read()
        run(2)
        save("mic-mushaf")
        run(25)
        save("mic-mushaf-later")
        val text = runBlocking { quran.text() }
        assertEquals("98", said!!.substringBefore(':'))
        // The page was moved to another place: they are listened to from there.
        repeat(3) { compose.onRoot().performTouchInput { swipeUp() }; run(1) }
        run(3)
        assertEquals("$said", true, text.verse(said!!)!! > text.verse(100, 1)!!)
        assertEquals(true, reader.isOpen)
    }

    @Test fun `on a tablet reading mode hides the side list, and keeps running text`() {
        settings[LS.continuous] = true
        val sidebar = Sidebar(true)
        val model = flowing(2, 5)
        show {
            CompositionLocalProvider(LocalSidebar provides sidebar) {
                Row { if (sidebar.isShown) Spacer(Modifier.width(90.dp)); FlowingReader(rememberNavController(), model, listen, tajweed, ear) }
            }
        }
        wait("Ayah ")
        read()
        run(3)
        save("reading-tablet")
        compose.onNodeWithContentDescription("Faster").assertExists()
        assertEquals(false, sidebar.isShown)
        compose.onRoot().performTouchInput { click(center) }
        run(1)
        compose.onNodeWithContentDescription("Close Reading Mode").assertExists()
        back()
        compose.mainClock.autoAdvance = true
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("More").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(true, sidebar.isShown)
        assertEquals("2", own(Settings.lastPlace).substringBefore(':'))
    }

    @Test fun `without the speech model or the microphone it says what to do`() {
        settings[LS.readingMic] = true
        reader.model.value = ReciteModel.State(ready = false)
        show { FlowingReader(rememberNavController(), flowing(112, 1), listen, tajweed, ear) }
        wait("Al-Ikhlas")
        read()
        compose.onNodeWithText("Download (41 MB)").assertExists()
        save("mic-download")
        assertEquals(false, reader.isOpen)
        compose.onNodeWithText("Download (41 MB)").performClick()
        run(3)
        assertEquals(true, reader.isOpen)
        ear.refused()
        run(1)
        compose.onNodeWithText("Open Settings").assertExists()
        compose.onNodeWithText("Turn Off").performClick()
        run(1)
        assertEquals(false, settings[LS.readingMic])
        compose.onNodeWithContentDescription("Faster").assertExists()
    }

    @Test fun `the menu turns the tajweed colours on and off`() {
        show { FlowingReader(rememberNavController(), flowing(2, 1), listen, tajweed, ear) }
        wait("Al-Baqarah")
        for (on in listOf(true, false)) {
            compose.onNodeWithContentDescription("More").performClick()
            compose.onNodeWithText("Tajweed Colours").performClick()
            compose.waitUntil(5_000) { settings[Settings.tajweed] == on }
        }
    }

    /** Lets the page move for a while: it asks for a new frame for ever, so the clock is moved by hand. */
    private fun run(seconds: Int) = repeat(seconds * 10) { compose.mainClock.advanceTimeBy(100); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)); Thread.sleep(5) }

    @Test fun `reading mode moves up by itself, into the next surah`() {
        show { FlowingReader(rememberNavController(), flowing(112, 1), listen, tajweed, ear) }
        wait("translation of ayah 1,")
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("Reading Mode").performClick()
        run(3)
        compose.onAllNodesWithText("Mishary Rashid Alafasy").assertCountEquals(0)
        repeat(7) { compose.onNodeWithContentDescription("Faster").performClick(); run(1) }
        compose.onNodeWithContentDescription("Faster").assertIsNotEnabled()
        assertEquals(10, settings[LS.readingSpeed])
        compose.onAllNodesWithContentDescription("Close Reading Mode").assertCountEquals(0)
        run(7)
        assertEquals("113", own(Settings.lastPlace).substringBefore(':'))
        // A tap stops it, and shows the way out.
        compose.onRoot().performTouchInput { click(center) }
        run(1)
        val stopped = own(Settings.lastPlace)
        run(5)
        assertEquals(stopped, own(Settings.lastPlace))
        back()
        compose.mainClock.autoAdvance = true
        // The surah in the middle of the screen, which may have begun below the top.
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("More").fetchSemanticsNodes().isNotEmpty() }
        val surah = own(Settings.lastPlace).substringBefore(':')
        assertTrue(surah, surah in listOf("113", "114"))
        wait(if (surah == "113") "Al-Falaq" else "An-Nas")
    }

    @Test fun `opened to listen, a reader leaves the reading place until a finger moves the page`() {
        places.saveFlowing(18, 60)
        val model = FlowingViewModel(SavedStateHandle(mapOf("surah" to 2, "ayah" to 255, "listening" to true)), quran, texts, fonts, places)
        show { FlowingReader(rememberNavController(), model, listen, tajweed, ear) }
        wait("translation of ayah 255,")
        compose.waitForIdle()
        assertEquals("18:60", own(Settings.lastPlace))
        compose.onRoot().performTouchInput { swipe(center + Offset(0f, height * 0.2f), center - Offset(0f, height * 0.2f), 600) }
        compose.waitUntil(10_000) { own(Settings.lastPlace).startsWith("2:") }
    }

    @Test fun `reading goes on at the ayah that was heard last, while the page is still there`() {
        val text = runBlocking { quran.text() }
        val layout = runBlocking { quran.layout(MushafKind.Fifteen) }
        fun start(at: MushafLayout? = null) = places.start(text, at)?.let(text::key)
        assertEquals("nobody has read yet", null, start())
        places.saveFlowing(2, 255)
        assertEquals("2:255", start())
        places.saveHeard("2:257")
        assertEquals("2:257", start())
        places.saveFlowing(2, 100)
        assertEquals("2:100", start())
        places.savePage(MushafKind.Fifteen, 22, "2:142")
        assertEquals("the first that begins on the page", "2:142", start(layout))
        places.saveHeard("2:144")
        assertEquals("2:144", start(layout))
        places.savePage(MushafKind.Fifteen, 25, "2:165")
        assertEquals("2:165", start(layout))
    }

    @Test fun `continue reading opens reading mode at the ayah's first word`() {
        places.saveFlowing(2, 255)
        places.saveHeard("2:257")
        settings[LS.readingMic] = true
        val model = FlowingViewModel(SavedStateHandle(mapOf("reading" to true)), quran, texts, fonts, places)
        compose.mainClock.autoAdvance = false
        show { FlowingReader(rememberNavController(), model, listen, tajweed, ear) }
        repeat(20) { Thread.sleep(50); compose.mainClock.advanceTimeByFrame() }
        compose.onNodeWithContentDescription("Reading Mode").assertDoesNotExist()
        assertEquals("2:257", said)
        assertEquals(1, ear.reading.value.position)
        assertEquals("darker until a word is heard", true to false, ear.isFirst.value to ear.isHeard.value)
        run(1)
        save("continue-reading")
        run(4)
        assertEquals(false to true, ear.isFirst.value to ear.isHeard.value)
        // Heard from there on, and kept.
        assertTrue(reader.isOpen)
        assertTrue(own(Settings.heardPlace).startsWith("2:25"))
        compose.onRoot().performTouchInput { click(center) }
        run(1)
        back()
        run(2)
        compose.onNodeWithContentDescription("Reading Mode").assertExists()
    }

    @Test fun `continue reading in a mushaf marks the ayah on its page`() {
        places.savePage(MushafKind.Fifteen, 22, "2:142")
        places.saveHeard("2:144")
        val model = MushafViewModel(SavedStateHandle(mapOf("kind" to "15", "reading" to true)), quran, files, fonts, places)
        compose.mainClock.autoAdvance = false
        show { MushafReader(rememberNavController(), model, listen, ear) }
        // The mushaf's files are read first.
        repeat(50) { if (said == null) { Thread.sleep(40); shadowOf(Looper.getMainLooper()).idle(); compose.mainClock.advanceTimeByFrame() } }
        run(1)
        assertEquals("2:144", said)
        save("continue-mushaf")
        // Without the microphone the page moves by itself, and the mark is only where it began.
        run(3)
        assertEquals("", own(Settings.heardPlace))
        assertEquals(22, own(Settings.mushafPage("15")))
    }

    @Test fun `a long press marks the ayah, and the app opens there again`() {
        places.saveFlowing(2, 255)
        val model = FlowingViewModel(SavedStateHandle(mapOf("reading" to true)), quran, texts, fonts, places)
        compose.mainClock.autoAdvance = false
        show { FlowingReader(rememberNavController(), model, listen, tajweed, ear) }
        repeat(20) { Thread.sleep(50); compose.mainClock.advanceTimeByFrame() }
        run(2)
        assertEquals(null, places.again())
        hold(0.6f)
        val mark = own(Settings.readingMark)
        assertTrue(mark, mark.matches(Regex("2:25\\d:\\d+:[12]")))
        assertEquals(mark, "$said:${ear.reading.value.position}:${ear.words.value}")
        save("mark-new-line")
        // The finger went up: that is no tap, and the page stands.
        compose.onNodeWithText("Marked. You will go on from here").assertExists()
        compose.onNodeWithContentDescription("Close Reading Mode").assertExists()
        assertEquals("flowing", places.again())
        places.saveFlowing(2, 280)
        assertEquals("however far the page has moved", mark.substringBeforeLast(":").substringBeforeLast(":"), runBlocking { quran.text() }.let { places.start(it)?.let(it::key) })
        run(2)
        hold(0.6f)
        assertEquals("", own(Settings.readingMark))
        assertEquals(null, places.again())
        // With the microphone it opens again too.
        settings[LS.readingMic] = true
        assertEquals("flowing", places.again())
        settings[LS.readingMic] = false
        hold(0.6f)
        compose.onNodeWithContentDescription("Close Reading Mode").performClick()
        run(1)
        assertEquals("closed by hand", null, places.again())
    }

    @Test fun `a mark in running text`() {
        settings[LS.continuous] = true
        places.saveFlowing(2, 255)
        settings[Settings.readingMark.of(people.now.person)] = "2:256:9:2"
        places.setOpen(true)
        val model = FlowingViewModel(SavedStateHandle(mapOf("reading" to true)), quran, texts, fonts, places)
        compose.mainClock.autoAdvance = false
        show { FlowingReader(rememberNavController(), model, listen, tajweed, ear) }
        repeat(30) { Thread.sleep(50); compose.mainClock.advanceTimeByFrame() }
        assertEquals("2:256", said)
        assertEquals(9 to 2, ear.reading.value.position to ear.words.value)
        run(2)
        save("mark-running")
        // Three blinks, five seconds, and then the mark goes away.
        run(4)
        save("mark-running-stays")
        run(3)
        save("mark-running-gone")
        hold(0.75f)
        assertTrue(own(Settings.readingMark), own(Settings.readingMark) > "2:256")
        save("mark-running-held")
    }

    @Test fun `a mark in a mushaf`() {
        places.savePage(MushafKind.Fifteen, 22, "2:142")
        settings[Settings.readingMark.of(people.now.person)] = "2:144:12:2"
        places.setOpen(true)
        val model = MushafViewModel(SavedStateHandle(mapOf("kind" to "15", "reading" to true)), quran, files, fonts, places)
        compose.mainClock.autoAdvance = false
        show { MushafReader(rememberNavController(), model, listen, ear) }
        repeat(50) { if (said == null) { Thread.sleep(40); shadowOf(Looper.getMainLooper()).idle(); compose.mainClock.advanceTimeByFrame() } }
        run(2)
        assertEquals("2:144", said)
        save("mark-mushaf")
        compose.onRoot().performTouchInput { down(Offset(width * 0.6f, height * 0.68f)) }
        run(1)
        compose.onRoot().performTouchInput { up() }
        compose.mainClock.advanceTimeBy(500)
        assertTrue(own(Settings.readingMark), own(Settings.readingMark).startsWith("2:145:"))
        save("mark-mushaf-held")
    }

    /** A finger stays on the page, at a height. */
    private fun hold(height: Float) {
        compose.onRoot().performTouchInput { down(Offset(width * 0.6f, this.height * height)) }
        run(1)
        compose.onRoot().performTouchInput { up() }
        run(1)
    }

    @Test fun `opened to listen, a mushaf leaves its page`() {
        places.savePage(MushafKind.Fifteen, 293, "18:10")
        val model = MushafViewModel(SavedStateHandle(mapOf("kind" to "15", "page" to 0, "verse" to 0, "listening" to true)), quran, files, fonts, places)
        show { MushafReader(rememberNavController(), model, listen, ear) }
        wait("Page 1 of 610")
        compose.waitForIdle()
        assertEquals(293, own(Settings.mushafPage("15")))
        compose.onRoot().performTouchInput { swipe(center - Offset(width * 0.3f, 0f), center + Offset(width * 0.3f, 0f), 200) }
        compose.waitUntil(10_000) { own(Settings.mushafPage("15")) in 1..3 }
    }

    /** Deep in the longest ayah, which is longer than the screen. */
    @Test fun `the cross of reading mode goes to the Qur'an screen, and keeps the place`() {
        var shown = 0
        show { FlowingReader(rememberNavController(), flowing(112, 1), listen, tajweed, ear, onShowQuran = { shown++ }) }
        wait("translation of ayah 1,")
        read()
        repeat(7) { compose.onNodeWithContentDescription("Faster").performClick(); run(1) }
        run(7)
        compose.onRoot().performTouchInput { click(center) }
        run(1)
        assertEquals(0, shown)
        compose.onNodeWithContentDescription("Close Reading Mode").performClick()
        run(1)
        assertEquals(1, shown)
        val place = own(Settings.lastPlace)
        assertTrue(place, place.substringBefore(':') in listOf("113", "114"))
        assertEquals("flowing", own(Settings.lastReader))
        assertEquals("closed by hand", null, places.again())
    }

    @Test fun `going back from reading mode leaves the page where it was`() {
        settings[LS.readingSpeed] = 1
        show { FlowingReader(rememberNavController(), flowing(2, 282), listen, tajweed, ear) }
        wait("translation of ayah 282,")
        fun end() = compose.onNodeWithText("translation of ayah 282,", substring = true, useUnmergedTree = true).getUnclippedBoundsInRoot().top.value
        val before = end()
        read()
        run(2)
        compose.onRoot().performTouchInput { swipe(center + Offset(0f, height * 0.3f), center - Offset(0f, height * 0.3f), 1_000) }
        run(1)
        compose.onRoot().performTouchInput { click(center) }
        run(1)
        val stopped = end()
        compose.onNodeWithContentDescription("Close Reading Mode").assertExists()
        back()
        compose.mainClock.autoAdvance = true
        compose.waitUntil(10_000) { compose.onAllNodesWithContentDescription("More").fetchSemanticsNodes().isNotEmpty() }
        compose.waitForIdle()
        println("CLOSING $before $stopped ${end()}")
        assertTrue("$before $stopped", stopped < before - 200)
        // The same but for the bar at the top.
        assertTrue("$stopped ${end()}", end() - stopped in 0f..120f)
        assertEquals("2:282", own(Settings.lastPlace))
    }

    @Test fun `reading mode goes through the mushaf's pages, and the reader opens where it stopped`() {
        settings[LS.readingSpeed] = 10
        show { MushafReader(rememberNavController(), mushaf("15", 293), listen, ear) }
        wait("Page 293 of 610")
        save("read-button")
        compose.mainClock.autoAdvance = false
        compose.onNodeWithContentDescription("Reading Mode").performClick()
        run(30)
        compose.onRoot().performTouchInput { click(center) }
        run(1)
        val page = own(Settings.mushafPage("15"))
        assertTrue("$page", page in 294..296)
        compose.onNodeWithContentDescription("Close Reading Mode").performClick()
        compose.mainClock.autoAdvance = true
        wait("Page $page of 610")
        compose.waitForIdle()
        assertEquals(page, own(Settings.mushafPage("15")))
    }

    @Test fun `tajweed colours`() {
        tajweed.turn(true)
        show { FlowingReader(rememberNavController(), flowing(2, 1), listen, tajweed, ear) }
        wait("translation of ayah 3,")
        save("tajweed")
        compose.onNodeWithText("translation of ayah 2,", substring = true).performTouchInput { longClick() }
        wait("Tajweed in This Ayah")
        compose.onNodeWithText("Tajweed in This Ayah").performClick()
        wait("Hold it for")
        save("tajweed-ayah")
    }

    @Test fun `tajweed colours in the Madinah words, explained in Urdu`() {
        tajweed.turn(true)
        tajweed.use(TajweedProfile.Mushaf)
        show(dark = true, font = ArabicFont.Madinah, language = SupportLanguage.Urdu) { FlowingReader(rememberNavController(), flowing(2, 7), listen, tajweed, ear) }
        wait("آیت 7")
        save("tajweed-madinah")
    }

    @Test @Config(qualifiers = "w411dp-h2400dp-420dpi") fun `what the colours mean`() {
        tajweed.turn(true)
        show { TajweedColoursScreen({}, tajweed) }
        wait("Heavy Letters")
        compose.waitForIdle()
        save("colours")
    }

    @Test @Config(qualifiers = "w411dp-h2400dp-420dpi") fun `what the colours mean, in Urdu`() {
        show(font = ArabicFont.Madinah, language = SupportLanguage.Urdu) { TajweedColoursScreen({}, tajweed) }
        wait("چھ حرکات")
        save("colours-urdu")
    }

    /** The table of outlines was made with another shaper than the phone's. Every word with a colour has to come out with as many. */
    @Test fun `words are drawn as the table expects`() {
        val letters = runBlocking { tajweed.letters() }
        for (font in listOf(ArabicFont.IndoPak, ArabicFont.Madinah)) {
            val seen = HashSet<String>()
            val other = (1..83_668).mapNotNull { letters.word(it, font) }.filter { seen.add(it.text) }.filter { word -> word.rules.runs.isNotEmpty() && !letters.isKnown(word) }
            assertEquals("$font: ${other.size} of ${seen.size}, such as ${other.take(5).map { it.text }}", 0, other.size)
        }
    }

    @Test fun `offline the Arabic shows, and says what is missing`() {
        online = false
        show { FlowingReader(rememberNavController(), flowing(112, 1), listen, tajweed, ear) }
        wait("The translation needs internet the first time.")
        save("flowing-offline")
    }

    @Test fun `the mushaf turns from the left, and keeps its page`() {
        show { MushafReader(rememberNavController(), mushaf("15", 293), listen, ear) }
        wait("Page 293 of 610")
        save("mushaf")
        compose.onRoot().performTouchInput { swipeRight(startX = width * 0.2f, endX = width * 0.9f) }
        compose.waitUntil(10_000) { own(Settings.mushafPage("15")) == 294 }
        save("mushaf-hidden")
        assertEquals("15", own(Settings.lastReader))
        assertTrue(own(Settings.lastPlace).startsWith("18:"))
    }

    /** Two fingers move apart from the middle, or together. */
    private fun pinch(from: Float, to: Float) = compose.onRoot().performTouchInput {
        pinch(center - Offset(width * from, 0f), center - Offset(width * to, 0f), center + Offset(width * from, 0f), center + Offset(width * to, 0f))
    }

    @Test fun `a mushaf page zooms like a picture`() {
        show { MushafReader(rememberNavController(), mushaf("15", 293), listen, ear) }
        wait("Page 293 of 610")
        compose.waitForIdle()
        pinch(0.1f, 0.25f)
        save("mushaf-zoomed")
        fun drag() = compose.onRoot().performTouchInput { swipeRight(startX = width * 0.2f, endX = width * 0.9f) }
        // One finger moves the page, up to its edge. The next drag from there turns it.
        repeat(2) { drag() }
        compose.waitForIdle()
        assertEquals(293, own(Settings.mushafPage("15")))
        save("mushaf-zoomed-edge")
        drag()
        compose.waitUntil(10_000) { own(Settings.mushafPage("15")) == 294 }
        // The new page is whole: a single drag turns it.
        compose.waitForIdle()
        save("mushaf-zoomed-next")
        drag()
        compose.waitUntil(10_000) { own(Settings.mushafPage("15")) == 295 }
        // Together again, it is whole as well.
        compose.waitForIdle()
        pinch(0.1f, 0.25f)
        pinch(0.4f, 0.05f)
        drag()
        compose.waitUntil(10_000) { own(Settings.mushafPage("15")) == 296 }
    }

    @Test @Config(qualifiers = "w891dp-h411dp-420dpi") fun `on its side a zoomed page still scrolls to its end`() {
        show { MushafReader(rememberNavController(), mushaf("16", 45), listen, ear) }
        wait("Page 45 of 548")
        compose.waitForIdle()
        pinch(0.1f, 0.2f)
        repeat(30) { compose.onRoot().performTouchInput { swipe(Offset(width * 0.3f, height * 0.6f), Offset(width * 0.3f, height * 0.25f)) } }
        save("mushaf-wide-zoomed")
        assertEquals(45, own(Settings.mushafPage("16")))
    }

    @Test fun `a zoomed page stays under the fingers and fills its room`() {
        val zoom = PageZoom()
        val room = Rect(0f, 100f, 1000f, 1900f)
        zoom.change(2f, Offset(500f, 1000f), Offset.Zero, room)
        assertEquals(Offset(-500f, -1000f), zoom.offset)
        zoom.change(1f, Offset.Zero, Offset(5_000f, 5_000f), room)
        assertEquals("The page's corner is at the room's", 0f, (zoom.offset - Offset(0f, -100f)).getDistance(), 0.01f)
        assertTrue(zoom.isAtEdge(1f, room) && !zoom.isAtEdge(-1f, room))
        zoom.change(100f, Offset.Zero, Offset.Zero, room)
        assertEquals(PageZoom.LARGEST, zoom.scale)
        zoom.change(0.001f, Offset(300f, 300f), Offset.Zero, room)
        assertEquals(1f, zoom.scale)
        assertEquals(0f, zoom.offset.getDistance(), 0.01f)
    }

    @Test fun `a pinch sets the running text larger and smaller, at the same ayah`() {
        settings[LS.continuous] = true
        show { FlowingReader(rememberNavController(), flowing(2, 255), listen, tajweed, ear) }
        wait("Ayah 255")
        pinch(0.15f, 0.21f)
        val large = settings[LS.arabicSize]
        assertTrue("$large", large in 31..39)
        Thread.sleep(500)
        compose.waitForIdle()
        wait("Ayah 255")
        save("continuous-pinched")
        pinch(0.45f, 0.05f)
        assertEquals(20, settings[LS.arabicSize])
        Thread.sleep(500)
        compose.waitForIdle()
        wait("Ayah 255")
        assertEquals("2:255", own(Settings.lastPlace))
    }

    @Test fun `a pinch sets ayat with a line of their own larger`() {
        show { FlowingReader(rememberNavController(), flowing(2, 255), listen, tajweed, ear) }
        wait("translation of ayah 255,")
        pinch(0.15f, 0.21f)
        assertTrue(settings[LS.arabicSize] > 30)
        wait("translation of ayah 255,")
        assertEquals("2:255", own(Settings.lastPlace))
    }

    @Test fun `an ayah that was asked for is highlighted`() {
        show { MushafReader(rememberNavController(), mushaf("madinah", verse = 261), listen, ear) }
        wait("Al-Baqarah 2:255")
        compose.waitUntil(5_000) { compose.onAllNodesWithText("From Al-Baqarah 2:255").fetchSemanticsNodes().isNotEmpty() }
        save("mushaf-madinah")
        // One button at the top, with the list in its menu.
        compose.onNodeWithContentDescription("Bookmark Page 42").assertDoesNotExist()
        compose.onNodeWithContentDescription("More").performClick()
        compose.onNodeWithText("Search the Mushaf").assertIsDisplayed()
        compose.onNodeWithText("Surahs, Juz and Bookmarks").performClick()
        wait("Bookmarks")
        save("index")
    }

    @Test @Config(qualifiers = "w891dp-h411dp-420dpi") fun `on its side the lines are larger`() {
        show { MushafReader(rememberNavController(), mushaf("16", 45), listen, ear) }
        wait("Page 45 of 548")
        save("mushaf-wide")
    }

    @Test @Config(qualifiers = "w1000dp-h800dp-240dpi") fun `on a tablet's side the mushaf is an open book`() {
        show { CompositionLocalProvider(LocalSidebar provides Sidebar()) { MushafReader(rememberNavController(), mushaf("15", 294), listen, ear) } }
        wait("Pages 293–294 of 610")
        // The page that was asked for stays the place, though it is the second of the two.
        compose.waitUntil(10_000) { own(Settings.mushafPage("15")) == 294 }
        save("mushaf-book")
        compose.onRoot().performTouchInput { swipeRight(startX = width * 0.2f, endX = width * 0.9f) }
        compose.waitUntil(10_000) { own(Settings.mushafPage("15")) == 295 }
        save("mushaf-book-next")
    }

    @Test @Config(qualifiers = "w1000dp-h800dp-240dpi") fun `on a tablet the surahs are cards in a grid`() {
        show { CompositionLocalProvider(LocalSidebar provides Sidebar()) { QuranScreen(rememberNavController(), QuranViewModel(SavedStateHandle(), quran, places, settings)) } }
        wait("Al-Baqarah · Ayah 142")
        compose.onNodeWithText("Surah").performClick()
        wait("Makkah · 7 ayat")
        fun top(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top
        assertEquals(top("Al-Fatihah"), top("Ali 'Imran"), 1f)
        // The field is always there.
        compose.onNodeWithText("Surah name or number").assertExists()
        save("list-wide")
        compose.onNodeWithText("Parah (Juz)").performClick()
        wait("Al-Baqarah · Ayah 142")
        compose.onNodeWithText("Al-Fatihah").assertDoesNotExist()
        save("list-wide-parah")
        compose.onNode(hasSetTextAction()).performTextInput("yaseen")
        wait("Ya-Sin")
        compose.onNodeWithText("Parah 1").assertDoesNotExist()
    }

    @Test fun `the player opens up, and the translations`() {
        show { FlowingReader(rememberNavController(), flowing(1, 1), listen, tajweed, ear) }
        wait("translation of ayah 1,")
        compose.onNodeWithText("Mishary Rashid Alafasy").performClick()
        wait("Repeat")
        save("player")
    }

    @Test fun `offline recitations`() {
        val model = DownloadsViewModel(SavedStateHandle(mapOf("id" to 1002)), offline, photos, quran)
        show { DownloadsScreen(rememberNavController(), model) }
        wait("Download All Surahs")
        wait("1. Al-Fatihah")
        save("downloads")
    }

    @Test fun `the word heard is found in every script`() {
        val text = runBlocking { quran.text() }
        val madinah = runBlocking { MadinahSet(quran.madinah(), quran.layout(MushafKind.Madinah), fonts) }
        // 2:181 has a word that the reciters count with the one before it, in two of the scripts.
        val verse = text.verse(2, 181)!!
        val position = mutableIntStateOf(5)
        fun set(font: ArabicFont) = setAyah(verse, text, font, 30.sp, font.family(context.assets), madinah, null)
        for (font in ArabicFont.entries) set(font).let { ayah ->
            val heard = ayah.heard(5, text)!!
            assertTrue(QuranSearch.fold(ayah.text.substring(heard)).contains("فانما"))
            assertEquals(null, ayah.heard(0, text))
        }
        show { Column { for (font in ArabicFont.entries) AyahText(set(font), 30.sp, text, position) } }
        save("words")
    }

    @Test fun `the reciters and the translations to choose`() {
        show { TranslationSheet(listen) {} }
        wait("Read Aloud After Each Ayah")
        save("translations")
        compose.onAllNodesWithText("Fateh Muhammad Jalandhari")[0].performClick()
        assertEquals("Urdu", listen.player.listening()?.language)
    }

    @Test fun `the Tamil translations`() {
        // From QuranEnc.com, without the numbers of its notes, and kept for reading offline.
        val omar = runBlocking { texts.surah(112, 9001) }
        assertEquals(listOf("அல்லாஹ் tamil_omar_brief 1.", "அல்லாஹ் tamil_omar_brief 4."), listOf(omar.first(), omar.last()))
        assertEquals(4, omar.size)
        // From Quran.com, like the others.
        assertTrue(runBlocking { texts.surah(112, 133) }.first().startsWith("This is the translation of ayah 1"))
        online = false
        assertEquals(omar, runBlocking { TranslationTexts(context, http, quran).surah(112, 9001) })
        show { TranslationSheet(listen) {} }
        wait("Read Aloud After Each Ayah")
        compose.onNode(androidx.compose.ui.test.hasScrollToIndexAction()).performScrollToNode(androidx.compose.ui.test.hasText("Abdul Hameed Baqavi"))
        save("translations-tamil")
        compose.onNodeWithText("Recording from QuranEnc.com").assertExists()
        compose.onNodeWithText("Omar Sharif, abridged").performClick()
        assertEquals("Tamil", listen.player.listening()?.language)
    }

    @Test @Config(fontScale = 2f) fun `with the largest text`() {
        show { QuranScreen(rememberNavController(), QuranViewModel(SavedStateHandle(), quran, places, settings)) }
        wait("Al-Fatihah")
        save("list-large")
    }
}
