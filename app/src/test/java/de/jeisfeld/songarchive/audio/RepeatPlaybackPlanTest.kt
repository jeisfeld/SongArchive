package de.jeisfeld.songarchive.audio

import de.jeisfeld.songarchive.audio.RecordingPart.Body
import de.jeisfeld.songarchive.audio.RecordingPart.Overlap
import org.junit.Assert.assertEquals
import org.junit.Test

class RepeatPlaybackPlanTest {
    @Test
    fun lateCrossfadePlanningCanSeeTheSecondIndividualPartAfterSwitchingToASingleLoop() {
        val regular = AudioRepeatSequence(listOf(AudioRepeatSection(5_000, 30_000, 1_000)))
        val fades = regular.crossfades()
        val oldClip = Body(15_000, 20_000, repeatIndex = 1, repeatPass = 3)
        val fade = fades.getValue(0)

        assertEquals(
            RepeatPlaybackPlan(
                Body(15_000, 20_000),
                listOf(Body(20_000, 29_500), Overlap(0, fade), Body(5_500, 29_500, repeatIndex = 0))
            ),
            planRepeatPlayback(oldClip, 18_000, regular, fades)
        )
    }

    @Test
    fun anOverlapFromThePreviousStyleCanFinishAndStillSupportsSeeking() {
        val regular = AudioRepeatSequence(listOf(AudioRepeatSection(5_000, 30_000)))
        val oldOverlap = Overlap(1, LoopCrossfade(15_000, 20_000, 500, 500))
        val loop = Body(5_000, 30_000, repeatIndex = 0)

        assertEquals(
            RepeatPlaybackPlan(oldOverlap, listOf(Body(15_500, 30_000), loop)),
            planRepeatPlayback(oldOverlap, 20_000, regular)
        )
        assertEquals(
            RepeatPlaybackPlan(loop, listOf(loop)),
            planOrderedPartSeek(oldOverlap, 18_000, regular, emptyMap())
        )
    }

    private val section = AudioRepeatSequence(listOf(AudioRepeatSection(48_300, 72_400, 2_500)))
    private val fades = section.crossfades()
    private val fade = fades.getValue(0)
    private val firstPass = Body(0, 71_150)
    private val loop = Body(49_550, 71_150, repeatIndex = 0)

    @Test
    fun enablingRepeatOnlyChangesTheEndOfThePlayingBody() {
        val plan = planRepeatPlayback(Body(0), 60_000, section, fades)

        assertEquals(firstPass, plan.current)
        assertEquals(listOf(Overlap(0, fade), loop), plan.upcoming)
    }

    @Test
    fun replanningAtTheClippedBoundaryKeepsTheQueuedCrossfade() {
        val plan = planRepeatPlayback(firstPass, fade.outgoingStartMillis, section, fades)

        assertEquals(RepeatPlaybackPlan(firstPass, listOf(Overlap(0, fade), loop)), plan)
        assertEquals(
            listOf(loop.copy(startMillis = section.firstStartMillis)),
            planOrderedPartSeek(firstPass, fade.outgoingStartMillis, section, fades).upcoming
        )
    }

    @Test
    fun aLateModeChangeKeepsPlayingWithoutJumpingBack() {
        val directEntry = loop.copy(startMillis = 48_300)
        assertEquals(
            RepeatPlaybackPlan(Body(0, 72_400), listOf(directEntry)),
            planRepeatPlayback(Body(0), 71_800, section, fades)
        )
        assertEquals(
            RepeatPlaybackPlan(Body(0), listOf(directEntry)),
            planRepeatPlayback(Body(0), 80_000, section, fades)
        )
    }

    @Test
    fun turningOffRepeatBeforeTheCrossfadeContinuesAtTheExistingCut() {
        val plan = planRepeatPlayback(firstPass, 68_000, sequence = null)

        assertEquals(firstPass, plan.current)
        assertEquals(listOf(Body(71_150)), plan.upcoming)
    }

    @Test
    fun turningOffRepeatDuringAnOverlapLetsTheBlendFinish() {
        val overlap = Overlap(0, fade)
        val plan = planRepeatPlayback(overlap, 72_000, sequence = null)

        assertEquals(overlap, plan.current)
        assertEquals(listOf(Body(49_550)), plan.upcoming)
    }

    @Test
    fun continuingTheRepeatKeepsTheNextBodyAndQueuesAnotherOverlap() {
        val overlap = Overlap(0, fade)
        val plan = planRepeatPlayback(overlap, 72_000, section, fades)

        assertEquals(overlap, plan.current)
        assertEquals(listOf(loop, overlap, loop), plan.upcoming)
    }

    @Test
    fun firstPassIgnoresEarlierEndsThenAlternatesInOrder() {
        val sequence = AudioRepeatSequence(listOf(AudioRepeatSection(5_000, 10_000), AudioRepeatSection(15_000, 20_000)))
        val first = Body(5_000, 10_000, repeatIndex = 0)
        val second = Body(15_000, 20_000, repeatIndex = 1)

        assertEquals(
            RepeatPlaybackPlan(Body(0, 20_000), listOf(first)),
            planRepeatPlayback(Body(0), 10_000, sequence)
        )
        assertEquals(RepeatPlaybackPlan(first, listOf(second)), planRepeatPlayback(first, 5_000, sequence))
        assertEquals(RepeatPlaybackPlan(second, listOf(first)), planRepeatPlayback(second, 15_000, sequence))
    }

    @Test
    fun seekingDuringTheFirstPassStillPlaysThroughTheEarlierBoundary() {
        val sequence = AudioRepeatSequence(listOf(AudioRepeatSection(5_000, 10_000), AudioRepeatSection(15_000, 20_000)))
        val initial = Body(0, 20_000)
        val first = Body(5_000, 10_000, repeatIndex = 0)

        assertEquals(RepeatPlaybackPlan(initial, listOf(first)),
            planOrderedPartSeek(initial, 7_000, sequence, emptyMap()))
    }

    @Test
    fun seekingToOrPastTheRepeatEndPlaysTheEndingBeforeReturningToTheLoop() {
        val directEntry = loop.copy(startMillis = 48_300)
        val ending = RepeatPlaybackPlan(Body(0), listOf(directEntry))

        assertEquals(ending, planOrderedPartSeek(firstPass, 72_400, section, fades))
        assertEquals(ending, planOrderedPartSeek(loop, 80_000, section, fades))
    }

    @Test
    fun seekingPastAllOrderedPartsPlaysTheEndingThenRestartsTheCycle() {
        val sequence = AudioRepeatSequence(listOf(AudioRepeatSection(5_000, 10_000), AudioRepeatSection(15_000, 20_000)))
        val first = Body(5_000, 10_000, repeatIndex = 0)
        val second = Body(15_000, 20_000, repeatIndex = 1)
        val ending = RepeatPlaybackPlan(Body(0), listOf(first))

        assertEquals(ending, planOrderedPartSeek(Body(0, 20_000), 22_000, sequence, emptyMap()))
        assertEquals(ending, planOrderedPartSeek(second, 22_000, sequence, emptyMap()))
        assertEquals(
            RepeatPlaybackPlan(Body(0, 20_000), listOf(first)),
            planOrderedPartSeek(ending.current, 18_000, sequence, emptyMap())
        )
    }

    @Test
    fun seekingPastTheInitialBoundaryCanEnterAnEarlierListedPart() {
        val sequence = AudioRepeatSequence(
            listOf(AudioRepeatSection(119_000, 239_000, 1_000), AudioRepeatSection(212_000, 217_000, 1_000))
        )
        val fades = sequence.crossfades()
        val initial = Body(0, 216_500)
        val intoSecond = Overlap(1, fades.getValue(1))
        val second = Body(212_500, 216_500, repeatIndex = 1)
        val intoFirst = Overlap(0, fades.getValue(0))
        val first = Body(119_500, 238_500, repeatIndex = 0)

        assertEquals(
            RepeatPlaybackPlan(Body(119_000, 238_500, repeatIndex = 0), listOf(intoSecond, second)),
            planOrderedPartSeek(initial, 238_000, sequence, fades)
        )
        assertEquals(
            RepeatPlaybackPlan(Body(119_000, 239_000, repeatIndex = 0), listOf(second.copy(startMillis = 212_000))),
            planOrderedPartSeek(initial, 238_750, sequence, fades)
        )
        assertEquals(RepeatPlaybackPlan(second, listOf(intoFirst, first)),
            planRepeatPlayback(second, 212_500, sequence, fades))
        assertEquals(Body(0), planOrderedPartSeek(initial, 240_000, sequence, fades).current)
    }

    @Test
    fun seekingDuringTheCycleSelectsThePartEvenInsideAnExistingClip() {
        val sequence = AudioRepeatSequence(listOf(AudioRepeatSection(15_000, 25_000), AudioRepeatSection(5_000, 20_000)))
        val existing = Body(5_000, 25_000, repeatIndex = 1)
        val first = Body(15_000, 25_000, repeatIndex = 0)
        val second = Body(5_000, 20_000, repeatIndex = 1)

        assertEquals(RepeatPlaybackPlan(first, listOf(second)),
            planOrderedPartSeek(existing, 22_000, sequence, emptyMap()))
        assertEquals(RepeatPlaybackPlan(second, listOf(first)),
            planOrderedPartSeek(existing, 17_000, sequence, emptyMap()))
    }

    @Test
    fun seekingPastTheCrossfadeStartStillJumpsToTheNextListedPart() {
        val sequence = AudioRepeatSequence(
            listOf(AudioRepeatSection(15_000, 20_000, 1_000), AudioRepeatSection(5_000, 10_000, 500))
        )
        val first = Body(15_500, 19_750, repeatIndex = 0)
        val second = Body(5_000, 9_500, repeatIndex = 1)

        assertEquals(RepeatPlaybackPlan(Body(15_000, 20_000, repeatIndex = 0), listOf(second)),
            planOrderedPartSeek(first, 19_900, sequence, sequence.crossfades()))
    }

    @Test
    fun overlapsUseTheIncomingPartsDurationAndAreSkippedWhenUnavailable() {
        val sequence = AudioRepeatSequence(
            listOf(AudioRepeatSection(5_000, 10_000, 1_000), AudioRepeatSection(15_000, 20_000, 500))
        )
        val fades = sequence.crossfades()
        val intoFirst = Overlap(0, fades.getValue(0))
        val intoSecond = Overlap(1, fades.getValue(1))
        val first = Body(5_500, 9_750, repeatIndex = 0)
        val second = Body(15_250, 19_500, repeatIndex = 1)

        assertEquals(
            RepeatPlaybackPlan(Body(0, 19_500), listOf(intoFirst, first)),
            planRepeatPlayback(Body(0), 0, sequence, fades)
        )
        assertEquals(
            RepeatPlaybackPlan(intoFirst, listOf(first, intoSecond, second)),
            planRepeatPlayback(intoFirst, 20_000, sequence, fades)
        )
        assertEquals(
            RepeatPlaybackPlan(intoSecond, listOf(second, intoFirst, first)),
            planRepeatPlayback(intoSecond, 15_000, sequence, fades)
        )
        assertEquals(
            RepeatPlaybackPlan(first.copy(endMillis = 10_000), listOf(Body(15_000, 19_500, repeatIndex = 1))),
            planRepeatPlayback(Body(5_500, repeatIndex = 0), 5_500, sequence, mapOf(0 to fades.getValue(0)))
        )
    }


    @Test
    fun partsFollowListedOrderAcrossOverlappingAndEarlierRanges() {
        val listed = requireNotNull(parseAudioRepeatConfiguration(
            """{"repeat":{"parts":[{"start":15,"end":25},{"start":5,"end":20},{"start":8,"end":14}]}}"""
        )?.regular)
        val first = Body(15_000, 25_000, repeatIndex = 0)
        val second = Body(5_000, 20_000, repeatIndex = 1)
        val third = Body(8_000, 14_000, repeatIndex = 2)

        assertEquals(14_000L, listed.firstPassEndMillis)
        assertEquals(RepeatPlaybackPlan(first, listOf(second)), planRepeatPlayback(first, 15_000, listed))
        assertEquals(RepeatPlaybackPlan(second, listOf(third)), planRepeatPlayback(second, 5_000, listed))
        assertEquals(RepeatPlaybackPlan(third, listOf(first)), planRepeatPlayback(third, 8_000, listed))
    }

}
