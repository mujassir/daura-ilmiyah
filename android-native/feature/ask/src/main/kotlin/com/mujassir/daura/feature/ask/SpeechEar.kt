package com.mujassir.daura.feature.ask

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.mujassir.daura.core.audio.mic.Microphone
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.LinkedBlockingQueue
import javax.inject.Inject
import kotlin.concurrent.thread

/** What a recogniser made of the sound, and how sure it is, from 0 to 1. 0 also when it does not say. */
data class Heard(val text: String = "", val confidence: Double = 0.0) {
    val isEmpty get() = text.isBlank()
    /** What was said before a pause, and after it. */
    operator fun plus(next: Heard) = when {
        next.isEmpty -> this
        isEmpty -> next
        else -> Heard("${text.trim()} ${next.text.trim()}", if (confidence == 0.0 || next.confidence == 0.0) maxOf(confidence, next.confidence) else (confidence + next.confidence) / 2)
    }
}

/** Recorded sound on its way to a recogniser, as [Microphone] gives it. What is given before anyone listens waits. */
class Sound() {
    /** All of it at once. */
    constructor(pieces: List<ShortArray>) : this() { pieces.forEach(::give); end() }

    private val queue = LinkedBlockingQueue<ShortArray>()
    fun give(piece: ShortArray) { if (piece.isNotEmpty()) queue.put(piece) }
    fun end() = queue.put(END)
    /** Waits for the next piece. null at the end. */
    fun take(): ShortArray? = queue.take().takeIf { it !== END }
    private companion object { val END = ShortArray(0) }
}

/** What a recogniser tells, on the main thread. After the last words, or a problem, nothing more comes. */
interface Hearer {
    /** It hears now. */
    fun onReady() {}
    fun onLoudness(decibels: Float) {}
    /** All the words so far. */
    fun onHeard(heard: Heard, isLast: Boolean)
    /** One of the errors of [SpeechRecognizer]. */
    fun onProblem(code: Int)
}

interface Listening {
    /** No more is said: the last words follow. Sound that was given ends by itself. */
    fun finish()
    fun cancel()
}

/** The phone's own speech recognition, for one language at a time. For the main thread. */
interface SpeechEar {
    val exists: Boolean
    /** It can be given recorded sound, instead of listening by itself. */
    val takesSound: Boolean
    fun listen(language: String, sound: Sound?, hearer: Hearer): Listening
}

class PhoneEar @Inject constructor(@ApplicationContext private val context: Context) : SpeechEar {
    override val exists get() = SpeechRecognizer.isRecognitionAvailable(context)
    override val takesSound get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

    override fun listen(language: String, sound: Sound?, hearer: Hearer): Listening = Run(language, sound, hearer)

    private inner class Run(language: String, private val sound: Sound?, private val hearer: Hearer) : Listening, RecognitionListener {
        private val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
        private val pipe = if (sound != null) ParcelFileDescriptor.createPipe() else null
        private var before = Heard()
        private var isOver = false

        init {
            recognizer.setRecognitionListener(this)
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, language).putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                // It ends when the finger is lifted, not at a pause. Not every recogniser heeds this.
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, PAUSE)
                .putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, PAUSE)
            if (pipe != null && sound != null && takesSound) {
                intent.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, pipe[0])
                    .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
                    .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                    .putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, Microphone.RATE)
                    // Through pauses, to the end of the sound.
                    .putExtra(RecognizerIntent.EXTRA_SEGMENTED_SESSION, RecognizerIntent.EXTRA_AUDIO_SOURCE)
                feed(sound, pipe[1])
            }
            recognizer.startListening(intent)
        }

        private fun feed(sound: Sound, into: ParcelFileDescriptor) = thread(name = "Ask sound") {
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(into).use { out ->
                    while (true) {
                        val piece = sound.take() ?: break
                        out.write(ByteBuffer.allocate(piece.size * 2).order(ByteOrder.LITTLE_ENDIAN).apply { asShortBuffer().put(piece) }.array())
                    }
                }
            } catch (_: IOException) {} // The recogniser has stopped reading.
        }

        override fun finish() { if (!isOver && sound == null) recognizer.stopListening() }
        override fun cancel() = close()

        /** The reading end is closed only here: the recogniser gets it a moment after it was asked to start. */
        private fun close() {
            if (isOver) return
            isOver = true
            recognizer.destroy()
            sound?.end()
            runCatching { pipe?.get(0)?.close() }
        }

        private fun heard(results: Bundle?): Heard {
            // Arabic can come with an invisible mark for its direction.
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty().filter { it != '\u200F' && it != '\u200E' }
            return Heard(text.trim(), results?.getFloatArray(SpeechRecognizer.CONFIDENCE_SCORES)?.firstOrNull()?.toDouble()?.coerceIn(0.0, 1.0) ?: 0.0)
        }
        private fun last(heard: Heard) { if (!isOver) { close(); hearer.onHeard(heard, true) } }

        override fun onReadyForSpeech(params: Bundle?) { if (!isOver) hearer.onReady() }
        override fun onRmsChanged(rms: Float) { if (!isOver) hearer.onLoudness(rms) }
        override fun onPartialResults(results: Bundle?) { if (!isOver) hearer.onHeard(before + heard(results), false) }
        override fun onSegmentResults(results: Bundle) { before += heard(results); if (!isOver) hearer.onHeard(before, false) }
        override fun onEndOfSegmentedSession() = last(before)
        override fun onResults(results: Bundle?) = last(before + heard(results))
        override fun onError(error: Int) { if (!before.isEmpty) last(before) else if (!isOver) { close(); hearer.onProblem(error) } }
        override fun onBeginningOfSpeech() {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(type: Int, params: Bundle?) {}
    }

    private companion object { const val PAUSE = 10_000L }
}
