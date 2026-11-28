package app.journal.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private object LabelSlot
private object OptionsSlot

/**
 * A settings row of one label and its options: side by side while both fit, options on
 * their own line when the pane is too narrow.
 *
 * A plain Row squeezes the last chip instead, and a chip with no room stacks its label
 * one letter per line ("Vignette" became "Vi g n et te"). Here the options keep the
 * width they ask for and the row grows taller instead. [alignOptionsToEnd] pushes the
 * options to the right edge while they share the line, the way a SpaceBetween row reads.
 */
@Composable
fun LabeledOptionsRow(
    label: String,
    modifier: Modifier = Modifier,
    labelStyle: TextStyle = MaterialTheme.typography.bodySmall,
    gap: Dp = 8.dp,
    alignOptionsToEnd: Boolean = false,
    options: @Composable () -> Unit,
) {
    val gapPx = with(LocalDensity.current) { gap.roundToPx() }
    SubcomposeLayout(modifier.fillMaxWidth()) { constraints ->
        val bounded = constraints.hasBoundedWidth
        val available = if (bounded) constraints.maxWidth else Int.MAX_VALUE
        val labelPlaceable = subcompose(LabelSlot) {
            Text(
                text = label,
                style = labelStyle,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
            )
        }.first().measure(Constraints(maxWidth = available))
        val optionsPlaceable = subcompose(OptionsSlot) { options() }
            .first().measure(Constraints(maxWidth = available))

        val oneLine = labelPlaceable.width + gapPx + optionsPlaceable.width <= available
        val width = if (bounded) available else labelPlaceable.width + gapPx + optionsPlaceable.width
        if (oneLine) {
            val height = maxOf(labelPlaceable.height, optionsPlaceable.height)
            layout(width, height) {
                labelPlaceable.placeRelative(0, (height - labelPlaceable.height) / 2)
                val x = if (alignOptionsToEnd) {
                    width - optionsPlaceable.width
                } else {
                    labelPlaceable.width + gapPx
                }
                optionsPlaceable.placeRelative(x, (height - optionsPlaceable.height) / 2)
            }
        } else {
            val height = labelPlaceable.height + gapPx + optionsPlaceable.height
            layout(width, height) {
                labelPlaceable.placeRelative(0, 0)
                optionsPlaceable.placeRelative(0, labelPlaceable.height + gapPx)
            }
        }
    }
}

/** Options that wrap whole chips: rows of chips never squeeze a label into a letter stack. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WrapChips(
    modifier: Modifier = Modifier,
    content: @Composable FlowRowScope.() -> Unit,
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        content = content,
    )
}

/** One option chip with a single-line label, so it can never stack its letters. */
@Composable
fun OptionChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = {
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                softWrap = false,
            )
        },
        modifier = modifier,
    )
}
