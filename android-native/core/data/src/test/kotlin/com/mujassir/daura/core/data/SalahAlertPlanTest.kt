package com.mujassir.daura.core.data

import com.mujassir.daura.core.data.prayer.PrayerKind
import com.mujassir.daura.core.data.prayer.PrayerMoment
import com.mujassir.daura.core.data.prayer.SalahAlertPlan
import com.mujassir.daura.core.data.prayer.SalahAlertPlan.Alert
import com.mujassir.daura.core.data.prayer.SalahAlertPlan.Moment
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SalahAlertPlanTest {
    private fun at(time: String) = Instant.parse("2026-12-22T$time:00Z")
    private val sunrise = PrayerMoment(PrayerKind.Sunrise, at("06:55"))
    private val dhuhr = PrayerMoment(PrayerKind.Dhuhr, at("12:20"))
    private val maghrib = PrayerMoment(PrayerKind.Maghrib, at("17:45"))
    private val day = listOf(sunrise, dhuhr, maghrib)
    private fun SalahAlertPlan.times() = alerts(day).map { it.at }

    @Test fun `both the salah time and iqamah, and nothing at sunrise`() = assertEquals(
        listOf(
            Alert(at("12:20"), PrayerKind.Dhuhr, at("12:20"), false), Alert(at("12:35"), PrayerKind.Dhuhr, at("12:20"), true),
            Alert(at("17:45"), PrayerKind.Maghrib, at("17:45"), false), Alert(at("17:50"), PrayerKind.Maghrib, at("17:45"), true),
        ),
        SalahAlertPlan().alerts(day),
    )

    @Test fun `one of the two`() {
        assertEquals(listOf(at("12:20"), at("17:45")), SalahAlertPlan(Moment.Salah).times())
        assertEquals(listOf(at("12:35"), at("17:50")), SalahAlertPlan(Moment.Iqamah, progress = false).times())
        // The bar still has to start, silently.
        val iqamah = SalahAlertPlan(Moment.Iqamah)
        assertEquals(listOf(at("12:20"), at("12:35"), at("17:45"), at("17:50")), iqamah.times())
        assertFalse(iqamah.announcesSalah)
    }

    @Test fun `with no wait there is one alert and no bar`() {
        val both = SalahAlertPlan().with(PrayerKind.Dhuhr, 0).with(PrayerKind.Maghrib, 0)
        assertEquals(listOf(at("12:20"), at("17:45")), both.times())
        assertNull(both.running(day, at("12:20")))
        assertTrue(both.copy(moment = Moment.Iqamah).alerts(day).all { it.isIqamah && it.at == it.salah })
    }

    @Test fun `the bar runs from the salah time until iqamah`() {
        val plan = SalahAlertPlan()
        assertNull(plan.running(day, at("12:19")))
        assertEquals(dhuhr, plan.running(day, at("12:20")))
        assertEquals(dhuhr, plan.running(day, at("12:34")))
        assertNull(plan.running(day, at("12:35")))
        assertNull(plan.copy(progress = false).running(day, at("12:20")))
        assertNull(plan.copy(moment = Moment.Salah).running(day, at("12:20")))
        assertNull(plan.running(day, at("06:56")))
    }

    @Test fun `minutes stay between 0 and 60, and can be set back`() {
        val plan = SalahAlertPlan().with(PrayerKind.Fajr, 65).with(PrayerKind.Asr, -5)
        assertEquals(60 to 0, plan.minutes(PrayerKind.Fajr) to plan.minutes(PrayerKind.Asr))
        assertFalse(plan.isUsual)
        assertTrue(plan.reset().isUsual)
        assertTrue(SalahAlertPlan().with(PrayerKind.Maghrib, 5).isUsual)
    }
}
