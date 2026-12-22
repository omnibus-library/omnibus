package com.omnibus.omnibus.feature.home

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpRect
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.data.home.HOME_COLUMNS
import com.omnibus.omnibus.data.home.HomeItem
import com.omnibus.omnibus.data.home.Placement
import com.omnibus.omnibus.data.home.WidgetKind
import com.omnibus.omnibus.data.home.WidgetSize
import com.omnibus.omnibus.data.home.usedRows
import com.omnibus.omnibus.ui.theme.Spacing
import kotlin.math.abs

/** The space between cells. */
val HomeGutter: Dp = 12.dp

/** The space between a page's edge and its cells. */
val HomeMargin: Dp = Spacing.screen

/** Edit mode shows this many empty rows under the last widget, as tall as the tallest widget, so any widget can be dropped below everything. */
const val HOME_EDIT_ROWS = 2

/** The fewest rows a page may hold before Home stays one scroll. */
private const val MIN_ROWS_PER_PAGE = 4

/** The narrowest phone the widgets are fitted to, which no page may be narrower than. */
private val MIN_PAGE_WIDTH = 360.dp

private val TALLEST_WIDGET = WidgetSize.entries.maxOf { it.rows }

/**
 * One screen's worth of rows, with the widgets that sit in them.
 *
 * @property placements The page's widgets, with rows counted from the page's own top.
 * @property rows How many layout rows the page holds, empty ones included.
 * @property firstRow The layout row the page starts at.
 */
data class HomePage(val placements: List<Placement>, val rows: Int, val firstRow: Int)

/** How Home lays its widgets out for a window. */
sealed interface HomeArrangement {

    /** One continuous scroll of square cells [cell] wide, [rows] rows tall, empty ones included. */
    data class Scroll(val placements: List<Placement>, val rows: Int, val cell: Dp) : HomeArrangement

    /** Pages shown two side by side: even indexes leading, odd indexes trailing, [rowsPerPage] rows tall. */
    data class Spreads(val pages: List<HomePage>, val rowsPerPage: Int, val cell: Dp) : HomeArrangement
}

/** The side of a square cell on a page [pageWidth] wide. */
fun cellSize(pageWidth: Dp): Dp = (pageWidth - HomeMargin * 2 - HomeGutter * 2) / HOME_COLUMNS

/**
 * Cuts the layout's rows into pages, in order, giving each page its next row, empty or not. A row where a two-row widget
 * starts, and that would take its page's last row, starts the next page instead, so no widget is cut and the room left at
 * the foot of the closed page is not a cell. An odd number of pages leaves the last one alone on the leading side, so it is
 * split at the row boundary nearest its middle that no widget crosses, the extra row going leading.
 *
 * @param placements The widgets, with their cells counted from row 0 of the layout.
 * @param rowsPerPage Rows a page holds, at least as many as the tallest widget.
 * @param rows How many layout rows there are, which may run past the last widget's.
 */
fun paginate(placements: List<Placement>, rowsPerPage: Int, rows: Int = usedRows(placements)): List<HomePage> {
    require(rowsPerPage >= TALLEST_WIDGET) { "A page must hold the tallest widget" }
    val tallStarts = placements.filter { it.item.size.rows > 1 }.map { it.row }.toSet()
    val starts = mutableListOf<Int>()
    var taken = rowsPerPage
    for (row in 0 until rows) {
        if (taken == rowsPerPage || (taken == rowsPerPage - 1 && row in tallStarts)) {
            starts += row
            taken = 0
        }
        taken += 1
    }
    val pages = starts.mapIndexed { index, start ->
        val end = starts.getOrElse(index + 1) { rows }
        val own = placements.filter { it.row in start until end }.map { it.copy(row = it.row - start) }
        HomePage(own, rows = end - start, firstRow = start)
    }
    return if (pages.size % 2 == 1) pages.dropLast(1) + splitInTwo(pages.last()) else pages
}

/**
 * Arranges [placements] for a window [width] by [height], which is the space Home itself has, beside any rail. Home is one scroll
 * when a page would be narrower than the narrowest phone or would hold fewer than four rows; otherwise it is two pages side
 * by side.
 *
 * @param rows How many layout rows to draw, which may run past the last widget's, as edit mode's empty rows do.
 */
fun homeArrangement(width: Dp, height: Dp, placements: List<Placement>, rows: Int = usedRows(placements)): HomeArrangement {
    val pageWidth = width / 2
    val cell = cellSize(pageWidth)
    val rowsPerPage = ((height + HomeGutter) / (cell + HomeGutter)).toInt()
    return if (pageWidth >= MIN_PAGE_WIDTH && rowsPerPage >= MIN_ROWS_PER_PAGE) {
        HomeArrangement.Spreads(paginate(placements, rowsPerPage, rows), rowsPerPage, cell)
    } else {
        HomeArrangement.Scroll(placements, rows, cellSize(width))
    }
}

/** Splits [page] at the row boundary nearest its middle that no widget crosses, or keeps it whole when there is none. */
private fun splitInTwo(page: HomePage): List<HomePage> {
    val boundary = (1 until page.rows)
        .filter { b -> page.placements.none { it.row < b && b < it.row + it.item.size.rows } }
        .minWithOrNull(compareBy({ abs(it - page.rows / 2.0) }, { -it }))
        ?: return listOf(page)
    val (leading, trailing) = page.placements.partition { it.row < boundary }
    return listOf(
        HomePage(leading, rows = boundary, firstRow = page.firstRow),
        HomePage(trailing.map { it.copy(row = it.row - boundary) }, rows = page.rows - boundary, firstRow = page.firstRow + boundary),
    )
}

/** Where the + outline sits: the first empty cell after the last cell any of [placements] covers, in reading order. */
fun placeAfter(item: HomeItem, placements: List<Placement>): Placement {
    val lastRow = usedRows(placements) - 1
    if (lastRow < 0) return Placement(item, column = 0, row = 0)
    val lastColumn = placements.filter { it.row <= lastRow && lastRow < it.row + it.item.size.rows }.maxOf { it.column + it.item.size.columns - 1 }
    return if (lastColumn + 1 < HOME_COLUMNS) Placement(item, lastColumn + 1, lastRow) else Placement(item, column = 0, row = lastRow + 1)
}

/** A widget's box on the grid, in dp from the grid's top leading corner. */
internal data class GridCell(val item: HomeItem, val left: Dp, val top: Dp, val width: Dp, val height: Dp)

/** An empty or taken cell of the grid, with its box. [row] counts layout rows and [page] says which page it is on. */
internal data class GridSlot(val column: Int, val row: Int, val page: Int, val box: DpRect)

/** Current Read at 3×2 is the hero: the Continue card, drawn as tall as its card and dots need, not as two rows. */
internal fun HomeItem.isHero(): Boolean = kind == WidgetKind.CurrentRead && size == WidgetSize.ThreeByTwo

/** The height of the hero's card, which is the Continue card's. */
internal val HeroCardHeight = 176.dp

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

/** A page as it sits on screen: its rows from [firstRow], its widgets in the page's own rows, and where its top leading corner is. */
private class PageFrame(val page: Int, val firstRow: Int, val rows: Int, val placements: List<Placement>, val left: Dp, val top: Dp)

private fun HomeArrangement.cellDp(): Dp = when (this) {
    is HomeArrangement.Scroll -> cell
    is HomeArrangement.Spreads -> cell
}

/** Every page of this arrangement: one run of cells, or pages side by side with the leading pages down the leading half. */
private fun HomeArrangement.frames(): List<PageFrame> = when (this) {
    is HomeArrangement.Scroll -> listOf(PageFrame(page = 0, firstRow = 0, rows = rows, placements = placements, left = HomeMargin, top = 0.dp))

    is HomeArrangement.Spreads -> {
        val pageWidth = cell * HOME_COLUMNS + HomeGutter * (HOME_COLUMNS - 1) + HomeMargin * 2
        val sideTops = mutableMapOf(0 to 0.dp, 1 to 0.dp)
        pages.mapIndexed { index, page ->
            val side = index % 2
            val top = sideTops.getValue(side)
            // A page is as tall as its rows, less what its hero gives back, and the room left at a closed page's foot is kept.
            sideTops[side] = top + rowTops(page.placements, cell)(rowsPerPage)
            PageFrame(index, page.firstRow, page.rows, page.placements, left = pageWidth * side + HomeMargin, top = top)
        }
    }
}

/** Every widget's box for this arrangement. */
internal fun HomeArrangement.cells(): List<GridCell> {
    val cell = cellDp()
    return frames().flatMap { frame ->
        val rowTop = rowTops(frame.placements, cell)
        frame.placements.map { it.cellAt(cell, frame.left, frame.top, rowTop) }
    }
}

/** How tall the grid is: as tall as its last row, empty rows included. */
internal fun HomeArrangement.contentHeight(): Dp {
    val cell = cellDp()
    return frames().maxOfOrNull { frame ->
        if (frame.rows == 0) 0.dp else frame.top + rowTops(frame.placements, cell)(frame.rows) - HomeGutter
    } ?: 0.dp
}

/** Every cell of every row this arrangement shows, widgets' or not, in reading order within each page. */
internal fun HomeArrangement.slots(): List<GridSlot> {
    val cell = cellDp()
    return frames().flatMap { frame ->
        val rowTop = rowTops(frame.placements, cell)
        (0 until frame.rows).flatMap { row ->
            (0 until HOME_COLUMNS).map { column ->
                val left = frame.left + (cell + HomeGutter) * column
                val top = frame.top + rowTop(row)
                GridSlot(column, frame.firstRow + row, frame.page, DpRect(left, top, left + cell, top + cell))
            }
        }
    }
}

/**
 * The boxes edit mode draws as dashed slots, one for each run of empty cells within a row. A cell is empty when no widget,
 * no + outline and no [target] covers it, and the cells of [lifted] count as empty. The room left at a closed page's foot
 * is not a cell, so it never shows.
 */
internal fun HomeArrangement.gapBoxes(lifted: HomeItem? = null, target: Placement? = null): List<DpRect> {
    val cell = cellDp()
    return frames().flatMap { frame ->
        val rowTop = rowTops(frame.placements, cell)
        val taken = frame.placements.filter { it.item != lifted }.flatMap { it.coveredCells() }.toMutableSet()
        val landing = target?.takeIf { it.row >= frame.firstRow && it.row + it.item.size.rows <= frame.firstRow + frame.rows }
        if (landing != null) taken += landing.copy(row = landing.row - frame.firstRow).coveredCells()
        (0 until frame.rows).flatMap { row ->
            emptyRuns(row, taken).map { (first, count) ->
                val left = frame.left + (cell + HomeGutter) * first
                val top = frame.top + rowTop(row)
                DpRect(left, top, left + cell * count + HomeGutter * (count - 1), top + cell)
            }
        }
    }
}

private fun Placement.coveredCells(): List<Pair<Int, Int>> =
    (0 until item.size.rows).flatMap { dr -> (0 until item.size.columns).map { dc -> (row + dr) to (column + dc) } }

/** The runs of columns in [row] that [taken] leaves empty, each as its first column and how many columns it spans. */
private fun emptyRuns(row: Int, taken: Set<Pair<Int, Int>>): List<Pair<Int, Int>> {
    val runs = mutableListOf<Pair<Int, Int>>()
    var column = 0
    while (column < HOME_COLUMNS) {
        if ((row to column) in taken) {
            column += 1
        } else {
            val first = column
            while (column < HOME_COLUMNS && (row to column) !in taken) column += 1
            runs += first to (column - first)
        }
    }
    return runs
}

/** The box [target] would take, or null when its rows aren't all on one page of this arrangement. */
internal fun HomeArrangement.boxOf(target: Placement): DpRect? {
    val cell = cellDp()
    val frame = frames().firstOrNull {
        target.row >= it.firstRow && target.row + target.item.size.rows <= it.firstRow + it.rows
    } ?: return null
    val box = target.copy(row = target.row - frame.firstRow).cellAt(cell, frame.left, frame.top, rowTops(frame.placements, cell))
    return DpRect(box.left, box.top, box.left + box.width, box.top + box.height)
}

/** The cells the widgets of this arrangement cover, as (page, layout row, column), leaving out [ignoring]. */
internal fun HomeArrangement.covered(ignoring: Collection<HomeItem?>): Set<Triple<Int, Int, Int>> =
    frames().flatMap { frame ->
        frame.placements.filter { it.item !in ignoring }.flatMap { placement ->
            (0 until placement.item.size.rows).flatMap { dr ->
                (0 until placement.item.size.columns).map { dc ->
                    Triple(frame.page, frame.firstRow + placement.row + dr, placement.column + dc)
                }
            }
        }
    }.toSet()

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
