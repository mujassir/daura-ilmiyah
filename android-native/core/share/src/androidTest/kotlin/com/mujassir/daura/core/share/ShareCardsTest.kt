package com.mujassir.daura.core.share

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.media.MediaMetadataRetriever
import androidx.compose.ui.graphics.toAndroidRectF
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.mujassir.daura.core.content.ContentFiles
import com.mujassir.daura.core.content.hadith.FullHadith
import com.mujassir.daura.core.data.net.Downloader
import com.mujassir.daura.core.design.ArabicFont
import com.mujassir.daura.core.media.Slide
import com.mujassir.daura.core.media.VideoMaker
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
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
        null, listOf(ShareContent.Part(null, "أَلَا بِذِكْرِ ٱللَّهِ تَطْمَئِنُّ ٱلْقُلُوبُ", null, null, "Truly, in the remembrance of Allah hearts find rest.")), "Ar-Ra'd 13:28", null, null, emptyList(), "en", false,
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
        for (photo in photos.library()) for (style in listOf(ShareStyle.Photo, ShareStyle.Panel, ShareStyle.Page)) for (shape in ShareShape.entries) for (place in SharePlace.entries) for ((name, content) in listOf("short" to short, "hadith" to hadith)) {
            val design = ShareDesign(ShareLook(shape = shape, style = style, place = place), ArabicFont.IndoPak)
            if (design.place != place) continue
            val card = cards.draw(content, design, photo)
            assertTrue("$photo $style $shape $place $name", card.fits)
            assertEquals(shape.width * 3 to shape.height * 3, card.bitmap.width to card.bitmap.height)
            if (style == ShareStyle.Photo) readable(content, design, photo)
            save("${photo.id}-$style-$shape-$place-$name", card.bitmap)
        }
        assertEquals("Too bright behind the text", emptyList<String>(), dim)
    }

    /** A video that is longer than its clip: behind the card it moves, and goes on when the clip begins again. It is left in `cards` too. */
    @Test fun aClipGoesRoundBehindTheCard() = runBlocking {
        val loop = photos.loops().first { it.id == "over-the-sea" }
        val design = ShareDesign(ShareLook(), ArabicFont.IndoPak)
        val words = cards.fit(short, design)!!
        val space = cards.space(design, words, loop)!!
        // Fetched, as when it is chosen: this test needs the internet.
        val clip = ShareClips(context, Downloader(OkHttpClient())).get(loop.fetched(space.width, space.height)!!)
        val card = cards.draw(short, design, loop, scale = words.scale, clear = true).bitmap
        val whole = RectF(0f, 0f, space.width, space.height)
        val slide = Slide(17.0, ground = Slide.Ground(clip, whole, space.place(720, 1280).toAndroidRectF())) { it.drawBitmap(card, null, whole, Paint(Paint.FILTER_BITMAP_FLAG)) }
        val made = VideoMaker.make(listOf(slide), File(folder, "moving.mp4"), form = VideoMaker.Form(360, 640, 3_000_000, fps = 24))
        val source = MediaMetadataRetriever().apply { setDataSource(made.path) }
        val first = photos.still(space)
        // In the sea, below the words and their shade.
        fun differs(seconds: Double): Double {
            val picture = source.getFrameAtTime((seconds * 1e6).toLong(), MediaMetadataRetriever.OPTION_CLOSEST)!!
            val spots = (900 until 1270 step 10).flatMap { y -> (10 until 710 step 10).map { x -> picture.getPixel(x, y) to first.getPixel(x, y) } }
            return spots.sumOf { (a, b) -> listOf(16, 8, 0).sumOf { abs((a shr it and 255) - (b shr it and 255)) } } / 3.0 / spots.size
        }
        val (start, middle, again) = listOf(0.0, 8.0, 16.0).map(::differs)
        source.release()
        assertTrue("$start $middle $again", middle > start * 1.5 && abs(again - start) < (middle - start) / 2)
    }

    /** The photo and its shade alone, without the words, behind where they are: gold must have a contrast of 4.5 to 1 on all of it. */
    private fun readable(content: ShareContent, design: ShareDesign, photo: SharePhoto) {
        val words = cards.fit(content, design)!!
        val bare = cards.draw(content.copy(parts = emptyList(), source = "", credits = emptyList(), grade = null), design, photo, words.height).bitmap
        val from = (design.wordsTop(words.height / 3) * 3).toInt()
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
        if (contrast < 4.5f) dim += "${photo.id} ${design.shape} ${design.place}: $contrast"
    }

    @Test fun everyFontGroundAndLanguage() = runBlocking {
        val sea = photos.find("sea")
        for (font in ArabicFont.entries) for (style in ShareStyle.entries) for ((name, content) in listOf("short" to short, "hadith" to hadith, "urdu" to urdu)) for (centred in listOf(true, false)) {
            val look = ShareLook(ground = ShareGround.entries[font.ordinal], pattern = true, centred = centred, blur = if (centred) 6f else 0f, style = style)
            val card = cards.draw(content, ShareDesign(look, font), sea)
            assertTrue("$font $style $name", card.fits)
            save("font-$font-$style-$name-$centred", card.bitmap)
        }
    }

    @Test fun aTextTooLongIsSaid() = runBlocking {
        val long = short.copy(parts = List(8) { short.parts[0] })
        val design = ShareDesign(ShareLook(shape = ShareShape.Square), ArabicFont.IndoPak)
        assertEquals(false, cards.draw(long, design, photos.find("sea")).fits)
    }
}
