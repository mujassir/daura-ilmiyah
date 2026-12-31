package com.mujassir.daura.feature.prayer

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import android.view.View
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LocationOff
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.mujassir.daura.core.content.ContentFiles
import com.mujassir.daura.core.data.place.Place
import com.mujassir.daura.core.data.prayer.Qibla
import com.mujassir.daura.core.data.prayer.QiblaMap
import com.mujassir.daura.core.data.prayer.SunPlace
import com.mujassir.daura.core.data.prayer.UmmAlQura
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.DauraScreen
import com.mujassir.daura.core.design.DauraTheme
import com.mujassir.daura.core.design.LoadingState
import com.mujassir.daura.core.design.rememberHaptics
import dagger.hilt.android.lifecycle.HiltViewModel
import java.text.NumberFormat
import java.time.Instant
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.IntArraySerializer
import kotlinx.serialization.builtins.ListSerializer

/** The outlines of the land, for the dial. */
@HiltViewModel
class QiblaLand @Inject constructor(files: ContentFiles) : ViewModel() {
    private val _outlines = MutableStateFlow<List<IntArray>?>(null)
    internal val outlines: StateFlow<List<IntArray>?> = _outlines

    init { viewModelScope.launch { _outlines.value = files.json("qibla-land.json", ListSerializer(IntArraySerializer())) } }
}

@Composable
fun QiblaScreen(onBack: () -> Unit, model: PrayerControls = hiltViewModel(), land: QiblaLand = hiltViewModel()) {
    val place by model.place.collectAsStateWithLifecycle()
    val search by model.locator.state.collectAsStateWithLifecycle()
    val locate = rememberLocate(model.locator)
    LocationDialog(model.locator, place, locate)
    val context = LocalContext.current
    val here = place
    if (here != null && !here.isEstimate) return Compass(here, land, onBack)
    DauraScreen("Qibla", onBack) { padding ->
        val problem = search.problem
        Box(Modifier.fillMaxSize().padding(padding)) {
            if (search.searching || here == null) LoadingState("Finding your location…")
            else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(32.dp), Arrangement.spacedBy(10.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) {
                Icon(if (problem == null) Icons.Rounded.LocationOn else Icons.Rounded.LocationOff, null, tint = Daura.colors.gold)
                Text("Location needed", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(problem?.text ?: "Daura uses your location for prayer times and the Qibla. It stays on this phone.",
                    style = MaterialTheme.typography.bodyMedium, color = Daura.colors.muted, textAlign = TextAlign.Center)
                Button(locate) { Text(if (problem == null) "Use My Location" else "Try Again") }
                problem?.let { openLocationSettings(context, it) }?.let { TextButton(it) { Text("Open Settings") } }
            }
        }
    }
}

/**
 * Where the phone points, from true north. The sensor gives magnetic north, so the place's declination is added.
 * [heading] goes on past 360 and below 0, so that turning over north is never the long way round.
 */
@Stable
private class CompassState(context: Context, place: Place) : SensorEventListener {
    private val manager = context.getSystemService(SensorManager::class.java)
    private val sensor = manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) ?: manager.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
    private val declination = GeomagneticField(place.latitude.toFloat(), place.longitude.toFloat(), 0f, System.currentTimeMillis()).declination
    private val matrix = FloatArray(9)
    private val turned = FloatArray(9)
    private val angles = FloatArray(3)
    private var view: View? = null

    val exists = sensor != null
    var started by mutableStateOf(false)
        private set
    var poor by mutableStateOf(false)
        private set
    var heading by mutableDoubleStateOf(0.0)
        private set

    fun start(view: View) {
        this.view = view
        sensor?.let { manager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
    }
    fun stop() { manager.unregisterListener(this); view = null }

    override fun onSensorChanged(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(matrix, event.values)
        // The top of the screen, however the phone is turned.
        val (x, y) = when (view?.display?.rotation) {
            Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
            Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
            Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
            else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
        }
        SensorManager.remapCoordinateSystem(matrix, x, y, turned)
        SensorManager.getOrientation(turned, angles)
        val measured = Math.toDegrees(angles[0].toDouble()) + declination
        if (!started) { heading = (measured + 360) % 360; started = true } else heading += Qibla.turn(measured, heading)
    }

    override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) { poor = accuracy <= SensorManager.SENSOR_STATUS_ACCURACY_LOW }
}

@Composable
private fun Compass(place: Place, land: QiblaLand, onBack: () -> Unit) {
    val context = LocalContext.current
    val view = LocalView.current
    val compass = remember(place) { CompassState(context, place) }
    LifecycleStartEffect(compass) {
        compass.start(view)
        onStopOrDispose { compass.stop() }
    }
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    val bearing = remember(place) { Qibla.bearing(place.latitude, place.longitude) }
    val distance = remember(place) { Qibla.distanceKm(place.latitude, place.longitude) }
    // The dial follows the sensor through a spring, which takes out its trembling at the screen's full rate.
    val shown = remember(compass) { Animatable(0f) }
    LaunchedEffect(compass) {
        var first = true
        snapshotFlow { if (compass.started) compass.heading else null }.collect { heading ->
            if (heading == null) return@collect
            if (first) { shown.snapTo(heading.toFloat()); first = false }
            else launch { shown.animateTo(heading.toFloat(), spring(Spring.DampingRatioNoBouncy, Spring.StiffnessLow)) }
        }
    }
    // On under 5°, off above 7°, so that it does not flicker at the edge.
    var aligned by remember(compass) { mutableStateOf(false) }
    val haptics = rememberHaptics()
    LaunchedEffect(compass, bearing) {
        snapshotFlow { if (compass.started) abs(Qibla.turn(bearing, shown.value.toDouble())) else null }.collect { away ->
            if (away == null) return@collect
            if (!aligned && away < 5) { aligned = true; haptics.success() } else if (aligned && away > 7) aligned = false
        }
    }
    val outlines by land.outlines.collectAsStateWithLifecycle()
    val map by produceState<QiblaMap?>(null, outlines, place) { value = outlines?.let { withContext(Dispatchers.Default) { QiblaMap.of(it, place.latitude, place.longitude) } } }
    val now by remember { minutes() }.collectAsStateWithLifecycle(Instant.now())
    val sun = remember(place, now) { UmmAlQura.sun(place.latitude, place.longitude, now).takeIf { it.showsTheWay } }
    val sense = if (!compass.exists) CompassSense.None else if (compass.poor) CompassSense.Poor else CompassSense.Good
    QiblaFace(bearing, distance, if (compass.started) ({ shown.value }) else null, aligned, sense, map, sun, onBack)
}

internal enum class CompassSense { None, Poor, Good }

/**
 * The screen itself. [heading] is null while the compass has not said anything, and is read while drawing only. When the
 * phone points to the Qibla the whole screen is green, in the light look too.
 */
@Composable
internal fun QiblaFace(bearing: Double, distance: Double, heading: (() -> Float)?, aligned: Boolean, sense: CompassSense, map: QiblaMap?, sun: SunPlace?, onBack: () -> Unit) {
    val usual = Daura.colors
    val ground by animateColorAsState(if (aligned) usual.greenDeep else usual.canvas, label = "ground")
    if (aligned) WhiteStatusBar()
    DauraTheme(usual.isDark || aligned) {
        DauraScreen("Qibla", onBack, ground = ground) { padding ->
            BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
                // On a phone on its side the dial still fits on the screen.
                val side = minOf(maxWidth, 520.dp, maxOf(maxHeight * 0.62f, 260.dp))
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 20.dp).heightIn(min = maxHeight - 20.dp),
                    Arrangement.SpaceEvenly, Alignment.CenterHorizontally,
                ) {
                    Column(Modifier.padding(horizontal = 20.dp), Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally) {
                        if (heading != null) Directions(bearing, heading, aligned)
                        else if (sense == CompassSense.None) {
                            Text("${bearing.roundToInt()}° ${Qibla.compassPoint(bearing)}", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, color = Daura.colors.ink)
                            Text("This phone has no compass. The Qibla is ${bearing.roundToInt()}° clockwise from true north, as drawn below.",
                                style = MaterialTheme.typography.bodyMedium, color = soft(aligned), textAlign = TextAlign.Center)
                        }
                    }
                    Dial(bearing, heading, aligned, map, sun, Modifier.size(side))
                    Column(Modifier.widthIn(max = 520.dp).padding(horizontal = 20.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) {
                        if (sun != null) SunCheck(Qibla.sunWords(bearing, sun), aligned)
                        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
                            Fact("Qibla ${bearing.roundToInt()}° from north", TextAlign.Start, aligned)
                            Fact("Kaaba ${NumberFormat.getIntegerInstance().format(distance.roundToInt())} km", TextAlign.End, aligned)
                        }
                        if (distance < NEAR_KM) Text("You are close to the Kaaba, and Daura knows only roughly where you are. Follow the signs and the rows of the mosque here.",
                            style = MaterialTheme.typography.bodySmall, color = Daura.colors.goldDeep, textAlign = TextAlign.Center)
                        if (sense != CompassSense.None) Text(
                            if (sense == CompassSense.Poor) "The compass is not sure of itself. Move your phone in a figure of eight a few times, away from metal and magnets."
                            else "Hold your phone flat, away from metal and magnets.",
                            Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall,
                            color = if (sense == CompassSense.Poor) Daura.colors.goldDeep else soft(aligned), textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

/** An approximate place can be a few kilometres off, which turns the Qibla when the Kaaba is this near. */
private const val NEAR_KM = 40

/** The green of a card on the green screen. */
private val CardOnGreen = Color(0xFF1D5139)

@Composable
private fun soft(aligned: Boolean) = if (aligned) Color(0xFFCFE0D5) else Daura.colors.muted

/** The clock and signs at the top of the phone, on a screen that is dark in the light look too. */
@Composable
private fun WhiteStatusBar() {
    val window = LocalActivity.current?.window ?: return
    DisposableEffect(window) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        val before = bars.isAppearanceLightStatusBars
        bars.isAppearanceLightStatusBars = false
        onDispose { bars.isAppearanceLightStatusBars = before }
    }
}

/** TalkBack hears a change of side and the Qibla being met, not every degree. */
@Composable
private fun Directions(bearing: Double, heading: () -> Float, aligned: Boolean) {
    val turn by remember(bearing, heading) { derivedStateOf { Qibla.turn(bearing, heading().toDouble()).roundToInt() } }
    val side = if (turn > 0) "Turn right" else "Turn left"
    Text(
        if (aligned) "You are facing the Qibla" else "$side ${abs(turn)}°",
        Modifier.clearAndSetSemantics { liveRegion = LiveRegionMode.Polite; contentDescription = if (aligned) "You are facing the Qibla" else side },
        style = MaterialTheme.typography.headlineMedium.copy(fontFeatureSettings = "tnum"), fontWeight = FontWeight.Bold, color = Daura.colors.ink, textAlign = TextAlign.Center,
    )
    Text(if (aligned) "Lay your mat along the phone" else "until the prayer mat points straight up",
        if (aligned) Modifier else Modifier.clearAndSetSemantics { contentDescription = "${abs(turn)} degrees, until the prayer mat points straight up" },
        style = MaterialTheme.typography.bodyLarge, color = soft(aligned), textAlign = TextAlign.Center)
}

@Composable
private fun SunCheck(words: String, aligned: Boolean) = Row(
    Modifier.fillMaxWidth().background(if (aligned) CardOnGreen else Daura.colors.card, MaterialTheme.shapes.large).padding(14.dp).semantics(mergeDescendants = true) {},
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    Image(painterResource(R.drawable.qibla_sun), null, Modifier.size(44.dp))
    Column {
        Text("Check with the sun", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = Daura.colors.ink)
        Text("When you face the Qibla now, the sun is $words.", style = MaterialTheme.typography.bodyMedium, color = soft(aligned))
    }
}

@Composable
private fun RowScope.Fact(text: String, align: TextAlign, aligned: Boolean) = Text(text, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = soft(aligned), textAlign = align)

/** The sea, the land, the line to the Kaaba and the ring. */
private class DialColors(val sea: Color, val land: Color, val way: Color, val ring: Color) {
    companion object {
        val light = DialColors(Color(0xFFD5E8EF), Color(0xFFA9C79C), Color(0xFF8A5A00), Color(0xFF2B2F33))
        val dark = DialColors(Color(0xFF16303A), Color(0xFF3C5F49), Color(0xFFFFD98A), Color(0xFF8E9297))
        val aligned = DialColors(Color(0xFF184733), Color(0xFF35795A), Color(0xFFFFD98A), Color(0xFFE4BF71))
    }
}

/**
 * The world around this place, turning with the phone, and on it the prayer mat that points to the Kaaba. The Kaaba and
 * the sun are outside the ring, each in its true direction. The arrow at the top stays, and is where the phone points; without a
 * compass there is none, and north is up.
 * All sizes are parts of a dial 390 wide.
 */
@Composable
private fun Dial(bearing: Double, heading: (() -> Float)?, aligned: Boolean, map: QiblaMap?, sun: SunPlace?, modifier: Modifier) {
    val dial = if (aligned) DialColors.aligned else if (Daura.colors.isDark) DialColors.dark else DialColors.light
    val north = if (Daura.colors.isDark) Color(0xFFFFB3A8) else Color(0xFFA31D12)
    val ink = if (Daura.colors.isDark) Color(0xFFE6EBE7) else Color(0xFF3A4046)
    val measurer = rememberTextMeasurer()
    // On a dial of a fixed size, so not with the text size of the phone.
    val density = LocalDensity.current
    val letters = remember(measurer, density) { listOf("N", "E", "S", "W").map { measurer.measure(it, TextStyle(fontSize = with(density) { 16.dp.toSp() }, fontWeight = FontWeight.Bold)) } }
    val mat = painterResource(R.drawable.qibla_mat)
    val kaaba = painterResource(R.drawable.qibla_kaaba)
    val sunny = painterResource(R.drawable.qibla_sun)
    // The words say all of this.
    Spacer(modifier.clearAndSetSemantics {}.drawWithCache {
        val unit = size.minDimension / 390
        val center = Offset(size.width / 2, size.height / 2)
        val radius = 121 * unit
        val face = Path().apply { addOval(Rect(center, radius)) }
        val land = Path().apply {
            fillType = PathFillType.EvenOdd
            if (map == null) return@apply
            for (outline in map.outlines) {
                for (at in outline.indices step 2) {
                    val x = center.x + outline[at] * radius
                    val y = center.y + outline[at + 1] * radius
                    if (at == 0) moveTo(x, y) else lineTo(x, y)
                }
                close()
            }
            if (map.isInsideOut) addOval(Rect(center, map.reach * radius))
        }
        val dashes = PathEffect.dashPathEffect(floatArrayOf(5 * unit, 4 * unit))
        onDrawBehind {
            val turned = heading?.invoke() ?: 0f
            val toKaaba = (bearing - turned).toFloat()
            fun at(degrees: Double, distance: Float): Offset {
                val angle = Math.toRadians(degrees - turned)
                return Offset(center.x + distance * unit * sin(angle).toFloat(), center.y - distance * unit * cos(angle).toFloat())
            }
            fun picture(painter: Painter, middle: Offset) {
                val room = Size(painter.intrinsicSize.width.toDp().value * unit, painter.intrinsicSize.height.toDp().value * unit)
                translate(middle.x - room.width / 2, middle.y - room.height / 2) { with(painter) { draw(room) } }
            }
            drawCircle(dial.ring, 128 * unit, center)
            drawCircle(dial.sea, radius, center)
            clipPath(face) { rotate(-turned, center) { drawPath(land, dial.land) } }
            rotate(toKaaba, center) {
                drawLine(dial.way, center, Offset(center.x, center.y - 120 * unit), 3 * unit, pathEffect = dashes)
                if (map != null) {
                    val spot = Offset(center.x, center.y - map.kaaba * radius)
                    drawCircle(dial.sea, 7 * unit, spot)
                    drawCircle(dial.way, 5 * unit, spot)
                }
            }
            letters.forEachIndexed { index, letter ->
                val spot = at(index * 90.0, 97f)
                drawText(letter, if (index == 0) north else ink, Offset(spot.x - letter.size.width / 2f, spot.y - letter.size.height / 2f))
            }
            rotate(toKaaba, center) { scale(0.7f, center) { picture(mat, center) } }
            // Behind the Kaaba, where both are in the same direction.
            if (sun != null) picture(sunny, at(sun.azimuth, 154f))
            picture(kaaba, at(bearing, 162f))
            if (heading != null) drawPath(Path().apply { moveTo(center.x, center.y - 127 * unit); relativeLineTo(12 * unit, 20 * unit); relativeLineTo(-24 * unit, 0f); close() }, dial.ring)
        }
    })
}
