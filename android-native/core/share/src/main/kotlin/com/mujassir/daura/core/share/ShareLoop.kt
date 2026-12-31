package com.mujassir.daura.core.share

import android.graphics.Bitmap
import android.provider.Settings.Global
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

/** A moving background where the card in front of it is clear. [scale]: of a point of the card, in dp. Its first picture shows until it plays, and for someone who turned animations off. */
@Composable
internal fun ShareLoop(space: ShareSpace, scale: Float, model: SharePreviewModel) {
    val name = space.photo.clip(space.width, space.height)
    val (wide, high) = SharePhoto.clipSize(space.width, space.height)
    val place = space.place(wide, high)
    val still by produceState<Bitmap?>(null, name) { value = model.still(space) }
    Box(Modifier.offset((space.left * scale).dp, (space.top * scale).dp).size((space.width * scale).dp, (space.height * scale).dp).clipToBounds()) {
        Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).offset(((place.left - space.left) * scale).dp, ((place.top - space.top) * scale).dp).size((place.width * scale).dp, (place.height * scale).dp)) {
            still?.let { Image(remember(it) { it.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
            val context = LocalContext.current
            val isStill = remember(context) { Global.getFloat(context.contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
            if (!isStill) key(name) { Playing(name) }
        }
    }
}

/** The clip, round and round. It has no sound, and leaves that of others alone. */
@Composable
private fun Playing(name: String) {
    val context = LocalContext.current
    var hasBegun by remember { mutableStateOf(false) }
    val player = remember { ExoPlayer.Builder(context).build() }
    DisposableEffect(player) {
        player.addListener(object : Player.Listener { override fun onRenderedFirstFrame() { hasBegun = true } })
        player.setMediaItem(MediaItem.fromUri("asset:///$name"))
        player.repeatMode = Player.REPEAT_MODE_ONE
        player.prepare()
        player.play()
        onDispose { player.release() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { player.play() }
    AndroidView({ TextureView(it).apply { isOpaque = false }.also(player::setVideoTextureView) }, Modifier.fillMaxSize().alpha(if (hasBegun) 1f else 0f))
}
