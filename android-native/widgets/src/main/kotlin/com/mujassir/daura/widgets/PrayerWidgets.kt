package com.mujassir.daura.widgets

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.DpSize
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
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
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
import com.mujassir.daura.core.data.prayer.PrayerKind
import com.mujassir.daura.core.design.DauraSchemes
import java.time.LocalDate

/** Tells the sync when a widget is added or removed. */
abstract class DauraReceiver(override val glanceAppWidget: DauraWidget<*>) : GlanceAppWidgetReceiver() {
    override fun onUpdate(context: android.content.Context, appWidgetManager: android.appwidget.AppWidgetManager, appWidgetIds: IntArray) {
        super.onUpdate(context, appWidgetManager, appWidgetIds)
        WidgetAccess.of(context).sync().placesChanged()
    }

    override fun onDisabled(context: android.content.Context) {
        super.onDisabled(context)
        WidgetAccess.of(context).sync().placesChanged()
    }
}

class PrayerTimesReceiver : DauraReceiver(PrayerTimesWidget)
class SalahTrackerReceiver : DauraReceiver(SalahTrackerWidget)

// Prayer times

internal enum class PrayerForm {
    Line, /** Without the dates. */ Low, Small, /** Small with the three others. */ Tall, /** Without the dates. */ Strip, Wide, Large;

    companion object {
        fun of(room: DpSize) = when {
            room.width >= 250.dp -> if (room.height >= 300.dp) Large else if (room.height >= 150.dp) Wide else if (room.height >= 104.dp) Strip else Line
            room.height >= 280.dp && room.width >= 130.dp -> Tall
            room.height >= 138.dp -> Small
            room.height >= 96.dp -> Low
            else -> Line
        }
    }
}

/** The prayer now and the next with the time left, and the three others. */
object PrayerTimesWidget : DauraWidget<PrayerView>("prayer", R.drawable.widget_moon, Samples.prayer, DpSize(320.dp, 180.dp)) {
    override val isGreen = true
    override fun shown(data: WidgetData) = data.prayer
    internal override fun spoken(content: PrayerView) = content.spoken

    @Composable
    override fun Content(content: PrayerView, room: DpSize) {
        val width = LocalSize.current.width - (if (room.width < 140.dp) 10.dp else PADDING) * 2
        when (PrayerForm.of(room)) {
            PrayerForm.Line -> Line(content, room, width)
            PrayerForm.Low -> Column(GlanceModifier.fillMaxSize(), Alignment.Vertical.CenterVertically, Alignment.CenterHorizontally) {
                Names(content, width, urdu = false)
                Narrow(content, width, left = 18)
            }
            PrayerForm.Small -> Column(GlanceModifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                val low = room.height < 154.dp
                // With the names in two languages there is no room for a second line of dates.
                Dates(content, width, 12, mayStack = !(low && content.isUrdu))
                Spacer(GlanceModifier.defaultWeight())
                Names(content, width, urdu = true)
                Spacer(GlanceModifier.defaultWeight())
                Narrow(content, width, left = if (low) 20 else if (room.height < 176.dp) 22 else 26)
            }
            PrayerForm.Tall -> Column(GlanceModifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                Dates(content, width, 12)
                Spacer(GlanceModifier.defaultWeight())
                Column(GlanceModifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Names(content, width, urdu = true)
                    Spacer(GlanceModifier.height(4.dp))
                    Narrow(content, width, left = 24)
                }
                Spacer(GlanceModifier.defaultWeight())
                Rows(content, 13, 6.dp, icons = false, urdu = false, short = room.width < 160.dp)
            }
            PrayerForm.Strip -> Column(GlanceModifier.fillMaxSize(), Alignment.Vertical.CenterVertically) {
                Ends(content, width, 16, 18, urdu = false)
                Spacer(GlanceModifier.height(2.dp))
                Bar(content, width)
                Times(content, width, 11)
                Spacer(GlanceModifier.height(3.dp))
                Boxes(content, width, 2.dp)
            }
            PrayerForm.Wide -> Column(GlanceModifier.fillMaxSize()) {
                val low = room.height < 168.dp
                Dates(content, width, 12)
                Spacer(GlanceModifier.defaultWeight())
                Ends(content, width, if (low) 18 else 20, if (low) 20 else 22, urdu = true)
                Spacer(GlanceModifier.defaultWeight())
                Bar(content, width)
                Times(content, width, if (low) 11 else 12)
                Spacer(GlanceModifier.defaultWeight())
                Boxes(content, width, if (low) 2.dp else 4.dp)
            }
            PrayerForm.Large -> Column(GlanceModifier.fillMaxSize()) {
                Dates(content, width, 15)
                Spacer(GlanceModifier.defaultWeight())
                Ends(content, width, 24, if (room.width < 300.dp) 22 else 28, urdu = true)
                Spacer(GlanceModifier.height(8.dp))
                Bar(content, width)
                Times(content, width, 14)
                Spacer(GlanceModifier.defaultWeight())
                Rows(content, 16, if (room.height >= 350.dp) 9.dp else 6.dp, icons = true, urdu = true)
            }
        }
    }

    private val gold = Color(0xFFE4BF71)

    /** "Mon, 28 Dec (19 Rajab)" in the middle, below each other where they would be too small beside each other. */
    @Composable
    private fun Dates(view: PrayerView, width: Dp, size: Int, mayStack: Boolean = true) {
        val hijri = "(${view.hijri})"
        val beside = fittingLine("${view.day}  $hijri", size, width - 6.dp, least = 6)
        val stacked = mayStack && beside.value * LocalContext.current.resources.configuration.fontScale.coerceAtLeast(1f) < 9.5f
        val own = if (stacked) fittingLine(hijri, size, width, least = 7) else beside
        val day = @Composable { Label(view.day, if (stacked) fittingLine(view.day, size, width, least = 7) else own, weight = FontWeight.Medium) }
        val other = @Composable {
            // The marks keep the brackets and the number in the order of Urdu.
            if (view.isUrdu) UrduLine("\u2067$hijri\u2069", own.value, plain(gold), width) else Label(hijri, own, color = plain(gold), weight = FontWeight.Medium)
        }
        if (stacked) Column(GlanceModifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) { day(); other() }
        else Row(GlanceModifier.fillMaxWidth(), Alignment.Horizontal.CenterHorizontally, Alignment.CenterVertically) {
            day()
            Spacer(GlanceModifier.width(6.dp))
            other()
        }
    }

    /** A line in the app's Nastaliq, which a widget's own text cannot have. [size] in sp. */
    @Composable
    private fun UrduLine(text: String, size: Float, color: ColorProvider, width: Dp) {
        val context = LocalContext.current
        val picture = remember(text, size) { Drawings.urduLine(context, text, size) }
        val density = context.resources.displayMetrics.density
        val wide = min((picture.width / density).dp, width)
        Image(ImageProvider(picture), text, GlanceModifier.width(wide).height(wide * (picture.height.toFloat() / picture.width)), ContentScale.Fit, ColorFilter.tint(color))
    }

    /** A prayer's name, and centred under it the one in the supporting language. */
    @Composable
    private fun Name(view: PrayerView, kind: PrayerKind, size: TextUnit, urdu: Boolean, width: Dp) = Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Label(kind.title, size, weight = FontWeight.Medium)
        if (urdu && view.isUrdu) UrduLine(kind.urdu, size.value * 0.66f, GlanceTheme.colors.onSurfaceVariant, width)
    }

    /** The two names at the sides and the time left between them. */
    @Composable
    private fun Ends(view: PrayerView, width: Dp, size: Int, left: Int, urdu: Boolean) {
        val side = (width - countdownWidth(left)) / 2
        val fit = listOf(view.from, view.kind).map { fittingLine(it.title, size, side, least = 8) }.minBy { it.value }
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(GlanceModifier.defaultWeight(), Alignment.CenterStart) { Name(view, view.from, fit, urdu, side) }
            Countdown(view.at, color = gold, size = left)
            Box(GlanceModifier.defaultWeight(), Alignment.CenterEnd) { Name(view, view.kind, fit, urdu, side) }
        }
    }

    /** The two names in a narrow widget. */
    @Composable
    private fun Names(view: PrayerView, width: Dp, urdu: Boolean) {
        val fit = fittingLine("${view.from.title}  ${view.kind.title}", 15, width, least = 8)
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Name(view, view.from, fit, urdu, width / 2)
            Spacer(GlanceModifier.defaultWeight())
            Name(view, view.kind, fit, urdu, width / 2)
        }
    }

    /** What is below them: the time left has a line of its own. */
    @Composable
    private fun Narrow(view: PrayerView, width: Dp, left: Int) {
        Countdown(view.at, color = gold, size = left)
        Spacer(GlanceModifier.height(2.dp))
        Bar(view, width)
        Times(view, width, 11)
    }

    /** When the two come in, below the ends of the bar. */
    @Composable
    private fun Times(view: PrayerView, width: Dp, size: Int) = Row(GlanceModifier.fillMaxWidth()) {
        val fit = fittingLine("${view.since}  ${view.time}", size, width, least = 7)
        Label(view.since, fit, color = GlanceTheme.colors.onSurfaceVariant)
        Spacer(GlanceModifier.defaultWeight())
        Label(view.time, fit, color = GlanceTheme.colors.onSurfaceVariant)
    }

    @Composable
    private fun Bar(view: PrayerView, width: Dp) {
        val configuration = LocalContext.current.resources
        val density = configuration.displayMetrics.density
        val fromRight = configuration.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
        val height = 12.dp
        val picture = remember(view.progress, width, fromRight) { Drawings.bar((width.value * density).toInt(), (height.value * density).toInt(), view.progress, fromRight) }
        Image(ImageProvider(picture), null, GlanceModifier.fillMaxWidth().height(height), ContentScale.FillBounds)
    }

    @Composable
    private fun Line(view: PrayerView, room: DpSize, width: Dp) = Column(GlanceModifier.fillMaxSize(), Alignment.Vertical.CenterVertically) {
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (room.width >= 130.dp) {
                Icon(view.kind.symbol, 26.dp, GlanceTheme.colors.tertiary)
                Spacer(GlanceModifier.width(10.dp))
            }
            val short = "${view.kind.title} ${view.time}"
            if (room.height < TINY) Label(short, fittingLine(short, 13, LocalSize.current.width - if (room.width >= 130.dp) 64.dp else 22.dp), GlanceModifier.defaultWeight(), weight = FontWeight.Bold)
            else Column(GlanceModifier.defaultWeight()) {
                Label(view.kind.title, 16.sp, weight = FontWeight.Bold)
                Label(view.time, 13.sp, weight = FontWeight.Medium)
            }
            if (room.width >= 190.dp) Countdown(view.at, atEnd = true, color = gold)
        }
        if (room.height >= 76.dp && room.width >= 190.dp) {
            Spacer(GlanceModifier.height(3.dp))
            Bar(view, width)
        }
    }

    /** The three others side by side. */
    @Composable
    private fun Boxes(view: PrayerView, width: Dp, padding: Dp) = Row(GlanceModifier.fillMaxWidth()) {
        // Without AM and PM, which there is no room for and which these prayers do not need.
        val times = view.others.map { it.time.substringBefore(' ') }
        val each = (width - 14.dp) / 3 - 12.dp
        val fit = view.others.mapIndexed { i, line -> fittingLine("${line.kind.title} ${times[i]}", 12, each, least = 7) }.minByOrNull { it.value } ?: 12.sp
        view.others.forEachIndexed { i, line ->
            if (i > 0) Spacer(GlanceModifier.width(7.dp))
            Row(GlanceModifier.defaultWeight().background(ImageProvider(R.drawable.widget_box)).padding(vertical = padding), Alignment.Horizontal.CenterHorizontally, Alignment.CenterVertically) {
                Label(line.kind.title, fit, color = GlanceTheme.colors.onSurfaceVariant)
                Spacer(GlanceModifier.width(4.dp))
                Label(times[i], fit, weight = FontWeight.Medium)
            }
        }
    }

    /** The three others below each other. */
    @Composable
    private fun Rows(view: PrayerView, size: Int, padding: Dp, icons: Boolean, urdu: Boolean, short: Boolean = false) = Column(GlanceModifier.fillMaxWidth()) {
        view.others.forEachIndexed { i, line ->
            if (i > 0) Spacer(GlanceModifier.height(6.dp))
            Row(GlanceModifier.fillMaxWidth().background(ImageProvider(R.drawable.widget_box)).padding(horizontal = 10.dp, vertical = padding), verticalAlignment = Alignment.CenterVertically) {
                if (icons) {
                    Icon(line.kind.symbol, (size + 3).dp, GlanceTheme.colors.tertiary)
                    Spacer(GlanceModifier.width(9.dp))
                }
                Label(line.kind.title, size.sp, weight = FontWeight.Medium)
                if (urdu && view.isUrdu) {
                    Spacer(GlanceModifier.width(9.dp))
                    UrduLine(line.kind.urdu, size * 0.8f, GlanceTheme.colors.onSurfaceVariant, 80.dp)
                }
                Spacer(GlanceModifier.defaultWeight())
                Label(if (short) line.time.substringBefore(' ') else line.time, size.sp, weight = FontWeight.Medium)
            }
        }
    }
}

// Salah tracker

internal enum class TrackerForm {
    Line, Small, /** Only the five ticks. */ Ticks, /** Without names, which very large text has no room for: the ticks must still be there to tap. */ Marks, Row, Large;

    companion object {
        /** [size]: the widget's own, whatever the size of the text. */
        fun of(room: DpSize, size: DpSize = room) = when {
            room.height >= (if (room.width >= 250.dp) 312.dp else 340.dp) && room.width >= 150.dp -> Large
            room.width >= 250.dp -> if (room.height >= 134.dp) Row else if (room.height >= 88.dp) Ticks else Line
            size.width >= 250.dp && size.height >= 76.dp -> Marks
            room.height >= 96.dp -> Small
            else -> Line
        }
    }
}

object SalahTrackerWidget : DauraWidget<TrackerView>("tracker", R.drawable.widget_check, Samples.tracker, DpSize(320.dp, 170.dp)) {
    override fun shown(data: WidgetData) = data.tracker
    internal override fun spoken(content: TrackerView) = buildString {
        append("Prayer tracker: ${content.status}")
        if (content.isLastNight) append(", yesterday's prayers, until Fajr")
        if (content.streak > 0) append(", ${content.streakText}")
    }

    @Composable
    override fun Content(content: TrackerView, room: DpSize) = when (TrackerForm.of(room, LocalSize.current)) {
        TrackerForm.Line -> Row(
            GlanceModifier.fillMaxSize(), if (room.width >= 150.dp) Alignment.Horizontal.Start else Alignment.Horizontal.CenterHorizontally, Alignment.CenterVertically,
        ) {
            Ring(content, min(40.dp, LocalSize.current.height - 10.dp), words = false)
            if (room.width >= 150.dp) Spacer(GlanceModifier.width(10.dp))
            if (room.width >= 150.dp) Column {
                Label(content.status, 14.sp, weight = FontWeight.Medium)
                if (room.height >= TINY) Streak(content, room)
            }
        }
        TrackerForm.Small -> Column(GlanceModifier.fillMaxSize(), Alignment.Vertical.CenterVertically, Alignment.CenterHorizontally) {
            val roomy = room.height >= 156.dp
            if (roomy) {
                Label("Prayer tracker", 12.sp, GlanceModifier.fillMaxWidth(), GlanceTheme.colors.onSurfaceVariant, FontWeight.Medium)
                Spacer(GlanceModifier.height(6.dp))
            }
            Ring(content, if (roomy) 78.dp else 50.dp, words = roomy)
            Spacer(GlanceModifier.height(4.dp))
            if (content.isExcused) Label(content.status, 12.sp, color = GlanceTheme.colors.onSurfaceVariant) else Streak(content, room)
        }
        TrackerForm.Ticks -> Ticks(content)
        TrackerForm.Marks -> Column(GlanceModifier.fillMaxSize(), Alignment.Vertical.CenterVertically) {
            if (LocalSize.current.height >= 150.dp) {
                Label(content.status, fittingLine(content.status, 16, LocalSize.current.width - PADDING * 2), weight = FontWeight.Medium)
                Spacer(GlanceModifier.height(8.dp))
            }
            Ticks(content, named = false)
        }
        TrackerForm.Row -> Column(GlanceModifier.fillMaxSize(), Alignment.Vertical.CenterVertically) {
            Header(content, room)
            Spacer(GlanceModifier.height(10.dp))
            Ticks(content)
        }
        TrackerForm.Large -> Column(GlanceModifier.fillMaxSize()) {
            Header(content, room)
            Spacer(GlanceModifier.height(4.dp))
            for (tick in content.ticks) Row(tappable(content, tick, GlanceModifier.fillMaxWidth().defaultWeight()), verticalAlignment = Alignment.CenterVertically) {
                Mark(tick, 38.dp)
                Spacer(GlanceModifier.width(12.dp))
                Column(GlanceModifier.defaultWeight()) {
                    Label(tick.kind.title, 15.sp, weight = FontWeight.Medium)
                    Label(tick.kind.arabic, 12.sp, color = GlanceTheme.colors.onSurfaceVariant)
                }
                if (room.width >= 190.dp) Label(tick.time, 14.sp, color = if (tick.isOpen) GlanceTheme.colors.onSurface else GlanceTheme.colors.onSurfaceVariant)
            }
        }
    }

    @Composable
    private fun Header(view: TrackerView, room: DpSize) = Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(GlanceModifier.defaultWeight()) {
            Label(view.status, 16.sp, weight = FontWeight.Medium)
            if (view.isLastNight) Label("Yesterday's prayers, until Fajr", 12.sp, color = GlanceTheme.colors.onSurfaceVariant, lines = if (room.width < 250.dp) 2 else 1)
            if (room.width < 250.dp) Streak(view, room)
        }
        if (room.width >= 250.dp) Streak(view, room)
    }

    @Composable
    private fun Streak(view: TrackerView, room: DpSize) {
        if (view.streak > 0) Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(R.drawable.widget_streak, 15.dp, GlanceTheme.colors.secondary)
            Spacer(GlanceModifier.width(3.dp))
            // Beside a flame the days are enough where there is no room for more.
            Label(if (room.width >= 190.dp) view.streakText else view.streakText.removeSuffix(" streak"), 12.sp, color = GlanceTheme.colors.secondary, weight = FontWeight.Medium)
        }
    }

    @Composable
    private fun Ticks(view: TrackerView, named: Boolean = true) = Row(GlanceModifier.fillMaxWidth()) {
        for (tick in view.ticks) Column(tappable(view, tick, GlanceModifier.defaultWeight().padding(vertical = if (named) 2.dp else 4.dp)), horizontalAlignment = Alignment.CenterHorizontally) {
            Mark(tick, 40.dp)
            if (named) Spacer(GlanceModifier.height(3.dp))
            if (named) Label(tick.kind.title, 11.sp, color = if (tick.isOpen) GlanceTheme.colors.onSurface else GlanceTheme.colors.onSurfaceVariant, align = TextAlign.Center)
        }
    }

    /** One that cannot be ticked passes the tap on to the widget, which opens the tracker. */
    private fun tappable(view: TrackerView, tick: TrackerView.Tick, modifier: GlanceModifier): GlanceModifier =
        modifier.semantics { contentDescription = "${tick.kind.title}, ${tick.state}" }.let {
            if (view.canTap(tick)) it.clickable(actionRunCallback<TickPrayer>(actionParametersOf(
                TickPrayer.PERSON to view.person, TickPrayer.KIND to tick.kind.key, TickPrayer.DAY to view.day.toString(),
            ))) else it
        }

    /** A check when prayed; the prayer's symbol on a ground when it can be ticked, and pale without one before its time. */
    @Composable
    private fun Mark(tick: TrackerView.Tick, size: Dp) = when {
        tick.isPrayed -> IconTile(R.drawable.widget_check, size, GlanceTheme.colors.onPrimary, GlanceTheme.colors.primary)
        tick.isOpen -> IconTile(tick.kind.symbol, size, GlanceTheme.colors.primary, softGreen)
        else -> IconTile(tick.kind.symbol, size, faded(DauraSchemes.light.primary, DauraSchemes.dark.primary), null)
    }

    @Composable
    private fun Ring(view: TrackerView, size: Dp, words: Boolean) = Box(GlanceModifier.size(size), Alignment.Center) {
        val density = LocalContext.current.resources.displayMetrics.density
        val pixels = (size.value * density).toInt()
        Image(ImageProvider(Drawings.ring(pixels, 1f)), null, GlanceModifier.fillMaxSize(), colorFilter = ColorFilter.tint(softGreen))
        if (view.count > 0) Image(ImageProvider(Drawings.ring(pixels, view.count / 5f)), null, GlanceModifier.fillMaxSize(), colorFilter = ColorFilter.tint(GlanceTheme.colors.primary))
        // As large as the ring allows, and no larger with larger text.
        val scale = LocalContext.current.resources.configuration.fontScale
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Label(if (words) "${view.count}" else "${view.count}/5", (if (words) 26.sp else 13.sp) / scale, color = GlanceTheme.colors.primary, weight = FontWeight.Bold)
            if (words) Label("of 5", 11.sp / scale, color = GlanceTheme.colors.onSurfaceVariant)
        }
    }
}

/** A tap on a prayer in the tracker. */
class TickPrayer : ActionCallback {
    override suspend fun onAction(context: android.content.Context, glanceId: GlanceId, parameters: ActionParameters) {
        val kind = PrayerKind.of(parameters[KIND]) ?: return
        val day = parameters[DAY]?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return
        val access = WidgetAccess.of(context)
        // Refused: what the widget shows is out of date.
        if (!access.data().tick(parameters[PERSON] ?: return, kind, day)) access.data().turn()
        SalahTrackerWidget.updateAll(context)
    }

    internal companion object {
        val PERSON = ActionParameters.Key<String>("person")
        val KIND = ActionParameters.Key<String>("prayer")
        val DAY = ActionParameters.Key<String>("day")
    }
}
