package de.jeisfeld.songarchive.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AudioRepeatSectionTest {
    @Test
    fun parsesSecondBasedBoundariesAndAllowsFutureAudioOptions() {
        val section = parseAudioRepeatSection(
            """{"repeat":{"start":34.567,"end":56.432,"crossfade":0.1},"futureOption":true}"""
        )
        assertEquals(AudioRepeatSection(34_567, 56_432, 100), section)
        assertEquals(AudioRepeatSection(0, 1_200), parseAudioRepeatSection("""{"repeat":{"start":0,"end":1.2}}"""))
    }

    @Test
    fun invalidOrMissingRepeatConfigurationFallsBackToTheWholeRecording() {
        for (config in listOf(
            null,
            "{}",
            "[]",
            """{"repeat":{"start":"0","end":1}}""",
            """{"repeat":{"start":-1,"end":1}}""",
            """{"repeat":{"start":0,"end":0.0001}}""",
            """{"repeat":{"start":2,"end":1}}""",
            """{"repeat":{"start":0,"end":1,"crossfade":null}}""",
            """{"repeat":{"start":0,"end":1,"crossfade":-1}}""",
            """{"repeat":{"start":0,"end":1e999}}""",
            """{"repeat":{"start":0,"end":3,}}"""
        )) {
            assertNull(config, parseAudioRepeatSection(config))
        }
    }

    @Test
    fun aTwoPointFiveSecondFadeUsesWindowsCenteredOnBothCuts() {
        val section = parseAudioRepeatSection("""{"repeat":{"start":48.3,"end":72.4,"crossfade":2.5}}""")
        val fade = requireNotNull(section?.crossfade())
        assertEquals(47_050L, fade.incomingStartMillis)
        assertEquals(71_150L, fade.outgoingStartMillis)
        assertEquals(2_500L, fade.lengthMillis)
        assertEquals(49_550L, fade.loopBodyStartMillis)
        assertEquals(72_399L, fade.recordingPosition(72_399))
        assertEquals(48_300L, fade.recordingPosition(72_400))
        assertEquals(49_550L, fade.recordingPosition(73_650))
    }

    @Test
    fun aFadeThatDoesNotFitLeavesTheDirectLoopAvailable() {
        assertNull(AudioRepeatSection(1_000, 6_000, 2_500).crossfade())
        assertNull(AudioRepeatSection(5_000, 6_000, 2_500).crossfade())
        assertNull(AudioRepeatSection(5_000, 6_000).crossfade())
    }

    @Test
    fun theMixerBlendsEachStereoChannelAndPreservesBothEnds() {
        val mixed = mixLoopPcm(
            tail = shortArrayOf(1000, -1000, 1000, -1000, 1000, -1000),
            head = shortArrayOf(-1000, 2000, -1000, 2000, -1000, 2000),
            channels = 2
        )
        assertArrayEquals(shortArrayOf(1000, -1000, 0, 500, -1000, 2000), mixed)
    }

    @Test
    fun fullRecordingSeekKeepsIntroPositionsAndWrapsAtTheLoopEnd() {
        val section = AudioRepeatSection(34_567, 56_432)
        assertEquals(12_000L, section.recordingSeekPosition(12_000))
        assertEquals(35_000L, section.recordingSeekPosition(35_000))
        assertEquals(34_567L, section.recordingSeekPosition(56_432))
        assertEquals(34_567L, section.recordingSeekPosition(60_000))
    }
}
