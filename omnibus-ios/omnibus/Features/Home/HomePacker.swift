//  HomePacker.swift
//  Where Home's widgets sit. The packer fits them first-fit onto three
//  columns; pagination cuts that run into screens; the arrangement decides,
//  from the room a window has, between one scroll and two pages side by side,
//  and turns placements into frames. Pure CoreGraphics math, so every rule
//  here is unit-tested without a view.

import CoreGraphics

/// Home's grid is always this many cells wide.
let homeColumns = 3
let homeGutter: CGFloat = Spacing.md
let homeMargin: CGFloat = Spacing.screen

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

/// One screen's worth of widgets. Rows are counted from the page's own top.
struct HomePage: Equatable {
    var placements: [Placement]
    var rows: Int
}

/// How Home lays its widgets out for a window.
enum HomeArrangement: Equatable {
    /// One continuous scroll of square cells `cell` wide.
    case scroll(placements: [Placement], cell: CGFloat)
    /// Pages shown two side by side: even indexes leading, odd indexes trailing, `rowsPerPage` rows tall,
    /// either side of `hinge` where one divides the view.
    case spreads(pages: [HomePage], rowsPerPage: Int, cell: CGFloat, pageWidth: CGFloat, hinge: ClosedRange<CGFloat>?)
}

/// A widget's box on the grid, from the grid's top leading corner.
struct GridCell: Equatable {
    var item: HomeItem
    var frame: CGRect
}

extension HomeItem {
    /// Current Read at 3x2 is the hero: the Continue card, drawn as tall as it and its dots need.
    var isHero: Bool { kind == .currentRead && size == .threeByTwo }
}

/// The side of a square cell on a page `pageWidth` wide.
func cellSize(pageWidth: CGFloat) -> CGFloat {
    (pageWidth - homeMargin * 2 - homeGutter * CGFloat(homeColumns - 1)) / CGFloat(homeColumns)
}

// MARK: - Packing

private struct GridSpot: Hashable {
    var row: Int
    var column: Int
}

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

/// Places `items` as `pack` does, with a barrier every `rowsPerPage` rows: a widget that would cross
/// it starts the next page, and a later, smaller one still fills the gap it left. An odd number of
/// pages leaves the last one alone on the leading side, so it is split at the row boundary nearest
/// its middle that no widget crosses, the extra row going leading.
func paginate(_ items: [HomeItem], rowsPerPage requested: Int) -> [HomePage] {
    let rowsPerPage = max(requested, tallestWidgetRows)
    let placements = packInto(items, rowsPerPage: rowsPerPage)
    let pageCount = (placements.map { $0.row / rowsPerPage }.max() ?? -1) + 1
    let pages = (0..<pageCount).map { index -> HomePage in
        let own = placements
            .filter { $0.row / rowsPerPage == index }
            .map { Placement(item: $0.item, column: $0.column, row: $0.row - index * rowsPerPage) }
        return HomePage(placements: own, rows: index == pageCount - 1 ? usedRows(own) : rowsPerPage)
    }
    guard pages.count % 2 == 1, let last = pages.last else { return pages }
    return Array(pages.dropLast()) + splitInTwo(last)
}

private func packInto(_ items: [HomeItem], rowsPerPage: Int?) -> [Placement] {
    var taken = Set<GridSpot>()
    return items.map { item in
        let spot = firstFreeSpot(for: item.size, taken: taken, rowsPerPage: rowsPerPage)
        taken.formUnion(spots(from: spot, size: item.size))
        return Placement(item: item, column: spot.column, row: spot.row)
    }
}

private func firstFreeSpot(for size: WidgetSize, taken: Set<GridSpot>, rowsPerPage: Int?) -> GridSpot {
    var row = 0
    while true {
        if !crossesBarrier(row: row, size: size, rowsPerPage: rowsPerPage) {
            for column in 0...(homeColumns - size.columns) {
                let spot = GridSpot(row: row, column: column)
                if spots(from: spot, size: size).allSatisfy({ !taken.contains($0) }) { return spot }
            }
        }
        row += 1
    }
}

private func crossesBarrier(row: Int, size: WidgetSize, rowsPerPage: Int?) -> Bool {
    guard let rowsPerPage else { return false }
    return row / rowsPerPage != (row + size.rows - 1) / rowsPerPage
}

private func spots(from spot: GridSpot, size: WidgetSize) -> [GridSpot] {
    (spot.row..<spot.row + size.rows).flatMap { row in
        (spot.column..<spot.column + size.columns).map { GridSpot(row: row, column: $0) }
    }
}

/// The rows `placements` cover, counted from row 0.
func usedRows(_ placements: [Placement]) -> Int {
    placements.map { $0.row + $0.item.size.rows }.max() ?? 0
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
        HomePage(placements: leading, rows: boundary),
        HomePage(placements: trailing, rows: page.rows - boundary),
    ]
}

// MARK: - Arranging

extension HomeArrangement {
    /// Arranges `items` for a view `size`, which is the space Home has. Home is one scroll when a page
    /// would be narrower than a phone or hold fewer than four rows; otherwise two pages side by side,
    /// one each side of `hinge` where one divides the view, their cells growing with the page.
    static func resolve(size: CGSize, hinge: ClosedRange<CGFloat>?, items: [HomeItem]) -> HomeArrangement {
        // Beside a hinge both pages are as wide as the narrower side, the hinge standing in for their inner margins.
        let pageWidth = hinge.map { min($0.lowerBound, size.width - $0.upperBound) + homeMargin } ?? size.width / 2
        let cell = cellSize(pageWidth: pageWidth)
        guard pageWidth >= homeMinPageWidth else { return scrolled(items, width: size.width) }
        let rowsPerPage = Int(((size.height + homeGutter) / (cell + homeGutter)).rounded(.down))
        guard rowsPerPage >= homeMinRowsPerPage else { return scrolled(items, width: size.width) }
        return .spreads(
            pages: paginate(items, rowsPerPage: rowsPerPage), rowsPerPage: rowsPerPage, cell: cell,
            pageWidth: pageWidth, hinge: hinge)
    }

    private static func scrolled(_ items: [HomeItem], width: CGFloat) -> HomeArrangement {
        .scroll(placements: pack(items), cell: cellSize(pageWidth: width))
    }

    /// The same scroll or pages at the same cell size, with `items` packed in place of the ones it holds.
    func rearranged(_ items: [HomeItem]) -> HomeArrangement {
        switch self {
        case let .scroll(_, cell):
            .scroll(placements: pack(items), cell: cell)
        case let .spreads(_, rowsPerPage, cell, pageWidth, hinge):
            .spreads(
                pages: paginate(items, rowsPerPage: rowsPerPage), rowsPerPage: rowsPerPage, cell: cell,
                pageWidth: pageWidth, hinge: hinge)
        }
    }

    /// Every widget's box: one run of cells, or pages side by side with the leading pages down the leading half.
    func cells() -> [GridCell] {
        switch self {
        case let .scroll(placements, cell):
            return placements.map {
                gridCell($0, cell: cell, left: homeMargin, top: 0, among: placements)
            }
        case let .spreads(pages, rowsPerPage, cell, pageWidth, hinge):
            var sideTops: [CGFloat] = [0, 0]
            var boxes: [GridCell] = []
            for (index, page) in pages.enumerated() {
                let side = index % 2
                let top = sideTops[side]
                // A page is as tall as its rows, less what its hero gives back.
                sideTops[side] = top + rowTop(rowsPerPage, among: page.placements, cell: cell)
                let left = columnsStart(side, pageWidth: pageWidth, hinge: hinge)
                boxes += page.placements.map {
                    gridCell($0, cell: cell, left: left, top: top, among: page.placements)
                }
            }
            return boxes
        }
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

    /// The box of each of `items`, in their order, so a position in the list is a position in the layout.
    func frames(for items: [HomeItem]) -> [CGRect] {
        let boxes = cells()
        return items.compactMap { item in boxes.first { $0.item.kind == item.kind }?.frame }
    }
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
