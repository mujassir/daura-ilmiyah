package com.mujassir.daura.widgets

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.ViewGroup
import android.widget.Chronometer
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.glance.GlanceId
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.compose
import androidx.glance.appwidget.provideContent
import androidx.test.core.app.ApplicationProvider
import com.mujassir.daura.core.data.prayer.PrayerKind
import com.mujassir.daura.core.data.reading.DailyVerse
import com.mujassir.daura.core.data.settings.SupportLanguage
import com.mujassir.daura.core.content.prayer.LearnDua
import com.mujassir.daura.core.content.prayer.LearnDuas
import java.io.File
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Draws every layout as a home screen would, and checks that nothing is cut. With `DAURA_PICTURES` set to a folder it also
 * writes them there, which is how `widget_preview_*.png` are made.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = android.app.Application::class, qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class WidgetPictures {
    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private val folder = System.getenv("DAURA_PICTURES")?.let(::File)

    private class Frame<T : Any>(val widget: DauraWidget<T>, val shown: Shown<T>) : GlanceAppWidget() {
        override val sizeMode = SizeMode.Exact
        override suspend fun provideGlance(context: Context, id: GlanceId) = provideContent { widget.Paper(shown, 0) }
    }

    private fun <T : Any> draw(name: String, widget: DauraWidget<T>, shown: Shown<T>, size: DpSize): View {
        val views = runBlocking { Frame(widget, shown).compose(context, size = size) }
        val density = context.resources.displayMetrics.density
        val width = (size.width.value * density).toInt()
        val height = (size.height.value * density).toInt()
        val view = views.apply(context, FrameLayout(context))
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY))
        view.layout(0, 0, width, height)
        val picture = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(picture))
        folder?.run { mkdirs(); File(this, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) } }
        return view
    }

    private fun views(view: View): List<View> = if (view is ViewGroup) listOf(view) + (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else listOf(view)

    private val cut = mutableListOf<String>()

    /** Every text is as tall as it wants to be, and inside its widget. */
    private fun check(name: String, root: View, /** At the bottom, where nothing is drawn. */ edge: Int = 0) {
        for (text in views(root).filterIsInstance<TextView>().filter { it.visibility == View.VISIBLE && it.text.isNotEmpty() }) {
            var top = 0
            var at: View = text
            while (at !== root) { top += at.top; at = at.parent as View }
            val wanted = text.layout?.height ?: 0
            if (!(top >= 0 && text.height > 0 && wanted <= text.height + 1 && top + text.height <= root.height - edge)) cut += "$name: “${text.text}” is cut: $top + ${text.height} in ${root.height}, wants $wanted"
        }
    }

    private val sizes = listOf(
        DpSize(110.dp, 60.dp), DpSize(160.dp, 80.dp), DpSize(110.dp, 110.dp), DpSize(165.dp, 185.dp), DpSize(165.dp, 380.dp),
        DpSize(250.dp, 110.dp), DpSize(340.dp, 84.dp), DpSize(340.dp, 185.dp), DpSize(340.dp, 380.dp),
    )

    private fun all(suffix: String) {
        for (size in sizes) {
            val at = "${size.width.value.toInt()}x${size.height.value.toInt()}$suffix"
            fun <T : Any> one(name: String, widget: DauraWidget<T>, content: T) = "$name-$at".let { check(it, draw(it, widget, Shown.Of(content), size)) }
            one("prayer", PrayerTimesWidget, Samples.prayer.copy(at = Instant.now().plusSeconds(5_900)))
            one("tracker", SalahTrackerWidget, Samples.tracker.copy(isLastNight = true))
            one("quran", QuranWidget, Samples.quran)
            one("verse", VerseWidget, Samples.verse)
            if (size.height >= 100.dp) one("hadith", HadithWidget, Samples.hadith)
            one("qibla", QiblaWidget, Samples.qibla)
            "choose-$at".let { check(it, draw(it, SalahTrackerWidget, Shown.Choose, size)) }
        }
        assertEquals("", cut.joinToString("\n"))
    }

    @Test fun light() = all("")
    @Test @Config(qualifiers = "+night") fun dark() = all("-dark")
    @Test fun largeText() { RuntimeEnvironment.setFontScale(2f); all("-large") }

    /** At the edges of each layout, with the longest names, and at times of the day that look different. */
    private fun prayers(suffix: String, language: SupportLanguage = SupportLanguage.English) {
        val zone = java.time.ZoneId.of("Asia/Riyadh")
        val place = com.mujassir.daura.core.data.place.Place(24.71, 46.68, "Riyadh")
        val format = java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.US)
        fun at(hour: Int) = PrayerView.of(
            LocalDate.of(2026, 12, 27).atTime(hour, 40).atZone(zone).toInstant(), place, zone, { format.format(it.atZone(zone)) }, { "Sun, 27 Dec" }, language,
        ).copy(at = Instant.now().plusSeconds(5_900))
        val urdu = language == SupportLanguage.Urdu
        val long = at(17).copy(day = "Wed, 27 Sept", hijri = if (urdu) "۲۹ جمادی الثانیہ" else "29 Jumada al-Akhirah", at = Instant.now().plusSeconds(43_100))
        val edges = listOf(DpSize(130.dp, 138.dp), DpSize(165.dp, 153.dp), DpSize(130.dp, 280.dp), DpSize(250.dp, 104.dp), DpSize(250.dp, 150.dp), DpSize(340.dp, 150.dp), DpSize(250.dp, 300.dp), DpSize(340.dp, 300.dp))
        for (size in sizes + edges) for ((name, view) in listOf("night" to at(22), "asr" to at(15), "fajr" to at(5), "sunrise" to at(8), "long" to long)) {
            val at = "prayer-$name-${size.width.value.toInt()}x${size.height.value.toInt()}$suffix"
            val root = draw(at, PrayerTimesWidget, Shown.Of(view), size)
            val room = roomOf(size, context.resources.configuration.fontScale)
            check(at, root, ((if (room.height < 96.dp) 5 else 13) * context.resources.displayMetrics.density).toInt())
            val shown = views(root).filterIsInstance<TextView>()
            for (text in shown) if (text !is Chronometer) assertEquals("$at: ${text.text}", 0, text.layout.getEllipsisCount(0))
            val texts = shown.map { it.text.toString() }
            val pictures = views(root).filterIsInstance<ImageView>().filter { it.contentDescription != null }
            for (picture in pictures) {
                var top = 0
                var parent: View = picture
                while (parent !== root) { top += parent.top; parent = parent.parent as View }
                if (!(picture.height > 0 && picture.width > 0 && top >= 0 && top + picture.height <= root.height)) cut += "$at: “${picture.contentDescription}” is cut: $top + ${picture.height} in ${root.height}"
            }
            val form = PrayerForm.of(room)
            if (form in listOf(PrayerForm.Tall, PrayerForm.Strip, PrayerForm.Wide, PrayerForm.Large)) assertTrue("$at: $texts", view.others.size == 3 && view.others.all { it.kind.title in texts })
            if (form in listOf(PrayerForm.Small, PrayerForm.Tall, PrayerForm.Wide, PrayerForm.Large)) {
                assertTrue("$at: $texts", view.day in texts && (urdu || "(${view.hijri})" in texts))
                val names = pictures.map { it.contentDescription.toString() }
                if (urdu) assertTrue("$at: $names", names.any { view.hijri in it } && view.from.urdu in names && view.kind.urdu in names) else assertEquals(at, emptyList<String>(), names)
            }
            if (form != PrayerForm.Line) assertTrue("$at: $texts", view.from.title in texts && view.since in texts)
            assertTrue("$at: $texts", texts.any { view.kind.title in it } && texts.any { view.time in it })
        }
        "prayer-setup$suffix".let { check(it, draw(it, PrayerTimesWidget, Shown.SetUp, DpSize(340.dp, 185.dp))) }
        assertEquals("", cut.joinToString("\n"))
    }

    @Test fun prayer() = prayers("")
    @Test fun prayerLargeText() { RuntimeEnvironment.setFontScale(1.3f); prayers("-large") }
    @Test fun prayerInUrdu() = prayers("-urdu", SupportLanguage.Urdu)
    @Test fun prayerInUrduLargeText() { RuntimeEnvironment.setFontScale(1.3f); prayers("-urdu-large", SupportLanguage.Urdu) }

    private val day = LocalDate.ofEpochDay(20_000)
    private val hadith = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "ios/Daura/Resources/learn-hadith.json") }.first { it.exists() }
        .let { Json { ignoreUnknownKeys = true }.decodeFromString(LearnDuas.serializer(), it.readText()) }
    /** The longest in each language, or with `DAURA_PICTURES` all of them. */
    private val shown = if (folder != null) hadith.daily else listOf<(LearnDua.Line) -> String>({ it.en }, { it.ur }, { it.ar })
        .flatMap { text -> hadith.daily.sortedByDescending { text(hadith.dua(it)!!.lines.first()).length }.take(2) }.distinct()
    private fun daily(language: SupportLanguage) = DailyVerse.all.mapIndexed { index, verse -> "verse-$index" to DailyView.of(verse, day, "indopak", language) } +
        shown.map { "hadith-$it" to DailyView.of(hadith.dua(it)!!, day, "indopak", language) }

    /** Every verse and hadith at every size: one translation, in the supporting language, each text and picture whole and inside the widget, and the share icon. */
    private fun daily(suffix: String, language: SupportLanguage) {
        // The hadith cannot be made lower than this: see widget_hadith.xml.
        for (size in sizes) for ((id, view) in daily(language)) if (view.kind == DailyView.Kind.Verse || size.height >= 100.dp) {
            val name = "$id-${language.name.lowercase()}-${size.width.value.toInt()}x${size.height.value.toInt()}$suffix"
            val root = draw(name, if (view.kind == DailyView.Kind.Verse) VerseWidget else HadithWidget, Shown.Of(view), size)
            check(name, root)
            val scale = context.resources.configuration.fontScale
            val share = views(root).filter { it.contentDescription == view.kind.share }
            assertEquals(name, if (DailyWidget.Share.of(roomOf(size, scale)) == DailyWidget.Share.None) 0 else 1, share.size)
            assertTrue(name, share.all { it.hasOnClickListeners() || (it.parent as View).hasOnClickListeners() })
            val texts = views(root).filterIsInstance<TextView>().map { it.text.toString() }
            val pictures = views(root).filterIsInstance<ImageView>().filter { it.contentDescription != null }
            if (view.isUrdu) {
                assertEquals(name, 1, pictures.count { it.contentDescription == view.urdu })
                assertTrue(name, pictures.all { it.contentDescription in listOf(view.arabic, view.urdu, view.urduReference) })
                assertTrue(name, texts.all { it == view.kind.title })
            } else {
                assertEquals(name, 1, texts.count { it == view.english })
                assertTrue(name, pictures.all { it.contentDescription == view.arabic })
            }
            for (picture in pictures) {
                var top = 0
                var at: View = picture
                while (at !== root) { top += at.top; at = at.parent as View }
                if (!(picture.height > 0 && picture.width > 0 && top >= 0 && top + picture.height <= root.height)) cut += "$name: “${picture.contentDescription}” is cut: $top + ${picture.height} in ${root.height}"
            }
        }
        assertEquals("", cut.joinToString("\n"))
    }

    @Test fun english() = daily("", SupportLanguage.English)
    @Test fun englishLargeText() { RuntimeEnvironment.setFontScale(2f); daily("-large", SupportLanguage.English) }
    @Test fun urdu() = daily("", SupportLanguage.Urdu)
    @Test fun urduLargeText() { RuntimeEnvironment.setFontScale(2f); daily("-large", SupportLanguage.Urdu) }

    @Test fun previews() {
        for (kind in WidgetKind.entries) {
            val name = kind.name.lowercase()
            fun <T : Any> one(widget: DauraWidget<T>, content: T, size: DpSize) = draw("widget_preview_$name", widget, Shown.Of(content), size)
            when (kind) {
                WidgetKind.Prayer -> one(PrayerTimesWidget, Samples.prayer, DpSize(320.dp, 180.dp))
                WidgetKind.Tracker -> one(SalahTrackerWidget, Samples.tracker, DpSize(320.dp, 170.dp))
                WidgetKind.Quran -> one(QuranWidget, Samples.quran, DpSize(320.dp, 110.dp))
                WidgetKind.Verse -> one(VerseWidget, Samples.verse, DpSize(320.dp, 180.dp))
                WidgetKind.Hadith -> one(HadithWidget, Samples.hadith, DpSize(320.dp, 180.dp))
                WidgetKind.Qibla -> one(QiblaWidget, Samples.qibla, DpSize(160.dp, 160.dp))
            }
        }
    }

    /** Glance puts the tap on a view around the one that speaks. */
    @Test fun `ticks speak, and only those that can be ticked are buttons of their own`() {
        val root = draw("spoken", SalahTrackerWidget, Shown.Of(Samples.tracker), DpSize(340.dp, 185.dp))
        assertEquals("Prayer tracker: 2 of 5 prayed, 6 days streak", views(root).firstNotNullOf { it.contentDescription })
        val ticks = views(root).filter { it.contentDescription?.contains(", ") == true }.drop(1)
        assertEquals(listOf("Fajr, Prayed", "Dhuhr, Prayed", "Asr, Not time yet", "Maghrib, Not time yet", "Isha, Not time yet"), ticks.map { it.contentDescription.toString() })
        assertEquals(listOf(true, true, false, false, false), ticks.map { it.hasOnClickListeners() || (it.parent as View).hasOnClickListeners() })
    }

    @Test fun `the countdown runs down to the prayer`() {
        val root = draw("countdown", PrayerTimesWidget, Shown.Of(Samples.prayer.copy(at = Instant.now().plusSeconds(5_900))), DpSize(165.dp, 185.dp))
        val clock = views(root).filterIsInstance<Chronometer>().single()
        assertTrue(clock.isCountDown)
        assertEquals(5_900.0, (clock.base - android.os.SystemClock.elapsedRealtime()) / 1000.0, 30.0)
    }
}
