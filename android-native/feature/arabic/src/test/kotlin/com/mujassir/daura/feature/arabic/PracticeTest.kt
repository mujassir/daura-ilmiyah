package com.mujassir.daura.feature.arabic

import com.mujassir.daura.core.audio.arabic.ArabicPlayer
import com.mujassir.daura.core.audio.mic.MicrophoneUnavailable
import com.mujassir.daura.core.audio.mic.PhoneEnd
import com.mujassir.daura.core.content.arabic.ArabicLine
import com.mujassir.daura.core.content.arabic.ArabicPart
import com.mujassir.daura.core.content.arabic.ArabicSide
import com.mujassir.daura.feature.arabic.Practice.Phase
import com.mujassir.daura.reciteengine.Ear
import com.mujassir.daura.reciteengine.Heard
import com.mujassir.daura.reciteengine.Listening
import com.mujassir.daura.reciteengine.SaidWord
import com.mujassir.daura.reciteengine.listen
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The turns of a practice, with a made-up voice and microphone. */
@OptIn(ExperimentalCoroutinesApi::class)
class PracticeTest {
    class Stage : PracticeStage {
        override var mayListen = true
        override var hasModel = true
        override var colours = true
        override var playsFirst = false
        override var repeats = true
        var works = true
        var opens = true
        var call = false
        /** What the speech checker hears, a sound for each tenth of a second of voice. */
        var heard = "هَاذَاكِتَابُن"
        val said = mutableListOf<String>()
        val ends = mutableListOf<PhoneEnd?>()
        var openings = 0
        var clock: () -> Long = System::nanoTime
        private var ear: ((ShortArray, Long) -> Unit)? = null
        val isOn get() = ear != null

        override suspend fun say(item: ArabicPlayer.Item): Boolean { said += item.id; if (works) delay(1000); return works }
        override fun hush() {}
        override suspend fun open(onSound: (ShortArray, Long) -> Unit) {
            openings++
            if (!opens) throw MicrophoneUnavailable()
            ear = onSound
        }
        override fun close() { ear = null }
        override fun turn(end: PhoneEnd?): Boolean { ends += end; return !call }
        override fun now() = clock()

        override suspend fun hear(sound: FloatArray): Listening? {
            delay(20)
            val labels = heard.map { char -> 1 + POINTS.indexOf(char.code).also { check(it >= 0) } }
            return object : Ear {
                override fun hear(audio: FloatArray, count: Int): Heard {
                    val frames = count / 320
                    val chances = FloatArray(frames * Heard.LABELS) { -20f }
                    var voiced = 0
                    for (frame in 0 until frames) {
                        val loud = (0 until 320).any { abs(audio[frame * 320 + it]) > 0.05f }
                        // The first of every five frames is the sound, the others are blank.
                        val at = if (loud) voiced++ else -1
                        chances[frame * Heard.LABELS + if (at >= 0 && at % 5 == 0) labels.getOrElse(at / 5) { 0 } else 0] = 0f
                    }
                    return Heard.decode(chances, frames, count, lead = 0)
                }
            }.listen(sound)
        }

        /** 40 ms as the microphone gives it, a 220 Hz tone or a quiet room. */
        fun piece(voice: Boolean) = ear?.invoke(ShortArray(640) { ((if (voice) 6000 else 30) * sin(it * 225 * 2 * PI / 16000) + (it * 7919 % 13)).toInt().toShort() }, now() + 1_000_000_000)
        /** All at once, for the screens' tests. */
        fun speak(seconds: Double, voice: Boolean = true) = repeat((seconds * 25).toInt()) { piece(voice) }

        private companion object {
            val POINTS = "ءبتثجحخدذرزسشصضطظعغفقكلمنهويا".map { it.code } + listOf(0x06E6, 0x06E5, 0x064E, 0x064F, 0x0650)
        }
    }

    private val stage = Stage()
    private fun line(part: ArabicPart?) = ArabicLine("هٰذا كِتابٌ", "This is a book", "Yeh kitaab hai", who = part?.name, part = part)
    private val dialogue = listOf(ArabicPart.Male, ArabicPart.Female, ArabicPart.Male, ArabicPart.Everyone)

    private val male = ArabicSide(ArabicPart.Male)
    private val female = ArabicSide(ArabicPart.Female)
    private val asFemale = PracticeWay.Side(female)

    private fun TestScope.practice(way: PracticeWay, parts: List<ArabicPart?> = dialogue) = practiceOf(way, parts.map(::line))
    private fun TestScope.practiceOf(way: PracticeWay, lines: List<ArabicLine>): Practice {
        stage.clock = { testScheduler.currentTime * 1_000_000 }
        return Practice(way, lines.mapIndexed { index, line -> ArabicPlayer.Item("$index", line) }, stage, backgroundScope, StandardTestDispatcher(testScheduler))
    }
    private val Practice.now get() = state.value
    private val Practice.place get() = now.index to now.phase
    private fun TestScope.sound(seconds: Double, voice: Boolean) = repeat((seconds * 25).toInt()) { stage.piece(voice); advanceTimeBy(40); runCurrent() }
    /** Says a line; the sound stops as soon as it is over. */
    private fun TestScope.say(practice: Practice, seconds: Double = 1.6) {
        sound(0.5, false)
        sound(seconds, true)
        repeat(100) { if (practice.now.phase == Phase.Listening) sound(0.04, false) }
        assertEquals(Phase.Heard, practice.now.phase)
    }

    @Test fun `the app says the other part, and the words are followed`() = runTest {
        val practice = practice(asFemale)
        practice.begin()
        runCurrent()
        assertEquals(Phase.Speaking, practice.now.phase)
        assertNull(practice.speaker(practice.now))
        // It is on already, and what it hears now is not the learner.
        assertTrue(stage.isOn)
        sound(0.9, true)
        assertFalse(practice.now.hasStarted)
        advanceTimeBy(130)
        runCurrent()
        assertEquals(1 to Phase.Listening, practice.place)
        assertEquals(0, practice.now.word)
        sound(0.5, false)
        sound(0.7, true)
        assertTrue(practice.now.hasStarted && practice.levels.value.last() > 0.12f)
        // هٰذا has been said, and كتاب not yet.
        assertEquals(1, practice.now.word)
        assertEquals(listOf(SaidWord.Right, null), practice.marks(practice.now))
        sound(0.9, true)
        repeat(60) { if (practice.now.phase == Phase.Listening) sound(0.04, false) }
        assertEquals(1 to Phase.Heard, practice.place)
        assertNull(practice.now.word)
        advanceTimeBy(100)
        assertEquals(mapOf(1 to listOf(SaidWord.Right, SaidWord.Right)), practice.now.said)
        val voice = practice.now.voices.getValue(1)
        assertTrue("${voice.said}", voice.said!!.let { it.endInclusive - it.start } in 1.0..1.7)
        assertTrue(voice.ends.all { it != null } && voice.ends[0]!! < voice.ends[1]!!)
        sound(1.32, false)
        assertEquals(2 to Phase.Speaking, practice.place)
        // What everyone says is theirs too, and then it is over.
        sound(1.04, false)
        assertEquals(3 to Phase.Listening, practice.place)
        say(practice)
        advanceTimeBy(1400)
        assertEquals(Phase.Finished, practice.now.phase)
        assertFalse(stage.isOn)
        assertTrue(practice.now.seconds > 6)
        assertEquals(1, stage.openings)
        assertEquals(listOf("0", "2"), stage.said)
        assertEquals(setOf(1, 3), practice.now.said.keys)
        practice.again()
        runCurrent()
        assertEquals(0 to Phase.Speaking, practice.place)
        assertTrue(practice.now.said.isEmpty() && practice.now.voices.isEmpty())
    }

    @Test fun `without the speech checker, or without colours`() = runTest {
        stage.hasModel = false
        val practice = practice(PracticeWay.Myself)
        practice.begin()
        runCurrent()
        sound(4.0, false)
        assertEquals(0 to Phase.Listening, practice.place)
        assertNull(practice.now.word)
        say(practice)
        // It goes on sooner, as there are no colours to see.
        advanceTimeBy(460)
        runCurrent()
        assertEquals(1, practice.now.index)
        assertTrue(practice.now.said.isEmpty())
        assertEquals(setOf(0), practice.now.voices.keys)
        // On, but not to be shown: it still helps to hear the end.
        stage.hasModel = true
        stage.colours = false
        practice.skip()
        runCurrent()
        assertEquals(0, practice.now.word)
        say(practice)
        assertNull(practice.marks(practice.now))
        assertTrue(practice.now.said.isEmpty())
    }

    @Test fun `a line with a red word is said again until it is right`() = runTest {
        val practice = practice(PracticeWay.Myself)
        val right = stage.heard
        // Another word in place of the second.
        stage.heard = "هَاذَاشَمسُن"
        practice.begin()
        runCurrent()
        say(practice)
        advanceTimeBy(1310)
        runCurrent()
        // The app says it, and the word stays red meanwhile.
        assertEquals(0 to Phase.Speaking, practice.place)
        assertEquals(listOf("0"), stage.said)
        assertEquals(listOf(SaidWord.Right, SaidWord.Wrong), practice.marks(practice.now))
        assertEquals("Listen, then try again", turnText(practice, practice.now))
        advanceTimeBy(1010)
        runCurrent()
        assertEquals(0 to Phase.Listening, practice.place)
        assertEquals(listOf(null, SaidWord.Wrong), practice.marks(practice.now))
        stage.heard = right
        say(practice)
        advanceTimeBy(100)
        assertEquals(listOf(SaidWord.Right, SaidWord.Right), practice.now.said[0])
        advanceTimeBy(1310)
        runCurrent()
        assertEquals(1 to Phase.Listening, practice.place)
        assertEquals(0, practice.now.repeats)

        // Never right: it goes on after the last try, and the report still has the word.
        stage.heard = "هَاذَاشَمسُن"
        repeat(Practice.REPEATS) { say(practice); advanceTimeBy(2400); runCurrent(); assertEquals(1 to Phase.Listening, practice.place) }
        say(practice)
        advanceTimeBy(1310)
        runCurrent()
        assertEquals(2, practice.now.index)
        assertEquals(SaidWord.Wrong, practice.now.said.getValue(1)[1])

        // Passed over while it is said again: what was said before is kept.
        say(practice)
        advanceTimeBy(2400)
        runCurrent()
        practice.skip()
        runCurrent()
        assertEquals(3, practice.now.index)
        assertTrue(2 in practice.now.said && 2 in practice.now.voices)

        // Turned off, it goes on.
        stage.repeats = false
        say(practice)
        advanceTimeBy(1310)
        assertEquals(Phase.Finished, practice.now.phase)
    }

    @Test fun `each partner has their own end of the phone`() = runTest {
        val practice = practice(PracticeWay.FaceToFace)
        // Whoever begins holds the near end.
        assertEquals(listOf(female, male), listOf(practice.now.far, practice.near(practice.now)))
        practice.begin()
        runCurrent()
        repeat(2) { say(practice); advanceTimeBy(1310) }
        runCurrent()
        assertEquals(listOf(PhoneEnd.Bottom, PhoneEnd.Top, PhoneEnd.Bottom), stage.ends)
        assertEquals(1, stage.openings)
        practice.swap()
        runCurrent()
        assertEquals(PhoneEnd.Top, stage.ends.last())
        assertEquals(listOf("Female", "Male"), listOf(practice.line(female, 2), practice.line(male, 2)).map { it!!.part!!.name.replace("Everyone", "Female") })
        assertEquals("Listen to your partner", turnText(practice, practice.now, female))
        assertEquals("Your turn: say it out loud", turnText(practice, practice.now, male))
        assertTrue(stage.said.isEmpty())
    }

    @Test fun `two women by name, and three of them`() = runTest {
        fun women(vararg names: String) = names.map { ArabicLine("هٰذا كِتابٌ", "This is a book", "Yeh kitaab hai", who = it, part = ArabicPart.Female) }
        val lines = women("نورة", "طيبة", "نورة", "هدى")
        val (nora, others) = ArabicSide.both(lines)
        assertEquals(listOf("نورة", "طيبة، هدى"), listOf(nora.who, others.who))
        val practice = practiceOf(PracticeWay.SideBySide, lines)
        // Whoever begins is on the left, or holds the near end.
        assertEquals(listOf(nora, others), listOf(practice.near(practice.now), practice.now.far))
        practice.begin()
        runCurrent()
        sound(0.2, false)
        assertEquals(listOf(nora, "نورة", "Your turn, نورة"), listOf(practice.speaker(practice.now), practice.character(practice.now), turnText(practice, practice.now)))
        // A partner with two speakers is shown as the one who speaks next.
        assertEquals(listOf("طيبة", "هدى"), listOf(1, 3).map { practice.line(others, it)!!.who })
        practice.skip()
        runCurrent()
        sound(0.2, false)
        assertEquals("Your turn, طيبة", turnText(practice, practice.now))
        practice.swap()
        assertEquals(listOf(others, nora), listOf(practice.near(practice.now), practice.now.far))
        practice.close()
        // One of the three alone: the app says the rest.
        val huda = ArabicSide.alone(lines)[2]
        val alone = practiceOf(PracticeWay.Side(huda), lines)
        assertEquals(listOf(null, null, null, huda), lines.map(alone::speaker))
        assertNull(alone.character(alone.now))
        // The way to the practice screen names a side by its place.
        assertEquals("Side2", PracticeWay.Side(huda).name(lines))
        for (way in listOf(PracticeWay.Myself, PracticeWay.Side(nora.copy(names = listOf("نورة"))), PracticeWay.Side(huda), PracticeWay.SideBySide, PracticeWay.FaceToFace)) assertEquals(way, PracticeWay.of(way.name(lines), lines))
        assertEquals(asFemale, PracticeWay.of("Side1", dialogue.map(::line)))
        // A dialogue with one speaker is never shared.
        assertEquals(List(4) { PracticeWay.Myself }, listOf("FaceToFace", "Side0", "Male", null).map { PracticeWay.of(it, women("نورة", "نورة")) })
    }

    @Test fun `paused, back, skipped and said first`() = runTest {
        stage.playsFirst = true
        val practice = practice(PracticeWay.SideBySide)
        practice.begin()
        runCurrent()
        assertEquals("Listen, then say it", turnText(practice, practice.now))
        advanceTimeBy(1010)
        assertEquals("One moment…", turnText(practice, practice.now))
        sound(0.2, false)
        assertEquals("Male: say it out loud", turnText(practice, practice.now))
        sound(0.6, true)
        practice.pause()
        assertFalse(stage.isOn)
        advanceTimeBy(10_000)
        assertEquals(0 to Phase.Paused, practice.place)
        practice.resume()
        advanceTimeBy(1010)
        sound(0.5, false)
        sound(0.8, true)
        // Skipping keeps and checks what was said until then.
        practice.skip()
        runCurrent()
        assertEquals(1, practice.now.index)
        advanceTimeBy(410)
        assertEquals(setOf(0), practice.now.said.keys)
        // One that was not said has no voice.
        practice.skip()
        runCurrent()
        assertEquals(setOf(0), practice.now.voices.keys)
        // A line said again loses its colours first.
        practice.back()
        practice.back()
        advanceTimeBy(1010)
        assertEquals(0 to Phase.Listening, practice.place)
        assertTrue(practice.now.said.isEmpty() && practice.now.voices.isEmpty())
        practice.hearLine()
        advanceTimeBy(1010)
        assertEquals(Phase.Listening, practice.now.phase)
        practice.close()
        assertFalse(stage.isOn)
        advanceTimeBy(5000)
        assertEquals(0, practice.now.index)
    }

    @Test fun `a line that cannot be said pauses, and so does a call`() = runTest {
        stage.works = false
        val practice = practice(asFemale)
        practice.begin()
        advanceTimeBy(5000)
        assertEquals(0 to Phase.Paused, practice.place)
        assertFalse(stage.isOn)
        stage.works = true
        stage.call = true
        practice.resume()
        advanceTimeBy(1010)
        assertEquals(1 to Phase.Paused, practice.place)
        assertFalse(stage.isOn)
    }

    @Test fun `a microphone that fails is tried again, and then one taps`() = runTest {
        stage.opens = false
        val practice = practice(PracticeWay.Myself)
        practice.begin()
        advanceTimeBy(1000)
        assertTrue(practice.now.hasMicrophone)
        advanceTimeBy(9000)
        assertFalse(practice.now.hasMicrophone)
        val tries = stage.openings
        assertTrue("$tries", tries in 4..6)
        advanceTimeBy(9000)
        assertEquals(tries, stage.openings)
        // Once more with every line, in case it works by then.
        stage.opens = true
        practice.skip()
        runCurrent()
        assertFalse(practice.now.hasMicrophone)
        sound(0.1, false)
        assertTrue(practice.now.hasMicrophone && practice.now.isHearing)
        // Not allowed any more.
        stage.mayListen = false
        practice.skip()
        runCurrent()
        assertFalse(practice.now.hasMicrophone)
    }
}
