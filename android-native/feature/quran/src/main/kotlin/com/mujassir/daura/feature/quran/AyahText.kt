package com.mujassir.daura.feature.quran

import androidx.compose.foundation.text.BasicText
import android.graphics.Typeface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import com.mujassir.daura.core.content.quran.MadinahFonts
import com.mujassir.daura.core.content.quran.MadinahWords
import com.mujassir.daura.core.content.quran.MushafLayout
import com.mujassir.daura.core.content.quran.QuranText
import com.mujassir.daura.core.content.quran.Ruku
import com.mujassir.daura.core.content.quran.Script
import com.mujassir.daura.core.design.ArabicFont
import com.mujassir.daura.core.design.Daura

/** One ayah as text, in one of the scripts, and where each of its words is. */
class SetAyah(val verse: Int, val script: Script, val text: AnnotatedString, internal val places: List<IntRange>, val lineHeight: TextUnit,
    /** The ruku that ends with it. */ val ruku: Ruku? = null, /** The ayah's own sign, with the font of its page if it has one. */ internal val sign: String = "", internal val signFace: Typeface? = null,
) {
    /** The letters of the word heard, from the timings' position in the ayah. null: none yet. */
    fun heard(position: Int, quran: QuranText, /** With the words after it. */ words: Int = 1): IntRange? {
        val first = if (position < 1) return null else quran.wordAt(verse, position, script) - 1
        return places.getOrNull(first)?.let { it.first..places[(first + words - 1).coerceAtMost(places.lastIndex)].last }
    }
}

/** What the Madinah lettering needs, loaded only for that font. */
class MadinahSet(val words: MadinahWords, val layout: MushafLayout, val fonts: MadinahFonts)

/**
 * Sets an ayah in the chosen font: the Indo-Pak mushaf's own words, the Madinah mushaf's page lettering once its fonts
 * are there and until then the same words in the bundled font, or the plain Uthmani text.
 */
internal fun setAyah(verse: Int, quran: QuranText, font: ArabicFont, size: TextUnit, bundled: FontFamily, madinah: MadinahSet?, faces: Map<Int, FontFamily>?, /** Of [FlowingLook]. */ factor: Float = 1f, /** Of the end sign for the text that has none. */ sign: Color = Color.Unspecified): SetAyah {
    val places = mutableListOf<IntRange>()
    val ruku = quran.rukuEndingAt(verse)
    fun AnnotatedString.Builder.word(word: String) { places += length until length + word.length; append(word) }
    if (font == ArabicFont.Madinah && madinah != null) {
        val ids = quran.firstWord(verse)..quran.lastWord(verse)
        val own = faces != null && ids.all { madinah.layout.pageOfWord(it) in faces }
        val text = buildAnnotatedString {
            for (id in ids) {
                val word = if (own) madinah.words.glyph(id) else madinah.words.hafs(id)
                if (id > ids.first && word.isNotEmpty()) withStyle(SpanStyle(fontFamily = bundled, fontSize = if (own) size * 0.6f else size)) { append(' ') }
                withStyle(if (own) SpanStyle(fontFamily = faces!!.getValue(madinah.layout.pageOfWord(id)), fontSize = size * 1.1f) else SpanStyle(fontFamily = bundled, fontSize = size)) { word(word) }
            }
        }
        return SetAyah(verse, Script.Madinah, text, places, ((if (own) 2.2f else font.lineHeight()) * factor).em,
            ruku, ids.last.let { if (own) madinah.words.glyph(it) else madinah.words.hafs(it) }, if (own) madinah.fonts.now(madinah.layout.pageOfWord(ids.last)) else null)
    }
    val indoPak = font == ArabicFont.IndoPak
    val text = buildAnnotatedString {
        withStyle(SpanStyle(fontFamily = bundled, fontSize = size)) {
            (if (indoPak) quran.words(verse).map { if (ruku == null) it else Ruku.withoutLetter(it) } else quran.uthmani(verse)).forEachIndexed { index, word -> if (index > 0) append(' '); word(word) }
        }
        if (!indoPak) withStyle(SpanStyle(color = sign, fontSize = size * 0.8f)) { append(" " + FlowingLook.endSign(quran.ayahOf(verse))) }
    }
    return SetAyah(verse, if (indoPak) Script.IndoPak else Script.Uthmani, text, places, (font.lineHeight() * factor).em,
        ruku, if (indoPak) Ruku.withoutLetter(quran.word(quran.lastWord(verse))) else FlowingLook.endSign(quran.ayahOf(verse)))
}

/** The page fonts of an ayah, or null until all of them are there. */
@Composable
internal fun rememberFaces(verse: Int, quran: QuranText, madinah: MadinahSet?): Map<Int, FontFamily>? {
    if (madinah == null) return null
    val pages = remember(verse) { madinah.layout.pageOfWord(quran.firstWord(verse))..madinah.layout.pageOfWord(quran.lastWord(verse)) }
    fun ready(): Map<Int, FontFamily>? = pages.mapNotNull { page -> madinah.fonts.now(page)?.let { page to FontFamily(androidx.compose.ui.text.font.Typeface(it)) } }.toMap().takeIf { it.size == pages.count() }
    val faces by produceState(ready(), verse) {
        if (value == null) {
            for (page in pages) madinah.fonts.load(page) ?: return@produceState
            value = ready()
        }
    }
    return faces
}

/**
 * An ayah that reads from the right. The word heard has the gloss of Reading Mode behind it: it is only drawn again, not
 * measured, so the list never moves.
 */
@Composable
fun AyahText(ayah: SetAyah, size: TextUnit, quran: QuranText, /** The word's position in the ayah, or 0. */ position: State<Int>, modifier: Modifier = Modifier, read: ReadText? = null) {
    val ink = Daura.colors.ink
    val mark = LocalReadingMark.current
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val gloss = rememberReadGloss { ayah.heard(position.value, quran, mark?.words ?: 1)?.let { layout?.wordAt(it) } }
    val isDark = Daura.colors.isDark
    val gold = Daura.colors.goldDeep
    val assets = LocalContext.current.assets
    val density = LocalDensity.current
    val above = remember(ayah, size, density) {
        if (ayah.ruku == null) return@remember null
        val pixels = with(density) { size.toPx() }
        RukuSign.above(ayah.sign, when (ayah.script) {
            Script.IndoPak -> paint(ArabicFont.IndoPak.typeface(assets), pixels)
            Script.Madinah -> if (ayah.signFace != null) paint(ayah.signFace, pixels * 1.1f) else paint(ArabicFont.Madinah.typeface(assets), pixels)
            Script.Uthmani -> paint(Typeface.DEFAULT, pixels * 0.8f)
        }, ayah.script == Script.IndoPak)
    }
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
        BasicText(
            ayah.text,
            modifier.fillMaxWidth().drawWithContent {
                with(gloss) { draw(isDark, mark?.glow ?: 1f, mark?.depth ?: 0f) }
                drawContent()
                val set = layout
                if (ayah.ruku != null && above != null && set != null) with(RukuSign) { drawAbove(ayah.ruku, above, set, size, ArabicFont.IndoPak.typeface(assets), gold) }
            },
            style = TextStyle(
                color = ink, fontSize = size, lineHeight = ayah.lineHeight, lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
                platformStyle = PlatformTextStyle(includeFontPadding = true), textDirection = TextDirection.Rtl, localeList = LocaleList("ar"),
            ),
            onTextLayout = { layout = it; read?.layout = it; read?.words = ayah.places },
        )
    }
}

/** Where the letters are, as far as they are in one line. */
internal fun TextLayoutResult.wordAt(all: IntRange): ReadPlace? {
    if (all.isEmpty() || all.last >= layoutInput.text.length) return null
    val letters = all.first..minOf(all.last, getLineEnd(getLineForOffset(all.first), visibleEnd = true) - 1)
    val wider = 4 * layoutInput.density.density
    return ReadPlace(getPathForRange(letters.first, letters.last + 1).getBounds().let { Rect(it.left - wider, it.top, it.right + wider, it.bottom) }, getLineForOffset(letters.first))
}

@Composable
internal fun bundledFamily(font: ArabicFont): FontFamily = LocalContext.current.assets.let { remember(font) { font.family(it) } }
