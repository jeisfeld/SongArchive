package de.jeisfeld.songarchive.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.ScrollAxisRange
import androidx.compose.ui.semantics.horizontalScrollAxisRange
import androidx.compose.ui.semantics.scrollBy
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.verticalScrollAxisRange
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontSynthesis
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.jeisfeld.songarchive.CHORD_CAPO_RANGE
import de.jeisfeld.songarchive.R
import de.jeisfeld.songarchive.ui.theme.ViewerColorSetting
import de.jeisfeld.songarchive.ui.theme.ViewerColors
import org.json.JSONException
import org.json.JSONObject
import kotlin.math.ceil
import kotlin.math.roundToInt

private val chordLineKinds = setOf("chords", "lyrics", "note", "pitch")
private const val headingCommentTag = "headingComment"
internal const val chordLineCommentTag = "chordLineComment"

internal data class ChordSheet(
    val title: AnnotatedString,
    val headingDetails: ChordSheetHeadingDetails,
    val lines: List<ChordSheetLine>
) {
    companion object {
        fun parse(markup: String?, colors: ViewerColors = ViewerColors.Default): ChordSheet? {
            if (markup.isNullOrBlank()) return null
            return try {
                val sheet = JSONObject(markup)
                val version = sheet.opt("version") as? Number
                if (sheet.opt("enabled") == false || version?.toDouble() != 1.0) return null
                val title = sheet.opt("title") as? String ?: return null
                val details = sheet.getJSONArray("details")
                val rows = sheet.getJSONArray("lines")
                val lines = List(rows.length()) { index ->
                    val row = rows.getJSONObject(index)
                    val kind = row.getString("kind")
                    if (kind !in chordLineKinds) return null
                    val aside = if (row.isNull("aside")) "" else row.opt("aside") as? String ?: return null
                    val runs = row.getJSONArray("runs")
                    val text = buildAnnotatedString {
                        repeat(runs.length()) { runIndex ->
                            val run = runs.getJSONObject(runIndex)
                            val runText = run.opt("text") as? String ?: return null
                            val tone = run.optString("tone")
                            val isComment = tone == "comment"
                            if (isComment) pushStringAnnotation(chordLineCommentTag, "")
                            withStyle(
                                SpanStyle(
                                    color = colors.chordSheetColor(tone, Color.Unspecified),
                                    fontFamily = chordCommentFont.takeIf { isComment },
                                    fontWeight = if (isComment) FontWeight.Normal else FontWeight.Bold.takeIf { run.optBoolean("bold") },
                                    fontStyle = FontStyle.Italic.takeIf { run.optBoolean("italic") },
                                    textDecoration = TextDecoration.Underline.takeIf { run.optString("underline").isNotEmpty() },
                                    baselineShift = BaselineShift.Superscript.takeIf { run.optBoolean("superscript") }
                                )
                            ) {
                                append(runText)
                            }
                            if (isComment) pop()
                        }
                    }
                    ChordSheetLine(
                        kind, text, aside, row.optString("asideTone"),
                        row.opt("paragraphStart") as? Boolean,
                        alignLyrics = row.opt("alignLyrics") != false
                    )
                }
                if (lines.none { it.kind == "chords" && (it.text.isNotBlank() || it.aside.isNotBlank()) }) return null
                val comment = (sheet.opt("comment") as? String)?.trim().orEmpty()
                ChordSheet(
                    buildAnnotatedString {
                        append(title)
                        if (comment.isNotEmpty()) {
                            pushStringAnnotation(headingCommentTag, "")
                            withStyle(SpanStyle(color = colors[ViewerColorSetting.CHORD_COMMENTS], fontFamily = chordCommentFont, fontWeight = FontWeight.Normal)) {
                                append(if (title.isEmpty()) comment else " $comment")
                            }
                            pop()
                        }
                    },
                    chordSheetHeadingDetails(List(details.length()) {
                        val detail = details.opt(it) as? String ?: return null
                        AnnotatedString(detail)
                    }),
                    lines
                )
            } catch (_: JSONException) {
                null
            }
        }
    }
}

internal data class ChordSheetHeadingDetails(val credits: List<AnnotatedString>, val capo: List<String>) {
    val defaultCapo: Int
        get() = capo.firstOrNull()?.let { capoNumber.find(it)?.value?.toIntOrNull() } ?: 0

    fun withDisplayedCapo(override: Int?, fallbackLabel: String): ChordSheetHeadingDetails {
        val first = capo.firstOrNull() ?: return copy(capo = listOf(fallbackLabel))
        if (override == null) return this
        return copy(capo = listOf(first.replaceFirst(capoNumber, override.toString())) + capo.drop(1))
    }

    fun capoOffset(capoOverride: Int?): Int =
        (capoOverride ?: defaultCapo).takeIf { it in CHORD_CAPO_RANGE } ?: 0

    fun withoutCapo(): ChordSheetHeadingDetails {
        val prefixes = capo.mapNotNull { label ->
            val prefix = capoDetail.matchEntire(label)?.groupValues?.get(2)?.trim()?.trimEnd(',')
            prefix?.takeIf { it.isNotBlank() }?.let { AnnotatedString(it) }
        }
        return copy(credits = credits + prefixes, capo = emptyList())
    }
}

private val capoNumber = Regex("""\d+$""")

private val capoDetail = Regex(
    """^((drop-d,\s*|\(?[\d¾:/]+\)?\s*)?capo\s*\d+)\b\s*(.*)$""",
    RegexOption.IGNORE_CASE
)

internal fun chordSheetHeadingDetails(details: List<AnnotatedString>): ChordSheetHeadingDetails {
    val credits = mutableListOf<AnnotatedString>()
    val capo = mutableListOf<String>()
    for (detail in details) {
        val match = capoDetail.matchEntire(detail.text)
        if (match == null) {
            credits.add(detail)
        } else {
            capo.add(match.groupValues[1])
            val trailingText = match.groups[3]
            if (trailingText != null && trailingText.value.isNotEmpty()) {
                credits.add(detail.subSequence(trailingText.range.first, detail.length))
            }
        }
    }
    return ChordSheetHeadingDetails(credits, capo)
}

internal data class ChordSheetLine(
    val kind: String,
    val text: AnnotatedString,
    val aside: String,
    val asideTone: String,
    val paragraphStart: Boolean?,
    val alignLyrics: Boolean = true
)

internal fun ChordSheetLine.displayText(): AnnotatedString {
    val end = text.text.indexOfLast { !it.isWhitespace() } + 1
    return when (end) {
        0 -> AnnotatedString(" ")
        text.length -> text
        else -> text.subSequence(0, end)
    }
}

private fun ViewerColors.chordSheetColor(tone: String, default: Color = this[ViewerColorSetting.CHORD_LYRICS]) = when (tone) {
    "chords" -> this[ViewerColorSetting.CHORDS]
    "note" -> get(ViewerColorSetting.CHORD_COMMENTS, Color(0xFFA61B1B))
    "pitch" -> this[ViewerColorSetting.CHORD_PITCH]
    "detail" -> this[ViewerColorSetting.CHORD_DETAILS]
    "comment" -> this[ViewerColorSetting.CHORD_COMMENTS]
    "alternate" -> get(ViewerColorSetting.CHORDS, Color(0xFF62ACE6))
    else -> default
}

internal val chordRowStyle = TextStyle(
    fontFamily = FontFamily(
        Font(R.font.chord_mono_regular),
        Font(R.font.chord_mono_bold, FontWeight.Bold)
    ),
    fontSynthesis = FontSynthesis.Style,
    fontFeatureSettings = "'liga' 0, 'clig' 0",
    fontSize = 16.sp,
    lineHeight = 22.sp
)
private val chordAsideStyle = TextStyle(fontSize = 12.5.sp, lineHeight = 22.sp)
private val chordNoteStyle = TextStyle(fontFamily = FontFamily.SansSerif, fontSize = 13.6.sp, lineHeight = 18.7.sp)
private val chordCommentFont = FontFamily.SansSerif
private val chordTitleStyle = TextStyle(fontFamily = chordCommentFont, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold)
private val chordDetailsStyle = TextStyle(fontSize = 16.sp, lineHeight = 22.sp)
private val chordColumnGap = 16.dp
private val chordLyricOverlap = 3.dp
private val chordNoteParagraphGap = 11.dp

internal fun ChordSheet.forFocusMode(): ChordSheet = copy(
    title = title.withoutComments(headingCommentTag),
    headingDetails = ChordSheetHeadingDetails(emptyList(), emptyList()),
    lines = lines.mapNotNull { line ->
        val text = line.text.withoutComments(chordLineCommentTag)
        when {
            text.isBlank() && (line.text.isNotBlank() || line.aside.isNotBlank()) -> null
            text === line.text && line.aside.isEmpty() -> line
            else -> line.copy(text = text, aside = "")
        }
    }
)

private fun AnnotatedString.withoutComments(tag: String): AnnotatedString {
    val comments = getStringAnnotations(tag, 0, length)
    if (comments.isEmpty()) return this
    return buildAnnotatedString {
        val original = this@withoutComments
        var start = 0
        for (comment in comments) {
            append(original, start, comment.start)
            start = comment.end
        }
        append(original, start, original.length)
    }
}

@Composable
internal fun ChordSheetContent(
    sourceSheet: ChordSheet,
    colors: ViewerColors,
    showControls: Boolean,
    showCapo: Boolean,
    showCapoInFocus: Boolean,
    capoOverride: Int?,
    onLandscapeSheet: (Boolean) -> Unit,
    onCapoChange: (Int?) -> Unit
) {
    val capo = capoOverride ?: sourceSheet.headingDetails.defaultCapo
    val capoLabel = stringResource(R.string.chord_capo, capo)
    val sheet = remember(sourceSheet, capoOverride, capoLabel, showCapo) {
        val heading = sourceSheet.headingDetails
        sourceSheet.copy(headingDetails = if (showCapo) heading.withDisplayedCapo(capoOverride, capoLabel) else heading.withoutCapo())
    }
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val focusedSheet = remember(sheet, showCapoInFocus) {
        val focused = sheet.forFocusMode()
        if (showCapoInFocus) {
            focused.copy(headingDetails = focused.headingDetails.copy(capo = sheet.headingDetails.capo))
        } else focused
    }
    val displayedSheet = if (showControls) sheet else focusedSheet
    val naturalWidth = remember(sheet, measurer, density) {
        measureChordSheetWidth(sheet, measurer, density, 1f)
    }
    val displayedWidth = remember(displayedSheet, naturalWidth, measurer, density) {
        if (showControls) naturalWidth else measureChordSheetWidth(displayedSheet, measurer, density, 1f)
    }
    val hasNotes = sheet.lines.any { it.kind == "note" }
    val sidePadding = dimensionResource(R.dimen.chord_sheet_side_padding)
    val bottomPadding = dimensionResource(R.dimen.chord_sheet_bottom_padding)
    val topPadding = if (showControls) 48.dp else bottomPadding
    val cutout = WindowInsets.displayCutout

    SubcomposeLayout(Modifier.fillMaxSize()) { constraints ->
        val natural = subcompose("natural") { ChordSheetPage(sheet, colors, naturalWidth.toDp(), 1f) }
            .single().measure(Constraints.fixedWidth(naturalWidth))
        val window = IntSize(constraints.maxWidth, constraints.maxHeight)
        val cutoutSafeArea = IntRect(
            cutout.getLeft(this, layoutDirection),
            cutout.getTop(this),
            window.width - cutout.getRight(this, layoutDirection),
            window.height - cutout.getBottom(this)
        )
        val viewport = chordSheetViewport(IntSize(natural.width, natural.height), window, cutoutSafeArea)
        val fittedArea = IntRect(
            viewport.cutoutSafeArea.left + sidePadding.roundToPx(),
            viewport.cutoutSafeArea.top + topPadding.roundToPx(),
            viewport.cutoutSafeArea.right - sidePadding.roundToPx(),
            viewport.cutoutSafeArea.bottom - bottomPadding.roundToPx()
        )
        val minimumScale = if (viewport.landscape && hasNotes) 0.65f else 0.8f
        val widthFit = fitChordSheetWidth(displayedWidth, fittedArea.width, minimumScale) { scale ->
            if (scale == 1f) displayedWidth else measureChordSheetWidth(displayedSheet, measurer, density, scale)
        }
        val page = subcompose("fitted") {
            LaunchedEffect(viewport.landscape) { onLandscapeSheet(viewport.landscape) }
            key(showControls) {
                PannableChordSheet(
                    displayedSheet, colors, widthFit, viewport.landscape, fittedArea,
                    capoMenu = if (showCapo && (showControls || showCapoInFocus)) {
                        { expanded, onDismiss -> ChordCapoMenu(expanded, onDismiss, capo, capoOverride != null, onCapoChange) }
                    } else null
                )
            }
        }.single().measure(Constraints.fixed(viewport.size.width, viewport.size.height))

        layout(window.width, window.height) {
            if (viewport.sideways) {
                page.placeWithLayer((window.width - page.width) / 2, (window.height - page.height) / 2) {
                    rotationZ = 90f
                }
            } else {
                page.place(0, 0)
            }
        }
    }
}

internal fun measureChordSheetWidth(sheet: ChordSheet, measurer: TextMeasurer, density: Density, scale: Float): Int =
    with(density) {
        val rowStyle = chordRowStyle.scaled(density, scale)
        val asideStyle = chordAsideStyle.scaled(density, scale)
        val minWidth = ceil(12 * rowStyle.fontSize.toPx()).toInt()
        val columnGap = (chordColumnGap * scale).roundToPx()
        val widestRow = sheet.lines.maxOfOrNull { line ->
            val mainWidth = if (line.kind == "note") 0 else {
                measurer.measure(line.displayText(), rowStyle, softWrap = false).size.width
            }
            val asideWidth = if (line.aside.isEmpty()) 0 else {
                columnGap + measurer.measure(line.aside, asideStyle, softWrap = false).size.width
            }
            mainWidth + asideWidth
        } ?: 0
        // Leave room for italic glyphs that draw slightly past their advance width.
        val inkPadding = (2.dp * maxOf(1f, scale)).roundToPx().coerceAtLeast(1)
        maxOf(minWidth, widestRow + inkPadding)
    }

internal data class ChordSheetWidthFit(val width: Int, val fontScale: Float, val layerScale: Float) {
    fun scaleToHeight(pageHeight: Int, availableHeight: Int): Float =
        minOf(layerScale, availableHeight.coerceAtLeast(1).toFloat() / pageHeight.coerceAtLeast(1))

    fun fittedSize(size: IntSize, availableHeight: Int): IntSize {
        val scale = scaleToHeight(size.height, availableHeight)
        return IntSize((size.width * scale).roundToInt(), (size.height * scale).roundToInt())
    }
}

internal fun fitChordSheetWidth(
    naturalWidth: Int,
    availableWidth: Int,
    minimumScale: Float,
    measureWidth: (Float) -> Int
): ChordSheetWidthFit {
    val widthLimit = availableWidth.coerceAtLeast(1).toFloat()
    val fontScale = (widthLimit / naturalWidth).coerceAtLeast(minimumScale)
    val width = measureWidth(fontScale)
    // Correct glyph rounding uniformly so chord and lyric columns keep the same alignment.
    val layerScale = widthLimit / width
    return ChordSheetWidthFit(width, fontScale, layerScale)
}

@Composable
private fun PannableChordSheet(
    sheet: ChordSheet, colors: ViewerColors, widthFit: ChordSheetWidthFit, landscape: Boolean, fittedArea: IntRect,
    capoMenu: (@Composable (Boolean, () -> Unit) -> Unit)?
) {
    var transform by remember { mutableStateOf(ChordSheetTransform()) }
    var pageSize by remember { mutableStateOf(IntSize.Zero) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    val width = with(LocalDensity.current) { widthFit.width.toDp() }
    val landscapeHeight = if (landscape) (fittedArea.height / widthFit.layerScale).roundToInt() else 0
    fun fittedPageSize() = widthFit.fittedSize(pageSize, fittedArea.height)
    fun updateTransform(viewport: IntSize, centroid: Offset, pan: Offset, zoom: Float) {
        val heightScale = widthFit.scaleToHeight(pageSize.height, fittedArea.height)
        // Keep the zoom range relative to the width fit even when height shrinks the opening view.
        val maxScale = 10f * (widthFit.layerScale / heightScale)
        transform = transform.update(fittedPageSize(), viewport, centroid, pan, zoom, fittedArea, maxScale)
    }

    Layout(
        content = {
            ChordSheetPage(
                sheet, colors, width, widthFit.fontScale, Modifier.onSizeChanged { pageSize = it },
                landscapeHeight = landscapeHeight,
                capoMenu = capoMenu
            )
        },
        modifier = Modifier.fillMaxSize()
            .clipToBounds()
            .onSizeChanged { viewportSize = it }
            .pointerInput(sheet, fittedArea, widthFit) {
                detectTransformGestures { centroid, pan, zoom, _ ->
                    updateTransform(size, centroid, pan, zoom)
                }
            }
            .semantics {
                val scrollWidth = { (fittedPageSize().width * transform.scale - fittedArea.width).coerceAtLeast(0f) }
                val scrollHeight = { (fittedPageSize().height * transform.scale - fittedArea.height).coerceAtLeast(0f) }
                val origin = { transform.origin(fittedPageSize(), viewportSize, fittedArea) }
                horizontalScrollAxisRange = ScrollAxisRange(
                    value = { (fittedArea.left - origin().x).coerceIn(0f, scrollWidth()) },
                    maxValue = scrollWidth
                )
                verticalScrollAxisRange = ScrollAxisRange(
                    value = { (fittedArea.top - origin().y).coerceIn(0f, scrollHeight()) },
                    maxValue = scrollHeight
                )
                scrollBy { x, y ->
                    val previous = origin()
                    updateTransform(viewportSize, Offset.Zero, Offset(-x, -y), 1f)
                    origin() != previous
                }
            }
    ) { measurables, constraints ->
        val viewport = IntSize(constraints.maxWidth, constraints.maxHeight)
        val page = measurables.single().measure(Constraints.fixedWidth(width.roundToPx()))
        val fittedSize = widthFit.fittedSize(IntSize(page.width, page.height), fittedArea.height)
        val fittedScale = widthFit.scaleToHeight(page.height, fittedArea.height)
        layout(viewport.width, viewport.height) {
            page.placeWithLayer(0, 0) {
                val origin = transform.origin(fittedSize, viewport, fittedArea)
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = transform.scale * fittedScale
                scaleY = scaleX
                translationX = origin.x
                translationY = origin.y
            }
        }
    }
}

internal data class ChordSheetTransform(val scale: Float = 1f, private val offset: Offset? = null) {
    fun origin(page: IntSize, viewport: IntSize, fittedArea: IntRect = viewport.fullArea()): Offset {
        return offset ?: Offset(
            fittedArea.left.toFloat(),
            fittedArea.top + (fittedArea.height - page.height).coerceAtLeast(0) / 2f
        )
    }

    fun update(
        page: IntSize, viewport: IntSize, centroid: Offset, pan: Offset, zoom: Float,
        fittedArea: IntRect = viewport.fullArea(),
        maxScale: Float = 10f
    ): ChordSheetTransform {
        val nextScale = (scale * zoom).coerceIn(0.5f, maxScale)
        val nextOrigin = centroid + pan + (origin(page, viewport, fittedArea) - centroid) * (nextScale / scale)
        return ChordSheetTransform(nextScale, nextOrigin)
    }
}

private fun IntSize.fullArea(): IntRect = IntRect(0, 0, width, height)

internal data class ChordSheetViewport(
    val landscape: Boolean,
    val sideways: Boolean,
    val size: IntSize,
    val cutoutSafeArea: IntRect
)

internal fun chordSheetViewport(
    naturalSize: IntSize,
    window: IntSize,
    cutoutSafeArea: IntRect = window.fullArea()
): ChordSheetViewport {
    val landscape = naturalSize.width > naturalSize.height
    val sideways = landscape && window.width < window.height
    val viewport = if (sideways) IntSize(window.height, window.width) else window
    // Translate the physical safe area into the sheet's coordinates for the 90° rotation.
    val safeArea = if (sideways) IntRect(
        cutoutSafeArea.top, window.width - cutoutSafeArea.right,
        cutoutSafeArea.bottom, window.width - cutoutSafeArea.left
    ) else cutoutSafeArea
    return ChordSheetViewport(landscape, sideways, viewport, safeArea)
}

internal fun chordPairGap(availableHeight: Int, sheetHeight: Int, pairCount: Int, maxGap: Int): Int =
    if (pairCount == 0) 0 else minOf(maxGap, (availableHeight - sheetHeight - 2).coerceAtLeast(0) / pairCount)

@Composable
private fun ChordSheetPage(
    sheet: ChordSheet,
    colors: ViewerColors,
    width: Dp,
    scale: Float,
    modifier: Modifier = Modifier,
    landscapeHeight: Int = 0,
    capoMenu: (@Composable (Boolean, () -> Unit) -> Unit)? = null
) {
    val density = LocalDensity.current
    val rowStyle = chordRowStyle.scaled(density, scale)
    val asideStyle = chordAsideStyle.scaled(density, scale)
    val noteStyle = chordNoteStyle.scaled(density, scale).copy(color = colors.chordSheetColor("note"))
    val noteAutoSize = TextAutoSize.StepBased(minFontSize = 0.1.sp, maxFontSize = noteStyle.fontSize, stepSize = 0.1.sp)
    val columnGap = chordColumnGap * scale
    val lyricOverlap = chordLyricOverlap * scale
    val paragraphGap = chordNoteParagraphGap * scale
    val chordPairStarts = remember(sheet) {
        sheet.lines.indices.filter { index ->
            sheet.lines[index].kind == "chords" && sheet.lines.getOrNull(index - 1)?.kind == "lyrics"
        }.toSet()
    }
    Layout(
        modifier = modifier,
        content = {
            ChordSheetHeading(sheet, colors, width, scale, capoMenu)
            Spacer(Modifier.height(12.dp * scale))
            sheet.lines.forEachIndexed { index, line ->
                val nextKind = sheet.lines.getOrNull(index + 1)?.kind
                val isNote = line.kind == "note"
                val startsNote = isNote && (line.paragraphStart ?: (sheet.lines.getOrNull(index - 1)?.kind != "note"))
                val endsNotes = isNote && nextKind != "note"
                val rowSpacing = if (line.kind == "chords" && nextKind == "lyrics") {
                    // Tighten the space below this row while preserving its baseline and text size.
                    Modifier.layout { measurable, constraints ->
                        val row = measurable.measure(constraints)
                        val height = constraints.constrainHeight(row.height - lyricOverlap.roundToPx())
                        layout(row.width, height) { row.placeRelative(0, 0) }
                    }
                } else {
                    Modifier
                }
                Row(
                    modifier = Modifier.fillMaxWidth().then(rowSpacing).padding(
                        top = if (startsNote) paragraphGap else 0.dp,
                        bottom = if (endsNotes) paragraphGap else 0.dp
                    ),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    val text = line.displayText()
                    val textModifier = Modifier.weight(1f).alignByBaseline()
                    if (isNote) {
                        BasicText(
                            text = text,
                            modifier = textModifier.padding(end = 2.dp * scale),
                            style = noteStyle,
                            autoSize = noteAutoSize,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Clip
                        )
                    } else {
                        Text(text, textModifier, color = colors.chordSheetColor(line.kind), style = rowStyle, softWrap = false)
                    }
                    if (line.aside.isNotEmpty()) {
                        Text(
                            line.aside,
                            modifier = Modifier.padding(start = columnGap).alignByBaseline(),
                            color = if (line.asideTone == "pitch") {
                                colors.get(ViewerColorSetting.CHORD_PITCH, Color(0xFFBF8F00))
                            } else {
                                colors.get(ViewerColorSetting.CHORD_COMMENTS, Color(0xFF5F5537))
                            },
                            style = asideStyle,
                            softWrap = false
                        )
                    }
                }
            }
        }
    ) { measurables, constraints ->
        val rows = measurables.map { it.measure(constraints.copy(minHeight = 0)) }
        val height = rows.sumOf { it.height }
        val extraGap = chordPairGap(landscapeHeight, height, chordPairStarts.size, (6.dp * scale).roundToPx())
        layout(constraints.maxWidth, height + extraGap * chordPairStarts.size) {
            var top = 0
            rows.forEachIndexed { index, row ->
                // The heading and its spacer come before the song rows.
                if (index - 2 in chordPairStarts) top += extraGap
                row.placeRelative(0, top)
                top += row.height
            }
        }
    }
}

@Composable
private fun ChordSheetHeading(
    sheet: ChordSheet, colors: ViewerColors, width: Dp, scale: Float,
    capoMenu: (@Composable (Boolean, () -> Unit) -> Unit)?
) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val (credits, capo) = sheet.headingDetails
    val creditText = remember(credits) {
        buildAnnotatedString {
            credits.forEachIndexed { index, detail ->
                if (index > 0) append(" · ")
                append(detail)
            }
        }
    }
    val capoText = capo.joinToString(" · ")
    val baseTitleStyle = chordTitleStyle.scaled(density, scale)
    val baseDetailsStyle = chordDetailsStyle.scaled(density, scale)
    val baseGap = 10.dp * scale
    val headingScale = with(density) {
        val titleWidth = measurer.measure(sheet.title, baseTitleStyle, softWrap = false).size.width
        val creditsWidth = measurer.measure(creditText, baseDetailsStyle, softWrap = false).size.width
        val capoWidth = measurer.measure(capoText, baseDetailsStyle, softWrap = false).size.width
        val gaps = when {
            capoText.isNotEmpty() -> 2
            creditText.isNotEmpty() -> 1
            else -> 0
        }
        val needed = titleWidth + creditsWidth + capoWidth + gaps * baseGap.roundToPx()
        fitChordTextScale(width.roundToPx(), needed)
    }
    val detailsStyle = baseDetailsStyle.scaled(density, headingScale)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(baseGap * headingScale)) {
        Text(
            sheet.title,
            Modifier.alignByBaseline(),
            color = colors[ViewerColorSetting.CHORD_LYRICS],
            style = baseTitleStyle.scaled(density, headingScale),
            maxLines = 1,
            softWrap = false
        )
        if (creditText.isNotEmpty()) {
            Text(
                creditText,
                Modifier.weight(1f).alignByBaseline(),
                color = colors[ViewerColorSetting.CHORD_DETAILS],
                style = detailsStyle,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false
            )
        } else if (capoText.isNotEmpty()) {
            Spacer(Modifier.weight(1f))
        }
        if (capoText.isNotEmpty()) {
            Box(Modifier.alignByBaseline()) {
                var expanded by rememberSaveable { mutableStateOf(false) }
                Text(
                    capoText,
                    modifier = if (capoMenu == null) Modifier else Modifier.clickable(
                        onClickLabel = stringResource(R.string.edit_chord_capo),
                        role = Role.Button,
                        onClick = { expanded = true }
                    ),
                    color = colors[ViewerColorSetting.CHORD_DETAILS],
                    style = detailsStyle,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    softWrap = false
                )
                capoMenu?.invoke(expanded) { expanded = false }
            }
        }
    }
}

@Composable
private fun ChordCapoMenu(
    expanded: Boolean, onDismiss: () -> Unit, capo: Int, hasOverride: Boolean, onCapoChange: (Int?) -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        Row {
            IconButton(
                enabled = capo < CHORD_CAPO_RANGE.last,
                onClick = { onCapoChange(capo + 1) }
            ) {
                Icon(painterResource(R.drawable.ic_transpose_up), stringResource(R.string.raise_chord_capo))
            }
            IconButton(enabled = hasOverride, onClick = { onCapoChange(null) }) {
                Icon(painterResource(R.drawable.ic_sync), stringResource(R.string.reset_chord_capo))
            }
            IconButton(
                enabled = capo > CHORD_CAPO_RANGE.first,
                onClick = { onCapoChange((capo - 1).coerceIn(CHORD_CAPO_RANGE)) }
            ) {
                Icon(painterResource(R.drawable.ic_transpose_down), stringResource(R.string.lower_chord_capo))
            }
        }
    }
}

internal fun fitChordTextScale(availableWidth: Int, textWidth: Int): Float =
    if (textWidth <= availableWidth) 1f else (availableWidth - 2).coerceAtLeast(1).toFloat() / textWidth.coerceAtLeast(1)

private fun TextStyle.scaled(density: Density, scale: Float): TextStyle = with(density) {
    copy(fontSize = (fontSize.toPx() * scale).toSp(), lineHeight = (lineHeight.toPx() * scale).toSp())
}
