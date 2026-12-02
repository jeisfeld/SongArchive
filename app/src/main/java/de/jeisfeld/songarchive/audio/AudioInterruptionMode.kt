package de.jeisfeld.songarchive.audio

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.StringRes
import de.jeisfeld.songarchive.R
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

internal enum class AudioInterruptionMode(private val rewindMillis: Long, @StringRes val label: Int) {
    DUCK(0, R.string.audio_interruption_duck),
    PAUSE(0, R.string.audio_interruption_pause),
    REWIND_ONE_SECOND(1000, R.string.audio_interruption_rewind_one),
    REWIND_THREE_SECONDS(3000, R.string.audio_interruption_rewind_three),
    REWIND_FIVE_SECONDS(5000, R.string.audio_interruption_rewind_five);

    fun save(context: Context) {
        preferences(context).edit().putString(KEY, name).apply()
    }

    fun rewindOnFocusLoss(canDuck: Boolean): Long? =
        if (canDuck && this == DUCK) null else rewindMillis

    companion object {
        private const val KEY = "audio_interruption_mode"

        fun load(context: Context): AudioInterruptionMode {
            val value = preferences(context).getString(KEY, null)
            return entries.firstOrNull { it.name == value } ?: DUCK
        }

        fun observe(context: Context): Flow<AudioInterruptionMode> = callbackFlow {
            val preferences = preferences(context)
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == KEY) trySend(load(context))
            }
            preferences.registerOnSharedPreferenceChangeListener(listener)
            trySend(load(context))
            awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
        }

        private fun preferences(context: Context) =
            context.getSharedPreferences("audio_player", Context.MODE_PRIVATE)
    }
}

internal fun interruptionResumePosition(positionMillis: Long, rewindMillis: Long): Long =
    (positionMillis - rewindMillis).coerceAtLeast(0)
