package com.mujassir.daura.core.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.sp
import com.mujassir.daura.core.content.hadith.FullHadith
import com.mujassir.daura.core.design.ArabicFont
import com.mujassir.daura.core.design.nastaliq
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Three pixels to a point, whatever the phone's own screen and text size: a picture is the same everywhere. */
private const val D = 3f
private val density = Density(D, 1f)

/** A card as it was drawn. [fits]: false where its words are too many for it, or for the card of another ayah of its video, and it must not be sent.
 *  [space]: where it is clear, for a clip to show through. */
class SharePicture internal constructor(val bitmap: Bitmap, val fits: Boolean, internal val space: ShareSpace? = null)

/** Where a photo or a clip is on a card, and how far down its subject should be. In points. */
internal data class ShareSpace(val photo: SharePhoto, val left: Float, val top: Float, val width: Float, val height: Float, val subject: Float) {
    /** Where all of a clip of these measures would be, so that it fills the space. */
    fun place(clipWidth: Int, clipHeight: Int) = photo.place(clipWidth, clipHeight, width, height, subject).translate(left, top)
}

/** Draws the cards. One at a time, and off the main thread. */
@Singleton
class ShareCards @Inject constructor(@ApplicationContext private val context: Context, private val photos: SharePhotos) {
    private val measurer by lazy { TextMeasurer(createFontFamilyResolver(context), density, LayoutDirection.Ltr, cacheSize = 0) }

    /** [scale]: of the words, where it was found before ([fit]). [marked]: letters of the Arabic in another colour; [marksMeaning]: all of the translation. [clear]: with nothing where the photo would be. */
    @Synchronized
    internal fun draw(
        content: ShareContent, design: ShareDesign, photo: SharePhoto, /** The shade is for words of this height; for a test. */ shaded: Float? = null, scale: Float? = null, marked: IntRange? = null, marksMeaning: Boolean = false, clear: Boolean = false,
    ): SharePicture {
        val fitted = if (scale != null) words(content, design, scale, marked, marksMeaning) else fit(content, design)
        val words = fitted ?: words(content, design, design.shape.smallest)
        val shape = design.shape
        val space = space(design, words, photo)
        val bitmap = Bitmap.createBitmap((shape.width * D).toInt(), (shape.height * D).toInt(), Bitmap.Config.ARGB_8888)
        CanvasDrawScope().draw(density, LayoutDirection.Ltr, Canvas(bitmap.asImageBitmap()), Size(bitmap.width.toFloat(), bitmap.height.toFloat())) {
            when (design.style) {
                ShareStyle.Photo -> photo(design, words, space!!, clear, shaded ?: words.height)
                ShareStyle.Panel -> panel(design, words, space!!, clear)
                ShareStyle.Page -> page(design, words, space!!, clear)
                ShareStyle.Plain -> plain(design, words)
            }
        }
        return SharePicture(bitmap, fitted != null, space.takeIf { clear })
    }

    /** The words at the largest scale at which all of them are on the card; null where they would be too small to read. */
    @Synchronized
    internal fun fit(content: ShareContent, design: ShareDesign): ShareWords? {
        fun measure(scale: Float) = words(content, design, scale).takeIf { it.height <= design.room * D }
        var low = design.shape.smallest
        var high = design.largest
        var best = measure(low) ?: return null
        measure(high)?.let { return it }
        repeat(5) {
            val middle = (low + high) / 2
            val fit = measure(middle)
            if (fit != null) { low = middle; best = fit } else high = middle
        }
        return best
    }

    internal fun words(content: ShareContent, design: ShareDesign, scale: Float, marked: IntRange? = null, marksMeaning: Boolean = false) =
        ShareWords(content, design, scale, measurer, context, marked, marksMeaning)

    /** Where the photo is; null on a plain card. */
    internal fun space(design: ShareDesign, words: ShareWords, photo: SharePhoto): ShareSpace? {
        val width = design.shape.width.toFloat()
        val height = design.shape.height.toFloat()
        return when (design.style) {
            ShareStyle.Photo, ShareStyle.Page -> ShareSpace(photo, 0f, 0f, width, height, design.subject)
            ShareStyle.Panel -> if (design.isSideBySide) ShareSpace(photo, 0f, 0f, ShareDesign.SIDE_PHOTO.toFloat(), height, 0.6f) else {
                val high = max(height - words.height / D - design.around, design.leastPhoto)
                // The words, a line and the photo, or the other way round.
                ShareSpace(photo, 0f, if (design.place == SharePlace.Top) height - high else 0f, width, high, 0.6f)
            }
            ShareStyle.Plain -> null
        }
    }

    // The four styles

    private fun DrawScope.photo(design: ShareDesign, words: ShareWords, space: ShareSpace, clear: Boolean, high: Float) {
        val shape = design.shape
        val look = design.look
        behind(space, clear, look.blur)
        val top = design.wordsTop(high / D)
        val end = top + high / D + 10
        val least = photos.light(space.photo, space.width, space.height, space.subject).shade(top - 10, end)
        // No darker or longer than the words need. Over them it is even, and up to the edge they are at; then it fades, as far as there is room.
        val upper = least + max(0.9f - least, 0f) * look.shade
        val rest = min(upper, 0.12f + look.shade * 0.3f)
        val begin = if (design.place == SharePlace.Top) 0f else max((top - 10) / shape.height, 0f)
        val solid = if (design.place == SharePlace.Bottom) 1f else min(end / shape.height, 1f)
        val faded = min(solid + 0.16f, 1f)
        val first = if (begin > 0) rest else upper
        drawRect(Brush.verticalGradient(0f to Color.Black.copy(first), max(begin - 0.16f, 0f) to Color.Black.copy(first), begin to Color.Black.copy(upper), solid to Color.Black.copy(upper), faded to Color.Black.copy(rest), 1f to Color.Black.copy(rest)))
        words.draw(this, 0f, top * D)
    }

    private fun DrawScope.panel(design: ShareDesign, words: ShareWords, space: ShareSpace, clear: Boolean) {
        val shape = design.shape
        drawRect(ShareGround.Cream.color)
        behind(space, clear)
        if (design.isSideBySide) {
            val side = space.width
            drawRect(design.accent, Offset(side * D, 0f), Size(2 * D, size.height))
            words.draw(this, side * D, placed(design, words.height, ShareDesign.PANEL_PADDING))
        } else {
            val high = space.height
            val paper = (shape.height - high - 2) * D
            val isAbove = design.place == SharePlace.Top
            drawRect(design.accent, Offset(0f, if (isAbove) paper else high * D), Size(size.width, 2 * D))
            words.draw(this, 0f, (if (isAbove) 0f else (high + 2) * D) + (paper - words.height) / 2)
        }
    }

    private fun DrawScope.page(design: ShareDesign, words: ShareWords, space: ShareSpace, clear: Boolean) {
        behind(space, clear, design.look.blur)
        val high = words.height + ShareDesign.PAGE_PADDING * 2 * D
        val at = Offset(ShareDesign.PAGE_MARGIN * D, placed(design, high, ShareDesign.PAGE_MARGIN))
        drawIntoCanvas { canvas ->
            val paper = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE; setShadowLayer(10 * D, 0f, 3 * D, 0x4D000000) }
            canvas.nativeCanvas.drawRoundRect(at.x, at.y, size.width - at.x, at.y + high, 14 * D, 14 * D, paper)
        }
        border(design.accent.copy(0.7f), at, Size(size.width - at.x * 2, high), 7f, 9f)
        words.draw(this, at.x, at.y + ShareDesign.PAGE_PADDING * D)
    }

    private fun DrawScope.plain(design: ShareDesign, words: ShareWords) {
        drawRect(design.look.ground.color)
        if (design.look.pattern) star(size.width * 1.35f, design.accent.copy(0.13f))
        border(design.accent.copy(0.65f), Offset.Zero, size, 12f, 10f)
        words.draw(this, 0f, placed(design, words.height, ShareDesign.MARGIN))
    }

    /** The top of what is this [high], in pixels, at its place on the card and [margin] points from the edge. */
    private fun DrawScope.placed(design: ShareDesign, high: Float, margin: Int) = when (design.place) {
        SharePlace.Top -> margin * D
        SharePlace.Middle -> (size.height - high) / 2
        SharePlace.Bottom -> size.height - margin * D - high
    }

    /** A clip is never blurred. */
    private fun DrawScope.behind(space: ShareSpace, clear: Boolean, blur: Float = 0f) = with(space) {
        if (clear) drawRect(Color.Transparent, Offset(left * D, top * D), Size(width * D, height * D), blendMode = BlendMode.Clear)
        else translate(left * D, top * D) { drawIntoCanvas { photos.draw(it.nativeCanvas, D, photo, width, height, subject, if (photo.isMoving) 0f else blur) } }
    }

    /** A thin line [inside] a space, in points. */
    private fun DrawScope.border(color: Color, at: Offset, space: Size, inside: Float, corner: Float) {
        val in_ = (inside + 0.5f) * D
        drawRoundRect(color, at + Offset(in_, in_), Size(space.width - in_ * 2, space.height - in_ * 2), CornerRadius(corner * D), Stroke(D))
    }

    /** The eight-pointed stars of the app's green cards. */
    private fun DrawScope.star(across: Float, color: Color) {
        for (ring in listOf(0.35f, 0.57f, 0.79f)) {
            val side = across * ring / sqrt(2f)
            for (angle in listOf(0f, 45f)) rotate(angle, center) { drawRect(color, Offset(center.x - side / 2, center.y - side / 2), Size(side, side), style = Stroke(D)) }
        }
    }
}

/** The words of a card at one scale, laid out one below the other. [height] in pixels. */
internal class ShareWords(private val content: ShareContent, private val design: ShareDesign, val scale: Float, private val measurer: TextMeasurer, context: Context, private val marked: IntRange? = null, private val marksMeaning: Boolean = false) {
    private class Block(val top: Float, val left: Float, val draw: DrawScope.() -> Unit)

    private val assets = context.assets
    private val look = design.look
    private val urdu = nastaliq(assets)
    private val padding = design.wordsPadding * D
    private val width = (design.wordsWidth * D - padding * 2).roundToInt()
    private val blocks = mutableListOf<Block>()
    var height = 0f
        private set

    init {
        content.title?.let { text(label(it, 14f, FontWeight.SemiBold), 0f) }
        for (part in content.parts) add(part)
        source()
        for (credit in content.credits) text(
            measure(AnnotatedString(credit), TextStyle(design.ink.copy(0.75f), (10 * scale).sp, textAlign = if (look.centred) TextAlign.Center else TextAlign.Start, textDirection = TextDirection.Content)), 4 * scale,
        )
    }

    fun draw(scope: DrawScope, left: Float, top: Float) = with(scope) {
        for (block in blocks) translate(left + padding + block.left, top + block.top) { block.draw(this) }
    }

    private fun add(part: ShareContent.Part) {
        val gap = 12 * scale
        part.heading?.let { text(label(it, 12f, FontWeight.Medium), gap) }
        if (part.arabic.isNotEmpty()) text(arabic(part), gap)
        part.pronunciation?.let {
            text(measure(AnnotatedString(it), TextStyle(design.ink.copy(0.85f), (13 * scale * look.meaningSize).sp, fontStyle = FontStyle.Italic, textAlign = align), true), gap)
        }
        part.meaning?.let { meaning ->
            if (part.arabic.isNotEmpty()) {
                val bar = Size(40 * scale * D, 1.5f * D)
                place(bar.height, bar.width, gap) { drawRoundRect(design.accent, size = bar, cornerRadius = CornerRadius(bar.height / 2)) }
            }
            val style = if (content.code == "ur") urduStyle(18 * scale * look.meaningSize) else (15.5f * scale * look.meaningSize).let {
                TextStyle(fontSize = it.sp, lineHeight = (it * 1.22f + 3 * scale).sp, lineHeightStyle = even, localeList = LocaleList(content.code), textDirection = TextDirection.Ltr)
            }
            text(measure(small(meaning, style), style.copy(color = if (marksMeaning) design.mark else design.ink, textAlign = align), true), gap)
        }
    }

    private val align get() = if (look.centred) TextAlign.Center else TextAlign.Start

    private fun arabic(part: ShareContent.Part): TextLayoutResult {
        val size = 29 * scale * look.arabicSize
        val font = design.font
        val text = part.hafs?.let { AnnotatedString(it, SpanStyle(fontFamily = font.family(assets), fontSize = size.sp)) } ?: font.styled(part.arabic, size.sp, assets)
        // As high as the font's own lines, and the space the app gives between them.
        val line = when (font) { ArabicFont.IndoPak -> 2.11f; ArabicFont.Madinah -> 1.76f; ArabicFont.System -> 1.6f } + font.lineSpace
        val shown = marked?.takeIf { !it.isEmpty() && it.last < text.length }?.let { AnnotatedString.Builder(text).apply { addStyle(SpanStyle(design.mark), it.first, it.last + 1) }.toAnnotatedString() } ?: text
        return measure(shown, TextStyle(design.ink, size.sp, lineHeight = (size * line).sp, lineHeightStyle = even, platformStyle = padded, textAlign = align, textDirection = TextDirection.Rtl, localeList = LocaleList("ar")), true)
    }

    private fun urduStyle(size: Float) = TextStyle(fontSize = size.sp, fontFamily = urdu, lineHeight = (size * 2.2f).sp, lineHeightStyle = even, platformStyle = padded, textDirection = TextDirection.Rtl, localeList = LocaleList("ur"))

    /** A title, a heading or the source. As wide as it needs. */
    private fun label(text: String, size: Float, weight: FontWeight, most: Int = width): TextLayoutResult {
        val style = if (content.isUrdu) urduStyle((size + 2) * scale) else TextStyle(fontSize = (size * scale).sp, textDirection = TextDirection.Content)
        return measure(small(text, style), style.copy(color = design.accent, fontWeight = weight, textAlign = align), most = most)
    }

    /** The source, with the grade beside it. */
    private fun source() {
        val gap = 8 * scale * D
        val grade = content.grade?.let { measure(AnnotatedString(it), TextStyle(Color.White, (11 * scale).sp, FontWeight.SemiBold)) }
        val aside = Offset(8 * scale * D, 3 * scale * D)
        val pill = grade?.let { Size(it.size.width + aside.x * 2, it.size.height + aside.y * 2) }
        val name = label(content.source, 13f, FontWeight.SemiBold, (width - (pill?.let { it.width + gap } ?: 0f)).toInt())
        val high = max(name.size.height.toFloat(), pill?.height ?: 0f)
        place(high, name.size.width + (pill?.let { it.width + gap } ?: 0f), 12 * scale) {
            drawText(name, topLeft = Offset(0f, (high - name.size.height) / 2))
            if (grade != null && pill != null) {
                val at = Offset(name.size.width + gap, (high - pill.height) / 2)
                drawRoundRect(tint, at, pill, CornerRadius(pill.height / 2))
                drawText(grade, topLeft = at + aside)
            }
        }
    }

    /** Dark enough for white letters on every ground. */
    private val tint get() = when (content.strength) {
        FullHadith.Strength.Sahih -> Color(0xFF1F733D)
        FullHadith.Strength.Hasan -> Color(0xFF835D18)
        FullHadith.Strength.Weak -> Color(0xFFB35400)
        FullHadith.Strength.Fabricated -> Color(0xFFB81C1C)
        null -> Color(0xFF595959)
    }

    private fun measure(text: AnnotatedString, style: TextStyle, fills: Boolean = false, most: Int = width) =
        measurer.measure(text, style, constraints = Constraints(minWidth = if (fills) width else 0, maxWidth = most.coerceAtLeast(1)))

    private fun text(laid: TextLayoutResult, /** In points. */ gap: Float) = place(laid.size.height.toFloat(), laid.size.width.toFloat(), gap) { drawText(laid) }

    private fun place(high: Float, wide: Float, gap: Float, draw: DrawScope.() -> Unit) {
        if (blocks.isNotEmpty()) height += gap * D
        blocks += Block(height, if (look.centred) (width - wide) / 2 else if (content.isUrdu) width - wide else 0f, draw)
        height += high
    }

    /** At full size the sign ﷺ reaches into the lines around it. */
    private fun small(text: String, style: TextStyle) = buildAnnotatedString {
        text.split('ﷺ').forEachIndexed { index, words ->
            if (index > 0) withStyle(SpanStyle(fontSize = style.fontSize * 0.7f)) { append('ﷺ') }
            append(words)
        }
    }

    private companion object {
        val even = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)
        val padded = PlatformTextStyle(includeFontPadding = true)
    }
}
