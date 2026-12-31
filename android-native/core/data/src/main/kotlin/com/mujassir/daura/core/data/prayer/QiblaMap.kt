package com.mujassir.daura.core.data.prayer

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * The world around a place, for the dial of the Qibla screen, with north up. It is drawn so that every straight line
 * from the middle is a true direction (azimuthal equidistant), so the line to the Kaaba is the Qibla. The same is in the
 * iPhone app (QiblaMap.swift).
 */
class QiblaMap private constructor(
    /** Outlines of land and lakes, as x, y, x, y…: 0, 0 is the place, and the edge of the dial is at 1. They are filled by the even-odd rule. */
    val outlines: List<FloatArray>,
    /** The far side of the earth is land, so what is outside the outlines is land too: a circle of [reach] is one more outline. */
    val isInsideOut: Boolean,
    /** Outside everything that is drawn. */
    val reach: Float,
    /** How far from the middle the Kaaba is. */
    val kaaba: Float,
) {
    companion object {
        /** The Kaaba is about here between the middle and the edge, clear of the prayer mat. */
        private const val PLACE = 0.65
        private const val RADIUS = 6371.0088
        private const val HALF = PI * RADIUS

        /** [land]: qibla-land.json, outlines of `lng, lat, lng, lat…` in hundredths of a degree. */
        fun of(land: List<IntArray>, latitude: Double, longitude: Double): QiblaMap {
            val distance = Qibla.distanceKm(latitude, longitude)
            // Near Makkah the outlines are too rough to come closer.
            val edge = (distance / PLACE).coerceIn(1_500.0, 19_000.0)
            val from = Math.toRadians(latitude)
            // The point opposite on the earth is the whole rim of the map.
            val farLatitude = -latitude * 100
            val farLongitude = (if (longitude > 0) longitude - 180 else longitude + 180) * 100
            var isInsideOut = false
            val outlines = land.map { ring ->
                if (contains(ring, farLongitude, farLatitude)) isInsideOut = !isInsideOut
                val points = ArrayList<Float>(ring.size)
                var keptX = Double.NaN
                var keptY = Double.NaN
                var lastWay = 0.0
                var lastAway = 0.0
                fun add(way: Double, away: Double) {
                    val x = away / edge * sin(way)
                    val y = -away / edge * cos(way)
                    // Fewer points where they can't be seen.
                    val step = if (away > edge * 1.6) 0.2 else 0.006
                    if (!keptX.isNaN() && hypot(x - keptX, y - keptY) < step) return
                    points += x.toFloat(); points += y.toFloat()
                    keptX = x; keptY = y
                }
                for (index in 0..ring.size step 2) {
                    // To the first point again at the end, so that the last side is drawn as the others are.
                    val at = index % ring.size
                    val lat = Math.toRadians(ring[at + 1] / 100.0)
                    val across = Math.toRadians(ring[at] / 100.0 - longitude)
                    val north = cos(from) * sin(lat) - sin(from) * cos(lat) * cos(across)
                    val away = RADIUS * acos((sin(from) * sin(lat) + cos(from) * cos(lat) * cos(across)).coerceIn(-1.0, 1.0))
                    val way = atan2(sin(across) * cos(lat), north)
                    // Around the far side a short coast goes a long way round the rim, and must not cut across the map.
                    val turn = Math.IEEEremainder(way - lastWay, 2 * PI)
                    if (index > 0 && away > HALF / 2 && lastAway > HALF / 2 && abs(turn) > 0.2) {
                        val parts = ceil(abs(turn) / 0.2).toInt()
                        for (part in 1 until parts) add(lastWay + turn * part / parts, lastAway + (away - lastAway) * part / parts)
                    }
                    add(way, away)
                    lastWay = way; lastAway = away
                }
                points.toFloatArray()
            }.filter { it.size >= 6 }
            return QiblaMap(outlines, isInsideOut, (HALF / edge * 1.02).toFloat(), (distance / edge).toFloat())
        }

        /**
         * Whether a point is inside an outline, both in hundredths of a degree. It counts the sides that are due north of the
         * point, up to the North Pole, which is sea. So an outline can go over the 180th meridian or around the South Pole.
         */
        fun contains(ring: IntArray, longitude: Double, latitude: Double): Boolean {
            var inside = false
            var before = ring.size - 2
            for (at in ring.indices step 2) {
                val start = Math.IEEEremainder(ring[before] - longitude, 36_000.0)
                val across = Math.IEEEremainder((ring[at] - ring[before]).toDouble(), 36_000.0)
                if ((start > 0) != (start + across > 0)) {
                    val crossing = ring[before + 1] - start / across * (ring[at + 1] - ring[before + 1])
                    if (crossing > latitude) inside = !inside
                }
                before = at
            }
            return inside
        }
    }
}
