package com.mujassir.daura.feature.quiz

import android.app.Application
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mujassir.daura.core.content.ContentFiles
import com.mujassir.daura.core.content.prayer.PrayerBooks
import com.mujassir.daura.core.data.db.DauraDatabase
import com.mujassir.daura.core.data.db.DocWriter
import com.mujassir.daura.core.data.family.FamilyAccount
import com.mujassir.daura.core.data.family.KeyVault
import com.mujassir.daura.core.data.people.FamilyRole
import com.mujassir.daura.core.data.people.People
import com.mujassir.daura.core.data.settings.AppSettings
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

internal const val MINUTE = 60_000L
internal const val HOUR = 60 * MINUTE
internal const val DAY = 24 * HOUR
/** Friday 8 January 2027, 21:00 UTC. */
internal const val START = 1_799_442_000_000L

internal fun round(state: String = "open", id: String = "r1", startsAt: Long = START) = QuizRound(id, startsAt, startsAt - MINUTE, startsAt - MINUTE, state, 5, 20, 10, 128, listOf("en", "ur", "roman"))
/** Registered for r1, for the one after a cancelled one ([following]), and for [more]. */
internal fun me(registered: Boolean = true, enrolled: Boolean = false, following: Boolean = false, more: List<MyRound> = emptyList(), invited: Boolean = false, approvesAt: Long? = null) =
    QuizMe("Bilal", "bilal@example.com", listOfNotNull(mine(enrolled = enrolled).copy(approvesAt = approvesAt).takeIf { registered }, mine("r2", other.startsAt).takeIf { following }) + more, invited = invited)
internal fun mine(id: String = "r1", startsAt: Long = START, enrolled: Boolean = false, title: String = "Daura Live Quiz") = MyRound(id, title, startsAt, startsAt - MINUTE, enrolled)
internal fun next(round: QuizRound? = round(), me: QuizMe? = null, last: String? = null, on: Boolean = true, following: QuizFollowing? = null, lastAt: Long = START - 2 * DAY) =
    QuizNext(START - DAY, on, "Daura Live Quiz", null, round, following, last, lastAt.takeIf { last != null }, me)
/** Planned after a cancelled one. */
internal val other = QuizFollowing("r2", START + 9 * DAY, listOf("en"))

internal class Memory(var kept: String? = null) : KeyVault {
    override fun read() = kept
    override fun write(key: String) { kept = key }
    override fun delete() { kept = null }
}

/** A phone with the quiz on it, and a server that says what the test wants. */
internal class Phone(val memory: Memory = Memory(), settings: AppSettings? = null) {
    val context: Application = ApplicationProvider.getApplicationContext()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings = settings ?: AppSettings(PreferenceDataStoreFactory.create { File(context.cacheDir, "settings-${System.nanoTime()}.preferences_pb") }, scope)
    var elapsed = 1_000_000L
    var wall = START - DAY
    var boot = 1
    /** The phone's own running time, or one that the test sets. */
    var real = false
    private val from = System.nanoTime()
    private fun running() = elapsed + if (real) (System.nanoTime() - from) / 1_000_000 else 0
    val clock = QuizClock(this.settings, ::running, { wall }, { boot })
    private val db = Room.inMemoryDatabaseBuilder(context, DauraDatabase::class.java).build()
    val people = People(db.docs(), DocWriter(db.docs(), scope), this.settings, db.prayers(), scope)

    val server = MockWebServer()
    var answer: (RecordedRequest) -> MockResponse = { MockResponse(404) }
    val requests = CopyOnWriteArrayList<RecordedRequest>()
    private val http = OkHttpClient()
    val reminders = QuizReminders(context, this.settings, clock, scope)
    val quiz: Quiz
    val live: LiveQuiz
    val books = PrayerBooks(ContentFiles(context))

    init {
        server.dispatcher = object : Dispatcher() { override fun dispatch(request: RecordedRequest): MockResponse { requests += request; return answer(request) } }
        server.start()
        val api = QuizApi(http, QuizAddress(server.url("/").toString()), clock)
        quiz = Quiz(api, QuizVault(memory), this.settings, people, reminders, clock, scope, ResultFiles(File(context.cacheDir, "results-${System.nanoTime()}")))
        live = LiveQuiz(api, quiz, clock, reminders, http, scope)
        people.start(FamilyRole.None, emptySet(), null)
    }

    /** Signed in to Family, as a parent. */
    var account: FamilyAccount? = null
    fun model() = QuizModel(quiz, live, reminders, books, QuizParent { account })
    fun close() { live.leave(); server.close() }
}

internal fun json(body: String, status: Int = 200) = MockResponse.Builder().code(status).body(body).build()

/** One end of a live round. Each connection the phone makes is in [open]. */
internal class Table {
    val open = CopyOnWriteArrayList<WebSocket>()
    val said = CopyOnWriteArrayList<String>()
    val response get() = MockResponse.Builder().webSocketUpgrade(object : WebSocketListener() {
        override fun onOpen(webSocket: WebSocket, response: Response) { open += webSocket }
        override fun onMessage(webSocket: WebSocket, text: String) { if (text == "ping") webSocket.send("pong") else said += text }
        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(code, null) }
    }).build()
    fun say(text: String) = open.last().send(text)
}
