package com.mujassir.daura.feature.quiz

import android.app.Application
import com.mujassir.daura.core.content.prayer.SalahBook
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.design.ArabicFont
import com.mujassir.daura.core.media.Reports
import java.io.File
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The results as a PDF to send. With DAURA_PAGES set, each is saved there as a picture to look at. All questions are made up. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class)
class QuizReportTest {
    private val phone = Phone()
    private val zone = ZoneId.of("UTC")
    private val times = QuizTimes(Locale.UK, false, zone) { START }
    private val book: SalahBook = runBlocking { phone.books.salah() }
    @After fun close() = phone.close()

    private val answers = listOf("Two" to "دو", "Three" to "تین", "Five" to "پانچ", "Seven" to "سات")
    private fun options(question: Int) = answers.mapIndexed { index, (en, ur) -> QuizOption("o$index", QuizText("$en, for made-up question ${question + 1}", "سوال ${question + 1} کا جواب: $ur", "$en, sawal ${question + 1}")) }
    /** The player's answers go round: right, wrong, missed. */
    private fun review(count: Int) = List(count) { index ->
        val text = QuizText("Made-up question ${index + 1}: which of these numbers is the one that this test wants?", "نمونہ سوال ${index + 1}: ان میں سے کون سا عدد درست ہے؟", "Namoona sawal ${index + 1}: in mein se kaun sa adad durust hai?")
        QuizResults.Reviewed(index, text, options(index), "o1", when (index % 3) { 0 -> "o1"; 1 -> "o3"; else -> null }, 1 + index % 11, null)
    }
    private fun results(me: QuizResults.Mine?, count: Int = 5) = QuizResults(
        "r1", "Daura Live Quiz", START, count, listOf(QuizResults.Winner(1, "Maryam", 50), QuizResults.Winner(2, "Yusuf", 40)), me, review(count), prizePlayers = 42, languages = listOf("en", "ur", "roman"),
    )
    private val bilal = QuizResults.Mine("Bilal", registered = true, enrolled = true, points = 20, right = 2, total = 5, averageMs = 6_400, place = 5)
    private fun report(results: QuizResults, language: SalahLanguage = SalahLanguage.English, book: SalahBook? = this.book) =
        QuizReport(phone.context, results, "device", book, language, times, ArabicFont.IndoPak, zone)
    private fun QuizReport.saved(name: String) = apply { blocks(); System.getenv("DAURA_PAGES")?.let { runBlocking { picture(File(it), "quiz-pdf-$name") } } }
    private fun QuizReport.all() = said.apply { if (isEmpty()) blocks() }

    @Test fun `the name is on top, then the quiz with its date, the place and the score`() {
        val said = report(results(bilal)).saved("english").all()
        assertEquals(listOf("Bilal", "Daura Live Quiz"), said.take(2))
        assertTrue(said[2], said[2] == "Friday, 8 January 2027, 9:00 pm" || said[2] == "Friday 8 January 2027, 9:00 pm")
        assertEquals("5th place of 42 players in the prize round", said[3])
        assertEquals(listOf("20", "points", "2 of 5", "right", "2", "wrong", "1", "missed", "6.4 s", "average time"), said.subList(4, 14))
    }

    @Test fun `every question has its answers, the right one and the player's own in words, and the chapter`() {
        val said = report(results(bilal)).all()
        for (number in 1..5) assertTrue("question $number", "Question $number" in said && said.any { it.startsWith("Made-up question $number:") } && said.count { it.endsWith("for made-up question $number") } == 4)
        assertEquals(2, said.count { it == "Your answer, right" })
        assertEquals(3, said.count { it == "Right answer" })
        assertEquals(2, said.count { it == "Your answer" })
        assertEquals(listOf("Right", "Wrong", "Missed", "Right", "Wrong"), said.filter { it in setOf("Right", "Wrong", "Missed") })
        for (chapter in 1..5) assertTrue("chapter $chapter", said.any { it.startsWith("Chapter $chapter: ") })
    }

    @Test fun `nobody else's name, no email address and no place without one`() {
        val plain = report(results(QuizResults.Mine("Omar", points = 20, right = 2, total = 5))).all()
        assertTrue(plain.none { "Maryam" in it || "Yusuf" in it || "@" in it || "place" in it || "average" in it })
        // Nobody takes a place with 0 points, whatever the server says.
        assertTrue(report(results(bilal.copy(points = 0, right = 0))).all().none { "place" in it })
    }

    @Test fun `somebody who played without a name has no name line`() {
        val report = report(results(QuizResults.Mine("  ", points = 10, right = 1, total = 5)))
        assertEquals("Daura Live Quiz", report.all().first())
        assertEquals("Daura Live Quiz 2027-01-08", report.fileName)
        assertEquals("Daura Live Quiz 2027-01-08 Bilal", report(results(bilal)).fileName)
    }

    @Test fun `a long name stays on the page, and its marks do not break the file name`() {
        val long = "Muhammad Abdur-Rahman ibn Abdullah al-Farooqi of Rawalpindi: the second"
        val report = report(results(bilal.copy(name = long))).saved("long-name")
        assertEquals(long, report.all().first())
        assertTrue(report.blocks().first().height < 130)
        assertTrue(report.fileName, ":" !in report.fileName && "/" !in report.fileName)
        // A name in Urdu letters.
        report(results(bilal.copy(name = "محمد عبدالرحمٰن فاروقی"))).saved("urdu-name")
    }

    @Test fun `25 questions go over several pages, and no question is cut in two`() {
        for (language in SalahLanguage.entries) {
            val report = report(results(bilal.copy(total = 25), 25), language).saved("25-${language.name.lowercase()}")
            val blocks = report.blocks()
            assertEquals(27, blocks.size)
            val pages = Reports.pages(blocks)
            println("PAGES $language ${pages.size}")
            assertTrue("${pages.size} pages in $language", pages.size in 3..7)
            assertEquals(27, pages.sumOf { it.size })
            assertTrue(blocks.all { it.height < Reports.HEIGHT - 2 * Reports.MARGIN - 24 })
        }
    }

    @Test fun `long answers stand under each other, each over the whole width`() {
        val long = results(bilal).let { all -> all.copy(review = all.review.map { one -> one.copy(options = one.options.map { QuizOption(it.id, QuizText("${it.text.en}, and this answer goes on for so long that it cannot stand beside another one on the page", "${it.text.ur} اور یہ جواب اتنا لمبا ہے کہ صفحے پر کسی دوسرے جواب کے ساتھ نہیں آ سکتا، اس لیے پوری چوڑائی لیتا ہے")) }) }) }
        for (language in listOf(SalahLanguage.English, SalahLanguage.Urdu)) {
            val short = report(results(bilal), language).blocks()
            val tall = report(long, language).saved("long-answers-${language.name.lowercase()}").blocks()
            assertTrue("$language", tall[2].height > short[2].height * 1.5f)
        }
    }

    @Test fun `in Urdu the questions and answers are the Urdu ones`() {
        val said = report(results(bilal), SalahLanguage.Urdu).saved("urdu").all()
        assertTrue(said.any { it.startsWith("نمونہ سوال 1") } && said.count { it.startsWith("سوال 1 کا جواب") } == 4)
        assertTrue(said.none { it.startsWith("Made-up question") })
        assertTrue(report(results(bilal), SalahLanguage.Roman).saved("roman").all().any { it.startsWith("Namoona sawal 1") })
    }

    @Test fun `without the book there are no chapter names`() {
        assertTrue(report(results(bilal), book = null).all().none { it.startsWith("Chapter") })
    }
}
