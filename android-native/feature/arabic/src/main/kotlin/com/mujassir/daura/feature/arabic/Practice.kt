package com.mujassir.daura.feature.arabic

import com.mujassir.daura.core.audio.arabic.ArabicPlayer
import com.mujassir.daura.core.audio.mic.Microphone
import com.mujassir.daura.core.audio.mic.PhoneEnd
import com.mujassir.daura.core.content.arabic.ArabicLine
import com.mujassir.daura.core.content.arabic.ArabicPart
import com.mujassir.daura.core.content.arabic.ArabicSide
import com.mujassir.daura.core.content.arabic.ArabicRoles
import com.mujassir.daura.reciteengine.LineProgress
import com.mujassir.daura.reciteengine.LineTurn
import com.mujassir.daura.reciteengine.Listening
import com.mujassir.daura.reciteengine.SaidWord
import com.mujassir.daura.reciteengine.judge
import java.io.IOException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Practising a dialogue out loud, alone or with a partner. The microphone notices when someone has said their line. If the
// speech checker is on the phone, the words are coloured as they are said, and a line with a red word is said again until
// it is right, or has been tried often enough. The learner's voice is held in memory for the report at the end, until the practice is closed: nothing is sent, and a file is
// only made when they share it.

/** How a dialogue is practised. */
internal sealed interface PracticeWay {
    data object Myself : PracticeWay
    /** One side of the dialogue, or one of its speakers; the app says the rest. */
    data class Side(val mine: ArabicSide) : PracticeWay
    /** Next to each other, with one microphone for both. */
    data object SideBySide : PracticeWay
    /** Opposite each other: each has half of the screen, turned to them, and the microphone nearest to them. */
    data object FaceToFace : PracticeWay

    val roles get() = when (this) { Myself -> ArabicRoles.Myself; is Side -> ArabicRoles.Side(mine); SideBySide, FaceToFace -> ArabicRoles.Partners }
    val isShared get() = roles == ArabicRoles.Partners

    /** As the way to the practice screen carries it: a side is its place among those of the dialogue. */
    fun name(lines: List<ArabicLine>) = if (this is Side) "$SIDE${ArabicSide.alone(lines).indexOf(mine)}" else toString()

    companion object {
        private const val SIDE = "Side"
        fun of(name: String?, lines: List<ArabicLine>): PracticeWay = when (name) {
            "$SideBySide" -> SideBySide.takeIf { ArabicSide.both(lines).isNotEmpty() }
            "$FaceToFace" -> FaceToFace.takeIf { ArabicSide.both(lines).isNotEmpty() }
            else -> name?.takeIf { it.startsWith(SIDE) }?.drop(SIDE.length)?.toIntOrNull()?.let(ArabicSide.alone(lines)::getOrNull)?.let(::Side)
        } ?: Myself
    }
}

/** What practice needs from the phone. */
internal interface PracticeStage {
    val mayListen: Boolean
    /** The speech checker is on the phone. It helps to hear when a line is said, also when the words are not coloured. */
    val hasModel: Boolean
    /** The words are coloured by how they were said. */
    val colours: Boolean
    /** The app says each of the learner's lines once before it listens. */
    val playsFirst: Boolean
    /** A line with a wrong word is played, and then said again. */
    val repeats: Boolean
    /** Says a line to its end. false: something stopped it, or it could not play. */
    suspend fun say(item: ArabicPlayer.Item): Boolean
    fun hush()

    /**
     * Turns the microphone on until [close]. [onSound] is called on another thread, with when the sound began on the clock of
     * [now]. Throws an [IOException] when it cannot be used.
     */
    suspend fun open(onSound: (ShortArray, Long) -> Unit)
    fun close()
    /** The learner speaks now, at this [end] of the phone. false: a call or another app has the sound. */
    fun turn(end: PhoneEnd?): Boolean
    /** What was said in 16 kHz sound; null if the speech checker cannot tell. */
    suspend fun hear(sound: FloatArray): Listening?
    /** In nanoseconds. */
    fun now(): Long
}

/** What the microphone heard in one line, as 16 kHz sound, and when each word had been said in it. */
internal class Voice(val sound: FloatArray, val ends: List<Double?>, /** From the first to the last thing said; null if the speech checker did not listen. */ val said: ClosedFloatingPointRange<Double>?)

/** Goes through a dialogue, line by line. All functions are for the main thread, which [scope] is on too. */
internal class Practice(val way: PracticeWay, val items: List<ArabicPlayer.Item>, private val stage: PracticeStage, private val scope: CoroutineScope, private val work: CoroutineDispatcher = Dispatchers.Default) {
    enum class Phase {
        Ready,
        /** The app says the line: its own, or one it was asked to say first. */
        Speaking,
        Listening,
        /** The line has just been said. */
        Heard,
        Paused, Finished,
    }

    data class State(
        val phase: Phase = Phase.Ready,
        val index: Int = 0,
        /** The voice of this turn has begun. */
        val hasStarted: Boolean = false,
        /** Without it the learner taps when a line is said. */
        val hasMicrophone: Boolean = true,
        /** Sound is coming in. A microphone takes a moment to start, and what is said before that is lost. */
        val isHearing: Boolean = false,
        /** The speech checker follows the words. */
        val follows: Boolean = false,
        /** How far the learner is with this line. */
        val progress: LineProgress = LineProgress(),
        /** How often this line was said with a wrong word, and is said again. */
        val repeats: Int = 0,
        /** How the words of a line were said, by its place in the dialogue. */
        val said: Map<Int, List<SaidWord?>> = emptyMap(),
        /** The learner's own voice in each line, for the report. */
        val voices: Map<Int, Voice> = emptyMap(),
        /** How long the practice took, once it is finished. */
        val seconds: Double = 0.0,
        /** The side of the partner at the top of the phone, or on the right. */
        val far: ArabicSide = ArabicSide.Everyone,
    ) {
        /** The word they are saying, or say next; null without a speech checker to follow them. */
        val word: Int? get() = progress.said.takeIf { phase == Phase.Listening && follows }
    }

    /** The two sides of the dialogue, if it has them. */
    val sides = ArabicSide.both(items.map { it.line })
    // Whoever speaks first holds the near end of the phone.
    private val _state = MutableStateFlow(State(far = items.firstNotNullOfOrNull { item -> sides.firstOrNull { item.line.part != ArabicPart.Everyone && it.says(item.line) } }.let { first -> sides.firstOrNull { it != first } } ?: ArabicSide.Everyone))
    val state: StateFlow<State> = _state
    private val _levels = MutableStateFlow<List<Float>>(emptyList())
    /** How loud the voice was over the last moments, from 0 to 1. Apart from the state, as it changes 25 times a second. */
    val levels: StateFlow<List<Float>> = _levels

    private var job: Job? = null
    private var watch: Job? = null
    private var opener: Job? = null
    private var turn = LineTurn(emptyList())
    /** How loud the room was in the last turn. */
    private var room: Float? = null
    /** Sound still on its way from an earlier turn, or an earlier microphone, is left out. */
    private var turnNumber = 0
    private var microphoneNumber = 0
    /** When the practice and the turn began, and when sound last came in. */
    private var began = 0L
    private var from = 0L
    private var lastSound = 0L
    /** It failed again and again: the learner taps, unless it starts after all. */
    private var isDeaf = false
    private var isChecking = false
    private var isOpen = false

    fun line(state: State) = items[state.index].line
    /** Whose turn it is; null for the app. */
    fun speaker(state: State) = speaker(line(state))
    fun speaker(line: ArabicLine) = way.roles.speaker(line, sides)
    /** The name of who speaks now, where the sides go by name. A partner can have several. */
    fun character(state: State) = speaker(state)?.who?.let { line(state).who }
    /** The side of the partner at the near end of the phone, or on the left. */
    fun near(state: State) = sides.firstOrNull { it != state.far } ?: ArabicSide.Everyone

    /** The line a seat says now, or else its next one, or its last. For its character's name. */
    fun line(side: ArabicSide?, index: Int): ArabicLine? {
        val isTheirs = { item: ArabicPlayer.Item -> speaker(item.line).let { it == side || side != null && it == ArabicSide.Everyone } }
        return (items.drop(index).firstOrNull(isTheirs) ?: items.take(index).lastOrNull(isTheirs))?.line
    }

    /** The words of a line in their colours: as they come, and checked once more when it is over. */
    fun marks(state: State): List<SaidWord?>? {
        val now = state.progress.takeIf { it.said > 0 && stage.colours }?.marks
        val said = state.said[state.index] ?: return now
        if (state.phase != Phase.Listening) return said
        // Said again: what was wrong stays red until the word comes once more.
        return said.mapIndexed { index, mark -> now?.getOrNull(index) ?: mark.takeIf { it == SaidWord.Wrong } }
    }

    fun begin() {
        if (isOpen) return
        isOpen = true
        began = stage.now()
        go(0)
    }

    fun close() {
        isOpen = false
        halt()
        closeMicrophone()
    }

    fun pause() {
        if (_state.value.phase in setOf(Phase.Paused, Phase.Finished, Phase.Ready)) return
        halt()
        closeMicrophone()
        _state.update { it.copy(phase = Phase.Paused) }
    }

    fun resume() { if (_state.value.phase == Phase.Paused) go(_state.value.index) }

    fun again() {
        _state.update { it.copy(said = emptyMap(), voices = emptyMap()) }
        began = stage.now()
        go(0)
    }

    fun back() { if (_state.value.index > 0) go(_state.value.index - 1) }

    /** The learner says the line is done, or the app's line is skipped. */
    fun skip() {
        val now = _state.value
        if (now.phase == Phase.Finished || now.phase == Phase.Ready) return
        if (now.phase == Phase.Listening && now.hasStarted) check()
        go(now.index + 1)
    }

    /** The partners sit the other way round. */
    fun swap() {
        _state.update { it.copy(far = near(it)) }
        // The other microphone.
        if (way == PracticeWay.FaceToFace && _state.value.phase == Phase.Listening) go(_state.value.index)
    }

    /** The app says the learner's line, and then it is their turn again. */
    fun hearLine() {
        halt()
        job = scope.launch { if (say()) listen(afterApp = true) }
    }

    private fun halt() {
        job?.cancel()
        job = null
        stage.hush()
        stopListening()
    }

    private fun go(index: Int, afterApp: Boolean = false) {
        halt()
        if (!isOpen) return
        if (index !in items.indices) {
            closeMicrophone()
            _state.update { it.copy(phase = Phase.Finished, seconds = (stage.now() - began) / 1e9) }
            return
        }
        _state.update { it.copy(index = index, progress = LineProgress(), repeats = 0) }
        openMicrophone()
        job = scope.launch {
            if (speaker(_state.value) != null) {
                if (!stage.playsFirst) listen(afterApp) else if (say()) listen(afterApp = true)
            } else if (say()) {
                // Whoever answers may do so at once.
                if (items.getOrNull(index + 1)?.let { speaker(it.line) } == null) delay(250)
                go(index + 1, afterApp = true)
            }
        }
    }

    /** What cannot be said pauses practice: it must not go on under the message that says why. */
    private suspend fun say(): Boolean {
        _state.update { it.copy(phase = Phase.Speaking) }
        return stage.say(items[_state.value.index]).also { if (!it) { closeMicrophone(); _state.update { state -> state.copy(phase = Phase.Paused) } } }
    }

    // The microphone

    /**
     * It stays on from line to line: starting it takes a moment, and people answer the moment a line ends. What it hears while
     * the app speaks is thrown away.
     */
    private fun openMicrophone() {
        if (opener != null || !stage.mayListen) return
        val number = ++microphoneNumber
        opener = scope.launch {
            try {
                stage.open { sound, nanos -> scope.launch { hear(sound, nanos, number) } }
            } catch (_: IOException) {
                // Tried again while listening.
            }
        }
    }

    private fun closeMicrophone() {
        microphoneNumber++
        opener?.cancel()
        opener = null
        stage.close()
        _state.update { it.copy(isHearing = false) }
    }

    private fun listen(afterApp: Boolean = false) {
        // It may have been allowed meanwhile, in Settings.
        openMicrophone()
        val number = ++turnNumber
        val now = _state.value
        turn = LineTurn(line(now).spokenWords, room)
        isChecking = false
        // The app's voice is still in the air for a moment.
        from = stage.now() + if (afterApp) ECHO else 0
        _levels.value = emptyList()
        _state.update {
            // One that is said again keeps its colours and its voice until there are new ones.
            val isAgain = it.repeats > 0
            it.copy(
                phase = Phase.Listening, hasStarted = false, said = if (isAgain) it.said else it.said - it.index, voices = if (isAgain) it.voices else it.voices - it.index, progress = LineProgress(),
                follows = stage.mayListen && stage.hasModel, hasMicrophone = stage.mayListen && !isDeaf,
            )
        }
        if (!stage.mayListen) return
        val end = if (way != PracticeWay.FaceToFace) null else if (speaker(now) == now.far) PhoneEnd.Top else PhoneEnd.Bottom
        if (!stage.turn(end)) return pause()
        watch = scope.launch { keepListening(number) }
    }

    /** A microphone can fail to start, or go silent. Then it is started again. */
    private suspend fun keepListening(number: Int) {
        lastSound = stage.now()
        var failures = 0
        while (number == turnNumber) {
            delay(500)
            if (number != turnNumber) return
            if (stage.now() - lastSound <= 1_000_000_000) continue
            if (++failures > 4) {
                isDeaf = true
                closeMicrophone()
                _state.update { it.copy(hasMicrophone = false, follows = false) }
                return
            }
            closeMicrophone()
            openMicrophone()
            lastSound = stage.now()
        }
    }

    private fun stopListening() {
        turnNumber++
        watch?.cancel()
        watch = null
        if (_state.value.phase == Phase.Listening) room = turn.room
        _levels.value = emptyList()
        _state.update { it.copy(hasStarted = false) }
    }

    /** Takes in what the microphone heard, whoever's turn it is. */
    private fun hear(sound: ShortArray, nanos: Long, number: Int) {
        if (number != microphoneNumber) return
        if (!_state.value.isHearing) {
            // It gives pure silence while it starts.
            if (sound.all { it == 0.toShort() }) return
            isDeaf = false
            _state.update { it.copy(isHearing = true, hasMicrophone = true) }
        }
        lastSound = stage.now()
        if (_state.value.phase != Phase.Listening) return
        val early = ((from - nanos) * Microphone.RATE / 1_000_000_000).coerceAtLeast(0)
        if (early >= sound.size) return
        val piece = FloatArray(sound.size - early.toInt()) { sound[it + early.toInt()] / 32768f }
        val isOver = turn.add(piece)
        _levels.update { it.takeLast(LEVELS - 1) + turn.level.toFloat() }
        if (turn.hasStarted != _state.value.hasStarted) _state.update { it.copy(hasStarted = turn.hasStarted) }
        if (!_state.value.follows) { if (isOver) done(); return }
        if (turn.isDue && !isChecking) follow()
    }

    /** Lets the speech checker hear how far they are. */
    private fun follow() {
        isChecking = true
        turn.willCheck()
        val sound = turn.sound
        val number = turnNumber
        val turn = turn
        scope.launch {
            val heard = stage.hear(sound)?.let { withContext(work) { turn.read(it) } }
            if (number != turnNumber || _state.value.phase != Phase.Listening) return@launch
            isChecking = false
            // Without it, how loud it is still tells when a line is over.
            if (heard == null) { _state.update { it.copy(follows = false) }; return@launch }
            val isOver = turn.check(heard, sound.size)
            _state.update { it.copy(progress = turn.progress, hasStarted = turn.hasStarted) }
            if (isOver) done()
        }
    }

    /** Keeps the voice of this line, and colours its words once more while practice goes on. null: they are not checked. */
    private fun check(): Job? {
        val index = _state.value.index
        val voice = Voice(turn.sound, turn.ends, turn.voice)
        val follows = _state.value.follows
        _state.update { it.copy(voices = it.voices + (index to voice), said = it.said - index) }
        if (!stage.colours || !follows || voice.sound.size <= Microphone.RATE / 5) return null
        val checking = scope.launch {
            val heard = stage.hear(voice.sound)?.takeIf { !it.isEmpty } ?: return@launch
            val marks = withContext(work) { heard.judge(items[index].line.spokenWords) }
            // Not when they are saying it again by now.
            if (isOpen && _state.value.voices[index] === voice) _state.update { it.copy(said = it.said + (index to marks)) }
        }
        lastCheck = checking
        return checking
    }

    private var lastCheck: Job? = null
    /** When the last line said has its colours too. */
    suspend fun settled() { lastCheck?.join() }

    private fun done() {
        val index = _state.value.index
        val shows = stage.colours && _state.value.follows
        val checking = check()
        stopListening()
        _state.update { it.copy(phase = Phase.Heard) }
        job = scope.launch {
            // Long enough to see the colours.
            delay(if (shows) 1300 else 450)
            if (stage.repeats && _state.value.repeats < REPEATS) {
                checking?.join()
                if (_state.value.said[index].orEmpty().any { it == SaidWord.Wrong }) {
                    _state.update { it.copy(repeats = it.repeats + 1) }
                    if (say()) listen(afterApp = true)
                    return@launch
                }
            }
            go(index + 1)
        }
    }

    companion object {
        /** How often a line with a wrong word is said again. After that practice goes on, as the speech checker can be wrong too. */
        const val REPEATS = 2
        /** How many moments [levels] holds. */
        const val LEVELS = 24
        private const val ECHO = 100_000_000L
    }
}
