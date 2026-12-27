package com.mujassir.daura.feature.quran

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.abs
import kotlin.math.roundToInt

/** How far a mushaf page is zoomed in, like a picture, and which part of it is seen. */
@Stable
class PageZoom {
    var scale by mutableFloatStateOf(1f)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set
    val isIn get() = scale > 1f

    /** The page's own scrolling, on a phone on its side: it takes what is left of a drag up or down. */
    var scroll: ScrollableState? = null

    fun reset() { scale = 1f; offset = Offset.Zero }

    /** [room]: the space between the bars, which the page always fills. The point under the fingers stays under them. */
    fun change(factor: Float, around: Offset, pan: Offset, room: Rect) {
        val next = (scale * factor).coerceIn(1f, LARGEST)
        val wanted = around - (around - pan - offset) * (next / scale)
        scale = next
        offset = within(wanted, room)
        val left = wanted.y - offset.y
        if (left != 0f && isIn) scroll?.dispatchRawDelta(-left / scale)
    }

    fun within(at: Offset, room: Rect) = Offset(
        at.x.coerceIn(room.right * (1 - scale), room.left * (1 - scale)),
        at.y.coerceIn(room.bottom * (1 - scale), room.top * (1 - scale)),
    )

    /** Nothing more of the page is hidden on the side that a drag would show. */
    fun isAtEdge(drag: Float, room: Rect) = if (drag > 0) offset.x >= room.left * (1 - scale) - 1 else offset.x <= room.right * (1 - scale) + 1

    companion object { const val LARGEST = 4f }
}

/** Draws the page as it is zoomed. The bars may come or go meanwhile, and with them the [room]. */
internal fun Modifier.zoomed(zoom: PageZoom, room: () -> Rect) = graphicsLayer {
    if (!zoom.isIn) return@graphicsLayer
    val at = zoom.within(zoom.offset, room())
    transformOrigin = TransformOrigin(0f, 0f)
    scaleX = zoom.scale
    scaleY = zoom.scale
    translationX = at.x
    translationY = at.y
}

/**
 * Two fingers zoom, and while the page is zoomed one finger moves it. A drag sideways that starts at the page's edge is left to
 * the pager, which turns the page. It goes before the pager and the words, which get no touch that is used here.
 */
internal fun Modifier.zooms(zoom: PageZoom, room: () -> Rect) = pointerInput(zoom) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var moved = Offset.Zero
        var isMine = false
        var isPagers = false
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val fingers = event.changes.count { it.pressed }
            if (fingers >= 2) isMine = true
            else if (!isMine && !isPagers && zoom.isIn) {
                moved += event.calculatePan()
                if (moved.getDistance() > viewConfiguration.touchSlop) {
                    if (abs(moved.x) > abs(moved.y) && zoom.isAtEdge(moved.x, room())) isPagers = true else isMine = true
                }
            }
            if (isMine) {
                val around = event.calculateCentroid()
                if (around != Offset.Unspecified) zoom.change(event.calculateZoom(), around, event.calculatePan(), room())
                event.changes.forEach { it.consume() }
            }
        } while (event.changes.any { it.pressed })
        if (zoom.scale < 1.05f) zoom.reset()
    }
}

/** Two fingers make the text larger or smaller. Moved together, they scroll it. */
internal fun Modifier.pinchesText(size: () -> Int, sizes: IntRange, onSize: (Int) -> Unit) = pointerInput(sizes) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var isPinch = false
        var zoom = 1f
        var exact = 0f
        var last = 0
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } >= 2) {
                val change = event.calculateZoom()
                if (!isPinch) {
                    zoom *= change
                    if (abs(1 - zoom) * event.calculateCentroidSize(useCurrent = false) > viewConfiguration.touchSlop) { isPinch = true; last = size(); exact = last.toFloat() }
                } else {
                    exact = (exact * change).coerceIn(sizes.first.toFloat(), sizes.last.toFloat())
                    val now = exact.roundToInt()
                    if (now != last) { last = now; onSize(now) }
                }
            }
            if (isPinch) event.changes.forEach { it.consume() }
        } while (event.changes.any { it.pressed })
    }
}
