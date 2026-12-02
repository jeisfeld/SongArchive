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
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.times
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import de.jeisfeld.songarchive.R
import de.jeisfeld.songarchive.db.AppDatabase
import de.jeisfeld.songarchive.db.Meaning
import de.jeisfeld.songarchive.audio.EXTRA_AUDIO_QUEUE
import de.jeisfeld.songarchive.db.Song
import de.jeisfeld.songarchive.network.DisplayStyle
import de.jeisfeld.songarchive.network.EXTRA_CHORD_MARKUP
import de.jeisfeld.songarchive.network.PeerConnectionViewModel
import de.jeisfeld.songarchive.ui.theme.AppTheme
import de.jeisfeld.songarchive.util.LocalTabUtils
import kotlinx.coroutines.Dispatchers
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
        val songId: String? = intent.getStringExtra("SONG_ID")
        if (song == null && songId != null) {
            val songDao = AppDatabase.getDatabase(application).songDao()
            lifecycleScope.launch {
                val fetchedSong = withContext(Dispatchers.IO) { songDao.getSongById(songId) }
                updateUI(this@ChordsViewerActivity, fetchedSong, displayStyle)
            }
        } else {
            updateUI(this, song, displayStyle)
        }
    }

    private fun updateUI(context: Context, song: Song?, displayStyle: DisplayStyle) {
        val imageSource = findChordsImage(context, song?.tabfilename)
        val sheet = resolveChordSheet(intent.getStringExtra(EXTRA_CHORD_MARKUP), song?.chordmarkup, imageSource)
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

        @Suppress("DEPRECATION")
        val meanings: List<Meaning> = intent.getParcelableArrayListExtra("MEANINGS") ?: emptyList()
        setContent {
            AppTheme {
                ChordsViewerScreen(
                    song, sheet, imageSource, displayStyle, meanings,
                    audioQueue = intent.getStringArrayListExtra(EXTRA_AUDIO_QUEUE).orEmpty(),
                    onLandscapeSheet = { wide -> setSheetOrientation(if (wide) true else null) },
                    onClose = ::finish
                )
            }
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

internal fun resolveChordSheet(receivedMarkup: String?, localMarkup: String?, imageSource: ChordsImageSource?): ChordSheet? =
    ChordSheet.parse(receivedMarkup)
        ?: if (imageSource is ChordsImageSource.ContentUri) null else ChordSheet.parse(localMarkup)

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
    audioQueue: List<String>,
    onLandscapeSheet: (Boolean) -> Unit,
    onClose: () -> Unit
) {
    var showMeaningsPopup by remember { mutableStateOf(false) }
    var showButtons by rememberSaveable(displayStyle) { mutableStateOf(displayStyle == DisplayStyle.STANDARD) }
    var semitones by rememberSaveable(song?.id) { mutableIntStateOf(0) }
    val displayedSheet = remember(sheet, semitones) { sheet?.transpose(semitones) }
    val contentInsets = if (sheet != null) Modifier.windowInsetsPadding(WindowInsets.displayCutout) else Modifier

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color.White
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
                ChordSheetContent(displayedSheet, showButtons, onLandscapeSheet)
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
                        { ChordTransposeControls(semitones) { semitones = cycleChordTranspose(semitones, it) } }
                    } else {
                        null
                    },
                )
            }
            if (showMeaningsPopup) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()  // Ensures full-screen grey overlay
                        .background(Color.Black.copy(alpha = 0.3f))  // Properly covers full screen
                        .clickable { showMeaningsPopup = false },  // Click outside to close
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .then(contentInsets)
                            .fillMaxWidth(0.8f)  // 90% of screen width
                            .wrapContentHeight()  // Allows shrinking for small content
                            .heightIn(min = 100.dp, max = 0.9f * LocalConfiguration.current.screenHeightDp.dp) // Limits max height to 90% of screen
                            .background(Color.White, shape = RoundedCornerShape(16.dp))
                            .border(1.dp, Color.Gray, shape = RoundedCornerShape(16.dp))
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(
                                    horizontal = dimensionResource(id = R.dimen.spacing_medium),
                                    vertical = dimensionResource(id = R.dimen.spacing_heading_vertical)
                                )
                                .verticalScroll(rememberScrollState()) // Scroll if content is too long
                        ) {


                            // Display meanings
                            meanings.forEach { meaning ->
                                Text(
                                    text = meaning.title,
                                    style = MaterialTheme.typography.headlineSmall,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(bottom = 8.dp)
                                )

                                Text(
                                    text = meaning.meaning,
                                    style = MaterialTheme.typography.bodyLarge,
                                    modifier = Modifier.padding(bottom = 16.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ChordTransposeControls(semitones: Int, onStep: (Int) -> Unit) {
    fun formatAmount(value: Int) = if (value > 0) "+$value" else value.toString()
    val amount = formatAmount(semitones)
    val description = stringResource(R.string.chord_transposition, amount)
    val labelStyle = LocalTextStyle.current
    val measurer = rememberTextMeasurer()
    val maxLabelWidth = remember(measurer, labelStyle) {
        (-5..6).maxOf { measurer.measure(formatAmount(it), style = labelStyle, maxLines = 1).size.width }
    }
    val labelWidth = with(LocalDensity.current) { maxLabelWidth.toDp() }
    val arrowInset = dimensionResource(R.dimen.chord_transpose_arrow_inset)
    val arrowArea = Modifier.fillMaxSize().padding(horizontal = arrowInset)
    val buttonHeight = dimensionResource(R.dimen.icon_size_large)
    val semitoneButtonWidth = dimensionResource(R.dimen.chord_transpose_semitone_button_width)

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
        StepButton(-1, R.drawable.ic_transpose_down, R.string.transpose_down, Alignment.CenterStart, semitoneButtonWidth)
        Text(
            amount,
            modifier = Modifier.widthIn(min = labelWidth).semantics {
                contentDescription = description
                liveRegion = LiveRegionMode.Polite
            },
            style = labelStyle,
            maxLines = 1,
            textAlign = TextAlign.Center,
            color = Color.Black
        )
        StepButton(1, R.drawable.ic_transpose_up, R.string.transpose_up, Alignment.CenterEnd, semitoneButtonWidth)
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
