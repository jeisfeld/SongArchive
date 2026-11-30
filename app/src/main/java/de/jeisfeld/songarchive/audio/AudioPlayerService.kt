package de.jeisfeld.songarchive.audio

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import de.jeisfeld.songarchive.R
import de.jeisfeld.songarchive.db.Song
import de.jeisfeld.songarchive.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class AudioPlayerService : Service() {
    private var song: Song? = null
    private lateinit var exoPlayer: ExoPlayer
    private lateinit var mediaSession: MediaSession
    private val offlineAudio by lazy { OfflineAudio.get(this) }
    private var isForegroundService = false
    private val playbackScope = CoroutineScope(Dispatchers.Main.immediate + SupervisorJob())
    private var progressJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()

        // Initialize ExoPlayer
        exoPlayer = ExoPlayer.Builder(this).build()
        mediaSession = MediaSession.Builder(this, exoPlayer).build()
        exoPlayer.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                sendPlaybackState()
                progressJob?.cancel()
                if (isPlaying) {
                    progressJob = playbackScope.launch {
                        while (true) {
                            delay(100)
                            sendPlaybackState()
                        }
                    }
                }
                startNotification()
            }
        })
        startNotification()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "PLAY" -> {
                val requestedSong = intent.getParcelableExtra<Song>("SONG")
                if (requestedSong != null) {
                    val online = isInternetAvailable(this)
                    val tracks = requestedSong.audioTracks()
                    val index = tracks.indexOfFirst { online || offlineAudio.localFile(it) != null }
                    if (index < 0 || !playTrack(requestedSong, index)) {
                        sendPlaybackState()
                        if (song == null) stopSelf()
                    }
                }
            }

            "CHANGESONG" -> {
                song?.let { playTrack(it, (PlaybackViewModel.currentMp3Id.value + 1) % 2) }
            }

            "PAUSE" -> {
                exoPlayer.pause()
                sendPlaybackState()
            }

            "RESUME" -> {
                if (exoPlayer.currentPosition >= exoPlayer.duration) exoPlayer.seekTo(0L)
                exoPlayer.play()
                sendPlaybackState()
            }

            "STOP" -> {
                song = null
                exoPlayer.stop()
                sendPlaybackState()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }

            "SEEK" -> {
                val position = intent.getLongExtra("SEEK_POSITION", 0L)
                exoPlayer.seekTo(position)
                sendPlaybackState()
            }
        }
        return START_STICKY
    }

    private fun playTrack(selectedSong: Song, index: Int): Boolean {
        val filename = selectedSong.audioTracks().getOrNull(index) ?: return false
        val uri = offlineAudio.localFile(filename)?.toUri()
            ?: audioUri(filename).takeIf { isInternetAvailable(this) }
            ?: return false

        song = selectedSong
        PlaybackViewModel.selectTrack(index)
        exoPlayer.stop()
        exoPlayer.setMediaItem(MediaItem.fromUri(uri))
        exoPlayer.prepare()
        exoPlayer.play()
        sendPlaybackState()
        return true
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            "AUDIO_PLAYER_CHANNEL",
            "Audio Playback",
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun createNotification(): Notification {
        val playPauseAction = if (exoPlayer.isPlaying) {
            PendingIntent.getService(
                this, 1, Intent(this, AudioPlayerService::class.java).setAction("PAUSE"),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        } else {
            PendingIntent.getService(
                this, 2, Intent(this, AudioPlayerService::class.java).setAction("RESUME"),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val stopAction = PendingIntent.getService(
            this, 3, Intent(this, AudioPlayerService::class.java).setAction("STOP"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val pendingIntent = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).apply {
                putExtra("SONG", song)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, "AUDIO_PLAYER_CHANNEL")
            .setContentTitle(song?.title ?: "Playing Audio")
            .setContentText(if (song?.author == null) "" else parseAuthors(song?.author ?: ""))
            .setSmallIcon(R.drawable.ic_launcher_white)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(pendingIntent)
            .addAction(
                if (exoPlayer.isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
                if (exoPlayer.isPlaying) "Pause" else "Play",
                playPauseAction
            )
            .addAction(R.drawable.ic_stop, "Stop", stopAction)
            .build()
    }

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }

    override fun onDestroy() {
        playbackScope.cancel()
        exoPlayer.release()
        mediaSession.release()
        super.onDestroy()
    }

    private fun sendPlaybackState() {
        PlaybackViewModel.updatePlaybackState(
            song,
            exoPlayer.isPlaying,
            exoPlayer.currentPosition,
            Math.max(0L, exoPlayer.duration)
        )
    }

    private fun startNotification() {
        val notification = createNotification()
        val notificationManager = getSystemService(NotificationManager::class.java)

        if (isForegroundService) {
            notificationManager.notify(1, notification)
        } else {
            startForeground(1, notification)
            isForegroundService = true
        }
    }

    fun parseAuthors(authors: String): String {
        val parts = authors.split(",")
        val builder = StringBuilder()

        parts.forEachIndexed { index, rawPart ->
            var trimmed = rawPart.trim()
            val useAmpersand = trimmed.endsWith("&") && index < parts.lastIndex

            if (trimmed.endsWith("&")) {
                trimmed = trimmed.dropLast(1).trimEnd()
            }

            val fullRegex = Regex("(.+?)\\s*\\[(https?://)?([^]]+)]")

            when {
                fullRegex.matches(trimmed) -> {
                    val match = fullRegex.find(trimmed)!!
                    val name = match.groupValues[1].trim()
                    builder.append(name)
                }

                else -> {
                    builder.append(trimmed)
                }
            }

            if (index < parts.size - 1) builder.append(if (useAmpersand) " & " else ", ")
        }

        return builder.toString()
    }
}