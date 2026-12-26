package com.mujassir.daura.core.share

import androidx.compose.ui.graphics.Color
import com.mujassir.daura.core.data.settings.setting
import com.mujassir.daura.core.design.ArabicFont
import kotlinx.serialization.Serializable

/** [width] and [height] in points; the picture has three times as many pixels. [smallest]: how small the text may become. A horizontal picture is shown smaller on a phone. */
enum class ShareShape(val ratio: String, val width: Int, val height: Int, val smallest: Float) {
    Vertical("9:16", 360, 640, 0.62f), Portrait("4:5", 360, 450, 0.62f), Square("1:1", 360, 360, 0.62f), Horizontal("16:9", 640, 360, 0.8f)
}

enum class ShareStyle(val title: String) {
    Photo("Full Photo"), Panel("Panel"), Page("Page"), Plain("Plain");

    companion object {
        /** What each kind starts with. */
        fun first(kind: SharePiece.Kind) = when (kind) { SharePiece.Kind.Ayah -> Photo; SharePiece.Kind.Hadith -> Panel; SharePiece.Kind.Dua -> Page }
    }
}

/** Fixed colours, as a picture has no dark mode. */
enum class ShareGround(val color: Color, val isLight: Boolean) {
    Green(Color(0xFF133C29), false), Cream(Color(0xFFF6F0E0), true), Dark(Color(0xFF131519), false)
}

/** What a colour of the text is called. */
class ShareInk(val name: String, val color: Color)

private val brown = Color(0xFF835D18)
/** The gold of the text on a dark ground, the least bright of its colours. */
internal val paleGold = Color(0xFFE4BF71)

enum class ShareLettering { Standard, Serif, Condensed }

/** The choices of the preview, kept for the next share. */
@Serializable
data class ShareLook(
    /** Each kind remembers its own style. */
    val styles: Map<SharePiece.Kind, ShareStyle> = emptyMap(),
    val shape: ShareShape = ShareShape.Vertical,
    /** The photo chosen last, also while a plain card is shown. */
    val photo: String = "sunrise",
    /** From 0, just dark enough to read the text, to 1. */
    val shade: Float = 0f,
    /** In points. */
    val blur: Float = 0f,
    /** Of a plain card. */
    val ground: ShareGround = ShareGround.Green, val pattern: Boolean = false,
    /** Its place among [inks]. */
    val ink: Int = 0,
    val centred: Boolean = true,
    val arabicSize: Float = 1f, val meaningSize: Float = 1f,
    /** null: the app's own Arabic font. */
    val arabicFont: String? = null,
    val lettering: ShareLettering = ShareLettering.Standard,
    val showsMeaning: Boolean = true, val showsPronunciation: Boolean = false,
    /** null until one is chosen here: the translation, or the language, the app is read with. */
    val translation: Int? = null, val language: String? = null,
) {
    fun style(kind: SharePiece.Kind) = styles[kind] ?: ShareStyle.first(kind)
    fun with(kind: SharePiece.Kind, style: ShareStyle) = copy(styles = styles + (kind to style))

    companion object {
        val setting = setting("share.look", "")
        const val MAX_BLUR = 12f
        val sizes = 0.6f..1.6f
    }
}

/** A look for one kind of piece, with all that follows from it. */
internal class ShareDesign(val look: ShareLook, kind: SharePiece.Kind, val font: ArabicFont) {
    val shape = look.shape
    val style = look.style(kind)
    /** The ground the text is on. */
    val isLight = when (style) { ShareStyle.Photo -> false; ShareStyle.Panel, ShareStyle.Page -> true; ShareStyle.Plain -> look.ground.isLight }
    val accent = if (isLight) brown else paleGold
    val inks = inks(isLight)
    val ink = inks[look.ink.coerceIn(inks.indices)].color

    /** The photo of a panel is beside the words in a horizontal card, else above them, where it takes the room they leave. */
    val isSideBySide = style == ShareStyle.Panel && shape == ShareShape.Horizontal
    val wordsWidth = when {
        isSideBySide -> shape.width - SIDE_PHOTO
        style == ShareStyle.Page -> shape.width - PAGE_MARGIN * 2
        else -> shape.width
    }
    val wordsPadding = if (style == ShareStyle.Page || isSideBySide) 24 else 32
    val photoTop = if (shape == ShareShape.Vertical) 56 else MARGIN
    val leastPhoto = shape.height * if (shape == ShareShape.Vertical) 0.24f else 0.2f
    /** All that is above and below the words, without the photo of a panel. */
    val around = when (style) {
        ShareStyle.Plain -> MARGIN * 2
        ShareStyle.Photo -> photoTop + MARGIN
        ShareStyle.Panel -> 26 * 2 + 2
        ShareStyle.Page -> PAGE_MARGIN * 2 + PAGE_PADDING * 2
    }
    /** How high the words may be. */
    val room = shape.height - around - if (style == ShareStyle.Panel && !isSideBySide) leastPhoto else 0f
    /** Over a photo, or with one above, short words leave some of it to see. */
    val largest = if (style == ShareStyle.Plain || isSideBySide) 1.5f else 1.2f

    companion object {
        /** Between the text and the edge. */
        const val MARGIN = 30
        const val SIDE_PHOTO = 230
        /** Around the page, over the photo. */
        const val PAGE_MARGIN = 24
        const val PAGE_PADDING = 28
        /** How far down the photo's subject is, below the text. */
        const val SUBJECT = 0.75f

        /** The text colours that can be read on a light or a dark ground. */
        fun inks(isLight: Boolean) =
            if (isLight) listOf(ShareInk("Dark", Color(0xFF232930)), ShareInk("Green", Color(0xFF1F6438)), ShareInk("Brown", brown))
            else listOf(ShareInk("White", Color.White), ShareInk("Cream", Color(0xFFF6F0E0)), ShareInk("Gold", paleGold))
    }
}
