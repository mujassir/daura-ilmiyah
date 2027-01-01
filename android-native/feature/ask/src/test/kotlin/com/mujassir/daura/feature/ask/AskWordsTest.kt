package com.mujassir.daura.feature.ask

import android.app.Application
import android.os.Looper
import android.speech.SpeechRecognizer
import androidx.test.core.app.ApplicationProvider
import com.mujassir.daura.feature.ask.AskVoice.Language
import java.time.Duration
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The screens a question names, the subject being typed, Urdu in Latin letters, and the language that was spoken. The same cases as the iPhone app's `AskTests.swift`. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class AskWordsTest {
    private val screens = listOf(NamedScreen.Prayer, NamedScreen.Tracker, NamedScreen.Salah, NamedScreen.Alert, NamedScreen.Qibla, NamedScreen.Tasbeeh, NamedScreen.Hadith, NamedScreen.Settings)
    private fun find(text: String, typing: Boolean = true) = NamedScreen.find(text, typing, screens)
    private val roman = AskRomanUrdu(ApplicationProvider.getApplicationContext())

    @Test fun `typing finds screens`() {
        assertEquals(listOf(NamedScreen.Prayer, NamedScreen.Tracker, NamedScreen.Salah, NamedScreen.Alert), find("pray").map { it.screen })
        assertEquals(listOf(NamedScreen.Qibla), find("qib").map { it.screen })
        assertTrue(find("p").isEmpty())
        assertTrue(find("where does the quran speak about patience").isEmpty())
        assertNull(find("tasb").first().other)
        assertEquals(NamedScreen.Salah to "namaz", find("namaz").first().let { it.screen to it.other })
    }

    @Test fun `only a whole name opens a screen once asked`() {
        for (name in listOf("prayer times", "Show me prayer times", "open the qibla", "نماز کے اوقات دکھائیں", "القبلة")) assertTrue(name, find(name, false).any { it.isWhole })
        for (question in listOf("ayat about prayer", "Hadith about good character", "2:255", "والدین کے بارے میں آیات", "pray")) assertTrue(question, find(question, false).isEmpty())
        // Every screen is found by its own title.
        for (screen in NamedScreen.entries) assertEquals(screen, NamedScreen.find(screen.title, false, NamedScreen.entries).first { it.isWhole }.screen)
    }

    @Test fun subjects() {
        assertEquals("prayer", AskTopic.subject("pray"))
        assertEquals("patience", AskTopic.subject("ayat about pati"))
        assertEquals("camels", AskTopic.subject("camels"))
        assertEquals("tasbeeh", AskTopic.subject("open tasbeeh"))
        for (other in listOf("2:255", "والدین", "how should someone be kind to parents", "")) assertNull(other, AskTopic.subject(other))
    }

    @Test fun `recent searches`() {
        val kept = listOf("open tasbeeh", "Ayat about patience", "Tasbeeh", "Hadith about good character", "2:255", "camels")
        val list = AskRecent.list(kept, screens)
        assertEquals(listOf(AskRecent.Kind.Screen, AskRecent.Kind.Ayat, AskRecent.Kind.Hadith, AskRecent.Kind.Ayat, AskRecent.Kind.Other), list.map { it.kind })
        assertEquals(NamedScreen.Tasbeeh, list[0].screen)
        // Both ways the screen was asked for go together.
        assertEquals(listOf("Ayat about patience", "Hadith about good character", "2:255", "camels"), list[0].removedFrom(kept))
        assertEquals(listOf("open tasbeeh", "Tasbeeh", "Hadith about good character", "2:255", "camels"), list[1].removedFrom(kept))
        // The name of three screens is a search.
        assertEquals(AskRecent.Kind.Other, AskRecent.list(listOf("mushaf"), NamedScreen.entries).single().kind)
        assertTrue(AskRecent.list(emptyList(), screens).isEmpty())
    }

    @Test fun `Roman Urdu in Urdu letters`() {
        for ((typed, urdu) in mapOf(
            "walidain ke bare mein ayat" to "والدین کے بارے میں آیات", "Sabar ke baray mein hadees" to "صبر کے بارے میں حدیث",
            "namaz ke auqat" to "نماز کے اوقات", "ghusal ka tareeqa" to "غسل کا طریقہ", "sone ki dua" to "سونے کی دعا",
            "maut aur qabar" to "موت اور قبر", "Ayat about patience" to "صبر کے بارے میں آیات", "Hadith about good character" to "اچھے اخلاق کے بارے میں احادیث",
        )) assertEquals(typed, urdu, roman.urdu(typed))
        // English, Urdu already, numbers alone, and a word it does not know.
        for (question in listOf("Where does the Qur'an speak about patience?", "prayer times", "what is the", "والدین کے بارے میں", "2:255", "xyzzy ke bare mein", "")) assertNull(question, roman.urdu(question))
        // Everything Daura suggests in English has its Urdu.
        for (topic in AskTopic.topics) assertNotNull(topic, roman.urdu("Ayat about $topic"))
    }

    @Test fun `spoken Urdu is written in Urdu`() {
        for ((heard, urdu) in mapOf(
            "waledain ke bare mein ahadish" to "والدین کے بارے میں احادیث", "waledain Kay barey main ahadish" to "والدین کے بارے میں احادیث",
            "namaaz kay okaat dikhao" to "نماز کے اوقات دکھاؤ", "maa baap kay haqooq" to "ماں باپ کے حقوق",
            "jannat aur jahannum ka zikar" to "جنت اور جہنم کا ذکر", "surah yaseen kholo" to "سورہ یاسین کھولو", "والدین کے بارے میں" to "والدین کے بارے میں",
            // Not known: as it was heard, and English is left alone.
            "xyzzy kay barey main ayat" to "xyzzy کے بارے میں آیات", "prayer times" to "prayer times", "" to "",
        )) assertEquals(heard, urdu, roman.heard(heard))
    }

    @Test fun scripts() {
        assertTrue(AskText.isUrdu("والدین کے بارے میں"))
        assertFalse(AskText.isUrdu("آيات عن الصبر"))
        assertTrue(AskText.isRightToLeft("آيات عن الصبر"))
        assertFalse(AskText.isRightToLeft("Ayat about patience"))
    }

    // Which language

    @Test fun `the surest language is chosen`() {
        assertEquals(Language.English, AskVoice.best(mapOf(Language.English to Heard("Where does the Quran speak about parents?", 0.97), Language.Arabic to Heard("وير داز", 0.4))))
        assertEquals(Language.Urdu, AskVoice.best(mapOf(Language.English to Heard("Validan ke barime ayat.", 0.35), Language.Urdu to Heard("والدین کے بارے میں آیات", 0.85))))
        assertEquals(Language.Arabic, AskVoice.best(mapOf(Language.English to Heard("Yeah, the Han is sober.", 0.48), Language.Arabic to Heard("ايات عن الصبر", 0.8))))
        assertNull(AskVoice.best(mapOf(Language.English to Heard(" ", 0.9))))
        // Only the Arabic one worked, and English was spoken.
        assertNull(AskVoice.best(mapOf(Language.Arabic to Heard("ميرسي لوكيشن", 0.35))))
        // No number, but the words are those of a question.
        assertEquals(Language.Arabic, AskVoice.best(mapOf(Language.Arabic to Heard("آيات عن الصبر"))))
        assertNull(AskVoice.best(emptyMap()))
    }

    @Test fun `loudness, and words before and after a pause`() {
        assertEquals(0f, AskVoice.loudness(ShortArray(100)), 0f)
        assertTrue(AskVoice.loudness(ShortArray(100) { 9000 }) > AskVoice.loudness(ShortArray(100) { 300 }))
        assertEquals(Heard("ayat about patience", 0.7), Heard("ayat about", 0.8) + Heard(" patience", 0.6))
        assertEquals(Heard("ayat", 0.8), Heard("ayat", 0.8) + Heard())
    }

    // Listening

    private val ear = FakeEar()
    private val microphone = FakeMicrophone()
    private val voice = AskVoice(ear, microphone, roman)
    private val said = mutableListOf<AskVoice.Spoken>()
    private fun pass(millis: Long = 50) = repeat((millis / 50).toInt()) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)) }
    private fun hold(chosen: Language? = null) { voice.start(chosen, onQuestion = said::add); pass(); if (chosen == null) repeat(10) { microphone.speak() } else ear.last.hearer.onReady(); pass() }

    @Test fun `in Auto every language hears the whole recording, one after another`() {
        ear.answers["ur-PK"] = Heard("waledain kay barey main ahadish", 0.8)
        ear.answers["ar-SA"] = Heard("وير", 0.2)
        hold()
        assertTrue(voice.state.value.isHearing && voice.state.value.levels.last() > 0)
        ear.last.hearer.onHeard(Heard("Valley then K barry mean", 0.5), false)
        assertEquals("Valley then K barry mean", voice.state.value.text)
        voice.finish()
        assertFalse(microphone.isOn)
        assertEquals(AskVoice.Phase.Heard, voice.state.value.phase)
        assertEquals(1, ear.runs.size)
        ear.last.hearer.onHeard(Heard("Valley then K barry mean", 0.5), true)
        pass(200)
        assertEquals(AskVoice.Spoken("والدین کے بارے میں احادیث", Language.Urdu, mapOf(Language.English to "Valley then K barry mean", Language.Arabic to "وير"), true), said.single())
        assertEquals(mapOf("ur-PK" to 6400, "ar-SA" to 6400), ear.samples)
        assertFalse(voice.state.value.isOn)
        assertEquals("Valley then K barry mean", said[0].meant(Language.English).text)
        assertEquals("والدین کے بارے میں احادیث", said[0].meant(Language.English).others[Language.Urdu])
    }

    @Test fun `one that is sure settles it`() {
        hold()
        voice.finish()
        ear.last.hearer.onHeard(Heard("Where does the Quran speak about parents", 0.95), true)
        pass(100)
        assertEquals(Language.English, said.single().language)
        assertEquals(1, ear.runs.size)
    }

    @Test fun `recognisers that never answer are not waited for`() {
        hold()
        ear.last.hearer.onHeard(Heard("ayat about patience"), false)
        voice.finish()
        pass(8_000)
        assertEquals("ayat about patience", said.single().text)
        assertTrue(ear.runs.all { it.isCancelled })
    }

    @Test fun `a pause does not end the question`() {
        hold(Language.Urdu)
        assertNull(ear.last.sound)
        ear.last.hearer.onHeard(Heard("والدین", 0.8), true)
        pass(300)
        assertEquals(2, ear.runs.size)
        // Silence, and listening again.
        ear.last.hearer.onProblem(SpeechRecognizer.ERROR_NO_MATCH)
        pass(300)
        ear.last.hearer.onHeard(Heard("کے بارے میں", 0.8), false)
        assertEquals("والدین کے بارے میں", voice.state.value.text)
        voice.finish()
        assertTrue(ear.last.isFinished)
        // The last result can come empty.
        ear.last.hearer.onHeard(Heard(), true)
        pass()
        assertEquals(AskVoice.Spoken("والدین کے بارے میں", Language.Urdu), said.single())
    }

    @Test fun `nothing heard, too soon, and what went wrong`() {
        voice.start(Language.English, onQuestion = said::add)
        voice.finish()
        assertTrue(voice.state.value.wasTooSoon)
        hold(Language.English)
        voice.finish()
        ear.last.hearer.onProblem(SpeechRecognizer.ERROR_NO_MATCH)
        pass()
        assertTrue(voice.state.value.heardNothing)
        assertNull(voice.state.value.problem)
        hold(Language.Arabic)
        ear.last.hearer.onProblem(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)
        assertEquals("Arabic could not be heard on this phone. You can type your question.", voice.state.value.problem)
        assertFalse(voice.state.value.isOn)
        // In Auto the others may still do.
        ear.answers["ur-PK"] = Heard("نماز کے اوقات", 0.8)
        hold()
        ear.last.hearer.onProblem(SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE)
        assertTrue(voice.state.value.isOn)
        voice.finish()
        pass(4_000)
        assertEquals(Language.Urdu, said.single().language)
        microphone.fails = true
        voice.start(null, onQuestion = said::add)
        pass()
        assertEquals("The microphone could not start. Please try again.", voice.state.value.problem)
        ear.exists = false
        voice.start(null, onQuestion = said::add)
        assertEquals("This phone has no speech recognition. You can type your question.", voice.state.value.problem)
    }

    @Test fun `a call stops it, and nothing late is used`() {
        hold()
        val old = ear.last
        microphone.trouble.tryEmit("call")
        pass()
        assertFalse(voice.state.value.isOn)
        old.hearer.onHeard(Heard("late", 0.9), true)
        assertEquals("", voice.state.value.text)
        assertTrue(said.isEmpty())
    }

    @Test fun `before Android 13 the recogniser listens by itself`() {
        ear.takesSound = false
        assertFalse(voice.hasAuto)
        voice.start(null, Language.Urdu, said::add)
        assertNull(ear.last.sound)
        assertEquals("ur-PK", ear.last.language)
        assertFalse(microphone.isOn)
    }
}
