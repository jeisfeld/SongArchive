package de.jeisfeld.songarchive.audio

import de.jeisfeld.songarchive.audio.RecordingPart.Body
import de.jeisfeld.songarchive.audio.RecordingPart.Overlap

internal fun AudioRepeatSequence.extraRepetitionsPerPart(limitMillis: Long?, recordingDurationMillis: Long): Long? {
    if (limitMillis == null) return null
    if (recordingDurationMillis <= 0 || limitMillis <= recordingDurationMillis) return 0

    // Reserve a complete pass, including the gaps and ending, before budgeting extra traversals.
    val extraMillis = limitMillis - recordingDurationMillis
    var roundMillis = 0L
    for (part in parts) {
        val duration = (part.endMillis.coerceAtMost(recordingDurationMillis) - part.startMillis).coerceAtLeast(0)
        if (duration > extraMillis - roundMillis) return 0
        roundMillis += duration
    }
    return if (roundMillis == 0L) 0 else extraMillis / roundMillis
}

internal fun planPartByPartPlayback(
    current: RecordingPart,
    positionMillis: Long,
    sequence: AudioRepeatSequence,
    fades: Map<Int, LoopCrossfade>,
    repetitions: Long?
): RepeatPlaybackPlan {
    if (current is Overlap) {
        val start = current.fade.loopBodyStartMillis
        val resumed = Body(start, repeatIndex = current.incomingIndex, repeatPass = current.repeatPass)
        val next = planPartByPartPlayback(resumed, start, sequence, fades, repetitions)
        return RepeatPlaybackPlan(current, listOf(next.current) + next.upcoming)
    }

    val body = current as Body
    val plan = sequence.partPassAt(positionMillis, body.repeatIndex, body.repeatPass, repetitions)
    val end = plan?.let { pass ->
        fades[pass.index]?.takeIf { positionMillis < it.outgoingStartMillis }?.outgoingStartMillis
            ?: sequence.parts[pass.index].endMillis
    }
    val adjusted = body.copy(
        endMillis = end,
        repeatIndex = plan?.index ?: body.repeatIndex,
        repeatPass = plan?.number ?: body.repeatPass
    )
    val currentEnd = body.endMillis
    if (currentEnd != null && (end == null || currentEnd < end)) {
        // Keep playing the current source if it has already exposed an earlier boundary.
        val continuation = planPartByPartPlayback(
            adjusted.copy(startMillis = currentEnd), currentEnd, sequence, fades, repetitions
        )
        return RepeatPlaybackPlan(body, listOf(continuation.current) + continuation.upcoming)
    }

    if (plan == null) return RepeatPlaybackPlan(adjusted, emptyList())
    val part = sequence.parts[plan.index]
    val fade = fades[plan.index]?.takeIf { end == it.outgoingStartMillis }
    val nextPass = plan.number + 1
    val start = fade?.loopBodyStartMillis ?: part.startMillis
    // Pre-clip the next body so Media3 can buffer it before the jump. The final traversal
    // can run straight through the gap to the next part's repeat boundary.
    val afterJump = sequence.partPassAt(start, plan.index, nextPass, repetitions)
    val nextEnd = afterJump?.let { pass ->
        fades[pass.index]?.outgoingStartMillis?.takeIf { start < it } ?: sequence.parts[pass.index].endMillis
    }
    val next = Body(start, nextEnd, afterJump?.index ?: plan.index, afterJump?.number ?: nextPass)
    return RepeatPlaybackPlan(adjusted, listOfNotNull(fade?.let { Overlap(plan.index, it, nextPass) }, next))
}

private data class PartPass(val index: Int, val number: Long)

private fun AudioRepeatSequence.partPassAt(
    positionMillis: Long,
    currentIndex: Int?,
    currentPass: Long,
    repetitions: Long?
): PartPass? {
    if (repetitions == 0L) return null
    if (currentIndex != null && positionMillis < parts[currentIndex].endMillis) {
        if (repetitions == null || currentPass < repetitions) return PartPass(currentIndex, currentPass)
        // The last traversal of this part continues forward into the next part.
        val next = currentIndex + 1
        return next.takeIf { it in parts.indices }?.let { PartPass(it, 0) }
    }
    val next = parts.indexOfFirst { it.endMillis > positionMillis }
    return next.takeIf { it >= 0 }?.let { PartPass(it, 0) }
}
