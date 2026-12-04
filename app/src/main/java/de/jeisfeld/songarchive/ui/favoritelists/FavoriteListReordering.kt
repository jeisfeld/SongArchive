package de.jeisfeld.songarchive.ui.favoritelists

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import de.jeisfeld.songarchive.ui.theme.AppColors

internal data class FavoriteRowBounds(val index: Int, val top: Int, val height: Int) {
    val bottom: Int get() = top + height
    val center: Float get() = top + height / 2f
}

internal data class FavoriteDropTarget(val index: Int, val lineY: Int)

internal class FavoriteListDrag(
    val key: Any,
    val row: FavoriteRowBounds,
    private val startPointerY: Float
) {
    var distance by mutableFloatStateOf(0f)
    val pointerY: Float get() = startPointerY + distance

    fun previewTop(viewportStart: Int, viewportSize: Int): Float {
        val maxTop = viewportStart + (viewportSize - row.height).coerceAtLeast(0)
        return (row.top + distance).coerceIn(viewportStart.toFloat(), maxTop.toFloat())
    }

    fun dropTarget(visibleRows: List<FavoriteRowBounds>, top: Float): FavoriteDropTarget? {
        val first = visibleRows.firstOrNull() ?: return null
        val last = visibleRows.last()
        val source = visibleRows.firstOrNull { it.index == row.index }
        return when {
            row.index < first.index || (source != null && top > source.top) -> {
                val crossed = visibleRows.lastOrNull { it.index > row.index && top + row.height > it.center }
                crossed?.let { FavoriteDropTarget(it.index, it.bottom) }
                    ?: FavoriteDropTarget(first.index - 1, first.top).takeIf { it.index > row.index }
            }
            row.index > last.index || (source != null && top < source.top) -> {
                val crossed = visibleRows.firstOrNull { it.index < row.index && top < it.center }
                crossed?.let { FavoriteDropTarget(it.index, it.top) }
                    ?: FavoriteDropTarget(last.index + 1, last.bottom).takeIf { it.index < row.index }
            }
            else -> null
        }
    }

    fun dropTarget(layout: LazyListLayoutInfo): FavoriteDropTarget? = dropTarget(
        layout.visibleItemsInfo.map { FavoriteRowBounds(it.index, it.offset, it.size) },
        previewTop(layout.viewportStartOffset, layout.viewportSize.height)
    )
}

internal fun favoriteEdgeScrollFraction(pointerY: Float, viewportHeight: Int, edgeSize: Float): Float {
    val edge = edgeSize.coerceAtMost(viewportHeight / 2f)
    if (edge <= 0f) return 0f
    val up = ((edge - pointerY) / edge).coerceIn(0f, 1f)
    val down = ((pointerY - (viewportHeight - edge)) / edge).coerceIn(0f, 1f)
    return down * down - up * up
}

@Composable
internal fun <T : Any> ReorderableFavoriteList(
    rows: List<T>,
    rowKey: (T) -> Any,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    enabled: Boolean = true,
    onMove: (from: Int, to: Int) -> Unit,
    rowContent: @Composable (index: Int, row: T) -> Unit
) {
    var drag by remember(listState) { mutableStateOf<FavoriteListDrag?>(null) }
    val items = rows.toList()
    val move by rememberUpdatedState(onMove)
    val activeDrag = drag
    val density = LocalDensity.current

    LaunchedEffect(listState, activeDrag, density, enabled) {
        if (activeDrag != null && enabled) {
            with(density) { listState.scrollAtEdges(activeDrag, edgeSize = 64.dp.toPx(), maxSpeed = 640.dp.toPx()) }
        }
    }

    val gesture = if (!enabled) Modifier else Modifier.pointerInput(listState, items) {
        detectDragGesturesAfterLongPress(
            onDragStart = { point ->
                val layout = listState.layoutInfo
                val y = point.y + layout.viewportStartOffset
                val picked = layout.visibleItemsInfo.firstOrNull { y >= it.offset && y < it.offset + it.size }
                if (picked != null) {
                    drag = FavoriteListDrag(picked.key, FavoriteRowBounds(picked.index, picked.offset, picked.size), point.y)
                }
            },
            onDrag = { _, amount -> drag?.let { it.distance += amount.y } },
            onDragEnd = {
                val active = drag
                drag = null
                if (active != null && items.getOrNull(active.row.index)?.let(rowKey) == active.key) {
                    val from = active.row.index
                    val to = active.dropTarget(listState.layoutInfo)?.index
                    if (to != null && to in items.indices && to != from) {
                        val firstVisible = listState.firstVisibleItemIndex
                        if (firstVisible in minOf(from, to)..maxOf(from, to)) {
                            listState.requestScrollToItem(firstVisible, listState.firstVisibleItemScrollOffset)
                        }
                        move(from, to)
                    }
                }
            },
            onDragCancel = { drag = null }
        )
    }
    Box(modifier.then(gesture).clipToBounds()) {
        LazyColumn(
            state = listState,
            userScrollEnabled = activeDrag == null,
            modifier = Modifier.fillMaxWidth().drawWithContent {
                drawContent()
                if (activeDrag == null) return@drawWithContent
                val layout = listState.layoutInfo
                val target = activeDrag.dropTarget(layout)
                if (target != null) {
                    val y = (target.lineY - layout.viewportStartOffset).toFloat().coerceIn(0f, size.height)
                    drawLine(AppColors.TextColor, Offset(0f, y), Offset(size.width, y), 2.dp.toPx())
                }
            }
        ) {
            itemsIndexed(items, key = { _, item -> rowKey(item) }) { index, item ->
                if (activeDrag != null && activeDrag.key == rowKey(item)) {
                    Spacer(Modifier.height(with(density) { activeDrag.row.height.toDp() }))
                } else {
                    rowContent(index, item)
                }
            }
        }
        // The list can dispose the source slot while this preview is still being dragged.
        if (activeDrag != null) {
            val item = items.getOrNull(activeDrag.row.index)
            if (item != null && rowKey(item) == activeDrag.key) {
                Box(Modifier.matchParentSize().clearAndSetSemantics {}) {
                    Column(Modifier.fillMaxWidth().graphicsLayer {
                        val layout = listState.layoutInfo
                        translationY = activeDrag.previewTop(layout.viewportStartOffset, layout.viewportSize.height) -
                            layout.viewportStartOffset
                    }.background(AppColors.BackgroundShaded)) {
                        rowContent(activeDrag.row.index, item)
                    }
                }
            }
        }
    }
}

private suspend fun LazyListState.scrollAtEdges(active: FavoriteListDrag, edgeSize: Float, maxSpeed: Float) {
    var previousFrame = withFrameNanos { it }
    while (true) {
        val frame = withFrameNanos { it }
        val seconds = ((frame - previousFrame) / 1_000_000_000f).coerceAtMost(0.05f)
        previousFrame = frame
        val fraction = favoriteEdgeScrollFraction(active.pointerY, layoutInfo.viewportSize.height, edgeSize)
        val canScroll = when {
            fraction < 0f -> canScrollBackward
            fraction > 0f -> canScrollForward
            else -> false
        }
        if (canScroll) scrollBy(maxSpeed * fraction * seconds)
    }
}
