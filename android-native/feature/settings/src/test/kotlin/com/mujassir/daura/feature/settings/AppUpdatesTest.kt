package com.mujassir.daura.feature.settings

import android.app.Activity
import android.app.Application
import android.os.Looper
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.google.android.play.core.appupdate.testing.FakeAppUpdateManager
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallErrorCode
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import com.mujassir.daura.core.data.BuildConfig
import com.mujassir.daura.core.design.DauraTheme
import com.mujassir.daura.feature.settings.AppUpdate.Stage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class AppUpdatesTest {
    @get:Rule val compose = createComposeRule()
    private val play = FakeAppUpdateManager(ApplicationProvider.getApplicationContext())
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val updates = AppUpdates({ play }, scope)
    private val next = BuildConfig.VERSION_CODE + 1

    private fun settle() = shadowOf(Looper.getMainLooper()).idle()
    private fun check(): AppUpdate? { updates.onForeground(); settle(); return updates.update.value }
    /** What [AppUpdates.start] answered, or null while it waits. */
    private fun start(): () -> Boolean? {
        var answer: Boolean? = null
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        scope.launch { answer = updates.start(activity) }
        settle()
        return { answer }
    }

    @Test fun `without a new version there is nothing`() {
        assertNull(check())
        assertEquals(false, start()())
    }

    @Test fun `it downloads, and is installed with a restart`() {
        play.setUpdateAvailable(next, AppUpdateType.FLEXIBLE)
        assertEquals(AppUpdate(next, Stage.Available), check())
        start()
        assertTrue(play.isConfirmationDialogVisible)
        play.userAcceptsUpdate(); settle()
        play.downloadStarts(); settle()
        assertEquals(Stage.Downloading, updates.update.value?.stage)
        play.downloadCompletes(); settle()
        assertEquals(Stage.Ready, updates.update.value?.stage)
        updates.restart(); settle()
        assertTrue(play.isInstallSplashScreenVisible)
    }

    @Test fun `refused, it stays in Settings`() {
        play.setUpdateAvailable(next, AppUpdateType.FLEXIBLE)
        check()
        start()
        play.userRejectsUpdate(); settle()
        assertEquals(Stage.Available, check()?.stage)
    }

    @Test fun `Google Play does not answer`() {
        play.setInstallErrorCode(InstallErrorCode.ERROR_APP_NOT_OWNED)
        assertNull(check())
        assertEquals(false, start()())
    }

    @Test fun `offered once for each version`() {
        val update = AppUpdate(12, Stage.Available)
        assertTrue(update.isOffered(asked = 0))
        assertTrue(update.isOffered(asked = 11))
        assertFalse(update.isOffered(asked = 12))
        assertFalse(update.copy(isInApp = false).isOffered(asked = 0))
        for (stage in listOf(Stage.Downloading, Stage.Ready)) assertFalse(update.copy(stage = stage).isOffered(asked = 0))
    }

    @Test fun `what Google Play says`() {
        fun of(availability: Int, status: Int) = AppUpdate.of(12, availability, status, true)?.stage
        assertEquals(Stage.Available, of(UpdateAvailability.UPDATE_AVAILABLE, InstallStatus.UNKNOWN))
        assertEquals(Stage.Available, of(UpdateAvailability.UPDATE_AVAILABLE, InstallStatus.CANCELED))
        assertNull(of(UpdateAvailability.UPDATE_NOT_AVAILABLE, InstallStatus.UNKNOWN))
        // Downloaded while the app was closed.
        assertEquals(Stage.Ready, of(UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS, InstallStatus.DOWNLOADED))
    }

    @Test fun `the row in Settings`() {
        var tapped = 0
        compose.setContent { DauraTheme { VersionRow(AppUpdate(next, Stage.Available)) { tapped++ } } }
        compose.onNodeWithText("Update available").assertIsDisplayed().performClick()
        compose.onNodeWithText("${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", useUnmergedTree = true).assertIsDisplayed()
        assertEquals(1, tapped)
    }
}
