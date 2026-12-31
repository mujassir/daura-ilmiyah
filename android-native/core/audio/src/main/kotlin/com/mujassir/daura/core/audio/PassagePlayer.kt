package com.mujassir.daura.core.audio

import android.content.Context
import android.net.Uri
import androidx.annotation.MainThread
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.SilenceMediaSource
import androidx.media3.extractor.ExtractorsFactory
import com.mujassir.daura.core.audio.offline.OfflineRecitations
import com.mujassir.daura.core.data.net.Downloader
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** The recordings of single ayat's translations: the download if there is one, otherwise from the internet, and then kept in the cache. */
@Singleton
class TranslationClips @Inject constructor(@ApplicationContext private val context: Context, private val downloader: Downloader, private val offline: OfflineRecitations) {
    private val lengths = ConcurrentHashMap<String, Double>()

    private fun kept(voice: Voice, surah: Int, ayah: Int) = File(context.cacheDir, "translation-clips/${voice.id}/${Voice.file(surah, ayah)}")

    @Throws(IOException::class)
    suspend fun file(voice: Voice, surah: Int, ayah: Int): File = withContext(Dispatchers.IO) { offline.clip(voice.id, surah, ayah) ?: downloader.download(voice.url(surah, ayah), kept(voice, surah, ayah)) }

    /** Where to play it from, without waiting for it. */
    suspend fun uri(voice: Voice, surah: Int, ayah: Int): Uri = withContext(Dispatchers.IO) {
        (offline.clip(voice.id, surah, ayah) ?: kept(voice, surah, ayah).takeIf { it.exists() })?.let(Uri::fromFile) ?: Uri.parse(voice.url(surah, ayah))
    }

    /** How long it is, if that was asked before. */
    fun known(voice: Voice, surah: Int, ayah: Int): Double? = lengths[voice.url(surah, ayah)]

    @Throws(IOException::class)
    suspend fun seconds(voice: Voice, surah: Int, ayah: Int): Double = known(voice, surah, ayah) ?: withContext(Dispatchers.IO) {
        val seconds = Mp3Part.seconds(file(voice, surah, ayah).readBytes()) ?: throw IOException("The recording could not be read")
        seconds.also { lengths[voice.url(surah, ayah)] = it }
    }
}

/** Plays a passage and, after each of its ayat, a translation. Another sound of the app, or of another one, stops for it. */
class PassagePlayer @Inject constructor(@ApplicationContext private val context: Context, private val recitation: RecitationPlayer) {
    /** One thing in the player's list. [start]: of the reciter's, which moment of the recording it begins at, in milliseconds. */
    private class Piece(val page: Int, val source: MediaSource, val start: Double? = null, val isMeaning: Boolean = false)

    /**
     * Returns once it was heard, or when a call, another app or unplugged headphones stopped it. Cancelling stops it at once. [meanings]: what is
     * heard after each ayah; empty for none. [pause]: the quiet around those, in seconds.
     */
    @OptIn(UnstableApi::class)
    @MainThread
    @Throws(IOException::class)
    suspend fun play(audio: SurahAudio, passage: Passage, meanings: List<Uri>, pause: Double, onLoading: (Boolean) -> Unit, onPlace: (Passage.Place) -> Unit) {
        val sources = DefaultMediaSourceFactory(recitation.sounds, ExtractorsFactory { arrayOf(RecitationExtractor()) })
        fun quiet() = SilenceMediaSource.Factory().setDurationUs((pause * 1e6).toLong()).createMediaSource()
        fun said(from: Double, to: Double) = sources.createMediaSource(
            MediaItem.Builder().setUri(audio.uri).setClippingConfiguration(MediaItem.ClippingConfiguration.Builder().setStartPositionMs(from.toLong()).setEndPositionMs(to.toLong()).build()).build(),
        )
        val pieces = if (meanings.isEmpty()) listOf(Piece(0, said(passage.from, passage.to), passage.from)) else passage.stretches.flatMapIndexed { page, (from, to) ->
            listOfNotNull(
                Piece(page, said(from, to), from), Piece(page, quiet()), Piece(page, sources.createMediaSource(MediaItem.fromUri(meanings[page])), isMeaning = true),
                if (page < passage.stretches.lastIndex) Piece(page, quiet()) else null,
            )
        }
        val player = ExoPlayer.Builder(context).apply { recitation.renderers?.let(::setRenderersFactory) }
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
            .setHandleAudioBecomingNoisy(true).setWakeMode(C.WAKE_MODE_NETWORK).build()
        try {
            player.setMediaSources(pieces.map { it.source })
            player.prepare()
            player.play()
            var waited = 0
            while (player.playbackState != Player.STATE_ENDED) {
                player.playerError?.let { throw IOException("It could not be played", it) }
                if (!player.playWhenReady || player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE) return
                val isWaiting = player.playbackState != Player.STATE_READY
                onLoading(isWaiting)
                waited = if (isWaiting) waited + STEP else 0
                if (waited > 30_000) throw IOException("It took too long to come")
                if (!isWaiting) {
                    val piece = pieces[player.currentMediaItemIndex]
                    val moment = piece.start?.plus(player.currentPosition)
                    onPlace(if (moment != null) { if (meanings.isEmpty()) passage.place(moment.coerceAtMost(passage.to - 1)) else passage.place(moment, piece.page) } else Passage.Place(piece.page, if (piece.isMeaning) Passage.MEANING else 0))
                }
                delay(STEP.toLong())
            }
        } finally { player.release() }
    }

    private companion object { const val STEP = 40 }
}
