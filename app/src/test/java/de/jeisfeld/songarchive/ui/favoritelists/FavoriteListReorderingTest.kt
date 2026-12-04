package de.jeisfeld.songarchive.ui.favoritelists

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FavoriteListReorderingTest {
    private val rows = listOf(
        FavoriteRowBounds(index = 1, top = 31, height = 46),
        FavoriteRowBounds(index = 2, top = 77, height = 94),
        FavoriteRowBounds(index = 3, top = 171, height = 30)
    )

    @Test
    fun draggingDownKeepsTheRowUnderTheFingerAcrossUnevenRows() {
        val drag = FavoriteListDrag("first", rows.first(), startPointerY = 50f)

        drag.distance = 46.5f
        assertNull(drag.dropTarget(rows, drag.previewTop(0, 250)))

        drag.distance = 50f
        assertEquals(81f, drag.previewTop(0, 250), 0f)
        assertEquals(FavoriteDropTarget(2, 171), drag.dropTarget(rows, drag.previewTop(0, 250)))

        drag.distance = 112f
        assertEquals(143f, drag.previewTop(0, 250), 0f)
        assertEquals(FavoriteDropTarget(3, 201), drag.dropTarget(rows, drag.previewTop(0, 250)))
    }

    @Test
    fun draggingUpUsesMeasuredCentersAndReturnsToTheStartWhenReversed() {
        val drag = FavoriteListDrag("last", rows.last(), startPointerY = 186f)

        drag.distance = -44f
        assertNull(drag.dropTarget(rows, drag.previewTop(0, 250)))

        drag.distance = -52f
        assertEquals(FavoriteDropTarget(2, 77), drag.dropTarget(rows, drag.previewTop(0, 250)))

        drag.distance = -126f
        assertEquals(FavoriteDropTarget(1, 31), drag.dropTarget(rows, drag.previewTop(0, 250)))

        drag.distance = 0f
        assertNull(drag.dropTarget(rows, drag.previewTop(0, 250)))
    }

    @Test
    fun lastRowCanBeDroppedAtTheTopAfterItsOriginalSlotScrollsAway() {
        val drag = FavoriteListDrag("last", FavoriteRowBounds(39, 160, 40), startPointerY = 180f)
        drag.distance = -190f
        val earlierRows = listOf(FavoriteRowBounds(0, 0, 40), FavoriteRowBounds(1, 40, 40))

        assertEquals(-10f, drag.pointerY, 0f)
        assertEquals(0f, drag.previewTop(0, 200), 0f)
        assertEquals(FavoriteDropTarget(0, 0), drag.dropTarget(earlierRows, drag.previewTop(0, 200)))
    }

    @Test
    fun firstRowCanBeDroppedAtTheBottomAfterItsOriginalSlotScrollsAway() {
        val drag = FavoriteListDrag("first", FavoriteRowBounds(0, 0, 40), startPointerY = 20f)
        drag.distance = 190f
        val laterRows = listOf(FavoriteRowBounds(38, 120, 40), FavoriteRowBounds(39, 160, 40))

        assertEquals(210f, drag.pointerY, 0f)
        assertEquals(160f, drag.previewTop(0, 200), 0f)
        assertEquals(FavoriteDropTarget(39, 200), drag.dropTarget(laterRows, drag.previewTop(0, 200)))
    }

    @Test
    fun droppingBetweenTheViewportAndTheSourceUsesTheAdjacentSlot() {
        val visible = listOf(FavoriteRowBounds(18, -20, 40), FavoriteRowBounds(19, 20, 40))
        val fromEnd = FavoriteListDrag("last", FavoriteRowBounds(39, 160, 40), startPointerY = 180f)
        val fromStart = FavoriteListDrag("first", FavoriteRowBounds(0, 0, 20), startPointerY = 10f)

        assertEquals(FavoriteDropTarget(20, 60), fromEnd.dropTarget(visible, top = 50f))
        assertEquals(FavoriteDropTarget(17, -20), fromStart.dropTarget(visible, top = -20f))
    }

    @Test
    fun edgeScrollSpeedIncreasesAsTheFingerApproachesEitherEdge() {
        assertEquals(-1f, favoriteEdgeScrollFraction(-5f, viewportHeight = 200, edgeSize = 40f), 0f)
        assertEquals(-0.25f, favoriteEdgeScrollFraction(20f, viewportHeight = 200, edgeSize = 40f), 0f)
        assertEquals(0f, favoriteEdgeScrollFraction(100f, viewportHeight = 200, edgeSize = 40f), 0f)
        assertEquals(0.25f, favoriteEdgeScrollFraction(180f, viewportHeight = 200, edgeSize = 40f), 0f)
        assertEquals(1f, favoriteEdgeScrollFraction(205f, viewportHeight = 200, edgeSize = 40f), 0f)
        assertEquals(0f, favoriteEdgeScrollFraction(20f, viewportHeight = 40, edgeSize = 64f), 0f)
    }
}
