package com.mujassir.daura.feature.prayer

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mujassir.daura.core.data.db.DauraDatabase
import com.mujassir.daura.core.data.db.DocWriter
import com.mujassir.daura.core.data.people.FamilyRole
import com.mujassir.daura.core.data.people.People
import com.mujassir.daura.core.data.place.PlaceStore
import com.mujassir.daura.core.data.prayer.PrayerKind
import com.mujassir.daura.core.data.prayer.PrayerLog
import com.mujassir.daura.core.data.prayer.PrayerTimes
import com.mujassir.daura.core.data.prayer.SalahAlertPlan
import com.mujassir.daura.core.data.prayer.SalahAlertPlan.Moment
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.Settings
import com.mujassir.daura.core.design.DauraTheme
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowAlarmManager

/** What shows and what is planned, moment by moment, with the oldest Android and a new one. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h891dp-420dpi")
class SalahAlertTest {
    @get:Rule val compose = createComposeRule()
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val settings = AppSettings(PreferenceDataStoreFactory.create { File(context.cacheDir, "settings-${System.nanoTime()}.preferences_pb") }, scope)
    private val db = Room.inMemoryDatabaseBuilder(context, DauraDatabase::class.java).build()
    private val people = People(db.docs(), DocWriter(db.docs(), scope), settings, db.prayers(), scope)
    private val places = PlaceStore(context, settings, scope)
    private val log = PrayerLog(db.prayers(), places)
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
    private val day = LocalDate.now()
    private val times by lazy { PrayerTimes.reminders(day.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant(), runBlocking { places.current() }) }
    private val dhuhr by lazy { times.first { it.kind == PrayerKind.Dhuhr && it.at.atZone(ZoneId.systemDefault()).toLocalDate() == day }.at }
    private lateinit var reminders: Reminders

    @Before fun start() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        settings[Settings.placeLat] = 21.42
        settings[Settings.placeLng] = 39.83
        settings[Settings.placeName] = "Makkah"
        people.start(FamilyRole.None, emptySet(), null)
        reminders = make(SalahAlertPlan())
    }

    /** As after a new start of the app. */
    private fun make(plan: SalahAlertPlan? = null): Reminders {
        plan?.save(settings)
        settings[Settings.azan] = true
        return Reminders(context, settings, places, people, log, scope).also { it.refresh() }
    }
    private fun at(minutes: Long, seconds: Long = 0) = runBlocking { reminders.renew(dhuhr.plusSeconds(minutes * 60 + seconds)) }
    private val shown: Notification? get() = manager.activeNotifications.singleOrNull()?.notification
    private val Notification.title get() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()
    private val Notification.text get() = extras.getCharSequence(Notification.EXTRA_TEXT).toString()
    private val Notification.isLoud get() = flags and Notification.FLAG_ONLY_ALERT_ONCE == 0 && groupAlertBehavior == Notification.GROUP_ALERT_ALL
    private val Notification.isBar get() = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
    /** The alarms by what they do, in minutes from the salah time. */
    private fun planned(action: String) = alarms.scheduledAlarms.filter { shadowOf(it.operation).savedIntent.action == action }.map { (it.triggerAtMs - dhuhr.toEpochMilli()) / 60_000 }

    @Test fun `from the salah time to iqamah, one notification that changes`() {
        at(-1)
        assertNull(shown)
        assertEquals(listOf(0L), planned(ReminderReceiver.DUE))
        assertEquals(emptyList<Long>(), planned(ReminderReceiver.TICK))

        at(0, 1)
        shown!!.let { assertEquals("Dhuhr", it.title); assertTrue(it.isBar && it.isLoud); assertEquals(dhuhr.plusSeconds(900).toEpochMilli(), it.`when`) }
        assertTrue(shown!!.text, shown!!.text.startsWith("It is time for Dhuhr. Iqamah is at "))
        assertEquals(listOf(15L), planned(ReminderReceiver.DUE))
        assertEquals(listOf(1L), planned(ReminderReceiver.TICK))

        at(7)
        assertTrue(shown!!.isBar && !shown!!.isLoud)
        assertEquals(7, shown!!.extras.getInt(Notification.EXTRA_PROGRESS))
        assertEquals(listOf(8L), planned(ReminderReceiver.TICK))

        at(15)
        shown!!.let { assertEquals("Dhuhr iqamah", it.title); assertTrue(it.isLoud && !it.isBar); assertEquals("Prayed", it.actions.single().title) }
        assertEquals(emptyList<Long>(), planned(ReminderReceiver.TICK))
        assertEquals(1, planned(ReminderReceiver.DUE).size)
        // Nothing more is said about it, and it stays until it is read.
        at(20)
        assertEquals("Dhuhr iqamah", shown!!.title)
    }

    @Test @Config(sdk = [29]) fun `on the oldest Android too`() {
        at(-1); at(0)
        assertTrue(shown!!.isBar && shown!!.isLoud)
        assertEquals(15, shown!!.extras.getInt(Notification.EXTRA_PROGRESS_MAX))
        // It has to stay possible to swipe it away.
        assertEquals(0, shown!!.flags and Notification.FLAG_ONGOING_EVENT)
        at(15)
        assertEquals("Dhuhr iqamah", shown!!.title)
    }

    @Test fun `Android 16 shows it as a live update`() {
        at(-1); at(0)
        assertEquals("android.app.Notification\$ProgressStyle", shown!!.extras.getString(Notification.EXTRA_TEMPLATE))
        assertTrue(shown!!.flags and Notification.FLAG_ONGOING_EVENT != 0)
        assertTrue(shown!!.extras.getBoolean("android.requestPromotedOngoing"))
    }

    @Test fun `it comes back silently after an update in the middle`() {
        at(-1); at(0)
        manager.cancelAll() // Android does this when it installs the new version
        reminders = make()
        at(4)
        assertTrue(shown!!.isBar && !shown!!.isLoud)
        // Also in the same minute.
        manager.cancelAll()
        at(4, 5)
        assertNotNull(shown)
    }

    @Test fun `swiped away it stays away, and iqamah still comes`() {
        at(-1); at(0)
        manager.cancelAll()
        reminders.swiped(dhuhr.toEpochMilli())
        at(5)
        assertNull(shown)
        assertEquals(emptyList<Long>(), planned(ReminderReceiver.TICK))
        at(15)
        assertEquals("Dhuhr iqamah", shown!!.title)
    }

    @Test fun `iqamah only starts the bar without a sound`() {
        reminders = make(SalahAlertPlan(Moment.Iqamah))
        at(-1); at(0)
        assertTrue(shown!!.isBar && !shown!!.isLoud)
        at(15)
        assertTrue(shown!!.isLoud)
    }

    @Test fun `without the bar there are two alerts in words`() {
        reminders = make(SalahAlertPlan(progress = false))
        at(-1); at(0)
        assertFalse(shown!!.isBar)
        assertTrue(shown!!.text, shown!!.text.endsWith(", in 15 minutes."))
        at(5)
        assertFalse(shown!!.isBar)
        at(15)
        assertEquals("Dhuhr iqamah", shown!!.title)
    }

    @Test fun `someone who had reminders before keeps one alert`() {
        settings[Settings.azan] = true
        listOf("salah-alert.at").forEach { settings.remove(com.mujassir.daura.core.data.settings.setting(it, "")) }
        reminders = make()
        assertEquals(Moment.Salah, reminders.plan.value.moment)
        at(-1); at(0)
        assertEquals("It is time for Dhuhr.", shown!!.text)
        assertFalse(shown!!.isBar)
    }

    @Test fun `a phone that was off says only what still matters`() {
        at(-1); at(16)
        assertEquals("Dhuhr iqamah", shown!!.title)
        manager.cancelAll()
        reminders = make()
        at(-1); at(12)
        assertTrue("the bar, and no late alert", shown!!.isBar && !shown!!.isLoud)
        manager.cancelAll()
        at(-1); at(40)
        assertNull(shown)
    }

    @Test fun `turned off or changed in the middle, the bar goes`() {
        at(-1); at(3)
        reminders = make(SalahAlertPlan().with(PrayerKind.Dhuhr, 0))
        at(4)
        assertNull(shown)
        reminders = make(SalahAlertPlan())
        at(5)
        assertNotNull(shown)
        settings[Settings.azan] = false
        at(6)
        assertNull(shown)
        assertEquals(emptyList<Long>(), planned(ReminderReceiver.DUE) + planned(ReminderReceiver.TICK))
    }

    @Test fun `Prayed ticks the tracker, and never takes a tick back`() = runBlocking {
        val yesterday = Instant.now().minusSeconds(86_400)
        val prayer = PrayerTimes.reminders(yesterday, places.current()).last { it.at < yesterday }
        repeat(2) { reminders.prayed(prayer.kind, prayer.at) }
        val history = log.history("myself").first()
        val zone = ZoneId.systemDefault()
        val on = prayer.at.atZone(zone).toLocalDate()
        assertTrue(history.isPrayed(prayer.kind, on) || history.isPrayed(prayer.kind, on.minusDays(1)))
    }

    private fun screen(name: String, dark: Boolean = false, fontScale: Float = 1f) {
        val place = runBlocking { places.current() }
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) { DauraTheme(dark) { Surface { SalahAlertScreen({}, place, reminders) } } }
        }
        shadowOf(Looper.getMainLooper()).idle()
        compose.waitForIdle()
        compose.onNodeWithText("Minutes after salah time").assertExists()
        System.getenv("DAURA_PAGES")?.let { folder ->
            File(folder, "alert-$name.png").outputStream().use { compose.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 90, it) }
        }
    }

    @Test fun `the screen on a phone`() {
        screen("phone")
        compose.onNodeWithContentDescription("Asr iqamah, 5 minutes later").performScrollTo().performClick()
        assertEquals(20, reminders.plan.value.minutes(PrayerKind.Asr))
        compose.onNodeWithText("+20").assertExists()
        compose.onNodeWithText("Reset to 15 min, Maghrib 5").performScrollTo().performClick()
        assertTrue(reminders.plan.value.isUsual)
        compose.onAllNodesWithText("Salah time").onFirst().performScrollTo().performClick()
        assertEquals(Moment.Salah, reminders.plan.value.moment)
        compose.onNodeWithContentDescription("Asr iqamah, 5 minutes later").assertIsNotEnabled()
        assertEquals(Moment.Salah, SalahAlertPlan.load(settings).moment)
    }
    @Test @Config(qualifiers = "w800dp-h1280dp-240dpi") fun `on a tablet`() = screen("tablet")
    @Test @Config(qualifiers = "w1280dp-h800dp-land-240dpi") fun `on a tablet on its side`() = screen("tablet-side")
    @Test @Config(qualifiers = "w320dp-h568dp-320dpi") fun `on a small phone`() = screen("small")
    @Test fun `dark with large text`() = screen("dark-large", dark = true, fontScale = 1.6f)
}
