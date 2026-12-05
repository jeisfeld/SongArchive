package de.jeisfeld.songarchive.ui.settings

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.jeisfeld.songarchive.R
import de.jeisfeld.songarchive.ui.theme.ViewerColorSetting
import de.jeisfeld.songarchive.ui.theme.ViewerColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
        compose.onNodeWithText(offlineAudio).performScrollTo().assertIsDisplayed().performClick()
        compose.onNodeWithText(keepOffline).assertIsDisplayed()
        compose.onNodeWithText(close).performClick()
        compose.onNodeWithText(keepOffline).assertDoesNotExist()
        compose.onNodeWithText(offlineAudio).assertIsDisplayed()
    }

    @Test
    fun viewerColorGroupsHaveCompactRowsAndRoomAroundHeadings() {
        val context = compose.activity
        compose.onNodeWithText(context.getString(R.string.viewer_colors)).performScrollTo().performClick()

        val heading = SemanticsMatcher.keyIsDefined(SemanticsProperties.Heading)
        val chordsHeading = compose.onNode(heading and hasText(context.getString(R.string.viewer_colors_chords)))
            .getUnclippedBoundsInRoot()
        val chordLyrics = compose.onNodeWithText(context.getString(R.string.viewer_color_chord_lyrics), useUnmergedTree = true)
            .getUnclippedBoundsInRoot()
        val backgrounds = compose.onAllNodesWithText(context.getString(R.string.viewer_color_background), useUnmergedTree = true)
        val lyricsBackground = backgrounds[0].getUnclippedBoundsInRoot()
        val chordBackground = backgrounds[1].getUnclippedBoundsInRoot()
        val rowGap = chordBackground.top - chordLyrics.bottom

        assertTrue(chordBackground.top - chordLyrics.top < 48.dp)
        assertTrue(chordsHeading.top - lyricsBackground.bottom > rowGap)
        assertTrue(chordLyrics.top - chordsHeading.bottom > rowGap)
    }

    @Test
    fun viewerTextColorCanBeSavedAndResetFromSettings() {
        val context = compose.activity
        val setting = ViewerColorSetting.LYRICS_TEXT
        val original = ViewerColors.load(context).get(setting, Color.Unspecified)
        setting.save(context, null)
        try {
            compose.onNodeWithText(context.getString(R.string.viewer_colors)).performScrollTo().performClick()
            compose.onNodeWithText(context.getString(setting.label)).performClick()
            compose.onNodeWithText("#000000").performScrollTo().performTextReplacement("#445566")
            compose.onNodeWithText(context.getString(R.string.save)).performClick()
            assertEquals(Color(0xFF445566), ViewerColors.load(context)[setting])

            compose.onNodeWithText(context.getString(setting.label)).performClick()
            compose.onNodeWithText("#445566").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText(context.getString(R.string.viewer_color_reset)).performScrollTo().performClick()
            assertEquals(setting.default, ViewerColors.load(context)[setting])
        } finally {
            setting.save(context, original.takeUnless { it == Color.Unspecified })
        }
    }

    @Test
    fun draggingTheSpectrumUpdatesTheHexFieldAndSavesTheColor() {
        val context = compose.activity
        val setting = ViewerColorSetting.LYRICS_TEXT
        val original = ViewerColors.load(context).get(setting, Color.Unspecified)
        setting.save(context, null)
        try {
            compose.onNodeWithText(context.getString(R.string.viewer_colors)).performScrollTo().performClick()
            compose.onNodeWithText(context.getString(setting.label)).performClick()
            compose.onNodeWithContentDescription(context.getString(R.string.viewer_color_hue))
                .performSemanticsAction(SemanticsActions.SetProgress) { it(120f) }
            compose.onNodeWithContentDescription(context.getString(R.string.viewer_color_shade))
                .performScrollTo()
                .performTouchInput { swipe(center, topRight + Offset(2f, -2f)) }
            compose.onNodeWithText("#00FF00").performScrollTo().assertIsDisplayed()
            compose.onNodeWithText(context.getString(R.string.save)).performClick()
            assertEquals(Color.Green, ViewerColors.load(context)[setting])
        } finally {
            setting.save(context, original.takeUnless { it == Color.Unspecified })
        }
    }
}
