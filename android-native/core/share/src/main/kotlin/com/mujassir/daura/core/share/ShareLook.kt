package com.mujassir.daura.core.share

import androidx.compose.ui.graphics.Color
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.content.quran.Translation
import com.mujassir.daura.core.data.settings.SupportLanguage
import com.mujassir.daura.core.data.settings.setting
import com.mujassir.daura.core.design.ArabicFont
import kotlinx.serialization.Serializable

/** [width] and [height] in points; the picture has three times as many pixels. [smallest]: how small the text may become. A horizontal picture is shown smaller on a phone. */
enum class ShareShape(val ratio: String, val width: Int, val height: Int, val smallest: Float) {
    Vertical("9:16", 360, 640, 0.62f), Portrait("4:5", 360, 450, 0.62f), Square("1:1", 360, 360, 0.62f), Horizontal("16:9", 640, 360, 0.8f)
}

enum class ShareStyle(val title: String) {
    Photo("Full Photo"), Panel("Panel"), Page("Page"), Plain("Plain")
}

/** Where the words are on the card, from top to bottom. */
enum class SharePlace { Top, Middle, Bottom }

/** Fixed colours, as a picture has no dark mode. */
enum class ShareGround(val color: Color, val isLight: Boolean) {
    Green(Color(0xFF133C29), false), Cream(Color(0xFFF6F0E0), true), Dark(Color(0xFF131519), false)
}

/** What a colour of the text is called. */
class ShareInk(val name: String, val color: Color)

private val brown = Color(0xFF835D18)
/** The gold of the text on a dark ground, the least bright of its colours. */
internal val paleGold = Color(0xFFE4BF71)

/** A part of the day has its own photo to start with. */
enum class PartOfDay(val photo: String) {
    Morning("sunrise"), Day("sea"), Evening("sunset"), Night("night");

    companion object {
        fun of(hour: Int) = when (hour) { in 5..10 -> Morning; in 11..15 -> Day; in 16..19 -> Evening; else -> Night }
    }
}

/** The choices of the preview, kept for the next share. */
@Serializable
data class ShareLook(
    val style: ShareStyle = ShareStyle.Photo,
    val shape: ShareShape = ShareShape.Vertical,
    /** The photo chosen last, also while a plain card is shown. */
    val photo: String = "sunrise",
    /** The clip behind a video, in place of the photo; null for none. A picture has the photo. */
    val moving: String? = null,
    /** When that was; null before the first share. */
    private val partOfDay: PartOfDay? = null,
    /** From 0, just dark enough to read the text, to 1. */
    val shade: Float = 0f,
    /** In points. */
    val blur: Float = 0f,
    /** Of a plain card. */
    val ground: ShareGround = ShareGround.Green, val pattern: Boolean = false,
    /** Its place among [inks]. */
    val ink: Int = 0,
    val centred: Boolean = true,
    /** null until one is chosen ([ShareDesign.place]). */
    val place: SharePlace? = null,
    val arabicSize: Float = 1f, val meaningSize: Float = 1f,
    /** null: the app's own Arabic font. */
    val arabicFont: String? = null,
    val showsMeaning: Boolean = true, val showsPronunciation: Boolean = false,
    /** Of a video. null: the reciter chosen in the app. */
    val reciter: Int? = null,
    /** The word being recited has a colour of its own. */
    val marksWords: Boolean = true,
    /** The translation is read aloud after each ayah, where there is a recording of it. */
    val readsMeaning: Boolean = false,
    /** null until one is chosen here: a translation, or a language, other than the supporting one's. */
    private val translation: Int? = null, private val language: String? = null,
    /** The supporting language they were chosen with. With another one they no longer count. */
    private val chosenWith: String? = null,
) {
    /** The photo of the last share stays in the same part of the day. At another time, and the first time, it is that time's. */
    fun openedAt(hour: Int) = PartOfDay.of(hour).let { now -> if (now == partOfDay) this else copy(photo = now.photo, partOfDay = now) }

    /** An ayah's translation: in the supporting language, and the [reader]'s own one where that is in it. */
    fun translation(support: SupportLanguage, reader: Int): Translation {
        val language = if (support == SupportLanguage.Urdu) "Urdu" else "English"
        return translation?.takeIf { chosenWith == support.key }?.let(Translation::find)
            ?: Translation.find(reader)?.takeIf { it.language == language } ?: Translation.offered.first { it.language == language }
    }

    /** The meaning of a hadith, a dua or the verse of the day. */
    fun language(support: SupportLanguage) = language?.takeIf { chosenWith == support.key }?.let(SalahLanguage::of)
        ?: if (support == SupportLanguage.Urdu) SalahLanguage.Urdu else SalahLanguage.English

    fun choose(translation: Translation, support: SupportLanguage) = copy(translation = translation.id, language = language.takeIf { chosenWith == support.key }, chosenWith = support.key)
    fun choose(language: SalahLanguage, support: SupportLanguage) = copy(language = language.key, translation = translation.takeIf { chosenWith == support.key }, chosenWith = support.key)

    companion object {
        val setting = setting("share.look", "")
        const val MAX_BLUR = 12f
        val sizes = 0.6f..1.6f
    }
}

/** A look, with all that follows from it. */
internal class ShareDesign(val look: ShareLook, val font: ArabicFont) {
    val shape = look.shape
    val style = look.style
    /** The ground the text is on. */
    val isLight = when (style) { ShareStyle.Photo -> false; ShareStyle.Panel, ShareStyle.Page -> true; ShareStyle.Plain -> look.ground.isLight }
    val accent = if (isLight) brown else paleGold
    val inks = inks(isLight)
    val ink = inks[look.ink.coerceIn(inks.indices)].color
    /** Of the word being recited: the gold, or the first colour where the text is gold itself. */
    val mark = if (ink == accent) inks.first().color else accent

    /** The photo of a panel is beside the words in a horizontal card, else above them, where it takes the room they leave. */
    val isSideBySide = style == ShareStyle.Panel && shape == ShareShape.Horizontal
    /** A panel is above or below its photo. */
    val places = if (style == ShareStyle.Panel && !isSideBySide) listOf(SharePlace.Top, SharePlace.Bottom) else SharePlace.entries
    /** Until one is chosen it is the upper part of a photo, below the photo of a panel, and the middle of the others. */
    val place = look.place?.takeIf { it in places } ?: if (style == ShareStyle.Photo) SharePlace.Top else if (SharePlace.Middle in places) SharePlace.Middle else SharePlace.Bottom
    /** What the photo is of goes where the words are not. */
    val subject = if (place == SharePlace.Bottom) 1 - SUBJECT else SUBJECT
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
        ShareStyle.Panel -> PANEL_PADDING * 2 + 2
        ShareStyle.Page -> PAGE_MARGIN * 2 + PAGE_PADDING * 2
    }
    /** How high the words may be. */
    val room = shape.height - around - if (style == ShareStyle.Panel && !isSideBySide) leastPhoto else 0f
    /** Over a photo, or with one above, short words leave some of it to see. */
    val largest = if (style == ShareStyle.Plain || isSideBySide) 1.5f else 1.2f

    /** Where words of this height begin over a photo, in points. */
    fun wordsTop(high: Float): Float {
        val least = photoTop.toFloat()
        val left = shape.height - high
        return when (place) { SharePlace.Top -> least; SharePlace.Middle -> maxOf(left / 2, least); SharePlace.Bottom -> maxOf(left - least, least) }
    }

    companion object {
        /** Between the text and the edge. */
        const val MARGIN = 30
        const val SIDE_PHOTO = 230
        const val PANEL_PADDING = 26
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
