package de.jeisfeld.songarchive.audio

import de.jeisfeld.songarchive.db.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OfflineAudioTest {
    @get:Rule
    val files = TemporaryFolder()

    @Test
    fun aVersionChangeReplacesTheRecordingEvenWhenTheLengthIsUnchanged() {
        val target = files.newFile("current.mp3")
        val staged = files.newFile("update.part")
        val old = RemoteAudio("song.mp3", 3, 1_700_000_000, 1_700_000_000)
        val updated = old.copy(version = old.version + 1)

        staged.writeText("old")
        installAudioFile(staged, target, old.modifiedMillis)
        assertTrue(old.matches(target))
        assertFalse(updated.matches(target))

        files.newFile("new.part").apply {
            writeText("new")
            installAudioFile(this, target, updated.modifiedMillis)
        }
        assertTrue(updated.matches(target))
        assertFalse(staged.exists())
        assertEquals("new", target.readText())
    }

    @Test
    fun aMissingOrTruncatedRecordingNeedsDownloading() {
        val target = files.newFile()
        val recording = RemoteAudio("song.mp3", 4, 1_700_000_000, 1_700_000_000)
        target.writeText("bad")
        assertTrue(target.setLastModified(recording.modifiedMillis))
        assertFalse(recording.matches(target))
        assertTrue(target.delete())
        assertFalse(recording.matches(target))
    }

    @Test
    fun cleanupRemovesRecordingsAbsentFromTheManifest() {
        val retained = files.newFile("${audioKey("current.mp3")}.mp3")
        val removed = files.newFile("${audioKey("old.mp3")}.mp3")
        val unrelated = files.newFile("unrelated.mp3")
        val staging = files.newFolder("partial")

        pruneAudioFiles(files.root, listOf("current.mp3"))

        assertTrue(retained.exists())
        assertFalse(removed.exists())
        assertTrue(unrelated.exists())
        assertTrue(staging.isDirectory)

        pruneAudioFiles(files.root, emptyList())

        assertFalse(retained.exists())
        assertTrue(unrelated.exists())
    }

    @Test
    fun aDownloadedAlternateMakesTheSongPlayableOffline() {
        val song = Song(
            id = "123", title = "Example", lyrics = "", lyricsShort = null, lyricsPaged = null,
            author = "", keywords = "", chordmarkup = null, tabfilename = null,
            mp3filename = "primary.mp3", mp3filename2 = "alternate.mp3",
            title_normalized = "example", lyrics_normalized = "", author_normalized = "", keywords_normalized = ""
        )

        assertFalse(song.canPlayAudio(online = false, downloads = emptyMap()))
        assertTrue(song.canPlayAudio(online = true, downloads = emptyMap()))
        assertTrue(song.canPlayAudio(online = false, downloads = mapOf(audioKey("alternate.mp3") to 10L)))
    }

    @Test
    fun recordingNamesAreEncodedAsOneUrlSegment() {
        val url = audioUrl("Grüße + #1.mp3")
        assertEquals(listOf("audio", "songs", "Grüße + #1.mp3"), url.pathSegments)
        assertEquals("$AUDIO_HOST/audio/songs/Gr%C3%BC%C3%9Fe%20+%20%231.mp3", url.toString())
    }
}
