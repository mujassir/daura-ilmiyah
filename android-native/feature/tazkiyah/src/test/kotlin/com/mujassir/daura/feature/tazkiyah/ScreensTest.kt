package com.mujassir.daura.feature.tazkiyah

import android.app.AlarmManager
import android.app.Application
import android.app.KeyguardManager
import android.app.NotificationManager
import android.graphics.Bitmap
import android.os.Looper
import android.Manifest
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.mujassir.daura.core.content.ContentFiles
import com.mujassir.daura.core.content.hadith.HadithLibrary
import com.mujassir.daura.core.content.prayer.SalahLanguage
import com.mujassir.daura.core.content.quran.QuranContent
import com.mujassir.daura.core.content.quran.TranslationTexts
import com.mujassir.daura.core.data.net.Downloader
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.data.settings.SupportLanguages
import com.mujassir.daura.core.design.DauraTheme
import java.io.File
import java.io.IOException
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
class ScreensTest {
    @get:Rule val compose = createComposeRule()
    private val context: Application = ApplicationProvider.getApplicationContext()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val http = OkHttpClient.Builder().addInterceptor { throw IOException("No internet") }.build()
    private val settings = AppSettings(PreferenceDataStoreFactory.create { File(context.cacheDir, "settings-${System.nanoTime()}.preferences_pb") }, scope)
    private val files = ContentFiles(context)
    private val quran = QuranContent(files, scope)
    private val file = File(context.noBackupFilesDir, "Tazkiyah/record.json").apply { delete() }
    private val store = TazkiyahStore(context, settings, scope)
    private val reminders = ReviewReminders(context, settings, store, scope)
    private val books = TazkiyahBooks(files).also { runBlocking { it.book() } }
    private val model = TazkiyahModel(books, store, reminders, HadithLibrary(context, Downloader(http), scope), quran, TranslationTexts(context, http, quran), settings, SupportLanguages(settings))
    private val today = LocalDate.now()
    private val opened = mutableListOf<Any>()

    private fun show(content: @Composable () -> Unit) = compose.setContent { DauraTheme { Surface { content() } } }
    private fun waitFor(what: () -> Boolean) = compose.waitUntil(10_000) { shadowOf(Looper.getMainLooper()).idle(); what() }
    private fun sees(text: String) = waitFor { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    private fun tap(text: String) { sees(text); compose.onAllNodesWithText(text).onFirst().performScrollTo().performClick(); compose.waitForIdle() }
    /** Reads the file itself: a second store would delete what the first is just writing (`AtomicFile.openRead`). */
    private fun kept(what: (TazkiyahRecord) -> Boolean) = waitFor { file.exists() && what(TazkiyahStore.json.decodeFromString(TazkiyahRecord.serializer(), file.readText())) }
    /** For looking at the pages: DAURA_PAGES is a folder for the pictures. */
    private fun save(name: String) {
        val folder = System.getenv("DAURA_PAGES") ?: return
        compose.waitForIdle()
        File(folder, "tazkiyah-$name.png").outputStream().use { compose.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    @Test fun `the first page explains itself, and then leads everywhere`() {
        show { TazkiyahScreen({}, { opened += it }, model) }
        sees("Begin")
        save("welcome")
        tap("Begin")
        sees("Daily review")
        save("home")
        tap("Look at yourself"); tap("Tongue"); tap("Good deeds")
        assertEquals(listOf(Pages.Questions, Pages.Category("tongue"), Pages.Deeds), opened)
    }

    @Test fun `the search finds in Roman Urdu`() {
        settings[TazkiyahModel.WELCOMED] = true
        show { TazkiyahScreen({}, { opened += it }, model) }
        sees("Daily review")
        compose.onNodeWithText("Backbiting, anger, salah…").performTextInput("gheebat")
        tap("Backbiting (gheebah)")
        assertEquals(Pages.Entry("TZ-012"), opened.last())
        save("search")
    }

    @Test fun `an entry has its evidence, and an answer is kept on the phone and can be taken back`() {
        show { EntryScreen("TZ-012", {}, { opened += it }, model) }
        sees("Al-Hujurat 49:12")
        save("entry")
        sees("Muslim 2589")
        tap("Applies to me")
        kept { it.answers["TZ-012"] == TazkiyahRecord.Answer.Applies }
        tap("Applies to me")
        kept { it.isEmpty }
    }

    @Test fun `a matter of creed has nothing to tick, and help comes first where it is needed`() {
        var id by mutableStateOf("TZ-001")
        show { EntryScreen(id, {}, { opened += it }, model) }
        sees("Shirk in worship")
        assertTrue(compose.onAllNodesWithText("Applies to me").fetchSemanticsNodes().isEmpty())
        save("creed")
        id = "TZ-038"
        sees("You matter")
        compose.onNodeWithText("You matter").assertIsDisplayed()
        assertTrue("no verdict", compose.onAllNodesWithText("Major sin").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("Applies to me").fetchSemanticsNodes().isEmpty())
        save("support")
    }

    @Test fun `the questions go on by themselves, and start where they stopped`() {
        show { QuestionsScreen({}, { opened += it }, model) }
        val all = books.now!!.assessed
        sees("1 of ${all.size}")
        save("question")
        tap("Does not apply")
        sees("2 of ${all.size}")
        tap("Applies to me")
        sees("Make a private plan")
        tap("Next")
        sees("3 of ${all.size}")
        assertEquals(2, store.state.value.record.answers.size)
    }

    @Test fun `a plan is started, filled and removed`() {
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        show { PlanScreen("TZ-012", {}, model) }
        tap("Start a Plan")
        tap("I slipped")
        sees("Do not despair of Allah’s mercy. Renew your repentance and begin again.")
        tap("Stop the sin")
        compose.onNodeWithContentDescription("Private note").performScrollTo().performTextInput("Leave the group chat")
        save("plan")
        tap("In 7 days")
        kept { it.plans["TZ-012"]?.run { note == "Leave the group chat" && steps == listOf("stop") && review == today.plusDays(7).toString() && days == mapOf(today.toString() to TazkiyahRecord.Mark.Slipped) } == true }
        tap("Remove Plan")
        tap("Remove Plan") // the row again, under the dialog
        compose.onAllNodesWithText("Remove Plan").let { it[it.fetchSemanticsNodes().size - 1] }.performClick()
        kept { it.isEmpty }
    }

    @Test fun `good deeds and the daily review are kept by day`() {
        var page by mutableStateOf(0)
        show { if (page == 0) DeedsScreen({}, model) else ReviewScreen({}, model) }
        tap("Read some Qur’an")
        save("deeds")
        compose.onNodeWithContentDescription("Day before").performScrollTo().performClick()
        tap("Ask Allah for forgiveness")
        kept { it.habits == mapOf(today.toString() to listOf("quran"), today.minusDays(1).toString() to listOf("istighfar")) }
        page = 1
        sees("What went well?")
        compose.onNodeWithContentDescription("What went well?").performScrollTo().performTextInput("I was patient")
        save("review")
        kept { it.reviews[today.toString()] == mapOf("well" to "I was patient") }
    }

    @Test fun `in Urdu`() {
        model.choose(SalahLanguage.Urdu)
        show { EntryScreen("TZ-012", {}, { opened += it }, model) }
        sees("Al-Hujurat 49:12")
        save("entry-urdu")
    }

    @Test @Config(qualifiers = "w1280dp-h800dp-land-night-240dpi")
    fun `on a dark tablet`() {
        settings[TazkiyahModel.WELCOMED] = true
        show { TazkiyahScreen({}, { opened += it }, model) }
        sees("Daily review")
        save("home-tablet")
    }

    @Test fun `the settings delete everything`() {
        runBlocking { store.open() }
        store.change { it.answer("TZ-012", TazkiyahRecord.Answer.No) }
        reminders.choose(ReviewReminders.Choice(ReviewReminders.Often.Daily))
        waitFor { file.exists() }
        show { TazkiyahSettingsScreen({}, model) }
        sees("Every Friday")
        save("settings")
        tap("Delete Everything")
        compose.onAllNodesWithText("Delete Everything").let { it[it.fetchSemanticsNodes().size - 1] }.performClick()
        waitFor { !file.exists() && store.state.value.record.isEmpty && reminders.choice.value == ReviewReminders.Choice() }
        waitFor { shadowOf(context.getSystemService(AlarmManager::class.java)).scheduledAlarms.isEmpty() }
    }

    @Test fun `behind the lock nothing shows, until it is opened`() {
        shadowOf(context.getSystemService(KeyguardManager::class.java)).setIsDeviceSecure(true)
        runBlocking { store.open() }
        store.change { it.start("TZ-012", today) }
        settings[TazkiyahModel.WELCOMED] = true
        store.useLock(true)
        show { TazkiyahScreen({}, { opened += it }, model) }
        sees("Your private notes")
        assertTrue(compose.onAllNodesWithText("Working on").fetchSemanticsNodes().isEmpty())
        save("locked")
        store.unlock()
        sees("Working on")
        // The phone's own prompt is not leaving the app; leaving it is.
        store.isChecking = true
        store.onBackground()
        assertTrue(store.unlocked.value)
        store.isChecking = false
        store.onBackground()
        sees("Your private notes")
    }

    @Test fun `a file that cannot be read is never written over`() {
        file.parentFile!!.mkdirs()
        file.writeText("not json")
        runBlocking { store.open() }
        assertFalse(store.state.value.isOpen)
        assertNotNull(store.state.value.problem)
        store.change { it.answer("TZ-012", TazkiyahRecord.Answer.No) }
        assertEquals("not json", file.readText())
        show { TazkiyahScreen({}, {}, model) }
        sees("Delete and Start Again")
        save("unreadable")
        // Not runBlocking: the page may be reading the file again, and that read comes back on the main thread, which would wait here for ever.
        val deleted = CoroutineScope(Dispatchers.IO).async { store.deleteAll() }
        waitFor { deleted.isCompleted }
        assertTrue(store.state.value.isOpen && !file.exists())
    }

    @Test fun `the reminder comes once, says nothing, and plans the next`() {
        val alarms = shadowOf(context.getSystemService(AlarmManager::class.java))
        val notifications = shadowOf(context.getSystemService(NotificationManager::class.java))
        shadowOf(context).grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        val noon = ZonedDateTime.now().withHour(12).withMinute(0).withSecond(0).withNano(0)
        reminders.choose(ReviewReminders.Choice(ReviewReminders.Often.Daily))
        waitFor { alarms.scheduledAlarms.isNotEmpty() }
        runBlocking { reminders.renew(noon) }
        assertEquals(noon.withHour(21).toInstant().toEpochMilli(), alarms.scheduledAlarms.single().triggerAtMs)
        assertNull(notifications.getNotification(ReviewReminders.NOTIFICATION))
        runBlocking { reminders.renew(noon.withHour(21).plusMinutes(3)) }
        val shown = notifications.getNotification(ReviewReminders.NOTIFICATION)
        assertEquals("Time for your review.", shadowOf(shown).contentText)
        assertEquals(noon.plusDays(1).withHour(21).toInstant().toEpochMilli(), alarms.scheduledAlarms.single().triggerAtMs)
    }
}
