package de.jeisfeld.songarchive.audio

import de.jeisfeld.songarchive.audio.RecordingPart.Body
import de.jeisfeld.songarchive.audio.RecordingPart.Overlap
import org.junit.Assert.assertEquals
import org.junit.Test

class RepeatPlaybackPlanTest {
    private val section = AudioRepeatSection(48_300, 72_400, 2_500)
    private val fade = requireNotNull(section.crossfade())
    private val firstPass = Body(0, 71_150)
    private val loop = Body(49_550, 71_150)

    @Test
    fun enablingRepeatOnlyChangesTheEndOfThePlayingBody() {
        val plan = planRepeatPlayback(Body(0), 60_000, section, fade)

        assertEquals(firstPass, plan.current)
        assertEquals(listOf(Overlap(fade), loop), plan.upcoming)
    }

    @Test
    fun aLateModeChangeKeepsPlayingWithoutJumpingBack() {
        assertEquals(
            RepeatPlaybackPlan(Body(0, 72_400), listOf(loop)),
            planRepeatPlayback(Body(0), 71_800, section, fade)
        )
        assertEquals(
            RepeatPlaybackPlan(Body(0), listOf(loop)),
            planRepeatPlayback(Body(0), 80_000, section, fade)
        )
    }

    @Test
    fun turningOffRepeatBeforeTheCrossfadeContinuesAtTheExistingCut() {
        val plan = planRepeatPlayback(firstPass, 68_000, section = null, fade = null)

        assertEquals(firstPass, plan.current)
        assertEquals(listOf(Body(71_150)), plan.upcoming)
    }

    @Test
    fun turningOffRepeatDuringAnOverlapLetsTheBlendFinish() {
        val overlap = Overlap(fade)
        val plan = planRepeatPlayback(overlap, 72_000, section = null, fade = null)

        assertEquals(overlap, plan.current)
        assertEquals(listOf(Body(49_550)), plan.upcoming)
    }

    @Test
    fun continuingTheRepeatKeepsTheNextBodyAndQueuesAnotherOverlap() {
        val overlap = Overlap(fade)
        val plan = planRepeatPlayback(overlap, 72_000, section, fade)

        assertEquals(overlap, plan.current)
        assertEquals(listOf(loop, overlap, loop), plan.upcoming)
    }
}
