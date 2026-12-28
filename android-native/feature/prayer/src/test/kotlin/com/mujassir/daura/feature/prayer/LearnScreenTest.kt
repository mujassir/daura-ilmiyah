package com.mujassir.daura.feature.prayer

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.mujassir.daura.core.data.people.Child
import com.mujassir.daura.core.data.people.Profile
import com.mujassir.daura.core.data.people.Who
import com.mujassir.daura.core.design.DauraTheme
import com.mujassir.daura.core.design.LocalSidebar
import com.mujassir.daura.core.design.Sidebar
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Learn tab with the live quiz as its last thing. A box stands for the card, whose own looks are tested where it is made. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], application = Application::class, qualifiers = "w411dp-h891dp-420dpi")
class LearnScreenTest {
    @get:Rule val compose = createComposeRule()
    private var who by mutableStateOf(Who())
    private var drawn = 0
    /** As high as the invitation is, and under a bar at the bottom as the app has one. */
    private fun show(fontScale: Float = 1f, sidebar: Sidebar? = null) = compose.setContent {
        CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale), LocalSidebar provides sidebar) {
            DauraTheme { Surface { LearnList(who, PaddingValues(bottom = 80.dp), {}) { drawn++; Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(420.dp).background(Color(0xFF1F6438)).testTag("card")) { Text("The quiz card") } } } }
        }
    }
    private fun save(name: String) {
        val folder = System.getenv("DAURA_PAGES") ?: return
        compose.waitForIdle()
        File(folder, "learn-$name.png").outputStream().use { compose.onAllNodes(isRoot()).onFirst().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 90, it) }
    }
    /** Scrolled to the end, the card's own end is over the bar at the bottom, and the card is under everything else. */
    private fun isLastAndWhole() {
        val screen = compose.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().boundsInRoot
        val bar = with(compose.density) { 80.dp.toPx() }
        repeat(6) { compose.onAllNodes(isRoot()).onFirst().performTouchInput { swipeUp() } }
        compose.waitForIdle()
        val card = compose.onNodeWithTag("card").fetchSemanticsNode().boundsInRoot
        assertEquals("the end of the card over the bar", screen.bottom - bar - with(compose.density) { 24.dp.toPx() }, card.bottom, 2f)
        // Where Learn Salah is still on the screen, it is over the card.
        compose.onAllNodesWithText("Learn Salah").fetchSemanticsNodes().firstOrNull()?.let { assertTrue(it.boundsInRoot.bottom < card.top) }
    }

    @Test fun `the quiz card is the last thing, after Prayer and Sunnah, and clear of the bottom bar`() {
        show()
        isLastAndWhole()
        save("quiz-card")
    }

    @Test @Config(qualifiers = "w320dp-h568dp-320dpi")
    fun `on a small phone with large text too`() {
        show(fontScale = 2f)
        isLastAndWhole()
        save("quiz-card-small")
    }

    @Test @Config(qualifiers = "w1280dp-h800dp-land-240dpi")
    fun `and in a wide window without the sidebar`() {
        show()
        isLastAndWhole()
        save("quiz-card-tablet")
    }

    @Test @Config(qualifiers = "w1280dp-h800dp-land-240dpi")
    fun `in a wide window with the sidebar the card is not here, as Learn Salah has it`() {
        show(sidebar = Sidebar())
        compose.waitForIdle()
        assertEquals(0, drawn)
    }

    @Test fun `a child's page does not even ask for the card`() {
        who = Who(all = listOf(Child(name = "Sara")), sharing = true, profile = Profile.Choosing)
        assertTrue(who.isChildView)
        show()
        compose.waitForIdle()
        assertEquals(0, drawn)
        assertTrue(compose.onAllNodesWithText("The quiz card").fetchSemanticsNodes().isEmpty())
    }
}
