package com.mujassir.daura.feature.prayer

import android.app.Application
import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.Density
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.mujassir.daura.core.data.db.DauraDatabase
import com.mujassir.daura.core.data.db.DocWriter
import com.mujassir.daura.core.data.people.FamilyRole
import com.mujassir.daura.core.data.people.People
import com.mujassir.daura.core.data.people.Who
import com.mujassir.daura.core.data.place.PlaceStore
import com.mujassir.daura.core.data.prayer.Dhikr
import com.mujassir.daura.core.data.prayer.PrayerDay
import com.mujassir.daura.core.data.prayer.TasbeehLog
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.design.DauraTheme
import java.io.File
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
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

    @Before fun start() = people.start(FamilyRole.None, emptySet(), null)

    private fun show(dark: Boolean = false, fontScale: Float = 1f) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) { DauraTheme(dark) { Surface { TasbeehScreen({}, model) } } }
    }
    private fun wait(text: String) = compose.waitUntil(20_000) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50)); compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }
    private fun add(times: Int, daysAgo: Long = 0) = runBlocking { repeat(times) { log.add(Who.MYSELF, today.minusDays(daysAgo)) } }
    private fun save(name: String) {
        val folder = System.getenv("DAURA_PAGES") ?: return
        repeat(4) { compose.waitForIdle(); Thread.sleep(150); shadowOf(Looper.getMainLooper()).idle() }
        File(folder, "tasbeeh-$name.png").outputStream().use { compose.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    @Test fun `counting, going on, taking back and starting again`() {
        add(32)
        show()
        wait("32 counted today")
        save("light")
        compose.onNodeWithContentDescription("Count Subḥānallāh").performScrollTo().performClick()
        wait("All praise is for Allah")
        wait("33 counted today")
        compose.onNodeWithContentDescription("Count Alḥamdulillāh").performClick()
        wait("34 counted today")
        compose.onNodeWithText("Undo").performScrollTo().performClick()
        wait("33 counted today")
        compose.onNode(hasScrollToNodeAction()).performScrollToNode(hasText("Free Counter"))
        compose.onNodeWithText("Free Counter").performClick()
        wait("Count anything, with no target.")
        compose.onNodeWithText("Reset").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Count Free Counter").performScrollTo().performClick()
        wait("34 counted today")
        compose.onNodeWithText("Reset").performScrollTo().performClick()
        wait("Today's count of 1 goes back to 0.")
        compose.onAllNodesWithText("Reset")[1].performClick()
        wait("33 counted today")
    }

    @Test fun `every quick tap counts`() {
        runBlocking { log.choose(Who.MYSELF, Dhikr.Free) }
        show()
        wait("0 counted today")
        repeat(60) { compose.onNodeWithContentDescription("Count Free Counter").performClick() }
        wait("60 counted today")
        assertEquals(60, model.state.value?.count)
    }

    @Test fun `earlier days`() {
        add(33, daysAgo = 1)
        add(5)
        show(dark = true)
        wait("5 counted today")
        save("dark")
        compose.onNodeWithContentDescription("Earlier days").performClick()
        wait("Last two weeks")
        wait("Alḥamdulillāh 5")
        wait("Subḥānallāh 33")
        save("earlier")
        compose.onNodeWithContentDescription("Back").performClick()
        wait("5 counted today")
    }

    @Test fun `long words with large text`() {
        runBlocking { log.choose(Who.MYSELF, Dhikr.Tahlil) }
        add(150)
        show(fontScale = 2f)
        wait("There is no god but Allah alone")
        save("large")
        compose.onNodeWithText("150 counted today").performScrollTo()
        save("large-end")
    }
}
