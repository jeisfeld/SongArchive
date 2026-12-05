package de.jeisfeld.songarchive.ui

import android.content.Context
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.times
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import de.jeisfeld.songarchive.CHORD_CAPO_RANGE
import de.jeisfeld.songarchive.CHORD_TRANSPOSITION_RANGE
import de.jeisfeld.songarchive.R
import de.jeisfeld.songarchive.db.AppDatabase
import de.jeisfeld.songarchive.db.FavoriteListDao
import de.jeisfeld.songarchive.db.FavoriteListSong
import de.jeisfeld.songarchive.db.Meaning
import de.jeisfeld.songarchive.audio.EXTRA_AUDIO_QUEUE
import de.jeisfeld.songarchive.db.Song
import de.jeisfeld.songarchive.network.DisplayStyle
import de.jeisfeld.songarchive.network.EXTRA_CHORD_MARKUP
import de.jeisfeld.songarchive.network.EXTRA_CHORD_TRANSPOSITION
import de.jeisfeld.songarchive.network.EXTRA_TRANSPOSE_CAPO
import de.jeisfeld.songarchive.network.PeerConnectionViewModel
import de.jeisfeld.songarchive.network.chordCapoExtra
import de.jeisfeld.songarchive.ui.theme.AppTheme
import de.jeisfeld.songarchive.ui.theme.ViewerColorSetting
import de.jeisfeld.songarchive.ui.theme.ViewerColors
import de.jeisfeld.songarchive.util.LocalTabUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class ChordsViewerActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Enable full-screen mode (hide status & navigation bars)
        window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                )

        // Prevent screen timeout
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val displayStyle = (intent.getSerializableExtra("STYLE") as DisplayStyle?) ?: DisplayStyle.STANDARD

        if (displayStyle == DisplayStyle.REMOTE_DEFAULT) {
            PeerConnectionViewModel.stopRemoteActivity.observe(this) {
                if (it) {
                    finish()
                    PeerConnectionViewModel.stopRemoteActivity.postValue(false)
                }
            }
        }

        // wakeup if required
        if (displayStyle == DisplayStyle.REMOTE_DEFAULT) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                setTurnScreenOn(true)
                setShowWhenLocked(true)
            } else {
                val window = window
                window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
                window.addFlags(WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)
            }
        }

        // Keep local song metadata available when opening a sheet received over Nearby.
        @Suppress("DEPRECATION")
        val song: Song? = intent.getParcelableExtra("SONG")
        @Suppress("DEPRECATION")
        val suppliedMeanings: List<Meaning>? = intent.getParcelableArrayListExtra("MEANINGS")
        val songId: String? = intent.getStringExtra("SONG_ID")
        val favoriteListId = intent.getIntExtra(EXTRA_FAVORITE_LIST_ID, 0)
        if (song == null && songId != null) {
            val songDao = AppDatabase.getDatabase(application).songDao()
            lifecycleScope.launch {
                val (fetchedSong, meanings) = withContext(Dispatchers.IO) {
                    songDao.getSongById(songId) to (suppliedMeanings ?: songDao.getMeaningsForSong(songId))
                }
                updateUI(fetchedSong, displayStyle, meanings)
            }
        } else if (song != null && favoriteListId > 0) {
            lifecycleScope.launch {
                val entry = AppDatabase.getDatabase(application).favoriteListDao().getSongEntry(favoriteListId, song.id)
                updateUI(song, displayStyle, suppliedMeanings.orEmpty(), entry)
            }
        } else {
            updateUI(song, displayStyle, suppliedMeanings.orEmpty())
        }
    }

    private fun updateUI(
        song: Song?, displayStyle: DisplayStyle, meanings: List<Meaning>, favoriteEntry: FavoriteListSong? = null
    ) {
        val imageSource = findChordsImage(this, song?.tabfilename)
        val colors = when (displayStyle) {
            DisplayStyle.STANDARD, DisplayStyle.LOCAL_PREVIEW -> ViewerColors.load(this)
            DisplayStyle.REMOTE_DEFAULT, DisplayStyle.REMOTE_BLACK -> ViewerColors.Default
        }
        val sheet = resolveChordSheet(intent.getStringExtra(EXTRA_CHORD_MARKUP), song?.chordmarkup, imageSource, colors)
        val transposeCapo = displayStyle == DisplayStyle.REMOTE_DEFAULT && intent.getBooleanExtra(EXTRA_TRANSPOSE_CAPO, false)
        if (sheet == null && imageSource == null) {
            finish()
            return
        }

        if (sheet != null) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    } else {
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
            }
        } else if (imageSource != null) {
            setSheetOrientation(isLandscapeImage(this, imageSource))
        }

        setContent {
            AppTheme {
                ChordsViewerScreen(
                    song, sheet, imageSource, displayStyle, meanings, colors,
                    initialTransposition = favoriteEntry?.chordTransposition ?: intent.getIntExtra(EXTRA_CHORD_TRANSPOSITION, 0),
                    initialCapo = favoriteEntry?.chordCapo ?: intent.chordCapoExtra(),
                    transposeCapo = transposeCapo,
                    audioQueue = intent.getStringArrayListExtra(EXTRA_AUDIO_QUEUE).orEmpty(),
                    onLandscapeSheet = { wide -> setSheetOrientation(if (wide) true else null) },
                    onTranspositionChange = { semitones ->
                        if (favoriteEntry != null) saveFavoriteSetting {
                            updateChordTransposition(favoriteEntry.listId, favoriteEntry.songId, semitones)
                        }
                    },
                    onCapoChange = { capo ->
                        if (favoriteEntry != null) saveFavoriteSetting {
                            updateChordCapo(favoriteEntry.listId, favoriteEntry.songId, capo)
                        }
                    },
                    onClose = ::finish
                )
            }
        }
    }

    private fun saveFavoriteSetting(update: suspend FavoriteListDao.() -> Unit) {
        val dao = AppDatabase.getDatabase(application).favoriteListDao()
        lifecycleScope.launch {
            // Commit the tap even if the viewer closes immediately.
            withContext(NonCancellable) { dao.update() }
        }
    }

    private fun setSheetOrientation(landscape: Boolean?) {
        val orientation = when (landscape) {
            true -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            false -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
            null -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        if (requestedOrientation != orientation) requestedOrientation = orientation
    }
}

internal sealed class ChordsImageSource {
    data class LocalFile(val path: String) : ChordsImageSource()
    data class ContentUri(val uriString: String) : ChordsImageSource()
}

internal fun resolveChordSheet(
    receivedMarkup: String?, localMarkup: String?, imageSource: ChordsImageSource?, colors: ViewerColors = ViewerColors.Default
): ChordSheet? = ChordSheet.parse(receivedMarkup, colors)
    ?: if (imageSource is ChordsImageSource.ContentUri) null else ChordSheet.parse(localMarkup, colors)

internal fun findChordsImage(context: Context, tabFilename: String?): ChordsImageSource? {
    val filename = tabFilename?.takeIf { it.isNotBlank() } ?: return null
    if (LocalTabUtils.isLocalTab(filename)) {
        return LocalTabUtils.decodeLocalTab(filename)?.let { ChordsImageSource.ContentUri(it) }
    }
    return File(context.filesDir, "chords/$filename").takeIf(File::isFile)
        ?.let { ChordsImageSource.LocalFile(it.absolutePath) }
}

@Composable
private fun ChordsViewerScreen(
    song: Song?,
    sheet: ChordSheet?,
    imageSource: ChordsImageSource?,
    displayStyle: DisplayStyle,
    meanings: List<Meaning>,
    colors: ViewerColors,
    initialTransposition: Int,
    initialCapo: Int?,
    transposeCapo: Boolean,
    audioQueue: List<String>,
    onLandscapeSheet: (Boolean) -> Unit,
    onTranspositionChange: (Int) -> Unit,
    onCapoChange: (Int?) -> Unit,
    onClose: () -> Unit
) {
    var showMeaningsPopup by remember { mutableStateOf(false) }
    var showButtons by rememberSaveable(displayStyle) { mutableStateOf(displayStyle == DisplayStyle.STANDARD) }
    var semitones by rememberSaveable(song?.id, initialTransposition) { mutableIntStateOf(initialTransposition) }
    var capo by rememberSaveable(song?.id, initialCapo) { mutableStateOf(initialCapo) }
    val capoOffset = if (transposeCapo && sheet != null) sheet.headingDetails.capoOffset(capo) else 0
    val totalTransposition = semitones + capoOffset
    val displayedSheet = remember(sheet, totalTransposition) { sheet?.transpose(totalTransposition) }
    val contentInsets = if (sheet != null) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier
    val updateTransposition: (Int) -> Unit = {
        semitones = it
        onTranspositionChange(it)
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = if (displayedSheet == null) Color.White else colors[ViewerColorSetting.CHORD_BACKGROUND]
    ) {
        Box(
            modifier = Modifier.fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures {
                        showButtons = !showButtons
                    }
                }
        ) {
            if (displayedSheet != null) {
                ChordSheetContent(
                    sourceSheet = displayedSheet,
                    colors = colors,
                    showControls = showButtons,
                    showCapo = !transposeCapo,
                    showCapoInFocus = !transposeCapo && displayStyle == DisplayStyle.REMOTE_DEFAULT,
                    capoOverride = capo,
                    onLandscapeSheet = onLandscapeSheet
                ) {
                    capo = it
                    onCapoChange(it)
                }
            } else if (imageSource != null) {
                ChordsImageContent(imageSource, onClose)
            }

            AnimatedVisibility(
                modifier = contentInsets,
                visible = showButtons,
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                ViewerControlButtons(
                    showButtons = showButtons,
                    isShowingLyrics = false,
                    song = song,
                    audioQueue = audioQueue,
                    displayStyle = displayStyle,
                    meanings = meanings,
                    onShowMeaningChange = { showMeaningsPopup = it },
                    onDisplayLyricsPage = { },
                    onClose = onClose,
                    beforePlayback = if (sheet != null) {
                        {
                            ChordTransposeControls(
                                totalTransposition,
                                capoOffset = capoOffset,
                                onReset = { updateTransposition(0) },
                                onStep = { updateTransposition(cycleChordTranspose(semitones, it)) }
                            )
                        }
                    } else {
                        null
                    },
                    chordTransposition = semitones,
                    chordCapo = capo,
                )
            }
            if (showMeaningsPopup) {
                SongMeaningsPopup(meanings, contentInsets) { showMeaningsPopup = false }
            }
        }
    }
}

@Composable
private fun ChordTransposeControls(semitones: Int, capoOffset: Int, onReset: () -> Unit, onStep: (Int) -> Unit) {
    fun formatAmount(value: Int) = if (value > 0) "+$value" else value.toString()
    val amount = formatAmount(semitones)
    val description = stringResource(R.string.chord_transposition, amount)
    val resetLabel = stringResource(R.string.reset_chord_transposition)
    val labelStyle = LocalTextStyle.current
    val measurer = rememberTextMeasurer()
    val maxLabelWidth = remember(measurer, labelStyle, capoOffset) {
        CHORD_TRANSPOSITION_RANGE.maxOf {
            measurer.measure(formatAmount(it + capoOffset), style = labelStyle, maxLines = 1).size.width
        }
    }
    val labelWidth = with(LocalDensity.current) { maxLabelWidth.toDp() }
    val arrowInset = dimensionResource(R.dimen.chord_transpose_arrow_inset)
    val arrowArea = Modifier.fillMaxSize().padding(horizontal = arrowInset)
    val buttonHeight = dimensionResource(R.dimen.icon_size_large)
    val semitoneButtonWidth = dimensionResource(R.dimen.chord_transpose_semitone_button_width)
    val fifthGap = dimensionResource(R.dimen.chord_transpose_fifth_gap)

    @Composable
    fun StepButton(step: Int, icon: Int, label: Int, alignment: Alignment, width: Dp = buttonHeight) {
        IconButton(onClick = { onStep(step) }, modifier = Modifier.size(width, buttonHeight)) {
            Box(arrowArea, contentAlignment = alignment) {
                Icon(painterResource(icon), stringResource(label), tint = Color.Black)
            }
        }
    }

    Row(
        modifier = Modifier.background(Color.White.copy(alpha = 0.85f), RoundedCornerShape(50)),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StepButton(-7, R.drawable.ic_transpose_fifth_down, R.string.transpose_fifth_down, Alignment.CenterEnd)
        Spacer(Modifier.width(fifthGap))
        StepButton(-1, R.drawable.ic_transpose_down, R.string.transpose_down, Alignment.CenterStart, semitoneButtonWidth)
        Box(
            modifier = Modifier
                .height(buttonHeight)
                .widthIn(min = labelWidth)
                .clickable(onClickLabel = resetLabel, role = Role.Button, onClick = onReset)
                .semantics {
                    contentDescription = description
                    liveRegion = LiveRegionMode.Polite
                },
            contentAlignment = Alignment.Center
        ) {
            Text(amount, style = labelStyle, maxLines = 1, color = Color.Black)
        }
        StepButton(1, R.drawable.ic_transpose_up, R.string.transpose_up, Alignment.CenterEnd, semitoneButtonWidth)
        Spacer(Modifier.width(fifthGap))
        StepButton(7, R.drawable.ic_transpose_fifth_up, R.string.transpose_fifth_up, Alignment.CenterStart)
    }
}


@Composable
private fun ChordsImageContent(imageSource: ChordsImageSource, onClose: () -> Unit) {
    val configuration = LocalConfiguration.current
    val context = LocalContext.current
    val orientation = configuration.orientation
    val bitmap = remember(imageSource, orientation, context) {
        val originalBitmap = loadBitmapFromSource(context, imageSource)

        if (originalBitmap != null &&
            orientation == Configuration.ORIENTATION_PORTRAIT &&
            originalBitmap.width > originalBitmap.height
        ) {
            rotateBitmap(originalBitmap, 90f)
        } else {
            originalBitmap
        }
    }

    if (bitmap == null) {
        LaunchedEffect(Unit) { onClose() }
        return
    }

    var scale by remember { mutableStateOf(1f) }
    var offsetX by remember { mutableStateOf(0f) }
    var offsetY by remember { mutableStateOf(0f) }

    Image(
        bitmap = bitmap.asImageBitmap(),
        contentDescription = null,
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val newScale = (scale * zoom).coerceIn(1f, 5f)
                    val maxTranslationX = bitmap.width * (newScale - 1) * 1.3f
                    val maxTranslationY = bitmap.height * (newScale - 1)

                    scale = newScale
                    offsetX = (offsetX + pan.x).coerceIn(-maxTranslationX, maxTranslationX)
                    offsetY = (offsetY + pan.y).coerceIn(-maxTranslationY, maxTranslationY)
                }
            }
            .graphicsLayer(
                scaleX = scale,
                scaleY = scale,
                translationX = offsetX,
                translationY = offsetY
            ),
        contentScale = ContentScale.Fit
    )
}

private fun isLandscapeImage(context: Context, source: ChordsImageSource): Boolean? {
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    when (source) {
        is ChordsImageSource.LocalFile -> BitmapFactory.decodeFile(source.path, options)
        is ChordsImageSource.ContentUri -> {
            try {
                val uri = Uri.parse(source.uriString)
                val inputStream = context.contentResolver.openInputStream(uri) ?: return null
                inputStream.use { stream ->
                    BitmapFactory.decodeStream(stream, null, options)
                }
            } catch (e: Exception) {
                return null
            }
        }
    }
    return if (options.outWidth > 0 && options.outHeight > 0) {
        options.outWidth > options.outHeight
    } else {
        null
    }
}

private fun loadBitmapFromSource(context: Context, source: ChordsImageSource): Bitmap? {
    return when (source) {
        is ChordsImageSource.LocalFile -> BitmapFactory.decodeFile(source.path)
        is ChordsImageSource.ContentUri -> {
            try {
                context.contentResolver.openInputStream(Uri.parse(source.uriString))?.use { inputStream ->
                    BitmapFactory.decodeStream(inputStream)
                }
            } catch (e: Exception) {
                null
            }
        }
    }
}

// Function to rotate a bitmap
fun rotateBitmap(source: Bitmap, angle: Float): Bitmap {
    val matrix = Matrix()
    matrix.postRotate(angle)
    return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
}
