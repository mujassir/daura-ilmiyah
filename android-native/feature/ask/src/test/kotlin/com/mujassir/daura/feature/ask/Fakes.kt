package com.mujassir.daura.feature.ask

import kotlinx.coroutines.flow.MutableSharedFlow

/** Recognisers that say what a test tells them to. What is given recorded sound answers from [answers], at once. */
internal class FakeEar(override var takesSound: Boolean = true) : SpeechEar {
    class Run(val language: String, val sound: Sound?, val hearer: Hearer) : Listening {
        var isFinished = false
        var isCancelled = false
        override fun finish() { isFinished = true }
        override fun cancel() { isCancelled = true }
    }
    override var exists = true
    val runs = mutableListOf<Run>()
    val last get() = runs.last()
    /** By the tag of the language, for those that hear the sound after the mic was let go. */
    val answers = mutableMapOf<String, Heard>()
    /** What they heard, by language: how many samples. */
    val samples = mutableMapOf<String, Int>()

    override fun listen(language: String, sound: Sound?, hearer: Hearer): Listening = Run(language, sound, hearer).also { run ->
        runs += run
        if (runs.size > 1 && sound != null) answers[language]?.let { answer ->
            samples[language] = generateSequence { sound.take() }.sumOf { it.size }
            hearer.onHeard(answer, true)
        }
    }
}

internal class FakeMicrophone : AskMicrophone {
    private var onSound: ((ShortArray) -> Unit)? = null
    var fails = false
    val isOn get() = onSound != null
    override val trouble = MutableSharedFlow<Any>(extraBufferCapacity = 1)
    override suspend fun start(onSound: (ShortArray) -> Unit) {
        if (fails) throw com.mujassir.daura.core.audio.mic.MicrophoneUnavailable()
        this.onSound = onSound
    }
    override fun stop() { onSound = null }
    fun speak(level: Short = 3000) { onSound?.invoke(ShortArray(640) { level }) }
}
