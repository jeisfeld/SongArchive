package de.jeisfeld.songarchive.audio

internal sealed interface RecordingPart {
    data class Body(
        val startMillis: Long,
        val endMillis: Long? = null,
        // A null index plays through the original recording, including the first pass.
        val repeatIndex: Int? = null,
        val repeatPass: Long = 0
    ) : RecordingPart

    data class Overlap(val incomingIndex: Int, val fade: LoopCrossfade, val repeatPass: Long = 0) : RecordingPart
}

internal fun AudioRepeatSequence?.canEndRepetition(part: RecordingPart?): Boolean =
    this == null || parts.size == 1 || (part as? RecordingPart.Body)?.repeatIndex == parts.lastIndex

internal data class RepeatPlaybackPlan(
    val current: RecordingPart,
    val upcoming: List<RecordingPart>
)

internal data class RepeatSeekPlan(val positionMillis: Long, val playback: RepeatPlaybackPlan)

internal fun RecordingPart?.repeatIndexForSeek(): Int? = when (this) {
    is RecordingPart.Body -> repeatIndex
    is RecordingPart.Overlap -> incomingIndex
    null -> null
}

internal fun RecordingPart?.bodyForSeek(positionMillis: Long, index: Int?, startMillis: Long): RecordingPart.Body {
    val reusable = (this as? RecordingPart.Body)?.takeIf {
        it.repeatIndex == index && positionMillis >= it.startMillis &&
            (it.endMillis == null || positionMillis < it.endMillis)
    }
    return reusable?.copy(endMillis = null) ?: RecordingPart.Body(startMillis, repeatIndex = index)
}

internal fun planOrderedPartSeek(
    current: RecordingPart?,
    positionMillis: Long,
    sequence: AudioRepeatSequence,
    fades: Map<Int, LoopCrossfade>
): RepeatSeekPlan {
    // During the initial pass, a seek still plays through to the last listed part's end.
    val index = current.repeatIndexForSeek()?.let { sequence.repeatIndexAt(positionMillis, it) }
    val position = if (index == null) sequence.recordingSeekPosition(positionMillis) else positionMillis
    val start = index?.let { sequence.parts[it].startMillis } ?: 0L
    val body = current.bodyForSeek(position, index, start)
    return RepeatSeekPlan(position, planRepeatPlayback(body, position, sequence, fades))
}

internal fun planRepeatPlayback(
    current: RecordingPart,
    positionMillis: Long,
    sequence: AudioRepeatSequence?,
    fades: Map<Int, LoopCrossfade> = emptyMap()
): RepeatPlaybackPlan {
    if (current is RecordingPart.Overlap) {
        val index = current.incomingIndex.takeIf { sequence != null }
        val continuation = RecordingPart.Body(current.fade.loopBodyStartMillis, repeatIndex = index)
        val next = planRepeatPlayback(continuation, continuation.startMillis, sequence, fades)
        return RepeatPlaybackPlan(current, listOf(next.current) + next.upcoming)
    }

    val body = current as RecordingPart.Body
    val currentEnd = body.endMillis
    if (sequence == null) {
        // The clipped stream may already have signalled EOS to the renderer. Queue the rest in a new source.
        return RepeatPlaybackPlan(body, listOfNotNull(currentEnd?.let { RecordingPart.Body(it) }))
    }

    val nextIndex = sequence.nextIndex(body.repeatIndex)
    val partEnd = body.repeatIndex?.let { sequence.parts[it].endMillis } ?: sequence.firstPassEndMillis
    val fade = fades[nextIndex]?.takeIf { positionMillis < it.outgoingStartMillis }
    val cut = fade?.outgoingStartMillis ?: partEnd
    val nextPart = sequence.parts[nextIndex]
    val nextEnd = fades[sequence.nextIndex(nextIndex)]?.outgoingStartMillis ?: nextPart.endMillis
    val nextBody = RecordingPart.Body(fade?.loopBodyStartMillis ?: nextPart.startMillis, nextEnd, nextIndex)
    val upcoming = listOfNotNull(fade?.let { RecordingPart.Overlap(nextIndex, it) }, nextBody)

    if (currentEnd != null && currentEnd < cut) {
        return RepeatPlaybackPlan(body, listOf(body.copy(startMillis = currentEnd, endMillis = cut)) + upcoming)
    }
    if (positionMillis < cut) {
        return RepeatPlaybackPlan(body.copy(endMillis = cut), upcoming)
    }

    // Repeat was enabled after the cut. Let the current pass finish, then enter the loop.
    return RepeatPlaybackPlan(body, listOf(nextBody))
}
