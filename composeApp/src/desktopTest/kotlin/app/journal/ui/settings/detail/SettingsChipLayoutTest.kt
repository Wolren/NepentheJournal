package app.journal.ui.settings.detail

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.dp
import app.journal.ui.theme.PharmacologyChart
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * A narrow settings pane must wrap whole chips, never squeeze a label into a
 * vertical stack. The reported break read "Actio n" and "4 P D S P", one letter
 * per line, so each chip is pinned to a single-line height here.
 */
@OptIn(ExperimentalTestApi::class)
class SettingsChipLayoutTest {

    private val oneLine = 44.dp

    @Test
    fun chartChipsKeepTheirLabelOnOneLineInANarrowPane() = runComposeUiTest {
        // The label "Receptor chart" takes about 110 dp of a phone-width row.
        setContent {
            MaterialTheme {
                Box(Modifier.width(220.dp)) {
                    PharmacologyChartChips(selected = PharmacologyChart.GROUPED, onSelect = {})
                }
            }
        }
        waitForIdle()
        listOf("binding", "potency", "action").forEach { chart ->
            assertOneLine("pharma-chart-$chart")
        }
    }

    @Test
    fun sourceChipsKeepTheirLabelOnOneLineInANarrowPane() = runComposeUiTest {
        setContent {
            MaterialTheme {
                Box(Modifier.width(320.dp)) {
                    SourcePriorityChips(
                        order = listOf("IUPHAR", "ChEMBL", "BindingDB", "PDSP"),
                        onPromote = {},
                    )
                }
            }
        }
        waitForIdle()
        listOf("IUPHAR", "ChEMBL", "BindingDB", "PDSP").forEach { source ->
            assertOneLine("pharma-source-$source")
        }
    }

    /** A wrapped label stacks letters, which makes the chip several lines tall. */
    private fun ComposeUiTest.assertOneLine(tag: String) {
        val bounds = onNodeWithTag(tag).getUnclippedBoundsInRoot()
        val height = bounds.bottom - bounds.top
        assertTrue(height <= oneLine, "$tag wrapped to $height, expected one line at most $oneLine")
    }
}
