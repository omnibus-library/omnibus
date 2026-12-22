//  HomePacker.swift
//  Where Home's widgets sit. Each widget keeps the cell its layout gives it; the
//  first-gap rules decide where one with no cell of its own goes, and `pack` only
//  places an old ordered layout and the Starting Set. Pagination cuts the layout's
//  rows into screens; the arrangement decides, from the room a window has, between
//  one scroll and two pages side by side, and turns placements into frames and
//  empty cells. Pure CoreGraphics math, so every rule here is unit-tested without a view.

import CoreGraphics

/// Home's grid is always this many cells wide.
let homeColumns = 3
let homeGutter: CGFloat = Spacing.md
let homeMargin: CGFloat = Spacing.screen

/// Edit mode shows this many empty rows under the last widget, as tall as the tallest widget,
/// so any widget can be dropped below everything.
let homeEditRows = 2

/// The narrowest page Home shows two of: the narrowest iPhone's width, which every widget is laid out to fit.
let homeMinPageWidth: CGFloat = 375
/// The fewest rows a page may hold before Home stays one scroll.
private let homeMinRowsPerPage = 4
private let tallestWidgetRows = WidgetSize.allCases.map(\.rows).max() ?? 1

/// The height Current Read's 3x2 takes: the Continue card, its gap and its page dots.
let heroSlotHeight = ContinueHeroLayout.slotHeight

/// A widget at a cell of the grid; `row` and `column` are zero-based.
struct Placement: Equatable, Sendable {
    var item: HomeItem
    var column: Int
    var row: Int
}

/// One screen's worth of rows and the widgets in them. Widget rows are counted from the page's own top.
struct HomePage: Equatable {
    var placements: [Placement]
    /// How many layout rows the page holds, empty ones included.
    var rows: Int
    /// The layout row the page starts at.
    var firstRow: Int
}

/// How Home lays its widgets out for a window.
enum HomeArrangement: Equatable {
    /// One continuous scroll of square cells `cell` wide, `rows` rows tall, empty ones included.
    case scroll(placements: [Placement], rows: Int, cell: CGFloat)
    /// Pages shown two side by side: even indexes leading, odd indexes trailing, `rowsPerPage` rows tall,
    /// either side of `hinge` where one divides the view.
    case spreads(pages: [HomePage], rowsPerPage: Int, cell: CGFloat, pageWidth: CGFloat, hinge: ClosedRange<CGFloat>?)
}

/// A widget's box on the grid, from the grid's top leading corner.
struct GridCell: Equatable {
    var item: HomeItem
    var frame: CGRect
}

/// A cell of the grid, empty or not, with its box. `row` counts layout rows and `page` says which page it is on.
struct GridSlot: Equatable {
    var column: Int
    var row: Int
    var page: Int
    var frame: CGRect
}

/// One cell of the grid by page, layout row and column, which a set can hold.
struct GridCellKey: Hashable {
    var page: Int
    var row: Int
    var column: Int
}

extension HomeItem {
    /// Current Read at 3x2 is the hero: the Continue card, drawn as tall as it and its dots need.
    var isHero: Bool { kind == .currentRead && size == .threeByTwo }
}

/// The side of a square cell on a page `pageWidth` wide.
func cellSize(pageWidth: CGFloat) -> CGFloat {
    (pageWidth - homeMargin * 2 - homeGutter * CGFloat(homeColumns - 1)) / CGFloat(homeColumns)
}

// MARK: - Gaps

extension Placement {
    fileprivate func overlaps(_ other: Placement) -> Bool {
        column < other.column + other.item.size.columns && other.column < column + item.size.columns
            && row < other.row + other.item.size.rows && other.row < row + item.size.rows
    }

    fileprivate func isClear(of others: [Placement]) -> Bool {
        column >= 0 && row >= 0 && column + item.size.columns <= homeColumns
            && !others.contains(where: { overlaps($0) })
    }
}

/// The rows `placements` cover, counted from row 0.
func usedRows(_ placements: [Placement]) -> Int {
    placements.map { $0.row + $0.item.size.rows }.max() ?? 0
}

/// `placements` row first, then column.
func inReadingOrder(_ placements: [Placement]) -> [Placement] {
    placements.sorted { ($0.row, $0.column) < ($1.row, $1.column) }
}

/// Whether `candidate` fits among `placements`: inside the 3 columns, at row 0 or below, and clear of
/// every other kind. Its own kind's placement doesn't count.
func fits(_ candidate: Placement, among placements: [Placement]) -> Bool {
    candidate.isClear(of: placements.filter { $0.item.kind != candidate.item.kind })
}

/// The first cell in reading order where `item` fits among `placements`, else column 0 of the row
/// under the last row.
func firstGap(for item: HomeItem, among placements: [Placement]) -> Placement {
    let rows = usedRows(placements)
    for row in 0..<rows {
        for column in 0...(homeColumns - item.size.columns) {
            let candidate = Placement(item: item, column: column, row: row)
            if candidate.isClear(of: placements) { return candidate }
        }
    }
    return Placement(item: item, column: 0, row: rows)
}

/// Places each of `items`, in order, at its first gap among those before it.
func pack(_ items: [HomeItem]) -> [Placement] {
    var placed: [Placement] = []
    for item in items { placed.append(firstGap(for: item, among: placed)) }
    return placed
}

/// Where the + outline sits: the first empty cell after the last cell any of `placements` covers, in reading order.
func placeAfter(_ item: HomeItem, in placements: [Placement]) -> Placement {
    let lastRow = usedRows(placements) - 1
    guard lastRow >= 0 else { return Placement(item: item, column: 0, row: 0) }
    let reaching = placements.filter { $0.row <= lastRow && lastRow < $0.row + $0.item.size.rows }
    let lastColumn = reaching.map { $0.column + $0.item.size.columns - 1 }.max() ?? -1
    if lastColumn + 1 < homeColumns { return Placement(item: item, column: lastColumn + 1, row: lastRow) }
    return Placement(item: item, column: 0, row: lastRow + 1)
}

// MARK: - Paging

/// Cuts the layout's rows into pages, in order, giving each page its next row, empty or not. A row
/// where a two-row widget starts, and that would take its page's last row, starts the next page
/// instead, so no widget is cut and the room left at the foot of the closed page is not a cell. An
/// odd number of pages leaves the last one alone on the leading side, so it is split at the row
/// boundary nearest its middle that no widget crosses, the extra row going leading.
func paginate(_ placements: [Placement], rowsPerPage requested: Int, rows: Int) -> [HomePage] {
    let rowsPerPage = max(requested, tallestWidgetRows)
    let tallStarts = Set(placements.filter { $0.item.size.rows > 1 }.map(\.row))
    var starts: [Int] = []
    var taken = rowsPerPage
    for row in 0..<max(rows, 0) {
        if taken == rowsPerPage || (taken == rowsPerPage - 1 && tallStarts.contains(row)) {
            starts.append(row)
            taken = 0
        }
        taken += 1
    }
    let pages = starts.enumerated().map { index, start -> HomePage in
        let end = index + 1 < starts.count ? starts[index + 1] : rows
        let own = placements
            .filter { $0.row >= start && $0.row < end }
            .map { Placement(item: $0.item, column: $0.column, row: $0.row - start) }
        return HomePage(placements: own, rows: end - start, firstRow: start)
    }
    guard pages.count % 2 == 1, let last = pages.last else { return pages }
    return Array(pages.dropLast()) + splitInTwo(last)
}

/// Cuts `placements` into pages over the rows they use.
func paginate(_ placements: [Placement], rowsPerPage requested: Int) -> [HomePage] {
    paginate(placements, rowsPerPage: requested, rows: usedRows(placements))
}

/// Splits `page` at the row boundary nearest its middle that no widget crosses, or keeps it whole when there is none.
private func splitInTwo(_ page: HomePage) -> [HomePage] {
    let middle = Double(page.rows) / 2
    let clean = stride(from: 1, to: page.rows, by: 1).filter { boundary in
        !page.placements.contains { $0.row < boundary && boundary < $0.row + $0.item.size.rows }
    }
    let nearest = clean.min { lhs, rhs in
        let (left, right) = (abs(Double(lhs) - middle), abs(Double(rhs) - middle))
        return left == right ? lhs > rhs : left < right
    }
    guard let boundary = nearest else { return [page] }
    let leading = page.placements.filter { $0.row < boundary }
    let trailing = page.placements.filter { $0.row >= boundary }
        .map { Placement(item: $0.item, column: $0.column, row: $0.row - boundary) }
    return [
        HomePage(placements: leading, rows: boundary, firstRow: page.firstRow),
        HomePage(placements: trailing, rows: page.rows - boundary, firstRow: page.firstRow + boundary),
    ]
}

// MARK: - Arranging

extension HomeArrangement {
    /// Arranges `placements` for a view `size`, which is the space Home has, drawing `rows` rows, which
    /// may run past the last widget's as edit mode's empty rows do. Home is one scroll when a page
    /// would be narrower than a phone or hold fewer than four rows; otherwise two pages side by side,
    /// one each side of `hinge` where one divides the view, their cells growing with the page.
    static func resolve(size: CGSize, hinge: ClosedRange<CGFloat>?, placements: [Placement], rows: Int) -> HomeArrangement {
        // Beside a hinge both pages are as wide as the narrower side, the hinge standing in for their inner margins.
        let pageWidth = hinge.map { min($0.lowerBound, size.width - $0.upperBound) + homeMargin } ?? size.width / 2
        let cell = cellSize(pageWidth: pageWidth)
        guard pageWidth >= homeMinPageWidth else { return scrolled(placements, rows: rows, width: size.width) }
        let rowsPerPage = Int(((size.height + homeGutter) / (cell + homeGutter)).rounded(.down))
        guard rowsPerPage >= homeMinRowsPerPage else { return scrolled(placements, rows: rows, width: size.width) }
        return .spreads(
            pages: paginate(placements, rowsPerPage: rowsPerPage, rows: rows), rowsPerPage: rowsPerPage, cell: cell,
            pageWidth: pageWidth, hinge: hinge)
    }

    /// Arranges `placements` over the rows they use.
    static func resolve(size: CGSize, hinge: ClosedRange<CGFloat>?, placements: [Placement]) -> HomeArrangement {
        resolve(size: size, hinge: hinge, placements: placements, rows: usedRows(placements))
    }

    private static func scrolled(_ placements: [Placement], rows: Int, width: CGFloat) -> HomeArrangement {
        .scroll(placements: placements, rows: rows, cell: cellSize(pageWidth: width))
    }

    private var cell: CGFloat {
        switch self {
        case let .scroll(_, _, cell): cell
        case let .spreads(_, _, cell, _, _): cell
        }
    }

    /// Every page of this arrangement: one run of cells, or pages side by side with the leading pages down the leading half.
    private func frames() -> [PageFrame] {
        switch self {
        case let .scroll(placements, rows, _):
            return [PageFrame(page: 0, firstRow: 0, rows: rows, placements: placements, left: homeMargin, top: 0)]
        case let .spreads(pages, rowsPerPage, cell, pageWidth, hinge):
            var sideTops: [CGFloat] = [0, 0]
            var frames: [PageFrame] = []
            for (index, page) in pages.enumerated() {
                let side = index % 2
                let top = sideTops[side]
                // A page is as tall as its rows, less what its hero gives back, and the room left at a closed page's foot is kept.
                sideTops[side] = top + rowTop(rowsPerPage, among: page.placements, cell: cell)
                frames.append(
                    PageFrame(
                        page: index, firstRow: page.firstRow, rows: page.rows, placements: page.placements,
                        left: columnsStart(side, pageWidth: pageWidth, hinge: hinge), top: top))
            }
            return frames
        }
    }

    /// Every widget's box: one run of cells, or pages side by side with the leading pages down the leading half.
    func cells() -> [GridCell] {
        var boxes: [GridCell] = []
        for frame in frames() {
            for placement in frame.placements {
                boxes.append(
                    gridCell(placement, cell: cell, left: frame.left, top: frame.top, among: frame.placements))
            }
        }
        return boxes
    }

    /// How tall the grid is: as tall as its last row, empty rows included.
    func contentHeight() -> CGFloat {
        var tallest: CGFloat = 0
        for frame in frames() where frame.rows > 0 {
            let bottom = frame.top + rowTop(frame.rows, among: frame.placements, cell: cell) - homeGutter
            tallest = max(tallest, bottom)
        }
        return tallest
    }

    /// Every cell of every row this arrangement shows, widgets' or not, in reading order within each page.
    func slots() -> [GridSlot] {
        var slots: [GridSlot] = []
        for frame in frames() {
            for row in 0..<frame.rows {
                let top = frame.top + rowTop(row, among: frame.placements, cell: cell)
                for column in 0..<homeColumns {
                    let left = frame.left + (cell + homeGutter) * CGFloat(column)
                    slots.append(
                        GridSlot(
                            column: column, row: frame.firstRow + row, page: frame.page,
                            frame: CGRect(x: left, y: top, width: cell, height: cell)))
                }
            }
        }
        return slots
    }

    /// The boxes edit mode draws as dashed slots, one for each run of empty cells within a row. A cell is
    /// empty when no widget, no + outline and no `target` covers it, and the cells of the widget `lifted`
    /// count as empty. The room left at a closed page's foot is not a cell, so it never shows.
    func gapFrames(lifted: HomeWidgetKind? = nil, target: Placement? = nil) -> [CGRect] {
        var boxes: [CGRect] = []
        for page in frames() {
            var taken = Set<GridCellKey>()
            for placement in page.placements where placement.item.kind != lifted {
                taken.formUnion(cellKeys(of: placement, page: page.page, firstRow: 0))
            }
            if let target, target.row >= page.firstRow, target.row + target.item.size.rows <= page.firstRow + page.rows {
                let inPage = Placement(item: target.item, column: target.column, row: target.row - page.firstRow)
                taken.formUnion(cellKeys(of: inPage, page: page.page, firstRow: 0))
            }
            for row in 0..<page.rows {
                let top = page.top + rowTop(row, among: page.placements, cell: cell)
                var column = 0
                while column < homeColumns {
                    if taken.contains(GridCellKey(page: page.page, row: row, column: column)) {
                        column += 1
                        continue
                    }
                    let first = column
                    while column < homeColumns, !taken.contains(GridCellKey(page: page.page, row: row, column: column)) {
                        column += 1
                    }
                    let count = column - first
                    boxes.append(
                        CGRect(
                            x: page.left + (cell + homeGutter) * CGFloat(first), y: top,
                            width: cell * CGFloat(count) + homeGutter * CGFloat(count - 1), height: cell))
                }
            }
        }
        return boxes
    }

    /// The box `target` would take, or nil when its rows aren't all on one page of this arrangement.
    func frame(of target: Placement) -> CGRect? {
        let rows = target.item.size.rows
        guard let page = frames().first(where: { target.row >= $0.firstRow && target.row + rows <= $0.firstRow + $0.rows })
        else { return nil }
        let inPage = Placement(item: target.item, column: target.column, row: target.row - page.firstRow)
        return gridCell(inPage, cell: cell, left: page.left, top: page.top, among: page.placements).frame
    }

    /// The cells the widgets of this arrangement cover, leaving out the kinds in `ignoring`.
    func covered(ignoring kinds: [HomeWidgetKind]) -> Set<GridCellKey> {
        var keys = Set<GridCellKey>()
        for frame in frames() {
            for placement in frame.placements where !kinds.contains(placement.item.kind) {
                keys.formUnion(cellKeys(of: placement, page: frame.page, firstRow: frame.firstRow))
            }
        }
        return keys
    }

    /// Where the grid's first column starts and its last column ends across a view `width` wide, which the top bar lines up with.
    func contentEdges(width: CGFloat) -> (leading: CGFloat, trailing: CGFloat) {
        switch self {
        case .scroll:
            (homeMargin, width - homeMargin)
        case let .spreads(_, _, _, pageWidth, hinge):
            (columnsStart(0, pageWidth: pageWidth, hinge: hinge),
             columnsStart(1, pageWidth: pageWidth, hinge: hinge) + pageWidth - homeMargin * 2)
        }
    }
}

/// The cells `placement` covers, its rows counted from the page's own top and shifted down by `firstRow`.
private func cellKeys(of placement: Placement, page: Int, firstRow: Int) -> [GridCellKey] {
    var keys: [GridCellKey] = []
    for dr in 0..<placement.item.size.rows {
        for dc in 0..<placement.item.size.columns {
            keys.append(GridCellKey(page: page, row: firstRow + placement.row + dr, column: placement.column + dc))
        }
    }
    return keys
}

/// A page as it sits on screen: its rows from `firstRow`, its widgets in the page's own rows, and where its top leading corner is.
private struct PageFrame {
    var page: Int
    var firstRow: Int
    var rows: Int
    var placements: [Placement]
    var left: CGFloat
    var top: CGFloat
}

/// Where a side's first column starts: the leading page's columns end at the hinge, the trailing page's start past it.
private func columnsStart(_ side: Int, pageWidth: CGFloat, hinge: ClosedRange<CGFloat>?) -> CGFloat {
    guard let hinge else { return pageWidth * CGFloat(side) + homeMargin }
    return side == 0 ? hinge.lowerBound - (pageWidth - homeMargin * 2) : hinge.upperBound
}

/// How much shorter than its rows the hero is, which every row below it moves up by.
private func heroSaving(cell: CGFloat) -> CGFloat {
    max(0, cell * 2 + homeGutter - heroSlotHeight)
}

/// Where `row` starts on a page of `cell`-square cells, with the rows below a hero moved up under it.
private func rowTop(_ row: Int, among placements: [Placement], cell: CGFloat) -> CGFloat {
    let heroesAbove = placements.filter { $0.item.isHero && $0.row + $0.item.size.rows <= row }.count
    return (cell + homeGutter) * CGFloat(row) - heroSaving(cell: cell) * CGFloat(heroesAbove)
}

private func gridCell(
    _ placement: Placement, cell: CGFloat, left: CGFloat, top: CGFloat, among placements: [Placement]
) -> GridCell {
    let size = placement.item.size
    let rowsHeight = cell * CGFloat(size.rows) + homeGutter * CGFloat(size.rows - 1)
    return GridCell(
        item: placement.item,
        frame: CGRect(
            x: left + (cell + homeGutter) * CGFloat(placement.column),
            y: top + rowTop(placement.row, among: placements, cell: cell),
            width: cell * CGFloat(size.columns) + homeGutter * CGFloat(size.columns - 1),
            height: placement.item.isHero ? min(heroSlotHeight, rowsHeight) : rowsHeight))
}
