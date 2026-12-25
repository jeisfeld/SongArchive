package de.jeisfeld.songarchive.audio

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.SystemClock
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.ForwardingSimpleBasePlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.source.ClippingMediaSource
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.WrappingMediaSource
import androidx.media3.session.CommandButton
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import de.jeisfeld.songarchive.R
import de.jeisfeld.songarchive.db.AppDatabase
import de.jeisfeld.songarchive.db.Song
import de.jeisfeld.songarchive.ui.MainActivity
import de.jeisfeld.songarchive.ui.parseAuthors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.nio.file.Files
import kotlin.time.Duration.Companion.seconds

@OptIn(UnstableApi::class)
class AudioPlayerService : MediaSessionService() {
    private var song: Song? = null
    private var recordingItem: MediaItem? = null
    private var recordingDurationUs = C.TIME_UNSET
    private val mediaSources by lazy { DefaultMediaSourceFactory(this) }
    private val playerHandler by lazy { Handler(player.applicationLooper) }
    private var repeatConfiguration: AudioRepeatConfiguration? = null
    private var repeatSequence: AudioRepeatSequence? = null
    private var sectionIsActive = false
    private var crossfadePreparation: Job? = null
    private var crossfadeAttempted = false
    private val crossfadeAudio = mutableMapOf<LoopCrossfade, File>()
    private val crossfadeDirectory = lazy { Files.createTempDirectory(cacheDir.toPath(), "playback-loop-").toFile() }
    private var overlapMidpointReached = false
    private var queue: PlaybackQueue? = null
    private lateinit var player: ExoPlayer
    private lateinit var session: MediaSession
    private lateinit var notificationPlayer: NotificationPlayer
    private val offlineAudio by lazy { OfflineAudio.get(this) }
    private val songDao by lazy { AppDatabase.getDatabase(this).songDao() }
    private val playbackScope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private var progressJob: Job? = null
    private val repetitionTimer = RepetitionTimer()
    private var repetitionLimitMillis: Long? = null
    private var advanceJob: Job? = null
    private val audioManager by lazy { getSystemService(AudioManager::class.java) }
    private var focusRequest: AudioFocusRequest? = null
    private var pendingRewindMillis: Long? = null
    private var volumeBeforeDucking: Float? = null
    private val playbackRequested: Boolean
        get() = player.playWhenReady || pendingRewindMillis != null
    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && pendingRewindMillis != null) {
                setPlaybackRequested(false)
            }
        }
    }
    private val stopCommand = SessionCommand("de.jeisfeld.songarchive.STOP_AUDIO", Bundle.EMPTY)
    private val modeCommand = SessionCommand("de.jeisfeld.songarchive.CYCLE_PLAYBACK_MODE", Bundle.EMPTY)

    override fun onCreate() {
        super.onCreate()
        repetitionLimitMillis = RepetitionDuration.limitMillis(RepetitionDuration.load(this))
        setMediaNotificationProvider(
            DefaultMediaNotificationProvider.Builder(this)
                .setChannelId("AUDIO_PLAYER_CHANNEL")
                .setChannelName(R.string.audio_playback)
                .build()
                .apply { setSmallIcon(R.drawable.ic_launcher_white) }
        )
        setShowNotificationForIdlePlayer(SHOW_NOTIFICATION_FOR_IDLE_PLAYER_NEVER)
        val renderers = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(
                context: Context, enableFloatOutput: Boolean, enableAudioOutputPlaybackParams: Boolean
            ): AudioSink = DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
                .setAudioProcessors(arrayOf(LoopBoundaryProcessor()))
                .build()
        }
        player = ExoPlayer.Builder(this, renderers)
            .setAudioAttributes(AudioAttributes.DEFAULT, false)
            .setHandleAudioBecomingNoisy(true)
            .build()
        // Give the queued overlap and the incoming clip time to buffer before the loop cut.
        player.setPreloadConfiguration(ExoPlayer.PreloadConfiguration(5.seconds.inWholeMicroseconds))
        notificationPlayer = NotificationPlayer(player)
        session = MediaSession.Builder(this, notificationPlayer)
            .setCallback(object : MediaSession.Callback {
                override fun onConnect(
                    session: MediaSession, controller: MediaSession.ControllerInfo
                ): MediaSession.ConnectionResult =
                    MediaSession.ConnectionResult.AcceptedResultBuilder(session, controller)
                        .setAvailableSessionCommands(
                            MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS.buildUpon()
                                .add(stopCommand)
                                .add(modeCommand)
                                .build()
                        )
                        .build()

                override fun onCustomCommand(
                    session: MediaSession, controller: MediaSession.ControllerInfo,
                    customCommand: SessionCommand, args: Bundle
                ): ListenableFuture<SessionResult> {
                    when (customCommand) {
                        stopCommand -> stopPlayback()
                        modeCommand -> PlaybackMode.load(this@AudioPlayerService).cycle().save(this@AudioPlayerService)
                        else -> return super.onCustomCommand(session, controller, customCommand, args)
                    }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
            })
            .setMediaButtonPreferences(mediaButtons(PlaybackMode.load(this)))
            .setShowPlayButtonIfPlaybackIsSuppressed(false)
            .build()
        addSession(session)
        ContextCompat.registerReceiver(
            this, noisyReceiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        playbackScope.launch {
            PlaybackMode.observeSelection(this@AudioPlayerService).collect {
                refreshRepeatSection()
                val mode = PlaybackMode.load(this@AudioPlayerService)
                session.setMediaButtonPreferences(mediaButtons(mode))
                notificationPlayer.refreshNavigation()
            }
        }
        playbackScope.launch {
            RepetitionDuration.observe(this@AudioPlayerService).collect { minutes ->
                repetitionLimitMillis = RepetitionDuration.limitMillis(minutes)
                checkRepetitionDuration()
                if (repeatSequence?.repeatEachPart == true) updateRepeatSection(PlaybackMode.load(this@AudioPlayerService))
            }
        }
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                checkRepetitionDuration()
                progressJob?.cancel()
                if (isPlaying) {
                    progressJob = playbackScope.launch {
                        while (true) {
                            delay(100)
                            checkRepetitionDuration()
                            publishState()
                        }
                    }
                }
                publishState()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY) {
                    abandonAudioFocus()
                }
                publishState()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                publishState()
                if (playbackState == Player.STATE_ENDED) onRecordingEnded()
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                publishState(reportCrossfadeJump = false)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                    val current = player.currentMediaItemIndex
                    if (current > 0) player.removeMediaItems(0, current)
                    refreshRepeatSection()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (sectionIsActive || player.currentMediaItem.recordingPart() is RecordingPart.Overlap ||
                    (player.currentMediaItem.recordingPart() as? RecordingPart.Body)?.endMillis != null
                ) {
                    // A recording may be unseekable or shorter than the configured start time.
                    val position = player.currentMediaItem.recordingPosition(player.currentPosition)
                    if (crossfadeAudio.isNotEmpty()) {
                        Log.w("AudioPlayerService", "Could not play loop crossfade", error)
                        crossfadePreparation?.cancel()
                        crossfadeAudio.clear()
                    } else {
                        repeatConfiguration = null
                        repeatSequence = null
                    }
                    setRecordingItems(position)
                } else if (PlaybackMode.load(this@AudioPlayerService) == PlaybackMode.NEXT) {
                    playAdjacent()
                } else {
                    stopPlayback()
                }
            }
        })
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession = session

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // MediaSessionService must receive its media-button and notification intents.
        super.onStartCommand(intent, flags, startId)
        when (intent?.action) {
            "PLAY" -> {
                val requestedSong = IntentCompat.getParcelableExtra(intent, "SONG", Song::class.java)
                val recording = requestedSong?.let(::firstPlayableRecording)
                if (requestedSong != null && recording != null) {
                    advanceJob?.cancel()
                    queue = PlaybackQueue(intent.getStringArrayListExtra(EXTRA_AUDIO_QUEUE).orEmpty(), requestedSong.id)
                    playTrack(requestedSong, recording)
                } else if (song == null) {
                    stopPlayback()
                }
            }

            "CHANGESONG" -> switchRecording(playWhenReady = true)
            "PAUSE" -> setPlaybackRequested(false)
            "RESUME" -> setPlaybackRequested(true)
            "SEEK" -> seekRecording(intent.getLongExtra("SEEK_POSITION", 0L).coerceAtLeast(0))
            "STOP" -> stopPlayback()
        }
        return START_NOT_STICKY
    }

    private fun checkRepetitionDuration() {
        val repeating = song != null && repeatSequence?.repeatEachPart != true &&
            PlaybackMode.load(this) == PlaybackMode.REPEAT
        val expired = repetitionTimer.update(
            nowMillis = SystemClock.elapsedRealtime(),
            repeating = repeating,
            playing = player.isPlaying,
            limitMillis = repeatSequence.repetitionCutoffMillis(repetitionLimitMillis, recordingDurationUs / 1000),
            canEndRepetition = repeatSequence.canEndRepetition(player.currentMediaItem.recordingPart())
        )
        if (expired) {
            repetitionTimer.reset()
            PlaybackMode.STOP.save(this)
        }
    }

    private fun onRecordingEnded() {
        checkRepetitionDuration()
        when (PlaybackMode.load(this)) {
            PlaybackMode.STOP -> stopPlayback()
            PlaybackMode.REPEAT -> {
                val sequence = repeatSequence
                if (sequence?.repeatEachPart == true && repetitionLimitMillis != null) {
                    PlaybackMode.STOP.save(this)
                    stopPlayback()
                } else {
                    if (sequence == null) player.seekTo(0L)
                    else setRecordingItems(sequence.firstStartMillis, repeatIndex = 0)
                    setPlaybackRequested(true)
                }
            }
            PlaybackMode.NEXT -> playAdjacent()
        }
    }

    private fun mediaButtons(mode: PlaybackMode): List<CommandButton> = buildList {
        val modeIcon = when (mode) {
            PlaybackMode.STOP -> CommandButton.ICON_REPEAT_OFF
            PlaybackMode.REPEAT -> CommandButton.ICON_REPEAT_ONE
            PlaybackMode.NEXT -> CommandButton.ICON_QUEUE_NEXT
        }
        add(CommandButton.Builder(modeIcon)
            .setSessionCommand(modeCommand)
            .setDisplayName(getString(R.string.audio_cycle_mode, getString(mode.label)))
            .setSlots(CommandButton.SLOT_BACK_SECONDARY, CommandButton.SLOT_OVERFLOW)
            .build())
        add(CommandButton.Builder(CommandButton.ICON_STOP)
            .setSessionCommand(stopCommand)
            .setDisplayName(getString(R.string.audio_stop))
            .setSlots(CommandButton.SLOT_FORWARD_SECONDARY, CommandButton.SLOT_OVERFLOW)
            .build())
    }

    private inner class NotificationPlayer(player: Player) : ForwardingSimpleBasePlayer(player) {
        fun refreshNavigation() = invalidateState()

        private var crossfadePosition: Long? = null

        fun reportCrossfadeJump(position: Long) {
            crossfadePosition = position
            try {
                invalidateState()
            } finally {
                crossfadePosition = null
            }
        }

        override fun getState(): State {
            val state = super.getState()
            val builder = state.buildUpon()
                .setAvailableCommands(state.availableCommands.withNotificationNavigation(hasRecording = song != null))
            val item = recordingItem
            if (item != null && player.currentMediaItem.recordingPart() != null && !state.timeline.isEmpty) {
                val playingItem = player.currentMediaItem
                builder.setPlaylist(listOf(
                    MediaItemData.Builder(item)
                        .setMediaItem(item)
                        .setMediaMetadata(state.currentMetadata)
                        .setTracks(state.currentTracks)
                        .setIsSeekable(player.isCurrentMediaItemSeekable)
                        .setDurationUs(recordingDurationUs)
                        .build()
                ))
                    .setCurrentMediaItemIndex(0)
                    .setContentPositionMs { playingItem.recordingPosition(state.contentPositionMsSupplier.get()) }
                    .setContentBufferedPositionMs {
                        playingItem.recordingPosition(state.contentBufferedPositionMsSupplier.get())
                            .coerceAtLeast(playingItem.recordingPosition(state.contentPositionMsSupplier.get()))
                    }
                val fadePosition = crossfadePosition
                if (fadePosition != null) {
                    builder.setPositionDiscontinuity(Player.DISCONTINUITY_REASON_AUTO_TRANSITION, fadePosition)
                } else if (state.hasPositionDiscontinuity) {
                    builder.setPositionDiscontinuity(
                        state.positionDiscontinuityReason,
                        playingItem.recordingPosition(state.discontinuityPositionMs)
                    )
                }
            }
            if (pendingRewindMillis != null) {
                builder.setPlayWhenReady(true, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
                    .setPlaybackSuppressionReason(Player.PLAYBACK_SUPPRESSION_REASON_TRANSIENT_AUDIO_FOCUS_LOSS)
            }
            return builder.build()
        }

        override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
            setPlaybackRequested(playWhenReady)
            return Futures.immediateVoidFuture()
        }

        override fun handleStop(): ListenableFuture<*> {
            stopPlayback()
            return Futures.immediateVoidFuture()
        }

        override fun handleSeek(mediaItemIndex: Int, positionMs: Long, seekCommand: Int): ListenableFuture<*> {
            val mode = PlaybackMode.load(this@AudioPlayerService)
            when (seekCommand) {
                Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM -> {
                    if (mode == PlaybackMode.NEXT && queue?.hasPrevious(PlaybackViewModel.currentMp3Id.value) == true) {
                        playAdjacent(forward = false, automatic = false)
                    } else {
                        restartRecording()
                    }
                }
                Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM -> when (mode.nextAction(
                    song?.let { queue?.hasNext(it, PlaybackViewModel.currentMp3Id.value) } == true,
                    player.isCurrentMediaItemSeekable
                )) {
                    NextAction.SWITCH_OR_STOP -> {
                        if (!switchRecording(playbackRequested)) stopPlayback()
                    }
                    NextAction.ADVANCE -> playAdjacent(forward = true, automatic = false)
                    NextAction.RESTART -> restartRecording()
                    NextAction.UNAVAILABLE -> Unit
                }
                else -> {
                    if (player.currentMediaItem.recordingPart() == null) {
                        return super.handleSeek(mediaItemIndex, positionMs, seekCommand)
                    }
                    seekRecording(positionMs.coerceAtLeast(0))
                }
            }
            return Futures.immediateVoidFuture()
        }
    }

    private fun switchRecording(playWhenReady: Boolean): Boolean {
        val current = song ?: return false
        val other = current.otherAudioTrack(PlaybackViewModel.currentMp3Id.value) ?: return false
        val recording = findRecording(other.value, other.index) ?: return false
        advanceJob?.cancel()
        playTrack(current, recording, playWhenReady)
        return true
    }

    private fun restartRecording() {
        if (player.isCurrentMediaItemSeekable) seekRecording(0L)
    }

    private fun seekRecording(positionMillis: Long) {
        val selection = PlaybackMode.loadSelection(this)
        val selectedSequence = repeatConfiguration?.sequenceFor(selection.repeatStyle)
        if (selection.mode == PlaybackMode.REPEAT && selectedSequence != null &&
            (!selectedSequence.repeatEachPart || repetitionLimitMillis == null)
        ) {
            seekConfiguredRepeat(positionMillis, selection.repeatStyle, selectedSequence)
            return
        }

        val sequence = repeatSequence.takeIf { sectionIsActive }
        when (val part = player.currentMediaItem.recordingPart()) {
            is RecordingPart.Body -> {
                val end = part.endMillis
                if (positionMillis >= part.startMillis && (end == null || positionMillis < end)) {
                    player.seekTo(positionMillis - part.startMillis)
                } else {
                    val repeatIndex = part.repeatIndex?.let { sequence?.repeatIndexAt(positionMillis, it) }
                    setRecordingItems(positionMillis, repeatIndex = repeatIndex)
                }
            }
            is RecordingPart.Overlap -> {
                val repeatIndex = sequence?.repeatIndexAt(positionMillis, part.incomingIndex)
                setRecordingItems(positionMillis, repeatIndex = repeatIndex)
            }
            null -> player.seekTo(positionMillis)
        }
    }

    private fun seekConfiguredRepeat(positionMillis: Long, style: RepeatStyle, sequence: AudioRepeatSequence) {
        val item = recordingItem ?: return
        val current = player.currentMediaItem.recordingPart()
        val changed = selectRepeatSequence(style)
        sectionIsActive = true
        val source = current.takeUnless { changed }
        val fades = availableFades(sequence)
        val plan = if (sequence.repeatEachPart) {
            planIndefinitePartSeek(source, positionMillis, sequence, fades)
        } else {
            planOrderedPartSeek(source, positionMillis, sequence, fades)
        }
        val body = plan.current as RecordingPart.Body
        val offset = positionMillis - body.startMillis
        if (!changed && body == current) {
            player.seekTo(offset)
            applyRepeatPlan(item, body, plan)
        } else {
            setRecordingPlan(item, plan, offset)
            player.prepare()
        }
        prepareCrossfades(item, sequence)
    }

    private fun playAdjacent(forward: Boolean = true, automatic: Boolean = true) {
        if (advanceJob?.isActive == true) return
        val current = song ?: return
        val trackIndex = PlaybackViewModel.currentMp3Id.value
        advanceJob = playbackScope.launch {
            val adjacent = if (forward) {
                queue?.next(current, trackIndex, songDao::getSongById, ::findRecording)
            } else {
                queue?.previous(current, trackIndex, songDao::getSongById, ::findRecording)
            }
            when {
                adjacent != null -> playTrack(adjacent.first, adjacent.second, playWhenReady = automatic || playbackRequested)
                automatic || player.playbackState == Player.STATE_ENDED || player.playerError != null -> stopPlayback()
                !forward -> restartRecording()
            }
            notificationPlayer.refreshNavigation()
        }
    }

    private data class Recording(val index: Int, val uri: Uri)

    private fun firstPlayableRecording(song: Song): Recording? =
        song.audioTracks().withIndex().firstNotNullOfOrNull { (index, filename) ->
            findRecording(filename, index)
        }

    private fun findRecording(filename: String, index: Int): Recording? {
        val uri = offlineAudio.localFile(filename)?.toUri()
            ?: audioUri(filename).takeIf { isInternetAvailable(this) }
        return uri?.let { Recording(index, it) }
    }

    private fun playTrack(selectedSong: Song, recording: Recording, playWhenReady: Boolean = true) {
        repetitionTimer.reset()
        crossfadePreparation?.cancel()
        crossfadeAttempted = false
        crossfadeAudio.clear()
        overlapMidpointReached = false
        song = selectedSong
        PlaybackViewModel.selectTrack(recording.index)
        notificationPlayer.refreshNavigation()
        session.setSessionActivity(PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).apply {
                putExtra("SONG", selectedSong)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            }, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        ))
        repeatConfiguration = selectedSong.audioRepeatConfiguration(recording.index)
        repeatSequence = repeatConfiguration?.sequenceFor(PlaybackMode.loadSelection(this).repeatStyle)
        recordingDurationUs = C.TIME_UNSET
        recordingItem = MediaItem.Builder()
            .setMediaId(selectedSong.id)
            .setUri(recording.uri)
            .setMediaMetadata(MediaMetadata.Builder()
                .setTitle(selectedSong.title)
                .setArtist(parseAuthors(selectedSong.author).text)
                .build())
            .build()
        if (pendingRewindMillis != null) pendingRewindMillis = 0
        setRecordingItems(0L)
        setPlaybackRequested(playWhenReady)
        checkRepetitionDuration()
    }

    private fun refreshRepeatSection() {
        val selection = PlaybackMode.loadSelection(this)
        // Let an overlap already being heard finish before assigning the next sequence.
        val changed = selection.mode == PlaybackMode.REPEAT &&
            player.currentMediaItem.recordingPart() !is RecordingPart.Overlap &&
            selectRepeatSequence(selection.repeatStyle)
        if (changed) {
            updateRepeatSection(selection.mode, sequenceChanged = true)
            checkRepetitionDuration()
        } else {
            checkRepetitionDuration()
            updateRepeatSection(PlaybackMode.load(this))
        }
    }

    private fun selectRepeatSequence(style: RepeatStyle): Boolean {
        val sequence = repeatConfiguration?.sequenceFor(style)
        if (sequence == repeatSequence) return false
        repeatSequence = sequence
        repetitionTimer.reset()
        crossfadePreparation?.cancel()
        crossfadeAttempted = false
        return true
    }

    private fun updateRepeatSection(mode: PlaybackMode, sequenceChanged: Boolean = false) {
        val item = recordingItem ?: return
        val playing = player.currentMediaItem ?: return
        val part = playing.recordingPart() ?: return
        val sequence = repeatSequence.takeIf { mode == PlaybackMode.REPEAT }
        val resetPass = sequenceChanged || (sequence?.repeatEachPart == true && !sectionIsActive)
        val startingPart = if (resetPass && part is RecordingPart.Body) {
            part.copy(repeatIndex = null, repeatPass = 0)
        } else {
            part
        }
        sectionIsActive = sequence != null
        val plan = planRecording(startingPart, playing.recordingPosition(player.currentPosition), sequence)
        applyRepeatPlan(item, part, plan)
        if (sequence != null) prepareCrossfades(item, sequence)
    }

    private fun applyRepeatPlan(item: MediaItem, part: RecordingPart, plan: RepeatPlaybackPlan) {
        val index = player.currentMediaItemIndex

        // Keep the active period and queued sources that already match the new plan.
        val nextIndex = index + 1
        val retained = plan.upcoming.withIndex().takeWhile { (offset, next) ->
            nextIndex + offset < player.mediaItemCount &&
                player.getMediaItemAt(nextIndex + offset).recordingPart() == next
        }.size
        val removeFrom = nextIndex + retained
        if (removeFrom < player.mediaItemCount) player.removeMediaItems(removeFrom, player.mediaItemCount)
        if (retained < plan.upcoming.size) {
            player.addMediaSources(plan.upcoming.drop(retained).map { partSource(item, it) })
        }
        if (part != plan.current) player.replaceMediaItem(index, partItem(item, plan.current))
    }

    private fun setRecordingItems(
        position: Long,
        mode: PlaybackMode = PlaybackMode.load(this),
        repeatIndex: Int? = null
    ) {
        val item = recordingItem ?: return
        val sequenceChanged = mode == PlaybackMode.REPEAT &&
            selectRepeatSequence(PlaybackMode.loadSelection(this).repeatStyle)
        val sequence = repeatSequence.takeIf { mode == PlaybackMode.REPEAT }
        val index = repeatIndex?.takeIf { !sequenceChanged && sequence != null && it in sequence.parts.indices }
        sectionIsActive = sequence != null
        if (repeatSequence == null) {
            player.setMediaItem(item, position)
        } else {
            val start = index?.let { sequence?.parts?.get(it)?.startMillis } ?: 0L
            val plan = planRecording(RecordingPart.Body(start, repeatIndex = index), position, sequence)
            setRecordingPlan(item, plan, position - start)
        }
        player.prepare()
        if (sequence != null) prepareCrossfades(item, sequence)
    }

    private fun setRecordingPlan(item: MediaItem, plan: RepeatPlaybackPlan, offset: Long) {
        player.setMediaSources((listOf(plan.current) + plan.upcoming).map { partSource(item, it) }, 0, offset)
    }

    private fun availableFades(sequence: AudioRepeatSequence?): Map<Int, LoopCrossfade> =
        sequence?.crossfades()?.filterValues { it in crossfadeAudio }.orEmpty()

    private fun planRecording(
        part: RecordingPart,
        position: Long,
        sequence: AudioRepeatSequence?,
        fades: Map<Int, LoopCrossfade> = availableFades(sequence)
    ): RepeatPlaybackPlan {
        if (sequence?.repeatEachPart != true) return planRepeatPlayback(part, position, sequence, fades)

        val repetitions = sequence.extraRepetitionsPerPart(repetitionLimitMillis, recordingDurationUs / 1000)
        return planPartByPartPlayback(part, position, sequence, fades, repetitions)
    }

    private fun prepareCrossfades(item: MediaItem, sequence: AudioRepeatSequence) {
        if (crossfadeAttempted) return
        val uri = item.localConfiguration?.uri ?: return
        crossfadeAttempted = true
        crossfadePreparation = playbackScope.launch {
            val fades = sequence.crossfades()
            val pending = fades.filterValues { it !in crossfadeAudio }.toMutableMap()
            while (pending.isNotEmpty()) {
                // A seek can make a later part's overlap the one needed first.
                val playing = player.currentMediaItem
                val part = playing.recordingPart()
                val nextOverlap = part?.takeIf { (it.repeatIndexForSeek() ?: 0) in sequence.parts.indices }?.let {
                    val position = playing.recordingPosition(player.currentPosition)
                    planRecording(it, position, sequence, fades).upcoming
                        .filterIsInstance<RecordingPart.Overlap>().firstOrNull()
                }
                val index = nextOverlap?.incomingIndex?.takeIf { it in pending } ?: pending.keys.first()
                val fade = pending.getValue(index)
                pending.remove(index)
                val overlap = try {
                    val prepared = withTimeoutOrNull(15_000) {
                        withContext(Dispatchers.IO) {
                            prepareLoopCrossfade(applicationContext, uri, fade, crossfadeDirectory.value)
                        }
                    }
                    if (prepared == null) {
                        Log.w("AudioPlayerService", "Timed out preparing crossfade into part ${index + 1}")
                    }
                    prepared
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    Log.w("AudioPlayerService", "Could not prepare loop crossfade into part ${index + 1}", error)
                    null
                }
                if (overlap != null && recordingItem === item && repeatSequence == sequence) {
                    crossfadeAudio[fade] = overlap
                    if (sectionIsActive) updateRepeatSection(PlaybackMode.load(this@AudioPlayerService))
                }
            }
        }
    }

    private fun partItem(item: MediaItem, part: RecordingPart): MediaItem = when (part) {
        is RecordingPart.Body -> item.buildUpon()
            .setClippingConfiguration(MediaItem.ClippingConfiguration.Builder()
                .setStartPositionMs(part.startMillis)
                .setEndPositionMs(part.endMillis ?: C.TIME_END_OF_SOURCE)
                .build())
            .setTag(part)
            .build()
        is RecordingPart.Overlap -> item.buildUpon()
            .setUri(Uri.fromFile(crossfadeAudio.getValue(part.fade)))
            .setTag(part)
            .build()
    }

    private fun MediaItem?.recordingPart(): RecordingPart? = this?.localConfiguration?.tag as? RecordingPart

    private fun MediaItem?.loopCrossfade(): LoopCrossfade? = (recordingPart() as? RecordingPart.Overlap)?.fade

    private fun MediaItem?.recordingPosition(position: Long): Long = when (val part = recordingPart()) {
        is RecordingPart.Body -> position + part.startMillis
        is RecordingPart.Overlap -> part.fade.recordingPosition(position + part.fade.outgoingStartMillis)
        null -> position
    }

    private fun partSource(item: MediaItem, part: RecordingPart): MediaSource {
        val child = partItem(item, part)
        if (part is RecordingPart.Overlap) return mediaSources.createMediaSource(child)

        val source = mediaSources.createMediaSource(item)
        val fullDurationSource = object : WrappingMediaSource(source) {
            override fun onChildSourceInfoRefreshed(timeline: Timeline) {
                if (!timeline.isEmpty) {
                    val duration = timeline.getWindow(0, Timeline.Window()).durationUs
                    if (duration != C.TIME_UNSET) {
                        playerHandler.post {
                            if (recordingItem === item && recordingDurationUs != duration) {
                                recordingDurationUs = duration
                                checkRepetitionDuration()
                                if (repeatSequence?.repeatEachPart == true && sectionIsActive) {
                                    updateRepeatSection(PlaybackMode.load(this@AudioPlayerService))
                                }
                                notificationPlayer.refreshNavigation()
                                publishState()
                            }
                        }
                    }
                }
                super.onChildSourceInfoRefreshed(timeline)
            }
        }
        // Keep the clip start available to the player-facing timeline and seek handlers.
        fullDurationSource.updateMediaItem(child)
        return ClippingMediaSource.Builder(fullDurationSource)
            .setClippingConfiguration(child.clippingConfiguration)
            .setEnableClippingInMediaPeriod(true)
            .build()
    }

    private fun setPlaybackRequested(play: Boolean) {
        if (play) {
            if (song != null && pendingRewindMillis == null && requestAudioFocus()) player.play()
        } else {
            advanceJob?.cancel()
            abandonAudioFocus()
            player.pause()
        }
        notificationPlayer.refreshNavigation()
        publishState()
    }

    private fun requestAudioFocus(): Boolean {
        if (focusRequest != null) return true
        lateinit var request: AudioFocusRequest
        request = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(player.audioAttributes.platformAudioAttributes)
            // Handle duckable interruptions according to the user's setting.
            .setWillPauseWhenDucked(true)
            .setAcceptsDelayedFocusGain(true)
            .setOnAudioFocusChangeListener({ change ->
                if (focusRequest === request) onAudioFocusChanged(change)
            }, Handler(mainLooper))
            .build()

        return when (audioManager.requestAudioFocus(request)) {
            AudioManager.AUDIOFOCUS_REQUEST_GRANTED -> {
                focusRequest = request
                true
            }
            AudioManager.AUDIOFOCUS_REQUEST_DELAYED -> {
                focusRequest = request
                pendingRewindMillis = 0
                false
            }
            else -> false
        }
    }

    private fun onAudioFocusChanged(change: Int) {
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS -> setPlaybackRequested(false)
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                if (!player.playWhenReady) return
                val rewindMillis = AudioInterruptionMode.load(this).rewindOnFocusLoss(
                    canDuck = change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK
                )
                if (rewindMillis == null) {
                    if (volumeBeforeDucking == null) {
                        volumeBeforeDucking = player.volume
                        player.volume *= 0.2f
                    }
                } else {
                    pendingRewindMillis = rewindMillis
                    player.pause()
                    restoreVolume()
                    notificationPlayer.refreshNavigation()
                    publishState()
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                restoreVolume()
                val rewindMillis = pendingRewindMillis ?: return
                pendingRewindMillis = null
                if (rewindMillis > 0 && player.isCurrentMediaItemSeekable) {
                    player.seekTo(interruptionResumePosition(player.currentPosition, rewindMillis))
                }
                setPlaybackRequested(true)
            }
        }
    }

    private fun restoreVolume() {
        volumeBeforeDucking?.let { player.volume = it }
        volumeBeforeDucking = null
    }

    private fun abandonAudioFocus() {
        pendingRewindMillis = null
        focusRequest?.let(audioManager::abandonAudioFocusRequest)
        focusRequest = null
        restoreVolume()
    }

    private fun stopPlayback() {
        repetitionTimer.reset()
        advanceJob?.cancel()
        crossfadePreparation?.cancel()
        crossfadeAudio.clear()
        abandonAudioFocus()
        player.pause()
        song = null
        recordingItem = null
        repeatConfiguration = null
        repeatSequence = null
        sectionIsActive = false
        queue = null
        notificationPlayer.refreshNavigation()
        player.stop()
        player.clearMediaItems()
        publishState()
        stopSelf()
    }

    private fun publishState(reportCrossfadeJump: Boolean = true) {
        val current = song
        if (current == null) {
            PlaybackViewModel.updatePlaybackState(null, false, 0L, 0L)
        } else {
            val item = player.currentMediaItem
            val clipPosition = player.currentPosition
            val position = item.recordingPosition(clipPosition)
            val fade = item.loopCrossfade()
            val enteredIncomingHalf = fade != null && clipPosition >= fade.beforeMillis
            val jumped = reportCrossfadeJump && enteredIncomingHalf && !overlapMidpointReached
            overlapMidpointReached = enteredIncomingHalf
            if (jumped) notificationPlayer.reportCrossfadeJump(position)
            PlaybackViewModel.updatePlaybackState(
                current,
                player.isPlaying || pendingRewindMillis != null,
                position,
                if (item.recordingPart() != null) (recordingDurationUs / 1000).coerceAtLeast(0L) else player.duration.coerceAtLeast(0L)
            )
        }
    }

    override fun onDestroy() {
        playbackScope.cancel()
        unregisterReceiver(noisyReceiver)
        abandonAudioFocus()
        removeSession(session)
        session.release()
        player.release()
        if (crossfadeDirectory.isInitialized()) crossfadeDirectory.value.deleteRecursively()
        PlaybackViewModel.updatePlaybackState(null, false, 0L, 0L)
        super.onDestroy()
    }
}


// Android can rearrange custom actions when a navigation action disappears.
// Keep both navigation commands available while the service has a recording.
internal fun Player.Commands.withNotificationNavigation(hasRecording: Boolean): Player.Commands {
    val navigationCommands = intArrayOf(
        Player.COMMAND_SEEK_TO_PREVIOUS, Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
        Player.COMMAND_SEEK_TO_NEXT, Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM
    )
    val builder = buildUpon()
    if (hasRecording) builder.addAll(*navigationCommands) else builder.removeAll(*navigationCommands)
    return builder.build()
}
