package com.mujassir.daura.feature.quran

import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.TextUnit
import com.mujassir.daura.core.content.quran.Ruku

/**
 * The sign that ends a ruku, as Indo-Pak mushafs have it: an ع with the ruku's number in its surah above it, how many ayat it
 * has inside, and its number in its parah below. In the mushafs it is in the left margin, and in the surahs, smaller, above
 * the circle of the ruku's last ayah. The numbers are those of the iPhone app.
 */
internal object RukuSign {
    /** Its width for a height of 1. */
    const val ASPECT = 0.4f
    private const val UNIT = 200f
    /** The circle of the Indo-Pak font, without the marks above and below it. */
    private const val CIRCLE = "\u06DF\uF500"

    /** Draws it around a point. [indoPak]: the font of its letters. */
    fun draw(canvas: Canvas, ruku: Ruku, indoPak: Typeface, x: Float, y: Float, height: Float, color: Int) =
        canvas.drawPath(path(ruku, indoPak, x, y, height), Paint(Paint.ANTI_ALIAS_FLAG).also { it.color = color })

    private fun path(ruku: Ruku, indoPak: Typeface, x: Float, y: Float, height: Float): Path {
        val whole = Path()
        val letters = paint(indoPak, UNIT)
        fun add(text: String, size: Float, right: Float, down: Float) {
            val path = Path()
            val line = fromTheRight(text)
            letters.getTextPath(line, 0, line.length, 0f, 0f, path)
            val box = RectF().also { path.computeBounds(it, true) }
            path.transform(Matrix().apply {
                setTranslate(-box.centerX(), -box.centerY())
                postScale(size * height / UNIT, size * height / UNIT)
                postTranslate(x + right * height, y + down * height)
            })
            whole.addPath(path)
        }
        add("ع", 0.68f, 0f, 0f)
        add(digits(ruku.inSurah), 0.42f, 0f, -0.4f)
        add(digits(ruku.ayat), 0.32f, 0.075f, 0.075f)
        add(digits(ruku.inParah), 0.42f, 0f, 0.4f)
        return whole
    }

    private fun digits(number: Int) = number.toString().map { '\u06F0' + (it - '0') }.joinToString("")

    /** How far the middle of an ayah's sign is above the line its letters stand on. [isIndoPak]: it is in that font. */
    fun middle(sign: String, paint: Paint, isIndoPak: Boolean): Float {
        val line = fromTheRight(if (isIndoPak) CIRCLE else sign)
        val box = Rect().also { paint.getTextBounds(line, 0, line.length, it) }
        return -box.exactCenterY()
    }

    /** Where the sign stands in a surah. [x]: the middle of the ayah's circle, from the left end of the sign. [top]: of the sign, above the line its letters stand on. */
    class Above(val x: Float, val top: Float)

    /** Above an ayah's [sign], which is without the font's small ع, and above a pause mark that is there. null: it has an ع of its own. */
    fun above(sign: String, paint: Paint, isIndoPak: Boolean): Above? {
        if (isIndoPak && Ruku.hasOwnLetter(sign)) return null
        fun bounds(text: String) = Rect().also { fromTheRight(text).let { line -> paint.getTextBounds(line, 0, line.length, it) } }
        val whole = bounds(sign)
        // The marks above and below the Indo-Pak circle are not all as wide.
        return Above((if (isIndoPak) bounds(CIRCLE) else whole).exactCenterX(), -whole.top.toFloat())
    }

    /** [left]: the ayah's sign's left end. [baseline]: the line its letters stand on. [size]: of the text. */
    fun drawAbove(canvas: Canvas, ruku: Ruku, at: Above, indoPak: Typeface, left: Float, baseline: Float, size: Float, color: Int) {
        val path = path(ruku, indoPak, left + at.x, 0f, size * 0.9f)
        val box = RectF().also { path.computeBounds(it, true) }
        path.offset(0f, baseline - at.top - size * 0.05f - box.bottom)
        canvas.drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).also { it.color = color })
    }

    /** At the end of a [layout], whose last word is the ayah's sign. */
    fun DrawScope.drawAbove(ruku: Ruku, at: Above, layout: TextLayoutResult, size: TextUnit, indoPak: Typeface, color: Color) {
        val line = layout.lineCount - 1
        drawIntoCanvas { drawAbove(it.nativeCanvas, ruku, at, indoPak, layout.getLineLeft(line), layout.getLineBaseline(line), size.toPx(), color.toArgb()) }
    }
}
