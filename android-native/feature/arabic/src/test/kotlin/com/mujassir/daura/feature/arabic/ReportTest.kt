package com.mujassir.daura.feature.arabic

import com.mujassir.daura.core.audio.Praise
import com.mujassir.daura.core.content.arabic.ArabicLine
import com.mujassir.daura.core.content.arabic.ArabicPart
import com.mujassir.daura.core.content.arabic.ArabicSide
import com.mujassir.daura.reciteengine.SaidWord
import com.mujassir.daura.reciteengine.SaidWord.Doubtful
import com.mujassir.daura.reciteengine.SaidWord.Right
import com.mujassir.daura.reciteengine.SaidWord.Wrong
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportTest {
    private val voice = Voice(FloatArray(48000) { if (it in 16000..32000) 0.3f else 0.001f }, listOf(1.5, 2.0), 1.0..2.0)
    private fun line(id: Int, text: String, part: ArabicPart?, marks: List<SaidWord?>? = null, voice: Voice? = this.voice.takeIf { part != null }) =
        DialogueReport.Line(id, ArabicLine(text, "", ""), part?.let(::ArabicSide), marks, voice)
    private fun report(vararg lines: DialogueReport.Line, together: Boolean = false, seconds: Double = 125.0) =
        DialogueReport("Lesson 1", "Book 1 · Unit 1 · Lesson 1", null, seconds, if (together) listOf(ArabicSide(ArabicPart.Male), ArabicSide(ArabicPart.Female)) else emptyList(), lines.toList())

    @Test fun `what is counted`() {
        val report = report(
            line(0, "هٰذَا كِتَابٌ.", ArabicPart.Male, listOf(Right, Doubtful)), line(1, "نَعَمْ", null), line(2, "أَيْنَ - القَلَمُ؟", ArabicPart.Female, listOf(Right, null, Wrong)),
            line(3, "لا", ArabicPart.Male, voice = null), line(4, "كِتَابٌ", ArabicPart.Female, listOf(Doubtful)), together = true,
        )
        assertEquals("40%", report.score)
        assertEquals("Keep practising", report.headline)
        assertEquals(listOf("2 of 5 words right", "3 of 4 lines said · 2 min 5 s", "Male: 1 of 2 words right", "Female: 1 of 3 words right"), report.details)
        // Different ones first, each once, without the dot or question mark.
        assertEquals(listOf("القَلَمُ" to 2, "كِتَابٌ" to 1), report.focus.map { it.text to it.place })
        assertEquals("Arabic practice – Book 1, Unit 1, Lesson 1", report.fileName)
    }

    @Test fun `two partners by name`() {
        val lines = listOf("نورة", "طيبة", "نورة", "هدى").map { ArabicLine("هٰذَا كِتَابٌ", "", "", who = it, part = ArabicPart.Female) }
        val sides = ArabicSide.both(lines)
        val report = DialogueReport("Lesson 1", "Book 1 · Unit 1 · Lesson 1", null, 60.0, sides, lines.mapIndexed { index, line ->
            DialogueReport.Line(index, line, sides.first { it.says(line) }, listOf(Right, if (index == 1) Wrong else Right), voice, DialogueReport.sideOf(line, sides))
        })
        assertTrue(report.isTogether)
        // The name comes last: at the start it would turn the line around.
        assertEquals(listOf("7 of 8 words right", "4 of 4 lines said · 1 min", "4 of 4 words right · نورة", "3 of 4 words right · طيبة، هدى"), report.details)
        // Each line in the colour of its side.
        assertEquals(listOf(false, true, false, true), report.lines.map { it.side.isOther })
        // Where one speaks alone, by their part.
        assertEquals(listOf(true, false, false), listOf(ArabicPart.Female, ArabicPart.Male, null).map { DialogueReport.sideOf(ArabicLine("", "", "", part = it), emptyList()).isOther })
    }

    @Test fun `what it says`() {
        assertEquals("Nothing said this time", report(line(0, "لا", ArabicPart.Everyone, voice = null)).headline)
        assertEquals("Well done!", report(line(0, "لا", ArabicPart.Everyone)).headline)
        assertNull(report(line(0, "لا", ArabicPart.Everyone)).score)
        assertEquals("Masha'Allah! All right", report(line(0, "لا", ArabicPart.Everyone, listOf(Right))).headline)
        // Not when one was skipped.
        assertEquals("Very good", report(line(0, "لا", ArabicPart.Everyone, listOf(Right)), line(1, "لا", ArabicPart.Everyone, voice = null)).headline)
        assertEquals(listOf("59 s", "1 min", "1 min 1 s"), listOf(59.4, 60.0, 61.0).map(DialogueReport::duration))
    }

    @Test fun `its kind words`() {
        fun lines(said: Int, of: Int, vararg marks: SaidWord?) = report(*Array(of) { line(it, "لا", ArabicPart.Everyone, marks.toList().ifEmpty { null }.takeIf { _ -> it < said }, voice.takeIf { _ -> it < said }) })
        assertNull(lines(0, 2).praise(null))
        assertEquals(Praise.Kind.Early, lines(8, 10, Right).praise(null))
        assertEquals(Praise.Kind.Passed, lines(2, 2).praise(null))
        assertEquals(Praise.Kind.Perfect, lines(2, 2, Right).praise(1.0))
        // One line was skipped.
        assertEquals(Praise.Kind.Great, lines(9, 10, Right).praise(null))
        assertEquals(Praise.Kind.Better, lines(1, 1, Right, Right, Right, Wrong).praise(0.5))
        assertEquals(Praise.Kind.Again, lines(1, 1, Right, Wrong).praise(0.5))
    }

    @Test fun `the voice without the quiet around it`() {
        val (sound, ends) = voice.cut()
        assertEquals(1.9, sound.size / 16000.0, 0.01)
        assertEquals(0.9, ends[0]!!, 0.01)
        assertTrue("${sound.max()}", sound.max() > 0.8f)
        // Without the speech checker, by how loud it is.
        assertTrue(Voice(voice.sound, emptyList(), null).cut().first.size < 48000)
    }
}
