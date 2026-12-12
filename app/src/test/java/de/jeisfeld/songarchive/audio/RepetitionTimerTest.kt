package de.jeisfeld.songarchive.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RepetitionTimerTest {
    private val timer = RepetitionTimer()

    @Test
    fun finiteLimitCountsPlaybackAcrossPauses() {
        assertFalse(timer.update(0, repeating = true, playing = true, limitMillis = 180_000))
        assertFalse(timer.update(60_000, repeating = true, playing = false, limitMillis = 180_000))
        assertFalse(timer.update(300_000, repeating = true, playing = false, limitMillis = 180_000))
        assertFalse(timer.update(310_000, repeating = true, playing = true, limitMillis = 180_000))
        assertFalse(timer.update(429_999, repeating = true, playing = true, limitMillis = 180_000))
        assertTrue(timer.update(430_000, repeating = true, playing = true, limitMillis = 180_000))
    }

    @Test
    fun infiniteLimitNeverExpiresButChangingTheLimitUsesElapsedTime() {
        assertFalse(timer.update(0, repeating = true, playing = true, limitMillis = null))
        assertFalse(timer.update(3_600_000, repeating = true, playing = true, limitMillis = null))
        assertTrue(timer.update(3_600_000, repeating = true, playing = true, limitMillis = 3_600_000))
    }

    @Test
    fun leavingRepeatOrStartingAnotherRecordingResetsTheTimer() {
        timer.update(0, repeating = true, playing = true, limitMillis = 180_000)
        assertFalse(timer.update(170_000, repeating = false, playing = true, limitMillis = 180_000))
        timer.update(180_000, repeating = true, playing = true, limitMillis = 180_000)
        assertFalse(timer.update(350_000, repeating = true, playing = true, limitMillis = 180_000))

        timer.reset()
        assertFalse(timer.update(360_000, repeating = true, playing = true, limitMillis = 180_000))
        assertFalse(timer.update(539_999, repeating = true, playing = true, limitMillis = 180_000))
        assertTrue(timer.update(540_000, repeating = true, playing = true, limitMillis = 180_000))
    }

    @Test
    fun multiPartRepeatDefersExpiryUntilTheLastPartStartsPlaying() {
        val sequence = AudioRepeatSequence(
            listOf(AudioRepeatSection(5_000, 10_000), AudioRepeatSection(15_000, 20_000, 500))
        )
        val intro = RecordingPart.Body(0, 20_000)
        val first = RecordingPart.Body(5_000, 10_000, repeatIndex = 0)
        val intoLast = RecordingPart.Overlap(1, sequence.crossfades().getValue(1))
        val last = RecordingPart.Body(15_250, 20_000, repeatIndex = 1)
        fun check(now: Long, part: RecordingPart) =
            timer.update(
                now, repeating = true, playing = true, limitMillis = 180_000,
                canEndRepetition = sequence.canEndRepetition(part)
            )

        assertFalse(check(0, intro))
        assertFalse(check(180_000, first))
        assertFalse(check(181_000, intoLast))
        assertTrue(check(181_250, last))
    }

    @Test
    fun wholeSongAndSingleSectionRepeatCanExpireDuringTheFirstPass() {
        val intro = RecordingPart.Body(0, 20_000)
        val singleSection = AudioRepeatSequence(listOf(AudioRepeatSection(5_000, 20_000)))

        val wholeSong: AudioRepeatSequence? = null
        assertTrue(wholeSong.canEndRepetition(intro))
        assertTrue(singleSection.canEndRepetition(intro))
    }

    @Test
    fun acceptsPositiveFractionalMinutesWithEitherSeparatorAndNoMinuteRangeLimit() {
        val dot = RepetitionDuration.parseMinutes("0.5")
        assertEquals(dot, RepetitionDuration.parseMinutes("0,5"))
        assertEquals(30_000L, RepetitionDuration.limitMillis(dot))
        assertEquals(4_350_000L, RepetitionDuration.limitMillis(RepetitionDuration.parseMinutes("72.5")))
        assertEquals(1L, RepetitionDuration.limitMillis(RepetitionDuration.parseMinutes(".000001")))
        assertEquals(Long.MAX_VALUE, RepetitionDuration.limitMillis(RepetitionDuration.parseMinutes("10000000000000000000")))
        for (invalid in listOf("", "0", "-1", "3,4.5", "NaN", "Infinity")) {
            assertNull(invalid, RepetitionDuration.parseMinutes(invalid))
        }
    }

    @Test
    fun halfMinuteLimitExpiresAfterThirtySeconds() {
        val limit = RepetitionDuration.limitMillis(RepetitionDuration.parseMinutes("0,5"))
        assertFalse(timer.update(0, repeating = true, playing = true, limitMillis = limit))
        assertFalse(timer.update(29_999, repeating = true, playing = true, limitMillis = limit))
        assertTrue(timer.update(30_000, repeating = true, playing = true, limitMillis = limit))
    }


    @Test
    fun finiteLimitReservesTheAudioAfterTheFinalRepeatBoundary() {
        val sequence = AudioRepeatSequence(
            listOf(AudioRepeatSection(10_000, 30_000), AudioRepeatSection(40_000, 230_000))
        )
        val cutoff = sequence.repetitionCutoffMillis(480_000, recordingDurationMillis = 240_000)
        assertEquals(470_000L, cutoff)

        timer.update(0, repeating = true, playing = true, limitMillis = cutoff)
        assertFalse(timer.update(469_999, repeating = true, playing = true, limitMillis = cutoff))
        assertFalse(timer.update(470_000, repeating = true, playing = true, limitMillis = cutoff, canEndRepetition = false))
        assertTrue(timer.update(470_000, repeating = true, playing = true, limitMillis = cutoff))
    }

    @Test
    fun endingAllowanceRespectsInfiniteLimitsAndUnknownDurations() {
        val sequence = AudioRepeatSequence(listOf(AudioRepeatSection(1000, 230_000)))
        val wholeSong: AudioRepeatSequence? = null

        assertNull(sequence.repetitionCutoffMillis(null, recordingDurationMillis = 240_000))
        assertEquals(480_000L, sequence.repetitionCutoffMillis(480_000, recordingDurationMillis = -1))
        assertEquals(480_000L, sequence.repetitionCutoffMillis(480_000, recordingDurationMillis = 225_000))
        assertEquals(480_000L, wholeSong.repetitionCutoffMillis(480_000, recordingDurationMillis = 240_000))
        assertEquals(0L, sequence.repetitionCutoffMillis(5000, recordingDurationMillis = 240_000))
    }

}
