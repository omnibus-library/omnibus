package com.omnibus.omnibus.feature.home

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.feature.shell.RailBreakpoint
import com.omnibus.omnibus.ui.theme.Spacing
import kotlin.math.abs

/** Home's grid is always this many cells wide. */
const val HOME_COLUMNS = 3

/** The space between cells. */
val HomeGutter: Dp = 12.dp

/** The space between a page's edge and its cells. */
val HomeMargin: Dp = Spacing.screen

/** The fewest rows a page may hold before Home stays one scroll. */
private const val MIN_ROWS_PER_PAGE = 4

private val TALLEST_WIDGET = WidgetSize.entries.maxOf { it.rows }

/** A widget at a cell of the grid. [row] and [column] are zero-based. */
data class Placement(val item: HomeItem, val column: Int, val row: Int)

/** One screen's worth of widgets, with [rows] the page is tall. Rows are counted from the page's own top. */
data class HomePage(val placements: List<Placement>, val rows: Int)

/** How Home lays its widgets out for a window. */
sealed interface HomeArrangement {

    /** One continuous scroll of square cells [cell] wide. */
    data class Scroll(val placements: List<Placement>, val cell: Dp) : HomeArrangement

    /** Pages shown two side by side: even indexes leading, odd indexes trailing, [rowsPerPage] rows tall. */
    data class Spreads(val pages: List<HomePage>, val rowsPerPage: Int, val cell: Dp) : HomeArrangement
}

/** The side of a square cell on a page [pageWidth] wide. */
fun cellSize(pageWidth: Dp): Dp = (pageWidth - HomeMargin * 2 - HomeGutter * 2) / HOME_COLUMNS

/** Places each of [items], in order, at the first free position that fits it, scanning rows top to bottom. */
fun pack(items: List<HomeItem>): List<Placement> = packInto(items, rowsPerPage = null)

/**
 * Places [items] as [pack] does, but with a barrier every [rowsPerPage] rows: a widget that would cross it starts the next
 * page, and a later, smaller one still fills the gap it left. An odd number of pages leaves the last one alone on the leading
 * side, so it is split at the row boundary nearest its middle that no widget crosses, the extra row going leading.
 *
 * @param rowsPerPage Rows a page holds, at least as many as the tallest widget.
 */
fun paginate(items: List<HomeItem>, rowsPerPage: Int): List<HomePage> {
    val placements = packInto(items, rowsPerPage)
    val pageCount = placements.maxOfOrNull { it.row / rowsPerPage + 1 } ?: 0
    val pages = List(pageCount) { index ->
        val own = placements.filter { it.row / rowsPerPage == index }.map { it.copy(row = it.row - index * rowsPerPage) }
        HomePage(own, rows = if (index == pageCount - 1) own.usedRows() else rowsPerPage)
    }
    return if (pages.size % 2 == 1) pages.dropLast(1) + splitInTwo(pages.last()) else pages
}

/**
 * Arranges [items] for a window [width] by [height], which is the space Home itself has, beside any rail. Home is one scroll
 * under [RailBreakpoint] and when a page would hold fewer than four rows; otherwise it is two pages side by side.
 */
fun homeArrangement(width: Dp, height: Dp, items: List<HomeItem>): HomeArrangement {
    val pageWidth = width / 2
    val cell = cellSize(pageWidth)
    val rowsPerPage = ((height + HomeGutter) / (cell + HomeGutter)).toInt()
    return if (width >= RailBreakpoint && rowsPerPage >= MIN_ROWS_PER_PAGE) {
        HomeArrangement.Spreads(paginate(items, rowsPerPage), rowsPerPage, cell)
    } else {
        HomeArrangement.Scroll(pack(items), cellSize(width))
    }
}

private fun packInto(items: List<HomeItem>, rowsPerPage: Int?): List<Placement> {
    require(rowsPerPage == null || rowsPerPage >= TALLEST_WIDGET) { "A page must hold the tallest widget" }
    val taken = mutableSetOf<Pair<Int, Int>>()
    return items.map { item ->
        val size = item.size
        val spot = generateSequence(0) { it + 1 }
            .flatMap { row -> (0..HOME_COLUMNS - size.columns).map { column -> row to column } }
            .first { (row, column) ->
                val crossesBarrier = rowsPerPage != null && row / rowsPerPage != (row + size.rows - 1) / rowsPerPage
                !crossesBarrier && cells(row, column, size.rows, size.columns).none { it in taken }
            }
        taken += cells(spot.first, spot.second, size.rows, size.columns)
        Placement(item, column = spot.second, row = spot.first)
    }
}

private fun cells(row: Int, column: Int, rows: Int, columns: Int): List<Pair<Int, Int>> =
    (row until row + rows).flatMap { r -> (column until column + columns).map { c -> r to c } }

private fun List<Placement>.usedRows(): Int = maxOfOrNull { it.row + it.item.size.rows } ?: 0

/** Splits [page] at the row boundary nearest its middle that no widget crosses, or keeps it whole when there is none. */
private fun splitInTwo(page: HomePage): List<HomePage> {
    val boundary = (1 until page.rows)
        .filter { b -> page.placements.none { it.row < b && b < it.row + it.item.size.rows } }
        .minWithOrNull(compareBy({ abs(it - page.rows / 2.0) }, { -it }))
        ?: return listOf(page)
    val (leading, trailing) = page.placements.partition { it.row < boundary }
    return listOf(
        HomePage(leading, rows = boundary),
        HomePage(trailing.map { it.copy(row = it.row - boundary) }, rows = page.rows - boundary),
    )
}

/** A widget's box on the grid, in dp from the grid's top leading corner. */
internal data class GridCell(val item: HomeItem, val left: Dp, val top: Dp, val width: Dp, val height: Dp)

/** Current Read at 3×2 is the hero: the Continue card, drawn as tall as its card and dots need, not as two rows. */
internal fun HomeItem.isHero(): Boolean = kind == WidgetKind.CurrentRead && size == WidgetSize.ThreeByTwo

/** The height of the hero's card, which is the Continue card's. */
internal val HeroCardHeight = 176.dp

/** The corner radius of the hero's card, which is the Continue card's. */
internal val HeroCardRadius = 14.dp

/** The height the hero takes: its card, the gap and the page dots. */
private val HeroSlotHeight = 192.dp

/** How much shorter than its rows the hero is, which every row below it moves up by. */
private fun Dp.heroSaving(): Dp = (this * 2 + HomeGutter - HeroSlotHeight).coerceAtLeast(0.dp)

/** Where each row of [placements] starts on a page of [cell]-square cells, with the rows below a hero moved up under it. */
private fun rowTops(placements: List<Placement>, cell: Dp): (Int) -> Dp {
    val saving = cell.heroSaving()
    val belowHeroes = placements.filter { it.item.isHero() }.map { it.row + it.item.size.rows }
    return { row -> (cell + HomeGutter) * row - saving * belowHeroes.count { it <= row } }
}

/** Every widget's box for this arrangement: one run of cells, or pages side by side with the leading pages down the leading half. */
internal fun HomeArrangement.cells(): List<GridCell> = when (this) {
    is HomeArrangement.Scroll -> placements.map { it.cellAt(cell, left = HomeMargin, top = 0.dp, rowTops(placements, cell)) }

    is HomeArrangement.Spreads -> {
        val pageWidth = cell * HOME_COLUMNS + HomeGutter * (HOME_COLUMNS - 1) + HomeMargin * 2
        val sideTops = mutableMapOf(0 to 0.dp, 1 to 0.dp)
        pages.flatMapIndexed { index, page ->
            val side = index % 2
            val top = sideTops.getValue(side)
            // A page is as tall as its rows, less what its hero gives back.
            sideTops[side] = top + rowTops(page.placements, cell)(rowsPerPage)
            page.placements.map { it.cellAt(cell, pageWidth * side + HomeMargin, top, rowTops(page.placements, cell)) }
        }
    }
}

private fun Placement.cellAt(cell: Dp, left: Dp, top: Dp, rowTop: (Int) -> Dp): GridCell {
    val size = item.size
    return GridCell(
        item = item,
        left = left + (cell + HomeGutter) * column,
        top = top + rowTop(row),
        width = cell * size.columns + HomeGutter * (size.columns - 1),
        height = if (item.isHero()) minOf(HeroSlotHeight, cell * size.rows + HomeGutter * (size.rows - 1)) else cell * size.rows + HomeGutter * (size.rows - 1),
    )
}

/**
 * The box of each of [items], in their order, so a position in the list is a position in the layout. [density] turns dp into
 * pixels, and is 1 for dp.
 */
internal fun HomeArrangement.itemRects(items: List<HomeItem>, density: Float = 1f): List<Rect> {
    val cells = cells()
    return items.mapNotNull { item ->
        cells.firstOrNull { it.item == item }?.let {
            Rect(it.left.value * density, it.top.value * density, (it.left + it.width).value * density, (it.top + it.height).value * density)
        }
    }
}
