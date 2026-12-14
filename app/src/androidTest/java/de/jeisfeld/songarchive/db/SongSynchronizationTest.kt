package de.jeisfeld.songarchive.db

import android.app.Application
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.jeisfeld.songarchive.sync.ApiService
import de.jeisfeld.songarchive.sync.CheckUpdateResponse
import de.jeisfeld.songarchive.sync.ChordFallbacks
import de.jeisfeld.songarchive.sync.SongResponse
import de.jeisfeld.songarchive.sync.SyncResponse
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.coroutines.resume
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SongSynchronizationTest {
    private val application = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
    private lateinit var database: AppDatabase
    private lateinit var filesDir: File
    private lateinit var viewModel: SongViewModel

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(application, AppDatabase::class.java).build()
        filesDir = Files.createTempDirectory(application.cacheDir.toPath(), "song-sync-test-").toFile()
    }

    @After
    fun tearDown() {
        if (::viewModel.isInitialized) viewModel.viewModelScope.cancel()
        database.close()
        filesDir.deleteRecursively()
    }

    @Test
    fun startupSyncRecordsFallbackRevisionAndRefreshesChordRowsBeforeCompleting() = runBlocking {
        val archive = chordZip()
        val oldMetadata = AppMetadata(numberOfTabs = 1, chordsZipSize = 10, language = "de", defaultNetworkConnection = 5)
        database.appMetadataDao().insert(oldMetadata)
        database.songDao().insertSong(existingSong)
        val audioConfig = """{"repeat":{"start":2,"end":3}}"""
        val api = ArchiveApi(archive, audioConfig = audioConfig)
        viewModel = SongViewModel(application, database, api, filesDir) { false }

        withTimeout(10_000) { viewModel.songs.first { it == listOf(existingSong) } }
        assertTrue(awaitResult(viewModel::checkForSongUpdates))
        assertTrue(awaitResult(viewModel::synchronizeDatabaseAndImages))

        val song = viewModel.songs.value.single()
        assertEquals("new.jpg", song.tabfilename)
        assertEquals(audioConfig, song.audioConfig)
        assertTrue(File(filesDir, "chords/${song.tabfilename}").isFile)
        assertEquals(1, viewModel.chordRefreshKey.value)
        assertEquals(
            oldMetadata.copy(chordFallbackRevision = "fallback-current", audioConfigRevision = "audio-current"),
            database.appMetadataDao().get()
        )
        assertFalse(awaitResult(viewModel::checkForSongUpdates))
    }

    @Test
    fun catalogWithoutFallbackManifestLeavesInstalledSongsAndImagesInPlace() = runBlocking {
        val oldMetadata = AppMetadata(numberOfTabs = 1, chordsZipSize = 10)
        database.appMetadataDao().insert(oldMetadata)
        database.songDao().insertSong(existingSong)
        val images = File(filesDir, "chords").apply { mkdir() }
        File(images, "old.jpg").writeText("old image")
        val api = ArchiveApi(chordZip(), fallbacks = null)
        viewModel = SongViewModel(application, database, api, filesDir) { false }

        assertFalse(awaitResult(viewModel::synchronizeDatabaseAndImages))
        assertEquals(0, api.fallbackDownloads)
        assertEquals(oldMetadata, database.appMetadataDao().get())
        assertEquals(listOf(existingSong), database.songDao().getAllSongs())
        assertEquals("old image", File(images, "old.jpg").readText())
    }

    @Test
    fun textRevisionUpdatesCatalogWithAnUnchangedInstalledZip() = runBlocking {
        val archive = chordZip()
        val oldMetadata = AppMetadata(
            numberOfTabs = 1, chordMarkupRevision = "previous", chordFallbackRevision = "fallback-current"
        )
        database.appMetadataDao().insert(oldMetadata)
        database.songDao().insertSong(existingSong)
        val images = File(filesDir, "chords").apply { mkdir() }
        File(images, "new.jpg").writeText("installed image")
        val api = ArchiveApi(archive, textRevision = "current")
        viewModel = SongViewModel(application, database, api, filesDir) { false }

        assertTrue(awaitResult(viewModel::checkForSongUpdates))
        assertTrue(awaitResult(viewModel::synchronizeDatabaseAndImages))

        assertEquals(0, api.fallbackDownloads)
        assertEquals(sheet, viewModel.songs.value.single().chordmarkup)
        assertEquals("installed image", File(images, "new.jpg").readText())
        assertEquals(0, viewModel.chordRefreshKey.value)
        assertEquals(oldMetadata.copy(chordMarkupRevision = "current"), database.appMetadataDao().get())
        assertFalse(awaitResult(viewModel::checkForSongUpdates))

        assertTrue(File(images, "new.jpg").delete())
        assertTrue(awaitResult(viewModel::synchronizeDatabaseAndImages))
        assertEquals(1, api.fallbackDownloads)
        assertEquals("new chord sheet", File(images, "new.jpg").readText())
    }

    @Test
    fun invalidDownloadKeepsPreviousMetadataAndImages() = runBlocking {
        val oldMetadata = AppMetadata(numberOfTabs = 1, chordsZipSize = 10)
        database.appMetadataDao().insert(oldMetadata)
        database.songDao().insertSong(existingSong)
        val images = File(filesDir, "chords").apply { mkdir() }
        File(images, "old.jpg").writeText("old image")
        viewModel = SongViewModel(application, database, ArchiveApi("Server error".toByteArray()), filesDir) { false }

        assertFalse(awaitResult(viewModel::synchronizeDatabaseAndImages))

        assertEquals(oldMetadata, database.appMetadataDao().get())
        assertEquals("old image", File(images, "old.jpg").readText())
        assertEquals(listOf(existingSong), database.songDao().getAllSongs())
        assertEquals(0, viewModel.chordRefreshKey.value)
    }

    @Test
    fun fallbackSyncReplacesFullArchiveKeepsLocalImagesAndSkipsUnchangedDownload() = runBlocking {
        val images = File(filesDir, "chords").apply { mkdir() }
        File(images, "obsolete.jpg").writeText("unused")
        File(images, "local.jpg").writeText("local")
        database.songDao().insertSong(existingSong.copy(id = "Y100", tabfilename = "local.jpg"))
        val api = ArchiveApi(chordZip(), fallbacks = ChordFallbacks("fallback-current", listOf("new.jpg")))
        viewModel = SongViewModel(application, database, api, filesDir) { false }

        assertTrue(awaitResult(viewModel::checkForSongUpdates))
        assertTrue(awaitResult(viewModel::synchronizeDatabaseAndImages))
        assertEquals(setOf("local.jpg", "new.jpg"), images.list()!!.toSet())
        assertEquals("fallback-current", database.appMetadataDao().get()?.chordFallbackRevision)
        assertFalse(awaitResult(viewModel::checkForSongUpdates))

        assertTrue(awaitResult(viewModel::synchronizeDatabaseAndImages))
        assertEquals(1, api.fallbackDownloads)

        api.fallbacks = ChordFallbacks("fallback-changed", listOf("missing.jpg"))
        assertTrue(awaitResult(viewModel::checkForSongUpdates))
        assertFalse(awaitResult(viewModel::synchronizeDatabaseAndImages))
        assertEquals(setOf("local.jpg", "new.jpg"), images.list()!!.toSet())
        assertEquals("fallback-current", database.appMetadataDao().get()?.chordFallbackRevision)
    }

    @Test
    fun pluginInstalledAfterPublicSyncChangesScopeEvenWithIdenticalRevisions() = runBlocking {
        val api = ArchiveApi(chordZip())
        var installed = false
        viewModel = SongViewModel(application, database, api, filesDir) { installed }

        assertTrue(awaitResult(viewModel::synchronizeDatabaseAndImages))
        assertEquals(null, api.downloadUser)
        assertFalse(awaitResult(viewModel::checkForSongUpdates))

        installed = true
        assertTrue(awaitResult(viewModel::checkForSongUpdates))
        assertEquals("private", api.checkUser)
        assertTrue(awaitResult(viewModel::synchronizeDatabaseAndImages))
        assertEquals("private", api.downloadUser)
        assertFalse(awaitResult(viewModel::checkForSongUpdates))

        installed = false
        assertTrue(awaitResult(viewModel::checkForSongUpdates))
        assertEquals(null, api.checkUser)
        assertTrue(awaitResult(viewModel::synchronizeDatabaseAndImages))
        assertEquals(null, api.downloadUser)
        assertFalse(awaitResult(viewModel::checkForSongUpdates))
    }

    private suspend fun awaitResult(action: ((Boolean) -> Unit) -> Unit): Boolean =
        withTimeout(10_000) {
            suspendCancellableCoroutine { continuation ->
                action { continuation.resume(it) }
            }
        }

    private val existingSong = Song(
        id = "0012",
        title = "Existing song",
        lyrics = "Lyrics",
        lyricsShort = null,
        lyricsPaged = null,
        author = "",
        keywords = "",
        chordmarkup = null,
        tabfilename = null,
        mp3filename = null,
        mp3filename2 = null,
        title_normalized = " Existing song",
        lyrics_normalized = " Lyrics",
        author_normalized = " ",
        keywords_normalized = " "
    )

    private fun chordZip(): ByteArray {
        val bytes = ByteArrayOutputStream()
        ZipOutputStream(bytes).use { zip ->
            zip.putNextEntry(ZipEntry("new.jpg"))
            zip.write("new chord sheet".toByteArray())
            zip.closeEntry()
        }
        return bytes.toByteArray()
    }

    private class ArchiveApi(
        private val archive: ByteArray,
        private val textRevision: String? = null,
        var fallbacks: ChordFallbacks? = ChordFallbacks("fallback-current", listOf("new.jpg")),
        private val audioConfig: String? = null
    ) : ApiService {
        private val audioRevision = "audio-current".takeIf { audioConfig != null }
        var checkUser: String? = null
        var downloadUser: String? = null
        var fallbackDownloads = 0
            private set

        override suspend fun fetchAllData(user: String?) = SyncResponse(
            songs = listOf(
                SongResponse("0012", "New chord sheet", "Lyrics", null, null, null, null, sheet.takeIf { textRevision != null }, "new.jpg", null, null, audio_config = audioConfig)
            ),
            meanings = emptyList(),
            song_meanings = emptyList(),
            chord_markup_revision = textRevision,
            chord_fallbacks = fallbacks,
            tab_count = 1.takeIf { fallbacks != null },
            audio_config_revision = audioRevision
        ).also { downloadUser = user }

        override suspend fun checkUpdate(user: String?) =
            CheckUpdateResponse(1, textRevision, fallbacks?.revision, audio_config_revision = audioRevision).also { checkUser = user }

        override suspend fun downloadChordFallbacks(user: String?, revision: String) =
            archive.toResponseBody().also {
                assertEquals(fallbacks?.revision, revision)
                fallbackDownloads++
            }
    }
}

private const val sheet =
    """{"version":1,"title":"Test sheet","details":[],"lines":[{"kind":"chords","runs":[{"text":"Am"}]}]}"""
