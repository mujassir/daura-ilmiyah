package com.mujassir.daura.feature.quiz

import android.app.Application
import android.graphics.Bitmap
import com.mujassir.daura.core.data.json.DauraJson
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

internal fun certificate(kind: String = "quiz", result: String? = "top5", round: String = "r1", name: String = "Yusuf Sample", state: String = "ready", fixed: Boolean = true) = Certificate(
    round, "Daura Live Quiz", kind, result, state, name, fixed, "Sifat Salat an-Nabi ﷺ Course", "Shaikh Inam Ullah".takeIf { kind != "quiz" }, "2027-01-29".takeIf { kind != "course" },
)

/** With DAURA_PAGES set, each certificate is saved there to look at. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class)
class CertificateTest {
    private val phone = Phone()
    private val quiz = phone.quiz
    @After fun close() = phone.close()
    private fun Certificate.json() = DauraJson.encodeToString(this)
    private fun results(certificate: Certificate?, registered: Boolean) = """{"roundId":"r1","me":{"name":"Yusuf","registered":$registered},"certificate":${certificate?.json()}}"""

    @Test fun `what each one says`() {
        assertEquals(listOf("has successfully completed the", "**Sifat Salat an-Nabi ﷺ Course**."), certificate("course", null).sentence)
        assertEquals(listOf("has completed the **Sifat Salat an-Nabi ﷺ Course**", "and passed its quiz on **29 January 2027**."), certificate("both", "1").sentence)
        assertEquals(listOf("has passed the quiz on **Sifat Salat an-Nabi ﷺ**."), certificate("quiz", "top10").sentence)
        assertEquals("Top 5", certificate().resultText)
        assertEquals("seal2", certificate("both", "2").seal)
        assertNull(certificate().seal)
        assertEquals("Certificate Sifat Salat an-Nabi A-B", certificate(name = "A/B").fileName)
    }

    @Test fun `each is drawn, also with a long name`() = runBlocking {
        for (one in listOf(certificate("course", null, name = "Khadija Sample"), certificate("both", "1"), certificate("quiz", "top10", name = "Abdur-Rahman Muhammad ibn Abdullah al-Lah"), certificate("both", "3", name = "محمد عبد الرحمن"))) {
            val picture = CertificateDrawing(phone.context, one).bitmap(1.4f)
            assertEquals(1572, picture.width)
            System.getenv("DAURA_PAGES")?.let { folder -> File(folder, "certificate-${one.kind}-${one.result}.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) } }
            Unit
        }
    }

    @Test fun `one of a player with a name only is kept with its key, named once, and goes when it is taken back`() = runBlocking {
        quiz.load()
        quiz.joined("r1", "k1")
        phone.answer = { json(results(certificate(fixed = false), registered = false)) }
        quiz.results("r1")
        assertEquals("k1", quiz.now.certificates.single().key)
        // Another quiz is played: the key of this one is still known.
        quiz.joined("r2", "k2")
        phone.answer = { json("""{"certificate":${certificate(name = "Yusuf Khan").json()}}""") }
        quiz.nameCertificate("r1", " Yusuf Khan ")
        assertEquals("Bearer k1", phone.requests.last().headers["Authorization"])
        assertEquals("""{"name":"Yusuf Khan"}""", phone.requests.last().body!!.utf8())
        assertTrue(quiz.now.certificate("r1")!!.nameFixed)
        // Without a connection, or after the server forgot the player, it stays.
        phone.answer = { json("""{"error":{"code":"unauthorized","message":"No."}}""", 401) }
        quiz.refreshCertificates()
        assertEquals("Yusuf Khan", quiz.now.certificate("r1")!!.name)
        phone.answer = { json(results(null, registered = false)) }
        quiz.refreshCertificates()
        assertTrue(quiz.now.certificates.isEmpty())
    }

    @Test fun `an email is confirmed to see its certificates, and deleting takes them off the phone`() = runBlocking {
        phone.answer = { json("{}") }
        quiz.sendCertificateCode(" a@example.com ")
        assertTrue(phone.requests.last().body!!.utf8().contains("\"for\":\"certificates\""))
        phone.answer = {
            when (it.url.encodedPath) {
                "/v1/signin" -> json("""{"token":"t1","name":"Khadija","email":"a@example.com"}""")
                "/v1/certificates" -> json("""{"certificates":[${certificate("both", "1", "r2").json()},${certificate("course", null).json()}]}""")
                else -> json(DauraJson.encodeToString(next(me = me(registered = false))))
            }
        }
        quiz.signIn("a@example.com", "123456")
        assertEquals(listOf("r2", "r1"), quiz.now.certificates.map { it.certificate.roundId })
        assertEquals("t1", quiz.now.token)
        phone.answer = { json("", 204) }
        quiz.delete()
        assertTrue(quiz.now.certificates.isEmpty())
    }

    @Test fun `earlier quizzes stay on the phone, with the answers the server has deleted`() = runBlocking {
        val review = """[{"index":0,"text":{"en":"Q"},"options":[],"correct":"a","yourChoice":"a"}]"""
        fun said(round: String, at: Long, answers: String) = json("""{"roundId":"$round","title":"Quiz $round","startsAt":$at,"me":{"name":"Omar","points":20,"right":2,"total":5},"review":$answers}""")
        quiz.load()
        quiz.joined("r1", "k1")
        phone.answer = { said("r1", 1, review) }
        // Never looked at: the list asks for it.
        quiz.refreshPlayed()
        quiz.joined("r2", "k2")
        phone.answer = { said("r2", 2, "[]") }
        quiz.results("r2")
        assertEquals(listOf("r2", "r1"), quiz.now.played.map { it.quiz.roundId })
        assertEquals("2 of 5 right", quiz.now.played.first().quiz.score)
        phone.answer = { said("r1", 1, "[]") }
        assertEquals(1, quiz.results("r1").review.size)
        phone.answer = { json("""{"error":{"code":"unauthorized","message":"No."}}""", 401) }
        assertEquals("Quiz r1", quiz.results("r1").title)
        assertEquals("unauthorized", (runCatching { quiz.results("r3") }.exceptionOrNull() as QuizError).code)
    }

    @Test fun `the list keeps the results of recent quizzes that were never opened here`() = runBlocking {
        val now = phone.clock.now()
        phone.memory.write(DauraJson.encodeToString(QuizState("d", token = "t1")))
        phone.answer = {
            when (it.url.encodedPath) {
                "/v1/quizzes" -> json("""{"quizzes":[{"roundId":"new","title":"New","startsAt":${now - DAY}},{"roundId":"old","title":"Old","startsAt":${now - 40 * DAY}}]}""")
                "/v1/rounds/new/results" -> json("""{"roundId":"new","title":"New","startsAt":${now - DAY},"me":{"name":"Omar","registered":true}}""")
                else -> json("{}")
            }
        }
        quiz.refreshPlayed()
        assertTrue(phone.requests.none { "old" in it.url.encodedPath })
        phone.answer = { json("", 503) }
        assertEquals("New", quiz.results("new").title)
    }

    @Test fun `the quizzes of an email come from the server`() = runBlocking {
        phone.memory.write(DauraJson.encodeToString(QuizState("d", token = "t1", played = listOf(KeptQuiz(PlayedQuiz("mine", startsAt = 5), false), KeptQuiz(PlayedQuiz("gone", startsAt = 4), true)))))
        phone.answer = { if (it.url.encodedPath == "/v1/quizzes") json("""{"quizzes":[{"roundId":"a","title":"Q","startsAt":9,"points":20,"right":2,"total":5,"place":1}]}""") else json("""{"certificates":[]}""") }
        quiz.refreshPlayed()
        assertEquals(listOf("a", "mine"), quiz.now.played.map { it.quiz.roundId })
        phone.answer = { json("", 204) }
        quiz.delete()
        assertEquals(listOf("mine"), quiz.now.played.map { it.quiz.roundId })
    }

    @Test fun `the ordinary code says nothing new to the server`() = runBlocking {
        phone.answer = { json("{}") }
        quiz.sendCode("a@example.com")
        assertTrue(!phone.requests.last().body!!.utf8().contains("\"for\""))
    }
}
