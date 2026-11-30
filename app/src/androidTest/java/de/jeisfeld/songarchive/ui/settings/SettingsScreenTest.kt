package de.jeisfeld.songarchive.ui.settings

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.jeisfeld.songarchive.R
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsScreenTest {
    @get:Rule
    val compose = createAndroidComposeRule<SettingsActivity>()

    @Test
    fun offlineAudioControlsOpenFromTheSettingsRow() {
        val offlineAudio = compose.activity.getString(R.string.offline_audio)
        val keepOffline = compose.activity.getString(R.string.offline_audio_enable)
        val close = compose.activity.getString(R.string.close)

        compose.onNodeWithText(keepOffline).assertDoesNotExist()
        compose.onNodeWithText(offlineAudio).assertIsDisplayed().performClick()
        compose.onNodeWithText(keepOffline).assertIsDisplayed()
        compose.onNodeWithText(close).performClick()
        compose.onNodeWithText(keepOffline).assertDoesNotExist()
        compose.onNodeWithText(offlineAudio).assertIsDisplayed()
    }
}
