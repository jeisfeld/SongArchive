package de.jeisfeld.songarchive.audio

import de.jeisfeld.songarchive.audio.RecordingPart.Body
import de.jeisfeld.songarchive.audio.RecordingPart.Overlap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PartByPartPlaybackTest {
    private val sequence = requireNotNull(parseAudioRepeatConfiguration(
        """{"repeat":{"parts2":[{"start":5,"end":10,"crossfade":1},{"start":15,"end":21,"crossfade":0.5}]}}"""
    )?.individual)

    @Test
    fun infiniteRepeatStaysInThePartItIsPlaying() {
        val plan = planPartByPartPlayback(Body(0), 16_000, sequence, sequence.crossfades(), repetitions = null)
        assertEquals(Body(0, 20_750, repeatIndex = 1), plan.current)
        assertEquals(
            listOf(
                Overlap(1, LoopCrossfade(15_000, 21_000, 250, 250), repeatPass = 1),
                Body(15_250, 20_750, repeatIndex = 1, repeatPass = 1)
            ),
            plan.upcoming
        )
    }

    @Test
    fun switchingToIndividualRepeatDiscardsAnOutOfRangePartAndItsPassCount() {
        val oldClip = Body(15_000, 21_000, repeatIndex = 2, repeatPass = 5)

        assertEquals(
            RepeatPlaybackPlan(
                Body(15_000, 21_000, repeatIndex = 1),
                listOf(Body(15_000, 21_000, repeatIndex = 1, repeatPass = 1))
            ),
            planPartByPartPlayback(oldClip, 16_000, sequence, emptyMap(), repetitions = 2)
        )
    }

    @Test
    fun replanningAtTheClippedBoundaryKeepsTheIndividualCrossfade() {
        val fades = sequence.crossfades()
        val fade = fades.getValue(1)
        val body = Body(15_000, fade.outgoingStartMillis, repeatIndex = 1)

        val plan = planPartByPartPlayback(body, fade.outgoingStartMillis, sequence, fades, repetitions = null)

        assertEquals(
            RepeatPlaybackPlan(
                body,
                listOf(Overlap(1, fade, repeatPass = 1), Body(15_250, 20_750, repeatIndex = 1, repeatPass = 1))
            ),
            plan
        )
    }

    @Test
    fun seekingWithinTheCurrentClipCanSelectADifferentPart() {
        val overlapping = AudioRepeatSequence(
            listOf(AudioRepeatSection(10_000, 20_000), AudioRepeatSection(5_000, 30_000)),
            repeatEachPart = true
        )
        val firstPass = Body(0, 20_000, repeatIndex = 0)
        val plan = planIndefinitePartSeek(firstPass, 6_000, overlapping, emptyMap())

        assertEquals(Body(5_000, 30_000, repeatIndex = 1), plan.current)
        assertEquals(listOf(Body(5_000, 30_000, repeatIndex = 1, repeatPass = 1)), plan.upcoming)
    }

    @Test
    fun seekingIntoAnOverlapKeepsTheCurrentPartWhenItContainsTheDestination() {
        val overlapping = AudioRepeatSequence(
            listOf(AudioRepeatSection(5_000, 12_000), AudioRepeatSection(9_000, 15_000)),
            repeatEachPart = true
        )
        val second = Body(9_000, 15_000, repeatIndex = 1, repeatPass = 3)
        val plan = planIndefinitePartSeek(second, 10_000, overlapping, emptyMap())

        assertEquals(second, plan.current)
        assertEquals(listOf(second.copy(repeatPass = 4)), plan.upcoming)
    }

    @Test
    fun seekingBackFromTheEndingArmsThePartBoundaryAgain() {
        val ending = Body(15_000, repeatIndex = 1, repeatPass = 2)
        val plan = planIndefinitePartSeek(ending, 17_000, sequence, emptyMap())

        assertEquals(ending.copy(endMillis = 21_000), plan.current)
        assertEquals(listOf(Body(15_000, 21_000, repeatIndex = 1, repeatPass = 3)), plan.upcoming)
    }

    @Test
    fun seekingPastTheCrossfadeStartStillLoopsTheSelectedPartAtItsEnd() {
        val fades = sequence.crossfades()
        val current = Overlap(0, fades.getValue(0), repeatPass = 1)
        val plan = planIndefinitePartSeek(current, 20_900, sequence, fades)

        assertEquals(Body(15_000, 21_000, repeatIndex = 1), plan.current)
        assertEquals(listOf(Body(15_000, 20_750, repeatIndex = 1, repeatPass = 1)), plan.upcoming)
    }

    @Test
    fun finiteLimitRoundsUpToTheFewestEqualRepetitionsThatReachTheTarget() {
        assertNull(sequence.extraRepetitionsPerPart(null, 30_000))
        assertEquals(0L, sequence.extraRepetitionsPerPart(30_000, 30_000))
        assertEquals(1L, sequence.extraRepetitionsPerPart(30_001, 30_000))
        assertEquals(1L, sequence.extraRepetitionsPerPart(41_000, 30_000))
        assertEquals(2L, sequence.extraRepetitionsPerPart(41_001, 30_000))
        assertEquals(2L, sequence.extraRepetitionsPerPart(52_000, 30_000))
        assertEquals(3L, sequence.extraRepetitionsPerPart(55_000, 30_000))
    }

    @Test
    fun finalTraversalPlaysThroughTheGapAndThenThroughTheEnding() {
        val start = planPartByPartPlayback(Body(0), 0, sequence, emptyMap(), repetitions = 1)
        assertEquals(Body(0, 10_000, repeatIndex = 0), start.current)
        val throughGap = start.upcoming.single()
        assertEquals(Body(5_000, 21_000, repeatIndex = 1), throughGap)

        val second = planPartByPartPlayback(throughGap, 5_000, sequence, emptyMap(), repetitions = 1)
        val throughEnding = second.upcoming.single()
        assertEquals(Body(15_000, repeatIndex = 1, repeatPass = 1), throughEnding)

        val ending = planPartByPartPlayback(throughEnding, 15_000, sequence, emptyMap(), repetitions = 1)
        assertEquals(RepeatPlaybackPlan(throughEnding, emptyList()), ending)
    }

    @Test
    fun theLastCrossfadeLeadsIntoAnUnclippedEnding() {
        val fades = sequence.crossfades()
        val overlap = Overlap(1, fades.getValue(1), repeatPass = 1)
        val plan = planPartByPartPlayback(overlap, 21_000, sequence, fades, repetitions = 1)

        assertEquals(listOf(Body(15_250, repeatIndex = 1, repeatPass = 1)), plan.upcoming)
    }

    @Test
    fun parts2AndPartsCanBeSelectedIndependently() {
        val config = requireNotNull(parseAudioRepeatConfiguration(
            """{"repeat":{"parts":[{"start":0,"end":1}],"parts2":[{"start":1,"end":2},{"start":3,"end":10}]}}"""
        ))
        val parsed = requireNotNull(config.sequenceFor(RepeatStyle.INDIVIDUAL))
        assertEquals(AudioRepeatSequence(listOf(AudioRepeatSection(0, 1_000))), config.sequenceFor(RepeatStyle.REGULAR))
        assertEquals(true, parsed.repeatEachPart)
        assertEquals(listOf(AudioRepeatSection(1000, 2000), AudioRepeatSection(3000, 10000)), parsed.parts)
        assertNull(parseAudioRepeatConfiguration("""{"repeat":{"parts2":[]}}"""))
    }

    @Test
    fun overlappingPartsPlayForwardBeforeRepeatingTheNextPart() {
        val overlapping = requireNotNull(parseAudioRepeatConfiguration(
            """{"repeat":{"parts2":[{"start":1,"end":5},{"start":3,"end":7}]}}"""
        )?.individual)
        val initial = planPartByPartPlayback(Body(0), 0, overlapping, emptyMap(), repetitions = 1)
        val firstFinalTraversal = initial.upcoming.single()
        assertEquals(Body(1000, 7000, repeatIndex = 1), firstFinalTraversal)

        val second = planPartByPartPlayback(firstFinalTraversal, 1000, overlapping, emptyMap(), repetitions = 1)
        assertEquals(listOf(Body(3000, repeatIndex = 1, repeatPass = 1)), second.upcoming)
    }

    @Test
    fun overlappingCrossfadeDoesNotCutOffThePreviousPart() {
        val overlapping = requireNotNull(parseAudioRepeatConfiguration(
            """{"repeat":{"parts2":[{"start":1,"end":5},{"start":3,"end":5.2,"crossfade":1}]}}"""
        )?.individual)
        val fades = overlapping.crossfades()
        val initial = planPartByPartPlayback(Body(0), 0, overlapping, fades, repetitions = 2)
        val repeatedFirst = initial.upcoming.single()
        val firstFinalTraversal = planPartByPartPlayback(repeatedFirst, 1000, overlapping, fades, repetitions = 2)
            .upcoming.single()
        assertEquals(Body(1000, 5200, repeatIndex = 1), firstFinalTraversal)

        val second = planPartByPartPlayback(firstFinalTraversal, 1000, overlapping, fades, repetitions = 2)
            .upcoming.single()
        val secondRepeat = planPartByPartPlayback(second, 3000, overlapping, fades, repetitions = 2)
        assertEquals(Overlap(1, fades.getValue(1), repeatPass = 2), secondRepeat.upcoming.first())
    }

    @Test
    fun parts2RejectsEndTimesThatAreEqualOrDecrease() {
        assertNull(parseAudioRepeatConfiguration(
            """{"repeat":{"parts2":[{"start":1,"end":5},{"start":3,"end":5.0001}]}}"""
        ))
        assertNull(parseAudioRepeatConfiguration(
            """{"repeat":{"parts2":[{"start":1,"end":5},{"start":2,"end":4}]}}"""
        ))
    }
}
