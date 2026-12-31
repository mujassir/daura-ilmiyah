package com.mujassir.daura.core.data

import com.mujassir.daura.core.data.prayer.Qibla
import com.mujassir.daura.core.data.prayer.QiblaMap
import com.mujassir.daura.core.data.prayer.SunPlace
import com.mujassir.daura.core.data.prayer.UmmAlQura
import java.io.File
import java.time.Instant
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The dial of the Qibla screen: where the sun is, and the map of the world around a place. The iPhone app has the same tests. */
class QiblaMapTest {
    private val land by lazy {
        val file = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "ios/Daura/Resources/qibla-land.json") }.first { it.exists() }
        Json.decodeFromString<List<IntArray>>(file.readText())
    }

    /** Against the Python library astral. */
    @Test fun `where the sun is`() {
        fun check(latitude: Double, longitude: Double, at: String, azimuth: Double, altitude: Double) {
            val sun = UmmAlQura.sun(latitude, longitude, Instant.parse(at))
            assertEquals(at, azimuth, sun.azimuth, 0.05)
            assertEquals(at, altitude, sun.altitude, 0.05)
        }
        check(31.52, 74.36, "2026-12-31T10:20:00Z", 226.63, 18.27)
        check(51.5074, -0.1278, "2026-06-21T09:00:00Z", 111.27, 45.32)
        check(40.7128, -74.006, "2026-03-20T20:00:00Z", 236.18, 33.01)
        check(-6.2088, 106.8456, "2026-12-22T03:00:00Z", 125.75, 58.24)
        check(59.9139, 10.7522, "2026-06-21T20:00:00Z", 315.51, 2.68)
        check(-36.8485, 174.7633, "2026-09-01T22:00:00Z", 43.73, 34.32)
        check(24.8607, 67.0011, "2026-06-21T19:00:00Z", 349.68, -41.01)
        // Twice a year the sun stands right over the Kaaba.
        assertTrue(UmmAlQura.sun(21.4225, 39.8262, Instant.parse("2026-05-28T09:18:00Z")).altitude > 89.5)
    }

    @Test fun `when the sun shows the way`() {
        assertTrue(SunPlace(200.0, 20.0).showsTheWay)
        assertFalse(SunPlace(200.0, -1.0).showsTheWay)
        assertFalse(SunPlace(200.0, 80.0).showsTheWay)
    }

    @Test fun `the words for the sun`() {
        fun words(azimuth: Double) = Qibla.sunWords(260.0, SunPlace(azimuth, 20.0))
        assertEquals("ahead, 33° to the left", words(227.0))
        assertEquals("ahead, 40° to the right", words(300.0))
        assertEquals("straight ahead", words(255.0))
        assertEquals("on your left", words(170.0))
        assertEquals("on your right", words(350.0))
        assertEquals("behind you, to the left", words(130.0))
        assertEquals("behind you, to the right", words(30.0))
        assertEquals("right behind you", words(80.0))
        // Across north.
        assertEquals("ahead, 20° to the right", Qibla.sunWords(350.0, SunPlace(10.0, 20.0)))
    }

    /** Points all over the dial are land where they are land on the earth. Some of these places have land on the far side. */
    @Test fun `land and sea are where they are`() {
        val places = mapOf(
            "Lahore" to (31.52 to 74.36), "Riyadh" to (24.71 to 46.68), "New York" to (40.71 to -74.01), "Buenos Aires" to (-34.6 to -58.38), "Santiago" to (-33.45 to -70.67),
            "Auckland" to (-36.85 to 174.76), "Jakarta" to (-6.21 to 106.85), "Madrid" to (40.42 to -3.7), "Suva" to (-18.14 to 178.44), "Honolulu" to (21.31 to -157.86),
        )
        for ((name, place) in places) {
            val (latitude, longitude) = place
            val map = QiblaMap.of(land, latitude, longitude)
            assertTrue(name, map.kaaba in 0.3f..0.85f)
            val edge = Qibla.distanceKm(latitude, longitude) / map.kaaba / 6371.0088
            val from = Math.toRadians(latitude)
            val points = 2_000
            val wrong = (0 until points).count { number ->
                val way = number * 2.399963
                val away = sqrt(number / points.toDouble()) * 0.985
                val lat = asin(sin(from) * cos(away * edge) + cos(from) * sin(away * edge) * cos(way))
                val lng = longitude + Math.toDegrees(atan2(sin(way) * sin(away * edge) * cos(from), cos(away * edge) - sin(from) * sin(lat)))
                val real = land.count { QiblaMap.contains(it, lng * 100, Math.toDegrees(lat) * 100) } % 2 == 1
                val drawn = map.outlines.count { it.holds(away * sin(way), -away * cos(way)) } % 2 == 1
                real != (drawn != map.isInsideOut)
            }
            assertTrue("$name: $wrong of $points", wrong < points / 100)
        }
    }

    @Test fun `in Makkah`() {
        val map = QiblaMap.of(land, 21.4225, 39.8262)
        assertTrue(abs(map.kaaba) < 0.01f)
        assertTrue(map.outlines.isNotEmpty())
    }

    private fun FloatArray.holds(x: Double, y: Double): Boolean {
        var inside = false
        var before = size - 2
        for (at in indices step 2) {
            if ((this[at + 1] > y) != (this[before + 1] > y) && x < (this[before] - this[at]) * (y - this[at + 1]) / (this[before + 1] - this[at + 1]) + this[at]) inside = !inside
            before = at
        }
        return inside
    }
}
