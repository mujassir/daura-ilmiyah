package com.mujassir.daura.feature.prayer

import android.app.Application
import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mujassir.daura.core.data.db.DauraDatabase
import com.mujassir.daura.core.data.db.DocWriter
import com.mujassir.daura.core.data.people.FamilyRole
import com.mujassir.daura.core.data.people.People
import com.mujassir.daura.core.data.people.Who
import com.mujassir.daura.core.data.place.PlaceStore
import com.mujassir.daura.core.data.prayer.Azkar
import com.mujassir.daura.core.data.prayer.PrayerDay
import com.mujassir.daura.core.data.prayer.PrayerKind
import com.mujassir.daura.core.data.prayer.TasbeehItem
import com.mujassir.daura.core.data.prayer.TasbeehLog
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.design.DauraTheme
import com.mujassir.daura.core.design.Routes
import java.io.File
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h891dp-420dpi")
class TasbeehScreenTest {
    @get:Rule val compose = createComposeRule()
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val settings = AppSettings(PreferenceDataStoreFactory.create { File(context.cacheDir, "settings-${System.nanoTime()}.preferences_pb") }, scope)
    private val db = Room.inMemoryDatabaseBuilder(context, DauraDatabase::class.java).build()
    private val people = People(db.docs(), DocWriter(db.docs(), scope), settings, db.prayers(), scope)
    private val places = PlaceStore(context, settings, scope)
    private val log = TasbeehLog(db.prayers(), settings)
    private val model = TasbeehViewModel(people, log, places, scope)
    private val today by lazy { runBlocking { PrayerDay.at(Instant.now(), places.current()).day } }

    private val opened = mutableListOf<Any>()

    @Before fun start() = people.start(FamilyRole.None, emptySet(), null)

    private fun show(dark: Boolean = false, fontScale: Float = 1f) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) { DauraTheme(dark) { Surface { TasbeehScreen({}, opened::add, model) } } }
    }
    private fun wait(text: String) = compose.waitUntil(20_000) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)); compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private fun waitNode(name: String, state: String) = compose.waitUntil(20_000) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
        compose.onAllNodes(hasContentDescription(name) and hasStateDescription(state)).fetchSemanticsNodes().isNotEmpty()
    }
    private fun tick(item: TasbeehItem, daysAgo: Long = 0) = runBlocking { log.toggle(Who.MYSELF, item, today.minusDays(daysAgo)) }
    private fun tap(name: String) = compose.onNodeWithContentDescription(name).performScrollTo().performClick()
    private fun save(name: String) {
        val folder = System.getenv("DAURA_PAGES") ?: return
        repeat(4) { compose.waitForIdle(); Thread.sleep(150); shadowOf(Looper.getMainLooper()).idle() }
        File(folder, "tasbeeh-$name.png").outputStream().use { compose.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    @Test fun `ticking an earlier day, and seeing it in the week`() {
        show()
        wait("0 of 5")
        tap("Previous day")
        for (kind in PrayerKind.daily) tap("After ${kind.title}")
        wait("5 of 5")
        tap("After Asr")
        wait("4 of 5")
        waitNode("After Asr", "Not ticked")
        save("light")
        compose.onNodeWithText("Week").performClick()
        wait("Tap a day to open it")
        compose.onNodeWithContentDescription("4 of 5 salah", substring = true).assertExists()
        save("week")
        compose.onNodeWithContentDescription("4 of 5 salah", substring = true).performClick()
        waitNode("After Asr", "Not ticked")
        // The switch goes back to today.
        compose.onNodeWithText("Week").performClick()
        compose.onNodeWithText("Day").performClick()
        wait("0 of 5")
        compose.onNodeWithContentDescription("Next day").assertIsNotEnabled()
    }

    @Test fun `a once-a-day dhikr is ticked in the day and in the week`() {
        show(dark = true)
        wait("Once a day")
        val row = "Astaghfirullāh, I ask Allah for forgiveness, 100 times"
        // The name and the Arabic share one line.
        compose.onNodeWithContentDescription(row).performScrollTo().assertHeightIsAtLeast(64.dp)
        assertTrue(compose.onNodeWithContentDescription(row).getUnclippedBoundsInRoot().height < 100.dp)
        tap(row)
        waitNode(row, "Ticked")
        save("dark")
        compose.onNodeWithText("Week").performClick()
        val ticked = hasContentDescription("Astaghfirullāh, ", substring = true) and hasStateDescription("Ticked")
        compose.onNode(ticked).performScrollTo().performClick()
        compose.waitUntil(20_000) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)); compose.onAllNodes(ticked).fetchSemanticsNodes().isEmpty() }
        save("dark-week")
    }

    @Test fun `the morning and evening azkar`() {
        tick(TasbeehItem.Dua(Azkar.Morning, "protection"), daysAgo = 1)
        show()
        wait("Morning azkar")
        compose.onNodeWithText("0 of 7").performScrollTo().assertExists()
        tap("Previous day")
        wait("1 of 7")
        compose.onNodeWithText("Evening azkar").performScrollTo().performClick()
        assertEquals(Routes.Azkar(isEvening = true, "${today.minusDays(1)}"), opened.last())
        compose.onNodeWithText("Week").performScrollTo().performClick()
        compose.onNodeWithContentDescription("1 of 7", substring = true).performScrollTo().performClick()
        assertEquals(Routes.Azkar(isEvening = false, "${today.minusDays(1)}"), opened.last())
        save("azkar-week")
    }

    @Test fun `two weeks in all`() {
        tick(TasbeehItem.AfterSalah(PrayerKind.Fajr), daysAgo = 13)
        show()
        wait("Once a day")
        repeat(13) { tap("Previous day") }
        wait("1 of 5")
        compose.onNodeWithContentDescription("Previous day").assertIsNotEnabled()
        compose.onNodeWithText("Week").performClick()
        tap("Previous week")
        compose.onNodeWithContentDescription("1 of 5 salah", substring = true).assertExists()
        compose.onNodeWithContentDescription("Previous week").assertIsNotEnabled()
    }

    @Test fun `with large text`() {
        for (kind in listOf(PrayerKind.Fajr, PrayerKind.Dhuhr)) tick(TasbeehItem.AfterSalah(kind), daysAgo = 1)
        show(fontScale = 2f)
        wait("After each salah")
        save("large")
        compose.onNodeWithText("Week").performClick()
        wait("Tap a day to open it")
        save("large-week")
    }

    @Test @Config(qualifiers = "w1000dp-h800dp-240dpi") fun `on a tablet`() {
        show()
        wait("Once a day")
        save("tablet")
        compose.onNodeWithText("Week").performClick()
        wait("Tap a day to open it")
        save("tablet-week")
    }

    @Test fun `the words on Today`() {
        assertEquals("Nothing ticked yet today", summary(0, 0))
        assertEquals("2 of 5 salah", summary(2, 0))
        assertEquals("0 of 5 salah · 1 of 3 daily", summary(0, 1))
        assertEquals("0 of 5 salah · 4 azkar", summary(0, 0, 4))
    }
}
