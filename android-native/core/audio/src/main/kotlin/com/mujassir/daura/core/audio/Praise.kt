package com.mujassir.daura.core.audio

import android.content.Context
import android.media.AudioManager
import android.net.Uri
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.SupportLanguage
import com.mujassir.daura.core.data.settings.SupportLanguages
import com.mujassir.daura.core.data.settings.setting
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * A few kind words, spoken when a practice or a quiz in Qaida, Nazra, Hifz or Learn Arabic ends, before its report. The clips come with the app, so they work offline
 * (made by ios/tools/praise_voices.py). They never play over the Qur'an: a recitation, a word or the microphone ends them.
 */
@Singleton
class Praise @Inject constructor(
    @ApplicationContext private val context: Context, private val audio: WordAudio, private val settings: AppSettings, private val support: SupportLanguages,
    private val player: RecitationPlayer,
) {
    /** What is said. Each has three ways of saying it. */
    enum class Kind(val key: String) {
        Perfect("perfect"), Memory("memory"), Better("better"), Great("great"), Hints("hints"), Streak("streak"), Passed("passed"), Again("again"), Early("early")
    }
    /** Where it is said. Some lines speak of ayat, of reciting or of each word, and are only said where that is so. */
    enum class Place {
        Quran, Qaida, Dialogue, ArabicQuiz;
        fun lines(kind: Kind): List<Int> = when {
            this == Quran -> listOf(1, 2, 3)
            kind == Kind.Better || this == Qaida && (kind == Kind.Perfect || kind == Kind.Again) -> listOf(2, 3)
            kind == Kind.Great -> if (this == ArabicQuiz) listOf(2) else listOf(1, 2)
            kind == Kind.Perfect -> if (this == Dialogue) listOf(1, 3) else listOf(3)
            kind == Kind.Again -> listOf(3)
            else -> listOf(1, 2, 3)
        }
    }
    enum class Voice(val key: String, val title: String) {
        Man("man", "Man"), Woman("woman", "Woman");
        companion object { fun of(key: String) = entries.firstOrNull { it.key == key } ?: Man }
    }
    enum class Language(val key: String, val title: String) {
        English("en", "English"), Urdu("ur", "Urdu (اردو)"), Arabic("ar", "Arabic (العربية)");
        companion object {
            /** The one chosen, or else the app's supporting language. */
            fun of(chosen: String, support: SupportLanguage) = entries.firstOrNull { it.key == chosen } ?: entries.firstOrNull { it.key == support.key } ?: English
        }
    }
    /** One way of saying something, kept with its report to hear it again. */
    data class Line(val kind: Kind, val number: Int) {
        fun file(voice: Voice, language: Language) = "praise/${kind.key}-$number-${language.key}-${voice.key}.mp3"
    }
    data class Choice(val isOn: Boolean, val voice: Voice, val language: Language)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null
    private val last = mutableMapOf<Kind, Int>()

    val now get() = Choice(settings[ON], Voice.of(settings[VOICE]), Language.of(settings[LANGUAGE], support.now))
    val choice: Flow<Choice> = combine(settings.flow(ON), settings.flow(VOICE), settings.flow(LANGUAGE), support.language) { on, voice, language, app ->
        Choice(on, Voice.of(voice), Language.of(language, app))
    }

    fun turn(on: Boolean) { settings[ON] = on; if (!on) stop() }
    fun choose(voice: Voice) { settings[VOICE] = voice.key; sample() }
    /** The supporting language again: follow it from now on. */
    fun choose(language: Language) { settings[LANGUAGE] = if (language.key == support.now.key) "" else language.key; sample() }

    /** Says it a moment after the practice ends, once; not on a phone that is silent. Returns the line, for its report. */
    fun say(kind: Kind, place: Place = Place.Quran): Line {
        val lines = place.lines(kind)
        val line = Line(kind, lines.filter { it != last[kind] }.ifEmpty { lines }.random()) // not the same words twice running, if there are others
        last[kind] = line.number
        stop()
        val sounds = context.getSystemService(AudioManager::class.java).ringerMode == AudioManager.RINGER_MODE_NORMAL
        if (now.isOn && sounds) job = scope.launch {
            delay(600)
            if (!isReciting(player.state.value)) play(line)
        }
        return line
    }

    /** Asked for with a tap: heard on a silent phone too. */
    fun replay(line: Line) {
        stop()
        player.pause()
        job = scope.launch { play(line) }
    }

    /** How the chosen voice sounds, in Settings. */
    private fun sample() = replay(Line(Kind.Great, 1))

    fun stop() {
        job?.cancel()
        job = null
    }

    private suspend fun play(line: Line) = coroutineScope {
        val clip = async { audio.play(Uri.parse("asset:///" + now.let { line.file(it.voice, it.language) })) }
        // A recitation that starts takes over; the one just paused is let go of first.
        val watch = launch {
            player.state.first { !isReciting(it) }
            player.state.first(::isReciting)
            clip.cancel()
        }
        clip.join()
        watch.cancel()
    }

    private fun isReciting(now: Recitation) = now.status == Recitation.Status.Playing || now.status == Recitation.Status.Loading

    companion object {
        const val LINES = 3
        val ON = setting("praise.on", true)
        val VOICE = setting("praise.voice", Voice.Man.key)
        /** Empty while it follows the app's supporting language. */
        val LANGUAGE = setting("praise.language", "")

        /**
         * All correct comes first, then doing better than [before], then the score. Scores are from 0 to 1. [fromMemory]: Hifz with its
         * words hidden. [days]: in a row with practice, when this is the first of today.
         */
        fun kind(score: Double, minimum: Double = 0.6, before: Double? = null, fromMemory: Boolean = false, hints: Int = 0, words: Int = 0, days: Int = 0) = when {
            score >= 0.9999 -> if (fromMemory && hints == 0) Kind.Memory else Kind.Perfect
            before != null && score > before + 0.02 -> Kind.Better
            score >= 0.9 -> Kind.Great
            hints >= 2 && hints * 10 >= words -> Kind.Hints
            score >= minimum - 0.0001 -> if (days >= 2) Kind.Streak else Kind.Passed
            else -> Kind.Again
        }
    }
}
