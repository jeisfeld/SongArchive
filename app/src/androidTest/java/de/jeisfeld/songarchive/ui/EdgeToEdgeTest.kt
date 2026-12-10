package de.jeisfeld.songarchive.ui

import android.content.Intent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import de.jeisfeld.songarchive.ui.settings.SettingsActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EdgeToEdgeTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun settingsCloseButtonStaysInsideSystemBarsAndCutouts() {
        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            val close = compose.onNodeWithContentDescription("Close").assertIsDisplayed()
            val bounds = close.fetchSemanticsNode().boundsInWindow
            scenario.onActivity { activity ->
                val decor = activity.window.decorView
                val insets = checkNotNull(ViewCompat.getRootWindowInsets(decor))
                val safeArea = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
                )
                assertTrue(insets.isVisible(WindowInsetsCompat.Type.statusBars()))
                assertTrue(bounds.top >= safeArea.top)
                assertTrue(bounds.left >= safeArea.left)
                assertTrue(bounds.right <= decor.width - safeArea.right)
            }
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 35)
    fun lyricsHideSystemBarsAndUseTheFullWindow() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val intent = Intent(context, LyricsViewerActivity::class.java).putExtra("LYRICS", "Sing together")
        ActivityScenario.launch<LyricsViewerActivity>(intent).use { scenario ->
            compose.onNodeWithText("Sing together").assertIsDisplayed()
            compose.waitUntil(5_000) {
                var barsHidden = false
                scenario.onActivity { activity ->
                    val insets = ViewCompat.getRootWindowInsets(activity.window.decorView)
                    barsHidden = insets != null &&
                        !insets.isVisible(WindowInsetsCompat.Type.statusBars()) &&
                        !insets.isVisible(WindowInsetsCompat.Type.navigationBars())
                }
                barsHidden
            }
            val bounds = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
                .fetchSemanticsNode().boundsInWindow
            scenario.onActivity { activity ->
                val decor = activity.window.decorView
                assertEquals(0f, bounds.top, 1f)
                assertEquals(0f, bounds.left, 1f)
                assertEquals(decor.width.toFloat(), bounds.right, 1f)
                assertEquals(decor.height.toFloat(), bounds.bottom, 1f)
            }
        }
    }
}
