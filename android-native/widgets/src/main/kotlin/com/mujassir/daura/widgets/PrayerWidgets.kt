package com.mujassir.daura.widgets

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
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
    Line, /** The next prayer, the bar and the time left. */ Low, /** With the dates. */ Small, /** Small with the five times. */ Tall, /** Without the dates. */ Strip, Wide, Large;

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

/** The prayer card of the Today tab. */
object PrayerTimesWidget : DauraWidget<PrayerView>("prayer", R.drawable.widget_moon, Samples.prayer, DpSize(320.dp, 180.dp)) {
    override val isGreen = true
    override fun shown(data: WidgetData) = data.prayer
    internal override fun spoken(content: PrayerView) = content.spoken

    @Composable
    override fun Content(content: PrayerView, room: DpSize) {
        val width = LocalSize.current.width - (if (room.width < 140.dp) 10.dp else PADDING) * 2
        when (PrayerForm.of(room)) {
            PrayerForm.Line -> Line(content, room, width)
            PrayerForm.Low -> Column(GlanceModifier.fillMaxSize(), Alignment.Vertical.CenterVertically) { Next(content, room, width, heading = false) }
            PrayerForm.Small -> Column(GlanceModifier.fillMaxSize()) {
                Dates(content, width)
                Spacer(GlanceModifier.defaultWeight())
                Next(content, room, width, heading = room.height >= 154.dp)
            }
            PrayerForm.Tall -> Column(GlanceModifier.fillMaxSize()) {
                Dates(content, width)
                Spacer(GlanceModifier.defaultWeight())
                // Together: Glance leaves out what comes after the tenth child.
                Column(GlanceModifier.fillMaxWidth()) { Next(content, room, width, heading = true) }
                Spacer(GlanceModifier.defaultWeight())
                Rows(content, 13, 3.dp, icons = room.width >= 180.dp, short = room.width < 160.dp)
            }
            PrayerForm.Strip -> Column(GlanceModifier.fillMaxSize(), Alignment.Vertical.CenterVertically) {
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Icon(content.kind.symbol, 20.dp, GlanceTheme.colors.tertiary)
                    Spacer(GlanceModifier.width(8.dp))
                    val next = "${content.kind.title} · ${content.time}"
                    Label(next, fittingLine(next, 16, width - 32.dp - 68.dp * LocalContext.current.resources.configuration.fontScale), GlanceModifier.defaultWeight(), weight = FontWeight.Bold)
                    Countdown(content.at, atEnd = true)
                }
                Spacer(GlanceModifier.height(4.dp))
                Bar(content, width, 6.dp)
                Spacer(GlanceModifier.height(4.dp))
                Five(content, 2.dp)
            }
            PrayerForm.Wide -> Column(GlanceModifier.fillMaxSize()) {
                val low = room.height < 180.dp
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Label(content.hijri, fittingLine(content.hijri, 13, width * 0.5f, least = 8), weight = FontWeight.Bold)
                    Spacer(GlanceModifier.width(6.dp))
                    Label(content.day, 12.sp, color = GlanceTheme.colors.onSurfaceVariant)
                    if (room.width >= 300.dp) Where(content, 11, GlanceModifier.defaultWeight())
                }
                Spacer(GlanceModifier.defaultWeight())
                Ends(content, if (room.width < 300.dp) 16 else if (low) 18 else 20)
                Spacer(GlanceModifier.height(if (low) 3.dp else 5.dp))
                Bar(content, width, 7.dp)
                Left(content)
                Spacer(GlanceModifier.defaultWeight())
                Five(content, if (low) 2.dp else 4.dp)
            }
            PrayerForm.Large -> Column(GlanceModifier.fillMaxSize()) {
                Row(GlanceModifier.fillMaxWidth()) {
                    Column {
                        Label(content.hijri, fittingLine(content.hijri, 17, width * 0.7f, least = 8), weight = FontWeight.Bold)
                        Label(content.fullDay, fittingLine(content.fullDay, 13, width * 0.7f, least = 8), color = GlanceTheme.colors.onSurfaceVariant)
                    }
                    Where(content, 12, GlanceModifier.defaultWeight().padding(top = 3.dp))
                }
                Spacer(GlanceModifier.defaultWeight())
                Ends(content, if (room.width < 300.dp) 16 else 22)
                Spacer(GlanceModifier.height(6.dp))
                Bar(content, width, 8.dp)
                Spacer(GlanceModifier.height(2.dp))
                Left(content)
                Spacer(GlanceModifier.defaultWeight())
                Rows(content, 15, if (room.height >= 350.dp) 6.dp else 3.dp, icons = true)
            }
        }
    }

    @Composable
    private fun Dates(view: PrayerView, width: Dp) {
        Label(view.hijri, fittingLine(view.hijri, 13, width, least = 7), weight = FontWeight.Bold)
        Label(view.day, 11.sp, color = GlanceTheme.colors.onSurfaceVariant)
    }

    @Composable
    private fun Where(view: PrayerView, size: Int, modifier: GlanceModifier) = Row(modifier.padding(start = 8.dp), Alignment.Horizontal.End, Alignment.CenterVertically) {
        Icon(R.drawable.widget_place, 12.dp, GlanceTheme.colors.onSurfaceVariant)
        Spacer(GlanceModifier.width(3.dp))
        Label(view.place, size.sp, color = GlanceTheme.colors.onSurfaceVariant)
    }

    @Composable
    private fun Heading(text: String) = Label(text, 10.sp, color = GlanceTheme.colors.primary, weight = FontWeight.Bold)

    @Composable
    private fun Next(view: PrayerView, room: DpSize, width: Dp, heading: Boolean) {
        if (heading) Heading("NEXT")
        Label(view.kind.title, 21.sp, weight = FontWeight.Bold)
        Label(view.time, 14.sp, weight = FontWeight.Medium)
        Spacer(GlanceModifier.height(4.dp))
        Bar(view, width, 6.dp)
        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (room.width >= 136.dp) Label(view.from.title, 11.sp, GlanceModifier.defaultWeight(), weight = FontWeight.Medium)
            Countdown(view.at, atEnd = room.width >= 136.dp)
        }
    }

    @Composable
    private fun Ends(view: PrayerView, size: Int) = Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
        Column(GlanceModifier.defaultWeight()) {
            Heading("NOW")
            Row(verticalAlignment = Alignment.Bottom) {
                Label(view.from.title, size.sp, weight = FontWeight.Bold)
                Label(view.since, (size * 0.6f).sp, GlanceModifier.padding(start = 5.dp, bottom = 2.dp))
            }
        }
        Column(horizontalAlignment = Alignment.End) {
            Heading("NEXT")
            Row(verticalAlignment = Alignment.Bottom) {
                Label(view.time, (size * 0.6f).sp, GlanceModifier.padding(end = 5.dp, bottom = 2.dp))
                Label(view.kind.title, size.sp, weight = FontWeight.Bold)
            }
        }
    }

    @Composable
    private fun Left(view: PrayerView) = Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Label("Time left", 12.sp, GlanceModifier.defaultWeight())
        Countdown(view.at, atEnd = true)
    }

    @Composable
    private fun Bar(view: PrayerView, width: Dp, height: Dp) {
        val configuration = LocalContext.current.resources
        val density = configuration.displayMetrics.density
        val fromRight = configuration.configuration.layoutDirection == android.view.View.LAYOUT_DIRECTION_RTL
        val picture = remember(view.progress, width, height, fromRight) { Drawings.bar((width.value * density).toInt(), (height.value * density).toInt(), view.progress, fromRight) }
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
            if (room.width >= 190.dp) Countdown(view.at, atEnd = true)
        }
        if (room.height >= 70.dp && room.width >= 190.dp) {
            Spacer(GlanceModifier.height(5.dp))
            Bar(view, width, 6.dp)
        }
    }

    /** The five times side by side. */
    @Composable
    private fun Five(view: PrayerView, padding: Dp) = Row(GlanceModifier.fillMaxWidth()) {
        for (line in view.list) Column(ground(line).defaultWeight().padding(vertical = padding), horizontalAlignment = Alignment.CenterHorizontally) {
            Label(line.kind.title, 11.sp, color = color(line), weight = FontWeight.Medium)
            // Without AM and PM, which there is no room for and which these five do not need.
            Label(line.time.substringBefore(' '), 12.sp, color = color(line))
        }
    }

    /** The five times below each other. */
    @Composable
    private fun Rows(view: PrayerView, size: Int, padding: Dp, icons: Boolean, short: Boolean = false) = Column(GlanceModifier.fillMaxWidth()) {
        for (line in view.list) Row(ground(line).fillMaxWidth().padding(horizontal = 8.dp, vertical = padding), verticalAlignment = Alignment.CenterVertically) {
            if (icons) {
                Icon(line.kind.symbol, (size + 3).dp, if (line.on == PrayerView.When.Past) plain(Color(0xFF949059)) else GlanceTheme.colors.tertiary)
                Spacer(GlanceModifier.width(9.dp))
            }
            Label(line.kind.title, size.sp, GlanceModifier.defaultWeight(), color(line), FontWeight.Medium)
            Label(if (short) line.time.substringBefore(' ') else line.time, size.sp, color = color(line))
        }
    }

    private fun ground(line: PrayerView.Line) = if (line.on == PrayerView.When.Next) GlanceModifier.background(ImageProvider(R.drawable.widget_next)) else GlanceModifier
    private fun color(line: PrayerView.Line) = plain(if (line.on == PrayerView.When.Past) Color(0xA6FFFFFF) else Color.White)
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
