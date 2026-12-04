package de.jeisfeld.songarchive.ui

import android.content.Intent
import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStoreOwner
import de.jeisfeld.songarchive.R
import de.jeisfeld.songarchive.audio.AudioPlayerService
import de.jeisfeld.songarchive.audio.startAudioPlayback
import de.jeisfeld.songarchive.audio.OfflineAudio
import de.jeisfeld.songarchive.audio.canPlayAudio
import de.jeisfeld.songarchive.audio.PlaybackViewModel
import de.jeisfeld.songarchive.audio.rememberAudioOnline
import de.jeisfeld.songarchive.db.FavoriteListViewModel
import de.jeisfeld.songarchive.db.Meaning
import de.jeisfeld.songarchive.db.Song
import de.jeisfeld.songarchive.network.DisplayStyle
import de.jeisfeld.songarchive.network.EXTRA_CHORD_MARKUP
import de.jeisfeld.songarchive.network.EXTRA_CHORD_TRANSPOSITION
import de.jeisfeld.songarchive.network.EXTRA_CHORD_CAPO
import de.jeisfeld.songarchive.network.PeerConnectionAction
import de.jeisfeld.songarchive.network.PeerConnectionMode
import de.jeisfeld.songarchive.network.PeerConnectionService
import de.jeisfeld.songarchive.network.PeerConnectionViewModel
import de.jeisfeld.songarchive.ui.favoritelists.AddToFavoriteListDialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun ViewerControlButtons(
    showButtons: Boolean,
    isShowingLyrics: Boolean,
    song: Song?,
    displayStyle: DisplayStyle,
    meanings: List<Meaning> = emptyList(),
    audioQueue: List<String> = emptyList(),
    onShowMeaningChange: (Boolean) -> Unit,
    onDisplayLyricsPage: (String?) -> Unit,
    onClose: () -> Unit,
    onEditSong: ((Song) -> Unit)? = null,
    beforePlayback: (@Composable () -> Unit)? = null,
    chordTransposition: Int = 0,
    chordCapo: Int? = null,
) {
    val context = LocalContext.current
    val downloadedAudio by OfflineAudio.get(context).downloads.collectAsState()
    val online = rememberAudioOnline()
    val configuration = LocalConfiguration.current
    val isPortraitPhone = configuration.orientation == Configuration.ORIENTATION_PORTRAIT &&
        configuration.smallestScreenWidthDp <= 600
    val showPlayback = displayStyle == DisplayStyle.STANDARD ||
        (!isShowingLyrics && displayStyle == DisplayStyle.REMOTE_DEFAULT)
    val favoriteViewModel = ViewModelProvider(context as ViewModelStoreOwner)[FavoriteListViewModel::class.java]
    val favoriteLists by favoriteViewModel.lists.collectAsState()
    var showAddDialog by remember { mutableStateOf(false) }
    var initialListIds by remember { mutableStateOf(setOf<Int>()) }
    val hasSentLyrics = remember { mutableStateOf(false) }
    val currentChunk = remember { mutableStateOf<String?>(null) }
    val currentTransposition by rememberUpdatedState(chordTransposition)
    val currentCapo by rememberUpdatedState(chordCapo)

    LaunchedEffect(showAddDialog, song) {
        if (showAddDialog && song != null) {
            initialListIds = withContext(Dispatchers.IO) { favoriteViewModel.getListsForSong(song.id).toSet() }
        } else {
            initialListIds = emptySet()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(8.dp),
        contentAlignment = Alignment.TopEnd
    ) {
        AnimatedVisibility(
            visible = showButtons,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            val pagedSong = song?.takeIf {
                it.lyricsPaged != null && displayStyle == DisplayStyle.STANDARD && (hasSentLyrics.value || isShowingLyrics)
            }
            val chunks = pagedSong?.lyricsPaged?.let {
                listOf(null as String?) + it.split('|').map { part -> part.trim() }
            } ?: emptyList()
            val pagingOnSeparateRow = isPortraitPhone || chunks.size > 8
            Column(horizontalAlignment = Alignment.End) {
                val rowModifier = if (beforePlayback == null && meanings.isEmpty()) Modifier else {
                    Modifier.horizontalScroll(rememberScrollState(), reverseScrolling = true)
                }
                Row(modifier = rowModifier, verticalAlignment = Alignment.CenterVertically) {
                    if (PeerConnectionViewModel.peerConnectionMode == PeerConnectionMode.SERVER && PeerConnectionViewModel.connectedDevices > 0
                        && displayStyle == DisplayStyle.STANDARD
                    ) {
                        Box(
                            modifier = Modifier
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.White.copy(alpha = 0.6f), Color.White.copy(alpha = 0.3f))
                                    ),
                                    shape = RoundedCornerShape(50)
                                )
                                .size(dimensionResource(id = R.dimen.icon_size_large))
                                .clip(RoundedCornerShape(50))
                                .pointerInput(Unit) {
                                    detectTapGestures(
                                        onTap = {
                                            song?.let {
                                                val serviceIntent = Intent(context, PeerConnectionService::class.java).apply {
                                                    if (hasSentLyrics.value || currentChunk.value == null) {
                                                        setAction(PeerConnectionAction.DISPLAY_SONG.toString())
                                                        putExtra("ACTION", PeerConnectionAction.DISPLAY_SONG)
                                                        putExtra("SONG_ID", song.id)
                                                        putExtra(
                                                            "STYLE",
                                                            if (hasSentLyrics.value) DisplayStyle.REMOTE_BLACK else DisplayStyle.REMOTE_DEFAULT
                                                        )
                                                        putExtra("LYRICS", song.lyrics)
                                                        putExtra("LYRICS_SHORT", song.lyricsShort)
                                                        putExtra(EXTRA_CHORD_MARKUP, song.chordmarkup)
                                                        putExtra(EXTRA_CHORD_TRANSPOSITION, currentTransposition)
                                                        currentCapo?.let { putExtra(EXTRA_CHORD_CAPO, it) }
                                                    } else {
                                                        setAction(PeerConnectionAction.DISPLAY_LYRICS.toString())
                                                        putExtra("ACTION", PeerConnectionAction.DISPLAY_LYRICS)
                                                        putExtra("STYLE", DisplayStyle.REMOTE_DEFAULT)
                                                        putExtra("LYRICS", currentChunk.value)
                                                    }
                                                }
                                                context.startService(serviceIntent)
                                            }
                                            hasSentLyrics.value = !hasSentLyrics.value
                                        },
                                        onLongPress = {
                                            song?.let {
                                                val serviceIntent = Intent(context, PeerConnectionService::class.java).apply {
                                                    setAction(PeerConnectionAction.DISPLAY_CHORDS.toString())
                                                    putExtra("ACTION", PeerConnectionAction.DISPLAY_CHORDS)
                                                    putExtra("SONG_ID", song.id)
                                                    putExtra(EXTRA_CHORD_MARKUP, song.chordmarkup)
                                                    putExtra(EXTRA_CHORD_TRANSPOSITION, currentTransposition)
                                                    currentCapo?.let { putExtra(EXTRA_CHORD_CAPO, it) }
                                                    putExtra("STYLE", DisplayStyle.REMOTE_DEFAULT)
                                                }
                                                context.startService(serviceIntent)
                                            }
                                        }
                                    )
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                painter = painterResource(id = if (hasSentLyrics.value) R.drawable.ic_send_black else R.drawable.ic_send),
                                contentDescription = "Send",
                                tint = Color.Black,
                                modifier = Modifier.size(dimensionResource(id = R.dimen.icon_size_small))
                            )
                        }
                        Spacer(modifier = Modifier.width(dimensionResource(id = R.dimen.spacing_medium)))
                    }

                    if (pagedSong != null && !pagingOnSeparateRow) {
                        PagingButtons(chunks, hasSentLyrics, currentChunk, pagedSong, onDisplayLyricsPage)
                        Spacer(modifier = Modifier.width(dimensionResource(id = R.dimen.spacing_medium)))
                    }

                    beforePlayback?.invoke()

                    if (showPlayback && song != null && song.canPlayAudio(online, downloadedAudio)) {
                        val isCurrentSong = PlaybackViewModel.currentlyPlayingSong.collectAsState().value?.id == song.id
                        val isPlaying = PlaybackViewModel.isPlaying.collectAsState().value
                        IconButton(
                            onClick = {
                                if (isCurrentSong) {
                                    val intent = Intent(context, AudioPlayerService::class.java).apply {
                                        action = if (isPlaying) "PAUSE" else "RESUME"
                                    }
                                    context.startService(intent)
                                } else {
                                    context.startAudioPlayback(song, audioQueue)
                                }
                            },
                            modifier = Modifier
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.White.copy(alpha = 0.6f), Color.White.copy(alpha = 0.3f))
                                    ),
                                    shape = RoundedCornerShape(50)
                                )
                                .size(dimensionResource(id = R.dimen.icon_size_large))
                                .clip(RoundedCornerShape(50))
                        ) {
                            Icon(
                                painter = painterResource(id = if (isCurrentSong && isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
                                contentDescription = if (isCurrentSong && isPlaying) "PAUSE" else "PLAY",
                                tint = Color.Black,
                                modifier = Modifier
                                    .size(dimensionResource(id = R.dimen.icon_size_small))
                            )
                        }
                        if (isCurrentSong) {
                            IconButton(
                                onClick = {
                                    val intent = Intent(context, AudioPlayerService::class.java).apply {
                                        action = "STOP"
                                    }
                                    context.startService(intent)
                                },
                                modifier = Modifier
                                    .background(
                                        Brush.verticalGradient(
                                            listOf(Color.White.copy(alpha = 0.6f), Color.White.copy(alpha = 0.3f))
                                        ),
                                        shape = RoundedCornerShape(50)
                                    )
                                    .size(dimensionResource(id = R.dimen.icon_size_large))
                                    .clip(RoundedCornerShape(50))
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.ic_stop),
                                    contentDescription = "STOP",
                                    tint = Color.Black,
                                    modifier = Modifier
                                        .size(dimensionResource(id = R.dimen.icon_size_small))
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(dimensionResource(id = R.dimen.spacing_medium)))
                    }
                    if (favoriteLists.isNotEmpty() && song != null) {
                        IconButton(
                            onClick = { showAddDialog = true },
                            modifier = Modifier
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.White.copy(alpha = 0.6f), Color.White.copy(alpha = 0.3f))
                                    ),
                                    shape = RoundedCornerShape(50)
                                )
                                .size(dimensionResource(id = R.dimen.icon_size_large))
                                .clip(RoundedCornerShape(50))
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_list),
                                contentDescription = "Favorites",
                                tint = Color.Black,
                                modifier = Modifier
                                    .size(dimensionResource(id = R.dimen.icon_size_small))
                            )
                        }
                        Spacer(modifier = Modifier.width(dimensionResource(id = R.dimen.spacing_medium)))
                    }
                    if (onEditSong != null && song != null) {
                        IconButton(
                            onClick = { onEditSong.invoke(song) },
                            modifier = Modifier
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.White.copy(alpha = 0.6f), Color.White.copy(alpha = 0.3f))
                                    ),
                                    shape = RoundedCornerShape(50)
                                )
                                .size(dimensionResource(id = R.dimen.icon_size_large))
                                .clip(RoundedCornerShape(50))
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_edit),
                                contentDescription = stringResource(id = R.string.edit_song),
                                tint = Color.Black,
                                modifier = Modifier
                                    .size(dimensionResource(id = R.dimen.icon_size_small))
                            )
                        }
                        Spacer(modifier = Modifier.width(dimensionResource(id = R.dimen.spacing_medium)))
                    }

                    if (meanings.isNotEmpty()) {
                        IconButton(
                            onClick = { onShowMeaningChange(true) },
                            modifier = Modifier
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.White.copy(alpha = 0.6f), Color.White.copy(alpha = 0.3f))
                                    ),
                                    shape = RoundedCornerShape(50)
                                )
                                .size(dimensionResource(id = R.dimen.icon_size_large))
                                .clip(RoundedCornerShape(50))
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.ic_info),
                                contentDescription = stringResource(R.string.show_song_meanings),
                                tint = Color.Black,
                                modifier = Modifier
                                    .size(dimensionResource(id = R.dimen.icon_size_small))
                            )
                        }
                        Spacer(modifier = Modifier.width(dimensionResource(id = R.dimen.spacing_medium)))
                    }

                    IconButton(
                        onClick = onClose,
                        modifier = Modifier
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color.White.copy(alpha = 0.6f), Color.White.copy(alpha = 0.3f))
                                ),
                                shape = RoundedCornerShape(50)
                            )
                            .size(dimensionResource(id = R.dimen.icon_size_large))
                            .clip(RoundedCornerShape(50))
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_close),
                            contentDescription = "Close",
                            tint = Color.Black,
                            modifier = Modifier.padding(8.dp).size(dimensionResource(id = R.dimen.icon_size_small))
                        )
                    }
                }
                if (pagedSong != null && pagingOnSeparateRow) {
                    FlowRow(horizontalArrangement = Arrangement.End) {
                        PagingButtons(chunks, hasSentLyrics, currentChunk, pagedSong, onDisplayLyricsPage)
                    }
                }
            }
        }
    }

    if (showAddDialog && song != null) {
        AddToFavoriteListDialog(
            lists = favoriteLists,
            initiallyChecked = initialListIds,
            onConfirm = { addIds, removeIds ->
                favoriteViewModel.updateSongLists(song.id, addIds, removeIds)
            },
            onDismiss = { showAddDialog = false }
        )
    }
}

@Composable
fun PagingButtons(
    chunks: List<String?>,
    hasSentLyrics: MutableState<Boolean>,
    currentChunk: MutableState<String?>,
    song: Song,
    onDisplayLyricsPage: (String?) -> Unit,
) {
    val context = LocalContext.current

    chunks.forEachIndexed { index, chunk ->
        val circledNumber = when (index) {
            0 -> "\u24EA" // ⓪ full lyrics
            in 1..20 -> (0x2460 + index - 1).toChar().toString() // ① to ⑳
            else -> index.toString() // fallback
        }

        IconButton(
            onClick = {
                currentChunk.value = chunk
                onDisplayLyricsPage(chunk)

                if (hasSentLyrics.value) {
                    val serviceIntent = Intent(context, PeerConnectionService::class.java).apply {
                        setAction(PeerConnectionAction.DISPLAY_LYRICS.toString())
                        putExtra("ACTION", PeerConnectionAction.DISPLAY_LYRICS)
                        putExtra("STYLE", DisplayStyle.REMOTE_DEFAULT)
                        if (index == 0) {
                            putExtra("SONG_ID", song.id)
                            putExtra("LYRICS", song.lyrics)
                            putExtra("LYRICS_SHORT", song.lyricsShort)
                        } else {
                            putExtra("LYRICS", chunk)
                        }
                    }
                    context.startService(serviceIntent)
                }
            },
            modifier = Modifier
                .background(
                    Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.6f), Color.White.copy(alpha = 0.3f))
                    ),
                    shape = RoundedCornerShape(50)
                )
                .size(dimensionResource(id = R.dimen.icon_size_large))
                .clip(RoundedCornerShape(50))
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Transparent)
            ) {
                Text(
                    text = circledNumber,
                    color = Color.Black,
                    fontSize = dimensionResource(id = R.dimen.icon_font_large).value.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
