package com.mujassir.daura.widgets

import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.mujassir.daura.core.data.json.key
import com.mujassir.daura.core.data.people.Child
import com.mujassir.daura.core.data.people.FamilyRole
import com.mujassir.daura.core.data.people.Profile
import com.mujassir.daura.core.data.people.Stage
import com.mujassir.daura.core.data.people.Who
import com.mujassir.daura.core.data.place.Place
import com.mujassir.daura.core.data.prayer.PrayerHistory
import com.mujassir.daura.core.data.prayer.PrayerKind
import com.mujassir.daura.core.data.prayer.PrayerTimes
import com.mujassir.daura.core.data.reading.QuranPlayback
import com.mujassir.daura.core.content.prayer.LearnDuas
import com.mujassir.daura.core.data.reading.DailyVerse
import com.mujassir.daura.core.data.settings.SupportLanguage
import java.io.File
import java.time.Instant
import kotlinx.serialization.json.Json
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContentTest {
    private val lahore = Place(31.55, 74.34, "Lahore")
    private val zone = ZoneId.of("Asia/Karachi")
    private val day = LocalDate.of(2026, 12, 22)
    private fun at(hour: Int, minute: Int = 0, on: LocalDate = day, zone: ZoneId = this.zone) = on.atTime(LocalTime.of(hour, minute)).atZone(zone).toInstant()
    private fun clock(zone: ZoneId) = { at: Instant -> at.atZone(zone).toLocalTime().withSecond(0).toString() }
    private fun prayer(now: Instant, place: Place = lahore, zone: ZoneId = this.zone) = PrayerView.of(now, place, zone, clock(zone))
    private fun time(kind: PrayerKind, on: LocalDate = day) = PrayerTimes.on(on, lahore, zone).first { it.kind == kind }.at

    // Prayer times

    @Test fun `Fajr ends with sunrise, which is not one of the five`() {
        val before = prayer(time(PrayerKind.Sunrise).minusSeconds(60))
        assertEquals(PrayerKind.Fajr to PrayerKind.Sunrise, before.from to before.kind)
        assertEquals(listOf(PrayerKind.Dhuhr, PrayerKind.Asr, PrayerKind.Maghrib), before.others.map { it.kind })
        val view = prayer(time(PrayerKind.Sunrise))
        assertEquals(PrayerKind.Sunrise to PrayerKind.Dhuhr, view.from to view.kind)
        assertEquals(listOf(PrayerKind.Asr, PrayerKind.Maghrib, PrayerKind.Isha), view.others.map { it.kind })
    }

    @Test fun `at its very second a prayer is no longer the next`() {
        val asr = time(PrayerKind.Asr)
        assertEquals(PrayerKind.Asr, prayer(asr.minusSeconds(1)).kind)
        assertEquals(PrayerKind.Maghrib, prayer(asr).kind)
    }

    @Test fun `both dates are those of the calendar day`() {
        assertEquals("13 Rajab" to "2026-12-22", prayer(at(23, 59)).let { it.hijri to it.day })
        assertEquals("14 Rajab" to "2026-12-23", prayer(at(0, on = day.plusDays(1))).let { it.hijri to it.day })
    }

    @Test fun `after Isha Fajr is next`() {
        val view = prayer(at(23))
        assertEquals(PrayerKind.Isha, view.from)
        assertEquals(PrayerKind.Fajr, view.kind)
        assertEquals(time(PrayerKind.Fajr, day.plusDays(1)), view.at)
        assertEquals(listOf(PrayerKind.Dhuhr, PrayerKind.Asr, PrayerKind.Maghrib), view.others.map { it.kind })
    }

    @Test fun `before Fajr the others are today's`() {
        val view = prayer(at(1))
        assertEquals(time(PrayerKind.Fajr), view.at)
        assertEquals(clock(zone)(time(PrayerKind.Dhuhr)), view.others.first().time)
    }

    @Test fun `an Isha after midnight keeps the others of its own day`() {
        val oslo = Place(59.91, 10.75, "Oslo")
        val zone = ZoneId.of("Europe/Oslo")
        val june = LocalDate.of(2026, 6, 21)
        val view = prayer(at(0, 2, june, zone), oslo, zone)
        assertEquals(PrayerKind.Isha, view.kind)
        assertEquals(PrayerTimes.on(june.minusDays(1), oslo, zone).filter { it.kind in listOf(PrayerKind.Fajr, PrayerKind.Dhuhr, PrayerKind.Asr) }.map { clock(zone)(it.at) }, view.others.map { it.time })
    }

    @Test fun `there are always three others, and never the two of the bar`() {
        for (kind in PrayerKind.entries) prayer(time(kind)).let { view ->
            assertEquals("$kind", 3, view.others.map { it.kind }.toSet().minus(setOf(view.from, view.kind)).size)
            assertEquals(3, view.others.size)
        }
    }

    @Test fun `with Urdu the Hijri date is in it`() {
        val view = PrayerView.of(at(14), lahore, zone, clock(zone), language = SupportLanguage.Urdu)
        assertEquals("۱۳ رجب", view.hijri)
        assertTrue(view.isUrdu && !prayer(at(14)).isUrdu)
    }

    // The bar

    @Test fun `the bar goes from nothing to nearly full in steps, and each has its alarm`() {
        for (kind in PrayerKind.entries) {
            val start = time(kind)
            val span = PrayerTimes.span(start, lahore, zone)
            assertEquals(0f, prayer(start).progress)
            var now = start
            var last = -1f
            var count = 0
            while (now < span.to.at) {
                val view = prayer(now)
                assertEquals(kind, view.from)
                assertTrue(view.progress > last && view.progress <= span.progress(now))
                last = view.progress
                // Nothing changes before the alarm.
                val next = Bar.next(span, now)
                assertEquals(view.progress, prayer(next.minusSeconds(1)).progress)
                assertTrue(java.time.Duration.between(now, next).toMinutes() <= 20)
                now = next
                count++
            }
            assertEquals(span.to.at, now)
            assertTrue("$count steps from $kind", count in 10..42)
            assertTrue(last > 0.9f)
        }
    }

    @Test fun `the alarm of the bar also comes at midnight`() {
        assertEquals(at(0, on = day.plusDays(1)), next(at(23, 59), Turns.Steps))
        assertEquals(Bar.next(PrayerTimes.span(at(14), lahore, zone), at(14)), next(at(14), Turns.Prayers, Turns.Steps))
    }

    // When they change

    private fun next(now: Instant, vararg turns: Turns) = Turns.next(turns.toList(), now, lahore, zone)

    @Test fun `the alarm is for the next prayer or midnight, whichever is first`() {
        assertEquals(time(PrayerKind.Asr), next(at(14), Turns.Prayers, Turns.Days))
        assertEquals(at(0, on = day.plusDays(1)), next(at(22), Turns.Prayers))
        assertEquals(time(PrayerKind.Fajr), next(at(0), Turns.Prayers))
    }

    @Test fun `each moment leads to a later one`() {
        var now = at(0)
        val moments = generateSequence { next(now, Turns.Prayers)!!.also { assertTrue(it > now); now = it } }.take(12).toList()
        // Five prayers and a midnight on each of two days.
        assertEquals(at(0, on = day.plusDays(2)), moments.last())
    }

    @Test fun `the verse needs only midnight, and the Qibla nothing`() {
        assertEquals(at(0, on = day.plusDays(1)), next(at(14), Turns.Days, Turns.Never))
        assertNull(next(at(14), Turns.Never))
        assertNull(next(at(14)))
    }

    @Test fun `midnight is the start of the day also where the clocks change at midnight`() {
        val beirut = ZoneId.of("Asia/Beirut")
        val eve = LocalDate.of(2026, 3, 28)
        val midnight = Turns.next(listOf(Turns.Days), at(22, on = eve, zone = beirut), Place(33.89, 35.5, "Beirut"), beirut)!!
        assertEquals(eve.plusDays(1), midnight.atZone(beirut).toLocalDate())
        assertEquals(eve, midnight.minusSeconds(1).atZone(beirut).toLocalDate())
    }

    // Tracker

    private val full = PrayerKind.daily.map { it.key }
    private fun tracker(now: Instant, days: Map<LocalDate, List<String>>) = TrackerView.of(now, lahore, zone, "myself", PrayerHistory(days), clock(zone))

    @Test fun `half past midnight still tracks yesterday, all open`() {
        val view = tracker(at(0, 30), mapOf(day.minusDays(1) to full - "isha", day.minusDays(2) to full))
        assertEquals(day.minusDays(1), view.day)
        assertTrue(view.isLastNight)
        assertEquals("4 of 5 prayed", view.status)
        assertEquals("1 day streak", view.streakText)
        assertTrue(view.ticks.all(view::canTap))
        assertTrue(SalahTrackerWidget.spoken(view).contains("until Fajr"))
    }

    @Test fun `a prayer opens at its time, and a tick can always be taken back`() {
        val before = tracker(time(PrayerKind.Asr).minusSeconds(60), mapOf(day to listOf("fajr", "isha")))
        assertEquals(listOf("Prayed", "Not ticked", "Not time yet", "Not time yet", "Prayed"), before.ticks.map { it.state })
        assertEquals(listOf(true, true, false, false, true), before.ticks.map(before::canTap))
        assertTrue(tracker(time(PrayerKind.Asr), emptyMap()).ticks[2].isOpen)
    }

    @Test fun `the fifth tick adds today to the streak`() {
        val past = mapOf(day.minusDays(1) to full, day.minusDays(2) to listOf("excused"), day.minusDays(3) to full)
        assertEquals(2, tracker(at(23), past + (day to full.take(3))).streak)
        val done = tracker(at(23), past + (day to full))
        assertEquals("All five prayed", done.status)
        assertEquals("3 days streak", done.streakText)
    }

    @Test fun `an excused day has nothing to tap`() {
        val view = tracker(at(23), mapOf(day to listOf("fajr", "excused")))
        assertEquals("Excused today", view.status)
        assertTrue(view.ticks.none(view::canTap))
    }

    // Qur'an

    @Test fun `the player goes before the reading place`() {
        val place = ReadingText("15, 1", "15-Line Mushaf", "Page 293 · Al-Kahf 18:10")
        fun view(status: QuranPlayback.Status, reading: ReadingText? = place) = QuranView.of(QuranPlayback.Now(status, "Al-Mulk · Ayah 3", "A reciter"), reading)
        assertEquals(QuranView("15-Line Mushaf", "Page 293 · Al-Kahf 18:10", "A reciter", isOn = false, canPause = false), view(QuranPlayback.Status.Idle))
        assertEquals("Read the Qur'an", view(QuranPlayback.Status.Idle, null).label)
        assertEquals(QuranView("Now Playing", "Al-Mulk · Ayah 3", "A reciter", isOn = true, canPause = true), view(QuranPlayback.Status.Playing))
        assertEquals("Paused", view(QuranPlayback.Status.Paused).label)
        assertFalse(view(QuranPlayback.Status.Paused).canPause)
    }

    // Whose they are

    private val ali = Child(name = "Ali", stages = listOf(Stage.Nazra))
    private val shared = Who(all = listOf(ali), sharing = true, locked = true, profile = Profile.Choosing)

    @Test fun `nothing personal while the profile screen waits`() {
        assertNull(WidgetPerson.of(shared, isOpened = true, lastChild = ""))
        // Also when a child used it before: somebody chose to leave that profile.
        assertNull(WidgetPerson.of(shared, isOpened = true, lastChild = ali.id.key))
        // Myself behind the lock is not remembered.
        assertNull(WidgetPerson.of(shared, isOpened = false, lastChild = ""))
    }

    @Test fun `a process started for a widget stays with the child`() {
        val person = WidgetPerson.of(shared, isOpened = false, lastChild = ali.id.key)
        assertEquals(WidgetPerson(ali.id.key), person)
        assertEquals(person, WidgetPerson.of(shared.copy(locked = false, profile = Profile.Myself), isOpened = false, lastChild = ali.id.key))
        // Removed, moved to a phone of their own, or sharing was turned off.
        assertNull(WidgetPerson.of(shared.copy(all = listOf(Child(name = "Sara"))), isOpened = false, lastChild = ali.id.key))
        assertNull(WidgetPerson.of(shared.copy(all = listOf(ali, Child(name = "Sara")), away = setOf(ali.id)), isOpened = false, lastChild = ali.id.key))
        assertEquals("myself", WidgetPerson.of(shared.copy(sharing = false), isOpened = false, lastChild = ali.id.key)?.person)
    }

    @Test fun `each person has their own, and a visit changes nothing`() {
        val child = shared.copy(profile = Profile.OfChild(ali.id))
        assertEquals(WidgetPerson(ali.id.key), WidgetPerson.of(child, true, ""))
        assertEquals(WidgetPerson(ali.id.key), WidgetPerson.of(child.copy(visiting = true), true, ""))
        assertEquals(WidgetPerson("myself"), WidgetPerson.of(shared.copy(profile = Profile.Myself), true, ""))
        val own = Who(all = listOf(ali), role = FamilyRole.OwnDevice(ali.id))
        assertEquals(ali.id.key, WidgetPerson.of(own, false, "")?.person)
        assertEquals(ali.id.key, WidgetPerson.lastChild(child))
        assertEquals("", WidgetPerson.lastChild(shared))
        assertEquals("", WidgetPerson.lastChild(own))
    }

    // The verse and the hadith

    @Test fun `the hadith of the picker is the app's own, and each says where to share it`() {
        val file = generateSequence(File("").absoluteFile) { it.parentFile }.map { File(it, "ios/Daura/Resources/learn-hadith.json") }.first { it.exists() }
        val hadith = Json { ignoreUnknownKeys = true }.decodeFromString(LearnDuas.serializer(), file.readText()).dua("best-of-you")!!
        assertEquals(DailyView.of(hadith, LocalDate.ofEpochDay(0), "indopak"), Samples.hadith)
        assertEquals("share-hadith?day=0", Samples.hadith.link)
        assertEquals("share-verse?day=${day.toEpochDay()}", DailyView.of(DailyVerse.on(day), day, "indopak").link)
    }

    // The rest

    @Test fun `the Qibla from Lahore and Makkah's north`() {
        assertEquals("260° W", QiblaView.of(lahore).text)
        assertEquals("180° S", QiblaView.of(Place(30.0, 39.826206, "North")).text)
        assertEquals("0° N", QiblaView.of(Place(10.0, 39.826207, "South")).text)
    }

    @Test fun `what looks the same has the same mark in every process`() {
        val view = Shown.Of(prayer(at(14)))
        assertEquals(view.toString(), Shown.Of(prayer(at(13, 59))).toString())
        assertNotEquals(view.toString(), Shown.Of(prayer(at(16))).toString())
        assertFalse(view.toString().contains('@'))
        assertEquals("SetUp", Shown.SetUp.toString())
    }

    @Test fun `every size has a layout that fits, and a wide tracker always has its ticks`() {
        fun size(width: Int, height: Int) = DpSize(width.dp, height.dp)
        assertEquals(PrayerForm.Line, PrayerForm.of(size(160, 80)))
        assertEquals(PrayerForm.Low, PrayerForm.of(size(110, 110)))
        assertEquals(PrayerForm.Small, PrayerForm.of(size(165, 185)))
        assertEquals(PrayerForm.Strip, PrayerForm.of(size(250, 110)))
        assertEquals(PrayerForm.Wide, PrayerForm.of(size(340, 185)))
        assertEquals(PrayerForm.Large, PrayerForm.of(size(340, 380)))
        assertEquals(PrayerForm.Tall, PrayerForm.of(size(165, 380)))
        assertEquals(TrackerForm.Small, TrackerForm.of(size(165, 185)))
        assertEquals(TrackerForm.Row, TrackerForm.of(size(340, 185)))
        assertEquals(TrackerForm.Large, TrackerForm.of(size(340, 380)))
        assertEquals(TrackerForm.Marks, TrackerForm.of(roomOf(size(340, 185), 2f), size(340, 185)))
    }
}
