package de.jeisfeld.songarchive.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AudioRepeatSectionTest {
    @Test
    fun parsesSecondBasedBoundariesAndAllowsFutureAudioOptions() {
        val section = parseAudioRepeatConfiguration(
            """{"repeat":{"start":34.567,"end":56.432,"crossfade":0.1},"futureOption":true}"""
        )?.regular
        assertEquals(AudioRepeatSection(34_567, 56_432, 100), section?.parts?.single())
        assertEquals(AudioRepeatSection(0, 1_200), parseAudioRepeatConfiguration("""{"repeat":{"start":0,"end":1.2}}""")?.regular?.parts?.single())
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
            """{"repeat":{"start":0,"end":3,}}""",
            """{"repeat":{"parts":[]}}""",
            """{"repeat":{"parts":{"start":1,"end":2}}}""",
            """{"repeat":{"parts":[{"start":1,"end":2},{"start":4,"end":3}]}}"""
        )) {
            assertNull(config, parseAudioRepeatConfiguration(config))
        }
    }

    @Test
    fun aTwoPointFiveSecondFadeUsesWindowsCenteredOnBothCuts() {
        val section = parseAudioRepeatConfiguration("""{"repeat":{"start":48.3,"end":72.4,"crossfade":2.5}}""")?.regular
        val fade = requireNotNull(section?.crossfades()?.get(0))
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
        for (section in listOf(
            AudioRepeatSection(1_000, 6_000, 2_500),
            AudioRepeatSection(5_000, 6_000, 2_500),
            AudioRepeatSection(5_000, 6_000)
        )) {
            assertEquals(emptyMap<Int, LoopCrossfade>(), AudioRepeatSequence(listOf(section)).crossfades())
        }
    }

    @Test
    fun eachPartSetsTheFadeIntoItFromThePreviousPart() {
        val sequence = requireNotNull(parseAudioRepeatConfiguration(
            """{"repeat":{"parts":[{"start":5,"end":10,"crossfade":1},{"start":15,"end":20,"crossfade":0.5}]}}"""
        )?.regular)
        assertEquals(20_000L, sequence.firstPassEndMillis)
        assertEquals(
            mapOf(0 to LoopCrossfade(5_000, 20_000, 500, 500), 1 to LoopCrossfade(15_000, 10_000, 250, 250)),
            sequence.crossfades()
        )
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
        val section = AudioRepeatSequence(listOf(AudioRepeatSection(34_567, 56_432)))
        assertEquals(12_000L, section.recordingSeekPosition(12_000))
        assertEquals(35_000L, section.recordingSeekPosition(35_000))
        assertEquals(34_567L, section.recordingSeekPosition(56_432))
        assertEquals(34_567L, section.recordingSeekPosition(60_000))
    }

    @Test
    fun seekingDuringTheCycleKeepsThePartIdentityWhenIntervalsOverlap() {
        val sequence = AudioRepeatSequence(listOf(AudioRepeatSection(5_000, 10_000), AudioRepeatSection(8_000, 12_000)))
        assertEquals(1, sequence.repeatIndexAt(9_000, preferredIndex = 1))
        assertEquals(0, sequence.repeatIndexAt(6_000, preferredIndex = 1))
        assertNull(sequence.repeatIndexAt(4_000, preferredIndex = 1))
    }

}
