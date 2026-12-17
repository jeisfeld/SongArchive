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
    fun configuredRepeatCyclesThroughBothStylesAndRestoresThePreviousMode() {
        val config = requireNotNull(parseAudioRepeatConfiguration(
            """{"repeat":{"start":2,"end":11,"parts2":[{"start":5,"end":8},{"start":10,"end":15}]}}"""
        ))
        for (off in listOf(PlaybackMode.STOP, PlaybackMode.NEXT)) {
            val regular = PlaybackSelection(off, RepeatStyle.INDIVIDUAL).cycleConfiguredRepeat(config, off)
            assertEquals(PlaybackSelection(PlaybackMode.REPEAT, RepeatStyle.REGULAR), regular)
            assertEquals(AudioRepeatSection(2_000, 11_000), config.sequenceFor(regular.repeatStyle)?.parts?.single())
            val individual = regular.cycleConfiguredRepeat(config, off)
            assertEquals(PlaybackSelection(PlaybackMode.REPEAT, RepeatStyle.INDIVIDUAL), individual)
            assertEquals(2, config.sequenceFor(individual.repeatStyle)?.parts?.size)
            assertEquals(off, individual.cycleConfiguredRepeat(config, off).mode)
        }
    }

    @Test
    fun aSongWithOneConfiguredStyleTogglesDirectlyBackToThePreviousMode() {
        val parts = listOf(AudioRepeatSection(5_000, 10_000))
        val regular = AudioRepeatConfiguration(AudioRepeatSequence(parts), individual = null)
        val individual = AudioRepeatConfiguration(regular = null, individual = AudioRepeatSequence(parts, repeatEachPart = true))
        for ((config, style) in listOf(regular to RepeatStyle.REGULAR, individual to RepeatStyle.INDIVIDUAL)) {
            val active = PlaybackSelection(PlaybackMode.NEXT, RepeatStyle.REGULAR)
                .cycleConfiguredRepeat(config, PlaybackMode.NEXT)
            assertEquals(PlaybackSelection(PlaybackMode.REPEAT, style), active)
            assertEquals(config.sequenceFor(style), config.sequenceFor(RepeatStyle.REGULAR))
            assertEquals(config.sequenceFor(style), config.sequenceFor(RepeatStyle.INDIVIDUAL))
            assertEquals(PlaybackMode.NEXT, active.cycleConfiguredRepeat(config, PlaybackMode.NEXT).mode)
            assertEquals(PlaybackMode.STOP, active.cycleConfiguredRepeat(config, null).mode)
        }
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
    fun recordingsUseIndependentRepeatConfigurations() {
        val current = song("2", alternate = true).copy(audioConfig = """
            {"repeat":{"start":2,"end":11},"repeat2":{"parts2":[{"start":6,"end":15}]}}
        """.trimIndent())

        assertEquals(AudioRepeatSection(2_000, 11_000), current.audioRepeatConfiguration(0)?.regular?.parts?.single())
        val alternate = current.audioRepeatConfiguration(1)
        assertNull(alternate?.regular)
        assertEquals(AudioRepeatSection(6_000, 15_000), alternate?.individual?.parts?.single())
        assertEquals(alternate, current.copy(mp3filename = " ").audioRepeatConfiguration(0))
    }

    @Test
    fun anAlternateRecordingWithoutRepeat2UsesWholeRecordingPlayback() {
        val current = song("2", alternate = true).copy(audioConfig = """{"repeat":{"start":2,"end":11}}""")

        assertNull(current.audioRepeatConfiguration(1))
        assertNull(current.copy(mp3filename = null).audioRepeatConfiguration(0))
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
