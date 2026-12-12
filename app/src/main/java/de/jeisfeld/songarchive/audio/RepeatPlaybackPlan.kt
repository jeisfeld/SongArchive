package de.jeisfeld.songarchive.audio

internal sealed interface RecordingPart {
    data class Body(val startMillis: Long, val endMillis: Long? = null) : RecordingPart
    data class Overlap(val fade: LoopCrossfade) : RecordingPart
}

internal data class RepeatPlaybackPlan(
    val current: RecordingPart,
    val upcoming: List<RecordingPart>
)

internal fun planRepeatPlayback(
    current: RecordingPart,
    positionMillis: Long,
    section: AudioRepeatSection?,
    fade: LoopCrossfade?
): RepeatPlaybackPlan {
    if (current is RecordingPart.Overlap) {
        val continuation = RecordingPart.Body(current.fade.loopBodyStartMillis, fade?.outgoingStartMillis ?: section?.endMillis)
        val next = planRepeatPlayback(continuation, continuation.startMillis, section, fade)
        return RepeatPlaybackPlan(current, listOf(next.current) + next.upcoming)
    }

    val body = current as RecordingPart.Body
    val currentEnd = body.endMillis
    if (section == null) {
        // A renderer may have already read the end of a clipped stream. Queue the rest instead
        // of extending that stream and asking Media3 to recover samples it already marked ended.
        return RepeatPlaybackPlan(body, listOfNotNull(currentEnd?.let { RecordingPart.Body(it) }))
    }

    val loop = RecordingPart.Body(fade?.loopBodyStartMillis ?: section.startMillis, fade?.outgoingStartMillis ?: section.endMillis)
    if (fade != null && positionMillis < fade.outgoingStartMillis &&
        (currentEnd == null || currentEnd >= fade.outgoingStartMillis)
    ) {
        return RepeatPlaybackPlan(body.copy(endMillis = fade.outgoingStartMillis), listOf(RecordingPart.Overlap(fade), loop))
    }
    if (currentEnd != null && currentEnd < section.endMillis) {
        return RepeatPlaybackPlan(body, listOf(RecordingPart.Body(currentEnd, section.endMillis), loop))
    }
    if (positionMillis < section.endMillis) {
        return RepeatPlaybackPlan(body.copy(endMillis = section.endMillis), listOf(loop))
    }

    // Repeat was enabled after the cut. Let the current pass finish, then enter the loop.
    return RepeatPlaybackPlan(body, listOf(loop))
}
