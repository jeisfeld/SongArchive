package de.jeisfeld.songarchive.audio

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import de.jeisfeld.songarchive.R
import de.jeisfeld.songarchive.db.Song
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal enum class PlaybackMode(val label: Int) {
    STOP(R.string.audio_mode_stop),
    REPEAT(R.string.audio_mode_repeat),
    NEXT(R.string.audio_mode_next);

    fun save(context: Context, repeatStyle: RepeatStyle? = null) {
        val prefs = preferences(context)
        val previousMode = fromName(prefs.getString(KEY_MODE, null)) ?: STOP
        val lastNonRepeat = if (this == REPEAT) previousMode else this
        val editor = prefs.edit().putString(KEY_MODE, name)
        if (repeatStyle != null) editor.putString(KEY_REPEAT_STYLE, repeatStyle.name)
        if (lastNonRepeat != REPEAT) editor.putString(KEY_LAST_NON_REPEAT, lastNonRepeat.name)
        editor.apply()
    }

    fun cycle(): PlaybackMode = when (this) {
        STOP -> REPEAT
        REPEAT -> NEXT
        NEXT -> STOP
    }

    fun nextAction(hasRemainingRecordings: Boolean, seekable: Boolean): NextAction = when {
        this == STOP -> NextAction.SWITCH_OR_STOP
        this == NEXT && hasRemainingRecordings -> NextAction.ADVANCE
        this == REPEAT && seekable -> NextAction.RESTART
        else -> NextAction.UNAVAILABLE
    }

    companion object {
        private const val KEY_MODE = "mode"
        private const val KEY_LAST_NON_REPEAT = "last_non_repeat_mode"
        private const val KEY_REPEAT_STYLE = "repeat_style"

        private fun preferences(context: Context): SharedPreferences =
            context.getSharedPreferences("audio_playback", Context.MODE_PRIVATE)

        private fun fromName(name: String?): PlaybackMode? = entries.firstOrNull { it.name == name }

        fun load(context: Context): PlaybackMode =
            fromName(preferences(context).getString(KEY_MODE, null)) ?: STOP

        fun cycleConfiguredRepeat(context: Context, config: AudioRepeatConfiguration) {
            val lastNonRepeat = fromName(preferences(context).getString(KEY_LAST_NON_REPEAT, null))
            val target = loadSelection(context).cycleConfiguredRepeat(config, lastNonRepeat)
            target.mode.save(context, target.repeatStyle.takeIf { target.mode == REPEAT })
        }

        fun loadSelection(context: Context): PlaybackSelection {
            val repeatStyle = preferences(context).getString(KEY_REPEAT_STYLE, null)
            return PlaybackSelection(load(context), RepeatStyle.entries.firstOrNull { it.name == repeatStyle }
                ?: RepeatStyle.REGULAR)
        }

        fun observe(context: Context): Flow<PlaybackMode> =
            observeSelection(context).map { it.mode }.distinctUntilChanged()

        fun observeSelection(context: Context): Flow<PlaybackSelection> = callbackFlow {
            val preferences = preferences(context)
            val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                if (key == KEY_MODE || key == KEY_REPEAT_STYLE) trySend(loadSelection(context))
            }
            preferences.registerOnSharedPreferenceChangeListener(listener)
            trySend(loadSelection(context))
            awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
        }.distinctUntilChanged()
    }
}

internal data class PlaybackSelection(val mode: PlaybackMode, val repeatStyle: RepeatStyle) {
    fun cycleConfiguredRepeat(
        config: AudioRepeatConfiguration,
        lastNonRepeat: PlaybackMode?
    ): PlaybackSelection = when {
        mode != PlaybackMode.REPEAT -> PlaybackSelection(PlaybackMode.REPEAT, config.styleFor(RepeatStyle.REGULAR))
        config.individual != null && config.styleFor(repeatStyle) == RepeatStyle.REGULAR ->
            copy(repeatStyle = RepeatStyle.INDIVIDUAL)
        else -> copy(mode = lastNonRepeat?.takeUnless { it == PlaybackMode.REPEAT } ?: PlaybackMode.STOP)
    }
}

internal enum class NextAction { UNAVAILABLE, SWITCH_OR_STOP, RESTART, ADVANCE }

internal const val EXTRA_AUDIO_QUEUE = "de.jeisfeld.songarchive.AUDIO_QUEUE"

internal fun Song.otherAudioTrack(currentTrack: Int): IndexedValue<String>? =
    audioTracks().withIndex().firstOrNull { it.index != currentTrack }

internal fun List<Song>.audioQueueIds(): List<String> =
    filter { it.audioTracks().isNotEmpty() }.map { it.id }

internal fun Intent.putAudioQueue(songIds: List<String>) {
    putStringArrayListExtra(EXTRA_AUDIO_QUEUE, ArrayList(songIds))
}

internal fun Context.startAudioPlayback(song: Song, songIds: List<String> = emptyList()) {
    startForegroundService(Intent(this, AudioPlayerService::class.java).apply {
        action = "PLAY"
        putExtra("SONG", song)
        putAudioQueue(songIds)
    })
}

internal class PlaybackQueue(private val songIds: List<String>, selectedId: String) {
    private var position = songIds.indexOf(selectedId)
    private var forwardLimit = songIds.lastIndex

    private val hasNextSong: Boolean get() = position >= 0 && position < forwardLimit

    fun hasNext(song: Song, trackIndex: Int): Boolean =
        trackIndex < song.audioTracks().lastIndex || hasNextSong

    fun hasPrevious(trackIndex: Int): Boolean = trackIndex > 0 || position > 0

    suspend fun <T : Any> next(
        current: Song,
        trackIndex: Int,
        getSong: suspend (String) -> Song?,
        findRecording: (String, Int) -> T?
    ): Pair<Song, T>? {
        val tracks = current.audioTracks()
        findTrack(tracks, (trackIndex + 1)..tracks.lastIndex, findRecording)?.let { return current to it }
        if (!hasNextSong) return null
        val next = move(position + 1..forwardLimit, getSong, findRecording, forward = true)
        if (next == null) forwardLimit = position
        return next
    }

    suspend fun <T : Any> previous(
        current: Song,
        trackIndex: Int,
        getSong: suspend (String) -> Song?,
        findRecording: (String, Int) -> T?
    ): Pair<Song, T>? {
        findTrack(current.audioTracks(), (trackIndex - 1) downTo 0, findRecording)?.let { return current to it }
        return move((position - 1) downTo 0, getSong, findRecording, forward = false)
    }

    private suspend fun <T : Any> move(
        indices: IntProgression,
        getSong: suspend (String) -> Song?,
        findRecording: (String, Int) -> T?,
        forward: Boolean
    ): Pair<Song, T>? {
        for (index in indices) {
            val song = getSong(songIds[index])
            currentCoroutineContext().ensureActive()
            if (song == null) continue
            val tracks = song.audioTracks()
            val trackIndices = if (forward) tracks.indices else tracks.indices.reversed()
            val recording = findTrack(tracks, trackIndices, findRecording) ?: continue
            position = index
            return song to recording
        }
        return null
    }

    private fun <T : Any> findTrack(
        tracks: List<String>,
        indices: IntProgression,
        findRecording: (String, Int) -> T?
    ): T? = indices.firstNotNullOfOrNull { index -> findRecording(tracks[index], index) }
}
