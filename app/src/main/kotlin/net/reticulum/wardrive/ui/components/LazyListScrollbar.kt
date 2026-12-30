package net.reticulum.wardrive.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * A scrollbar for a [LazyListState]: a thumb on the right edge that shows how far into the list you are.
 * It appears while the list scrolls (or while it is being dragged) and fades out when idle. Dragging
 * anywhere in the 28 dp strip along the right edge jumps through the list, which is what makes a
 * 500-row log usable. Lay it over the list in a [Box], aligned to the end.
 */
@Composable
fun LazyListScrollbar(
    state: LazyListState,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }
    val active = state.isScrollInProgress || dragging
    // Bright while scrolling or dragged, and faintly visible at rest, so it is always clear that the list
    // continues (a thumb that vanished a second after scrolling was too easy to miss). When the whole
    // list fits on screen no thumb is drawn at all.
    val alpha by animateFloatAsState(
        targetValue = if (active) 0.9f else RESTING_ALPHA,
        animationSpec = tween(durationMillis = if (active) 120 else 500, delayMillis = if (active) 0 else 700),
        label = "scrollbar-alpha",
    )

    Box(
        modifier = modifier
            .fillMaxHeight()
            .width(28.dp)
            .pointerInput(state) {
                detectVerticalDragGestures(
                    onDragStart = { dragging = true },
                    onDragEnd = { dragging = false },
                    onDragCancel = { dragging = false },
                ) { change, _ ->
                    change.consume()
                    val index = ScrollbarMath.indexForDrag(change.position.y / size.height, state.layoutInfo.totalItemsCount)
                    scope.launch { state.scrollToItem(index) }
                }
            },
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val info = state.layoutInfo
            val visibleItems = info.visibleItemsInfo
            if (visibleItems.isEmpty()) return@Canvas
            val thumb = ScrollbarMath.thumb(
                totalItems = info.totalItemsCount,
                firstVisibleIndex = state.firstVisibleItemIndex,
                firstVisibleOffsetPx = state.firstVisibleItemScrollOffset,
                avgItemSizePx = visibleItems.map { it.size }.average().toFloat(),
                viewportPx = (info.viewportEndOffset - info.viewportStartOffset).toFloat(),
            ) ?: return@Canvas
            val widthPx = THUMB_WIDTH.toPx()
            drawRoundRect(
                color = color.copy(alpha = alpha),
                topLeft = Offset(size.width - widthPx - EDGE_INSET.toPx(), thumb.offsetFraction * size.height),
                size = Size(widthPx, thumb.sizeFraction * size.height),
                cornerRadius = CornerRadius(widthPx / 2f),
            )
        }
    }
}

private const val RESTING_ALPHA = 0.35f
private val THUMB_WIDTH = 6.dp

// Keeps the thumb clear of the screen edge (rounded corners, edge-to-edge insets, bezels).
private val EDGE_INSET = 10.dp
