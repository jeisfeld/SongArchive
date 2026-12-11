package de.jeisfeld.songarchive.audio

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.Strictness
import kotlin.math.roundToLong

internal data class AudioRepeatSection(
    val startMillis: Long,
    val endMillis: Long,
    val crossfadeMillis: Long = 0
) {
    fun crossfade(): LoopCrossfade? {
        val before = crossfadeMillis / 2
        val after = crossfadeMillis - before
        if (crossfadeMillis <= 0 || before > startMillis || crossfadeMillis >= endMillis - startMillis) {
            return null
        }
        return LoopCrossfade(startMillis, endMillis, before, after)
    }

    fun recordingSeekPosition(positionMillis: Long): Long =
        if (positionMillis >= endMillis) startMillis else positionMillis.coerceAtLeast(0)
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

internal fun parseAudioRepeatSection(config: String?): AudioRepeatSection? {
    if (config == null) return null
    val repeat = try {
        audioConfigJson.fromJson(config, JsonObject::class.java)?.get("repeat") as? JsonObject
    } catch (_: JsonParseException) {
        null
    } ?: return null

    val start = repeat.milliseconds("start") ?: return null
    val end = repeat.milliseconds("end") ?: return null
    val fade = if (repeat.has("crossfade")) repeat.milliseconds("crossfade") ?: return null else 0
    if (end <= start) return null
    return AudioRepeatSection(start, end, fade)
}

private fun JsonObject.milliseconds(key: String): Long? {
    val value = get(key)?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive ?: return null
    if (!value.isNumber) return null
    val seconds = value.asDouble
    return if (seconds >= 0 && seconds < 9e12) (seconds * 1000).roundToLong() else null
}
