package com.mujassir.daura.feature.tazkiyah

import com.mujassir.daura.feature.tazkiyah.ReviewReminders.Choice
import com.mujassir.daura.feature.tazkiyah.ReviewReminders.Often
import com.mujassir.daura.feature.tazkiyah.TazkiyahRecord.Answer
import com.mujassir.daura.feature.tazkiyah.TazkiyahRecord.Mark
import com.mujassir.daura.feature.tazkiyah.TazkiyahRecord.Plan
import com.mujassir.daura.feature.tazkiyah.TazkiyahRecord.Right
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TazkiyahTest {
    private val resources = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "ios/Daura/Resources") }.first { it.isDirectory }
    private val json = Json { ignoreUnknownKeys = true }
    private val book = json.decodeFromString(TazkiyahBook.serializer(), File(resources, "tazkiyah.json").readText())
    private val day = LocalDate.of(2026, 12, 29) // a Tuesday

    // What comes with the app

    @Test fun `every entry is whole and points to what exists`() {
        assertEquals(40, book.entries.map { it.id }.toSet().size)
        // [number, name, Arabic name, ayat, meaning]
        val ayat = json.parseToJsonElement(File(resources, "mushaf-text.json").readText()).jsonObject.getValue("chapters").jsonArray.associate { it.jsonArray[0].jsonPrimitive.int to it.jsonArray[3].jsonPrimitive.int }
        assertEquals(6236, ayat.values.sum())
        for (entry in book.entries) {
            assertNotNull(entry.id, book.level(entry))
            assertTrue(entry.id, book.categories.any { it.id == entry.category } && entry.habits.all { book.habit(it) != null })
            assertTrue(entry.id, entry.hadith.isNotEmpty() || entry.hadithNote != null)
            assertTrue(entry.id, entry.hadith.all { Regex("(Bukhari|Muslim) \\d+[a-z]?").matches(it) })
            assertTrue(entry.id, entry.quran.isNotEmpty() && entry.quran.all { it.from in 1..it.to && it.to <= ayat.getValue(it.surah) })
            for (text in listOf(entry.title, entry.ruling, entry.question, entry.answer)) assertTrue(entry.id, text.en.isNotBlank() && text.ur.isNotBlank() && text.ro.isNotBlank())
        }
        assertTrue(book.categories.all { book.find("", it.id).isNotEmpty() })
    }

    @Test fun `nobody is asked about their faith or their life`() {
        for (entry in book.entries) if (entry.level in listOf("creed", "permitted") || entry.id in book.supportFor) assertFalse(entry.id, entry.assess)
        assertTrue(book.assessed.isNotEmpty())
    }

    @Test fun `rights are only a step where there may be some`() {
        assertTrue(book.steps(book.entry("TZ-012")!!).any { it.id == "restore" })
        assertFalse(book.steps(book.entry("TZ-025")!!).any { it.id == "restore" })
    }

    @Test fun `finds in every language`() {
        assertEquals("TZ-012", book.find("backbiting").first().id)
        for (words in listOf("GHEEBAT", "غیبت", "الغيبة")) assertTrue(words, book.find(words).any { it.id == "TZ-012" })
        assertTrue(book.find("Allah's mercy").any { it.id == "TZ-030" })
        assertTrue(book.find("backbiting", "wealth").isEmpty())
        assertEquals(listOf("TZ-003"), book.find("", level = "permitted").map { it.id })
        assertTrue(book.find("zzzz").isEmpty())
    }

    // What a person writes

    @Test fun `marks can be taken back and are counted`() {
        assertTrue("Nothing is kept without a plan", TazkiyahRecord().mark("TZ-012", Mark.Kept, day).isEmpty)
        val record = TazkiyahRecord().start("TZ-012", day).mark("TZ-012", Mark.Kept, day).mark("TZ-012", Mark.Slipped, day.minusDays(6)).mark("TZ-012", Mark.Kept, day.minusDays(7))
        val plan = record.plans.getValue("TZ-012")
        assertEquals(1, plan.count(Mark.Kept, 7, day))
        assertEquals(1, plan.count(Mark.Slipped, 7, day))
        assertNull(record.mark("TZ-012", Mark.Kept, day).plans.getValue("TZ-012").days[day.toString()])
    }

    @Test fun `plans that are due come first, and looking again sets the next day`() {
        val record = TazkiyahRecord(plans = mapOf("TZ-012" to Plan("2026-12-29"), "TZ-014" to Plan("2026-12-01", review = "2026-12-28"), "TZ-019" to Plan("2026-12-20", review = "2027-01-05")))
        assertEquals(listOf("TZ-014", "TZ-012", "TZ-019"), record.working(book, day).map { it.id })
        assertEquals(LocalDate.of(2027, 1, 5), record.nextReview(day))
        val looked = record.lookAgain("TZ-014", day.plusDays(1), day)
        assertEquals(listOf("2026-12-29"), looked.plans.getValue("TZ-014").reviewed)
        assertEquals(day.plusDays(1), looked.nextReview(day))
        // Only moving a day that is still to come is not a look at it.
        assertTrue(record.lookAgain("TZ-019", null, day).plans.getValue("TZ-019").reviewed.isEmpty())
    }

    @Test fun `empty things are not kept`() {
        assertTrue(TazkiyahRecord().toggle("quran", day).toggle("quran", day).write("well", "Prayed on time", day).write("well", "  \n", day).isEmpty)
        assertTrue(TazkiyahRecord().answer("TZ-012", Answer.Applies).answer("TZ-012", null).isEmpty)
    }

    @Test fun `goes on with the first unanswered question`() {
        val first = book.assessed[0].id
        assertEquals(first, TazkiyahRecord().next(book)?.id)
        assertEquals(book.assessed[1].id, TazkiyahRecord().answer(first, Answer.Skip).next(book)?.id)
    }

    @Test fun `the export holds what was written`() {
        val text = TazkiyahRecord(plans = mapOf("TZ-012" to Plan("2026-12-29", listOf("stop"), Right.Yes, "Leave the group chat", "good-word", "2027-01-05")))
            .answer("TZ-012", Answer.Applies).write("well", "I was patient", day).toggle("quran", day).exported(book)
        for (part in listOf("Backbiting", "Applies to me", "Stop the sin", "Leave the group chat", "2027-01-05", "I was patient", "Read some Qur’an")) assertTrue(part, part in text)
    }

    // The reminders

    private val zone = ZoneId.of("Asia/Karachi")
    private fun at(day: LocalDate, hour: Int): ZonedDateTime = day.atTime(hour, 0).atZone(zone)

    @Test fun `the next reminder is the soonest of the regular one and the next review`() {
        val none = TazkiyahRecord()
        assertNull(ReviewReminders.next(Choice(), none, at(day, 12)))
        assertEquals(at(day, 21), ReviewReminders.next(Choice(Often.Daily), none, at(day, 12)))
        assertEquals("not the one that has just come", at(day.plusDays(1), 21), ReviewReminders.next(Choice(Often.Daily), none, at(day, 21)))
        assertEquals("Friday", at(day.plusDays(3), 21), ReviewReminders.next(Choice(Often.Weekly), none, at(day, 12)))
        assertEquals("a week later", at(day.plusDays(10), 21), ReviewReminders.next(Choice(Often.Weekly), none, at(day.plusDays(3), 21)))
        val plan = TazkiyahRecord(plans = mapOf("TZ-012" to Plan("2026-12-01", review = "2026-12-29")))
        assertEquals("today's still comes", at(day, 21), ReviewReminders.next(Choice(), plan, at(day, 12)))
        assertNull("until its time has passed", ReviewReminders.next(Choice(), plan, at(day, 22)))
    }

    @Test fun `it says nothing about what it is for`() {
        val words = "${ReviewReminders.TITLE} ${ReviewReminders.TEXT}".lowercase().split(Regex("\\W+"))
        for (word in listOf("sin", "tazkiyah", "repent", "tawbah")) assertFalse(word, word in words)
    }
}
