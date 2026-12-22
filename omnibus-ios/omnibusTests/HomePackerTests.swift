//  HomePackerTests.swift
//  How Home's widgets are first placed onto three columns, cut into pages, and
//  arranged for the room a window gives them, and which cells the arrangement
//  leaves empty. Mirrors the Android client's HomePackerTest; the A2 comps decide
//  every expected position.

import CoreGraphics
import Testing

@testable import omnibus

private func item(_ kind: HomeWidgetKind, _ size: WidgetSize) -> HomeItem {
    HomeItem(kind: kind, size: size)
}

private func at(_ kind: HomeWidgetKind, _ size: WidgetSize, row: Int, column: Int) -> Placement {
    Placement(item: item(kind, size), column: column, row: row)
}

private func near(_ actual: CGFloat, _ expected: CGFloat) -> Bool {
    abs(actual - expected) < 0.01
}

private func kinds(of page: HomePage) -> [HomeWidgetKind] {
    page.placements.map(\.item.kind)
}

/// The box of each of `items`, in their order, among the boxes `arrangement` draws.
private func frames(_ arrangement: HomeArrangement, for items: [HomeItem]) -> [CGRect] {
    let boxes = arrangement.cells()
    return items.compactMap { item in boxes.first { $0.item.kind == item.kind }?.frame }
}

/// The pages' widgets with their rows counted from the layout's top, as the saved layout has them.
private func layoutRows(_ pages: [HomePage]) -> [Placement] {
    pages.flatMap { page in
        page.placements.map { Placement(item: $0.item, column: $0.column, row: $0.row + page.firstRow) }
    }
}

private extension HomeArrangement {
    var scroll: (placements: [Placement], rows: Int, cell: CGFloat)? {
        guard case let .scroll(placements, rows, cell) = self else { return nil }
        return (placements, rows, cell)
    }

    var spreads: (pages: [HomePage], rowsPerPage: Int, cell: CGFloat, pageWidth: CGFloat, hinge: ClosedRange<CGFloat>?)? {
        guard case let .spreads(pages, rowsPerPage, cell, pageWidth, hinge) = self else { return nil }
        return (pages, rowsPerPage, cell, pageWidth, hinge)
    }
}

private let startingSetItems = [
    item(.currentRead, .threeByTwo),
    item(.clubs, .twoByOne),
    item(.requests, .oneByOne),
    item(.wishlist, .oneByOne),
    item(.stats, .twoByOne),
    item(.shelves, .threeByOne),
]

/// Four rows a page: two full pages, then Series 3x2 and Scanner 1x1 alone on a third.
private let longLayout = [
    item(.currentRead, .threeByTwo),
    item(.clubs, .twoByOne),
    item(.requests, .oneByOne),
    item(.wishlist, .oneByOne),
    item(.stats, .twoByOne),
    item(.shelves, .threeByTwo),
    item(.library, .threeByOne),
    item(.search, .threeByOne),
    item(.series, .threeByTwo),
    item(.scanner, .oneByOne),
]

private let bigPicture = [
    item(.currentRead, .threeByTwo),
    item(.library, .twoByTwo),
    item(.requests, .oneByOne),
    item(.wishlist, .oneByOne),
    item(.stats, .threeByOne),
    item(.series, .threeByTwo),
    item(.shelves, .twoByTwo),
    item(.search, .oneByOne),
    item(.scanner, .oneByOne),
]

/// A layout and where the A2 comps put each of its widgets on three columns.
struct PackedLayout: Sendable {
    let name: String
    let items: [HomeItem]
    let placements: [Placement]
}

private let comps: [PackedLayout] = [
    PackedLayout(
        name: "the Starting Set", items: startingSetItems,
        placements: [
            at(.currentRead, .threeByTwo, row: 0, column: 0),
            at(.clubs, .twoByOne, row: 2, column: 0),
            at(.requests, .oneByOne, row: 2, column: 2),
            at(.wishlist, .oneByOne, row: 3, column: 0),
            at(.stats, .twoByOne, row: 3, column: 1),
            at(.shelves, .threeByOne, row: 4, column: 0),
        ]),
    PackedLayout(
        name: "Club First",
        items: [
            item(.clubs, .twoByOne), item(.currentRead, .threeByTwo), item(.requests, .oneByOne),
            item(.wishlist, .oneByOne), item(.stats, .twoByOne), item(.shelves, .threeByOne),
        ],
        placements: [
            at(.clubs, .twoByOne, row: 0, column: 0),
            at(.currentRead, .threeByTwo, row: 1, column: 0),
            at(.requests, .oneByOne, row: 0, column: 2),
            at(.wishlist, .oneByOne, row: 3, column: 0),
            at(.stats, .twoByOne, row: 3, column: 1),
            at(.shelves, .threeByOne, row: 4, column: 0),
        ]),
    PackedLayout(
        name: "Requests First",
        items: [
            item(.requests, .oneByOne), item(.currentRead, .threeByTwo), item(.clubs, .twoByOne),
            item(.wishlist, .oneByOne), item(.stats, .twoByOne), item(.shelves, .threeByOne),
        ],
        placements: [
            at(.requests, .oneByOne, row: 0, column: 0),
            at(.currentRead, .threeByTwo, row: 1, column: 0),
            at(.clubs, .twoByOne, row: 0, column: 1),
            at(.wishlist, .oneByOne, row: 3, column: 0),
            at(.stats, .twoByOne, row: 3, column: 1),
            at(.shelves, .threeByOne, row: 4, column: 0),
        ]),
    PackedLayout(
        name: "All Small",
        items: HomeWidgetKind.allCases.map { item($0, .oneByOne) },
        placements: HomeWidgetKind.allCases.enumerated().map { index, kind in
            at(kind, .oneByOne, row: index / 3, column: index % 3)
        }),
    PackedLayout(
        name: "Big Picture", items: bigPicture,
        placements: [
            at(.currentRead, .threeByTwo, row: 0, column: 0),
            at(.library, .twoByTwo, row: 2, column: 0),
            at(.requests, .oneByOne, row: 2, column: 2),
            at(.wishlist, .oneByOne, row: 3, column: 2),
            at(.stats, .threeByOne, row: 4, column: 0),
            at(.series, .threeByTwo, row: 5, column: 0),
            at(.shelves, .twoByTwo, row: 7, column: 0),
            at(.search, .oneByOne, row: 7, column: 2),
            at(.scanner, .oneByOne, row: 8, column: 2),
        ]),
]

private let layoutsToCut: [[HomeItem]] = [
    [], startingSetItems, longLayout, bigPicture, comps[3].items,
]

@Suite("Packing Home's widgets on three columns")
struct HomePackingTests {
    @Test("puts each widget at the first free position that fits it", arguments: comps)
    func packsTheA2LayoutsWhereTheCompsPutThem(layout: PackedLayout) {
        #expect(pack(layout.items) == layout.placements, "\(layout.name)")
    }

    @Test("puts a later 1x1 beside an earlier 2x1 and the 3x1 on the next row")
    func aLater1x1BackfillsBesideA2x1() {
        let items = [item(.clubs, .twoByOne), item(.shelves, .threeByOne), item(.wishlist, .oneByOne)]
        #expect(pack(items) == [
            at(.clubs, .twoByOne, row: 0, column: 0),
            at(.shelves, .threeByOne, row: 1, column: 0),
            at(.wishlist, .oneByOne, row: 0, column: 2),
        ])
    }
}

@Suite("Cutting Home into pages")
struct HomePaginationTests {
    @Test("the Starting Set alone on one page splits three rows leading and two trailing")
    func theStartingSetAloneOnOnePageSplitsThreeRowsAndTwo() {
        let pages = paginate(pack(startingSetItems), rowsPerPage: 6)
        #expect(pages.map(kinds(of:)) == [
            [.currentRead, .clubs, .requests],
            [.wishlist, .stats, .shelves],
        ])
        #expect(pages.map(\.rows) == [3, 2])
        #expect(pages[1].placements == [
            at(.wishlist, .oneByOne, row: 0, column: 0),
            at(.stats, .twoByOne, row: 0, column: 1),
            at(.shelves, .threeByOne, row: 1, column: 0),
        ])
    }

    @Test("a layout longer than two pages fills them and splits Series and Scanner")
    func aLongLayoutFillsPagesOneAndTwoThenSplitsSeriesAndScanner() {
        let pages = paginate(pack(longLayout), rowsPerPage: 4)
        #expect(pages.map(\.rows) == [4, 4, 2, 1])
        #expect(pages[2].placements == [at(.series, .threeByTwo, row: 0, column: 0)])
        #expect(pages[3].placements == [at(.scanner, .oneByOne, row: 0, column: 0)])
    }

    @Test("pages are listed in order, the leading screen holding the odd ones")
    func pagesAreListedInOrderLeadingOddTrailingEven() {
        let pages = paginate(pack(longLayout), rowsPerPage: 4)
        #expect(pages.compactMap { kinds(of: $0).first } == [.currentRead, .shelves, .series, .scanner])
    }

    @Test("a 3x2 with one row left starts the next page with its row, and the row it leaves stays empty")
    func a3x2WithOneRowLeftStartsTheNextPageWithItsRowAndTheRowItLeavesStaysEmpty() {
        let items = [
            item(.currentRead, .threeByTwo), item(.clubs, .threeByOne),
            item(.library, .threeByTwo), item(.wishlist, .oneByOne),
        ]
        let pages = paginate(pack(items), rowsPerPage: 4)
        #expect(pages[0].rows == 3)
        #expect(pages[1].firstRow == 3)
        #expect(pages[1].placements == [
            at(.library, .threeByTwo, row: 0, column: 0),
            at(.wishlist, .oneByOne, row: 2, column: 0),
        ])
    }

    @Test("a 3x2 with one row left leaves the 1x1 under it, as the saved layout puts it")
    func a3x2WithOneRowLeftLeavesTheOneByOneUnderIt() {
        let items = [
            item(.currentRead, .threeByTwo), item(.clubs, .threeByOne),
            item(.library, .threeByTwo), item(.wishlist, .oneByOne),
        ]
        #expect(layoutRows(paginate(pack(items), rowsPerPage: 4)) == pack(items))
    }

    @Test("an empty row takes a row of its page")
    func anEmptyRowTakesARowOfItsPage() {
        let placements = [at(.stats, .twoByOne, row: 0, column: 0), at(.currentRead, .threeByTwo, row: 2, column: 0)]
        let pages = paginate(placements, rowsPerPage: 4)
        #expect(pages.map(\.rows) == [2, 2])
        #expect(pages.map(\.firstRow) == [0, 2])
        #expect(pages[1].placements == [at(.currentRead, .threeByTwo, row: 0, column: 0)])
    }

    @Test("rows edit mode adds take rows of the last page")
    func rowsEditModeAddsTakeRowsOfTheLastPage() {
        let pages = paginate(pack([item(.shelves, .threeByOne)]), rowsPerPage: 4, rows: 3)
        #expect(pages.map(\.rows) == [2, 1])
        #expect(pages.map(\.firstRow) == [0, 2])
    }

    @Test("rows edit mode adds start a page of their own when the last page is full")
    func rowsEditModeAddsStartAPageWhenTheLastPageIsFull() {
        let full = pack([
            item(.shelves, .threeByOne), item(.stats, .threeByOne), item(.wishlist, .threeByOne), item(.series, .threeByOne),
        ])
        #expect(paginate(full, rowsPerPage: 4, rows: 6).map(\.rows) == [4, 2])
    }

    @Test("each half of a split last page starts at its own layout row")
    func eachHalfOfASplitLastPageStartsAtItsOwnLayoutRow() {
        #expect(paginate(pack(startingSetItems), rowsPerPage: 6).map(\.firstRow) == [0, 3])
    }

    @Test("a last page of one row stays whole")
    func aOneRowLastPageStaysWhole() {
        #expect(paginate(pack([item(.search, .threeByOne)]), rowsPerPage: 4).map(\.rows) == [1])
    }

    @Test("a last page where a widget crosses every row boundary stays whole")
    func aLastPageWithNoCleanBoundaryStaysWhole() {
        #expect(paginate(pack([item(.series, .threeByTwo)]), rowsPerPage: 4).map(\.rows) == [2])
    }

    @Test("every widget stays whole inside its page and the three columns", arguments: layoutsToCut, [4, 5, 6, 7, 8])
    func everyWidgetStaysWholeInsideItsPageForFourToEightRows(items: [HomeItem], rows: Int) {
        for page in paginate(pack(items), rowsPerPage: rows) {
            for placement in page.placements {
                #expect(placement.row + placement.item.size.rows <= page.rows)
                #expect(placement.column + placement.item.size.columns <= 3)
            }
        }
    }

    @Test("every widget is placed once", arguments: layoutsToCut, [4, 5, 6, 7, 8])
    func everyWidgetIsPlacedOnce(items: [HomeItem], rows: Int) {
        let placed = paginate(pack(items), rowsPerPage: rows).flatMap(\.placements).map(\.item.kind.rawValue)
        #expect(placed.sorted() == items.map(\.kind.rawValue).sorted())
    }
}

@Suite("Arranging Home for a window")
struct HomeArrangementTests {
    @Test("the cell fills the page between its margins and gutters")
    func theCellFillsThePageBetweenMarginsAndGutters() {
        #expect(cellSize(pageWidth: 364) == 100)
    }

    @Test("402pt is one scroll with no page breaks")
    func at402ItIsOneScroll() throws {
        let arrangement = HomeArrangement.resolve(
            size: CGSize(width: 402, height: 800), hinge: nil, placements: pack(startingSetItems))
        let scroll = try #require(arrangement.scroll)
        #expect(scroll.placements == pack(startingSetItems))
        #expect(near(scroll.cell, 112.667))
    }

    @Test("wide but too short for four rows is one scroll")
    func wideButShortIsOneScroll() {
        let arrangement = HomeArrangement.resolve(
            size: CGSize(width: 851, height: 360), hinge: nil, placements: pack(startingSetItems))
        #expect(arrangement.scroll != nil)
    }

    @Test("851pt shows two pages, in order and at their sizes")
    func at851ItShowsTwoPagesInOrderAndSizes() throws {
        let spreads = try #require(
            HomeArrangement.resolve(size: CGSize(width: 851, height: 800), hinge: nil, placements: pack(longLayout)).spreads)
        #expect(spreads.pages.map(\.rows) == [6, 5])
        #expect(spreads.rowsPerPage == 6)
    }

    @Test("keeps each widget's cell when a layout made on a phone is shown open")
    func aPhoneLayoutKeepsEachWidgetsCellWhenShownOpen() throws {
        let spreads = try #require(
            HomeArrangement.resolve(size: CGSize(width: 851, height: 800), hinge: nil, placements: pack(longLayout)).spreads)
        #expect(layoutRows(spreads.pages) == pack(longLayout))
    }

    @Test("closing the phone holds every widget at the same cell as the scroll it becomes")
    func closingThePhoneHoldsEveryWidgetAtTheSameCell() throws {
        let open = try #require(
            HomeArrangement.resolve(size: CGSize(width: 851, height: 800), hinge: nil, placements: pack(longLayout)).spreads)
        let closed = try #require(
            HomeArrangement.resolve(size: CGSize(width: 402, height: 800), hinge: nil, placements: pack(longLayout)).scroll)
        #expect(layoutRows(open.pages) == closed.placements)
    }

    @Test("1024pt grows the cells past the phone's")
    func at1024TheCellsGrow() throws {
        let spreads = try #require(
            HomeArrangement.resolve(size: CGSize(width: 1024, height: 768), hinge: nil, placements: pack(longLayout)).spreads)
        #expect(spreads.cell > cellSize(pageWidth: 402))
        #expect(spreads.pages.flatMap(\.placements).allSatisfy { $0.column + $0.item.size.columns <= 3 })
    }

    @Test("749pt is one scroll and 750pt is two pages, each as wide as the narrowest phone")
    func itIsOneScrollAt749AndTwoPagesAt750() {
        let placements = pack(startingSetItems)
        let narrow = HomeArrangement.resolve(size: CGSize(width: 749, height: 951), hinge: nil, placements: placements)
        let wide = HomeArrangement.resolve(size: CGSize(width: 750, height: 951), hinge: nil, placements: placements)
        #expect(narrow.scroll != nil)
        #expect(wide.spreads?.pageWidth == 375)
    }

    @Test("three rows a page is one scroll and four is two pages")
    func itIsOneScrollAtThreeRowsAndTwoPagesAtFour() {
        let placements = pack(startingSetItems)
        let three = HomeArrangement.resolve(size: CGSize(width: 851, height: 500), hinge: nil, placements: placements)
        let four = HomeArrangement.resolve(size: CGSize(width: 851, height: 540), hinge: nil, placements: placements)
        #expect(three.scroll != nil)
        #expect(four.spreads?.rowsPerPage == 4)
    }

    @Test("a hinge keeps a page to each side, standing in for their inner margins")
    func aHingeKeepsAPageToEachSide() throws {
        let arrangement = HomeArrangement.resolve(
            size: CGSize(width: 800, height: 800), hinge: 380...420, placements: pack(startingSetItems))
        let spreads = try #require(arrangement.spreads)
        #expect(spreads.pageWidth == 400)
        let boxes = frames(arrangement, for: startingSetItems)
        // Current Read leads the leading page; Wishlist leads the trailing one, past the hinge.
        #expect(near(boxes[0].minX, 20))
        #expect(near(boxes[0].maxX, 380))
        #expect(near(boxes[3].minX, 420))
    }

    /// An iPhone Duo opened flat, as the simulator measures it: Home 867 by 635 beside the side bar,
    /// and the hinge 455.5 to 495.5 across it.
    @Test("an open iPhone Duo puts three rows of the Starting Set on its leading screen and two on its trailing one")
    func anOpenDuoSharesTheStartingSetOutThreeAndTwo() throws {
        let arrangement = HomeArrangement.resolve(
            size: CGSize(width: 867, height: 635), hinge: 455.5...495.5, placements: pack(startingSetItems))
        let spreads = try #require(arrangement.spreads)
        #expect(spreads.rowsPerPage == 5)
        #expect(spreads.pages.map(kinds(of:)) == [
            [.currentRead, .clubs, .requests],
            [.wishlist, .stats, .shelves],
        ])
        let boxes = frames(arrangement, for: startingSetItems)
        #expect(boxes.allSatisfy { $0.maxX < 455.51 || $0.minX > 495.49 })
        #expect(near(boxes[0].maxX, 455.5))
        #expect(near(boxes[3].minX, 495.5))
        let edges = arrangement.contentEdges(width: 867)
        #expect(near(edges.leading, boxes[0].minX))
        #expect(near(edges.trailing, 847))
    }
}

@Suite("The cells an arrangement shows")
struct HomeSlotTests {
    private let phone = CGSize(width: 402, height: 800)

    @Test("one scroll lists every cell of every row, empty ones too, in reading order")
    func aScrollListsEveryCellOfEveryRow() {
        let scroll = HomeArrangement.resolve(size: phone, hinge: nil, placements: gapsPlacements)
        let expected = (0..<6).flatMap { row in (0..<3).map { [$0, row] } }
        #expect(scroll.slots().map { [$0.column, $0.row] } == expected)
    }

    @Test("one scroll lists the rows edit mode adds under the last widget")
    func aScrollListsTheRowsEditModeAdds() {
        let scroll = HomeArrangement.resolve(size: phone, hinge: nil, placements: gapsPlacements, rows: 8)
        #expect(scroll.slots().map(\.row).max() == 7)
    }

    @Test("each cell tops at its row, with the rows under the hero moved up beneath it")
    func eachCellTopsAtItsRowWithTheRowsUnderTheHeroMovedUp() throws {
        let slots = HomeArrangement.resolve(size: phone, hinge: nil, placements: pack(startingSetItems)).slots()
        let third = try #require(slots.first { $0.row == 2 && $0.column == 0 })
        #expect(near(third.frame.minY, 191 + 12))
    }

    @Test("pages count each cell's row in layout rows and name its page")
    func pagesCountRowsInLayoutRowsAndNameThePage() throws {
        let arrangement = HomeArrangement.resolve(
            size: CGSize(width: 851, height: 800), hinge: nil, placements: pack(longLayout))
        let spreads = try #require(arrangement.spreads)
        let onSecondPage = arrangement.slots().filter { $0.page == 1 }
        #expect(onSecondPage.map(\.row).min() == spreads.pages[1].firstRow)
        #expect(onSecondPage.map(\.row).max() == spreads.pages[1].firstRow + spreads.pages[1].rows - 1)
    }

    @Test("takes the box a widget would fill at a cell, across its columns")
    func aTargetTakesTheBoxItWouldFill() throws {
        let scroll = HomeArrangement.resolve(size: phone, hinge: nil, placements: gapsPlacements, rows: 8)
        let slots = scroll.slots()
        let target = Placement(item: item(.stats, .twoByOne), column: 1, row: 6)
        let box = try #require(scroll.frame(of: target))
        let first = try #require(slots.first { $0.column == 1 && $0.row == 6 })
        let last = try #require(slots.first { $0.column == 2 && $0.row == 6 })
        #expect(near(box.minX, first.frame.minX))
        #expect(near(box.minY, first.frame.minY))
        #expect(near(box.maxX, last.frame.maxX))
    }

    @Test("takes no box for a widget whose rows run past the last")
    func aTargetPastTheLastRowTakesNoBox() {
        let scroll = HomeArrangement.resolve(size: phone, hinge: nil, placements: gapsPlacements, rows: 8)
        #expect(scroll.frame(of: Placement(item: item(.series, .threeByTwo), column: 0, row: 7)) == nil)
    }

    @Test("the grid is as tall as its last row, empty rows included")
    func theGridIsAsTallAsItsLastRow() throws {
        let scroll = HomeArrangement.resolve(size: phone, hinge: nil, placements: gapsPlacements, rows: 8)
        let last = try #require(scroll.slots().last)
        #expect(near(scroll.contentHeight(), last.frame.maxY))
    }

    @Test("the grid is as tall as the hero when the layout ends with it")
    func theGridIsAsTallAsTheHeroWhenTheLayoutEndsWithIt() {
        let scroll = HomeArrangement.resolve(
            size: phone, hinge: nil, placements: pack([item(.currentRead, .threeByTwo)]))
        #expect(near(scroll.contentHeight(), 191))
    }

    @Test("the grid has no height with no rows")
    func theGridHasNoHeightWithNoRows() {
        #expect(HomeArrangement.resolve(size: phone, hinge: nil, placements: []).contentHeight() == 0)
    }
}

@Suite("The empty cells edit mode draws")
struct HomeGapTests {
    private let phone = CGSize(width: 402, height: 800)

    /// The box from the slot at (`first`, `row`) to the one at (`last`, `row`).
    private func box(_ arrangement: HomeArrangement, _ first: Int, _ last: Int, row: Int) throws -> CGRect {
        let slots = arrangement.slots().filter { $0.row == row }
        let start = try #require(slots.first { $0.column == first })
        let end = try #require(slots.first { $0.column == last })
        return start.frame.union(end.frame)
    }

    private func isNear(_ actual: CGRect, _ expected: CGRect) -> Bool {
        near(actual.minX, expected.minX) && near(actual.minY, expected.minY)
            && near(actual.maxX, expected.maxX) && near(actual.maxY, expected.maxY)
    }

    @Test("each run of empty cells in a row is one slot")
    func eachRunOfEmptyCellsInARowIsOneSlot() throws {
        let scroll = HomeArrangement.resolve(size: phone, hinge: nil, placements: gapsPlacements)
        let gaps = scroll.gapFrames()
        let beside = try box(scroll, 2, 2, row: 1)
        let between = try box(scroll, 1, 1, row: 2)
        let emptyRow = try box(scroll, 0, 2, row: 3)
        #expect(gaps.count == 3)
        #expect(isNear(gaps[0], beside))
        #expect(isNear(gaps[1], between))
        #expect(isNear(gaps[2], emptyRow))
    }

    @Test("while a widget is lifted, its cells are slots and the drop target's are not")
    func whileAWidgetIsLiftedItsCellsAreSlotsAndTheTargetsAreNot() throws {
        let scroll = HomeArrangement.resolve(size: phone, hinge: nil, placements: gapsBeforePlacements)
        let target = Placement(item: item(.library, .oneByOne), column: 0, row: 2)
        let gaps = scroll.gapFrames(lifted: .library, target: target)
        let beside = try box(scroll, 2, 2, row: 1)
        let liftedCell = try box(scroll, 1, 1, row: 2)
        let emptyRow = try box(scroll, 0, 2, row: 3)
        #expect(gaps.count == 3)
        #expect(isNear(gaps[0], beside))
        #expect(isNear(gaps[1], liftedCell))
        #expect(isNear(gaps[2], emptyRow))
    }

    @Test("the + outline's cell is not a slot")
    func theOutlinesCellIsNotASlot() throws {
        let outline = item(.scanner, .oneByOne)
        let placements = gapsPlacements + [placeAfter(outline, in: gapsPlacements)]
        let scroll = HomeArrangement.resolve(size: phone, hinge: nil, placements: placements, rows: 8)
        let outlineRowTop = try box(scroll, 0, 0, row: 6).minY
        let inTheOutlinesRow = scroll.gapFrames().filter { near($0.minY, outlineRowTop) }
        let besideTheOutline = try box(scroll, 1, 2, row: 6)
        #expect(inTheOutlinesRow.count == 1)
        #expect(isNear(try #require(inTheOutlinesRow.first), besideTheOutline))
    }

    @Test("the rows edit mode adds are slots")
    func theRowsEditModeAddsAreSlots() throws {
        let scroll = HomeArrangement.resolve(size: phone, hinge: nil, placements: gapsPlacements, rows: 8)
        let gaps = scroll.gapFrames()
        let firstAdded = try box(scroll, 0, 2, row: 6)
        let secondAdded = try box(scroll, 0, 2, row: 7)
        #expect(isNear(gaps[gaps.count - 2], firstAdded))
        #expect(isNear(gaps[gaps.count - 1], secondAdded))
    }

    @Test("a page's room left by a pushed widget is not a slot")
    func aPagesRoomLeftByAPushedWidgetIsNotASlot() throws {
        let pushed = pack([
            item(.currentRead, .threeByTwo), item(.clubs, .threeByOne),
            item(.library, .threeByTwo), item(.wishlist, .oneByOne),
        ])
        let spreads = HomeArrangement.resolve(
            size: CGSize(width: 851, height: 560), hinge: nil, placements: pushed)
        let gaps = spreads.gapFrames()
        let besideWishlist = try box(spreads, 1, 2, row: 5)
        #expect(gaps.count == 1)
        #expect(isNear(try #require(gaps.first), besideWishlist))
    }
}

@Suite("Where the + outline sits")
struct HomeOutlineTests {
    private let outline = item(.scanner, .oneByOne)

    @Test("is beside the last widget when its row has room")
    func isBesideTheLastWidgetWhenItsRowHasRoom() {
        #expect(
            placeAfter(outline, in: [at(.clubs, .twoByOne, row: 0, column: 0)])
                == Placement(item: outline, column: 2, row: 0))
    }

    @Test("is at the start of the next row when the last widget's row is full")
    func isAtTheStartOfTheNextRowWhenTheRowIsFull() {
        #expect(placeAfter(outline, in: pack(startingSetItems)) == Placement(item: outline, column: 0, row: 5))
    }

    @Test("is under a last widget that is two rows tall, which covers its row to the last column")
    func isUnderALastWidgetThatIsTwoRowsTall() {
        #expect(placeAfter(outline, in: gapsPlacements) == Placement(item: outline, column: 0, row: 6))
    }

    @Test("is the first cell on an empty Home")
    func isTheFirstCellOnAnEmptyHome() {
        #expect(placeAfter(outline, in: []) == Placement(item: outline, column: 0, row: 0))
    }
}

@Suite("The hero's slot")
struct HomeHeroSlotTests {
    private let phone = CGSize(width: 402, height: 800)

    @Test("the hero is as tall as its card and dots, and the next row starts under it")
    func theHeroIsAsTallAsItsCardAndDots() {
        let boxes = frames(
            HomeArrangement.resolve(size: phone, hinge: nil, placements: pack(startingSetItems)), for: startingSetItems)
        // 176pt card + 10pt gap + 5pt dots.
        #expect(near(boxes[0].height, 191))
        #expect(near(boxes[1].minY, 191 + 12))
    }

    @Test("a Current Read of any other size is as tall as its rows")
    func anotherCurrentReadSizeIsAsTallAsItsRows() {
        let items = [item(.currentRead, .twoByTwo), item(.clubs, .oneByOne)]
        let boxes = frames(HomeArrangement.resolve(size: phone, hinge: nil, placements: pack(items)), for: items)
        #expect(near(boxes[0].height, 237.333))
    }

    @Test("the hero moves the rows under it up on two pages too")
    func theHeroMovesRowsUpOnTwoPagesToo() {
        let boxes = frames(
            HomeArrangement.resolve(
                size: CGSize(width: 851, height: 800), hinge: nil, placements: pack(startingSetItems)),
            for: startingSetItems)
        #expect(near(boxes[0].height, 191))
        #expect(near(boxes[1].minY, 191 + 12))
    }
}
