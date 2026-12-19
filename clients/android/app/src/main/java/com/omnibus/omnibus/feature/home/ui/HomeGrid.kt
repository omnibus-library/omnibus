package com.omnibus.omnibus.feature.home.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.feature.home.HOME_COLUMNS
import com.omnibus.omnibus.feature.home.HomeArrangement
import com.omnibus.omnibus.feature.home.HomeGutter
import com.omnibus.omnibus.feature.home.HomeMargin
import com.omnibus.omnibus.feature.home.Placement

/** A widget's box on the grid, measured from the grid's top leading corner. */
private data class GridCell(val item: HomeItem, val left: Dp, val top: Dp, val width: Dp, val height: Dp)

/**
 * Home's widgets laid out as [arrangement] says: one run of square cells, or pages side by side with the leading
 * pages stacked down the leading half and the trailing pages down the trailing half. It is as tall as its content and
 * holds no scroll of its own, so the caller scrolls it and both halves move together.
 *
 * @param content Draws one widget. The grid gives it exactly the size of its cells.
 */
@Composable
internal fun HomeGrid(
    arrangement: HomeArrangement,
    modifier: Modifier = Modifier,
    content: @Composable (HomeItem) -> Unit,
) {
    val cells = remember(arrangement) { arrangement.cells() }
    val height = remember(cells) { cells.maxOfOrNull { it.top + it.height } ?: 0.dp }
    Layout(
        content = { cells.forEach { cell -> key(cell.item.kind) { Box { content(cell.item) } } } },
        modifier = modifier,
    ) { measurables, constraints ->
        val placeables = measurables.mapIndexed { index, measurable ->
            val cell = cells[index]
            measurable.measure(Constraints.fixed(cell.width.roundToPx(), cell.height.roundToPx()))
        }
        layout(constraints.maxWidth, height.roundToPx()) {
            placeables.forEachIndexed { index, placeable ->
                placeable.place(cells[index].left.roundToPx(), cells[index].top.roundToPx())
            }
        }
    }
}

private fun HomeArrangement.cells(): List<GridCell> = when (this) {
    is HomeArrangement.Scroll -> placements.map { it.cellAt(cell, left = HomeMargin, top = 0.dp) }

    is HomeArrangement.Spreads -> {
        val pageWidth = cell * HOME_COLUMNS + HomeGutter * (HOME_COLUMNS - 1) + HomeMargin * 2
        pages.flatMapIndexed { index, page ->
            val left = pageWidth * (index % 2) + HomeMargin
            val top = (cell + HomeGutter) * (rowsPerPage * (index / 2))
            page.placements.map { it.cellAt(cell, left, top) }
        }
    }
}

private fun Placement.cellAt(cell: Dp, left: Dp, top: Dp): GridCell {
    val size = item.size
    return GridCell(
        item = item,
        left = left + (cell + HomeGutter) * column,
        top = top + (cell + HomeGutter) * row,
        width = cell * size.columns + HomeGutter * (size.columns - 1),
        height = cell * size.rows + HomeGutter * (size.rows - 1),
    )
}
