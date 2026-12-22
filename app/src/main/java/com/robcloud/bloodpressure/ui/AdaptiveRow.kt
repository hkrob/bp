package com.robcloud.bloodpressure.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A row whose children share the full width by [weights] (one per child), like a Row with weighted
 * children, except that no child is squeezed below what its content needs: with large text, or on
 * a narrow phone, the ones that don't fit move to the next line.
 */
@Composable
fun AdaptiveRow(
    weights: List<Float>,
    modifier: Modifier = Modifier,
    spacing: Dp = 8.dp,
    content: @Composable () -> Unit
) {
    Layout(content, modifier) { measurables, constraints ->
        val gap = spacing.roundToPx()
        val needed = measurables.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        val lines = adaptiveLines(needed, weights, gap, constraints.maxWidth)
        var index = 0
        val placed = lines.map { line ->
            line.map { width -> measurables[index++].measure(Constraints(minWidth = width, maxWidth = width)) }
        }
        val heights = placed.map { line -> line.maxOf { it.height } }
        layout(constraints.maxWidth, heights.sum() + gap * (lines.size - 1).coerceAtLeast(0)) {
            var y = 0
            placed.forEachIndexed { row, line ->
                var x = 0
                line.forEach { child ->
                    child.placeRelative(x, y + (heights[row] - child.height) / 2)
                    x += child.width + gap
                }
                y += heights[row] + gap
            }
        }
    }
}

/**
 * The width of each child, line by line. One line split purely by [weights] when that gives every
 * child what it needs; otherwise as many as fit per line, sharing out what is left over.
 */
internal fun adaptiveLines(needed: List<Int>, weights: List<Float>, gap: Int, max: Int): List<List<Int>> {
    if (needed.isEmpty()) return emptyList()
    val shared = (max - gap * (needed.size - 1)).coerceAtLeast(0)
    val byWeight = weights.map { (shared * it / weights.sum()).toInt() }
    if (needed.indices.all { needed[it] <= byWeight[it] }) return listOf(byWeight)

    val lines = mutableListOf(mutableListOf<Int>())
    var used = 0
    for (i in needed.indices) {
        val extra = needed[i] + if (lines.last().isEmpty()) 0 else gap
        if (lines.last().isNotEmpty() && used + extra > max) {
            lines += mutableListOf(i)
            used = needed[i]
        } else {
            lines.last() += i
            used += extra
        }
    }
    return lines.map { line ->
        val spare = (max - gap * (line.size - 1) - line.sumOf { needed[it] }).coerceAtLeast(0)
        val total = line.sumOf { weights[it].toDouble() }
        line.map { (needed[it] + (spare * weights[it] / total).toInt()).coerceAtMost(max) }
    }
}
