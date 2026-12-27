package com.mujassir.daura.widgets

import android.content.Context
import android.graphics.Bitmap
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.text.font.FontWeight.Companion.Medium
import androidx.compose.ui.text.font.FontWeight.Companion.Normal
import androidx.compose.ui.text.style.TextAlign as LetterAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.coerceAtMost
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.TextAlign
import androidx.glance.unit.ColorProvider
import com.mujassir.daura.core.data.settings.SupportLanguage
import com.mujassir.daura.core.design.ArabicFont
import com.mujassir.daura.core.design.DauraSchemes

class QuranReceiver : DauraReceiver(QuranWidget)
class VerseReceiver : DauraReceiver(VerseWidget)
class HadithReceiver : DauraReceiver(HadithWidget)
class QiblaReceiver : DauraReceiver(QiblaWidget)

// Qur'an

object QuranWidget : DauraWidget<QuranView>("quran", R.drawable.widget_book, Samples.quran, DpSize(320.dp, 110.dp)) {
    override fun shown(data: WidgetData) = data.quran

    @Composable
    override fun Content(content: QuranView, room: DpSize) {
        val size = LocalSize.current
        // Next to the button there is no room for words.
        if (room.height < 104.dp && size.width < 150.dp) PlayButton(content)
        else if (room.width >= 200.dp || room.height < 104.dp) Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            if (room.width >= 250.dp && room.height >= 84.dp) {
                IconTile(icon(content), 56.dp, GlanceTheme.colors.primary, softGreen, radius = 16.dp)
                Spacer(GlanceModifier.width(14.dp))
            }
            Column(GlanceModifier.defaultWeight()) {
                // Where it is narrow, the place matters more than the name of the mushaf.
                val narrow = room.width < 200.dp
                if (narrow) Title(content, size.width - 84.dp, size.height - 12.dp)
                else Words(content, if (room.height >= 104.dp) 2 else 1, withLabel = room.height >= TINY, withReciter = room.height >= 84.dp)
            }
            Spacer(GlanceModifier.width(8.dp))
            PlayButton(content)
        } else Column(GlanceModifier.fillMaxSize()) {
            Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Icon(icon(content), 26.dp, GlanceTheme.colors.primary)
                Spacer(GlanceModifier.defaultWeight())
                PlayButton(content)
            }
            Spacer(GlanceModifier.defaultWeight())
            if (room.height >= 148.dp) Words(content, 3, withLabel = true, withReciter = true) else Title(content, size.width - 28.dp, size.height - 82.dp)
        }
    }

    /** Only the place, as large as it fits. */
    @Composable
    private fun Title(view: QuranView, width: Dp, height: Dp) = Label(view.title, fitting(view.title, 15, width, height), weight = FontWeight.Medium, lines = 4)

    private fun icon(view: QuranView) = if (view.isOn) R.drawable.widget_playing else R.drawable.widget_book

    @Composable
    private fun Words(view: QuranView, lines: Int, withLabel: Boolean, withReciter: Boolean) {
        if (withLabel) Label(view.label, 12.sp, color = GlanceTheme.colors.primary, weight = FontWeight.Medium)
        Label(view.title, 15.sp, weight = FontWeight.Medium, lines = lines)
        if (withReciter) Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(R.drawable.widget_reciter, 13.dp, GlanceTheme.colors.onSurfaceVariant)
            Spacer(GlanceModifier.width(4.dp))
            Label(view.reciter, 12.sp, color = GlanceTheme.colors.onSurfaceVariant)
        }
    }

    @Composable
    private fun PlayButton(view: QuranView) = Box(
        GlanceModifier.size(48.dp).background(GlanceTheme.colors.primary).cornerRadius(24.dp).clickable(actionRunCallback<PlayQuran>())
            .semantics { contentDescription = if (view.canPause) "Pause" else if (view.isOn) "Play" else "Listen from here" },
        Alignment.Center,
    ) { Icon(if (view.canPause) R.drawable.widget_pause else R.drawable.widget_play, 26.dp, GlanceTheme.colors.onPrimary) }
}

/** The play button. The recitation runs in the app, which need not be open. */
class PlayQuran : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) = WidgetAccess.of(context).data().play()
}

// Verse and hadith of the day

object VerseWidget : DailyWidget(Samples.verse) { override fun shown(data: WidgetData) = data.verse }
object HadithWidget : DailyWidget(Samples.hadith) { override fun shown(data: WidgetData) = data.hadith }

abstract class DailyWidget(sample: DailyView) : DauraWidget<DailyView>("today", R.drawable.widget_quote, sample, DpSize(320.dp, 180.dp)) {

    /** Where the share icon goes. It lies over the content, so that a finger has more room than the icon takes. */
    internal enum class Share {
        /** In the corner across from the title or the quotation mark, where nothing else is. */
        Corner,
        /** Beside the words, which leave [SIDE] free. */
        Beside,
        /** In the corner beside the reference, which leaves [FOOT] free. */
        Foot,
        /** No room: a tap opens the app. */
        None;

        companion object {
            fun of(room: DpSize) = if (hasArabic(room) || room.height >= 120.dp) Corner else if (room.width >= 150.dp) Beside else if (room.height >= 96.dp) Foot else None
        }
    }

    @Composable
    override fun Content(content: DailyView, room: DpSize) {
        val share = Share.of(room)
        val isBeside = share == Share.Beside
        // Urdu's quotation mark is on the right, also on a phone that is itself in a language written from there.
        val isRtl = LocalContext.current.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL
        val atStart = content.isUrdu && !hasArabic(room) && !isRtl
        Box(GlanceModifier.fillMaxSize()) {
            Box(GlanceModifier.fillMaxSize().let { if (!isBeside) it else if (atStart) it.padding(start = SIDE) else it.padding(end = SIDE) }) {
                val width = LocalSize.current.width - PADDING * 2 - if (isBeside) SIDE else 0.dp
                val foot = width - if (share == Share.Foot) FOOT else 0.dp
                if (content.isUrdu) InUrdu(content, room, width, foot) else InEnglish(content, room, width, foot)
            }
            if (share != Share.None) {
                val corner = Alignment(
                    if (atStart) Alignment.Horizontal.Start else Alignment.Horizontal.End,
                    when (share) { Share.Beside -> Alignment.Vertical.CenterVertically; Share.Foot -> Alignment.Vertical.Bottom; else -> Alignment.Vertical.Top },
                )
                Box(GlanceModifier.fillMaxSize(), corner) {
                    Box(GlanceModifier.size(if (share == Share.Corner) 40.dp else SIDE).clickable(open(content.link)).semantics { contentDescription = content.kind.share }, corner) {
                        Icon(R.drawable.widget_share, if (share == Share.Foot) 16.dp else 20.dp, GlanceTheme.colors.primary)
                    }
                }
            }
        }
    }

    @Composable
    private fun InEnglish(content: DailyView, room: DpSize, width: Dp, foot: Dp) {
        val size = LocalSize.current
        val scale = LocalContext.current.resources.configuration.fontScale
        if (!hasArabic(room)) return Column(GlanceModifier.fillMaxSize(), Alignment.Vertical.CenterVertically) {
            val quote = room.height >= 120.dp
            val reference = room.height >= 74.dp
            if (quote) Icon(R.drawable.widget_quote, 22.dp, GlanceTheme.colors.tertiary)
            val taken = (if (quote) 52.dp else 14.dp) + (if (reference) 19.dp else 0.dp) * scale + if (!quote && room.height >= 96.dp) 18.dp else 0.dp
            Label(content.english, fitting(content.english, if (quote) 16 else 14, width, size.height - taken, least = 8), weight = FontWeight.Medium, lines = 9)
            // Where it is narrow, without the grade.
            val source = if (room.width < 140.dp) content.reference.substringBefore(" · ") else content.reference
            if (reference) Label(source, fittingLine(source, 11, foot), GlanceModifier.padding(top = 3.dp), GlanceTheme.colors.primary, FontWeight.Medium)
        }
        val large = room.height >= 260.dp
        val largest = if (large) 17 else 14
        // On two lines, or in smaller letters on three; the Arabic takes what the other lines leave.
        val line = (if (large) 23.dp else 19.dp) * scale
        val two = fitting(content.english, largest, width, line * 2)
        val lines = if (two.value >= largest) 2 else 3
        val meaning = if (lines == 2) two else fitting(content.english, largest, width, line * 3)
        Column(GlanceModifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Title(content)
            Arabic(content, GlanceModifier.fillMaxWidth().defaultWeight(), large, size.height - PADDING * 2 - (if (large) 100.dp else 74.dp) * scale - if (lines == 2) 0.dp else line)
            Label(content.english, meaning, align = TextAlign.Center, lines = 4)
            Spacer(GlanceModifier.height(if (large) 8.dp else 3.dp))
            Label(content.reference, 12.sp, color = GlanceTheme.colors.secondary, weight = FontWeight.Medium)
        }
    }

    @Composable
    private fun Title(content: DailyView) = Label(content.kind.title, 12.sp, GlanceModifier.fillMaxWidth(), GlanceTheme.colors.onSurfaceVariant, FontWeight.Medium)

    /** The same with the meaning and the reference in Urdu. */
    @Composable
    private fun InUrdu(content: DailyView, room: DpSize, width: Dp, foot: Dp) {
        val context = LocalContext.current
        val size = LocalSize.current
        val scale = context.resources.configuration.fontScale
        val arabic = hasArabic(room)
        val large = arabic && room.height >= 260.dp
        val quote = !arabic && room.height >= 120.dp
        val space = size.height - when {
            arabic -> PADDING * 2 + 18.dp * scale + if (large) 8.dp else 0.dp
            quote -> 52.dp
            else -> if (room.height >= 96.dp) 32.dp else 14.dp
        }
        val align = if (arabic) LetterAlign.Center else LetterAlign.Right
        val reference = if (room.height < 74.dp) null else remember(content, size) {
            Drawings.urdu(context, content.urduReference, foot, space * 0.36f, if (arabic) 12 else 11, Medium, align, lines = 1)
        }
        val left = space - (reference?.let { heightOf(it, context) } ?: 0.dp)
        val meaning = remember(content, size) {
            Drawings.urdu(context, content.urdu, width, if (arabic) left * 0.5f else left, if (large) 21 else if (arabic || !quote) 17 else 19, if (arabic) Normal else Medium, align)
        }
        if (!arabic) return Column(
            GlanceModifier.fillMaxSize(), Alignment.Vertical.CenterVertically,
            // On the right, also on a phone that is itself in a language written from there.
            if (context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_RTL) Alignment.Horizontal.Start else Alignment.Horizontal.End,
        ) {
            if (quote) Icon(R.drawable.widget_quote, 22.dp, GlanceTheme.colors.tertiary)
            Urdu(content.urdu, meaning, left, GlanceTheme.colors.onSurface)
            reference?.let { Urdu(content.urduReference, it, space, GlanceTheme.colors.primary) }
        }
        Column(GlanceModifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Title(content)
            Arabic(content, GlanceModifier.fillMaxWidth().defaultWeight(), large, left - heightOf(meaning, context))
            Urdu(content.urdu, meaning, left, GlanceTheme.colors.onSurface)
            if (large) Spacer(GlanceModifier.height(8.dp))
            reference?.let { Urdu(content.urduReference, it, space, GlanceTheme.colors.secondary) }
        }
    }

    private fun heightOf(picture: Bitmap, context: Context) = (picture.height / context.resources.displayMetrics.density).dp

    /** A [picture] of [text] in its own size. One that is still too tall in the smallest letters shrinks to [height]. */
    @Composable
    private fun Urdu(text: String, picture: Bitmap, height: Dp, color: ColorProvider) {
        val context = LocalContext.current
        val tall = min(heightOf(picture, context), height)
        Image(ImageProvider(picture), text, GlanceModifier.width(tall * (picture.width.toFloat() / picture.height)).height(tall), ContentScale.Fit, ColorFilter.tint(color))
    }

    /**
     * Drawn as a picture: a widget cannot use the app's Arabic fonts, and a phone's own may lack the marks of the Qur'an. It
     * takes the largest size that fits, so nothing is ever cut.
     */
    @Composable
    private fun Arabic(view: DailyView, modifier: GlanceModifier, large: Boolean, room: Dp) {
        val context = LocalContext.current
        val size = LocalSize.current
        val width = size.width - PADDING * 2
        val height = room.coerceAtLeast(40.dp)
        val picture = remember(view, size) { Drawings.arabic(context, view.arabic, ArabicFont.of(view.font), width, height, if (large) 40 else 30) }
        Image(ImageProvider(picture), view.arabic, modifier, ContentScale.Fit, ColorFilter.tint(GlanceTheme.colors.primary))
    }
    internal companion object {
        /** The Arabic needs room: below this only the meaning shows, as on iOS. */
        fun hasArabic(room: DpSize) = room.width >= 200.dp && room.height >= 140.dp
        private val SIDE = 36.dp
        private val FOOT = 20.dp
    }
}

// Qibla

object QiblaWidget : DauraWidget<QiblaView>("qibla", R.drawable.widget_qibla, Samples.qibla, DpSize(160.dp, 160.dp)) {
    override fun shown(data: WidgetData) = data.qibla
    internal override fun spoken(content: QiblaView) = content.spoken

    /** Not a compass: it cannot know how the phone lies. So it is drawn as a map, with north at the top. */
    @Composable
    override fun Content(content: QiblaView, room: DpSize) {
        if (room.height < 96.dp) return Row(
            GlanceModifier.fillMaxSize(), if (room.width >= 120.dp) Alignment.Horizontal.Start else Alignment.Horizontal.CenterHorizontally, Alignment.CenterVertically,
        ) {
            Dial(content, min(60.dp, LocalSize.current.height - 10.dp))
            if (room.width >= 120.dp) {
                Spacer(GlanceModifier.width(10.dp))
                Column {
                    Label("Qibla", 12.sp, color = GlanceTheme.colors.onSurfaceVariant, weight = FontWeight.Medium)
                    Label(content.text, 16.sp, weight = FontWeight.Bold)
                }
            }
        }
        Column(GlanceModifier.fillMaxSize(), Alignment.Vertical.CenterVertically, Alignment.CenterHorizontally) {
            val words = room.height >= 150.dp
            val scale = LocalContext.current.resources.configuration.fontScale
            Dial(content, min(LocalSize.current.width - PADDING * 2, LocalSize.current.height - PADDING * 2 - (if (words) 44.dp else 26.dp) * scale).coerceAtMost(150.dp))
            Spacer(GlanceModifier.height(4.dp))
            Label(content.text, 16.sp, weight = FontWeight.Bold)
            if (words) Label("Qibla, from true north", fittingLine("Qibla, from true north", 11, LocalSize.current.width - PADDING * 2), color = GlanceTheme.colors.onSurfaceVariant, align = TextAlign.Center)
        }
    }

    @Composable
    private fun Dial(view: QiblaView, size: Dp) = Box(GlanceModifier.size(size), Alignment.Center) {
        val pixels = (size.value * LocalContext.current.resources.displayMetrics.density).toInt()
        Image(ImageProvider(Drawings.dial(pixels)), null, GlanceModifier.fillMaxSize(), colorFilter = ColorFilter.tint(GlanceTheme.colors.outline))
        Image(ImageProvider(Drawings.arrow(pixels, view.degrees.toFloat())), null, GlanceModifier.fillMaxSize(), colorFilter = ColorFilter.tint(plain(DauraSchemes.light.primary, DauraSchemes.dark.primary)))
    }
}
