package de.jeisfeld.songarchive.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt

class ChordSheetFitTest {
    @Test
    fun headingShrinksToTheAvailableWidth() {
        assertEquals(1f, fitChordTextScale(520, 480), 0.001f)
        assertEquals(418f / 480, fitChordTextScale(420, 480), 0.001f)
    }

    @Test
    fun wideSheetUsesLandscapeBoundsEvenWhenWindowStaysInPortrait() {
        val viewport = chordSheetViewport(IntSize(400, 120), IntSize(390, 840))

        assertTrue(viewport.landscape)
        assertTrue(viewport.sideways)
        assertEquals(IntSize(840, 390), viewport.size)
    }

    @Test
    fun fitUsesCutoutSafeWidthWhileZoomedSheetCanMovePastTheScreenEdges() {
        val window = IntSize(1000, 600)
        val cutoutSafeArea = IntRect(80, 0, 1000, 600)
        val viewport = chordSheetViewport(IntSize(1000, 200), window, cutoutSafeArea)
        assertEquals(window, viewport.size)

        val fittedArea = IntRect(90, 48, 990, 592)
        val widthFit = fitChordSheetWidth(1000, fittedArea.width, 0.8f) { (it * 1000).roundToInt() }
        assertEquals(viewport.cutoutSafeArea.width - 20, widthFit.width)
        val page = IntSize(820, 180)
        val initial = ChordSheetTransform()
        assertEquals(Offset(90f, 230f), initial.origin(page, window, fittedArea))

        val zoomed = initial.update(page, window, Offset(500f, 300f), Offset.Zero, 2f, fittedArea)
        val leftEdge = zoomed.update(page, window, Offset.Zero, Offset(2000f, 0f), 1f, fittedArea)
        val rightEdge = zoomed.update(page, window, Offset.Zero, Offset(-2000f, 0f), 1f, fittedArea)
        assertEquals(1680f, leftEdge.origin(page, window, fittedArea).x, 0.001f)
        assertEquals(-2320f, rightEdge.origin(page, window, fittedArea).x, 0.001f)
    }

    @Test
    fun rotatingTheSheetMapsThePhysicalCutoutIntoItsFittedArea() {
        val viewport = chordSheetViewport(
            IntSize(800, 200), IntSize(390, 844),
            cutoutSafeArea = IntRect(4, 36, 380, 831)
        )
        assertTrue(viewport.sideways)
        assertEquals(IntSize(844, 390), viewport.size)
        assertEquals(IntRect(36, 10, 831, 386), viewport.cutoutSafeArea)
    }

    @Test
    fun landscapeSheetUsesTheAvailableWidthAndCanPanToLowerRows() {
        val viewport = chordSheetViewport(IntSize(400, 200), IntSize(1000, 390))
        val fittedArea = IntRect(16, 48, 984, 378)
        val fit = fitChordSheetWidth(400, fittedArea.width, 0.8f) { (it * 400).roundToInt() }
        val page = fit.fittedSize(IntSize(fit.width, (200 * fit.fontScale).roundToInt()))

        assertTrue(viewport.landscape)
        assertFalse(viewport.sideways)
        assertEquals(fittedArea.width, page.width)
        assertTrue(page.height > fittedArea.height)
        assertEquals(Offset(16f, 48f), ChordSheetTransform().origin(page, viewport.size, fittedArea))
        val scrolled = ChordSheetTransform().update(page, viewport.size, Offset.Zero, Offset(0f, -154f), 1f, fittedArea)
        assertEquals(fittedArea.bottom.toFloat(), scrolled.origin(page, viewport.size, fittedArea).y + page.height, 0.001f)
    }

    @Test
    fun focusedSheetUsesTheFreedSpaceAndKeepsItsLandscapeOrientation() {
        val window = IntSize(420, 1000)
        val viewport = chordSheetViewport(IntSize(860, 400), window)
        val availableWidth = viewport.cutoutSafeArea.width - 16
        val full = fitChordSheetWidth(860, availableWidth, 0.8f) { (it * 860).roundToInt() }
        val focused = fitChordSheetWidth(384, availableWidth, 0.8f) { (it * 384).roundToInt() }

        assertTrue(viewport.sideways)
        assertTrue(focused.fontScale > full.fontScale)
    }

    @Test
    fun measuredWidthsAboveAndBelowTheEstimateFillTheSameWidth() {
        for (measuredWidth in listOf(380, 430)) {
            val fit = fitChordSheetWidth(400, 400, 0.8f) { measuredWidth }

            assertEquals(400f / measuredWidth, fit.layerScale, 0.001f)
            assertEquals(IntSize(400, 800), fit.fittedSize(IntSize(measuredWidth, measuredWidth * 2)))
        }
    }

    @Test
    fun oversizedRowsStayReadableAndCanPanSideways() {
        val fit = fitChordSheetWidth(800, 400, 0.8f) { (it * 800).roundToInt() }

        assertEquals(0.8f, fit.fontScale * fit.layerScale, 0.001f)
        assertEquals(640, fit.fittedSize(IntSize(fit.width, 200)).width)
    }

    @Test
    fun trailingSpacesDoNotWidenTheRenderedRows() {
        val bold = SpanStyle(fontWeight = FontWeight.Bold)
        val text = AnnotatedString("  Am    Dm   ", listOf(AnnotatedString.Range(bold, 8, 13)))
        val row = ChordSheetLine("chords", text, "", "", null)

        assertEquals("  Am    Dm", row.displayText().text)
        assertEquals(listOf(AnnotatedString.Range(bold, 8, 10)), row.displayText().spanStyles)
    }

    @Test
    fun zoomKeepsTheSheetUnderThePinchAndPansFreely() {
        val transform = ChordSheetTransform()
        val size = IntSize(400, 240)
        val centroid = Offset(100f, 60f)
        val zoomed = transform.update(size, size, centroid, Offset(15f, 10f), 2f)

        assertEquals(2f, zoomed.scale, 0.001f)
        assertEquals(Offset(-85f, -50f), zoomed.origin(size, size))
        assertEquals(Offset(-1085f, -1050f),
            zoomed.update(size, size, centroid, Offset(-1000f, -1000f), 1f).origin(size, size))
        assertEquals(Offset(915f, 950f),
            zoomed.update(size, size, centroid, Offset(1000f, 1000f), 1f).origin(size, size))
    }

    @Test
    fun zoomingBackOutKeepsTheManualPositionOfATallSheet() {
        val page = IntSize(300, 700)
        val viewport = IntSize(400, 500)
        val center = Offset(200f, 250f)
        val transform = ChordSheetTransform()
        val scrolled = transform.update(page, viewport, center, Offset(-200f, -100f), 1f)

        assertEquals(Offset.Zero, transform.origin(page, viewport))
        assertEquals(Offset(-200f, -100f), scrolled.origin(page, viewport))
        val zoomed = scrolled.update(page, viewport, center, Offset.Zero, 12f)
        assertEquals(10f, zoomed.scale, 0.001f)
        val fitted = zoomed.update(page, viewport, center, Offset.Zero, 0.1f)
        assertEquals(1f, fitted.scale, 0.001f)
        assertEquals(scrolled.origin(page, viewport), fitted.origin(page, viewport))
    }

    @Test
    fun shrinkingBelowTheFittedSizeKeepsThePinchAnchorAndAllowsDragging() {
        val page = IntSize(400, 240)
        val fitted = ChordSheetTransform()
        val smaller = fitted.update(page, page, Offset(60f, 40f), Offset.Zero, 0.2f)

        assertEquals(0.5f, smaller.scale, 0.001f)
        assertEquals(Offset(30f, 20f), smaller.origin(page, page))
        val moved = smaller.update(page, page, Offset.Zero, Offset(110f, 80f), 1f)
        assertEquals(Offset(140f, 100f), moved.origin(page, page))
    }

    @Test
    fun pairsUseOnlySpareHeightUpToTheMaximumGap() {
        assertEquals(6, chordPairGap(500, 200, 5, 6))
        assertEquals(3, chordPairGap(218, 200, 5, 6))
        assertEquals(0, chordPairGap(180, 200, 5, 6))
        assertEquals(0, chordPairGap(500, 200, 0, 6))
    }
}
