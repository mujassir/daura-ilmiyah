package com.mujassir.daura.feature.prayer

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.test.core.app.ApplicationProvider
import com.mujassir.daura.core.content.ContentFiles
import com.mujassir.daura.core.data.prayer.Qibla
import com.mujassir.daura.core.data.prayer.QiblaMap
import com.mujassir.daura.core.data.prayer.SunPlace
import com.mujassir.daura.core.design.DauraTheme
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.IntArraySerializer
import kotlinx.serialization.builtins.ListSerializer
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h891dp-420dpi")
class QiblaScreenTest {
    @get:Rule val compose = createComposeRule()
    private val heading = mutableFloatStateOf(200f)
    private val land = runBlocking { ContentFiles(ApplicationProvider.getApplicationContext()).json("qibla-land.json", ListSerializer(IntArraySerializer())) }

    private fun show(
        name: String, latitude: Double = 31.52, longitude: Double = 74.36, aligned: Boolean = false, sense: CompassSense = CompassSense.Good,
        sun: SunPlace? = SunPlace(226.6, 18.3), dark: Boolean = false, fontScale: Float = 1f,
    ) {
        val bearing = Qibla.bearing(latitude, longitude)
        if (aligned) heading.floatValue = bearing.toFloat() + 1
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale)) {
                DauraTheme(dark) {
                    QiblaFace(bearing, Qibla.distanceKm(latitude, longitude), if (sense == CompassSense.None) null else ({ heading.floatValue }), aligned, sense, QiblaMap.of(land, latitude, longitude), sun, {})
                }
            }
        }
        compose.waitForIdle()
        val folder = System.getenv("DAURA_PAGES") ?: return
        File(folder, "qibla-$name.png").outputStream().use { compose.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 90, it) }
    }

    @Test fun `turning to the Qibla`() {
        show("turning")
        // TalkBack hears only the side.
        compose.onNodeWithText("Turn right 60°").assertDoesNotExist()
        compose.onNodeWithContentDescription("Turn right").assertIsDisplayed()
        compose.onNodeWithContentDescription("60 degrees, until the prayer mat points straight up").assertIsDisplayed()
        compose.onNodeWithText("When you face the Qibla now, the sun is ahead, 34° to the left.").assertIsDisplayed()
        compose.onNodeWithText("Qibla 260° from north").assertIsDisplayed()
        compose.onNodeWithText("Hold your phone flat, away from metal and magnets.").assertIsDisplayed()
        // The other side.
        heading.floatValue = 300f
        compose.onNodeWithContentDescription("Turn left").assertIsDisplayed()
    }

    @Test fun `facing the Qibla`() {
        show("aligned", aligned = true)
        compose.onNodeWithContentDescription("You are facing the Qibla").assertIsDisplayed()
        compose.onNodeWithText("Lay your mat along the phone").assertIsDisplayed()
    }

    @Test fun `in the dark look`() = show("dark", dark = true)

    @Test fun `at night there is no sun`() {
        show("night", sun = null, dark = true)
        compose.onNodeWithText("Check with the sun").assertDoesNotExist()
    }

    @Test fun `without a compass`() {
        show("no-compass", sense = CompassSense.None)
        compose.onNodeWithText("This phone has no compass", substring = true).assertIsDisplayed()
        compose.onNodeWithText("Hold your phone flat", substring = true).assertDoesNotExist()
    }

    @Test fun `with a poor compass, far away`() {
        show("new-york", 40.71, -74.01, sense = CompassSense.Poor)
        compose.onNodeWithText("Move your phone in a figure of eight", substring = true).assertIsDisplayed()
    }

    @Test fun `from Auckland`() = show("auckland", -36.85, 174.76)

    @Test fun `near the Kaaba`() {
        show("near", 21.45, 39.9)
        compose.onNodeWithText("You are close to the Kaaba", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test fun `with large text`() {
        show("large", fontScale = 2f)
        compose.onNodeWithText("Hold your phone flat", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test @Config(qualifiers = "w891dp-h411dp-420dpi") fun `on its side`() {
        show("side")
        compose.onNodeWithText("Hold your phone flat", substring = true).performScrollTo().assertIsDisplayed()
    }

    @Test @Config(qualifiers = "w800dp-h1200dp-240dpi") fun `on a tablet`() = show("tablet")
}
