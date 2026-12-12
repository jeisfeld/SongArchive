package de.jeisfeld.songarchive.audio

import de.jeisfeld.songarchive.db.Song
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackQueueTest {
    @Test
    fun notificationModeCyclesThroughAllPlaybackModes() {
        assertEquals(PlaybackMode.REPEAT, PlaybackMode.STOP.cycle())
        assertEquals(PlaybackMode.NEXT, PlaybackMode.REPEAT.cycle())
        assertEquals(PlaybackMode.STOP, PlaybackMode.NEXT.cycle())
    }

    @Test
    fun repeatToggleRestoresTheLastNonRepeatMode() {
        assertEquals(PlaybackMode.REPEAT, PlaybackMode.NEXT.repeatToggleTarget(null))
        assertEquals(PlaybackMode.REPEAT, PlaybackMode.STOP.repeatToggleTarget(PlaybackMode.STOP))
        assertEquals(PlaybackMode.NEXT, PlaybackMode.REPEAT.repeatToggleTarget(PlaybackMode.NEXT))
        assertEquals(PlaybackMode.STOP, PlaybackMode.REPEAT.repeatToggleTarget(PlaybackMode.STOP))
        assertEquals(PlaybackMode.STOP, PlaybackMode.REPEAT.repeatToggleTarget(null))
    }

    @Test
    fun nextSwitchesOrStopsInStopModeAndRestartsInRepeatMode() {
        assertEquals(NextAction.SWITCH_OR_STOP, PlaybackMode.STOP.nextAction(false, seekable = false))
        assertEquals(NextAction.SWITCH_OR_STOP, PlaybackMode.STOP.nextAction(true, seekable = true))
        assertEquals(NextAction.RESTART, PlaybackMode.REPEAT.nextAction(true, seekable = true))
        assertEquals(NextAction.UNAVAILABLE, PlaybackMode.REPEAT.nextAction(true, seekable = false))
        assertEquals(NextAction.ADVANCE, PlaybackMode.NEXT.nextAction(true, seekable = false))
        assertEquals(NextAction.UNAVAILABLE, PlaybackMode.NEXT.nextAction(false, seekable = true))
    }

    @Test
    fun otherRecordingCanSwitchInEitherDirection() {
        val current = song("2", alternate = true)
        assertEquals(IndexedValue(1, "2-alt.mp3"), current.otherAudioTrack(0))
        assertEquals(IndexedValue(0, "2.mp3"), current.otherAudioTrack(1))
    }

    @Test
    fun noOtherRecordingExistsWhenTheSongHasOnlyOneRecording() {
        assertNull(song("2").otherAudioTrack(0))
        assertNull(song("2", alternate = true).copy(mp3filename = null).otherAudioTrack(0))
    }

    @Test
    fun playsPrimaryAndAlternateInOrderBeforeContinuingToAnotherSong() = runBlocking {
        val first = song("2", alternate = true)
        val second = song("7", alternate = true)
        val last = song("1")
        val catalog = listOf(first, second, last).associateBy(Song::id)
        val queue = PlaybackQueue(listOf("9", "2", "7", "1"), first.id)

        assertTrue(queue.hasNext(first, 0))
        assertEquals(first to Recording("2-alt.mp3", 1), queue.next(first, 0, catalog::get, ::Recording))
        assertEquals(second to Recording("7.mp3", 0), queue.next(first, 1, catalog::get, ::Recording))
        assertEquals(second to Recording("7-alt.mp3", 1), queue.next(second, 0, catalog::get, ::Recording))
        assertEquals(last to Recording("1.mp3", 0), queue.next(second, 1, catalog::get, ::Recording))
        assertFalse(queue.hasNext(last, 0))
        assertNull(queue.next(last, 0, catalog::get, ::Recording))
    }

    @Test
    fun previousVisitsRecordingsInReverseOrderAndSkipsMissingSongs() = runBlocking {
        val first = song("1", alternate = true)
        val last = song("3", alternate = true)
        val catalog = listOf(first, last).associateBy(Song::id)
        val queue = PlaybackQueue(listOf("1", "removed", "3"), last.id)

        assertTrue(queue.hasPrevious(1))
        assertEquals(last to Recording("3.mp3", 0), queue.previous(last, 1, catalog::get, ::Recording))
        assertEquals(first to Recording("1-alt.mp3", 1), queue.previous(last, 0, catalog::get, ::Recording))
        assertEquals(first to Recording("1.mp3", 0), queue.previous(first, 1, catalog::get, ::Recording))
        assertFalse(queue.hasPrevious(0))
        assertEquals(first to Recording("1-alt.mp3", 1), queue.next(first, 0, catalog::get, ::Recording))
        assertEquals(last to Recording("3.mp3", 0), queue.next(first, 1, catalog::get, ::Recording))
    }

    @Test
    fun exhaustingNextKeepsTheCurrentPositionForBackNavigation() = runBlocking {
        val current = song("2")
        val queue = PlaybackQueue(listOf("1", "2", "missing"), current.id)

        assertNull(queue.next<Recording>(current, 0, { song(it) }) { _, _ -> null })
        assertFalse(queue.hasNext(current, 0))
        val previous = queue.previous(current, 0, { song(it) }, ::Recording)
        assertEquals(song("1") to Recording("1.mp3", 0), previous)
        assertEquals(current to Recording("2.mp3", 0), queue.next(song("1"), 0, { song(it) }, ::Recording))
    }

    @Test
    fun skipsUnavailableRecordingsAndCanPlayAnOfflineAlternate() = runBlocking {
        val start = song("start", alternate = true)
        val downloaded = song("downloaded", alternate = true)
        val queue = PlaybackQueue(listOf("start", "removed", "online-only", "downloaded"), start.id)

        val next = queue.next(
            start,
            0,
            getSong = { id -> if (id == "removed") null else if (id == "downloaded") downloaded else song(id) },
            findRecording = { filename, index ->
                Recording(filename, index).takeIf { filename == "downloaded-alt.mp3" }
            }
        )

        assertEquals(downloaded to Recording("downloaded-alt.mp3", 1), next)
        assertNull(queue.next(downloaded, 1, { song(it) }, ::Recording))
    }

    @Test
    fun standaloneSongCanPlayBothRecordingsWithoutStartingAnUnrelatedQueue() = runBlocking {
        val current = song("other", alternate = true)
        val queue = PlaybackQueue(listOf("1", "2"), current.id)

        assertTrue(queue.hasNext(current, 0))
        assertEquals(current to Recording("other-alt.mp3", 1), queue.next(current, 0, { song(it) }, ::Recording))
        assertNull(queue.next(current, 1, { song(it) }, ::Recording))
    }

    @Test
    fun includesSongsWithOnlyAnAlternateRecording() {
        val songs = listOf(
            song("3"),
            song("1").copy(mp3filename = null),
            song("2", alternate = true).copy(mp3filename = null)
        )

        assertEquals(listOf("3", "2"), songs.audioQueueIds())
    }

    private data class Recording(val filename: String, val index: Int)

    private fun song(id: String, alternate: Boolean = false) = Song(
        id = id, title = id, lyrics = "", lyricsShort = null, lyricsPaged = null,
        author = "", keywords = "", chordmarkup = null, tabfilename = null,
        mp3filename = "$id.mp3", mp3filename2 = if (alternate) "$id-alt.mp3" else null,
        title_normalized = id, lyrics_normalized = "", author_normalized = "", keywords_normalized = ""
    )
}
