package com.mujassir.daura.feature.quiz

import com.mujassir.daura.core.content.prayer.SalahLanguage.English
import com.mujassir.daura.core.content.prayer.SalahLanguage.Roman
import com.mujassir.daura.core.content.prayer.SalahLanguage.Urdu
import com.mujassir.daura.core.data.settings.Settings
import java.util.Locale
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Which language the questions are in. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class)
class LanguageTest {
    private val phone = Phone()
    private val quiz = phone.quiz
    private val all = listOf(English, Urdu, Roman)
    private val before = Locale.getDefault()
    @After fun close() { Locale.setDefault(before); phone.close() }

    @Test fun `what the server allows`() {
        assertEquals(all, allowed(listOf("en", "ur", "roman")))
        assertEquals(listOf(Urdu), allowed(listOf("ur", "something new")))
        assertEquals("a server that says nothing", listOf(English), allowed(emptyList()))
    }

    @Test fun `the first that is allowed, in the order agreed`() {
        val wish = LanguageWish(chosen = Roman, book = Urdu, isPhoneUrdu = true)
        assertEquals(Roman, wish.of(all))
        assertEquals(Urdu, wish.of(listOf(English, Urdu)))
        assertEquals(Urdu, LanguageWish(book = Roman, isPhoneUrdu = true).of(listOf(English, Urdu)))
        assertEquals(English, LanguageWish(book = English, isPhoneUrdu = true).of(all))
        assertEquals(English, LanguageWish().of(all))
        assertEquals(Urdu, LanguageWish().of(listOf(Urdu, Roman)))
        for (one in all) assertEquals(one, wish.of(listOf(one)))
    }

    @Test fun `Learn Salah's language and then the phone's, until one is chosen`() {
        assertEquals(English, quiz.wishNow.of(all))
        Locale.setDefault(Locale.forLanguageTag("ur-PK"))
        assertEquals(Urdu, quiz.wishNow.of(all))
        phone.settings[Settings.salahLanguage] = "ro"
        assertEquals(Roman, quiz.wishNow.of(all))
        quiz.speak(English)
        assertEquals(English, quiz.wishNow.of(all))
        assertEquals("Learn Salah keeps its own", "ro", phone.settings[Settings.salahLanguage])
    }

    @Test fun `a choice that is not allowed is told of once, and kept`() {
        quiz.speak(Urdu)
        assertTrue(quiz.wishNow.misses(listOf(English)))
        quiz.agree(listOf(English))
        quiz.agree(listOf(English, Roman))
        assertEquals(Urdu, quiz.wishNow.chosen)
        assertTrue(quiz.isToTell("r1"))
        quiz.told("r1")
        assertFalse(quiz.isToTell("r1"))
        assertTrue(quiz.isToTell("r2"))
    }

    @Test fun `going on with the one selected at first chooses it`() {
        phone.settings[Settings.salahLanguage] = "ur"
        quiz.agree(listOf(English))
        assertEquals("there was nothing to choose", null, quiz.wishNow.chosen)
        quiz.agree(all)
        phone.settings[Settings.salahLanguage] = "en"
        assertEquals(Urdu, quiz.wishNow.of(all))
    }

    @Test fun `it is there after a new start`() = runBlocking {
        quiz.speak(Roman)
        val again = Phone(phone.memory, phone.settings)
        assertEquals(Roman, again.quiz.wishNow.of(all))
        again.close()
    }
}
