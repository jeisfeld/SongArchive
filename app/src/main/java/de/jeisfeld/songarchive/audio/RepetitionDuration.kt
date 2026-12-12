package de.jeisfeld.songarchive.audio

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.math.BigDecimal
import java.math.RoundingMode

internal object RepetitionDuration {
    private const val KEY = "repetition_duration_minutes"
    private val decimalMinutes = Regex("[0-9]*(?:[.,][0-9]*)?")
    private val maxMillis = BigDecimal.valueOf(Long.MAX_VALUE)

    fun parseMinutes(value: String): BigDecimal? = value.trim()
        .takeIf(decimalMinutes::matches)
        ?.replace(',', '.')
        ?.toBigDecimalOrNull()
        ?.takeIf { it.signum() > 0 }

    fun limitMillis(minutes: BigDecimal?): Long? = minutes?.multiply(BigDecimal.valueOf(60_000))
        ?.min(maxMillis)
        ?.setScale(0, RoundingMode.CEILING)
        ?.toLong()

    fun load(context: Context): BigDecimal? =
        preferences(context).all[KEY]?.toString()?.let(::parseMinutes)

    fun save(context: Context, minutes: BigDecimal?) {
        val editor = preferences(context).edit()
        if (minutes == null) {
            editor.remove(KEY)
        } else {
            require(minutes.signum() > 0)
            editor.putString(KEY, minutes.stripTrailingZeros().toPlainString())
        }
        editor.apply()
    }

    fun observe(context: Context): Flow<BigDecimal?> = callbackFlow {
        val preferences = preferences(context)
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            if (key == KEY) trySend(load(context))
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        trySend(load(context))
        awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }

    private fun preferences(context: Context) =
        context.getSharedPreferences("audio_playback", Context.MODE_PRIVATE)
}

internal fun AudioRepeatSequence?.repetitionCutoffMillis(limitMillis: Long?, recordingDurationMillis: Long): Long? {
    if (limitMillis == null || this == null || recordingDurationMillis <= firstPassEndMillis) return limitMillis
    val endingMillis = recordingDurationMillis - firstPassEndMillis
    return (limitMillis - endingMillis).coerceAtLeast(0L)
}

internal class RepetitionTimer {
    private var activeFromMillis: Long? = null
    private var accumulatedMillis = 0L

    fun reset() {
        activeFromMillis = null
        accumulatedMillis = 0L
    }

    fun update(
        nowMillis: Long,
        repeating: Boolean,
        playing: Boolean,
        limitMillis: Long?,
        canEndRepetition: Boolean = true
    ): Boolean {
        if (!repeating) {
            reset()
            return false
        }
        val started = activeFromMillis
        if (playing && started == null) {
            activeFromMillis = nowMillis
        } else if (!playing && started != null) {
            accumulatedMillis += nowMillis - started
            activeFromMillis = null
        }

        val elapsed = accumulatedMillis + (activeFromMillis?.let { nowMillis - it } ?: 0L)
        return canEndRepetition && limitMillis != null && elapsed >= limitMillis
    }
}
