package app.journal.ui.components

import androidx.compose.foundation.ScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.v2.ScrollbarAdapter
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlin.math.floor

@Composable
actual fun DesktopScrollbar(
    scrollState: LazyListState,
    modifier: Modifier,
) {
    val adapter = remember(scrollState) { StableScrollbarAdapter(scrollState) }
    Box(modifier = modifier) {
        VerticalScrollbar(
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            adapter = adapter,
            style = ScrollbarStyle(
                minimalHeight = 24.dp,
                thickness = 6.dp,
                shape = RoundedCornerShape(3.dp),
                hoverDurationMillis = 300,
                unhoverColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                hoverColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
            )
        )
    }
}

/**
 * Lazy-list scrollbar measured in whole items instead of measured pixels.
 *
 * The stock adapter sizes the thumb from the height of the rows it has measured, so a
 * list whose cards differ in height resized the bar step by step and it jumped instead
 * of sliding. Item counts are known before the rows are, so this thumb keeps one length
 * while it moves. The visible count is the largest seen for the current item count,
 * which stops the one-item wobble at the viewport edge.
 */
internal class StableScrollbarAdapter(private val state: LazyListState) : ScrollbarAdapter {

    private var countedTotal = -1
    private var countedVisible = 1

    override val contentSize: Double
        get() = state.layoutInfo.totalItemsCount.toDouble().coerceAtLeast(1.0)

    override val viewportSize: Double
        get() {
            val info = state.layoutInfo
            if (info.totalItemsCount != countedTotal) {
                countedTotal = info.totalItemsCount
                countedVisible = info.visibleItemsInfo.size
            } else {
                countedVisible = maxOf(countedVisible, info.visibleItemsInfo.size)
            }
            return countedVisible.coerceAtLeast(1).toDouble()
        }

    override val scrollOffset: Double
        get() {
            val first = state.layoutInfo.visibleItemsInfo.firstOrNull()
                ?: return state.firstVisibleItemIndex.toDouble()
            val rowSize = first.size.coerceAtLeast(1)
            return state.firstVisibleItemIndex + state.firstVisibleItemScrollOffset.toDouble() / rowSize
        }

    override suspend fun scrollTo(scrollOffset: Double) {
        val total = state.layoutInfo.totalItemsCount
        if (total <= 0) return
        val index = floor(scrollOffset).toInt().coerceIn(0, total - 1)
        val fraction = (scrollOffset - index).coerceIn(0.0, 1.0)
        val rowSize = state.layoutInfo.visibleItemsInfo.firstOrNull()?.size ?: 0
        state.scrollToItem(index, (fraction * rowSize).toInt())
    }
}
