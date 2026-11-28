package app.journal.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.v2.ScrollbarAdapter
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The reported bug: the scroll thumb changed length while scrolling a card list.
 * A list of mixed-height rows is the case the estimate-based stock adapter handled worst.
 */
@OptIn(ExperimentalTestApi::class)
class ScrollbarStabilityTest {

    @Test
    fun theThumbKeepsOneLengthWhileScrollingRowsOfDifferentHeights() = runComposeUiTest {
        val state = LazyListState()
        lateinit var stable: StableScrollbarAdapter
        lateinit var stock: ScrollbarAdapter
        setContent {
            MaterialTheme {
                stable = remember(state) { StableScrollbarAdapter(state) }
                stock = rememberScrollbarAdapter(state)
                LazyColumn(state = state, modifier = Modifier.height(300.dp)) {
                    // Rows grow down the list, so the visible average height changes with every step.
                    items(80) { index ->
                        Box(Modifier.fillMaxWidth().height((24 + index * 3).dp))
                    }
                }
            }
        }
        waitForIdle()

        val stableLengths = mutableListOf<Double>()
        val stockLengths = mutableListOf<Double>()
        for (position in 0..75 step 5) {
            state.requestScrollToItem(position)
            waitForIdle()
            stableLengths += stable.viewportSize / stable.contentSize
            stockLengths += stock.viewportSize / stock.contentSize
        }
        println(
            "PROBE thumb fraction spread: stable ${stableLengths.max() - stableLengths.min()}, " +
                "stock ${stockLengths.max() - stockLengths.min()}",
        )

        assertEquals(
            0.0,
            stableLengths.max() - stableLengths.min(),
            0.0001,
            "the thumb must keep its length while scrolling: $stableLengths",
        )
        stockLengths.first().let { assertTrue(it in 0.01..0.99, "thumb must be a fraction of the track, got $it") }
    }
}
