package de.jeisfeld.songarchive.ui

import android.content.res.Configuration
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import de.jeisfeld.songarchive.R
import de.jeisfeld.songarchive.db.AppDatabase
import de.jeisfeld.songarchive.db.Meaning
import de.jeisfeld.songarchive.db.Song
import de.jeisfeld.songarchive.db.SongMeaning
import de.jeisfeld.songarchive.db.SongViewModel
import de.jeisfeld.songarchive.network.DisplayStyle
import de.jeisfeld.songarchive.sync.RetrofitClient
import de.jeisfeld.songarchive.ui.settings.SettingsActivity
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LyricsViewerTest {
    @get:Rule
    val compose = createAndroidComposeRule<SettingsActivity>()

    private val song = Song(
        id = "0011",
        title = "River song",
        lyrics = "Flow to the sea",
        lyricsShort = null,
        lyricsPaged = null,
        author = "",
        keywords = "",
        chordmarkup = null,
        tabfilename = null,
        mp3filename = null,
        mp3filename2 = null,
        title_normalized = "river song",
        lyrics_normalized = "flow to the sea",
        author_normalized = "",
        keywords_normalized = ""
    )

    @Test
    fun portraitPhonePlacesPagingBelowMainControlsEvenForThreeVerses() {
        var selectedVerse: String? = null
        val pagedSong = song.copy(lyricsPaged = "First verse|Second verse|Third verse")
        val meaning = Meaning(1, "Translation", "A fictional explanation")
        compose.runOnUiThread {
            compose.activity.setContent {
                val phone = Configuration(LocalConfiguration.current).apply {
                    orientation = Configuration.ORIENTATION_PORTRAIT
                    smallestScreenWidthDp = 390
                }
                CompositionLocalProvider(LocalConfiguration provides phone) {
                    MaterialTheme {
                        ViewerControlButtons(
                            showButtons = true,
                            isShowingLyrics = true,
                            song = pagedSong,
                            displayStyle = DisplayStyle.STANDARD,
                            meanings = listOf(meaning),
                            onShowMeaningChange = {},
                            onDisplayLyricsPage = { selectedVerse = it },
                            onClose = {}
                        )
                    }
                }
            }
        }

        val controlsBottom = compose.onNodeWithContentDescription("Close").getUnclippedBoundsInRoot().bottom
        for (number in listOf("⓪", "①", "②", "③")) {
            val button = compose.onNodeWithText(number).assertIsDisplayed()
            assertTrue(button.getUnclippedBoundsInRoot().top >= controlsBottom)
        }
        compose.onNodeWithText("③").performClick()
        compose.runOnIdle { assertEquals("Third verse", selectedVerse) }
    }

    @Test
    fun lyricsViewerOpensLinkedMeanings() {
        val application = compose.activity.application
        val meaning = Meaning(1, "Translation", "A fictional explanation")
        val database = Room.inMemoryDatabaseBuilder(application, AppDatabase::class.java).build()
        val viewModel = SongViewModel(application, database, RetrofitClient.api, application.cacheDir)
        try {
            runBlocking {
                val songs = database.songDao()
                songs.insertSong(song)
                songs.insertMeanings(listOf(meaning))
                songs.insertSongMeanings(listOf(SongMeaning(song.id, meaning.id)))
            }
            compose.runOnUiThread {
                compose.activity.setContent {
                    MaterialTheme {
                        LyricsViewerScreen(
                            song, song.lyrics, song.lyrics, DisplayStyle.STANDARD,
                            onClose = {}, viewModel = viewModel
                        )
                    }
                }
            }

            val label = compose.activity.getString(R.string.show_song_meanings)
            compose.waitUntil(5_000) {
                compose.onAllNodesWithContentDescription(label).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText(meaning.meaning).assertDoesNotExist()
            compose.onNodeWithContentDescription(label).assertIsDisplayed().performClick()
            compose.onNodeWithText(meaning.meaning).assertIsDisplayed()
        } finally {
            viewModel.viewModelScope.cancel()
            database.close()
        }
    }
}
