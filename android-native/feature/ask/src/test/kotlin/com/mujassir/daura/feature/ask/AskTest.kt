package com.mujassir.daura.feature.ask

import android.Manifest
import android.app.Application
import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mujassir.daura.core.content.ContentFiles
import com.mujassir.daura.core.content.arabic.ArabicContent
import com.mujassir.daura.core.content.hadith.HadithLibrary
import com.mujassir.daura.core.content.prayer.PrayerBooks
import com.mujassir.daura.core.content.quran.QuranContent
import com.mujassir.daura.core.content.quran.TranslationTexts
import com.mujassir.daura.core.data.db.DauraDatabase
import com.mujassir.daura.core.data.db.DocWriter
import com.mujassir.daura.core.data.net.Downloader
import com.mujassir.daura.core.data.people.Child
import com.mujassir.daura.core.data.people.FamilyRole
import com.mujassir.daura.core.data.people.People
import com.mujassir.daura.core.data.people.Stage
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.SupportLanguages
import com.mujassir.daura.core.design.DauraTheme
import com.mujassir.daura.core.design.Routes
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.Duration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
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
class AskTest {
    @get:Rule val compose = createComposeRule()

    private val context: Application = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val server = MockWebServer()
    private val asked = mutableListOf<String>()
    private val searched = mutableListOf<String>()
    /** The hadith sent for the AI to choose from, and what it chooses. */
    private val offered = mutableListOf<String>()
    private var choice: (String) -> MockResponse = { MockResponse(500) }
    private val sample = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "core/content/src/test/hadith-sample.db") }.first { it.exists() }
    private val hadith by lazy { HadithLibrary(context, Downloader(http), scope, server.url("/books.db").toString(), MessageDigest.getInstance("SHA-256").digest(sample.readBytes()).joinToString("") { "%02x".format(it) }) }
    private fun getBooks() { hadith.prepare(); wait { hadith.state.value.canSearch } }
    /** What the search service answers; the words search finds Ash-Sharh. */
    private var answer: (String) -> MockResponse = { MockResponse(500) }

    private val http = OkHttpClient.Builder().addInterceptor { if (it.request().url.port == server.port) it.proceed(it.request()) else throw IOException("No internet") }.build()
    private val db = Room.inMemoryDatabaseBuilder(context, DauraDatabase::class.java).build()
    private val settings = AppSettings(PreferenceDataStoreFactory.create { File(context.cacheDir, "settings-${System.nanoTime()}.preferences_pb") }, scope)
    private val people = People(db.docs(), DocWriter(db.docs(), scope), settings, db.prayers(), scope)
    private val files = ContentFiles(context)
    private val quran = QuranContent(files, scope)
    private val books = PrayerBooks(files)
    private val arabic = ArabicContent(files)
    private val ear = FakeEar()
    private val microphone = FakeMicrophone()
    private val roman = AskRomanUrdu(context)

    @Before fun start() {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = if (request.url.encodedPath == "/v1/ask") request.body!!.utf8().let { asked += it; answer(it) } else if (request.url.encodedPath == "/v1/hadith") request.body!!.utf8().let { offered += it; choice(it) } else if (request.url.encodedPath == "/books.db") MockResponse.Builder().body(okio.Buffer().write(sample.readBytes())).build() else {
                searched += request.url.queryParameter("q")!!
                MockResponse(body = """{"quran":[{"surah":94,"ayah":5,"text":"x"}],"hadith":[]}""")
            }
        }
        server.start()
        people.start(FamilyRole.None, emptySet(), null)
        runBlocking { people.awaitLoaded() }
    }
    @After fun stop() = server.close()

    private fun reply(vararg places: String, more: Boolean = false, broad: Boolean = false, count: Boolean = false) =
        MockResponse(body = """{"places":[${places.joinToString { "\"$it\"" }}],"more":$more,"broad":$broad,"count":$count}""")
    private fun service() = AskService(http, settings, server.url("/").toString(), server.url("/api/library/search").toString())
    private val support = SupportLanguages(settings)
    private val model by lazy { AskModel(service(), AskVoice(ear, microphone, roman), quran, books, arabic, TranslationTexts(context, http, quran), people, settings, hadith, support, roman) }
    private val library by lazy { runBlocking { val course = arabic.course(); val lessons = course.units.associate { it.id to arabic.lessons(it.id) }; AskLibrary(quran.text(), books.duas(), books.salah(), course) { lessons.getValue(it) } } }
    private fun wait(until: () -> Boolean) = compose.waitUntil(20_000) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)); until() }
    private fun search(question: String): AskModel.State { model.search(question); wait { !model.state.value.isSearching }; return model.state.value }
    private fun ids(places: List<AskPlace>) = places.map { it.id }
    private fun find(question: String) = ids(library.find(question, AskLibrary.Part.entries.toSet()))

    // On the phone

    @Test fun `the app has every place the service can name`() {
        val list = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "search/src/contents.json") }.first { it.exists() }
        val ids = Json.parseToJsonElement(list.readText()).jsonObject.getValue("places").jsonArray.map { it.jsonArray[0].jsonPrimitive.content }
        assertTrue(ids.size > 300)
        for (id in ids) {
            val place = AskPlace.of(id)
            assertEquals(id, place?.id)
            assertTrue(id, library.has(place!!))
            route(place, library)
        }
        for (wrong in listOf("", "quran", "quran:2", "quran:2:x", "quran:2:3:4", "hadith:1", "salah:x", "qaida:")) assertNull(wrong, AskPlace.of(wrong))
        for (missing in listOf("quran:115:1", "quran:1:8", "dua:none", "salah:12", "salah:1:99-1", "arabic:b9u01", "arabic:b1u01:99", "qaida:28")) assertFalse(missing, library.has(AskPlace.of(missing)!!))
    }

    @Test fun `places open at the exact screen`() {
        assertEquals(Routes.FlowingReader(2, 255), route(AskPlace.Ayah(2, 255), library))
        assertEquals(Routes.SalahLesson("24.2"), route(AskPlace.Salah(4, "24-5"), library))
        assertEquals(Routes.SalahChapter(4), route(AskPlace.Salah(4), library))
        // A chapter of one lesson opens it.
        assertEquals(Routes.SalahLesson(books.salahNow!!.chapter(2)!!.topics.single().id), route(AskPlace.Salah(2), library))
        assertEquals(Routes.ArabicLesson("b1u01", 2), route(AskPlace.Arabic("b1u01", 2), library))
        assertEquals(Routes.QaidaPage(com.mujassir.daura.core.content.qaida.QaidaBook.lessons[2].page), route(AskPlace.Qaida(3), library))
    }

    @Test fun `an ayah by its number or its words`() {
        assertEquals(listOf("quran:2:255"), ids(library.exact(" 2:255 ")))
        assertEquals(listOf("quran:2:255"), ids(library.exact("٢:٢٥٥")))
        assertEquals(emptyList<String>(), ids(library.exact("2:999")))
        assertEquals("quran:112:1", ids(library.exact("قل هو الله أحد")).first())
        assertEquals("quran:2:255", ids(library.exact("الله لا إله إلا هو الحي القيوم لا تأخذه سنة ولا نوم")).first())
        assertEquals(emptyList<String>(), ids(library.exact("Where is patience in the Quran")))
    }

    @Test fun `places by words, in four languages`() {
        assertTrue(find("safar ki dua").toString(), find("safar ki dua").first().startsWith("dua:"))
        assertEquals("quran:36:1", find("surah yasin").first())
        assertEquals("quran:18:1", find("surah kahf").first())
        assertTrue(find("نماز میں رکوع").toString(), find("نماز میں رکوع").any { it.startsWith("salah:") })
        assertTrue(find("Learn Arabic for shopping").toString(), find("Learn Arabic for shopping").any { it.startsWith("arabic:") })
        assertTrue(find("tanween").toString(), find("tanween").any { it.startsWith("qaida:") })
        assertEquals(emptyList<String>(), find("what is the"))
        assertEquals(emptyList<String>(), find("xyzzy plugh"))
        assertEquals("patience", AskLibrary.subject("Where does the Qur'an speak about patience?"))
        // Two headings in one lesson of the prayer book are one place.
        assertEquals(1, library.known(listOf(AskPlace.Salah(4, "24-5"), AskPlace.Salah(4, "24-5"), AskPlace.Ayah(115, 1))).size)
    }

    // With the service

    @Test fun `a question, its follow-up, and more places`() {
        model.allow(true)
        wait { model.permission.value == AskPermission.Allowed }
        answer = { reply("quran:2:153", "quran:999:1", "dua:none", more = true) }
        val first = search("patience")
        assertEquals(listOf("quran:2:153"), ids(first.places))
        assertNull(first.note)
        assertTrue(first.hasMore && first.canFollowUp)
        val sent = Json.parseToJsonElement(asked.last()).jsonObject
        assertEquals("patience", sent.getValue("question").jsonPrimitive.content)
        assertTrue(Regex("[0-9A-Fa-f-]{36}").matches(sent.getValue("device").jsonPrimitive.content))
        assertEquals(setOf("question", "device", "earlier", "shown", "hadith"), sent.keys)
        assertEquals(0, sent.getValue("earlier").jsonArray.size)

        answer = { reply("quran:2:153", "quran:3:200", more = false) }
        model.addMore()
        wait { !model.state.value.isAdding }
        assertEquals(listOf("quran:2:153", "quran:3:200"), ids(model.state.value.places))
        assertFalse(model.state.value.hasMore)
        assertTrue(""""shown":["quran:2:153"]""" in asked.last())

        answer = { reply("quran:16:127") }
        search("and in hardship?")
        assertTrue(asked.last(), """"earlier":[{"question":"patience","places":["quran:2:153","quran:3:200"]}]""" in asked.last())
        // The same number for every question of this phone.
        assertEquals(sent.getValue("device"), Json.parseToJsonElement(asked.last()).jsonObject.getValue("device"))
        // An ayah's number needs nobody else.
        val before = asked.size
        assertEquals(listOf("quran:2:255"), ids(search("2:255").places))
        assertEquals(before, asked.size)
        model.clear()
        search("charity")
        assertTrue(""""earlier":[]""" in asked.last())
    }

    @Test fun `only the Qur'an and hadith are searched for now`() {
        // By words, on the phone.
        for (question in listOf("Learn Arabic for shopping", "tanween", "safar ki dua")) assertTrue(question, search(question).places.all { it is AskPlace.Ayah })
        model.allow(true)
        wait { model.permission.value == AskPermission.Allowed }
        answer = { reply("arabic:b1u01:2", "quran:2:153", "dua:in-the-morning", "salah:4:24-5", "qaida:3", more = true) }
        assertEquals(listOf("quran:2:153"), ids(search("patience").places))
        // Those left out are not sent again.
        answer = { reply("arabic:b1u01", "quran:3:200") }
        model.addMore()
        wait { !model.state.value.isAdding }
        assertEquals(listOf("quran:2:153", "quran:3:200"), ids(model.state.value.places))
        assertTrue(asked.last(), "arabic:b1u01:2" in Json.parseToJsonElement(asked.last()).jsonObject.getValue("shown").toString())
        answer = { reply("arabic:b1u01:2") }
        assertEquals(AskModel.Note.NotFound, search("Learn Arabic for shopping").note)
    }

    @Test fun `what is said when the AI cannot help`() {
        model.allow(true)
        wait { model.permission.value == AskPermission.Allowed }
        answer = { reply() }
        assertEquals(AskModel.Note.NotFound, search("weather in Karachi").note)
        answer = { reply(broad = true) }
        assertEquals(AskModel.Note.Broad, search("Islam").note)
        answer = { reply(count = true) }
        assertEquals(AskModel.Note.Count, search("How often is Musa named?").note)
        answer = { MockResponse(429) }
        search("safar ki dua").let { assertEquals(AskModel.Note.Limit, it.note); assertTrue(it.places.isNotEmpty()) }
        answer = { MockResponse(body = "<html>") }
        assertEquals(AskModel.Note.Unreachable, search("safar ki dua").note)
        // A question asked over another one: the first shows nothing any more.
        answer = { if ("safar" in it) MockResponse.Builder().body("""{"places":["qaida:1"],"more":false,"broad":false,"count":false}""").headersDelay(300, java.util.concurrent.TimeUnit.MILLISECONDS).build() else reply("quran:2:153") }
        model.search("safar")
        wait { asked.last().contains("safar") }
        assertEquals(listOf("quran:2:153"), ids(search("patience").places))
        Thread.sleep(400); shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        assertEquals(listOf("quran:2:153"), ids(model.state.value.places))
        answer = { MockResponse(body = "<html>") }
        search("safar ki dua")
        assertTrue(message(model.state.value, false)!!.endsWith("These match your words."))
    }

    @Test fun `hadith from the books on the phone, chosen by the AI`() {
        model.allow(true)
        wait { model.permission.value == AskPermission.Allowed }
        fun words(vararg words: String) = MockResponse(body = """{"places":[],"more":false,"broad":false,"count":false,"words":[${words.joinToString { "\"$it\"" }}]}""")
        // Without the books the service is not asked for words, and none it sends are used.
        answer = { reply() }
        assertEquals(AskModel.Note.NotFound, search("hadith on intention").note)
        assertTrue(""""hadith":false""" in asked.last())
        getBooks()

        answer = { words("intention", "deeds intentions") }
        // It can only choose from what it was sent.
        choice = { MockResponse(body = """{"places":["hadith:bukhari:1","hadith:bukhari:9999"]}""") }
        model.search("hadith on intention")
        wait { model.state.value.hadith.isNotEmpty() }
        val state = model.state.value
        assertEquals(listOf("Bukhari 1"), state.hadith.map { it.name })
        assertNull(state.note)
        assertTrue(state.wantsHadith && state.canFollowUp && !state.isFindingHadith)
        assertTrue(""""hadith":true""" in asked.last() && "hadith:bukhari:1" in offered.last())

        show()
        compose.onNodeWithText("Bukhari 1").assertExists()
        save("hadith")
        compose.onNodeWithText("Bukhari 1").performClick()
        assertEquals(Routes.HadithChapter(1, state.hadith[0].id), opened.last())
        search("and more")
        assertTrue(asked.last(), """"places":["hadith:bukhari:1"]""" in asked.last())

        // When the AI does not answer the second time, the best by words.
        choice = { MockResponse(500) }
        model.search("intention")
        wait { model.state.value.hadith.isNotEmpty() }
        assertTrue(model.state.value.hadith.size <= 3)
        // A hadith by its number needs nobody.
        val before = asked.size
        search("Bukhari 2")
        assertEquals(listOf("Bukhari 2"), model.state.value.hadith.map { it.name })
        assertEquals(before, asked.size)
        // Without the AI, by its words.
        model.allow(false)
        wait { model.permission.value == AskPermission.Declined }
        search("hadith intentions")
        assertTrue(model.state.value.hadith.isNotEmpty())
        assertEquals(before, asked.size)
    }

    @Test fun `a child gets no hadith`() {
        getBooks()
        val child = Child(name = "Ali", age = 7).withPlaces(setOf(Stage.Nazra))
        people.save(child); people.share(); people.open(child)
        wait { model.isChild.value }
        search("Bukhari 1")
        assertTrue(model.state.value.hadith.isEmpty())
        show()
        compose.onAllNodesWithText("download the six books", substring = true).assertCountEquals(0)
    }

    @Test fun `without the AI only the words go to the library`() {
        val found = search("Where does the Qur'an speak about hardship?")
        assertEquals(AskModel.Note.ByWords, found.note)
        assertTrue("quran:94:5" in ids(found.places))
        assertEquals(listOf("hardship"), searched)
        assertTrue(asked.isEmpty())
        assertFalse(found.canFollowUp)
    }

    @Test fun `a child finds only what was chosen, and nothing leaves the phone`() {
        model.allow(true)
        val child = Child(name = "Ali", age = 7).withPlaces(setOf(Stage.Nazra))
        people.save(child); people.share(); people.open(child)
        wait { model.isChild.value }
        assertEquals(listOf("quran:18:1"), ids(search("surah kahf").places))
        assertEquals(emptyList<AskPlace>(), search("tanween").places)
        assertTrue(model.recent.value.isEmpty())
        assertEquals(emptyList<AskPlace>(), search("safar ki dua").places)
        assertEquals(AskModel.Note.NotFound, model.state.value.note)
        assertEquals(listOf("quran:2:255"), ids(search("2:255").places))
        search("tanween")
        assertTrue(asked.isEmpty() && searched.isEmpty())
        show()
        compose.onNodeWithText("Nothing found").assertExists()
        save("child")
        compose.onAllNodesWithContentDescription("Use AI").assertCountEquals(0)
        // The phone's speech recognition may send the sound away, so a child only types.
        compose.onAllNodesWithContentDescription("Speak your question").assertCountEquals(0)
        model.listen()
        assertFalse(model.voice.state.value.isOn)
        assertTrue(ear.runs.isEmpty())
        // Only the screens on a child's own Today and Learn open.
        search("Prayer Times").let { assertEquals(listOf(NamedScreen.Prayer), it.screens.map { match -> match.screen }) }
        assertTrue(search("Hadith").screens.isEmpty())
        assertTrue(NamedScreen.Qaida !in model.screens.value && NamedScreen.Nazra in model.screens.value)
        people.openMyself()
        wait { !model.isChild.value }
        compose.onNodeWithContentDescription("Speak your question").assertExists()
        assertTrue(NamedScreen.Hadith in model.screens.value)
    }

    // The screen

    private val opened = mutableListOf<Any>()
    private fun show(dark: Boolean = false, fontScale: Float = 1f) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) { DauraTheme(dark) { Surface { AskScreen({ opened += it }, model) } } }
    }
    private fun save(name: String) {
        val folder = System.getenv("DAURA_PAGES") ?: return
        compose.waitForIdle()
        File(folder, "ask-$name.png").outputStream().use { compose.onAllNodes(isRoot()).onLast().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    @Test fun `it asks before the first question is sent`() {
        answer = { reply("quran:2:153", "dua:in-the-morning", "salah:4:24-5", "arabic:b1u01:2", "qaida:3", more = true) }
        show()
        save("welcome")
        compose.onNodeWithText("Search").assertExists()
        compose.onNode(hasSetTextAction()).performTextInput("patience in hardship")
        compose.onNodeWithText("In Daura").assertDoesNotExist()
        compose.onNode(hasSetTextAction()).performImeAction()
        compose.onNodeWithText("Search with AI?").assertExists()
        assertTrue(asked.isEmpty())
        save("permission")
        compose.onNodeWithText("Allow").performClick()
        wait { model.state.value.places.isNotEmpty() }
        assertEquals(1, asked.size)
        save("results")
        compose.onNodeWithText("Al-Baqarah", substring = true).performClick()
        assertEquals(Routes.FlowingReader(2, 153), opened.last())
        compose.onNodeWithText("Ask a follow-up").assertExists()
        compose.onNodeWithContentDescription("Clear").performClick()
        compose.onNodeWithText("Recent").assertExists()
        assertTrue(model.state.value.asked.isEmpty())
    }

    @Test fun `the AI is on until it is turned off, and still asks first`() {
        answer = { reply("quran:2:153") }
        show()
        val switch = compose.onNodeWithContentDescription("Use AI")
        switch.assertIsOn()
        assertEquals(AskPermission.NotAsked, model.permission.value)
        switch.performClick()
        wait { model.permission.value == AskPermission.Declined }
        switch.assertIsOff()
        // It was never answered, so it is asked about again.
        switch.performClick()
        wait { model.permission.value == AskPermission.NotAsked }
        ask("patience")
        compose.onNodeWithText("Search Without AI").performClick()
        wait { model.permission.value == AskPermission.Declined && !model.state.value.isSearching }
        assertTrue(asked.isEmpty())
        // Answered once: the switch is enough.
        switch.performClick()
        wait { model.permission.value == AskPermission.Allowed }
        // Results found the other way are not left.
        assertTrue(model.state.value.asked.isEmpty())
        ask("patience")
        wait { asked.size == 1 }
    }

    @Test fun `recent searches, each with a way to take it away`() {
        show()
        compose.onNodeWithText("You could ask").assertExists()
        for (question in listOf("one", "two", "three", "four", "five", "six", "seven", "THREE")) search(question)
        wait { model.recent.value.map { it.text } == listOf("THREE", "seven", "six", "five", "four", "two") }
        for (question in listOf("Hadith about good character", "Ayat about patience", "open tasbeeh", "والدین کے بارے میں آیات")) search(question)
        model.clear()
        compose.onNodeWithText("Recent").assertExists()
        // As the screen it is, which opens at once.
        compose.onNodeWithText("Tasbeeh").assertExists()
        compose.onNodeWithText("You could ask").assertDoesNotExist()
        save("recent")
        compose.onNodeWithText("Tasbeeh").performClick()
        assertEquals(Routes.Tasbeeh, opened.last())
        compose.onNodeWithContentDescription("Remove Tasbeeh").performClick()
        wait { model.recent.value.none { it.kind == AskRecent.Kind.Screen } }
        assertEquals(4, model.recent.value.size)
        compose.onNodeWithContentDescription("Clear all recent searches").performClick()
        wait { model.recent.value.isEmpty() }
        compose.onNodeWithText("You could ask").assertExists()
    }

    private fun type(text: String) = compose.onNode(hasSetTextAction()).run { performTextClearance(); performTextInput(text) }
    private fun ask(text: String) { type(text); compose.onNode(hasSetTextAction()).performImeAction() }

    @Test fun `typing the name of a screen opens it`() {
        show()
        type("pray")
        for (title in listOf("Prayer Times", "Prayer Tracker", "Learn Salah", "Ayat about prayer", "Hadith about prayer")) compose.onNodeWithText(title).assertExists()
        save("typing")
        compose.onNodeWithText("Prayer Times").performClick()
        assertEquals(Routes.Prayer, opened.last())
        type("قبلہ")
        compose.onNodeWithText("Qibla").performClick()
        assertEquals(Routes.Qibla, opened.last())
        // Sent as a question it is not asked of anyone, and nobody is asked about the AI.
        ask("open the tasbeeh")
        compose.onNodeWithText("Or ask AI").assertExists()
        compose.onAllNodesWithText("Search with AI?").assertCountEquals(0)
        save("named")
        compose.onNodeWithText("Tasbeeh").performClick()
        assertEquals(Routes.Tasbeeh, opened.last())
        assertTrue(asked.isEmpty() && searched.isEmpty())
    }

    @Test fun `typed Roman Urdu also gets an Urdu line, when Urdu is wanted`() {
        model.allow(false)
        show()
        ask("walidain ke bare mein ayat")
        wait { model.state.value.urdu != null && !model.state.value.isSearching }
        compose.onAllNodesWithText("والدین کے بارے میں آیات").assertCountEquals(0)
        compose.onNodeWithText("Search again").performClick()
        compose.onNodeWithContentDescription("Urdu").performClick()
        wait { model.speaks.value == AskVoice.Language.Urdu }
        ask("walidain ke bare mein ayat")
        wait { !model.state.value.isSearching }
        compose.onNodeWithText("والدین کے بارے میں آیات").assertExists()
        save("roman-urdu")
    }

    // Speaking

    private val mic get() = compose.onNodeWithContentDescription("Speak your question")
    private fun allowMicrophone() = shadowOf(context).grantPermissions(Manifest.permission.RECORD_AUDIO)
    private fun hold() { mic.performTouchInput { down(center) }; compose.waitForIdle() }
    private val held get() = compose.onNodeWithContentDescription("Stop and send")

    @Test fun `holding the mic, and letting go`() {
        allowMicrophone(); model.allow(false); model.choose(AskVoice.Language.English)
        show()
        hold()
        ear.last.hearer.onReady()
        compose.onNodeWithText("Listening").assertExists()
        compose.onNodeWithText("Release to search").assertExists()
        compose.onNodeWithText("Speak now").assertExists()
        ear.last.hearer.onHeard(Heard("where is patience"), false)
        ear.last.hearer.onLoudness(6f)
        compose.waitForIdle()
        compose.onNodeWithText("where is patience").assertExists()
        save("holding")
        held.performTouchInput { advanceEventTime(1000); up() }
        compose.onNodeWithText("Finding your words…").assertExists()
        ear.last.hearer.onHeard(Heard("where is patience in the Quran", 0.9), true)
        wait { model.state.value.asked == "where is patience in the Quran" }
        // The language was chosen, so there is nothing to say about it.
        compose.onAllNodesWithText("Heard as", substring = true).assertCountEquals(0)
    }

    @Test fun `sliding away sends nothing, and a tap only shows how`() {
        allowMicrophone(); model.choose(AskVoice.Language.English)
        show()
        hold()
        ear.last.hearer.onReady()
        ear.last.hearer.onHeard(Heard("patience"), false)
        held.performTouchInput { moveBy(Offset(-300f, 0f)) }
        compose.onNodeWithText("Release to cancel").assertExists()
        compose.onNodeWithText("Slide back to keep").assertExists()
        save("cancelling")
        // Back again, and away for good.
        held.performTouchInput { moveBy(Offset(300f, 0f)) }
        compose.onNodeWithText("Release to send").assertExists()
        held.performTouchInput { moveBy(Offset(-300f, 0f)); advanceEventTime(1000); up() }
        compose.waitForIdle()
        assertFalse(model.voice.state.value.isOn)
        assertTrue(ear.last.isCancelled)
        assertTrue(model.state.value.asked.isEmpty())
        compose.onNodeWithText("Hold the mic while you speak").assertDoesNotExist()

        mic.performTouchInput { down(center); advanceEventTime(100); up() }
        compose.onNodeWithText("Hold the mic while you speak").assertExists()
        save("hint")
        assertFalse(model.voice.state.value.isOn)
        // Android takes the touch away, as for a call.
        hold()
        held.performTouchInput { advanceEventTime(1000); cancel() }
        compose.waitForIdle()
        assertFalse(model.voice.state.value.isOn)
        assertTrue(model.state.value.asked.isEmpty())
    }

    @Test fun `TalkBack starts with one double-tap and sends with the next`() {
        allowMicrophone(); model.allow(false); model.choose(AskVoice.Language.Arabic)
        show()
        mic.performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("Double-tap the mic to send").assertExists()
        ear.last.hearer.onReady()
        ear.last.hearer.onHeard(Heard("آيات عن الصبر", 0.9), false)
        held.performSemanticsAction(SemanticsActions.OnClick)
        ear.last.hearer.onHeard(Heard("آيات عن الصبر", 0.9), true)
        wait { model.state.value.asked == "آيات عن الصبر" }
        assertEquals("ar-SA", ear.last.language)
    }

    @Test fun `heard as one language, when another was meant`() {
        allowMicrophone(); model.allow(false)
        ear.answers["ur-PK"] = Heard("waledain kay barey main ayat", 0.8)
        ear.answers["ar-SA"] = Heard("وير داز", 0.2)
        show()
        hold()
        microphone.speak()
        wait { model.voice.state.value.isHearing }
        ear.last.hearer.onHeard(Heard("Validan ke barime"), false)
        held.performTouchInput { advanceEventTime(1000); up() }
        ear.runs[0].hearer.onHeard(Heard("Validan ke barime", 0.35), true)
        wait { model.state.value.asked == "والدین کے بارے میں آیات" && !model.state.value.isSearching }
        compose.onNodeWithText("Heard as Urdu").performClick()
        save("heard-as-menu")
        compose.onNodeWithText("English: Validan ke barime").performClick()
        wait { model.state.value.asked == "Validan ke barime" }
        compose.onNodeWithText("Heard as English").assertExists()
    }

    @Test fun `not found, dark, with large text`() {
        model.allow(true)
        wait { model.permission.value == AskPermission.Allowed }
        answer = { reply() }
        search("weather in Karachi")
        show(dark = true, fontScale = 1.6f)
        compose.onNodeWithText("Sorry, I can't help with that yet").assertExists()
        save("not-found-dark-large")
    }

    /** Only to look at: DAURA_PAGES names a folder for the pictures. */
    private fun looks(name: String, dark: Boolean, fontScale: Float) {
        allowMicrophone(); model.choose(AskVoice.Language.English); model.choose(null)
        for (question in listOf("Hadith about good character", "camels", "Ayat about patience", "prayer times", "والدین کے بارے میں آیات")) search(question)
        model.clear()
        show(dark, fontScale)
        save("$name-recent")
        type("nam"); save("$name-typing")
        type(""); hold()
        microphone.speak()
        wait { model.voice.state.value.isHearing }
        for (level in 1..12) microphone.speak((level * 900).toShort())
        ear.last.hearer.onHeard(Heard("والدین کے بارے میں"), false)
        wait { model.voice.state.value.text.isNotEmpty() }
        save("$name-holding")
        held.performTouchInput { moveBy(Offset(-400f, 0f)) }
        save("$name-cancelling")
        held.performTouchInput { up() }
        ask("patience in hardship")
        save("$name-permission")
        compose.onNodeWithText("Search Without AI").performScrollTo().performClick()
        wait { !model.state.value.isSearching && model.state.value.asked.isNotEmpty() }
        save("$name-results")
    }
    @Test fun `what is sent is a tap away`() {
        compose.setContent { CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.5f)) { DauraTheme(true) { Surface { PermissionWords {} } } } }
        compose.onNodeWithText("Cloudflare", substring = true).assertDoesNotExist()
        save("sheet")
        compose.onNodeWithText("What is sent and kept").performClick()
        compose.onNodeWithText("Cloudflare", substring = true).assertExists()
        save("sheet-all")
    }
    @Test fun `looks light`() = looks("phone", false, 1f)
    @Test fun `looks dark and large`() = looks("phone-dark-large", true, 1.8f)
    @Test @Config(qualifiers = "w800dp-h1280dp-240dpi") fun `looks on a tablet`() = looks("tablet", false, 1f)
    @Test @Config(qualifiers = "w1280dp-h800dp-240dpi") fun `looks on a tablet, dark and large`() = looks("tablet-dark-large", true, 1.8f)
}
