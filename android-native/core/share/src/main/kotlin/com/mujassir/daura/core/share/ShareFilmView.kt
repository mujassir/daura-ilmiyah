package com.mujassir.daura.core.share

import android.net.Uri
import android.view.TextureView
import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import java.io.File

/** Plays the video over its card, once. Tapping it pauses, and goes on. Another sound of the app, or of another one, stops for it. */
@Composable
internal fun ShareFilmView(file: File, onEnd: () -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val end by rememberUpdatedState(onEnd)
    val player = remember(file) {
        ExoPlayer.Builder(context)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_SPEECH).build(), true)
            .setHandleAudioBecomingNoisy(true).build()
    }
    DisposableEffect(player) {
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) { if (playbackState == Player.STATE_ENDED) end() }
            override fun onPlayerError(error: PlaybackException) = end()
        })
        player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
        player.prepare()
        player.play()
        onDispose { player.release() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    AndroidView({ TextureView(it).also(player::setVideoTextureView) }, modifier.clickable(onClickLabel = "Pause or Play") { if (player.isPlaying) player.pause() else player.play() })
}
