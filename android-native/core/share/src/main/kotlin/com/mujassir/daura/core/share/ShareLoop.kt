package com.mujassir.daura.core.share

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.mujassir.daura.core.data.net.Downloader
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable

/** A clip that does not come with the app. [name]: with its version, so that another clip has another name. */
@Serializable
data class ShareClip(val name: String, val sha256: String)

/** Fetches the clips of the moving backgrounds, each when it is chosen, and keeps them where the system may clear them. */
@Singleton
class ShareClips @Inject constructor(@ApplicationContext context: Context, private val downloader: Downloader) {
    /** [getting]: how far each is that is being fetched, 0 to 1; and [failed]: those that could not be fetched the last time. By their names. */
    internal data class Now(val getting: Map<String, Float> = emptyMap(), val failed: Set<String> = emptySet()) {
        fun progress(photo: SharePhoto) = photo.clips.values.mapNotNull { getting[it.name] }.minOrNull()
    }

    private val folder = File(context.cacheDir, "share-loops")
    private val _now = MutableStateFlow(Now())
    internal val now: StateFlow<Now> = _now.asStateFlow()

    private fun place(clip: ShareClip) = File(folder, "${clip.name}.mp4")

    /** The file, if it is here. */
    internal fun kept(clip: ShareClip): File? = place(clip).takeIf { it.exists() }

    /** Fetches it, unless it is here. Whoever asks while it is on its way waits for the same one. */
    @Throws(IOException::class)
    internal suspend fun get(clip: ShareClip): File {
        kept(clip)?.let { return it }
        _now.update { Now(it.getting + (clip.name to (it.getting[clip.name] ?: 0f)), it.failed - clip.name) }
        try {
            return downloader.download("$SOURCE/${clip.name}.mp4", place(clip), clip.sha256) { done -> _now.update { it.copy(getting = it.getting + (clip.name to done)) } }
        } catch (error: IOException) {
            _now.update { it.copy(failed = it.failed + clip.name) }
            throw error
        } finally { _now.update { it.copy(getting = it.getting - clip.name) } }
    }

    private companion object { const val SOURCE = "https://content.mujassir.com/share-loops" }
}

/** A moving background where the card in front of it is clear. [scale]: of a point of the card, in dp. Its first picture shows until it plays, and for someone who turned animations off. */
@Composable
internal fun ShareLoop(space: ShareSpace, scale: Float, model: SharePreviewModel) {
    val clip = space.photo.fetched(space.width, space.height)
    val name = space.photo.asset(space.width, space.height)
    val now by model.clips.now.collectAsStateWithLifecycle()
    // Until it is here its first picture shows.
    val source = remember(name, now) { if (clip == null) Uri.parse("asset:///$name") else model.clips.kept(clip)?.let(Uri::fromFile) }
    LaunchedEffect(clip) { model.fetch(clip) }
    val (wide, high) = SharePhoto.clipSize(space.width, space.height)
    val place = space.place(wide, high)
    val still by produceState<Bitmap?>(null, name) { value = model.still(space) }
    Box(Modifier.offset((space.left * scale).dp, (space.top * scale).dp).size((space.width * scale).dp, (space.height * scale).dp).clipToBounds()) {
        Box(Modifier.wrapContentSize(Alignment.TopStart, unbounded = true).offset(((place.left - space.left) * scale).dp, ((place.top - space.top) * scale).dp).size((place.width * scale).dp, (place.height * scale).dp)) {
            still?.let { Image(remember(it) { it.asImageBitmap() }, null, Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }
            val context = LocalContext.current
            val isStill = remember(context) { Global.getFloat(context.contentResolver, Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }
            if (!isStill && source != null) key(source) { Playing(source) }
        }
    }
}

/** The clip, round and round. It has no sound, and leaves that of others alone. */
@Composable
private fun Playing(source: Uri) {
    val context = LocalContext.current
    var hasBegun by remember { mutableStateOf(false) }
    val player = remember { ExoPlayer.Builder(context).build() }
    DisposableEffect(player) {
        player.addListener(object : Player.Listener { override fun onRenderedFirstFrame() { hasBegun = true } })
        player.setMediaItem(MediaItem.fromUri(source))
        player.repeatMode = Player.REPEAT_MODE_ONE
        player.prepare()
        player.play()
        onDispose { player.release() }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { player.pause() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { player.play() }
    AndroidView({ TextureView(it).apply { isOpaque = false }.also(player::setVideoTextureView) }, Modifier.fillMaxSize().alpha(if (hasBegun) 1f else 0f))
}
