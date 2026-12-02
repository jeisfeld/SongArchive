package de.jeisfeld.songarchive.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ChordSheetFitTest {
    @Test
    fun headingShrinksToTheAvailableWidth() {
        assertEquals(1f, fitChordTextScale(520, 480), 0.001f)
        assertEquals(418f / 480, fitChordTextScale(420, 480), 0.001f)
    }

    @Test
    fun wideSheetUsesLandscapeBoundsEvenWhenWindowStaysInPortrait() {
        val fit = chordSheetFit(IntSize(400, 120), IntSize(390, 840), 32, 60)

        assertTrue(fit.landscape)
        assertTrue(fit.sideways)
        assertEquals(IntSize(840, 390), fit.viewport)
        assertEquals(806f / 400, fit.scale, 0.001f)
    }

    @Test
    fun fitUsesCutoutSafeWidthWhileZoomedSheetCanMovePastTheScreenEdges() {
        val window = IntSize(1000, 600)
        val cutoutSafeArea = IntRect(80, 0, 1000, 600)
        val fit = chordSheetFit(IntSize(1000, 200), window, 20, 56, cutoutSafeArea = cutoutSafeArea)
        assertEquals(window, fit.viewport)
        assertEquals(898f / 1000, fit.scale, 0.001f)

        val fittedArea = IntRect(90, 48, 990, 592)
        val page = IntSize(898, 180)
        val initial = ChordSheetTransform()
        assertEquals(Offset(91f, 230f), initial.origin(page, window, fittedArea))

        val zoomed = initial.update(page, window, Offset(500f, 300f), Offset.Zero, 2f, fittedArea)
        val leftEdge = zoomed.update(page, window, Offset.Zero, Offset(2000f, 0f), 1f, fittedArea)
        val rightEdge = zoomed.update(page, window, Offset.Zero, Offset(-2000f, 0f), 1f, fittedArea)
        assertEquals(1682f, leftEdge.origin(page, window, fittedArea).x, 0.001f)
        assertEquals(-2318f, rightEdge.origin(page, window, fittedArea).x, 0.001f)
    }

    @Test
    fun rotatingTheSheetMapsThePhysicalCutoutIntoItsFittedArea() {
        val fit = chordSheetFit(
            IntSize(800, 200), IntSize(390, 844), 8, 52,
            cutoutSafeArea = IntRect(4, 36, 380, 831)
        )
        assertTrue(fit.sideways)
        assertEquals(IntSize(844, 390), fit.viewport)
        assertEquals(IntRect(36, 10, 831, 386), fit.cutoutSafeArea)
    }

    @Test
    fun landscapeWindowFitsToAvailableHeightWhenThatIsTheSmallerDimension() {
        val fit = chordSheetFit(IntSize(400, 200), IntSize(1000, 390), 32, 60)

        assertTrue(fit.landscape)
        assertFalse(fit.sideways)
        assertEquals(328f / 200, fit.scale, 0.001f)
    }

    @Test
    fun wideSheetWithAdditionalVersesFitsAShortLandscapeViewport() {
        val fit = chordSheetFit(IntSize(740, 447), IntSize(390, 844), 32, 60, hasNotes = true)

        assertTrue(fit.sideways)
        assertEquals(328f / 447, fit.scale, 0.001f)
    }

    @Test
    fun focusedSheetUsesTheFreedSpaceAndKeepsItsLandscapeOrientation() {
        val window = IntSize(420, 1000)
        val full = chordSheetFit(IntSize(860, 400), window, 16, 52)
        val focused = chordSheetFit(IntSize(384, 400), window, 16, 8, landscape = full.landscape)

        assertTrue(focused.sideways)
        assertEquals(full.viewport, focused.viewport)
        assertTrue(focused.scale > full.scale)
    }

    @Test
    fun fittedWidthUsesActualMeasurementsWhenGlyphWidthsRoundDifferently() {
        val (scale, width) = fitChordSheetWidth(1f, 400) { if (it >= 0.9f) 430 else 380 }

        assertTrue(scale < 0.9f)
        assertEquals(380, width)
        assertEquals(1f to 430, fitChordSheetWidth(1f, null) { 430 })
    }

    @Test
    fun tallSheetStaysUprightAndKeepsEnoughTextSizeToScroll() {
        val fit = chordSheetFit(IntSize(384, 1600), IntSize(390, 840), 32, 60)

        assertFalse(fit.landscape)
        assertFalse(fit.sideways)
        assertEquals(0.8f, fit.scale, 0.001f)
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

        assertEquals(Offset(50f, 0f), transform.origin(page, viewport))
        assertEquals(Offset(-150f, -100f), scrolled.origin(page, viewport))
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
