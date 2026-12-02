package de.jeisfeld.songarchive.ui

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.jeisfeld.songarchive.R
import de.jeisfeld.songarchive.network.DisplayStyle
import de.jeisfeld.songarchive.network.EXTRA_CHORD_MARKUP
import de.jeisfeld.songarchive.network.EXTRA_CHORD_TRANSPOSITION
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChordsViewerTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun receiverOpensAtTheSharedTranspositionWithoutTransposeButtons() {
        openSheet(DisplayStyle.REMOTE_DEFAULT, 2).use {
            compose.onNodeWithText("Bm").assertIsDisplayed()
            compose.onNodeWithText("Am").assertDoesNotExist()
            compose.onNodeWithContentDescription(context.getString(R.string.transpose_up)).assertDoesNotExist()
        }
    }

    @Test
    fun tappingTheTransposeNumberRestoresTheOriginalChords() {
        openSheet(DisplayStyle.STANDARD).use {
            compose.onNodeWithContentDescription(context.getString(R.string.transpose_up)).performClick()
            compose.onNodeWithText("Bbm").assertIsDisplayed()
            compose.onNodeWithContentDescription(context.getString(R.string.chord_transposition, "+1")).performClick()
            compose.onNodeWithText("Am").assertIsDisplayed()
            compose.onNodeWithContentDescription(context.getString(R.string.chord_transposition, "0")).assertIsDisplayed()
        }
    }

    private fun openSheet(style: DisplayStyle, semitones: Int = 0): ActivityScenario<ChordsViewerActivity> {
        val intent = Intent(context, ChordsViewerActivity::class.java).apply {
            putExtra("STYLE", style)
            putExtra(EXTRA_CHORD_TRANSPOSITION, semitones)
            putExtra(
                EXTRA_CHORD_MARKUP,
                """{"version":1,"title":"Rehearsal","details":[],"lines":[{"kind":"chords","runs":[{"text":"Am"}]}]}"""
            )
        }
        return ActivityScenario.launch(intent)
    }
}
