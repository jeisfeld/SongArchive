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
}
