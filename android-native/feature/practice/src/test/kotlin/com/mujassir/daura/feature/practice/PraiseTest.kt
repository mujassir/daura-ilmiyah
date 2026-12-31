package com.mujassir.daura.feature.practice

import com.mujassir.daura.core.audio.Praise
import com.mujassir.daura.core.audio.Praise.Kind
import com.mujassir.daura.core.data.lessons.PracticeKind
import com.mujassir.daura.core.data.lessons.QuranAttempt
import com.mujassir.daura.core.data.lessons.QuranAyahOutcome
import com.mujassir.daura.core.data.lessons.QuranLessonPlan
import com.mujassir.daura.core.data.lessons.QuranPractice
import com.mujassir.daura.core.data.lessons.WordLevel
import com.mujassir.daura.core.data.settings.SupportLanguage
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which kind words are said when. */
class PraiseTest {
    private val today = LocalDate.now()
    private fun attempt(right: Int, ago: Long = 0, kind: PracticeKind = PracticeKind.Full) = QuranAttempt(
        date = today.minusDays(ago).atTime(0, 1).atZone(ZoneId.systemDefault()).toInstant(), kind = kind, seconds = 1.0,
        ayat = listOf(QuranAyahOutcome(1, List(10) { if (it < right) WordLevel.Ok else WordLevel.Likely }, tries = 1)),
    )
    private fun lesson(vararg attempts: QuranAttempt, practice: QuranPractice = QuranPractice.Nazra, shown: Int = 0) =
        QuranLessonPlan(practice = practice, surah = 112, surahName = "Al-Ikhlas", from = 1, to = 1, shown = shown, attempts = attempts.toList())
    private fun said(lesson: QuranLessonPlan, hints: Int = 0) = lessonPraise(lesson, lesson.attempts.last(), listOf(lesson), hints, today)

    @Test fun `all correct first, then doing better, then the score`() {
        assertEquals(Kind.Perfect, Praise.kind(1.0, before = 0.5))
        assertEquals(Kind.Better, Praise.kind(0.95, before = 0.8))
        assertEquals(Kind.Better, Praise.kind(0.4, before = 0.2))
        assertEquals(Kind.Great, Praise.kind(0.92, before = 0.92))
        assertEquals(Kind.Passed, Praise.kind(0.7, minimum = 0.7))
        assertEquals(Kind.Again, Praise.kind(0.69, minimum = 0.7))
        assertEquals(Kind.Streak, Praise.kind(0.7, minimum = 0.7, days = 2))
    }

    @Test fun `Hifz knows memory and hints`() {
        assertEquals(Kind.Memory, Praise.kind(1.0, fromMemory = true))
        assertEquals(Kind.Perfect, Praise.kind(1.0, fromMemory = true, hints = 1))
        assertEquals(Kind.Hints, Praise.kind(0.7, hints = 2, words = 20))
        assertEquals(Kind.Passed, Praise.kind(0.7, hints = 2, words = 21))
    }

    @Test fun `a lesson looks at the attempt before and the days in a row`() {
        assertEquals(Kind.Passed, said(lesson(attempt(8))))
        assertEquals(Kind.Better, said(lesson(attempt(6), attempt(8))))
        assertEquals(Kind.Streak, said(lesson(attempt(8, ago = 1), attempt(8))))
        // The second attempt of the day says nothing about days.
        assertEquals(Kind.Passed, said(lesson(attempt(8, ago = 1), attempt(8), attempt(8))))
        assertEquals(Kind.Memory, said(lesson(attempt(10), practice = QuranPractice.Hifz)))
        assertEquals(Kind.Perfect, said(lesson(attempt(10), practice = QuranPractice.Hifz, shown = 2)))
        assertEquals(3, inARow(setOf(today, today.minusDays(1), today.minusDays(2), today.minusDays(4)), today))
    }

    @Test fun `free Nazra compares with the time before`() {
        fun one(id: Int, ayah: Int, right: Int) = Try(id, ayah, 1, (0 until 10).associateWith { Mark(if (it < right) WordLevel.Ok else WordLevel.Likely) }, -1, 0.0)
        assertNull(roundPraise(emptyList(), 0, listOf(1)))
        assertEquals(Kind.Passed, roundPraise(listOf(one(1, 1, 7)), 0, listOf(1)))
        // Better by the third time in one round, or than in the round before.
        assertEquals(Kind.Better, roundPraise(listOf(one(1, 1, 5), one(2, 1, 6), one(3, 1, 8)), 0, listOf(1)))
        assertEquals(Kind.Better, roundPraise(listOf(one(1, 1, 5), one(2, 1, 8)), 1, listOf(1)))
        assertEquals(Kind.Perfect, roundPraise(listOf(one(1, 1, 5), one(2, 1, 10)), 1, listOf(1)))
    }

    @Test fun `outside the Qur'an only lines that fit are said`() {
        for (place in Praise.Place.entries) for (kind in Kind.entries) assertTrue("$place $kind", place.lines(kind).let { it.isNotEmpty() && it.all { line -> line in 1..Praise.LINES } })
        for (kind in Kind.entries) assertEquals(listOf(1, 2, 3), Praise.Place.Quran.lines(kind))
        // "Let's go over these ayat", "Excellent recitation" and "your recitation".
        for (place in Praise.Place.entries - Praise.Place.Quran) { assertTrue(1 !in place.lines(Kind.Again)); assertTrue(3 !in place.lines(Kind.Great)); assertTrue(1 !in place.lines(Kind.Better)) }
        for (place in listOf(Praise.Place.Dialogue, Praise.Place.ArabicQuiz)) assertTrue(2 !in place.lines(Kind.Perfect) + place.lines(Kind.Again))
        assertEquals(listOf(3), Praise.Place.ArabicQuiz.lines(Kind.Perfect))
    }

    @Test fun `the language follows the app until another is chosen`() {
        assertEquals(Praise.Language.Urdu, Praise.Language.of("", SupportLanguage.Urdu))
        assertEquals(Praise.Language.Arabic, Praise.Language.of("ar", SupportLanguage.Urdu))
    }

    @Test fun `every line has its clip`() {
        val folder = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "ios/Daura/Resources") }.first { it.isDirectory }
        val names = Kind.entries.flatMap { kind -> (1..Praise.LINES).flatMap { number -> Praise.Voice.entries.flatMap { voice -> Praise.Language.entries.map { Praise.Line(kind, number).file(voice, it) } } } }
        assertEquals(162, names.size)
        assertTrue(names.all { File(folder, it).length() > 2000 })
    }
}
