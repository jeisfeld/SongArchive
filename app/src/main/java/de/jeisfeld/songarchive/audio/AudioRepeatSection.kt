package de.jeisfeld.songarchive.audio

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.Strictness
import de.jeisfeld.songarchive.db.Song
import kotlin.math.roundToLong

internal data class AudioRepeatSection(
    val startMillis: Long,
    val endMillis: Long,
    val crossfadeMillis: Long = 0
)

internal data class AudioRepeatSequence(
    val parts: List<AudioRepeatSection>,
    val repeatEachPart: Boolean = false
) {
    val firstStartMillis: Long get() = parts.first().startMillis
    val firstPassEndMillis: Long get() = parts.last().endMillis

    fun nextIndex(current: Int?): Int = if (current == null) 0 else (current + 1) % parts.size

    fun crossfades(): Map<Int, LoopCrossfade> {
        val candidates = buildMap {
            parts.forEachIndexed { index, incoming ->
                val outgoing = if (repeatEachPart) incoming else parts[(index + parts.lastIndex) % parts.size]
                val before = incoming.crossfadeMillis / 2
                val after = incoming.crossfadeMillis - before
                if (incoming.crossfadeMillis > 0 && before <= incoming.startMillis &&
                    before < outgoing.endMillis - outgoing.startMillis &&
                    after < incoming.endMillis - incoming.startMillis
                ) {
                    put(index, LoopCrossfade(incoming.startMillis, outgoing.endMillis, before, after))
                }
            }
        }
        // Keep a playable body between each part's incoming and outgoing overlaps.
        val conflicting = mutableSetOf<Int>()
        parts.forEachIndexed { index, part ->
            val next = if (repeatEachPart) index else nextIndex(index)
            val incoming = candidates[index]?.afterMillis ?: 0
            val outgoing = candidates[next]?.beforeMillis ?: 0
            if (incoming + outgoing >= part.endMillis - part.startMillis) {
                conflicting.add(index)
                conflicting.add(next)
            }
        }
        return candidates.filterKeys { it !in conflicting }
    }

    fun repeatIndexAt(positionMillis: Long, preferredIndex: Int?): Int? {
        fun AudioRepeatSection.containsPosition(): Boolean = positionMillis in startMillis until endMillis
        if (preferredIndex != null && parts.getOrNull(preferredIndex)?.containsPosition() == true) return preferredIndex
        return parts.indexOfFirst { it.containsPosition() }.takeIf { it >= 0 }
    }
}

internal data class LoopCrossfade(
    val startMillis: Long,
    val endMillis: Long,
    val beforeMillis: Long,
    val afterMillis: Long
) {
    val lengthMillis: Long get() = beforeMillis + afterMillis
    val incomingStartMillis: Long get() = startMillis - beforeMillis
    val outgoingStartMillis: Long get() = endMillis - beforeMillis
    val loopBodyStartMillis: Long get() = startMillis + afterMillis

    // A clip that already ends at the overlap can hand off at that exact position.
    fun canPlayAt(positionMillis: Long, clipEndMillis: Long?): Boolean =
        positionMillis < outgoingStartMillis ||
            (positionMillis == outgoingStartMillis && clipEndMillis == outgoingStartMillis)

    fun recordingPosition(linearPosition: Long): Long =
        if (linearPosition < endMillis) linearPosition else startMillis + (linearPosition - endMillis)
}

private val audioConfigJson = GsonBuilder().setStrictness(Strictness.STRICT).create()

internal enum class RepeatStyle { REGULAR, INDIVIDUAL }

internal data class AudioRepeatConfiguration(
    val regular: AudioRepeatSequence?,
    val individual: AudioRepeatSequence?
) {
    fun styleFor(preferred: RepeatStyle): RepeatStyle = when {
        regular == null -> RepeatStyle.INDIVIDUAL
        individual == null -> RepeatStyle.REGULAR
        else -> preferred
    }

    fun sequenceFor(preferred: RepeatStyle): AudioRepeatSequence? = when (styleFor(preferred)) {
        RepeatStyle.REGULAR -> regular
        RepeatStyle.INDIVIDUAL -> individual
    }
}

internal fun Song.audioRepeatConfiguration(trackIndex: Int): AudioRepeatConfiguration? {
    // Playback indices are compact even when only MP3 Filename 2 is filled in.
    if (trackIndex !in audioTracks().indices) return null
    val repeatKey = if (trackIndex == 0 && !mp3filename.isNullOrBlank()) "repeat" else "repeat2"
    return parseAudioRepeatConfiguration(audioConfig, repeatKey)
}

internal fun parseAudioRepeatConfiguration(config: String?, repeatKey: String = "repeat"): AudioRepeatConfiguration? {
    if (config == null) return null
    val repeat = try {
        audioConfigJson.fromJson(config, JsonObject::class.java)?.get(repeatKey) as? JsonObject
    } catch (_: JsonParseException) {
        null
    } ?: return null

    val regularParts = if (repeat.has("parts")) {
        repeat.repeatParts("parts")
    } else {
        repeat.toRepeatSection()?.let { listOf(it) }
    }
    val individualParts = repeat.repeatParts("parts2")?.takeIf { parts ->
        parts.zipWithNext().all { (previous, next) -> next.endMillis > previous.endMillis }
    }
    if (regularParts == null && individualParts == null) return null
    return AudioRepeatConfiguration(
        regular = regularParts?.let { AudioRepeatSequence(it) },
        individual = individualParts?.let { AudioRepeatSequence(it, repeatEachPart = true) }
    )
}

private fun JsonObject.repeatParts(key: String): List<AudioRepeatSection>? {
    val array = get(key) as? JsonArray ?: return null
    if (array.isEmpty) return null
    return array.map { entry -> (entry as? JsonObject)?.toRepeatSection() ?: return null }
}

private fun JsonObject.toRepeatSection(): AudioRepeatSection? {
    val start = milliseconds("start") ?: return null
    val end = milliseconds("end") ?: return null
    val fade = if (has("crossfade")) milliseconds("crossfade") ?: return null else 0
    if (end <= start) return null
    return AudioRepeatSection(start, end, fade)
}

private fun JsonObject.milliseconds(key: String): Long? {
    val value = get(key)?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive ?: return null
    if (!value.isNumber) return null
    val seconds = value.asDouble
    return if (seconds >= 0 && seconds < 9e12) (seconds * 1000).roundToLong() else null
}
