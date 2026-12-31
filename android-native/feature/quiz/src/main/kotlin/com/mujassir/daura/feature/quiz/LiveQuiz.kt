package com.mujassir.daura.feature.quiz

import com.mujassir.daura.core.data.AppStart
import com.mujassir.daura.core.data.db.AppScope
import com.mujassir.daura.core.data.json.DauraJson
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener

/** A round as this phone sees it now. */
data class LiveState(
    val round: String = "",
    val stage: Stage = Stage.Idle,
    /** The server is answering. Otherwise the phone is trying to come back. */
    val isConnected: Boolean = false,
    val startsAt: Long = 0, val joined: Int = 0, val total: Int = 0, /** Empty until the server says which. */ val languages: List<String> = emptyList(), val name: String = "", val enrolled: Boolean = false, /** With a confirmed email. Only [enrolled] says that an admin approved them for the prize. */ val registered: Boolean = false,
    val question: LiveQuestion? = null,
    /** The position of this player's first question, more than 0 after joining late, and when it opens, until it has. */
    val first: Int = 0, val firstOpensAt: Long? = null,
    /** Why the server did not let this phone in, in its own words. */
    val problem: Problem? = null,
) {
    enum class Stage { Idle, /** Not let in yet. */ Entering, Waiting, Question, Finished, Cancelled, Refused }
    /** When this player's first question opens. */
    val opensAt get() = firstOpensAt ?: startsAt
    val isLate get() = first > 0
    data class Problem(val code: String, val text: String)
    val isOn get() = stage == Stage.Entering || stage == Stage.Waiting || stage == Stage.Question
}

/** A question and what was answered. Whether that was right is not known before the results. */
data class LiveQuestion(
    val index: Int, val total: Int, val text: QuizText, /** In this phone's own order. */ val options: List<QuizOption>, val opensAt: Long, val closesAt: Long,
    /** The last tap. Another one changes it until the time is up. */
    val choice: String? = null,
    /** The server has it, and not only the one before a change. */
    val isSent: Boolean = false,
    /** The server did not take it any more. */
    val isLate: Boolean = false,
    /** The server takes no more answers. */
    val isClosed: Boolean = false,
    /** Shown by the server's time from what was sent ahead. The server has not opened it itself yet, as far as this phone knows. */
    val isAhead: Boolean = false,
    /** When the next question comes, once the server has said so. */
    val pauseUntil: Long = 0,
) {
    /** Not answered in time. Whether an answer was right is known to nobody here. */
    val isMissed get() = choice == null || isLate
}

/**
 * The live round: joins, comes back after a lost connection, and keeps what the server said. It belongs to the app and not
 * to a screen, so turning or folding the phone changes nothing. After the app was stopped the round's key brings it back.
 */
@Singleton
class LiveQuiz @Inject constructor(private val api: QuizApi, private val quiz: Quiz, private val clock: QuizClock, private val reminders: QuizReminders, http: OkHttpClient, @AppScope private val scope: CoroutineScope) : AppStart {
    private val http = http.newBuilder().readTimeout(0, TimeUnit.MILLISECONDS).connectTimeout(5, TimeUnit.SECONDS).build()
    private val _state = MutableStateFlow(LiveState())
    val state: StateFlow<LiveState> = _state
    private var work: Job? = null
    /** The coming question, until it opens. It is nowhere else, so that nothing can show or read it out before. */
    @Volatile private var coming: Job? = null
    @Volatile private var socket: WebSocket? = null
    /** An answer waits to go out. */
    private val tapped = Channel<Unit>(Channel.CONFLATED)
    /** Asks the server for a sign of life at once. */
    private val poke = Channel<Unit>(Channel.CONFLATED)

    /** Joins, or comes back. Does nothing if this phone is already in that round. */
    @Synchronized fun enter(round: String) {
        if (_state.value.round == round && _state.value.isOn && work?.isActive == true) return
        leave()
        clock.forgetTrips()
        _state.value = LiveState(round, LiveState.Stage.Entering)
        work = scope.launch { run(round) }
    }

    /** The way back stays open until the round is over. */
    @Synchronized fun leave() {
        work?.cancel()
        work = null
        coming?.cancel()
        socket?.close(1000, null)
        socket = null
        _state.value = LiveState()
    }

    override fun onForeground() { poke.trySend(Unit) }

    /** The last tap counts, until the time is up. The same one again is ignored. */
    fun choose(index: Int, option: String) {
        var isNew = false
        _state.update { now ->
            val question = now.question
            isNew = now.stage == LiveState.Stage.Question && question?.index == index && question.choice != option && !question.isLate && !question.isClosed && clock.now() < question.closesAt && question.options.any { it.id == option }
            if (isNew) now.copy(question = question!!.copy(choice = option, isSent = false)) else now
        }
        if (isNew) tapped.trySend(Unit)
    }
    /** The answer the server has not confirmed yet. It counts the same one once, so saying it again does no harm. */
    private fun answer(to: WebSocket) {
        val question = _state.value.question?.takeIf { !it.isSent && !it.isLate && !it.isClosed } ?: return
        to.send(DauraJson.encodeToString(AnswerRequest("answer", question.index, question.choice ?: return)))
    }

    private enum class End { Over, Lost, Again }
    private sealed interface Event {
        data object Opened : Event
        data class Said(val text: String) : Event
        data object Gone : Event
    }

    private suspend fun run(round: String) {
        quiz.load()
        var lost = 0
        while (true) {
            var spoke = false
            val end = talk(round) { spoke = true }
            _state.update { it.copy(isConnected = false) }
            if (end == End.Over) return
            // Long after the last question there is nothing to come back to but the results.
            val known = quiz.now.next?.round?.takeIf { it.id == round }
            if (known != null && clock.now() > known.startsAt + known.length + 2 * RemindedRound.MINUTE) return finish()
            lost = if (spoke) 0 else lost + 1
            if (end == End.Lost) delay((400L * (lost + 1)).coerceAtMost(3_000))
        }
    }

    /** One connection, until it ends. */
    private suspend fun talk(round: String, onSpoke: () -> Unit): End {
        val events = Channel<Event>(Channel.UNLIMITED)
        val pings = ConcurrentLinkedQueue<Long>()
        val own = http.newWebSocket(api.play(round), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) { events.trySend(Event.Opened) }
            override fun onMessage(webSocket: WebSocket, text: String) {
                // Answered in turn, and at once.
                if (text == "pong") pings.poll()?.let { clock.travelled((System.nanoTime() - it) / 1_000_000) }
                events.trySend(Event.Said(text))
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { webSocket.close(1000, null); events.trySend(Event.Gone) }
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { events.trySend(Event.Gone) }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { events.trySend(Event.Gone) }
        })
        socket = own
        val isOpen = CompletableDeferred<Unit>()
        val pulse = scope.launch {
            isOpen.await()
            // A few at once, to know how long the way is. Then every few seconds, and as soon as the app is looked at again.
            var sent = 0
            while (true) { pings += System.nanoTime(); own.send("ping"); withTimeoutOrNull(if (++sent < 4) PULSE / 10 else PULSE) { poke.receive() } }
        }
        val isKnown = AtomicBoolean()
        val answers = scope.launch {
            // At once, and again as long as no reply comes. Before `welcome` the server does not know whose answer it is.
            while (true) { withTimeoutOrNull(REPLY) { tapped.receive() }; if (isKnown.get()) answer(own) }
        }
        try {
            while (true) {
                val event = withTimeoutOrNull(SILENCE) { events.receive() } ?: return End.Lost
                when (event) {
                    Event.Opened -> { own.send(DauraJson.encodeToString(hello(round))); isOpen.complete(Unit) }
                    Event.Gone -> return End.Lost
                    is Event.Said -> {
                        val message = LiveMessage.of(event.text) ?: continue
                        onSpoke()
                        hear(round, message)?.let { return it }
                        if (message is LiveMessage.Welcome) { isKnown.set(true); tapped.trySend(Unit) }
                    }
                }
            }
        } finally {
            pulse.cancel()
            answers.cancel()
            own.cancel()
            if (socket === own) socket = null
        }
    }

    private fun hello(round: String): JoinRequest {
        val me = quiz.now
        val key = me.keyOf(round)
        val isRegistered = me.token != null && me.next?.me?.of(round) != null
        return JoinRequest(
            "join", me.device, Quiz.PLATFORM, token = me.token.takeIf { key == null && isRegistered }, name = me.name.takeIf { key == null && !isRegistered }, key = key,
        )
    }

    /** null: go on. */
    private suspend fun hear(round: String, message: LiveMessage): End? {
        when (message) {
            is LiveMessage.Welcome -> {
                clock.heard(message.serverTime)
                quiz.joined(round, message.key)
                reminders.joined(round)
                _state.update {
                    it.copy(
                        // A question already on the screen stays until the server sends the one that is on now.
                        stage = if (it.stage == LiveState.Stage.Entering) LiveState.Stage.Waiting else it.stage, isConnected = true, startsAt = message.startsAt, joined = message.joined,
                        total = message.total, languages = message.languages, name = message.me?.name ?: it.name, enrolled = message.me?.enrolled ?: it.enrolled, registered = message.me?.registered ?: it.registered,
                        first = message.first, firstOpensAt = message.firstOpensAt,
                    )
                }
            }
            is LiveMessage.Count -> _state.update { it.copy(joined = message.joined) }
            is LiveMessage.Question -> {
                clock.heard(message.serverTime)
                // Sent ahead of its time, it waits, so that every phone shows it together.
                delay((message.opensAt - clock.now()).coerceIn(0, 10_000))
                ask(round, message)
            }
            is LiveMessage.Next -> {
                clock.heard(message.question.serverTime)
                coming?.cancel()
                // It opens on time also when the connection is slow or gone by then.
                coming = scope.launch { delay(message.question.opensAt - clock.now()); ask(round, message.question, isAhead = true) }
            }
            is LiveMessage.Accepted -> change(message.index) {
                // While the question is open, another choice than the last tap is what the server had before the change: that goes on being sent.
                if (!it.isClosed && it.choice != null && it.choice != message.choice) it.copy(isSent = false) else it.copy(choice = message.choice, isSent = true, isLate = false)
            }
            is LiveMessage.Late -> change(message.index) {
                // Too early by the server's clock, and not used up: it goes out again.
                if (it.isAhead && clock.now() < it.closesAt) it else it.copy(isLate = true)
            }
            is LiveMessage.Closed -> {
                clock.heard(message.serverTime)
                // The server's word on what was answered is the one that counts.
                change(message.index) { it.copy(choice = message.yourChoice, isSent = message.yourChoice != null, isLate = message.yourChoice == null && (it.isLate || it.choice != null), isClosed = true, pauseUntil = message.until) }
            }
            is LiveMessage.Finished -> { finish(); return End.Over }
            LiveMessage.Cancelled -> { _state.update { it.copy(stage = LiveState.Stage.Cancelled) }; return End.Over }
            is LiveMessage.Error -> return refused(round, message)
        }
        return null
    }

    /** The server's own question always wins over the one that was sent ahead, but takes no answer away. */
    private fun ask(round: String, message: LiveMessage.Question, isAhead: Boolean = false) {
        val options = message.options.shuffledFor(quiz.now.device, round, message.index)
        var isWaiting = false
        _state.update { now ->
            val shown = now.question
            if (now.round != round || !now.isOn || shown != null && (shown.index > message.index || isAhead && shown.index == message.index)) { isWaiting = false; return@update now }
            var before = shown?.takeIf { it.index == message.index }
            // The server was held up, and opens it later than it said. What it did not take can be answered again.
            if (before != null && message.closesAt > before.closesAt && clock.now() < message.closesAt) before = before.copy(choice = before.choice.takeIf { _ -> !before!!.isLate }, isLate = false, isClosed = false)
            // Tapped or changed while the connection was away or the question was only here, and the server may not have it yet.
            val waiting = before?.choice.takeIf { (message.yourChoice == null || before?.isSent != true) && before?.isLate != true && before?.isClosed != true }
            isWaiting = waiting != null && before?.isAhead == true && !before.isSent
            now.copy(
                stage = LiveState.Stage.Question, total = message.total,
                question = LiveQuestion(
                    message.index, message.total, message.text, options, message.opensAt, message.closesAt,
                    choice = waiting ?: message.yourChoice, isSent = if (waiting == null) message.yourChoice != null else waiting == message.yourChoice || before?.isSent == true,
                    isLate = before?.isLate == true && message.yourChoice == null, isClosed = before?.isClosed == true, isAhead = isAhead,
                ),
            )
        }
        // What was tapped before the server opened it goes out again now, not only after a while.
        if (isWaiting) tapped.trySend(Unit)
    }

    private fun change(index: Int, edit: (LiveQuestion) -> LiveQuestion) = _state.update { now -> now.question?.takeIf { it.index == index }?.let { now.copy(question = edit(it)) } ?: now }

    private fun finish() = _state.update { it.copy(stage = LiveState.Stage.Finished, isConnected = false) }

    private suspend fun refused(round: String, error: LiveMessage.Error): End {
        val hadKey = quiz.now.keyOf(round) != null
        when (error.code) {
            // Early by a moment, or the round moved.
            "not_open" -> {
                val opens = runCatching { quiz.refresh() }.map { quiz.now.next?.round?.takeIf { it.id == round }?.joinOpensAt }.getOrNull()
                if (opens != null && opens - clock.now() < 5_000) { delay((opens - clock.now()).coerceAtLeast(500)); return End.Again }
            }
            // Once more as at first, with the token or the name.
            "unknown_player" -> if (hadKey) { quiz.lostKey(); return End.Again } else if (quiz.now.token != null) quiz.forget()
            // The round ended while this phone was away.
            "closed" -> if (hadKey) { finish(); return End.Over }
        }
        _state.update { it.copy(stage = LiveState.Stage.Refused, isConnected = false, problem = LiveState.Problem(error.code, error.message.ifBlank { QuizApi.UNKNOWN })) }
        return End.Over
    }

    private companion object {
        const val PULSE = 5_000L
        const val REPLY = 1_500L
        const val SILENCE = 12_000L
    }
}
