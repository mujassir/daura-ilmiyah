package com.mujassir.daura.feature.settings

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.mujassir.daura.core.audio.Praise
import com.mujassir.daura.core.design.DauraTheme
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h891dp-420dpi")
class PraiseSectionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun `a voice and a language are chosen while it is on`() {
        var choice by mutableStateOf(Praise.Choice(true, Praise.Voice.Man, Praise.Language.English))
        compose.setContent {
            DauraTheme(false) { Surface { PraiseSection(choice, { choice = choice.copy(isOn = it) }, { choice = choice.copy(voice = it) }, { choice = choice.copy(language = it) }) } }
        }
        compose.onNode(isToggleable()).assertIsOn()
        compose.onNodeWithText("Man").assertIsSelected()
        compose.onNodeWithText("Woman").performClick().assertIsSelected()
        compose.onNodeWithText("Man").assertIsNotSelected()
        compose.onNodeWithText("Language").performClick()
        compose.onNodeWithText("Urdu (اردو)").performClick()
        compose.waitUntil(5_000) { choice.language == Praise.Language.Urdu }
        System.getenv("DAURA_PAGES")?.let { folder ->
            compose.waitForIdle()
            File(folder, "screen-settings-praise.png").outputStream().use { compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 90, it) }
        }
        compose.onNodeWithText("Voice Feedback").performClick()
        compose.onNodeWithText("Woman").assertDoesNotExist()
    }
}
