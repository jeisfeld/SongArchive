package de.jeisfeld.songarchive.ui

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.room.withTransaction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.jeisfeld.songarchive.R
import de.jeisfeld.songarchive.audio.isInternetAvailable
import de.jeisfeld.songarchive.db.AppDatabase
import de.jeisfeld.songarchive.db.Meaning
import de.jeisfeld.songarchive.db.Song
import de.jeisfeld.songarchive.db.SongMeaning
import de.jeisfeld.songarchive.network.DisplayStyle
import de.jeisfeld.songarchive.network.EXTRA_CHORD_MARKUP
import de.jeisfeld.songarchive.network.EXTRA_CHORD_TRANSPOSITION
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID
import kotlin.random.Random

@RunWith(AndroidJUnit4::class)
class ChordsViewerTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun tappingReceivedChordsShowsTheSharedOffsetAndLocalSongControls() {
        val songId = "Y-test-${UUID.randomUUID()}"
        val song = Song(
            id = songId,
            title = "Rehearsal",
            lyrics = "Sing together",
            lyricsShort = null,
            lyricsPaged = null,
            author = "",
            keywords = "",
            chordmarkup = null,
            tabfilename = null,
            mp3filename = "$songId.mp3",
            mp3filename2 = null,
            title_normalized = "rehearsal",
            lyrics_normalized = "sing together",
            author_normalized = "",
            keywords_normalized = ""
        )
        val meaning = Meaning(Random.nextInt(Int.MIN_VALUE, 0), "Translation", "A fictional explanation")
        val database = AppDatabase.getDatabase(context)
        val songDao = database.songDao()
        runBlocking {
            database.withTransaction {
                songDao.insertSong(song)
                songDao.insertMeanings(listOf(meaning))
                songDao.insertSongMeanings(listOf(SongMeaning(songId, meaning.id)))
            }
        }

        try {
            openSheet(DisplayStyle.REMOTE_DEFAULT, 2, songId).use {
                val transposeUp = compose.onNodeWithContentDescription(context.getString(R.string.transpose_up))
                compose.waitUntil(5_000) {
                    compose.onNodeWithText("Bm").isDisplayed()
                }
                compose.onNodeWithText("Am").assertDoesNotExist()
                transposeUp.assertDoesNotExist()
                compose.onNodeWithText("Bm").performTouchInput { click() }
                compose.onNodeWithContentDescription(context.getString(R.string.chord_transposition, "+2")).assertIsDisplayed()
                compose.onNodeWithContentDescription("Send").assertDoesNotExist()
                if (isInternetAvailable(context)) {
                    compose.onNodeWithContentDescription("PLAY").assertIsDisplayed()
                }

                transposeUp.performClick()
                compose.onNodeWithText("Cm").assertIsDisplayed()
                compose.onNodeWithContentDescription(context.getString(R.string.show_song_meanings)).performClick()
                compose.onNodeWithText(meaning.meaning).assertIsDisplayed()
            }
        } finally {
            runBlocking(Dispatchers.IO) {
                songDao.deleteSongById(songId)
                database.openHelper.writableDatabase.execSQL("DELETE FROM meaning WHERE id = ?", arrayOf(meaning.id))
            }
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

    private fun openSheet(style: DisplayStyle, semitones: Int = 0, songId: String? = null): ActivityScenario<ChordsViewerActivity> {
        val intent = Intent(context, ChordsViewerActivity::class.java).apply {
            putExtra("STYLE", style)
            if (songId != null) putExtra("SONG_ID", songId)
            putExtra(EXTRA_CHORD_TRANSPOSITION, semitones)
            putExtra(
                EXTRA_CHORD_MARKUP,
                """{"version":1,"title":"Rehearsal","details":[],"lines":[{"kind":"chords","runs":[{"text":"Am"}]}]}"""
            )
        }
        return ActivityScenario.launch(intent)
    }
}
