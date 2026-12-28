package com.mujassir.daura.feature.quiz

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.text.Layout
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
        if (text.shownIn(language) == SalahLanguage.Urdu) PaperText(urdu(text[language].noted(), arabic), size * 1.12f, width, lines = 40, smallest = 1f, face = nastaliq, rightToLeft = true)
        else PaperText(text[language].noted(), size, width, bold = bold, align = if (isFromRight) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL, lines = 40, smallest = 1f)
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
        val texts = listOfNotNull(who, quiz, day)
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
        val answers = one.options.shuffledFor(device, results.roundId, one.index).map { Answer(it, it.id == one.correct, it.id == one.yourChoice, width) }
        val place = book?.placeName(one.chapter, one.lesson)?.let { label(it, 10f, width, fromRight = isFromRight) }
        val top = 10 + number.height + 6
        val high = top + asked.height + 8 + answers.sumOf { it.height + 4.0 }.toFloat() + (place?.let { it.height + 6 } ?: 0f) + 8
        return ReportBlock(high + 10) { canvas ->
            canvas.frame(RectF(0f, 0f, inner, high), 12f, Color(0xFFDCDCDC), 1f)
            number.draw(canvas, 12f, 10f)
            how?.draw(canvas, 12 + width / 2, 10f)
            asked.draw(canvas, 12f, top)
            var y = top + asked.height + 8
            for (answer in answers) { answer.draw(canvas, 12f, y); y += answer.height + 4 }
            place?.draw(canvas, 12f, y + 2)
        }
    }

    /** One answer in its row: a mark, the answer, and under it in words whether it is the right one and whether it is the player's own. */
    private inner class Answer(option: QuizOption, private val isRight: Boolean, private val isMine: Boolean, private val width: Float) {
        private val text = words(option.text, 12f, width - MARK - 16)
        private val word = (if (isRight && isMine) "Your answer, right" else if (isRight) "Right answer" else if (isMine) "Your answer" else null)
            ?.let { label(it, 9f, width - MARK - 16, if (isRight) PaperColors.green else PaperColors.red, true, fromRight = isFromRight) }
        val height = max(MARK, text.height + (word?.height ?: 0f)) + 10

        fun draw(canvas: Canvas, x: Float, y: Float) {
            if (isRight) canvas.box(RectF(x, y, x + width, y + height), 6f, PaperColors.green.copy(alpha = 0.12f))
            if (isRight || isMine) canvas.mark(if (isFromRight) x + width - 8 - MARK else x + 8, y + 5 + max(0f, (text.height - MARK) / 2), isRight)
            val left = if (isFromRight) x else x + 8 + MARK + 8
            text.draw(canvas, left, y + 5)
            word?.draw(canvas, left, y + 5 + text.height)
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

    private companion object { const val MARK = 12f }
}
