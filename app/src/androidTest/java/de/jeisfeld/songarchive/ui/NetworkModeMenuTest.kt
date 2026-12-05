package de.jeisfeld.songarchive.ui

import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.jeisfeld.songarchive.R
import de.jeisfeld.songarchive.network.ClientMode
import de.jeisfeld.songarchive.network.PeerConnectionMode
import de.jeisfeld.songarchive.ui.settings.SettingsActivity
import de.jeisfeld.songarchive.ui.theme.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NetworkModeMenuTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    @Test
    fun bothOptionGroupsUseCompactAndSelectableRows() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val networkLabels = context.resources.getStringArray(R.array.network_modes)
        val clientLabels = context.resources.getStringArray(R.array.client_modes)
        var confirmedClient: ClientMode? = null

        ActivityScenario.launch(SettingsActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1f)) {
                        AppTheme {
                            NetworkModeMenu(
                                expanded = true,
                                context = activity,
                                selectedNetworkMode = PeerConnectionMode.CLIENT,
                                selectedClientMode = ClientMode.LYRICS_BS,
                                onModeSelected = { _, client -> confirmedClient = client },
                                onDismiss = {}
                            )
                        }
                    }
                }
            }

            for (labels in listOf(networkLabels, clientLabels)) {
                val first = compose.onNodeWithText(labels[0]).getUnclippedBoundsInRoot()
                val second = compose.onNodeWithText(labels[1]).getUnclippedBoundsInRoot()
                val spacing = second.top - first.top
                assertTrue("Expected compact rows, measured ${spacing.value} dp", spacing > 0.dp && spacing < 48.dp)
            }

            compose.onNodeWithText(context.getString(R.string.chords_no_capo))
                .performScrollTo()
                .performClick()
                .assertIsSelected()
            compose.onNodeWithText(context.getString(R.string.ok)).performScrollTo().performClick()
            compose.runOnIdle { assertEquals(ClientMode.CHORDS_NO_CAPO, confirmedClient) }

            compose.onNodeWithText(context.getString(R.string.lyrics_default))
                .performScrollTo()
                .performClick()
                .assertIsSelected()
            compose.onNodeWithText(context.getString(R.string.ok)).performScrollTo().performClick()
            compose.runOnIdle { assertEquals(ClientMode.LYRICS_DEFAULT, confirmedClient) }
        }
    }
}
