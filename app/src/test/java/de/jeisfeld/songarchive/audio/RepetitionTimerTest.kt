package de.jeisfeld.songarchive.audio

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RepetitionTimerTest {
    private val timer = RepetitionTimer()

    @Test
    fun finiteLimitCountsPlaybackAcrossPauses() {
        assertFalse(timer.update(0, repeating = true, playing = true, limitMinutes = 3))
        assertFalse(timer.update(60_000, repeating = true, playing = false, limitMinutes = 3))
        assertFalse(timer.update(300_000, repeating = true, playing = false, limitMinutes = 3))
        assertFalse(timer.update(310_000, repeating = true, playing = true, limitMinutes = 3))
        assertFalse(timer.update(429_999, repeating = true, playing = true, limitMinutes = 3))
        assertTrue(timer.update(430_000, repeating = true, playing = true, limitMinutes = 3))
    }

    @Test
    fun infiniteLimitNeverExpiresButChangingTheLimitUsesElapsedTime() {
        assertFalse(timer.update(0, repeating = true, playing = true, limitMinutes = RepetitionDuration.INFINITE))
        assertFalse(timer.update(3_600_000, repeating = true, playing = true, limitMinutes = RepetitionDuration.INFINITE))
        assertTrue(timer.update(3_600_000, repeating = true, playing = true, limitMinutes = 60))
    }

    @Test
    fun leavingRepeatOrStartingAnotherRecordingResetsTheTimer() {
        timer.update(0, repeating = true, playing = true, limitMinutes = 3)
        assertFalse(timer.update(170_000, repeating = false, playing = true, limitMinutes = 3))
        timer.update(180_000, repeating = true, playing = true, limitMinutes = 3)
        assertFalse(timer.update(350_000, repeating = true, playing = true, limitMinutes = 3))

        timer.reset()
        assertFalse(timer.update(360_000, repeating = true, playing = true, limitMinutes = 3))
        assertFalse(timer.update(539_999, repeating = true, playing = true, limitMinutes = 3))
        assertTrue(timer.update(540_000, repeating = true, playing = true, limitMinutes = 3))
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
                now, repeating = true, playing = true, limitMinutes = 3,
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

}
