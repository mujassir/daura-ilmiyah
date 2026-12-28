package com.mujassir.daura.feature.practice

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mujassir.daura.core.design.Daura
import com.mujassir.daura.core.design.rememberHaptics
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

/** How often something can be repeated. */
internal val REPEATS = 1..50

/** Chooses how many times something is repeated: a dial that is slid sideways, or tapped on a number. */
@Composable
internal fun RepeatDial(times: Int, modifier: Modifier = Modifier, onChoose: (Int) -> Unit) {
    // What was kept before may be outside the dial.
    val chosen = times.coerceIn(REPEATS)
    val now by rememberUpdatedState(chosen)
    val choose by rememberUpdatedState(onChoose)
    val list = rememberLazyListState(chosen - REPEATS.first)
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val still = rememberStill()
    // Grows with the text.
    val step = 48.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.6f)

    // Only a hand on the dial chooses. Otherwise the dial follows what is chosen.
    LaunchedEffect(list) {
        snapshotFlow { if (list.isScrollInProgress) list.middle else null }.filterNotNull().distinctUntilChanged().collect { index ->
            val number = REPEATS.first + index
            if (number != now) { haptics.tick(); choose(number) }
        }
    }
    LaunchedEffect(chosen) { if (!list.isScrollInProgress && list.middle != chosen - REPEATS.first) list.scrollToItem(chosen - REPEATS.first) }

    BoxWithConstraints(
        modifier.fillMaxWidth().height(step).clip(CircleShape).background(Daura.colors.muted.copy(alpha = 0.12f)).clearAndSetSemantics {
            contentDescription = "Repeat"
            stateDescription = times(chosen)
            progressBarRangeInfo = ProgressBarRangeInfo(chosen.toFloat(), REPEATS.first.toFloat()..REPEATS.last.toFloat(), REPEATS.last - REPEATS.first - 1)
            setProgress { wanted -> wanted.roundToInt().coerceIn(REPEATS).let { if (it == now) false else { choose(it); true } } }
        },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(step + 4.dp, step - 6.dp).background(Daura.colors.card, CircleShape).border(1.5.dp, Daura.colors.green, CircleShape))
        LazyRow(
            Modifier.fillMaxWidth().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
                drawContent()
                drawRect(Brush.horizontalGradient(0f to Color.Transparent, 0.2f to Color.Black, 0.8f to Color.Black, 1f to Color.Transparent), blendMode = BlendMode.DstIn)
            },
            list, PaddingValues(horizontal = ((maxWidth - step) / 2).coerceAtLeast(0.dp)), flingBehavior = rememberSnapFlingBehavior(list),
        ) {
            items(REPEATS.count(), { it }) { index ->
                val number = REPEATS.first + index
                Box(
                    Modifier.size(step).clip(CircleShape).clickable {
                        scope.launch { if (still) { choose(number) } else list.animateScrollToItem(index) }
                    },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "$number", style = MaterialTheme.typography.titleSmall, fontWeight = if (number == chosen) FontWeight.Bold else FontWeight.Normal,
                        color = if (number == chosen) Daura.colors.ink else Daura.colors.muted, maxLines = 1,
                    )
                }
            }
        }
    }
}

/** The number nearest the middle of the dial. */
private val LazyListState.middle: Int?
    get() = layoutInfo.run {
        val middle = (viewportStartOffset + viewportEndOffset) / 2
        visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - middle) }?.index
    }
