package com.mujassir.daura.feature.ask

import android.speech.SpeechRecognizer
import com.mujassir.daura.core.audio.mic.Microphone
import com.mujassir.daura.core.audio.mic.MicrophoneUnavailable
import javax.inject.Inject
import kotlin.math.log10
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** The microphone of the app, for Auto. */
interface AskMicrophone {
    /** Throws [MicrophoneUnavailable]. [onSound] is called on a thread of its own. */
    suspend fun start(onSound: (ShortArray) -> Unit)
    fun stop()
    /** Something else took the sound. */
    val trouble: Flow<Any>
}

class PhoneMicrophone @Inject constructor(private val microphone: Microphone) : AskMicrophone {
    override suspend fun start(onSound: (ShortArray) -> Unit) = microphone.start { sound, _ -> onSound(sound) }
    override fun stop() = microphone.stop()
    override val trouble get() = microphone.trouble
}

/**
 * Turns a spoken question, or a recited ayah, into words for the search, while the mic is held.
 *
 * No recogniser finds out which language is spoken: each is told one. So in Auto the app records the sound itself, gives it to one
 * recogniser while someone speaks, and to the others once the mic is let go. The one that is surest of what it heard is right.
 * They follow one another, as a phone need not have more than one at a time. That needs Android 13; before it, and when a
 * language is chosen, the recogniser listens by itself.
 *
 * For the main thread.
 */
class AskVoice @Inject constructor(private val ear: SpeechEar, private val microphone: AskMicrophone, private val roman: AskRomanUrdu) {
    enum class Language(val key: String, val title: String, /** On its button, in its own letters. */ val ownName: String, val tag: String) {
        English("english", "English", "English", "en-US"), Urdu("urdu", "Urdu", "اردو", "ur-PK"), Arabic("arabic", "Arabic", "العربية", "ar-SA");
        companion object { fun of(key: String) = entries.firstOrNull { it.key == key } }
    }

    /** [Heard]: the mic was let go, and the last words are still coming. */
    enum class Phase { Idle, Listening, Heard }
    data class State(
        val phase: Phase = Phase.Idle,
        /** The words so far. */
        val text: String = "",
        /** How loud it is, the newest last, each from 0 to 1. */
        val levels: List<Float> = QUIET,
        /** The microphone gives sound. It takes a moment to turn on. */
        val isHearing: Boolean = false,
        /** Nobody spoke, or nothing could be made out. */
        val heardNothing: Boolean = false,
        /** The mic was let go before it gave any sound. */
        val wasTooSoon: Boolean = false,
        val problem: String? = null,
    ) { val isOn get() = phase != Phase.Idle }

    /** What was said, in the language it was heard in, and what the recognisers of the others made of it. */
    data class Spoken(
        val text: String, val language: Language, val others: Map<Language, String> = emptyMap(),
        /** The language was found out, not chosen. */
        val wasFound: Boolean = false,
    ) {
        /** Another language was meant. */
        fun meant(one: Language) = others[one]?.let { Spoken(it, one, others - one + (language to text), wasFound) } ?: this
    }

    private val scope = MainScope()
    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state
    val exists get() = ear.exists
    /** The same sound can be given to each language in turn. */
    val hasAuto get() = ear.takesSound

    private var isAuto = false
    private var language = Language.English
    private var onQuestion: (Spoken) -> Unit = {}
    /** null when the recogniser is not at work now. */
    private var listening: Listening? = null
    /** Everything recorded, in Auto. */
    private val recording = ArrayList<ShortArray>()
    @Volatile private var sound: Sound? = null
    /** What is certain by now: a recogniser may stop at a pause, and is then started again. */
    private var settled = Heard()
    private var partial = Heard()
    private var problem: Int? = null
    private var restarts = 0
    private var last = CompletableDeferred<Unit>()
    private val jobs = ArrayList<Job>()
    /** Goes up with each start and stop, so that what comes late from an earlier one is not used. */
    @Volatile private var turn = 0

    /** Listens until [finish], which gives the words to [onQuestion], or [stop]. [chosen] null finds the language out; the words so far are then in [live]. */
    fun start(chosen: Language?, live: Language = Language.English, onQuestion: (Spoken) -> Unit) {
        stop()
        if (!exists) { _state.value = State(problem = "This phone has no speech recognition. You can type your question."); return }
        val turn = ++turn
        this.onQuestion = onQuestion
        isAuto = chosen == null && hasAuto
        language = chosen ?: live
        settled = Heard(); partial = Heard(); problem = null; restarts = 0
        last = CompletableDeferred()
        _state.value = State(Phase.Listening)
        if (isAuto) {
            sound = Sound()
            jobs += scope.launch { microphone.trouble.collect { if (turn == this@AskVoice.turn && _state.value.phase == Phase.Listening) stop() } }
            jobs += scope.launch {
                try { microphone.start { piece -> record(piece, turn) } } catch (reason: MicrophoneUnavailable) {
                    if (turn == this@AskVoice.turn) { stop(); _state.update { it.copy(problem = reason.message) } }
                }
            }
        }
        listen()
        jobs += scope.launch { delay(LONGEST); finish() }
    }

    /** On the microphone's thread. */
    private fun record(piece: ShortArray, turn: Int) {
        synchronized(recording) {
            if (turn != this.turn) return
            recording += piece
            sound?.give(piece)
        }
        val level = loudness(piece)
        scope.launch { if (turn == this@AskVoice.turn) hearing(level) }
    }

    private fun hearing(level: Float?) = _state.update {
        if (it.phase != Phase.Listening) it else it.copy(isHearing = true, levels = if (level == null) it.levels else it.levels.drop(1) + level)
    }

    private fun listen() {
        val turn = turn
        listening = ear.listen(language.tag, sound, object : Hearer {
            override fun onReady() { if (!isAuto && turn == this@AskVoice.turn) hearing(null) }
            override fun onLoudness(decibels: Float) { if (!isAuto && turn == this@AskVoice.turn) hearing(((decibels + 2) / 12).coerceIn(0f, 1f)) }
            override fun onHeard(heard: Heard, isLast: Boolean) {
                if (turn != this@AskVoice.turn) return
                if (!isAuto) hearing(null)
                // The last result can come without the words that were there before it.
                if (!isLast || !heard.isEmpty) partial = heard
                _state.update { it.copy(text = written(settled + partial, language).text) }
                if (isLast) over()
            }
            override fun onProblem(code: Int) {
                if (turn != this@AskVoice.turn) return
                if (code !in SILENCE) problem = code
                over()
            }
        })
    }

    /** The recogniser has stopped: by itself at a pause, or because the mic was let go. */
    private fun over() {
        settled += partial
        partial = Heard()
        listening = null
        if (_state.value.phase != Phase.Listening) { last.complete(Unit); return }
        problem?.let { code ->
            // The others may still do better with the recording, and words that are there already are kept.
            if (code !in PASSING) { if (!isAuto && settled.isEmpty) { stop(); _state.update { it.copy(problem = said(code, language.title)) } }; return }
        }
        if (++restarts > MOST_RESTARTS) return
        problem = null
        // What is said from now on waits for the next one.
        if (isAuto) synchronized(recording) { sound = Sound() }
        val turn = turn
        jobs += scope.launch { delay(150); if (turn == this@AskVoice.turn && _state.value.phase == Phase.Listening) listen() }
    }

    /** The mic was let go: waits for the last words, finds the language, and gives the question. */
    fun finish() {
        if (_state.value.phase != Phase.Listening) return
        if (!_state.value.isHearing) { stop(); _state.update { it.copy(wasTooSoon = true) }; return }
        _state.update { it.copy(phase = Phase.Heard, levels = QUIET) }
        if (isAuto) { microphone.stop(); synchronized(recording) { sound?.end() } }
        val turn = turn
        listening?.finish() ?: last.complete(Unit)
        jobs += scope.launch {
            withTimeoutOrNull(if (_state.value.text.isEmpty()) FIRST_WAIT else WORD_WAIT) { last.await() }
            if (turn != this@AskVoice.turn) return@launch
            listening?.cancel()
            listening = null
            val heard = mutableMapOf(language to written(settled + partial, language))
            if (isAuto && !isCertain(heard.getValue(language), language)) {
                val pieces = synchronized(recording) { recording.toList() }
                // Each gets the whole recording. The words so far are there already, so none is waited for long.
                withTimeoutOrNull(OTHERS_WAIT) { for (one in Language.entries) if (one != language) heard[one] = again(one, pieces) { heard[one] = it } }
                if (turn != this@AskVoice.turn) return@launch
            }
            val found = if (isAuto) best(heard) else language.takeIf { heard.getValue(it).isEmpty.not() }
            val give = this@AskVoice.onQuestion
            val why = problem
            stop()
            if (found != null) give(Spoken(heard.getValue(found).text, found, heard.filter { it.key != found && !it.value.isEmpty }.mapValues { it.value.text }, isAuto))
            else if (why != null && heard.values.all { it.isEmpty }) _state.update { it.copy(problem = said(why, if (isAuto) "Speech" else language.title)) }
            else _state.update { it.copy(heardNothing = true) }
        }
    }

    /** What another language makes of the same sound. */
    private suspend fun again(one: Language, pieces: List<ShortArray>, onWords: (Heard) -> Unit): Heard {
        val done = CompletableDeferred<Unit>()
        var words = Heard()
        val again = ear.listen(one.tag, Sound(pieces), object : Hearer {
            override fun onHeard(heard: Heard, isLast: Boolean) { words = written(heard, one); onWords(words); if (isLast) done.complete(Unit) }
            override fun onProblem(code: Int) { done.complete(Unit) }
        })
        try { withTimeoutOrNull(EACH_WAIT) { done.await() } } finally { again.cancel() }
        return words
    }

    /** Some recognisers write Urdu in Latin letters. It is shown, and searched for, in Urdu. */
    internal fun written(heard: Heard, language: Language) = if (language == Language.Urdu) heard.copy(text = roman.heard(heard.text)) else heard

    fun stop() {
        turn++
        jobs.forEach { it.cancel() }
        jobs.clear()
        listening?.cancel()
        listening = null
        if (isAuto) microphone.stop()
        synchronized(recording) { sound?.end(); sound = null; recording.clear() }
        _state.value = State()
    }
    /** Search is left for good. */
    fun close() { stop(); scope.cancel() }
    fun refused() { _state.value = State(problem = "To ask by voice, allow the microphone for Daura in the phone’s settings.") }
    fun seen() = _state.update { it.copy(problem = null) }
    /** Before a new search by typing, so that an old "Nothing was heard" is not shown again. */
    fun forget() = _state.update { it.copy(heardNothing = false, wasTooSoon = false) }

    private fun said(code: Int, who: String) = when (code) {
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED, SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "$who could not be heard on this phone. You can type your question."
        SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT, SpeechRecognizer.ERROR_SERVER, SpeechRecognizer.ERROR_SERVER_DISCONNECTED -> "The phone’s speech recognition could not be reached. Check your connection, or type your question."
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "To ask by voice, allow the microphone for Daura and for speech recognition in the phone’s settings."
        else -> "Your question could not be heard. Please try again, or type it."
    }

    companion object {
        const val BARS = 13
        private val QUIET = List(BARS) { 0f }
        /** Then the question is taken as it is. */
        private const val LONGEST = 58_000L
        /** After the mic is let go: how long to wait for the last words, and for the first ones when there are none yet. */
        private const val WORD_WAIT = 1_500L
        private const val FIRST_WAIT = 2_500L
        private const val EACH_WAIT = 3_000L
        private const val OTHERS_WAIT = 5_000L
        private const val MOST_RESTARTS = 20
        /** Not a problem, only nothing said. */
        private val SILENCE = setOf(SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT)
        /** Gone when it is tried again: the last one had not ended yet. */
        private val PASSING = setOf(SpeechRecognizer.ERROR_RECOGNIZER_BUSY, SpeechRecognizer.ERROR_CLIENT)

        // Which language

        /** Nothing would change by asking the others. */
        internal fun isCertain(heard: Heard, language: Language) = heard.confidence >= 0.9 && familiar(heard.text, language) >= 0.5

        /** The language whose recogniser is surest. Words that belong to it settle it when two are about as sure. */
        internal fun best(all: Map<Language, Heard>): Language? {
            val heard = all.filter { !it.value.isEmpty }
            fun score(one: Language) = heard.getValue(one).let { it.confidence + 0.25 * familiar(it.text, one) }
            val best = Language.entries.filter { it in heard }.maxByOrNull(::score) ?: return null
            val words = heard.getValue(best)
            // When the recogniser of the language spoken did not work, what the others made of it is nonsense. Not every
            // recogniser says how sure it is: then there are only the words.
            return best.takeIf { if (words.confidence > 0) score(best) >= 0.4 else familiar(words.text, best) >= 0.3 }
        }

        /** The share of the words that are common in questions, from 0 to 1. */
        internal fun familiar(text: String, language: Language): Double {
            val words = AskLibrary.words(text)
            return if (words.isEmpty()) 0.0 else words.count { it in common.getValue(language) }.toDouble() / words.size
        }

        private val common: Map<Language, Set<String>> = mapOf(
            Language.English to "the a an of to in on is are what where when how does do say says about show me open find tell quran surah ayah ayat verse verses hadith dua prayer times patience parents for and with my",
            Language.Urdu to "کے کی کا کو میں ہے ہیں کیا کہاں کیسے کون سے پر اور بارے آیات آیت حدیث احادیث دعا نماز سورہ سورۃ قرآن اوقات دکھاؤ دکھائیں کھولو کھولیں والدین صبر",
            Language.Arabic to "في عن من ما ماذا اين كيف على الى هل هو هي ان الله الصبر الوالدين ايات اية حديث احاديث دعاء الصلاة سورة القرآن اوقات افتح الذين انا قل",
        ).mapValues { AskLibrary.words(it.value).toSet() }

        /** From 0 to 1, for the moving bars. */
        internal fun loudness(sound: ShortArray): Float {
            if (sound.isEmpty()) return 0f
            val power = sound.sumOf { val one = it / 32768.0; one * one } / sound.size
            return ((10 * log10(power + 1e-9) + 50) / 40).toFloat().coerceIn(0f, 1f)
        }
    }
}
