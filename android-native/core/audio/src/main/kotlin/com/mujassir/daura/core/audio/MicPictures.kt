package com.mujassir.daura.core.audio

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.annotation.OptIn
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.io.ByteArrayOutputStream

/** A microphone with rings that grow, in place of the reciter's picture on the listener's turn. */
internal object MicPictures {
    const val COUNT = 4
    private const val SIZE = 320
    private val drawn by lazy { List(COUNT, ::draw) }
    private val pictures by lazy { drawn.map { bitmap -> ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray() } }
    operator fun get(step: Int): ByteArray = pictures[step]

    /** These are there at once: while a picture is read from its file the car would show none, and flicker. Others come from [other]. */
    @OptIn(UnstableApi::class)
    class Loader(private val other: BitmapLoader) : BitmapLoader by other {
        override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> {
            val step = pictures.indexOfFirst { it.contentEquals(data) }
            return if (step >= 0) Futures.immediateFuture(drawn[step]) else other.decodeBitmap(data)
        }

        override fun loadBitmapFromMetadata(metadata: MediaMetadata): ListenableFuture<Bitmap>? =
            metadata.artworkData?.let(::decodeBitmap) ?: other.loadBitmapFromMetadata(metadata)
    }

    private fun draw(rings: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val middle = SIZE / 2f
        canvas.drawColor(Color.rgb(18, 69, 38))
        val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 7.5f; strokeCap = Paint.Cap.ROUND }
        for (ring in 0 until rings) {
            line.color = Color.argb(((0.55f - ring * 0.15f) * 255).toInt(), 255, 255, 255)
            canvas.drawCircle(middle, middle, 88f + ring * 27, line)
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        canvas.drawRoundRect(RectF(middle - 19, middle - 56, middle + 19, middle + 14), 19f, 19f, fill)
        line.color = Color.WHITE
        line.strokeWidth = 9f
        canvas.drawArc(RectF(middle - 35, middle - 39, middle + 35, middle + 31), 0f, 180f, false, line)
        canvas.drawLine(middle, middle + 31, middle, middle + 54, line)
        canvas.drawLine(middle - 20, middle + 54, middle + 20, middle + 54, line)
        return bitmap
    }
}
