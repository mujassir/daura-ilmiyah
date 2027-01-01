package com.mujassir.daura.feature.settings

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ContextWrapper
import android.content.Intent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.mujassir.daura.core.data.settings.AppSettings
import com.mujassir.daura.core.design.DauraTheme
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], application = Application::class)
class RateAppTest {
    @get:Rule val compose = createComposeRule()
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val settings = AppSettings(PreferenceDataStoreFactory.create { File(context.cacheDir, "settings-${System.nanoTime()}.preferences_pb") }, scope)
    private val rate = RateApp(settings)
    private val first = LocalDate.of(2020, 12, 31)

    @After fun stop() = scope.cancel()

    @Test fun `shown from the third day, not in a row`() = runBlocking {
        assertFalse(rate.isShownNow)
        rate.used(first)
        rate.used(first.plusDays(1))
        assertFalse(rate.isShown.first())
        rate.used(first.plusDays(40))
        assertTrue(rate.isShown.first())
        assertTrue("it is kept", RateApp(settings).isShownNow)
        rate.used(first.plusDays(41))
        assertTrue(rate.isShownNow)
    }

    @Test fun `a day counts once, also when the clock goes back`() {
        repeat(5) { rate.used(first) }
        rate.used(first.plusDays(1))
        rate.used(first)
        assertFalse(rate.isShownNow)
    }

    @Test fun `coming to the foreground counts today`() {
        rate.used(first)
        rate.used(first.plusDays(1))
        rate.onForeground()
        assertTrue(rate.isShownNow)
    }

    @Test fun `a tap opens the page in the Play app`() {
        compose.setContent {
            val screen = LocalContext.current
            DauraTheme { RateRow { openListing(screen, "com.mujassir.daura") } }
        }
        compose.onNodeWithText("Rate Daura").assertIsDisplayed().performClick()
        assertEquals("market://details?id=com.mujassir.daura", shadowOf(context).nextStartedActivity.dataString)
        assertNull("only one page", shadowOf(context).nextStartedActivity)
    }

    @Test fun `without the Play app it opens the web page`() {
        val tried = mutableListOf<String?>()
        openListing(object : ContextWrapper(context) {
            override fun startActivity(intent: Intent) {
                tried += intent.dataString
                if (intent.data?.scheme == "market") throw ActivityNotFoundException()
            }
        }, "com.mujassir.daura")
        assertEquals(listOf("market://details?id=com.mujassir.daura", "https://play.google.com/store/apps/details?id=com.mujassir.daura"), tried)
    }
}
