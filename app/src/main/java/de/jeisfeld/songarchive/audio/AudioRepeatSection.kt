package de.jeisfeld.songarchive.audio

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.Strictness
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

    fun repeatIndexAt(positionMillis: Long, preferredIndex: Int): Int? {
        fun AudioRepeatSection.containsPosition(): Boolean = positionMillis in startMillis until endMillis
        if (parts[preferredIndex].containsPosition()) return preferredIndex
        return parts.indexOfFirst { it.containsPosition() }.takeIf { it >= 0 }
    }

    fun recordingSeekPosition(positionMillis: Long): Long =
        if (!repeatEachPart && positionMillis >= firstPassEndMillis) firstStartMillis else positionMillis.coerceAtLeast(0)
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

    fun recordingPosition(linearPosition: Long): Long =
        if (linearPosition < endMillis) linearPosition else startMillis + (linearPosition - endMillis)
}

private val audioConfigJson = GsonBuilder().setStrictness(Strictness.STRICT).create()

internal fun parseAudioRepeatSequence(config: String?): AudioRepeatSequence? {
    if (config == null) return null
    val repeat = try {
        audioConfigJson.fromJson(config, JsonObject::class.java)?.get("repeat") as? JsonObject
    } catch (_: JsonParseException) {
        null
    } ?: return null

    val repeatEachPart = repeat.has("parts2")
    val partsKey = if (repeatEachPart) "parts2" else "parts"
    val parts = if (repeat.has(partsKey)) {
        val array = repeat.get(partsKey) as? JsonArray ?: return null
        if (array.isEmpty) return null
        array.map { entry -> (entry as? JsonObject)?.toRepeatSection() ?: return null }
    } else {
        listOf(repeat.toRepeatSection() ?: return null)
    }
    if (repeatEachPart && parts.zipWithNext().any { (previous, next) -> next.endMillis <= previous.endMillis }) {
        return null
    }
    return AudioRepeatSequence(parts, repeatEachPart)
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
