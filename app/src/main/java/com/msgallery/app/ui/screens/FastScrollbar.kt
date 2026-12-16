package com.msgallery.app.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * A thin bar on the right edge with a dot showing where you are in the list.
 * It appears while scrolling and fades out when idle. Drag the dot (or the bar) to jump
 * through thousands of photos quickly; a bubble shows the date you are passing.
 * Place it inside a Box that also holds the grid, aligned to the end.
 */
@Composable
fun FastScrollbar(
    state: LazyGridState,
    entryCount: Int,
    labelAt: (Int) -> String,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    var dragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var dragLabel by remember { mutableStateOf("") }
    var heightPx by remember { mutableIntStateOf(0) }
    var visible by remember { mutableStateOf(false) }

    val scrolling = state.isScrollInProgress
    LaunchedEffect(scrolling, dragging) {
        if (scrolling || dragging) {
            visible = true
        } else {
            delay(1500)
            visible = false
        }
    }
    val alpha by animateFloatAsState(if (visible) 1f else 0f, label = "scrollbarAlpha")

    // Not worth showing for short lists.
    if (entryCount < 40) return

    val thumbPx = with(density) { 16.dp.toPx() }
    val travel = (heightPx - thumbPx).coerceAtLeast(1f)
    val visibleCount = state.layoutInfo.visibleItemsInfo.size.coerceAtLeast(1)
    val maxFirst = (entryCount - visibleCount).coerceAtLeast(1)
    val scrollFraction = (state.firstVisibleItemIndex.toFloat() / maxFirst).coerceIn(0f, 1f)
    val fraction = if (dragging) dragFraction else scrollFraction
    val thumbY = travel * fraction

    val jumpAction: (Float) -> Unit = { y ->
        val f = ((y - thumbPx / 2f) / travel).coerceIn(0f, 1f)
        dragFraction = f
        val index = (f * maxFirst).roundToInt().coerceIn(0, entryCount - 1)
        dragLabel = labelAt(index)
        scope.launch { state.scrollToItem(index) }
    }
    val jumpTo by rememberUpdatedState(jumpAction)

    Box(
        modifier
            .fillMaxHeight()
            .width(40.dp)
            .onSizeChanged { heightPx = it.height }
            .alpha(alpha)
            .then(
                // Only grab touches while the bar is showing, so taps on the photos stay untouched.
                if (visible) {
                    Modifier.pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragStart = { offset -> dragging = true; jumpTo(offset.y) },
                            onDragEnd = { dragging = false },
                            onDragCancel = { dragging = false },
                            onVerticalDrag = { change, _ ->
                                change.consume()
                                jumpTo(change.position.y)
                            },
                        )
                    }
                } else Modifier
            )
    ) {
        // thin track
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 7.dp)
                .width(3.dp)
                .fillMaxHeight()
                .padding(vertical = 8.dp)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.25f), RoundedCornerShape(2.dp))
        )
        // the dot
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .offset { IntOffset(0, thumbY.roundToInt()) }
                .padding(end = 1.dp)
                .size(16.dp)
                .background(MaterialTheme.colorScheme.primary, CircleShape)
        )
        // date bubble while dragging
        if (dragging && dragLabel.isNotEmpty()) {
            Surface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset { IntOffset(with(density) { -48.dp.roundToPx() }, thumbY.roundToInt()) },
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                shadowElevation = 4.dp,
            ) {
                Text(
                    dragLabel,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
            }
        }
    }
}
