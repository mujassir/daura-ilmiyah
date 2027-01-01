package com.mujassir.daura.feature.quiz

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.TextPaint
import com.mujassir.daura.core.media.SharedFiles
import java.io.File
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable

/**
 * A certificate of the quiz or of its course. The server decides who gets which one (web-admin/src/certificates.ts).
 * [kind]: `course`, `both` or `quiz`. [result]: `1`, `2` or `3` for a winner, `top5` or `top10`; nothing for the course alone.
 * [state]: `waiting` until an admin has approved a winner, then `ready`. [quizDate]: like 2027-01-29.
 */
@Serializable
data class Certificate(
    val roundId: String, val title: String = "", val kind: String, val result: String? = null, val state: String = "waiting", val name: String = "",
    /** The name can no longer be changed here. */
    val nameFixed: Boolean = false, val course: String = "", val instructor: String? = null, val quizDate: String? = null,
) {
    val isReady get() = state == "ready"
    /** The gold, silver or bronze seal. */
    internal val seal: String? get() = result?.takeIf { it in listOf("1", "2", "3") }?.let { "seal$it" }
    internal val resultText: String? get() = result?.let { mapOf("1" to "1st place", "2" to "2nd place", "3" to "3rd place", "top5" to "Top 5", "top10" to "Top 10")[it] ?: it }
    /** 29 January 2027 */
    internal val day: String? get() = quizDate?.let { runCatching { LocalDate.parse(it).format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)) }.getOrDefault(it) }
    /** "Sifat Salat an-Nabi ﷺ Course" is a course on "Sifat Salat an-Nabi ﷺ". */
    internal val topic: String get() = course.replace(Regex("\\s+course$", RegexOption.IGNORE_CASE), "")
    internal val kindText get() = when (kind) { "course" -> "Course completion"; "both" -> "Course and quiz"; else -> "Quiz" }

    /** The words under the name. A part in ** is bold. */
    internal val sentence: List<String> get() = when (kind) {
        "course" -> listOf("has successfully completed the", "**$course**.")
        "both" -> listOf("has completed the **$course**", "and passed its quiz on **${day.orEmpty()}**.")
        else -> listOf("has passed the quiz on **$topic**.")
    }

    /** All of it, for TalkBack. */
    internal val spoken: String get() = listOfNotNull(
        if (kind == "quiz") "Quiz Certificate." else "Certificate of Completion.", "$course.", "This is to certify that $name ${sentence.joinToString(" ").replace("**", "")}",
        resultText?.let { "Result: $it." }, if (instructor != null) "$instructor, Course Instructor." else day?.let { "Quiz date: $it." },
    ).joinToString(" ")

    internal val fileName get() = SharedFiles.name(listOf("Certificate", topic.replace("ﷺ", "").trim(), name).joinToString(" "))
}

/** [key]: of a round played with a name only, to ask for it again. Those of the confirmed email have none. */
@Serializable data class KeptCertificate(val certificate: Certificate, val key: String? = null)

/** What the server says about one round now: with nothing, it was taken back. */
internal fun List<KeptCertificate>.with(round: String, certificate: Certificate?, key: String?): List<KeptCertificate> = when {
    certificate == null -> filter { it.certificate.roundId != round }
    any { it.certificate.roundId == round } -> map { if (it.certificate.roundId == round) KeptCertificate(certificate, key) else it }
    else -> listOf(KeptCertificate(certificate, key)) + this
}
/** All of the confirmed email, the latest first. */
internal fun List<KeptCertificate>.withEmail(list: List<Certificate>) = list.map { KeptCertificate(it) } + filter { kept -> kept.key != null && list.none { it.roundId == kept.certificate.roundId } }

@Serializable internal data class Certificates(val certificates: List<Certificate> = emptyList())
@Serializable internal data class CertificateNamed(val certificate: Certificate? = null)
@Serializable internal data class CertificateName(val name: String)
@Serializable internal data class SignInRequest(val email: String, val code: String)
@Serializable internal data class SignedIn(val token: String, val name: String = "", val email: String = "")

/** Draws a certificate, on an A4 page or as a picture. All places are those of the drawing it was approved as, 1123 by 794. The same on iPhone and on the web page. */
internal class CertificateDrawing(private val context: Context, private val one: Certificate) {
    private fun picture(name: String): Bitmap = context.assets.open("certificate/$name.png").use(BitmapFactory::decodeStream)
    private val fine = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)

    fun draw(canvas: Canvas) {
        canvas.drawBitmap(picture(if (one.kind in listOf("course", "both")) one.kind else "quiz"), null, RectF(0f, 0f, WIDTH, HEIGHT), fine)
        one.seal?.let { canvas.drawBitmap(picture(it), null, RectF(922f, 138f, 922f + 140, 138f + 186), fine) }
        canvas.write("**${one.course}**", 561.5f, 203f, 36f, 540f, WHITE)
        canvas.write(one.name, 622f, 425f, 31f, 590f, weight = 600)
        val (size, places) = when (one.kind) { "course" -> 27f to listOf(538f, 579f); "both" -> 25f to listOf(500f, 541f); else -> 27f to listOf(516f) }
        one.sentence.zip(places).forEach { (line, y) -> canvas.write(line, 561.5f, y, size, 900f) }
        one.resultText?.let { canvas.write(it, 622f, if (one.kind == "both") 615f else 608f, 26f, 200f, weight = 600) }
        if (one.instructor != null) canvas.write("**${one.instructor}**", 561.5f, 699f, 25f, 320f) else one.day?.let { canvas.write("Quiz date  **$it**", 561.5f, 690f, 18f, 400f) }
    }

    /** Words in one style, or the sign ﷺ, which is a picture: fonts draw it at very different sizes. */
    private class Piece(val text: String?, val paint: TextPaint) { val width get() = if (text == null) SIGN_WIDTH * paint.textSize else paint.measureText(text) }

    /** One line, with its middle at x and y. A long one gets smaller letters. */
    private fun Canvas.write(text: String, x: Float, y: Float, size: Float, width: Float, color: Int = GREEN, weight: Int = 400) {
        val pieces = text.split("**").flatMapIndexed { index, part ->
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply { this.color = color; textSize = size; typeface = Typeface.create(Typeface.SERIF, if (index % 2 == 1) 700 else weight, false) }
            part.split("ﷺ").flatMapIndexed { at, words -> listOfNotNull(if (at > 0) Piece(null, paint) else null, words.takeIf { it.isNotEmpty() }?.let { Piece(it, paint) }) }
        }
        val wide = pieces.sumOf { it.width.toDouble() }.toFloat()
        val shown = if (wide > width) size * width / wide else size
        pieces.forEach { it.paint.textSize = shown }
        var left = x - pieces.sumOf { it.width.toDouble() }.toFloat() / 2
        val line = y + shown * MIDDLE
        for (piece in pieces) {
            if (piece.text != null) drawText(piece.text, left, line, piece.paint)
            else drawBitmap(picture(if (color == WHITE) "saw-white" else "saw"), null, RectF(left, line + shown * (SIGN_UNDER - SIGN_HEIGHT), left + piece.width, line + shown * SIGN_UNDER), fine)
            left += piece.width
        }
    }

    /** [scale] 1: 1123 pixels wide. */
    suspend fun bitmap(scale: Float): Bitmap = withContext(Dispatchers.Default) {
        Bitmap.createBitmap((WIDTH * scale).toInt(), (HEIGHT * scale).toInt(), Bitmap.Config.ARGB_8888).also { Canvas(it).apply { scale(scale, scale); draw(this) } }
    }

    /** One A4 page, lying. */
    suspend fun pdf(): File = withContext(Dispatchers.Default) {
        val file = File(SharedFiles.folder(context), "${one.fileName}.pdf")
        val document = PdfDocument()
        try {
            val page = document.startPage(PdfDocument.PageInfo.Builder(842, 595, 1).create())
            page.canvas.scale(842 / WIDTH, 595 / HEIGHT)
            draw(page.canvas)
            document.finishPage(page)
            file.outputStream().buffered().use(document::writeTo)
        } finally { document.close() }
        file
    }

    companion object {
        const val WIDTH = 1123f
        const val HEIGHT = 794f
        private const val GREEN = 0xFF07514E.toInt()
        private const val WHITE = -1
        /** All of the size of the letters: from the middle of a line down to its baseline, and how the sign stands on that. */
        private const val MIDDLE = 0.34f
        private const val SIGN_WIDTH = 1.058f
        private const val SIGN_HEIGHT = 0.965f
        private const val SIGN_UNDER = 0.147f
    }
}
