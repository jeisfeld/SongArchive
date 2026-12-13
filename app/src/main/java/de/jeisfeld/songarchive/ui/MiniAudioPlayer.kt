package de.jeisfeld.songarchive.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import de.jeisfeld.songarchive.R
import de.jeisfeld.songarchive.audio.AudioPlayerService
import de.jeisfeld.songarchive.audio.AudioRepeatConfiguration
import de.jeisfeld.songarchive.audio.OfflineAudio
import de.jeisfeld.songarchive.audio.PlaybackMode
import de.jeisfeld.songarchive.audio.RepeatStyle
import de.jeisfeld.songarchive.audio.audioKey
import de.jeisfeld.songarchive.audio.audioTracks
import de.jeisfeld.songarchive.audio.parseAudioRepeatConfiguration
import de.jeisfeld.songarchive.audio.rememberAudioOnline
import de.jeisfeld.songarchive.audio.PlaybackViewModel
import de.jeisfeld.songarchive.db.Song
import de.jeisfeld.songarchive.ui.theme.AppColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MiniAudioPlayer(
    song: Song
) {
    val isPlaying by PlaybackViewModel.isPlaying.collectAsState()
    val currentTime by PlaybackViewModel.currentProgress.collectAsState()
    val totalDuration by PlaybackViewModel.totalDuration.collectAsState()
    val context = LocalContext.current
    val online = rememberAudioOnline()
    val downloadedAudio by OfflineAudio.get(context).downloads.collectAsState()
    val currentTrack by PlaybackViewModel.currentMp3Id.collectAsState()
    val tracks = song.audioTracks()
    val repeatConfig = remember(song.audioConfig) { parseAudioRepeatConfiguration(song.audioConfig) }
    val hasRepeat = repeatConfig != null

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start =  dimensionResource(id = R.dimen.spacing_medium), end = dimensionResource(id = R.dimen.spacing_medium), top = dimensionResource(id = R.dimen.spacing_small)),
        colors = CardDefaults.cardColors(containerColor = AppColors.BackgroundShaded)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = dimensionResource(id = R.dimen.spacing_medium))
        ) {
            // Current Time
            Text(
                text = formatTime(currentTime),
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextColor,
                modifier = Modifier.padding(end = dimensionResource(id = R.dimen.spacing_medium))
            )

            // Progress Bar (with Ball Indicator)
            val sliderState = remember { SliderState() }
            sliderState.value = if (totalDuration > 0) currentTime.toFloat() / totalDuration else 0f
            Slider(
                state = sliderState,
                onValueChange = { progress ->
                    val newPosition = (progress * totalDuration).toLong()
                    PlaybackViewModel.setProgress(newPosition)
                    val intent = Intent(context, AudioPlayerService::class.java).apply {
                        action = "SEEK"
                        putExtra("SEEK_POSITION", (progress * totalDuration).toLong())
                    }
                    context.startService(intent)
                },
                modifier = Modifier.weight(1f),
                thumb = {
                    Box(
                        modifier = Modifier
                            .background(AppColors.TextColor, shape = CircleShape)
                            .padding(1.dp)
                            .size(width = 1.dp, height = 15.dp)
                    )
                },
                track = {
                    SliderDefaults.Track(
                        sliderState = it,
                        modifier = Modifier.height(12.dp),
                        thumbTrackGapSize = 0.dp,
                        trackInsideCornerSize = 0.dp,
                        drawStopIndicator = null,
                        colors = SliderDefaults.colors(
                            thumbColor = AppColors.TextColor,
                            activeTrackColor = AppColors.TextColorLight,
                            inactiveTrackColor = AppColors.ForegroundVeryLight
                        )
                    )
                }
            )

            // Total Duration
            Text(
                text = formatTime(totalDuration),
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextColor,
                modifier = Modifier.padding(start = dimensionResource(id = R.dimen.spacing_medium))
            )

            val playbackSpacing = dimensionResource(R.dimen.spacing_medium)
            val repeatSpacing = playbackSpacing * 0.75f
            Spacer(modifier = Modifier.width(if (hasRepeat && tracks.size == 1) repeatSpacing else playbackSpacing))

            if (tracks.size > 1) {
                val nextTrack = tracks[(currentTrack + 1) % tracks.size]
                IconButton(
                    modifier = Modifier.padding(end = if (hasRepeat) repeatSpacing else playbackSpacing)
                        .size(dimensionResource(id = R.dimen.icon_size_small)),
                    enabled = online || audioKey(nextTrack) in downloadedAudio,
                    onClick = {
                        val intent = Intent(context, AudioPlayerService::class.java).setAction("CHANGESONG")
                        context.startService(intent)
                    }
                ) {
                    Icon(
                        painter = painterResource(
                            id = R.drawable.ic_next
                        ),
                        contentDescription = "Next",
                        tint = AppColors.TextColor,
                        modifier = Modifier.size(dimensionResource(id = R.dimen.icon_size_small))
                    )
                }
            }

            if (repeatConfig != null) RepeatToggle(song.id, repeatConfig, Modifier.padding(end = repeatSpacing))

            // Play/Pause Toggle Button
            IconButton(modifier = Modifier.padding(end = dimensionResource(id = R.dimen.spacing_medium)).size(dimensionResource(id = R.dimen.icon_size_small)),
                onClick = {
                    context.startService(Intent(context, AudioPlayerService::class.java)
                        .setAction(if (isPlaying) "PAUSE" else "RESUME"))
                }
            ) {
                Icon(
                    painter = painterResource(
                        id = if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play
                    ),
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = AppColors.TextColor,
                    modifier = Modifier.size(dimensionResource(id = R.dimen.icon_size_small))
                )
            }
        }
    }
}

@Composable
private fun RepeatToggle(songId: String, config: AudioRepeatConfiguration, modifier: Modifier) {
    val context = LocalContext.current
    val selection by remember(context) { PlaybackMode.observeSelection(context) }
        .collectAsState(initial = PlaybackMode.loadSelection(context))
    val repeating = selection.mode == PlaybackMode.REPEAT
    val style = config.styleFor(if (repeating) selection.repeatStyle else RepeatStyle.REGULAR)
    val individual = style == RepeatStyle.INDIVIDUAL
    val description = stringResource(if (repeating) R.string.audio_repeat_on else R.string.audio_repeat_off)
    var showDuration by rememberSaveable(songId) { mutableStateOf(false) }
    val openDuration: (() -> Unit)? = if (repeating) {
        { showDuration = true }
    } else {
        null
    }

    Box(
        modifier = modifier
            .size(dimensionResource(id = R.dimen.icon_size_small))
            .clip(CircleShape)
            .combinedClickable(
                role = Role.Button,
                onClick = { PlaybackMode.cycleConfiguredRepeat(context, config) },
                onLongClick = openDuration,
                onLongClickLabel = if (repeating) stringResource(R.string.audio_repetition_duration) else null
            )
            .semantics { stateDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painter = painterResource(if (individual) R.drawable.ic_repeat_parts else R.drawable.ic_repeat),
            contentDescription = stringResource(
                if (individual) R.string.audio_repeat_individual_parts else R.string.audio_mode_repeat
            ),
            tint = if (repeating) AppColors.TextColor else AppColors.ForegroundVeryLight,
            modifier = Modifier.size(dimensionResource(R.dimen.icon_size_small))
        )
    }

    if (showDuration) RepetitionDurationDialog(onDismiss = { showDuration = false })
}

fun formatTime(ms: Long): String {
    val minutes = (ms / 1000) / 60
    val seconds = (ms / 1000) % 60
    return "%02d:%02d".format(minutes, seconds)
}

