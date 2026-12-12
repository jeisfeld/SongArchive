package de.jeisfeld.songarchive.audio

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

internal object RepetitionDuration {
    const val INFINITE = 0
    val finiteMinutes = 3..60
    private const val KEY = "repetition_duration_minutes"

    fun load(context: Context): Int =
        preferences(context).getInt(KEY, INFINITE).takeIf { it in finiteMinutes } ?: INFINITE

    fun save(context: Context, minutes: Int) {
        require(minutes == INFINITE || minutes in finiteMinutes)
        preferences(context).edit().putInt(KEY, minutes).apply()
    }

    fun observe(context: Context): Flow<Int> = callbackFlow {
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
        limitMinutes: Int,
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
        return canEndRepetition && limitMinutes in RepetitionDuration.finiteMinutes &&
            elapsed >= limitMinutes * 60_000L
    }
}
