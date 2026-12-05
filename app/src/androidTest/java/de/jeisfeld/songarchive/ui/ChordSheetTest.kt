package de.jeisfeld.songarchive.ui

import android.content.res.Configuration
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.jeisfeld.songarchive.R
import de.jeisfeld.songarchive.ui.theme.ViewerColorSetting
import de.jeisfeld.songarchive.ui.theme.ViewerColors
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ChordSheetTest {
    @Test
    fun localChordPaletteColorsInlineCommentsAndAlternateChords() {
        val markup = """{
            "version":1,"title":"Morning River","comment":"(live)","details":[],
            "lines":[{"kind":"chords","runs":[{"text":"Am","tone":"alternate"},{"text":" [F]","tone":"comment"}]}]
        }"""
        val colors = ViewerColors(mapOf(ViewerColorSetting.CHORDS to Color.Cyan, ViewerColorSetting.CHORD_COMMENTS to Color.Magenta))
        val sheet = requireNotNull(resolveChordSheet(null, markup, null, colors)).transpose(2)

        assertEquals(Color.Magenta, sheet.title.spanStyles.single().item.color)
        val chords = sheet.lines.single().text
        assertEquals("Bm [F]", chords.text)
        assertEquals(Color.Cyan, chords.spanStyles.first().item.color)
        assertEquals(Color.Magenta, chords.spanStyles.last().item.color)
    }

    @Test
    fun transposeArrowsAddMoreSpaceBetweenTheFifthAndSemitoneButtons() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        for ((smallestWidth, extraGap) in listOf(390 to 2, 600 to 4)) {
            val config = Configuration(context.resources.configuration).apply {
                densityDpi = 160
                smallestScreenWidthDp = smallestWidth
            }
            val resources = context.createConfigurationContext(config).resources
            val inset = resources.getDimensionPixelSize(R.dimen.chord_transpose_arrow_inset)
            val fifthGap = resources.getDimensionPixelSize(R.dimen.chord_transpose_fifth_gap)
            val semitoneWidth = resources.getDimensionPixelSize(R.dimen.chord_transpose_semitone_button_width)
            val arrowWidth = listOf(
                R.drawable.ic_transpose_down, R.drawable.ic_transpose_up,
                R.drawable.ic_transpose_fifth_down, R.drawable.ic_transpose_fifth_up
            ).map { resources.getDrawable(it, null).intrinsicWidth }.distinct().single()

            assertEquals(4, semitoneWidth - arrowWidth - inset)
            assertEquals(4 + extraGap, 2 * inset + fifthGap)
        }
    }

    @Test
    fun bundledChordFontKeepsEqualColumnsAcrossCharactersAndStyles() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val measurer = TextMeasurer(createFontFamilyResolver(context), Density(2f), LayoutDirection.Ltr)
        val width = measurer.measure("iii ♭", chordRowStyle).size.width

        assertNotEquals(FontFamily.Monospace, chordRowStyle.fontFamily)
        for (weight in listOf(FontWeight.Normal, FontWeight.Bold)) {
            for (style in listOf(FontStyle.Normal, FontStyle.Italic)) {
                val styledRow = chordRowStyle.copy(fontWeight = weight, fontStyle = style)
                assertEquals(width, measurer.measure("WWW ♯", styledRow).size.width)
            }
        }
    }

    @Test
    fun longScaledRowHasRoomForItsLastCharactersAndAnnotation() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val density = Density(1.75f)
        val measurer = TextMeasurer(createFontFamilyResolver(context), density, LayoutDirection.Ltr)
        val text = AnnotatedString("  ".repeat(12) + "A long aligned lyric line with dashes — and a final ♭♯")
        val line = ChordSheetLine("lyrics", text, "12345", "pitch", null)
        val sheet = ChordSheet(AnnotatedString("Rehearsal"), ChordSheetHeadingDetails(emptyList(), emptyList()), listOf(line))
        val scale = 0.87f
        val width = measureChordSheetWidth(sheet, measurer, density, scale)
        val scaledStyle = with(density) {
            chordRowStyle.copy(fontSize = (chordRowStyle.fontSize.toPx() * scale).toSp())
        }
        val asideWidth = with(density) {
            val style = TextStyle(fontSize = (12.5.sp.toPx() * scale).toSp())
            measurer.measure(line.aside, style, softWrap = false).size.width + (16.dp * scale).roundToPx()
        }

        val layout = measurer.measure(
            text, scaledStyle, softWrap = false, constraints = Constraints.fixedWidth(width - asideWidth)
        )
        assertFalse(layout.hasVisualOverflow)
        assertEquals(text.length, layout.getLineEnd(0))
    }

    @Test
    fun shortChordRowsUseTheSmallerMinimumWidth() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val density = Density(1f)
        val measurer = TextMeasurer(createFontFamilyResolver(context), density, LayoutDirection.Ltr)
        val sheet = ChordSheet(
            AnnotatedString("Short song"),
            ChordSheetHeadingDetails(emptyList(), emptyList()),
            listOf(ChordSheetLine("chords", AnnotatedString("Am"), "", "", null))
        )

        assertEquals(192, measureChordSheetWidth(sheet, measurer, density, 1f))
    }

    @Test
    fun hidingAsidesRemovesTheirWidthAndKeepsTheMainText() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val density = Density(1f)
        val measurer = TextMeasurer(createFontFamilyResolver(context), density, LayoutDirection.Ltr)
        val sheet = ChordSheet(
            AnnotatedString("Rehearsal"),
            ChordSheetHeadingDetails(emptyList(), emptyList()),
            listOf(
                ChordSheetLine("chords", AnnotatedString("Am"), "Pitch guide ".repeat(10), "pitch", null),
                ChordSheetLine("lyrics", AnnotatedString("Morning river"), "2x", "", null),
                ChordSheetLine("note", AnnotatedString("Sing softly"), "", "", true)
            )
        )
        val focused = sheet.forFocusMode()

        assertEquals(listOf("", "", ""), focused.lines.map { it.aside })
        assertEquals(sheet.lines.map { it.text }, focused.lines.map { it.text })
        assertEquals(true, focused.lines.last().paragraphStart)
        assertTrue(measureChordSheetWidth(focused, measurer, density, 1f) <
            measureChordSheetWidth(sheet, measurer, density, 1f))
    }

    @Test
    fun compactHeadingShowsTheCommentAndKeepsTitleCreditsAndCapoSeparate() {
        val markup = """{
            "version":1,"title":"Morning River","comment":"(live)","details":["Ada Example","Capo 2"],
            "lines":[{"kind":"chords","runs":[{"text":"Am"},{"text":" [F]","tone":"comment"}]}]
        }"""
        val sheet = requireNotNull(ChordSheet.parse(markup))

        assertEquals("Morning River (live)", sheet.title.text)
        assertEquals(FontWeight.Normal, sheet.title.spanStyles.single().item.fontWeight)
        val titleComment = sheet.title.spanStyles.single().item
        val lineComment = sheet.lines.single().text.spanStyles.last().item
        assertEquals(titleComment.fontFamily, lineComment.fontFamily)
        assertEquals(titleComment.color, lineComment.color)
        assertEquals(FontWeight.Normal, lineComment.fontWeight)
        assertEquals("Morning River", sheet.forFocusMode().title.text)
        assertEquals("Am", sheet.forFocusMode().lines.single().text.text)
        assertEquals(listOf("Ada Example"), sheet.headingDetails.credits.map { it.text })
        assertEquals(listOf("Capo 2"), sheet.headingDetails.capo)
    }

    @Test
    fun receivedSheetWinsOverLocalMarkupAndWorksWithoutACatalogEntry() {
        val local = """{"version":1,"title":"Local","details":[],"lines":[{"kind":"chords","runs":[{"text":"Am"}]}]}"""
        val received = local.replace("Local", "Received").replace("Am", "D")
        val image = ChordsImageSource.ContentUri("content://fixture/chords")

        assertEquals("Received", resolveChordSheet(received, local, image)?.title?.text)
        assertEquals("D", resolveChordSheet(received, null, null)?.lines?.single()?.text?.text)
        assertEquals("Local", resolveChordSheet(null, local, null)?.title?.text)
        assertEquals("Local", resolveChordSheet("invalid", local, null)?.title?.text)
        assertNull(resolveChordSheet(null, local, image))
    }

    @Test
    fun phonesUseSmallerMarginsThanTablets() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        fun verifyMargins(smallestWidth: Int, side: Float, bottom: Float) {
            val config = Configuration(context.resources.configuration).apply { smallestScreenWidthDp = smallestWidth }
            val resources = context.createConfigurationContext(config).resources
            val density = resources.displayMetrics.density

            assertEquals(side, resources.getDimension(R.dimen.chord_sheet_side_padding) / density, 0.01f)
            assertEquals(bottom, resources.getDimension(R.dimen.chord_sheet_bottom_padding) / density, 0.01f)
        }

        verifyMargins(390, side = 4f, bottom = 4f)
        verifyMargins(600, side = 16f, bottom = 12f)
    }

    @Test
    fun validMarkupIsEnabledByDefaultAndCanBeDisabled() {
        val sheet = JSONObject(
            """{"version":1,"title":"Morning River","details":[],"lines":[{"kind":"chords","runs":[{"text":"Am"}]}]}"""
        )

        assertNotNull(ChordSheet.parse(sheet.toString()))
        assertNull(ChordSheet.parse(sheet.put("enabled", false).toString()))
        assertNotNull(ChordSheet.parse(sheet.put("enabled", true).toString()))
    }

    @Test
    fun invalidMarkupIsUnavailableEvenWhenEnabled() {
        assertNull(ChordSheet.parse("""{"version":1,"enabled":true,"title":"Missing chords","details":[],"lines":[]}"""))
        assertNull(ChordSheet.parse("""{"version":1,"enabled":true,"title":"Invalid chords","details":[],"lines":[{"kind":"chords","runs":[{"text":null}]}]}"""))
    }
}
