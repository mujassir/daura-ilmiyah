package com.mujassir.daura.feature.quiz

import kotlinx.serialization.json.Json
import android.app.Application
import android.graphics.Bitmap
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.data.family.FamilyAccount
import com.mujassir.daura.core.data.json.DauraJson
import com.mujassir.daura.core.data.people.FamilyRole
import com.mujassir.daura.core.design.DauraTheme
import com.mujassir.daura.core.design.Routes
import com.mujassir.daura.feature.quiz.LiveState.Stage
import java.io.File
import java.time.Duration
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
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

/** The screens as they are for one state each. With DAURA_PAGES set, they are saved there to look at. All questions are made up. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h891dp-420dpi")
class QuizScreensTest {
    @get:Rule val compose = createComposeRule()
    private val phone = Phone()
    private val times = QuizTimes.of(phone.context, phone.clock)
    private val opened = mutableListOf<Any>()
    private val chosen = mutableListOf<Pair<Int, String>>()
    /** The bar of the timer would keep the test busy for ever. */
    @Before fun still() { Settings.Global.putFloat(phone.context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 0f) }
    @After fun close() = phone.close()

    private fun show(dark: Boolean = false, fontScale: Float = 1f, screen: @Composable () -> Unit) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) { DauraTheme(dark) { Surface { screen() } } }
    }
    private fun idle() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
    private fun has(text: String) = compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun wait(text: String) = compose.waitUntil(20_000) { idle(); has(text) }
    private fun see(vararg texts: String) = texts.forEach { assertTrue("$it is not there", has(it)) }
    private fun miss(vararg texts: String) = texts.forEach { assertTrue("$it is there", !has(it)) }
    private fun said(part: String) = compose.onAllNodes(SemanticsMatcher("says $part") { node -> node.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() }.any { part in it } }, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun save(name: String) {
        val folder = System.getenv("DAURA_PAGES") ?: return
        compose.waitForIdle()
        File(folder, "quiz-$name.png").outputStream().use { compose.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    // The card

    private fun card(card: QuizCard, now: Long = START - DAY) = show { QuizCardView(card, now, times) { opened += it } }

    @Test fun `the invitation`() {
        card(QuizCard.of(next(), null, "", START - 2 * DAY)!!, START - 2 * DAY)
        see("Daura Live Quiz", times.coming(START), "Enroll for Quiz")
        // All of the card is the button.
        compose.onNode(hasClickAction()).assert(hasText("Daura Live Quiz")).performClick()
        assertEquals(listOf<Any>(Routes.Quiz), opened)
        save("card")
    }

    @Test fun `joining is open for a registered player`() {
        card(QuizCard.of(next(round("joining"), me()), null, "", START - 30_000)!!, START - 30_000)
        see("0:30")
        compose.onNodeWithText("Join now").performClick()
        assertEquals(listOf<Any>(PlayQuiz("r1")), opened)
    }

    private val running = round("running").copy(questions = 15, current = QuizRound.Current(5, START + 5 * 22_000))
    private fun late(me: QuizMe? = null, joined: String? = null) = QuizCard.of(next(running, me), joined, "", START + 5 * 22_000)!!

    @Test fun `while the quiz runs the card says how far it is, and one can join late`() {
        var card by mutableStateOf(late())
        show { QuizCardView(card, START + 5 * 22_000, times) { opened += it } }
        see("Quiz is on", "Question 6 of 15", "9 questions left")
        save("card-late")
        compose.onNodeWithText("Join late").performClick()
        card = late(me())
        compose.onNodeWithText("Join late").performClick()
        card = late(joined = "r1")
        miss("Join late")
        compose.onNodeWithText("Return").performClick()
        assertEquals("a name first, but not for someone enrolled", listOf<Any>(Routes.Quiz, PlayQuiz("r1"), PlayQuiz("r1")), opened)
    }

    @Test fun `the card while the quiz runs, with large text`() {
        show(fontScale = 2f) { QuizCardView(late(), START + 5 * 22_000, times) { opened += it } }
        see("Question 6 of 15", "9 questions left", "Join late")
        save("card-late-large")
    }

    private fun askLate(me: QuizMe?) {
        phone.answer = { json(DauraJson.encodeToString(next(running, me).copy(serverTime = START + 5 * 22_000))) }
        runBlocking { phone.quiz.refresh() }
        show { QuizScreen({}, { opened += it }, phone.model()) }
        wait("Question 6 of 15 is on")
        see("Join now and play the 9 questions that are left.", "The questions that are left, and your own report card")
        miss("Starts in", "All 15")
    }

    @Test fun `joining late with a name`() {
        askLate(null)
        save("join-late")
        compose.onNode(hasSetTextAction()).performTextInput("Omar")
        compose.onNodeWithText("Join late").performScrollTo().performClick()
        compose.waitUntil(5_000) { idle(); opened.isNotEmpty() }
        assertEquals(listOf<Any>(PlayQuiz("r1")), opened)
    }

    @Test fun `joining late, enrolled and approved`() {
        askLate(me(enrolled = true))
        see("You’re playing as Bilal", "You can win 1st, 2nd or 3rd place")
        compose.onNodeWithText("Join late").performScrollTo().performClick()
        assertEquals(listOf<Any>(PlayQuiz("r1")), opened)
    }

    @Test fun `registered for a later quiz than the one on the card`() {
        val next = next(me = me(registered = false, more = listOf(mine("r5", START + 5 * DAY), mine("r7", START + 7 * DAY))))
        assertNull(next(me = me(more = listOf(mine("r5", START + 5 * DAY)))).alsoRegistered)
        show { QuizCardView(QuizCard.of(next, null, "", START - DAY)!!, START - DAY, times, also = next.alsoRegistered) { opened += it } }
        see("Enroll for Quiz", "You are also enrolled for ${times.day(START + 5 * DAY)}.")
        save("card-also")
    }

    @Test fun `there is no card for a child`() {
        phone.answer = { json(DauraJson.encodeToString(next(round("joining")).copy(serverTime = START - 30_000))) }
        runBlocking { phone.quiz.refresh() }
        val model = phone.model()
        show { LearnCard(Modifier, { opened += it }, model) }
        wait("Starts in 0:30")
        phone.people.setFamily(FamilyRole.OwnDevice(UUID.randomUUID()), emptySet(), null)
        compose.waitUntil(20_000) { idle(); !has("Starts in") }
    }

    @Test fun `turned off by an admin, nothing is shown, not even the way to earlier quizzes`() {
        phone.memory.write(DauraJson.encodeToString(QuizState("d", played = listOf(KeptQuiz(PlayedQuiz("r0", "An earlier quiz", START - 7 * DAY, 10, 1, 5), false)))))
        phone.answer = { json("", 503) }
        runBlocking { phone.quiz.load() }
        val model = phone.model()
        show { LearnCard(Modifier, { opened += it }, model) }
        wait("My quizzes and certificates") // not reached yet
        phone.answer = { json(DauraJson.encodeToString(next(on = false))) }
        runBlocking { phone.quiz.refresh() }
        compose.waitUntil(20_000) { idle(); !has("My quizzes and certificates") }
        miss("Enroll for Quiz")
    }

    // Before the round

    @Test fun `without a connection one can try again`() {
        val model = phone.model()
        phone.answer = { json("nonsense", 500) }
        show { QuizScreen({}, { opened += it }, model) }
        wait("The quiz could not be loaded")
        phone.answer = { json(DauraJson.encodeToString(next())) }
        compose.onNodeWithText("Try Again").performClick()
        wait("How do you want to play?")
        see("Play for the prize", "Just play", "You cannot win a place", "Google does not run it")
        see("Confirm your email with a code. If you win, we contact you there.", "An admin then approves you for the prize round", "Once approved, you can win 1st, 2nd or 3rd place", "Enrolling alone does not put you in the prize round.", "Enroll with email")
        miss("Prize rules") // none are written yet
        save("choose")
        compose.onNodeWithText("Enroll with name only").performScrollTo().performClick()
        compose.onNodeWithText("Try a demo").performScrollTo().performClick()
        assertEquals(listOf<Any>(EnrollByName("r1"), PlayDemo), opened)
    }

    @Test fun `enrolling with a name only keeps the name on the phone, and then the reminders come`() {
        var asked = 0
        runBlocking { phone.answer = { json(DauraJson.encodeToString(next())) }; phone.quiz.refresh() }
        phone.answer = { asked++; json(DauraJson.encodeToString(next())) }
        val model = phone.model()
        var done = 0
        show { NameScreen("r1", {}, model) { done++ } }
        wait("Your name and language")
        see("Enroll with name only", "You cannot win a place", "Your name is sent to Daura now")
        compose.onNodeWithContentDescription("Your name in the quiz").performTextInput(" Bilal ")
        save("name-only")
        compose.onNodeWithText("Continue").performClick()
        compose.waitUntil(20_000) { idle(); done == 1 }
        assertEquals(listOf(mapOf("r1" to "Bilal"), "Bilal", 1), listOf(phone.quiz.now.named, phone.quiz.now.name, asked))
    }

    @Test fun `enrolled with a name only, the page says so and the name can be changed`() {
        runBlocking { phone.answer = { json(DauraJson.encodeToString(next())) }; phone.quiz.refresh(); phone.quiz.enroll("r1", "Bilal") }
        show { QuizScreen({}, { opened += it }, phone.model()) }
        wait("Enrolled as Bilal")
        see("just to play", "You cannot win a place", "No reminders set", "Play for the prize")
        miss("Enroll with name only", "How do you want to play?", "Delete reminders")
        fun top(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot.top
        assertTrue(top("Enrolled as Bilal") < top("Play for the prize"))
        compose.onNodeWithText("Enrolled as Bilal").assertIsDisplayed()
        compose.onNodeWithText("Delete enrollment").assertIsDisplayed()
        compose.onNodeWithContentDescription("Change name or language").performClick()
        compose.onNodeWithContentDescription("Set reminders").performClick()
        assertEquals(listOf<Any>(EnrollByName("r1"), QuizReminding("r1")), opened)
    }

    /** Enrolled with a name only for r1, with two reminders. */
    private fun enrolledByName() {
        phone.answer = { json(DauraJson.encodeToString(next())) }
        runBlocking { phone.quiz.refresh(); phone.quiz.enroll("r1", "Bilal"); phone.reminders.set(phone.quiz.now.next!!.target("r1")!!.reminded("Daura Live Quiz"), ReminderChoices()) }
        phone.requests.clear()
        show { QuizScreen({}, { opened += it }, phone.model()) }
        wait("2 reminders set")
        save("enrolled-by-name")
    }
    private fun nothingDeletedOnTheServer() = assertTrue(phone.requests.all { it.method == "GET" || it.url.encodedPath == "/v1/named" })

    @Test fun `an enrollment with a name only is deleted with its reminders, once that is confirmed`() {
        enrolledByName()
        compose.onNodeWithText("Delete enrollment").performClick()
        see("Delete your enrollment?", "removed from this phone and from Daura. This cannot be undone.")
        compose.onNodeWithText("Keep it").performClick()
        assertEquals(mapOf("r1" to "Bilal"), phone.quiz.now.named)
        compose.onNodeWithText("Delete enrollment").performClick()
        compose.onAllNodesWithText("Delete enrollment")[1].performClick()
        wait("How do you want to play?")
        see("Enroll with name only")
        miss("Enrolled as", "Delete enrollment", "Change my reminders")
        assertEquals(listOf(emptyMap<String, String>(), "", emptyList<RemindedRound>()), listOf(phone.quiz.now.named, phone.quiz.now.name, phone.reminders.rounds.value))
        nothingDeletedOnTheServer()
    }

    @Test fun `only the reminders are deleted, and the enrollment stays`() {
        enrolledByName()
        compose.onNodeWithText("Delete reminders").performClick()
        see("Delete your reminders?", "You stay enrolled")
        compose.onNodeWithText("Keep them").performClick()
        assertEquals(1, phone.reminders.rounds.value.size)
        compose.onNodeWithText("Delete reminders").performClick()
        compose.onAllNodesWithText("Delete reminders")[1].performClick()
        wait("No reminders set")
        see("Enrolled as Bilal")
        miss("Delete reminders")
        assertEquals(listOf(mapOf("r1" to "Bilal"), emptyList<RemindedRound>()), listOf(phone.quiz.now.named, phone.reminders.rounds.value))
        nothingDeletedOnTheServer()
    }

    @Test fun `while a quiz runs, the enrollment that can be deleted is the one for the next quiz`() {
        phone.answer = { json(DauraJson.encodeToString(next(round("running"), following = other).copy(serverTime = START + MINUTE))) }
        runBlocking { phone.quiz.refresh(); phone.quiz.enroll("r1", "Bilal"); phone.quiz.enroll("r2", "Bilal") }
        show { QuizScreen({}, { opened += it }, phone.model()) }
        wait("Quiz is on")
        see("You are enrolled for the next one.", "Enrolled as Bilal")
        compose.onNodeWithText("Delete enrollment").performScrollTo().performClick()
        compose.onAllNodesWithText("Delete enrollment")[1].performClick()
        wait("How do you want to play?")
        assertEquals(listOf(mapOf("r1" to "Bilal"), "Bilal"), listOf(phone.quiz.now.named, phone.quiz.now.name))
    }

    @Test fun `the card of someone enrolled with a name only`() {
        show { QuizCardView(QuizCard.of(next(), null, "", START - 2 * DAY)!!, START - 2 * DAY, times, named = mapOf("r1" to "Bilal")) { opened += it } }
        see("Enrolled as Bilal, to just play", "Details")
        miss("Enroll for Quiz")
    }

    @Test fun `registering, with a wrong code first`() {
        runBlocking { phone.answer = { json(DauraJson.encodeToString(next())) }; phone.quiz.refresh() }
        val model = phone.model()
        var isDone = false
        show { RegisterScreen("r1", {}, {}, model) { isDone = true } }
        wait("Step 1 of 3")
        compose.onNodeWithText("Send me a code").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Your name in the quiz").performTextInput("Bilal")
        compose.onNodeWithContentDescription("Your email").performTextInput("bilal@example.com")
        phone.answer = { json("", 204) }
        compose.onNodeWithText("Send me a code").performScrollTo().performClick()
        wait("Step 2 of 3")
        see("bilal@example.com")
        compose.onNodeWithText("Confirm").assertIsNotEnabled()
        compose.onNodeWithContentDescription("6-digit code").performTextInput("999999")
        phone.answer = { json("""{"error":{"code":"bad_code","message":"That code is not right."}}""", 400) }
        compose.onNodeWithText("Confirm").performScrollTo().performClick()
        wait("That code is not right.")
        save("code")
        phone.answer = { json("""{"token":"t1","me":${DauraJson.encodeToString(me())}}""") }
        compose.onNodeWithText("Confirm").performScrollTo().performClick()
        compose.waitUntil(20_000) { idle(); isDone }
        assertEquals("t1", phone.quiz.now.token)
    }

    @Test fun `a parent's name and email are filled in, to change or to send`() {
        phone.account = FamilyAccount("a1", " Bilal@example.com ", "Bilal Made-Up")
        runBlocking { phone.answer = { json(DauraJson.encodeToString(next())) }; phone.quiz.refresh() }
        val model = phone.model()
        show { RegisterScreen("r1", {}, {}, model) {} }
        wait("Step 1 of 3")
        see("Bilal@example.com")
        miss("Made-Up") // other players see the name
        phone.answer = { json("", 204) }
        compose.onNodeWithText("Send me a code").performScrollTo().performClick()
        wait("Step 2 of 3")
        assertEquals("""{"email":"Bilal@example.com","device":"${phone.quiz.now.device}"}""", phone.requests.last().body!!.utf8())
        assertNull(phone.requests.last().headers["Authorization"])
    }

    @Test fun `what is not to be filled in`() {
        val names = listOf(null, "", "  ", "Abcdefghijklmnopqrstuvwxyz", "Maryam").map { name -> QuizParent { FamilyAccount("a1", null, name) }.name }
        assertEquals(listOf("", "", "", "", "Maryam"), names)
        assertEquals("", QuizParent { FamilyAccount("a1", "x1@privaterelay.appleid.com") }.email)
        assertEquals("", QuizParent { null }.email + QuizParent { null }.name)
    }

    private fun known(me: QuizMe) = runBlocking {
        phone.answer = { json(DauraJson.encodeToString(next())) }
        phone.quiz.refresh()
        phone.answer = { json("""{"token":"t1","me":${DauraJson.encodeToString(me(registered = false))}}""") }
        phone.quiz.register("r1", "Bilal", "bilal@example.com", "123456")
        phone.quiz.cancel("r1")
        phone.answer = { json(DauraJson.encodeToString(next(me = me))) }
        phone.quiz.refresh()
    }

    @Test fun `the card of an invitation opens the quiz`() {
        known(me(registered = false, invited = true))
        val model = phone.model()
        show { LearnCard(Modifier, { opened += it }, model) }
        wait("You’re invited to the prize round")
        see("Daura Live Quiz, ${times.coming(START, inSentence = true)}")
        miss("Not this time", "Change")
        save("card-invited")
        compose.onNodeWithText("Confirm your place").performClick()
        assertEquals(listOf<Any>(Routes.Quiz), opened)
    }

    @Test fun `invited, one tap confirms the place`() {
        known(me(registered = false, invited = true))
        val model = phone.model()
        phone.answer = { json(DauraJson.encodeToString(next(me = me(registered = false, invited = true)))) }
        show { QuizScreen({}, { opened += it }, model) }
        wait("You’re invited to the prize round")
        see("Daura Live Quiz, ${times.coming(START, inSentence = true)}", "Bilal", "bilal@example.com", "Not this time", "Just play", "You are approved about a minute after you confirm.")
        miss("Play for the prize")
        save("invited")
        compose.onNodeWithText("Change").performScrollTo().performClick()
        assertEquals(listOf<Any>(RegisterForQuiz("r1")), opened)
        val due = phone.clock.now() + MINUTE
        phone.answer = { json("""{"token":"t1","me":${DauraJson.encodeToString(me(invited = true, approvesAt = due))}}""") }
        compose.onNodeWithText("Confirm my place").performScrollTo().performClick()
        wait("You’re enrolled")
        see("Your prize place is confirmed in about a minute")
        assertEquals("""{"roundId":"r1","name":"Bilal","device":"${phone.quiz.now.device}","platform":"android"}""", phone.requests.last { it.body != null && it.body!!.size > 0 }.body!!.utf8())
    }

    @Test fun `invited, not this time`() {
        known(me(registered = false, invited = true))
        val model = phone.model()
        phone.answer = { json(DauraJson.encodeToString(next(me = me(registered = false, invited = true)))) }
        show { QuizScreen({}, { opened += it }, model) }
        wait("Not this time")
        compose.waitForIdle()
        val before = phone.requests.size
        compose.onNodeWithText("Not this time").performScrollTo().performClick()
        wait("Play for the prize")
        miss("Not this time")
        assertEquals(before, phone.requests.size)
    }

    @Test fun `enrolled, and waiting for an admin`() {
        known(me())
        val model = phone.model()
        show { QuizScreen({}, { opened += it }, model) }
        wait("You’re enrolled")
        see("Email confirmed", "If you win, we contact you at this address.", "Waiting for approval", "You are not in the prize round yet. An admin approves players before", "We email you when you are approved.", "Not approved? You still play every question and get your report card.", "Enrolled as")
        miss("about a minute")
        save("registered")
        phone.answer = { json(DauraJson.encodeToString(next(me = me(enrolled = true)))) }
        // The page asks by itself when it opens: that answer may come after this one.
        compose.waitUntil(20_000) { runBlocking { phone.quiz.refresh() }; idle(); has("Approved for the prize round") }
        see("You’re in the prize round", "You can win 1st, 2nd or 3rd place.")
        save("registered-approved")
    }

    @Test fun `invited, the usual way also says when the place comes`() {
        known(me(registered = false, invited = true))
        phone.quiz.decline("r1")
        val model = phone.model()
        show { QuizScreen({}, { opened += it }, model) }
        wait("How do you want to play?")
        see("Your email bilal@example.com is confirmed. If you win, we contact you there.", "You’re invited: you are approved about a minute after you confirm", "Enroll as Bilal")
        save("choose-invited")
    }

    @Test @Config(qualifiers = "w320dp-h568dp-320dpi")
    fun `on a small phone with large text the words and buttons fit`() {
        var page by mutableStateOf(0)
        phone.answer = { json(DauraJson.encodeToString(next())) }
        val model = phone.model()
        show(fontScale = 2f) { if (page == 0) QuizCardView(QuizCard.of(next(), null, "", START - 2 * DAY)!!, START - 2 * DAY, times) {} else QuizScreen({}, {}, model) }
        compose.onNodeWithText("Enroll for Quiz").assertIsDisplayed()
        save("card-small-large")
        page = 1
        wait("How do you want to play?")
        // The line is above the button: nobody gets to the button without passing it.
        val note = compose.onNodeWithText("Enrolling alone does not put you in the prize round.").performScrollTo().fetchSemanticsNode().boundsInRoot
        val button = compose.onNodeWithText("Enroll with email").performScrollTo().fetchSemanticsNode().boundsInRoot
        compose.onNodeWithText("Enrolling alone does not put you in the prize round.").performScrollTo()
        save("choose-small-large")
        assertTrue(compose.onNodeWithText("Enrolling alone does not put you in the prize round.").fetchSemanticsNode().boundsInRoot.bottom <= compose.onNodeWithText("Enroll with email").fetchSemanticsNode().boundsInRoot.top)
        assertTrue(note.height > 0 && button.height > 0)
    }

    @Test fun `nothing people read in the quiz says register, chosen or prize list`() {
        val texts = File("src/main/kotlin").walkTopDown().filter { it.extension == "kt" }.flatMap { file ->
            file.readLines().filterNot { it.trim().startsWith("//") || it.trim().startsWith("*") || it.trim().startsWith("/**") }.flatMap { line -> Regex("\"((?:[^\"\\\\]|\\\\.)*)\"").findAll(line).map { it.groupValues[1].replace(Regex("\\$\\{[^}]*\\}"), "") } }
        }.toList()
        assertTrue(texts.size > 300)
        // Names from the code inside a text are not read by anyone. The address of the server keeps its name.
        assertEquals(emptyList<String>(), texts.filter { Regex("regist|chosen|prize list|enrol(?!l)", RegexOption.IGNORE_CASE).containsMatchIn(it) && it != "v1/register" })
    }

    @Test fun `registered, with the prize place on its way and then there`() {
        known(me(invited = true, approvesAt = phone.clock.now() + MINUTE))
        val model = phone.model()
        show { QuizScreen({}, { opened += it }, model) }
        wait("You’re enrolled")
        see("Your prize place is confirmed in about a minute.", "Confirmed in about a minute. This page shows it by itself.")
        miss("Waiting for approval")
        save("registered-approving")
        // The minute is long over and there is no connection: the page does not say that an admin has yet to approve.
        phone.answer = { json("nonsense", 500) }
        phone.elapsed += HOUR; phone.wall += HOUR
        runBlocking { runCatching { phone.quiz.refresh() } }
        compose.waitForIdle()
        see("Your prize place is confirmed in about a minute.")
        miss("Waiting for approval")
        phone.answer = { json(DauraJson.encodeToString(next(me = me(enrolled = true, invited = true)).copy(serverTime = phone.clock.now()))) }
        compose.waitUntil(20_000) { runBlocking { phone.quiz.refresh() }; idle(); has("You’re in the prize round") }
        miss("about a minute")
    }

    @Test fun `the same email needs no new code for another name`() {
        known(me(registered = false, invited = true))
        val model = phone.model()
        var isDone = false
        show { RegisterScreen("r1", {}, {}, model) { isDone = true } }
        wait("Step 1 of 3")
        see("bilal@example.com")
        miss("Send me a code")
        phone.answer = { json("""{"token":"t1","me":${DauraJson.encodeToString(me(invited = true))}}""") }
        compose.onNode(hasText("Enroll") and hasClickAction()).performScrollTo().performClick()
        compose.waitUntil(20_000) { idle(); isDone }
        assertEquals("Bearer t1", phone.requests.last().headers["Authorization"])
    }

    // The round

    private val options = listOf("Two", "Three", "Five", "Seven").mapIndexed { index, text -> QuizOption("o$index", QuizText(text, listOf("دو", "تین", "پانچ", "سات")[index], text)) }
    private fun question(choice: String? = null, isSent: Boolean = false, isLate: Boolean = false, isClosed: Boolean = false, seconds: Int = 20, gone: Long = 1_000) = LiveQuestion(
        1, 5, QuizText("A made-up question?", "ایک فرضی سوال؟", "Ek farzi sawal?"), options, phone.clock.now() - gone, phone.clock.now() - gone + seconds * 1_000L, choice, isSent, isLate, isClosed,
    )
    private fun state(stage: Stage, question: LiveQuestion? = null, connected: Boolean = true, problem: LiveState.Problem? = null) =
        LiveState("r1", stage, connected, phone.clock.now() + 30_000, 128, 5, listOf("en", "ur", "roman"), "Bilal", question = question, problem = problem)
    @Composable private fun Live(state: LiveState, language: SalahLanguage = SalahLanguage.English) =
        LivePage(state, round("joining"), "Daura Live Quiz", allowed(state.languages), LanguageWish(language), phone.clock, { opened += "back" }, { opened += "next" }, { opened += "again" }, { opened += it }) { index, option -> chosen += index to option }

    @Test fun `the waiting room of a prize player`() {
        var state by mutableStateOf(state(Stage.Waiting))
        show { Live(state) }
        miss("prize round")
        state = state.copy(enrolled = true)
        see("You’re in, Bilal", "You’re in the prize round")
        save("waiting-prize")
    }

    @Test fun `the waiting room of someone enrolled and not approved`() {
        show { Live(state(Stage.Waiting).copy(registered = true)) }
        see("You are not in the prize round this time. You play every question.")
        miss("You’re in the prize round")
    }

    @Test fun `the waiting room`() {
        show { Live(state(Stage.Waiting)) }
        see("Daura Live Quiz starts in", "0:30", "You’re in, Bilal", "128 players have joined", "20 seconds for each of the 5 questions", "The right answers and your points come at the end", "Roman Urdu")
        compose.onNodeWithText("Roman Urdu").performScrollTo().performClick()
        assertEquals(listOf<Any>(SalahLanguage.Roman), opened)
        assertEquals(1, said("Starts in 30 seconds").coerceAtMost(1))
        save("waiting")
    }

    @Test fun `the waiting room of someone who joined late`() {
        var state by mutableStateOf(state(Stage.Waiting).copy(first = 2, firstOpensAt = phone.clock.now() + 8_000, registered = true))
        show { Live(state) }
        see("Your first question opens in", "0:08", "You joined late, so you play the 3 questions that are left: 3 to 5", "20 seconds for each of the 3 questions", "You are not in the prize round this time.")
        miss("starts in", "every question")
        save("waiting-late")
        state = state.copy(first = 4)
        see("You joined late, so you play the last question", "20 seconds for the question")
    }

    private val telling = listOf("right", "Right", "wrong", "Wrong", "point", "in 2")

    @Test fun `a question stays the same page to its end`() {
        var state by mutableStateOf(state(Stage.Question, question()))
        show { Live(state) }
        see("Question 2 of 5", "A made-up question?", "You can change your answer until time is up.", "Leave")
        miss(*telling.toTypedArray(), "Loading the next question")
        compose.onNodeWithText("Five").assertIsEnabled().performClick()
        assertEquals(listOf(1 to "o2"), chosen)
        fun top() = compose.onNodeWithText("Five").fetchSemanticsNode().boundsInRoot.top
        val before = top()

        state = state(Stage.Question, question(choice = "o2"))
        see("Sending…")
        // Another answer can still be chosen, until the time is up.
        for (option in options) compose.onNodeWithText(option.text.en).run { if (option.id == "o2") assertIsNotEnabled() else assertIsEnabled() }
        state = state(Stage.Question, question(choice = "o2", isSent = true))
        see("Answer sent. You can still change it.")
        val other = options.first { it.id != "o2" }
        compose.onNodeWithText(other.text.en).performClick()
        assertEquals(listOf(1 to "o2", 1 to other.id), chosen)
        assertEquals(before, top())
        assertEquals("the timer runs on", 1, said("19 seconds left"))
        compose.onNode(hasText("Five") and hasStateDescription("Your answer")).assertIsDisplayed()
        save("sent")

        state = state(Stage.Question, question(choice = "o2", isSent = true, isClosed = true, gone = 20_600))
        // The pause: that the answer is in, and that the next question is coming. Nothing of right or wrong.
        see("Answer submitted", "Loading the next question")
        for (option in options) compose.onNodeWithText(option.text.en).assertIsNotEnabled()
        miss("wrong", "Wrong", "Right", "point", "in 2", "You missed this one", "Answer sent")
        assertEquals(1, said("0 seconds left"))
        assertEquals(before, top())
        save("pause")
        state = state(Stage.Question, question(choice = "o2", isSent = true, isClosed = true, gone = 20_600).copy(index = 4))
        see("Answer submitted", "Working out the results")
        miss("Loading the next question")
    }

    @Test fun `a missed question, closed by its own time`() {
        var state by mutableStateOf(state(Stage.Question, question(gone = 20_000)))
        show { Live(state) }
        // The server has not said "closed" yet.
        see("You missed this one", "No worries, the quiz is still on. Get ready for the next one.", "Loading the next question")
        miss(*telling.toTypedArray(), "Answer submitted")
        for (option in options) compose.onNodeWithText(option.text.en).assertIsNotEnabled()
        save("missed")
        // Tapped, but the server did not take it any more: a miss as well.
        state = state(Stage.Question, question(choice = "o2", isLate = true, isClosed = true, gone = 20_600))
        see("You missed this one")
        miss(*telling.toTypedArray(), "Answer submitted")
        state = state(Stage.Question, question(isClosed = true, gone = 20_600).copy(index = 4))
        see("You missed this one", "No worries. Your results are on their way.", "Working out the results")
    }

    @Test fun `the timer goes by the question's own times`() {
        var state by mutableStateOf(state(Stage.Question, question(seconds = 10, gone = 0)))
        show { Live(state) }
        assertEquals(1, said("10 seconds left").coerceAtMost(1))
        state = state(Stage.Question, question(seconds = 20, gone = 0))
        compose.waitForIdle()
        assertEquals(1, said("20 seconds left"))
        state = state(Stage.Question, question(choice = "o1", isSent = true, seconds = 10, gone = 4_000))
        compose.waitForIdle()
        assertEquals("after an early answer too", 1, said("6 seconds left"))
    }

    @Test fun `Leave asks first`() {
        show { Live(state(Stage.Question, question())) }
        compose.onNodeWithText("Leave").performClick()
        see("Leave the quiz?")
        compose.onNodeWithText("Stay").performClick()
        assertEquals(emptyList<Any>(), opened)
    }

    @Test fun `one, two and three languages`() {
        var names by mutableStateOf(listOf("en"))
        val picked = mutableListOf<SalahLanguage>()
        show { LanguageCard(allowed(names), LanguageWish(SalahLanguage.Urdu)) { picked += it } }
        see("Quiz language: English")
        miss("Roman Urdu", "will be in this language")
        assertEquals(0, compose.onAllNodes(androidx.compose.ui.test.isSelectable()).fetchSemanticsNodes().size)
        names = listOf("en", "roman")
        compose.onNodeWithText("English").assertIsSelected()
        assertEquals(2, compose.onAllNodes(androidx.compose.ui.test.isSelectable()).fetchSemanticsNodes().size)
        names = listOf("en", "ur", "roman")
        compose.onNodeWithContentDescription("Urdu").assertIsSelected()
        compose.onNodeWithText("Roman Urdu").performClick()
        assertEquals(listOf(SalahLanguage.Roman), picked)
        save("languages")
    }

    @Test fun `each language is the one the question shows in`() {
        var language by mutableStateOf(SalahLanguage.English)
        show { Live(state(Stage.Question, question()), language) }
        see("A made-up question?")
        language = SalahLanguage.Roman
        see("Ek farzi sawal?", "Question 2 of 5")
        language = SalahLanguage.Urdu
        see("ایک فرضی سوال؟", "You can change your answer until time is up.")
    }

    @Test fun `the player's language is not in this quiz, said once`() {
        phone.answer = { json(DauraJson.encodeToString(next(round().copy(languages = listOf("en"))))) }
        runBlocking { phone.quiz.refresh() }
        phone.quiz.speak(SalahLanguage.Urdu)
        var isOpen by mutableStateOf(true)
        val model = phone.model()
        show { if (isOpen) QuizScreen({}, {}, model) }
        wait("This quiz is in English.")
        isOpen = false
        compose.waitForIdle()
        isOpen = true
        wait("How do you want to play?")
        miss("This quiz is in English.")
    }

    @Test fun `no quiz is planned, and one can still delete the email`() {
        phone.answer = { json(DauraJson.encodeToString(next(round = null, me = me(registered = false), last = "r0"))) }
        runBlocking { phone.quiz.refresh() }
        val model = phone.model()
        show { QuizScreen({}, { opened += it }, model) }
        wait("The next date will be announced here")
        see("Last quiz", "See who won", "All my quizzes and certificates", "Delete my enrollment")
        compose.onNodeWithText("See who won").performScrollTo().performClick()
        compose.onNodeWithText("All my quizzes and certificates").performScrollTo().performClick()
        assertEquals(listOf(QuizResult("r0", isEarlier = true), MyQuizzes), opened)
        miss("Enroll with", "Friday", "week")
        save("unplanned")
    }

    @Test fun `the latest quiz and all of them on one card`() {
        val b = PlayedQuiz("b", startsAt = START, right = 4, total = 5)
        val played = listOf(b, PlayedQuiz("a", startsAt = START - DAY))
        assertEquals("not played", LatestQuiz("c", START + 1), LatestQuiz.of(LatestQuiz("c", START + 1), played))
        for (last in listOf(null, LatestQuiz("b", 0), LatestQuiz("old", 1))) assertEquals(LatestQuiz("b", START, "4 of 5 right"), LatestQuiz.of(last, played))
        assertNull(LatestQuiz.of(null, emptyList()))
        var latest by mutableStateOf(LatestQuiz.of(null, played))
        var one by mutableStateOf<Certificate?>(certificate(round = "b"))
        show { Column(Modifier.padding(16.dp)) { MineCard(latest, one) { opened += it } } }
        see("Your last quiz", "January 2027", "4 of 5 right", "Certificate ready", "All my quizzes and certificates")
        save("mine-card")
        one = certificate(round = "b", state = "waiting")
        see("Certificate waiting for approval")
        latest = null
        one = null
        see("My quizzes and certificates")
        miss("All my", "last quiz", "Certificate waiting")
    }

    @Test fun `the card without a date`() {
        var card by mutableStateOf<QuizCard>(QuizCard.Unplanned("Daura Live Quiz", "r0"))
        show { QuizCardView(card, START, times) { opened += it } }
        see("Daura Live Quiz", "The next date will be announced here")
        miss("Enroll", "See the last results")
        compose.onNodeWithText("Open the quiz").performClick()
        assertEquals(listOf<Any>(Routes.Quiz), opened)
        card = QuizCard.Results("Daura Live Quiz", "r0", null)
        see("The quiz is over", "The results are out")
        compose.onNodeWithText("See who won").performClick()
        assertEquals(QuizResult("r0"), opened.last())
        card = QuizCard.Results("Daura Live Quiz", "r0", START + DAY)
        see("Next one:")
        card = QuizCard.Between("Daura Live Quiz", QuizCard.Between.Why.Running, null, false)
        see("Quiz is on", "Joining has closed", "Details")
        miss("Enroll")
        card = QuizCard.Between("Daura Live Quiz", QuizCard.Between.Why.Cancelled, null, false)
        see("This quiz is cancelled", "The next date will be announced here")
        card = QuizCard.Return("Daura Live Quiz", round("running"))
        see("Return")
        miss("point")
    }

    @Test fun `the answers do not move when the connection goes`() {
        var state by mutableStateOf(state(Stage.Question, question()))
        show { Live(state) }
        miss("Connection lost")
        fun top() = compose.onNodeWithText("Five").fetchSemanticsNode().boundsInRoot
        val before = top()
        state = state(Stage.Question, question(), connected = false)
        see("Connection lost. Coming back…")
        assertEquals(before, top())
        state = state(Stage.Question, question(choice = "o1"), connected = false)
        see("Sending…")
    }

    @Test fun `in Urdu from the right, dark and large`() {
        show(dark = true, fontScale = 1.4f) { Live(state(Stage.Question, question()), SalahLanguage.Urdu) }
        see("ایک فرضی سوال؟", "پانچ")
        miss("از")
        save("question-urdu")
        assertEquals(1, said("Question 2 of 5"))
        val number = compose.onNodeWithContentDescription("Question 2 of 5").fetchSemanticsNode().boundsInRoot
        val leave = compose.onNodeWithText("Leave").fetchSemanticsNode().boundsInRoot
        assertTrue(number.left > leave.left)
        // The word is on the right of the number, and the number is not turned round.
        val word = compose.onAllNodesWithText("سوال", substring = true, useUnmergedTree = true).fetchSemanticsNodes().minBy { it.boundsInRoot.top }.boundsInRoot
        val digits = compose.onNodeWithText("2/5", substring = true, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertTrue("$word $digits", word.left >= digits.right)
        save("question-ur-dark-large")
    }

    @Test fun `in Urdu the seconds are in ordinary digits, in the centre of the top line`() {
        show { Live(state(Stage.Question, question()), SalahLanguage.Urdu) }
        val screen = compose.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().boundsInRoot
        val seconds = compose.onNodeWithContentDescription("19 seconds left").fetchSemanticsNode()
        assertEquals(screen.center.x, seconds.boundsInRoot.center.x, 2f)
        val number = compose.onNodeWithContentDescription("Question 2 of 5").fetchSemanticsNode().boundsInRoot
        val leave = compose.onNodeWithText("Leave").fetchSemanticsNode().boundsInRoot
        assertTrue(leave.right < seconds.boundsInRoot.left && seconds.boundsInRoot.right < number.left)
        assertTrue(seconds.boundsInRoot.top < number.bottom && seconds.boundsInRoot.bottom > number.top)
        save("question-urdu-centre")
    }

    @Test @Config(qualifiers = "w320dp-h568dp-320dpi")
    fun `the Urdu counter of 25 questions fits a small phone with large text, beside Leave`() {
        show(fontScale = 2f) { Live(state(Stage.Question, question().copy(index = 24, total = 25)), SalahLanguage.Urdu) }
        val screen = compose.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().boundsInRoot
        val word = compose.onAllNodesWithText("سوال", substring = true, useUnmergedTree = true).fetchSemanticsNodes().minBy { it.boundsInRoot.top }
        val digits = compose.onNodeWithText("25/25", substring = true, useUnmergedTree = true).fetchSemanticsNode()
        val leave = compose.onNodeWithText("Leave").fetchSemanticsNode().boundsInRoot
        assertTrue(word.boundsInRoot.right <= screen.right && digits.boundsInRoot.left >= 0f && word.boundsInRoot.left >= digits.boundsInRoot.right)
        // One line each, whole, and not over the button.
        assertEquals(digits.size.width.toFloat(), digits.boundsInRoot.width, 1f)
        assertTrue("$leave ${digits.boundsInRoot}", leave.right <= digits.boundsInRoot.left || leave.bottom <= digits.boundsInRoot.top || leave.top >= digits.boundsInRoot.bottom)
        assertEquals(1, said("Question 25 of 25"))
        save("question-urdu-25-small")
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-land-420dpi")
    fun `on its side all four answers are seen at once`() {
        show { Live(state(Stage.Question, question()), SalahLanguage.Urdu) }
        save("question-land")
        val screen = compose.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().boundsInRoot
        for (text in options.map { it.text.ur } + "ایک فرضی سوال؟") compose.onNodeWithText(text, substring = true).fetchSemanticsNode().let { node ->
            // Whole, and not cut off by the edge of what scrolls.
            assertEquals(text, node.size.height.toFloat(), node.boundsInRoot.height, 1f)
            assertTrue(text, node.boundsInRoot.bottom <= screen.bottom)
        }
    }

    @Test fun `TalkBack hears the time twice and no more`() {
        fun at(seconds: Int, choice: String? = null) = state(Stage.Question, question(choice).copy(closesAt = phone.clock.now() + seconds * 1_000L))
        var state by mutableStateOf(at(19))
        show { Live(state) }
        val live = SemanticsMatcher("said by itself") { it.config.contains(SemanticsProperties.LiveRegion) }
        fun heard(choice: String?) = (19 downTo 0).flatMap { seconds ->
            state = at(seconds, choice)
            compose.waitForIdle()
            compose.onAllNodes(live, useUnmergedTree = true).fetchSemanticsNodes().flatMap { it.config.getOrElse(SemanticsProperties.ContentDescription) { emptyList() } }
        }.distinct()
        assertEquals(listOf("10 seconds left", "5 seconds left"), heard(null))
        assertEquals("answered, there is no hurry", emptyList<String>(), heard("o1"))
    }

    @Test fun `not let in, and why`() {
        var state by mutableStateOf(state(Stage.Refused, problem = LiveState.Problem("full", "")))
        show { Live(state) }
        see("The quiz is full")
        state = state(Stage.Refused, problem = LiveState.Problem("closed", ""))
        see("Joining has closed")
        compose.onNodeWithText("About the quiz").performClick()
        state = state(Stage.Cancelled)
        see("This quiz is cancelled")
        state = state(Stage.Refused, problem = LiveState.Problem("bad_name", "Choose another name."))
        see("Choose another name.")
        assertEquals(listOf<Any>("next"), opened)
    }

    // After it

    private fun results(me: QuizResults.Mine?) = QuizResults(
        "r1", "Daura Live Quiz", START, 5, listOf(QuizResults.Winner(1, "Maryam", 50), QuizResults.Winner(2, "Yusuf", 40), QuizResults.Winner(3, "Aisha", 40)), me,
        listOf(QuizResults.Reviewed(0, QuizText("A made-up question?"), options, "o2", "o0", 2, null), QuizResults.Reviewed(1, QuizText("Another?"), options, "o1", null, 3, null)),
    )
    @Composable private fun Results(me: QuizResults.Mine?) =
        ResultsPage(PaddingValues(), results(me), hasToken = me?.registered == true, times, { opened += "review" }, { opened += "report" })

    private fun won(place: Int?, points: Int = 50) = results(QuizResults.Mine("Bilal", registered = true, enrolled = true, points = points, right = 5, total = 5, place = place))

    @Test fun `the first three get a page of their own`() {
        assertEquals(listOf(1, 2, 3, null, null, null, null), listOf(won(1), won(2), won(3), won(4), won(null), won(1, points = 0), results(null)).map { it.winnerPlace })
        var place by mutableStateOf(1)
        show { WinnerScreen(place, { opened += "back" }) { opened += "results" } }
        see("Masha’Allah!", "You came 1st")
        save("winner-1")
        compose.onNodeWithText("See the results").performClick()
        compose.onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf<Any>("results", "back"), opened)
        place = 2
        see("You came 2nd")
        save("winner-2")
    }

    @Test fun `the page for a winner with large text`() {
        show(fontScale = 2f) { WinnerScreen(3, {}) {} }
        save("winner-large")
        compose.onNodeWithText("See the results").performScrollTo().assertIsDisplayed()
    }

    @Test fun `a winner is celebrated once, and not for an older quiz`() {
        phone.answer = { if ("results" in it.target) json(Json.encodeToString(QuizResults.serializer(), won(1))) else json("{}", 404) }
        fun open(isEarlier: Boolean = false) = phone.model().also { model -> model.loadResults("r1", isEarlier); compose.waitUntil(10_000) { idle(); model.results.value != null && model.busy == null } }
        assertEquals("an older one from the list", null, open(isEarlier = true).winner)
        val model = open()
        assertEquals(1, model.winner)
        model.celebrated()
        assertEquals(null, model.winner)
        assertEquals("opened again", null, open().winner)
    }

    @Test fun `results for everyone who played`() {
        var me by mutableStateOf<QuizResults.Mine?>(QuizResults.Mine("Bilal", registered = true, enrolled = true, points = 30, right = 3, total = 5, averageMs = 6_400, place = 5))
        show { Results(me) }
        see("Maryam", "Yusuf", "Aisha", "5th place", "3 of 5", "wrong", "missed", "Report a winner’s name")
        miss("Prize rules", "My quizzes and certificates") // on the quiz screen
        save("results")
        me = QuizResults.Mine("Bilal", registered = true, points = 30, right = 3, total = 5)
        see("30 points", "enrolled but not approved")
        miss("place of", "5th place")
        me = QuizResults.Mine("Omar", points = 30, right = 3, total = 5)
        see("You joined just to play")
        miss("You joined at")
        me = QuizResults.Mine("Omar", points = 20, right = 2, total = 3, first = 2)
        see("You joined at question 3: 2 of 3 right")
        me = null
        see("Maryam")
        miss("Your report card")
        compose.onNodeWithText("See all answers").performScrollTo().performClick()
        assertEquals(listOf<Any>("review"), opened)
        // Only somebody who played has a report to send.
        miss("Share report card")
    }

    @Test fun `the report card has Share report card, which is busy while the file is made`() {
        var sharing by mutableStateOf<Sharing?>(null)
        show { ResultsPage(PaddingValues(), results(QuizResults.Mine("Bilal", points = 30, right = 3, total = 5)), false, times, {}, {}, sharing) { opened += "pdf" } }
        compose.onNodeWithText("Share report card").performScrollTo().performClick()
        assertEquals(listOf<Any>("pdf"), opened)
        save("results-share")
        sharing = Sharing.Report
        compose.onNodeWithText("Making the PDF…").assertIsNotEnabled()
    }

    @Test fun `my quizzes, each with its results and its certificate`() {
        phone.answer = { json("""{"error":{"code":"unauthorized","message":"No."}}""", 401) }
        val kept = QuizState("d", played = listOf(KeptQuiz(PlayedQuiz("r1", "Daura Live Quiz", START, 40, 4, 5, 2), false), KeptQuiz(PlayedQuiz("r0", "An earlier quiz", START - 7 * DAY, 10, 1, 5), false)),
            certificates = listOf(KeptCertificate(certificate(round = "r1", state = "waiting"), "k1"), KeptCertificate(certificate("course", null, "r9"), "k9")))
        phone.memory.write(DauraJson.encodeToString(kept))
        runBlocking { phone.quiz.load() }
        val model = phone.model()
        show { MyQuizzesScreen({}, { opened += it }, model) }
        wait("4 of 5 right · 2nd place")
        see("January 2027", "An earlier quiz", "1 of 5 right", "Certificate: waiting for approval", "Course completion", "Quizzes for an email")
        save("mine")
        compose.onNodeWithText("Certificate").performScrollTo().performClick()
        compose.onNodeWithText("An earlier quiz").performScrollTo().performClick()
        assertEquals(listOf<Any>(ShowCertificate("r9"), QuizResult("r0", isEarlier = true)), opened)
    }

    @Test fun `the certificate on the results`() {
        var one by mutableStateOf(certificate("both", "1", fixed = false))
        show { ResultsPage(PaddingValues(), results(QuizResults.Mine("Bilal", registered = true, enrolled = true, points = 50, right = 5, total = 5, place = 1)), true, times, {}, {}, certificate = one, onCertificate = { opened += "certificate" }, onShareCertificate = { opened += "share" }) }
        see("Your certificate", "Check name and share", "Share report card")
        miss("Share certificate")
        assertTrue("the certificate comes first", compose.onNodeWithText("Your certificate").getUnclippedBoundsInRoot().top < compose.onNodeWithText("Your report card").getUnclippedBoundsInRoot().top)
        compose.onNodeWithText("Your certificate").performScrollTo().performClick()
        compose.onNodeWithText("Check name and share").performScrollTo().performClick()
        assertEquals(listOf<Any>("certificate", "certificate"), opened)
        one = one.copy(nameFixed = true)
        compose.onNodeWithText("Share certificate").performScrollTo().performClick()
        assertEquals("share", opened.last())
        save("results-certificate")
        one = one.copy(state = "waiting")
        see("Waiting for approval")
        miss("Share certificate", "Check name and share")
    }

    @Test fun `the name is confirmed before the certificate can be shared`() {
        var one by mutableStateOf(certificate("both", "1", fixed = false, state = "waiting"))
        show { CertificatePage(PaddingValues(), one, false, null, { opened += it }) { opened += "pdf" } }
        see("Waiting for approval", "Check your name", "you cannot change it")
        miss("Share PDF")
        compose.onNodeWithText("Confirm my name").performScrollTo().performClick()
        one = one.copy(nameFixed = true)
        see("Waiting for approval")
        miss("Share PDF", "Confirm my name")
        one = one.copy(state = "ready")
        compose.onNodeWithText("Share PDF").performScrollTo().performClick()
        assertEquals(listOf<Any>("Yusuf Sample", "pdf"), opened)
        save("certificate")
    }

    @Test fun `my quizzes ask for the email first`() {
        val model = phone.model()
        phone.answer = { json("{}") }
        show { MyQuizzesScreen({}, {}, model) }
        wait("Find your quizzes")
        save("mine-email")
        compose.onNodeWithContentDescription("Your email").performTextInput("a@example.com")
        compose.onNodeWithText("Send me a code").performScrollTo().performClick()
        wait("We sent a 6-digit code to a@example.com")
    }

    @Test @Config(qualifiers = "w1280dp-h800dp-land-240dpi")
    fun `Share report card on a tablet`() {
        show { ResultsPage(PaddingValues(), results(QuizResults.Mine("Bilal", registered = true, enrolled = true, points = 30, right = 3, total = 5, averageMs = 6_400, place = 5)), true, times, {}, {}) { opened += "pdf" } }
        compose.onNodeWithText("Share report card").performScrollTo().performClick()
        assertEquals(listOf<Any>("pdf"), opened)
        save("results-share-tablet")
    }

    @Test @Config(qualifiers = "w320dp-h568dp-320dpi")
    fun `Share report card on a small phone with large text`() {
        show(fontScale = 2f) { ResultsPage(PaddingValues(), results(QuizResults.Mine("Bilal", points = 30, right = 3, total = 5)), false, times, {}, {}) { opened += "pdf" } }
        compose.onNodeWithText("Share report card").performScrollTo().performClick()
        assertEquals(listOf<Any>("pdf"), opened)
        save("results-share-small")
    }

    @Test fun `no winners, and why`() {
        var players by mutableStateOf(0)
        show { ResultsPage(PaddingValues(), results(null).copy(winners = emptyList(), prizePlayers = players), false, times, {}, {}) }
        see("There were no prize players in this quiz.")
        miss("Report a winner")
        players = 1
        see("Nobody won this time: no prize player had a right answer.")
        miss("no prize players")
    }

    @Test fun `spots left by the prize players show others, marked as just playing`() {
        var winners by mutableStateOf(listOf(QuizResults.Winner(1, "Maryam", 20), QuizResults.Winner(2, "Omar", 40, prize = false), QuizResults.Winner(3, "Sara", 30, prize = false)))
        show { ResultsPage(PaddingValues(), results(null).copy(winners = winners, prizePlayers = 1), false, times, {}, {}) }
        see("Winners", "Maryam", "Omar", "Sara", "Report a winner’s name")
        assertEquals(2, compose.onAllNodesWithText("Just playing").fetchSemanticsNodes().size)
        miss("Top players", "Nobody won")
        save("results-filled")
        // No prize player had a point: nobody won, and the best of the others are shown.
        winners = winners.drop(1)
        see("Top players", "Nobody won this time: no prize player had a right answer.", "Omar", "Sara")
        miss("Winners", "Maryam")
        // An older server says nothing, and then everyone shown is a winner.
        assertTrue(DauraJson.decodeFromString<QuizResults.Winner>("""{"place":1,"name":"Maryam","points":20}""").prize)
    }

    @Test fun `nobody takes a place with 0 points`() {
        val me = QuizResults.Mine("Bilal", registered = true, enrolled = true, points = 0, right = 0, total = 5, place = 1)
        show { ResultsPage(PaddingValues(), results(me).copy(winners = listOf(QuizResults.Winner(1, "Maryam", 0)), prizePlayers = 1), true, times, {}, {}) }
        see("Nobody won this time", "0 points", "Thank you for playing, Bilal")
        miss("1st", "Maryam", "Well played", "in the prize round", "Report a winner")
    }

    @Test fun `results that are refused lead back to the plain card`() {
        phone.answer = { json(DauraJson.encodeToString(next(round = null, last = "r0"))) }
        runBlocking { phone.quiz.refresh(); phone.quiz.joined("r0", "old") }
        phone.settings.remove(com.mujassir.daura.core.data.settings.setting("quiz.results.seen", ""))
        assertTrue(QuizCard.of(phone.quiz.now.next, "r0", "", START - DAY) is QuizCard.Results)
        phone.answer = { if (it.url.encodedPath.endsWith("results")) json("""{"error":{"code":"unauthorized","message":"No."}}""", 401) else json(DauraJson.encodeToString(next(round = null, last = "r0"))) }
        val model = phone.model()
        var isBack = false
        show { ResultsScreen("r0", { isBack = true }, {}, model) }
        compose.waitUntil(20_000) { idle(); isBack }
        miss("could not be loaded")
        assertEquals(QuizCard.Unplanned("Daura Live Quiz"), QuizCard.of(phone.quiz.now.next, phone.quiz.now.joined, "", START - DAY))
    }

    @Test fun `every question once more`() {
        val book = runBlocking { phone.books.salah() }
        show { ReviewPage(PaddingValues(), results(QuizResults.Mine("Bilal", total = 2)), "device", book, SalahLanguage.English) { opened += it } }
        see("A made-up question?", "Right answer", "Your answer", "Wrong", "Missed")
        compose.onNodeWithText("Chapter 2", substring = true).performClick()
        assertEquals(1, opened.size)
        save("review")
    }

    @Test fun `each of the 11 chapters has its name and its link, in Urdu too, and a lesson opens the lesson`() {
        val book = runBlocking { phone.books.salah() }
        val lesson = book.topics.first { it.chapter == 6 }.id
        val all = results(QuizResults.Mine("Bilal", total = 12)).copy(review = (1..11).map { QuizResults.Reviewed(it - 1, QuizText("Made-up $it?", "نمونہ $it؟"), options, "o1", "o1", it, null) } +
            QuizResults.Reviewed(11, QuizText("With a lesson?", "سبق؟"), options, "o1", null, 6, lesson) + QuizResults.Reviewed(12, QuizText("A lesson this app lacks?"), options, "o1", null, 9, "no-such-lesson"))
        var language by mutableStateOf(SalahLanguage.English)
        show { ReviewPage(PaddingValues(), all, "device", book, language) { opened += it } }
        for (pass in SalahLanguage.entries) {
            language = pass
            opened.clear()
            for (index in 0..12) {
                compose.onNode(hasScrollToIndexAction()).performScrollToIndex(index)
                compose.onNodeWithText("Chapter ${if (index < 11) index + 1 else if (index == 11) 6 else 9}: ", substring = true).performClick()
            }
            assertEquals("$pass", (1..11).map { Routes.SalahChapter(it) } + Routes.SalahLesson(lesson) + Routes.SalahChapter(9), opened)
        }
    }

    // The demo

    @Test fun `the demo says what it is before it starts`() {
        show { DemoIntro(PaddingValues(), allowed(QuizDemo.LANGUAGES), LanguageWish(SalahLanguage.English), { opened += it }) { opened += "start" } }
        see("Try the quiz", "3 practice questions, 15 seconds each. Nothing is saved.", "These questions are never in the real quiz", "Quiz language")
        compose.onNodeWithText("Start").performScrollTo().performClick()
        assertEquals(listOf<Any>("start"), opened)
        save("demo")
    }

    @Test fun `the demo counts down to its first question`() {
        val demo = QuizDemo.start(1_000, "device")
        show { DemoPlay(demo.state, SalahLanguage.English, { 3_500L }, { opened += "leave" }) { index, option -> chosen += index to option } }
        see("The demo starts in", "3 questions, 15 seconds each")
        assertEquals(1, said("Starts in 3 seconds"))
        compose.onNodeWithText("Leave").performClick()
        assertEquals(listOf<Any>("leave"), opened)
        save("demo-countdown")
    }

    @Test fun `a question of the demo is marked as one`() {
        val demo = QuizDemo.start(1_000, "device").pass(6_000)
        show { DemoPlay(demo.state, SalahLanguage.English, { 7_000L }, { opened += "leave" }) { index, option -> chosen += index to option } }
        see("Question 1 of 3", "Demo", "How many prayers are obligatory each day?", "You can change your answer until time is up.")
        miss("Connection lost")
        compose.onNodeWithText("Five").performScrollTo().performClick()
        assertEquals(listOf(0 to "c"), chosen)
        save("demo-question")
    }

    @Test fun `a question of a round is not marked as a demo`() {
        show { Live(state(Stage.Question, question())) }
        see("Question 2 of 5")
        miss("Demo")
    }

    @Test fun `the demo ends with its answers and no winners`() {
        val played = QuizDemo.start(1_000, "device").pass(6_000).choose(0, "c", 7_000).pass(100_000)
        show { DemoResult(PaddingValues(), played.results, played.device, SalahLanguage.English, { opened += "again" }) { opened += "done" } }
        see("1 of 3 right", "This was a demo. Nothing was saved.", "Your answer, right")
        miss("Chapter", "place")
        save("demo-result")
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(4)
        see("Missed")
        compose.onNodeWithText("Play again").performClick()
        compose.onNodeWithText("Done").performClick()
        assertEquals(listOf<Any>("again", "done"), opened)
    }
}
