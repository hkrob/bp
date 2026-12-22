package com.robcloud.bloodpressure.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

/**
 * Equal-width single-choice segmented control.
 *
 * Replaces Material3's `SingleChoiceSegmentedButtonRow`, which cannot be made to fill a given
 * width: its own modifier chain ends with `width(IntrinsicSize.Min)`, applied *inside* whatever
 * the caller passes, so it always sizes to `itemCount × widest label`. On a narrow screen that
 * overflows — the longest option wraps onto two lines and grows while the others stay narrow —
 * and it only looks correct when the container happens to be wide (e.g. landscape). Adding
 * `Modifier.weight(1f)` to the buttons does nothing, because `SegmentedButton` already applies
 * `weight(1f)` internally.
 *
 * A plain Row with `weight(1f)` per cell is equal-width by construction at any container width,
 * font scale or orientation; a label too long for its cell ellipsizes instead of wrapping.
 *
 * With the system text size turned up, cut-off labels ("Qua…") would hit exactly the people who need
 * to read them, so then the options become separate chips that wrap onto as many lines as it takes.
 */
@Composable
fun <T> EqualWidthSegmentedRow(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    textStyle: TextStyle = MaterialTheme.typography.labelMedium
) {
    val corner = RoundedCornerShape(20.dp)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val chips = density.fontScale > 1f && remember(options, textStyle, density, maxWidth) {
            // Every cell is given room for the check, so choosing another option never changes the layout.
            val room = with(density) { (maxWidth / options.size - CELL_PADDING * 2 - CHECK_SIZE - CHECK_GAP).toPx() }
            options.any { measurer.measure(label(it), textStyle, maxLines = 1).size.width > room }
        }
        if (chips) {
            FlowRow(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                options.forEach { option ->
                    SegmentCell(
                        label(option), option == selected, corner, textStyle,
                        Modifier.heightIn(min = 48.dp).padding(horizontal = 8.dp),
                        onClick = { onSelect(option) }
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth().height(40.dp).selectableGroup(),
                // Pull cells together by one pixel so adjacent borders render as a single shared line.
                horizontalArrangement = Arrangement.spacedBy((-1).dp)
            ) {
                options.forEachIndexed { index, option ->
                    val end = CornerSize(20.dp)
                    val square = CornerSize(0.dp)
                    val first = index == 0
                    val last = index == options.lastIndex
                    val isSelected = option == selected
                    SegmentCell(
                        label(option), isSelected,
                        RoundedCornerShape(
                            topStart = if (first) end else square,
                            topEnd = if (last) end else square,
                            bottomEnd = if (last) end else square,
                            bottomStart = if (first) end else square
                        ),
                        textStyle,
                        Modifier.fillMaxHeight(),
                        onClick = { onSelect(option) },
                        // Keep the selected cell's border above its neighbours' shared edges.
                        outer = Modifier.weight(1f).zIndex(if (isSelected) 1f else 0f)
                    )
                }
            }
        }
    }
}

private val CELL_PADDING = 4.dp
private val CHECK_SIZE = 14.dp
private val CHECK_GAP = 3.dp

/** [outer] applies outside the cell's border and [inner] inside it. */
@Composable
private fun SegmentCell(
    text: String,
    isSelected: Boolean,
    shape: Shape,
    textStyle: TextStyle,
    inner: Modifier,
    onClick: () -> Unit,
    outer: Modifier = Modifier
) {
    val content = if (isSelected) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Row(
        modifier = outer
            .clip(shape)
            .background(if (isSelected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .border(1.dp, MaterialTheme.colorScheme.outline, shape)
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick)
            .then(inner)
            .padding(horizontal = CELL_PADDING),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isSelected) {
            Icon(
                Icons.Filled.Check,
                contentDescription = null,
                modifier = Modifier.size(CHECK_SIZE),
                tint = content
            )
            Spacer(Modifier.width(CHECK_GAP))
        }
        Text(
            text = text,
            style = textStyle,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            color = content
        )
    }
}
