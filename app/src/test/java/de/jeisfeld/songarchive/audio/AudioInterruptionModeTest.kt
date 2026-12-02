package de.jeisfeld.songarchive.audio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AudioInterruptionModeTest {
    @Test
    fun reducedVolumeOnlyAppliesWhenAndroidAllowsDucking() {
        assertNull(AudioInterruptionMode.DUCK.rewindOnFocusLoss(canDuck = true))
        assertEquals(0L, AudioInterruptionMode.DUCK.rewindOnFocusLoss(canDuck = false))
    }

    @Test
    fun pauseModesUseTheSelectedRewindForTransientFocusLoss() {
        val modes = mapOf(
            AudioInterruptionMode.PAUSE to 0L,
            AudioInterruptionMode.REWIND_ONE_SECOND to 1000L,
            AudioInterruptionMode.REWIND_THREE_SECONDS to 3000L,
            AudioInterruptionMode.REWIND_FIVE_SECONDS to 5000L
        )
        for ((mode, rewindMillis) in modes) {
            assertEquals(rewindMillis, mode.rewindOnFocusLoss(canDuck = true))
            assertEquals(rewindMillis, mode.rewindOnFocusLoss(canDuck = false))
        }
    }

    @Test
    fun rewindStopsAtTheBeginningOfTheRecording() {
        assertEquals(7000L, interruptionResumePosition(10000L, 3000L))
        assertEquals(0L, interruptionResumePosition(2000L, 3000L))
    }
}
