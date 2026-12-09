package de.jeisfeld.songarchive.ui

import android.content.Intent
import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.room.withTransaction
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.jeisfeld.songarchive.R
import de.jeisfeld.songarchive.audio.isInternetAvailable
import de.jeisfeld.songarchive.db.AppDatabase
import de.jeisfeld.songarchive.db.FavoriteList
import de.jeisfeld.songarchive.db.FavoriteListSong
import de.jeisfeld.songarchive.db.Meaning
import de.jeisfeld.songarchive.db.Song
import de.jeisfeld.songarchive.db.SongMeaning
import de.jeisfeld.songarchive.network.DisplayStyle
import de.jeisfeld.songarchive.network.EXTRA_CHORD_CAPO
import de.jeisfeld.songarchive.network.EXTRA_CHORD_MARKUP
import de.jeisfeld.songarchive.network.EXTRA_CHORD_TRANSPOSITION
import de.jeisfeld.songarchive.network.EXTRA_TRANSPOSE_CAPO
import de.jeisfeld.songarchive.ui.favoritelists.FavoriteListSongsActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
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
    fun tallChordSheetUsesTheAvailableWidthAndCanScrollToTheLastRow() {
        val chords = "Am        Dm        F     G"
        val lyrics = (1..48).joinToString(",") {
            """{"kind":"lyrics","runs":[{"text":"Verse $it"}]}"""
        }
        val tallMarkup = """{"version":1,"title":"Verses","details":[],"lines":[
            {"kind":"chords","runs":[{"text":"$chords"}]},$lyrics
        ]}"""
        val intent = Intent(context, ChordsViewerActivity::class.java)
            .putExtra("STYLE", DisplayStyle.STANDARD)
            .putExtra(EXTRA_CHORD_MARKUP, tallMarkup)

        ActivityScenario.launch<ChordsViewerActivity>(intent).use {
            val sheet = compose.onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.VerticalScrollAxisRange))
            val opening = compose.onNodeWithText(chords).assertIsDisplayed().fetchSemanticsNode()
            val viewport = sheet.fetchSemanticsNode()
            assertTrue(opening.boundsInRoot.width >= viewport.boundsInRoot.width * 0.85f)

            val maxScroll = viewport.config[SemanticsProperties.VerticalScrollAxisRange].maxValue()
            assertTrue(maxScroll > 0f)
            sheet.performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, maxScroll) }
            compose.onNodeWithText("Verse 48").assertIsDisplayed()
        }
    }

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

    @Test
    fun receivedCapoIsVisibleBeforeRevealingTheToolbar() {
        openSheet(DisplayStyle.REMOTE_DEFAULT, capo = 0).use {
            compose.onNodeWithText("Capo 0").assertIsDisplayed()
            compose.onNodeWithContentDescription(context.getString(R.string.transpose_up)).assertDoesNotExist()
            compose.onNodeWithText("Capo 0").performTouchInput { click() }
            compose.onNodeWithContentDescription(context.getString(R.string.lower_chord_capo)).assertIsNotEnabled()
            compose.onNodeWithContentDescription(context.getString(R.string.reset_chord_capo)).performClick()
            compose.onNodeWithText("Capo 2").assertIsDisplayed()
        }
        openSheet(DisplayStyle.REMOTE_DEFAULT, capo = 20).use {
            compose.onNodeWithText("Capo 20").performClick()
            compose.onNodeWithContentDescription(context.getString(R.string.raise_chord_capo)).assertIsNotEnabled()
        }
        openSheet(DisplayStyle.REMOTE_DEFAULT).use {
            compose.onNodeWithText("Capo 2").assertIsDisplayed()
        }
    }

    @Test
    fun noCapoReceiverShowsTheCombinedTranspositionAndHidesTheCapo() {
        openSheet(DisplayStyle.REMOTE_DEFAULT, semitones = -1, capo = 3, transposeCapo = true).use {
            compose.onNodeWithText("Capo 3").assertDoesNotExist()
            compose.onNodeWithText("Bm").assertIsDisplayed().performTouchInput { click() }
            compose.onNodeWithText("Capo 3").assertDoesNotExist()
            compose.onNodeWithContentDescription(context.getString(R.string.chord_transposition, "+2"))
                .assertIsDisplayed()
                .performClick()
            compose.onNodeWithText("Cm").assertIsDisplayed()
            compose.onNodeWithContentDescription(context.getString(R.string.chord_transposition, "+3")).assertIsDisplayed()
        }
    }

    @Test
    fun noCapoReceiverUsesTheSheetDefaultAndHonorsAnExplicitZero() {
        openSheet(DisplayStyle.REMOTE_DEFAULT, semitones = -1, transposeCapo = true).use {
            compose.onNodeWithText("Bbm").assertIsDisplayed()
            compose.onNodeWithText("Capo 2").assertDoesNotExist()
        }
        openSheet(DisplayStyle.REMOTE_DEFAULT, capo = 0, transposeCapo = true).use {
            compose.onNodeWithText("Am").assertIsDisplayed()
            compose.onNodeWithText("Capo 0").assertDoesNotExist()
        }
    }

    @Test
    fun noCapoReceiverShowsLargeOffsetsAndStepsFromThem() {
        openSheet(DisplayStyle.REMOTE_DEFAULT, semitones = 6, capo = 20, transposeCapo = true).use {
            compose.onNodeWithText("Bm").performTouchInput { click() }
            compose.onNodeWithContentDescription(context.getString(R.string.chord_transposition, "+26")).assertIsDisplayed()
            compose.onNodeWithContentDescription(context.getString(R.string.transpose_down)).performClick()
            compose.onNodeWithText("Bbm").assertIsDisplayed()
            compose.onNodeWithContentDescription(context.getString(R.string.chord_transposition, "+25")).assertIsDisplayed()
        }
    }

    @Test
    fun editingChordsFromFavoritesImmediatelySavesOnlyThatEntry() {
        val songId = "Y-test-${UUID.randomUUID()}"
        val song = Song(
            id = songId,
            title = "Rehearsal",
            lyrics = "Sing together",
            lyricsShort = null,
            lyricsPaged = null,
            author = "",
            keywords = "",
            chordmarkup = markup,
            tabfilename = null,
            mp3filename = null,
            mp3filename2 = null,
            title_normalized = " rehearsal",
            lyrics_normalized = " sing together",
            author_normalized = "",
            keywords_normalized = ""
        )
        val database = AppDatabase.getDatabase(context)
        val favorites = database.favoriteListDao()
        val lists = listOf(FavoriteList(name = "Ordered", isSorted = true), FavoriteList(name = "Unordered"))
        val listIds = runBlocking {
            database.withTransaction {
                database.songDao().insertSong(song)
                lists.map { favorites.insert(it).toInt() }.also { ids ->
                    favorites.insertSongs(ids.map { FavoriteListSong(it, songId) })
                }
            }
        }

        try {
            for (listId in listIds) {
                val intent = Intent(context, FavoriteListSongsActivity::class.java).putExtra("LIST_ID", listId)
                ActivityScenario.launch<FavoriteListSongsActivity>(intent).use {
                    fun openFavoriteChords() {
                        val chords = compose.onNodeWithContentDescription(context.getString(R.string.view_chords))
                        compose.waitUntil(5_000) { chords.isDisplayed() }
                        chords.performClick()
                        val transpose = compose.onNodeWithContentDescription(context.getString(R.string.transpose_up))
                        compose.waitUntil(5_000) { transpose.isDisplayed() }
                    }
                    openFavoriteChords()
                    compose.onNodeWithText("Am").assertIsDisplayed()
                    compose.onNodeWithText("Capo 2").performClick()
                    compose.onNodeWithContentDescription(context.getString(R.string.raise_chord_capo)).performClick()
                    InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                    compose.onNodeWithContentDescription(context.getString(R.string.transpose_up)).performClick()
                    compose.onNodeWithContentDescription("Close").performClick()

                    openFavoriteChords()
                    compose.onNodeWithText("Bbm").assertIsDisplayed()
                    compose.onNodeWithText("Capo 3").performClick()
                    compose.onNodeWithContentDescription(context.getString(R.string.reset_chord_capo)).performClick()
                    InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
                    compose.onNodeWithContentDescription("Close").performClick()
                    openFavoriteChords()
                    compose.onNodeWithText("Capo 2").assertIsDisplayed()
                    compose.onNodeWithText("Bbm").assertIsDisplayed()
                    compose.onNodeWithContentDescription("Close").performClick()
                }
            }
        } finally {
            runBlocking {
                listIds.forEach { id -> favorites.getById(id)?.let { favorites.delete(it) } }
                database.songDao().deleteSongById(songId)
            }
        }
    }

    private val markup =
        """{"version":1,"title":"Rehearsal","details":["Capo 2"],"lines":[{"kind":"chords","runs":[{"text":"Am"}]}]}"""

    private fun openSheet(
        style: DisplayStyle, semitones: Int = 0, songId: String? = null, capo: Int? = null, transposeCapo: Boolean = false
    ): ActivityScenario<ChordsViewerActivity> {
        val intent = Intent(context, ChordsViewerActivity::class.java).apply {
            putExtra("STYLE", style)
            if (songId != null) putExtra("SONG_ID", songId)
            putExtra(EXTRA_CHORD_TRANSPOSITION, semitones)
            if (capo != null) putExtra(EXTRA_CHORD_CAPO, capo)
            if (transposeCapo) putExtra(EXTRA_TRANSPOSE_CAPO, true)
            putExtra(EXTRA_CHORD_MARKUP, markup)
        }
        return ActivityScenario.launch(intent)
    }
}
