package app.journal.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.runComposeUiTest
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * The reported break: chips squeezed into a letter stack ("Vi g n et te") when the pane
 * was narrow. Options now keep their width; the row grows a line instead of crushing them.
 */
@OptIn(ExperimentalTestApi::class)
class LabeledOptionsRowTest {

    private val options = listOf("compact", "comfortable", "spacious")

    private fun ComposeUiTest.showRow(width: Dp) {
        setContent {
            MaterialTheme {
                Box(Modifier.width(width)) {
                    LabeledOptionsRow(label = "Density:") {
                        WrapChips {
                            options.forEach { text ->
                                OptionChip(text = text, selected = text == "comfortable", onClick = {})
                            }
                        }
                    }
                }
            }
        }
        waitForIdle()
    }

    @Test
    fun aWideRowKeepsTheOptionsOnTheLabelLine() = runComposeUiTest {
        showRow(640.dp)
        val label = onNodeWithText("Density:").getUnclippedBoundsInRoot()
        val chip = onNodeWithText("compact").getUnclippedBoundsInRoot()
        assertTrue(chip.top < label.bottom, "narrow chip should share the line: chip $chip, label $label")
    }

    @Test
    fun aNarrowRowDropsTheOptionsToTheirOwnLine() = runComposeUiTest {
        showRow(220.dp)
        val label = onNodeWithText("Density:").getUnclippedBoundsInRoot()
        val chip = onNodeWithText("compact").getUnclippedBoundsInRoot()
        assertTrue(chip.top >= label.bottom, "options must start below the label: chip $chip, label $label")
    }

    @Test
    fun aNarrowRowNeverStacksAChipLabel() = runComposeUiTest {
        showRow(220.dp)
        options.forEach { text ->
            val bounds = onNodeWithText(text).getUnclippedBoundsInRoot()
            val height = bounds.bottom - bounds.top
            assertTrue(height <= 44.dp, "$text wrapped to $height, expected one line at most 44.dp")
        }
    }
}
