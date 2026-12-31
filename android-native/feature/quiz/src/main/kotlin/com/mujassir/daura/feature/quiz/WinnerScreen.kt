package com.mujassir.daura.feature.quiz

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mujassir.daura.core.design.BackButton
import com.mujassir.daura.core.design.rememberHaptics
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** The green of the app in its light look, in the dark one too. */
private val Green = Color(0xFF1F6438)

/** Before the results of someone who came first, second or third: a page with a party popper. */
@Composable
internal fun WinnerScreen(place: Int, onBack: () -> Unit, onDone: () -> Unit) {
    val haptics = rememberHaptics()
    var popped by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { if (!popped) { popped = true; haptics.success() } }
    WhiteStatusBar()
    CompositionLocalProvider(LocalContentColor provides Color.White) {
        Box(Modifier.fillMaxSize().background(Green)) {
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
                Column(
                    Modifier.verticalScroll(rememberScrollState()).fillMaxWidth().heightIn(min = maxHeight).padding(horizontal = 24.dp, vertical = 56.dp),
                    Arrangement.spacedBy(10.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
                ) {
                    Icon(Icons.Rounded.EmojiEvents, null, Modifier.size(128.dp), tint = medal(place))
                    Text("Masha’Allah!", Modifier.semantics { heading() }, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                    Text("You came ${ordinal(place)}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    Button(onDone, Modifier.padding(top = 32.dp).heightIn(min = 52.dp), colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Green)) {
                        Text("See the results", Modifier.padding(horizontal = 8.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
                BackButton(onBack)
            }
            Confetti(place)
        }
    }
}

private class Piece(val angle: Double, val speed: Double, val size: Double, val turn: Double, val spin: Double, val color: Color, val isRound: Boolean)

private const val SECONDS = 3f

/** Paper from a party popper, for three seconds. With animations turned off it hangs still. The most for the first place. */
@Composable
private fun Confetti(place: Int) {
    val isStill = rememberStill()
    var isOver by rememberSaveable { mutableStateOf(false) }
    val time = remember { Animatable(if (isStill) 0.7f else if (isOver) SECONDS else 0f) }
    val pieces = remember(place) {
        val colors = listOf(medal(place), Color.White, Color(0xFFF0997B), Color(0xFF9FE1CB))
        List(if (place == 1) 160 else if (place == 2) 100 else 60) {
            Piece(Random.nextDouble(2 * PI), Random.nextDouble(0.7, 2.4), Random.nextDouble(7.0, 13.0), Random.nextDouble(2 * PI), Random.nextDouble(4.0, 11.0), colors.random(), Random.nextInt(10) > 6)
        }
    }
    LaunchedEffect(Unit) { if (!isStill && !isOver) { time.animateTo(SECONDS, tween((SECONDS * 1000).toInt(), easing = LinearEasing)); isOver = true } }
    Canvas(Modifier.fillMaxSize()) {
        val now = time.value.toDouble()
        if (now >= SECONDS) return@Canvas
        val reach = min(size.width, 600.dp.toPx())
        val far = (1 - exp(-1.7 * now)) / 1.7
        for (one in pieces) {
            val x = size.width / 2 + cos(one.angle) * one.speed * reach * far + sin(now * 3 + one.turn) * 8.dp.toPx()
            val y = size.height * 0.36 + sin(one.angle) * one.speed * reach * far + 0.36 * reach * now * now
            val wide = one.size.dp.toPx()
            withTransform({
                translate(x.toFloat(), y.toFloat())
                rotate(Math.toDegrees(one.turn + one.spin * now * 0.6).toFloat(), Offset.Zero)
                scale(1f, (0.35 + 0.65 * abs(cos(one.spin * now))).toFloat(), Offset.Zero)
            }) {
                val alpha = min(1.0, (SECONDS - now) / 0.7).toFloat()
                if (one.isRound) drawCircle(one.color, wide / 2, Offset.Zero, alpha) else drawRect(one.color, Offset(-wide / 2, -wide / 3), Size(wide, wide * 0.66f), alpha)
            }
        }
    }
}
