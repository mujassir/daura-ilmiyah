package com.mujassir.daura.core.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import android.util.LruCache
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toAndroidRectF
import com.mujassir.daura.core.content.ContentFiles
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/**
 * A photo behind the cards, or a clip behind those of a video. [group]: `sky`, `nature` or `moving`, or null for the user's own. [by]: the photographer. [focus]: how far down its
 * subject is, in the vertical and the horizontal cut.
 */
@Serializable
data class SharePhoto(val id: String, val name: String, val group: String? = null, val by: String = "", val focus: Map<String, Float> = emptyMap(), /** The clips that are fetched when they are chosen, by their cut; empty where they come with the app. */ val clips: Map<String, ShareClip> = emptyMap()) {
    val isOwn get() = group == null
    val isMoving get() = group == "moving"

    /** What is to be fetched for a space of this shape; null where the clip comes with the app. */
    internal fun fetched(width: Float, height: Float) = clips[cut(width, height)]

    /** Where a clip that comes with the app is among its files. */
    internal fun asset(width: Float, height: Float) = "share-loops/$id-${cut(width, height)}.mp4"

    /** Where a picture goes to fill a space, with its subject about this far down. */
    internal fun place(pictureWidth: Int, pictureHeight: Int, width: Float, height: Float, subject: Float): Rect {
        val fill = max(width / pictureWidth, height / pictureHeight)
        val wide = pictureWidth * fill
        val high = pictureHeight * fill
        val top = ((focus[cut(width, height)] ?: 0.5f) * high - subject * height).coerceIn(0f, max(high - height, 0f))
        return Rect((width - wide) / 2, -top, (width + wide) / 2, high - top)
    }

    internal companion object {
        /** The pixels of a clip. */
        fun clipSize(width: Float, height: Float) = if (cut(width, height) == "horizontal") 1280 to 720 else 720 to 1280

        /** The cut that suits a space of this shape. The user's own photo has only one. */
        fun cut(width: Float, height: Float) = if (width > height * 1.2f) "horizontal" else "vertical"
    }
}

/** The photos that come with the app, and the user's own. Everything here is slow the first time: call it off the main thread. */
@Singleton
class SharePhotos @Inject constructor(@ApplicationContext private val context: Context, private val files: ContentFiles) {
    @Serializable private class Record(val photos: List<SharePhoto>)

    private val pictures = LruCache<String, Bitmap>(4)
    private val small = LruCache<String, Bitmap>(16)
    private val lights = LruCache<String, ShareLight>(32)
    /** The last one blurred, as the text over it changes more often. */
    private var blurred: Pair<String, Bitmap>? = null

    private var library: List<SharePhoto>? = null
    suspend fun library(): List<SharePhoto> = library ?: files.json("share-photos/photos.json", Record.serializer()).photos.also { library = it }

    @Serializable private class Loops(val loops: List<SharePhoto>)

    private var loops: List<SharePhoto>? = null
    /** The moving backgrounds, for videos only. What is drawn of them here is their first picture. */
    suspend fun loops(): List<SharePhoto> = loops ?: files.json("share-loops/loops.json", Loops.serializer()).loops.also { loops = it }

    /** The photo with this id, or the first where the user's own was removed. */
    suspend fun find(id: String): SharePhoto = own()?.takeIf { it.id == id } ?: library().let { all -> all.firstOrNull { it.id == id } ?: all.first() }

    @Throws(IOException::class)
    fun thumbnail(photo: SharePhoto): Bitmap = small[photo.id] ?: read(photo, "vertical", 300).also { small.put(photo.id, it) }

    @Throws(IOException::class)
    private fun picture(photo: SharePhoto, width: Float, height: Float): Bitmap {
        val cut = SharePhoto.cut(width, height)
        val key = if (photo.isOwn) photo.id else "${photo.id}-$cut"
        return pictures[key] ?: read(photo, cut, 2160).also { pictures.put(key, it) }
    }

    @Throws(IOException::class)
    internal fun still(space: ShareSpace): Bitmap = picture(space.photo, space.width, space.height)

    private fun read(photo: SharePhoto, cut: String, most: Int): Bitmap {
        fun source() = if (photo.isOwn) ImageDecoder.createSource(file(photo.id)) else ImageDecoder.createSource(context.assets, if (photo.isMoving) "share-loops/${photo.id}-$cut.jpg" else "share-photos/${photo.id}-$cut.heic")
        // The device's HEIC decoder can fail while it is starting or busy: once more before it counts.
        return try { decode(source(), most) } catch (_: IOException) { decode(source(), most) }
    }

    /** Upright, in sRGB, and at most [most] pixels long. */
    private fun decode(source: ImageDecoder.Source, most: Int): Bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
        val longest = max(info.size.width, info.size.height)
        if (longest > most) decoder.setTargetSize((info.size.width * most / longest).coerceAtLeast(1), (info.size.height * most / longest).coerceAtLeast(1))
    }

    /** Fills a space of the card with the photo. All in points; [canvas] has [scale] pixels to each. */
    internal fun draw(canvas: Canvas, scale: Float, photo: SharePhoto, width: Float, height: Float, subject: Float, blur: Float = 0f) {
        val picture = picture(photo, width, height)
        canvas.save()
        canvas.clipRect(0f, 0f, width * scale, height * scale)
        if (blur > 0) canvas.drawBitmap(blurred(photo, picture, scale, width, height, subject, blur), null, RectF(0f, 0f, width * scale, height * scale), smooth)
        else canvas.drawBitmap(picture, null, photo.place(picture.width, picture.height, width * scale, height * scale, subject).toAndroidRectF(), smooth)
        canvas.restore()
    }

    private fun blurred(photo: SharePhoto, picture: Bitmap, scale: Float, width: Float, height: Float, subject: Float, blur: Float): Bitmap {
        val key = "${photo.id}-$width-$height-$subject-$blur"
        blurred?.let { (made, bitmap) -> if (made == key) return bitmap }
        // At a part of the size, which nobody can tell once it is blurred.
        val part = scale / if (blur < 3) 2 else 4
        val bitmap = Bitmap.createBitmap((width * part).roundToInt(), (height * part).roundToInt(), Bitmap.Config.ARGB_8888)
        fill(bitmap, picture, photo, subject)
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        blur(pixels, bitmap.width, bitmap.height, blur * part)
        bitmap.setPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        blurred = key to bitmap
        return bitmap
    }

    /** Draws the photo over all of a small bitmap, by halves, so that every pixel of it counts. */
    private fun fill(into: Bitmap, picture: Bitmap, photo: SharePhoto, subject: Float) {
        var times = 1
        while (times < 8 && into.width * times * 2 <= max(picture.width, into.width)) times *= 2
        var step = Bitmap.createBitmap(into.width * times, into.height * times, Bitmap.Config.ARGB_8888)
        Canvas(step).drawBitmap(picture, null, photo.place(picture.width, picture.height, step.width.toFloat(), step.height.toFloat(), subject).toAndroidRectF(), smooth)
        while (times > 1) { times /= 2; step = Bitmap.createScaledBitmap(step, into.width * times, into.height * times, true) }
        Canvas(into).drawBitmap(step, 0f, 0f, null)
    }

    /** How bright each spot of a clip ever is, which was measured when it was made. */
    private fun brightest(photo: SharePhoto, cut: String) = decode(ImageDecoder.createSource(context.assets, "share-loops/${photo.id}-$cut-light.png"), 2160)

    /** How bright the photo is where it lies behind a card of this size. */
    internal fun light(photo: SharePhoto, width: Float, height: Float, subject: Float): ShareLight = "${photo.id}-$width-$height-$subject".let { key ->
        lights[key] ?: run {
            val spots = Bitmap.createBitmap((width / ShareLight.SPOT).toInt(), (height / ShareLight.SPOT).toInt(), Bitmap.Config.ARGB_8888)
            fill(spots, if (photo.isMoving) brightest(photo, SharePhoto.cut(width, height)) else picture(photo, width, height), photo, subject)
            val pixels = IntArray(spots.width * spots.height)
            spots.getPixels(pixels, 0, spots.width, 0, 0, spots.width, spots.height)
            ShareLight.of(pixels, spots.width).also { lights.put(key, it) }
        }
    }

    // The user's own. Not in backups: the original is in their gallery.

    private val folder = File(context.noBackupFilesDir, "SharePhoto")
    private fun file(id: String) = File(folder, "$id.jpg")

    suspend fun own(): SharePhoto? = withContext(Dispatchers.IO) { folder.list()?.firstOrNull { it.startsWith(OWN) && it.endsWith(".jpg") }?.let { SharePhoto(it.removeSuffix(".jpg"), "Your Photo") } }

    /** Keeps a small copy, in place of the one before, without where and when it was taken. */
    @Throws(IOException::class)
    suspend fun keep(uri: Uri): SharePhoto = withContext(Dispatchers.IO) {
        val picture = decode(ImageDecoder.createSource(context.contentResolver, uri), 2160)
        val photo = SharePhoto(OWN + UUID.randomUUID(), "Your Photo")
        folder.mkdirs()
        val part = File(folder, "new.part")
        part.outputStream().use { if (!picture.compress(Bitmap.CompressFormat.JPEG, 85, it)) throw IOException("The photo could not be written") }
        val before = folder.listFiles().orEmpty().filter { it != part }
        if (!part.renameTo(file(photo.id))) throw IOException("The photo could not be kept")
        before.forEach { it.delete() }
        photo
    }

    suspend fun removeOwn() { withContext(Dispatchers.IO) { folder.deleteRecursively() } }

    private companion object {
        const val OWN = "own-"
        val smooth = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    }
}

/** The brightest spot in each row of a photo as it is placed. The spots are small, for the crescent in the night sky. */
internal class ShareLight(private val rows: IntArray) {
    /** How dark the shade over these rows, in points, must be for the text on it to have a contrast of 4.5 to 1. */
    fun shade(from: Float, to: Float): Float {
        if (rows.isEmpty()) return 0.7f
        val first = (from / SPOT).toInt().coerceIn(rows.indices)
        val last = kotlin.math.ceil(to / SPOT).toInt().coerceIn(first + 1, rows.size)
        var shade = 0f
        for (row in first until last) while (shade < 0.9f && luminance(rows[row], 1 - shade) > most) shade += 0.02f
        return shade
    }

    companion object {
        const val SPOT = 4

        fun of(pixels: IntArray, width: Int) = ShareLight(IntArray(pixels.size / width) { row -> (row * width until (row + 1) * width).maxByOrNull { luminance(pixels[it]) }!!.let(pixels::get) })

        fun luminance(color: Int, part: Float = 1f): Float {
            fun linear(value: Int) = (value / 255f * part).let { if (it <= 0.04045f) it / 12.92f else ((it + 0.055f) / 1.055f).pow(2.4f) }
            return 0.2126f * linear(color shr 16 and 0xFF) + 0.7152f * linear(color shr 8 and 0xFF) + 0.0722f * linear(color and 0xFF)
        }

        // The gold is the least bright of the text colours. 5.5 and not 4.5, as a smaller spot may be brighter than the one it is in.
        private val most = (luminance(0xE4BF71) + 0.05f) / 5.5f - 0.05f
    }
}

/** Blurs in place: three passes of a box, which come very near a Gaussian of this [sigma]. */
internal fun blur(pixels: IntArray, width: Int, height: Int, sigma: Float) {
    val radius = max((sigma * 0.94f).roundToInt(), 1)
    val line = IntArray(max(width, height))
    repeat(3) {
        for (y in 0 until height) smooth(pixels, y * width, 1, width, radius, line)
        for (x in 0 until width) smooth(pixels, x, width, height, radius, line)
    }
}

/** One line of pixels. Beyond its ends the last pixel goes on. */
private fun smooth(pixels: IntArray, start: Int, step: Int, count: Int, radius: Int, line: IntArray) {
    for (i in 0 until count) line[i] = pixels[start + i * step]
    var red = 0; var green = 0; var blue = 0
    fun add(at: Int, sign: Int) {
        val color = line[at.coerceIn(0, count - 1)]
        red += sign * (color shr 16 and 0xFF); green += sign * (color shr 8 and 0xFF); blue += sign * (color and 0xFF)
    }
    for (i in -radius..radius) add(i, 1)
    val size = radius * 2 + 1
    for (i in 0 until count) {
        pixels[start + i * step] = (0xFF shl 24) or (red / size shl 16) or (green / size shl 8) or (blue / size)
        add(i + radius + 1, 1); add(i - radius, -1)
    }
}
