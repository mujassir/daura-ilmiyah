package com.mujassir.daura.core.share

import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mujassir.daura.core.content.ContentFiles
import com.mujassir.daura.core.content.hadith.FullHadith
import com.mujassir.daura.core.design.ArabicFont
import java.io.File
import kotlin.math.max
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Draws the cards as a phone does. They are left in the app's cache, in `cards`, to be looked at. */
@RunWith(AndroidJUnit4::class)
class ShareCardsTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val photos = SharePhotos(context, ContentFiles(context))
    private val cards = ShareCards(context, photos)
    private val folder = File(context.cacheDir, "cards").apply { mkdirs() }

    private val short = ShareContent(
        null, listOf(ShareContent.Part(null, "أَلَا بِذِكْرِ ٱللَّهِ تَطْمَئِنُّ ٱلْقُلُوبُ", null, null, "Truly, in the remembrance of Allah hearts find rest.")), "Ar-Ra'd 13:28", null, null, listOf("Translation: Saheeh International"), "en", false,
    )
    private val hadith = ShareContent(
        null, listOf(ShareContent.Part(null, "إِنَّمَا الأَعْمَالُ بِالنِّيَّاتِ، وَإِنَّمَا لِكُلِّ امْرِئٍ مَا نَوَى", null, null, "The Messenger of Allah ﷺ said: The reward of deeds depends upon the intentions, and every person will get the reward according to what he has intended.")),
        "Tirmidhi 1647", "Sahih", FullHadith.Strength.Sahih, listOf("Sahih, by Darussalam"), "en", false,
    )
    private val urdu = ShareContent(
        "صبح کے وقت", listOf(ShareContent.Part(null, "اللَّهُمَّ بِكَ أَصْبَحْنَا وَبِكَ أَمْسَيْنَا", null, null, "اے اللہ! تیری ہی توفیق سے ہم نے صبح کی اور تیری ہی توفیق سے شام کی")), "ترمذی \u20683391\u2069", null, null, emptyList(), "ur", true,
    )

    private val dim = mutableListOf<String>()

    private fun save(name: String, bitmap: Bitmap) = File(folder, "$name.jpg").outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 80, it) }

    @Test fun everyPhotoInEveryStyleAndShape() = runBlocking {
        for (photo in photos.library()) for (style in listOf(ShareStyle.Photo, ShareStyle.Panel, ShareStyle.Page)) for (shape in ShareShape.entries) for ((name, content) in listOf("short" to short, "hadith" to hadith)) {
            val design = ShareDesign(ShareLook(shape = shape).with(SharePiece.Kind.Ayah, style), SharePiece.Kind.Ayah, ArabicFont.IndoPak)
            val card = cards.draw(content, design, photo)
            assertTrue("$photo $style $shape $name", card.fits)
            assertEquals(shape.width * 3 to shape.height * 3, card.bitmap.width to card.bitmap.height)
            if (style == ShareStyle.Photo) readable(content, design, photo)
            save("${photo.id}-$style-$shape-$name", card.bitmap)
        }
        assertEquals("Too bright behind the text", emptyList<String>(), dim)
    }

    /** The photo and its shade alone, without the words, behind where they are: gold must have a contrast of 4.5 to 1 on all of it. */
    private fun readable(content: ShareContent, design: ShareDesign, photo: SharePhoto) {
        val words = cards.fit(content, design)!!
        val bare = cards.draw(content.copy(parts = emptyList(), source = "", credits = emptyList(), grade = null), design, photo, words.height).bitmap
        val from = design.photoTop * 3
        val to = (from + words.height).toInt().coerceAtMost(bare.height)
        val pixels = IntArray(bare.width * (to - from))
        bare.getPixels(pixels, 0, bare.width, 0, from, bare.width, to - from)
        // One bright pixel does not hide a letter: the mean of each square of six.
        var brightest = 0f
        for (y in 0 until (to - from) / 6) for (x in 0 until bare.width / 6) {
            var sum = 0f
            for (dy in 0 until 6) for (dx in 0 until 6) sum += ShareLight.luminance(pixels[(y * 6 + dy) * bare.width + x * 6 + dx])
            brightest = max(brightest, sum / 36)
        }
        val contrast = (ShareLight.luminance(0xE4BF71) + 0.05f) / (brightest + 0.05f)
        if (contrast < 4.5f) dim += "${photo.id} ${design.shape}: $contrast"
    }

    @Test fun everyFontGroundAndLanguage() = runBlocking {
        val sea = photos.find("sea")
        for (font in ArabicFont.entries) for (style in ShareStyle.entries) for ((name, content) in listOf("short" to short, "hadith" to hadith, "urdu" to urdu)) for (centred in listOf(true, false)) {
            val look = ShareLook(ground = ShareGround.entries[font.ordinal], pattern = true, centred = centred, lettering = ShareLettering.entries[font.ordinal], blur = if (centred) 6f else 0f).with(SharePiece.Kind.Ayah, style)
            val card = cards.draw(content, ShareDesign(look, SharePiece.Kind.Ayah, font), sea)
            assertTrue("$font $style $name", card.fits)
            save("font-$font-$style-$name-$centred", card.bitmap)
        }
    }

    @Test fun aTextTooLongIsSaid() = runBlocking {
        val long = short.copy(parts = List(8) { short.parts[0] })
        val design = ShareDesign(ShareLook(shape = ShareShape.Square), SharePiece.Kind.Ayah, ArabicFont.IndoPak)
        assertEquals(false, cards.draw(long, design, photos.find("sea")).fits)
    }
}
