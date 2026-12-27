package com.mujassir.daura.feature.quran

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.lazy.LazyListState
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
import androidx.compose.ui.unit.Dp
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
internal fun Modifier.pinchesText(size: () -> Int, sizes: IntRange, /** A pinch began, or ended. */ onPinch: (Boolean) -> Unit = {}, onSize: (Int) -> Unit) = pointerInput(sizes) {
    try { awaitEachGesture {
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
                    if (abs(1 - zoom) * event.calculateCentroidSize(useCurrent = false) > viewConfiguration.touchSlop) { isPinch = true; onPinch(true); last = size(); exact = last.toFloat() }
                } else {
                    exact = (exact * change).coerceIn(sizes.first.toFloat(), sizes.last.toFloat())
                    val now = exact.roundToInt()
                    if (now != last) { last = now; onSize(now) }
                }
            }
            if (isPinch) event.changes.forEach { it.consume() }
        } while (event.changes.any { it.pressed })
        if (isPinch) onPinch(false)
    } } finally { onPinch(false) }
}

/** How far the pages of a mushaf are zoomed in while they move under one another. */
@Stable
internal class ReadingZoom {
    var scale by mutableFloatStateOf(1f)
        private set
    /** How far the middle of the page is to the right of the screen's. */
    var x by mutableFloatStateOf(0f)
        private set
    /** Fingers zoom the page, or move it sideways. */
    var isTouched by mutableStateOf(false)

    /** [at]: the middle of the fingers, from that of the screen, which was [last] before. [page]: the width of a page that is not zoomed. */
    fun change(factor: Float, at: Float, last: Float, page: Float, room: Float) {
        val next = (scale * factor).coerceIn(1f, LARGEST)
        val most = maxOf(0f, (page * next - room) / 2)
        x = (at - (last - x) * next / scale).coerceIn(-most, most)
        scale = next
    }

    fun rest() { if (scale < 1.05f) { scale = 1f; x = 0f } }

    companion object { const val LARGEST = 3f }
}

/**
 * Two fingers zoom the pages of a [list], and the place between them stays there. One finger moves a zoomed page sideways, while the
 * list takes what it moves up or down. [widest]: a page's largest width.
 */
internal fun Modifier.zoomsReading(zoom: ReadingZoom, list: LazyListState, widest: Dp) = pointerInput(zoom, list) {
    try { awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        val page = minOf(size.width.toFloat(), widest.toPx())
        /** The page under the fingers, and how far down it they are, as a part of it. */
        var held: Pair<Int, Float>? = null
        var isPinch = false
        var moved = Offset.Zero
        var isSideways: Boolean? = null
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val fingers = event.changes.count { it.pressed }
            if (fingers >= 2) {
                isPinch = true
                zoom.isTouched = true
                val at = event.calculateCentroid()
                if (at != Offset.Unspecified) {
                    val y = at.y + list.layoutInfo.viewportStartOffset
                    val (index, part) = held ?: list.layoutInfo.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size }?.let { it.index to (y - it.offset) / it.size }?.also { held = it } ?: (null to 0f)
                    zoom.change(event.calculateZoom(), at.x - size.width / 2f, at.x - event.calculatePan().x - size.width / 2f, page, size.width.toFloat())
                    if (index != null) list.requestScrollToItem(index, (part * page * PAGE_HEIGHT * zoom.scale - y).roundToInt())
                }
            } else if (!isPinch && zoom.scale > 1f) {
                val pan = event.calculatePan()
                moved += pan
                if (isSideways == null && moved.getDistance() > viewConfiguration.touchSlop) { isSideways = abs(moved.x) > abs(moved.y) / 2; if (isSideways == true) zoom.isTouched = true }
                if (isSideways == true) (event.changes.first().position.x - size.width / 2f).let { zoom.change(1f, it, it - pan.x, page, size.width.toFloat()) }
            }
            // Nothing else gets the touches of a pinch, not even its last finger's.
            if (isPinch) event.changes.forEach { it.consume() }
        } while (event.changes.any { it.pressed })
        zoom.rest()
        zoom.isTouched = false
    } } finally { zoom.isTouched = false }
}
