package com.mujassir.daura.core.media

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToLong
import kotlin.math.sqrt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * One slide of a video. [draw] paints it on 360 × 640 points, or the size asked for, when its turn comes, and [later] what takes its place
 * after so many seconds: a word lighting up as it is said. Times are in seconds.
 */
class Slide(
    val seconds: Double,
    /** Mono sound that starts with the slide, 16 kHz where the video is not told otherwise. What is longer than the slide is cut off. */
    val sound: FloatArray? = null,
    /** Draw the sound as a wave that fills as it plays ([VideoMaker.WAVE]). */
    val wave: Boolean = false,
    /** A camera clip in the corner ([VideoMaker.CORNER]). */
    val film: Film? = null,
    /** In order of time. */
    val later: List<Later> = emptyList(),
    /** A clip that goes round behind the slide, which is clear where it shows. */
    val ground: Ground? = null,
    val draw: (Canvas) -> Unit,
) {
    class Later(val from: Double, val draw: (Canvas) -> Unit)

    /**
     * [start]: where in the clip the slide begins. [still]: one picture throughout. The same clip in slides that follow each
     * other is read on, never back.
     */
    class Film(val clip: File, val start: Double, val still: Boolean = false)

    /** [place]: where all of the clip would be, and [space]: the part of the video it shows in; both in points. It is counted from the start of the video, so it runs on from slide to slide. */
    class Ground(val clip: File, val space: RectF, val place: RectF)
}

/**
 * Makes the video of a lesson, or of a card, to share: 720 × 1280 or another size, 15 pictures a second or as many as are asked for, H.264 and AAC. Whatever a slide shows, picture and
 * sound are both counted from the start of the video, so they stay together to the end.
 */
object VideoMaker {
    /** In points; the video has twice as many pixels. */
    const val WIDTH = 360
    const val HEIGHT = 640
    /** Where the wave is drawn, and the child, in points. Slides leave these free. */
    val WAVE = RectF(40f, 316f, 320f, 356f)
    val CORNER = RectF(20f, 462f, 138f, 580f)

    private const val SCALE = 2
    private const val BARS = 40

    /** What a video is made with. [width] and [height] in points, both even; [rate]: of the slides' sound; [fps]: pictures a second; the others are bits a second. */
    class Form(val width: Int = WIDTH, val height: Int = HEIGHT, val bits: Int = 900_000, val rate: Int = SoundFiles.RATE, val soundBits: Int = 64_000, val fps: Int = 15)

    /** [progress]: 0 to 1. [sound]: of the whole video, in place of the slides' own. Cancelling stops it and leaves no file. */
    suspend fun make(slides: List<Slide>, into: File, progress: (Float) -> Unit = {}, form: Form = Form(), sound: FloatArray? = null): File = withContext(Dispatchers.Default) {
        val (soundFormat, packets) = SoundFiles.encode(sound?.let(SoundFiles::shorts) ?: soundtrack(slides, form.rate), form.soundBits, form.rate)
        whole(into) { part -> Making(part, soundFormat, packets, form).use { it.make(slides, progress) } }.also { progress(1f) }
    }

    /** All the sound, each piece where its slide begins. */
    internal fun soundtrack(slides: List<Slide>, rate: Int = SoundFiles.RATE): ShortArray {
        val all = ShortArray((slides.sumOf { it.seconds } * rate).toInt())
        var start = 0.0
        for (slide in slides) {
            val at = (start * rate).roundToLong().toInt()
            slide.sound?.let { sound ->
                val most = min(all.size - at, (slide.seconds * rate).toInt())
                SoundFiles.shorts(if (sound.size > most) sound.copyOf(max(0, most)) else sound).copyInto(all, at)
            }
            start += slide.seconds
        }
        return all
    }

    /** How loud each of the wave's bars is, against the loudest. */
    internal fun peaks(sound: FloatArray, bars: Int = BARS): FloatArray {
        if (sound.size < bars) return FloatArray(0)
        val part = sound.size / bars
        val levels = FloatArray(bars) { bar ->
            var energy = 0f
            for (i in bar * part until (bar + 1) * part) energy += sound[i] * sound[i]
            sqrt(energy / part)
        }
        val top = max(levels.max(), 0.001f)
        return FloatArray(bars) { max(0.08f, levels[it] / top) }
    }

    private class Making(file: File, soundFormat: MediaFormat, private val sound: List<Packet>, private val form: Form) : AutoCloseable {
        private val width = form.width * SCALE
        private val height = form.height * SCALE
        private val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        private val muxer = MediaMuxer(file.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
        private val soundTrack = muxer.addTrack(soundFormat)
        private var pictureTrack = -1
        private var soundAt = 0
        private val info = MediaCodec.BufferInfo()

        private val yuv = YuvPicture(width, height, YuvColors.Hd)
        private val slide = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        private val screen = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        private val canvas = Canvas(screen)
        private val pixels = IntArray(width * height)
        private val whole = Rect(0, 0, width, height)
        private val waveArea = WAVE.pixels()
        private val cornerArea = CORNER.pixels().apply { inset(-6, -6) }
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        private var film: ClipFrames? = null
        private var filmFile: File? = null
        private var ground: ClipLoop? = null

        private fun RectF.pixels() = Rect((left * SCALE).toInt(), (top * SCALE).toInt(), (right * SCALE).toInt(), (bottom * SCALE).toInt())

        suspend fun make(slides: List<Slide>, progress: (Float) -> Unit) {
            val fps = form.fps
            codec.configure(videoFormat(width, height, fps, form.bits, 2, YuvColors.Hd), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()
            val total = slides.sumOf { it.seconds }
            var start = 0.0
            var frame = 0
            for (one in slides) {
                val end = start + one.seconds
                val peaks = if (one.wave && one.sound != null) peaks(one.sound) else FloatArray(0)
                val length = (one.sound?.size ?: 0) / form.rate.toDouble()
                var part = -1
                var filled = -1
                open(one.film)
                one.ground?.let { if (ground?.file != it.clip) { ground?.close(); ground = ClipLoop(it.clip) } }
                val isClear = one.ground != null
                paint(isClear, one.draw)
                var fresh = true
                while (frame.toDouble() / fps < end) {
                    currentCoroutineContext().ensureActive()
                    val at = frame.toDouble() / fps - start
                    val now = one.later.indexOfLast { it.from <= at }
                    if (now != part) { part = now; paint(isClear, one.later[now].draw); fresh = true }
                    val done = if (length > 0) (0 until peaks.size).count { (it + 0.5) / BARS <= at / length } else 0
                    val face = one.film?.let { film?.at(it.start + if (it.still) 0.0 else at) }
                    val behind = one.ground?.let { it to ground!!.at(frame.toDouble() / fps) }
                    if (behind != null && ground?.changed == true) fresh = true
                    if (fresh) show(whole, peaks, done, face, behind)
                    else {
                        if (done != filled && peaks.isNotEmpty()) show(waveArea, peaks, done, face)
                        if (film?.changed == true) show(cornerArea, peaks, done, face)
                    }
                    fresh = false
                    filled = done
                    codec.feed(yuv, frame * 1_000_000L / fps) { drain(false) }
                    drain(false)
                    frame++
                    if (frame % 5 == 0) progress((frame.toDouble() / fps / total).coerceIn(0.0, 0.99).toFloat())
                }
                start = end
            }
            codec.feedEnd(frame * 1_000_000L / fps) { drain(false) }
            drain(true)
            writeSound(Long.MAX_VALUE)
            muxer.stop()
        }

        private fun open(wanted: Slide.Film?) {
            if (wanted?.clip == filmFile) return
            film?.close()
            filmFile = wanted?.clip
            film = wanted?.let { ClipFrames.open(it.clip) }
        }

        private fun paint(isClear: Boolean, draw: (Canvas) -> Unit) = Canvas(slide).run {
            if (isClear) slide.eraseColor(0) else drawColor(BACKGROUND)
            scale(SCALE.toFloat(), SCALE.toFloat())
            draw(this)
        }

        /** Paints a part of the picture afresh, and only that. */
        private fun show(area: Rect, peaks: FloatArray, done: Int, face: Bitmap?, behind: Pair<Slide.Ground, Bitmap>? = null) {
            canvas.save()
            canvas.clipRect(area)
            behind?.let { (ground, picture) ->
                canvas.drawColor(BACKGROUND)
                canvas.save()
                canvas.clipRect(ground.space.pixels())
                canvas.drawBitmap(picture, null, ground.place.run { RectF(left * SCALE, top * SCALE, right * SCALE, bottom * SCALE) }, paint)
                canvas.restore()
            }
            canvas.drawBitmap(slide, 0f, 0f, null)
            if (peaks.isNotEmpty() && Rect.intersects(area, waveArea)) {
                val step = waveArea.width() / BARS.toFloat()
                peaks.forEachIndexed { index, peak ->
                    paint.color = if (index < done) 0xFFA3751F.toInt() else 0xFFD1CCBF.toInt()
                    val x = waveArea.left + index * step + step * 0.2f
                    val tall = waveArea.height() * peak / 2
                    canvas.drawRoundRect(x, waveArea.exactCenterY() - tall, x + step * 0.6f, waveArea.exactCenterY() + tall, step * 0.3f, step * 0.3f, paint)
                }
            }
            if (face != null && Rect.intersects(area, cornerArea)) {
                val frame = CORNER.pixels()
                val round = frame.width() * 0.2f
                val shape = Path().apply { addRoundRect(RectF(frame), round, round, Path.Direction.CW) }
                canvas.save()
                canvas.clipPath(shape)
                // Filled, and cut at the sides when it is not square.
                val side = min(face.width, face.height)
                val from = Rect((face.width - side) / 2, (face.height - side) / 2, (face.width + side) / 2, (face.height + side) / 2)
                canvas.drawBitmap(face, from, frame, paint)
                canvas.restore()
                paint.color = -1
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 5f
                canvas.drawPath(shape, paint)
                paint.style = Paint.Style.FILL
            }
            canvas.restore()
            screen.getPixels(pixels, 0, area.width(), area.left, area.top, area.width(), area.height())
            yuv.put(pixels, area.left, area.top, area.width(), area.height())
        }

        private fun drain(ending: Boolean) = codec.drain(info, ending, { pictureTrack = muxer.addTrack(it); muxer.start() }) { buffer, about ->
            writeSound(about.presentationTimeUs)
            muxer.writeSampleData(pictureTrack, buffer, about)
        }

        /** The sound up to a moment, so that both lie side by side in the file. */
        private fun writeSound(until: Long) {
            while (soundAt < sound.size && sound[soundAt].time <= until) muxer.write(soundTrack, sound[soundAt++])
        }

        override fun close() {
            film?.close()
            ground?.close()
            codec.release()
            muxer.release()
        }
    }

    /** Reads a clip round and round. */
    private class ClipLoop(val file: File) : AutoCloseable {
        private val seconds = seconds(file)
        private var turn = 0
        private var frames = open()
        val changed get() = frames.changed

        private fun open() = ClipFrames.open(file) ?: throw IOException("The clip could not be read")

        fun at(time: Double): Bitmap {
            // A little on, so that no rounding gives the picture before.
            val now = time + 0.005
            val round = (now / seconds).toInt()
            if (round != turn) { frames.close(); frames = open(); turn = round }
            return frames.at(now - round * seconds) ?: throw IOException("The clip has no pictures")
        }

        override fun close() = frames.close()

        private fun seconds(file: File): Double {
            val source = MediaExtractor()
            try {
                source.setDataSource(file.path)
                return (0 until source.trackCount).map(source::getTrackFormat).first { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }.getLong(MediaFormat.KEY_DURATION) / 1e6
            } finally { source.release() }
        }
    }

    /** The paper behind every slide. */
    const val BACKGROUND = 0xFFF6F4EE.toInt()
}
