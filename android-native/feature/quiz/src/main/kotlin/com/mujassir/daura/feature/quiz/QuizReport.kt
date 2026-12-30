package com.mujassir.daura.feature.quiz

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Bitmap
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextDirectionHeuristics
import android.text.TextPaint
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.mujassir.daura.core.content.prayer.SalahBook
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.design.ArabicFont
import com.mujassir.daura.core.media.PaperColors
import com.mujassir.daura.core.media.PaperText
import com.mujassir.daura.core.media.ReportBlock
import com.mujassir.daura.core.media.Reports
import com.mujassir.daura.core.media.SharedFiles
import com.mujassir.daura.core.media.box
import com.mujassir.daura.core.media.face
import com.mujassir.daura.core.media.frame
import com.mujassir.daura.core.media.nastaliqFace
import com.mujassir.daura.core.media.urdu
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max

/**
 * One player's results as A4 pages to send: their name, the quiz, the score, and every question with its answers. Always light.
 * Made on the phone from what the results page has. It has no email address and nobody else's name.
 */
internal class QuizReport(
    private val context: Context, private val results: QuizResults, private val device: String, private val book: SalahBook?,
    private val language: SalahLanguage, private val times: QuizTimes, private val font: ArabicFont, private val zone: ZoneId = ZoneId.systemDefault(),
) {
    private val inner = Reports.INNER.toFloat()
    private val me = results.me
    private val name = me?.name.orEmpty().trim()
    private val title = results.title.ifBlank { "Daura Live Quiz" }
    private val arabic by lazy { font.face(context) }
    private val nastaliq by lazy { nastaliqFace(context) }
    private val isFromRight = language == SalahLanguage.Urdu
    /** Every piece of text on the pages, for tests. */
    internal val said = mutableListOf<String>()
    private fun String.noted() = also { said += it }

    val fileName get() = SharedFiles.name(listOf(title, DateTimeFormatter.ISO_LOCAL_DATE.format(Instant.ofEpochMilli(results.startsAt).atZone(zone)), name).filter { it.isNotBlank() }.joinToString(" "))

    suspend fun pdf(): File = Reports.write(blocks(), Reports.Format.Pdf, SharedFiles.folder(context), fileName, ::footer)
    /** One long picture of the same, to look at in tests. */
    internal suspend fun picture(folder: File, name: String): File = Reports.write(blocks(), Reports.Format.Picture, folder, name, ::footer)

    internal fun blocks(): List<ReportBlock> = buildList {
        said.clear()
        add(head())
        if (me != null) add(score(me))
        results.review.forEach { add(question(it)) }
    }

    /** Words in the quiz language: Urdu in Nastaliq from the right, like on the pages of the quiz. */
    private fun words(text: QuizText, size: Float, width: Float, bold: Boolean = false) =
        if (text.shownIn(language) == SalahLanguage.Urdu) Words(urdu(text[language].noted(), arabic), size * 1.12f, width)
        else Words(PaperText(text[language].noted(), size, width, bold = bold, align = if (isFromRight) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL, lines = 40, smallest = 1f))

    /**
     * A question or an answer. The Nastaliq font keeps much empty room over and under each line, which made 25 questions fill 13 pages.
     * Here Urdu is as high as its letters are, with a little room around them, so nothing of a letter is cut off.
     */
    private inner class Words private constructor(private val layout: Layout, private val top: Float, val height: Float) {
        val lines get() = layout.lineCount
        constructor(text: PaperText) : this(text.layout, 0f, text.height)
        constructor(layout: Layout, ink: ClosedFloatingPointRange<Float>) : this(layout, ink.start, ink.endInclusive - ink.start)
        constructor(text: CharSequence, size: Float, width: Float) : this(urduLayout(text, size, width), size)
        private constructor(layout: Layout, size: Float) : this(layout, ink(layout, size))

        fun draw(canvas: Canvas, x: Float, y: Float) {
            val saved = canvas.save()
            canvas.translate(x, y - top)
            layout.draw(canvas)
            canvas.restoreToCount(saved)
        }
    }

    private fun urduLayout(text: CharSequence, size: Float, width: Float): Layout = StaticLayout.Builder.obtain(text, 0, text.length, TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
        textSize = size
        color = PaperColors.ink.toArgb()
        typeface = nastaliq
    }, width.toInt().coerceAtLeast(1)).setIncludePad(false).setTextDirection(TextDirectionHeuristics.RTL).setLineSpacing(0f, LINES).build()

    /**
     * From the top of the highest letter to the bottom of the lowest, with [ROOM] around. The text is drawn once to see where its letters
     * are, as the font's own figures for Nastaliq say much more than the letters take, and Arabic words in it are in another font.
     */
    private fun ink(layout: Layout, size: Float): ClosedFloatingPointRange<Float> {
        val high = layout.height.coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(layout.width.coerceAtLeast(1) * FINE, high * FINE, Bitmap.Config.ALPHA_8)
        try {
            Canvas(bitmap).apply { scale(FINE.toFloat(), FINE.toFloat()); layout.draw(this) }
            val row = ByteArray(bitmap.width)
            val pixels = java.nio.ByteBuffer.allocate(bitmap.rowBytes * bitmap.height).also(bitmap::copyPixelsToBuffer).array()
            fun hasInk(y: Int): Boolean { System.arraycopy(pixels, y * bitmap.rowBytes, row, 0, row.size); return row.any { it.toInt() != 0 } }
            val first = (0 until bitmap.height).firstOrNull(::hasInk) ?: return 0f..high.toFloat()
            val last = (bitmap.height - 1 downTo first).first(::hasInk)
            return max(0f, first.toFloat() / FINE - ROOM * size)..(last + 1).toFloat() / FINE + ROOM * size
        } finally { bitmap.recycle() }
    }
    /** The app's own words, which are English. They stand on the side the page is read from. */
    private fun label(text: String, size: Float, width: Float, color: Color = PaperColors.soft, bold: Boolean = false, fromRight: Boolean = false) =
        PaperText(text.noted(), size, width, color, bold, if (fromRight) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL, lines = 3, smallest = 1f)

    private fun head(): ReportBlock {
        val width = inner - 90
        // The name on top. Somebody who just played without one has no name line.
        val who = name.takeIf { it.isNotEmpty() }?.let { PaperText(it.noted(), 24f, width, bold = true, lines = 2, smallest = 0.6f) }
        val quiz = PaperText(title.noted(), if (who == null) 22f else 14f, width, bold = true, lines = 2)
        val day = PaperText(times.date(results.startsAt).noted(), 11f, width, PaperColors.soft, lines = 2, smallest = 1f)
        val app = PaperText("Daura", 14f, 80f, PaperColors.green, bold = true, align = Layout.Alignment.ALIGN_OPPOSITE)
        val late = me?.lateness?.let { PaperText(it.noted(), 11f, width, PaperColors.soft, lines = 2, smallest = 1f) }
        val texts = listOfNotNull(who, quiz, day, late)
        val high = texts.sumOf { it.height + 3.0 }.toFloat()
        return ReportBlock(high + 14) { canvas ->
            var y = 0f
            texts.forEach { it.draw(canvas, 0f, y); y += it.height + 3 }
            app.draw(canvas, inner - 80, 4f)
        }
    }

    private fun score(me: QuizResults.Mine): ReportBlock {
        val place = me.place?.takeIf { me.points > 0 }
        val players = results.prizePlayers
        val top = place?.let { label("${ordinal(it)} place" + if (players != null) " of ${count(players, "player")} in the prize round" else " in the prize round", 17f, inner - 28, PaperColors.green, true) }
        val hasReview = results.review.isNotEmpty()
        val facts = listOfNotNull(
            "${me.points}" to if (me.points == 1) "point" else "points", "${me.right} of ${me.total}" to "right",
            if (hasReview) "${(me.total - me.right - results.missed).coerceAtLeast(0)}" to "wrong" else null, if (hasReview) "${results.missed}" to "missed" else null,
            me.averageMs?.let { "%.1f s".format(Locale.ROOT, it / 1000.0) to "average time" },
        )
        val each = (inner - 28) / facts.size
        val drawn = facts.map { (value, name) -> PaperText(value.noted(), 17f, each, bold = true, align = Layout.Alignment.ALIGN_CENTER) to PaperText(name.noted(), 10f, each, PaperColors.soft, align = Layout.Alignment.ALIGN_CENTER) }
        val row = drawn.maxOf { it.first.height + it.second.height + 2 }
        val high = 14 + (top?.let { it.height + 10 } ?: 0f) + row + 14
        return ReportBlock(high + 14) { canvas ->
            canvas.box(RectF(0f, 0f, inner, high), 14f, PaperColors.green.copy(alpha = 0.07f))
            var y = 14f
            top?.let { it.draw(canvas, 14f, y); y += it.height + 10 }
            drawn.forEachIndexed { index, (value, name) -> value.draw(canvas, 14 + each * index, y); name.draw(canvas, 14 + each * index, y + value.height + 2) }
        }
    }

    private fun question(one: QuizResults.Reviewed): ReportBlock {
        val width = inner - 24
        val isRight = one.yourChoice == one.correct
        val number = label("Question ${one.index + 1}", 10f, width / 2, bold = true)
        // In words, so that it can be read without the colours.
        val how = me?.let { label(if (isRight) "Right" else if (one.yourChoice == null) "Missed" else "Wrong", 10f, width / 2, if (isRight) PaperColors.green else PaperColors.goldDeep, true, fromRight = true) }
        val asked = words(one.text, 13f, width, bold = true)
        // In the order it had on this phone.
        val options = one.options.shuffledFor(device, results.roundId, one.index)
        // Two beside each other where each fits in one line, which halves the pages. In Urdu the first is on the right.
        val half = (width - BETWEEN) / 2
        val rows = options.map { Answer(it, it.id == one.correct, it.id == one.yourChoice, half) }.takeIf { all -> all.all { it.isShort } }?.chunked(2)
            ?: options.map { listOf(Answer(it, it.id == one.correct, it.id == one.yourChoice, width)) }
        val place = book?.placeName(one.chapter, one.lesson)?.let { label(it, 10f, width, fromRight = isFromRight) }
        val top = 10 + number.height + 6
        val high = top + asked.height + 6 + rows.sumOf { row -> row.maxOf { it.height } + 3.0 }.toFloat() + (place?.let { it.height + 4 } ?: 0f) + 8
        return ReportBlock(high + 8) { canvas ->
            canvas.frame(RectF(0f, 0f, inner, high), 12f, Color(0xFFDCDCDC), 1f)
            number.draw(canvas, 12f, 10f)
            how?.draw(canvas, 12 + width / 2, 10f)
            asked.draw(canvas, 12f, top)
            var y = top + asked.height + 6
            for (row in rows) {
                val tall = row.maxOf { it.height }
                row.forEachIndexed { index, answer -> answer.draw(canvas, 12f + if ((index == 1) != (isFromRight && row.size > 1)) half + BETWEEN else 0f, y, tall) }
                y += tall + 3
            }
            place?.draw(canvas, 12f, y + 2)
        }
    }

    /** One answer in its row: a mark, the answer, and under it in words whether it is the right one and whether it is the player's own. */
    private inner class Answer(option: QuizOption, private val isRight: Boolean, private val isMine: Boolean, private val width: Float) {
        private val text = words(option.text, 12f, width - MARK - 16)
        private val word = (if (isRight && isMine) "Your answer, right" else if (isRight) "Right answer" else if (isMine) "Your answer" else null)
            ?.let { label(it, 9f, width - MARK - 16, if (isRight) PaperColors.green else PaperColors.red, true, fromRight = isFromRight) }
        val height = max(MARK, text.height + (word?.height ?: 0f)) + 8
        val isShort get() = text.lines == 1

        /** [tall]: as high as the one beside it. */
        fun draw(canvas: Canvas, x: Float, y: Float, tall: Float = height) {
            if (isRight) canvas.box(RectF(x, y, x + width, y + tall), 6f, PaperColors.green.copy(alpha = 0.12f))
            if (isRight || isMine) canvas.mark(if (isFromRight) x + width - 8 - MARK else x + 8, y + 4 + max(0f, (text.height - MARK) / 2), isRight)
            val left = if (isFromRight) x else x + 8 + MARK + 8
            text.draw(canvas, left, y + 4)
            word?.draw(canvas, left, y + 4 + text.height)
        }
    }

    /** A check for the right answer, a cross for a wrong one of the player's own. */
    private fun Canvas.mark(x: Float, y: Float, isRight: Boolean) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = (if (isRight) PaperColors.green else PaperColors.red).toArgb(); style = Paint.Style.STROKE; strokeWidth = 1.8f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        val path = Path()
        if (isRight) { path.moveTo(x + 1, y + 6.5f); path.lineTo(x + 4.5f, y + 10); path.lineTo(x + 11, y + 2.5f) }
        else { path.moveTo(x + 2, y + 2); path.lineTo(x + 10, y + 10); path.moveTo(x + 10, y + 2); path.lineTo(x + 2, y + 10) }
        drawPath(path, paint)
    }

    private fun footer(canvas: Canvas, page: Int, pages: Int) {
        PaperText("Made in the Daura app", 9f, 300f, PaperColors.soft).draw(canvas, 0f, 12f)
        if (pages > 1) PaperText("Page $page of $pages", 9f, 100f, PaperColors.soft, align = Layout.Alignment.ALIGN_OPPOSITE).draw(canvas, inner - 100, 12f)
    }

    private companion object {
        const val MARK = 12f
        /** Between two answers beside each other. */
        const val BETWEEN = 8f
        /** How many points of the bitmap one point of the page is, where the letters are looked for. */
        const val FINE = 2
        /** Of the size of the letters, over and under Urdu. */
        const val ROOM = 0.12f
        /** Of the font's own line height, between the lines of one Urdu text. */
        const val LINES = 0.8f
    }
}
