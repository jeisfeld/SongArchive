package de.jeisfeld.songarchive.ui.favoritelists

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.jeisfeld.songarchive.R
import de.jeisfeld.songarchive.db.AppDatabase
import de.jeisfeld.songarchive.db.FavoriteList
import de.jeisfeld.songarchive.db.FavoriteListSong
import de.jeisfeld.songarchive.db.Song
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class FavoriteListLinkImportTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test
    fun externalLinkOpensConfirmationAndImportsTheList() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val database = AppDatabase.getDatabase(context)
        val songs = database.songDao()
        val favorites = database.favoriteListDao()
        val name = "Rehearsal ${UUID.randomUUID()}"
        val id = "9876q"
        val song = Song(id, "River", "Sing", null, null, "", "", null, null, null, null, " river", " sing", "", "")
        val originalSong = runBlocking { songs.getSongById(id) }
        if (originalSong == null) runBlocking { songs.insertSong(song) }
        val entry = FavoriteListSong(0, id, customTitle = "Opening song", chordTransposition = -1, chordCapo = 0)
        val link = requireNotNull(FavoriteListLink.create(FavoriteList(name = name, isSorted = true), listOf(entry)))
        val token = link.substringAfter("#favorites=")
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("songarchive://favorites/import#$token"))
                .addCategory(Intent.CATEGORY_BROWSABLE).setPackage(context.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            val confirmation = context.getString(R.string.confirm_import_list, name)
            compose.waitUntil(5_000) { compose.onAllNodesWithText(confirmation).fetchSemanticsNodes().isNotEmpty() }
            compose.onNodeWithText(confirmation).assertIsDisplayed()
            val confirm = hasText(context.getString(R.string.ok)) and isEnabled()
            compose.waitUntil(5_000) { compose.onAllNodes(confirm).fetchSemanticsNodes().isNotEmpty() }
            compose.onNode(confirm).performClick()

            compose.waitUntil(5_000) { runBlocking { favorites.getByName(name) != null } }
            runBlocking {
                val imported = requireNotNull(favorites.getByName(name))
                assertEquals(true, imported.isSorted)
                assertEquals(entry.copy(listId = imported.id), favorites.getSongEntry(imported.id, id))
            }
        } finally {
            runBlocking {
                favorites.getByName(name)?.let { favorites.delete(it) }
                if (originalSong == null) songs.deleteSongById(id)
            }
        }
    }
}
