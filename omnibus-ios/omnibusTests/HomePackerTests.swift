//  HomePackerTests.swift
//  How Home's widgets are packed onto three columns, cut into pages, and
//  arranged for the room a window gives them. Mirrors the Android client's
//  HomePackerTest; the A2 comps decide every expected position.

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

private extension HomeArrangement {
    var scroll: (placements: [Placement], cell: CGFloat)? {
        guard case let .scroll(placements, cell) = self else { return nil }
        return (placements, cell)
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
        let pages = paginate(startingSetItems, rowsPerPage: 6)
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
        let pages = paginate(longLayout, rowsPerPage: 4)
        #expect(pages.map(\.rows) == [4, 4, 2, 1])
        #expect(pages[2].placements == [at(.series, .threeByTwo, row: 0, column: 0)])
        #expect(pages[3].placements == [at(.scanner, .oneByOne, row: 0, column: 0)])
    }

    @Test("pages are listed in order, the leading screen holding the odd ones")
    func pagesAreListedInOrderLeadingOddTrailingEven() {
        let pages = paginate(longLayout, rowsPerPage: 4)
        #expect(pages.compactMap { kinds(of: $0).first } == [.currentRead, .shelves, .series, .scanner])
    }

    @Test("a 3x2 with one row left starts the next page and a later 1x1 fills the row")
    func a3x2WithOneRowLeftStartsTheNextPageAndA1x1FillsTheRow() {
        let items = [
            item(.currentRead, .threeByTwo), item(.clubs, .threeByOne),
            item(.library, .threeByTwo), item(.wishlist, .oneByOne),
        ]
        let pages = paginate(items, rowsPerPage: 4)
        #expect(pages[0].placements.last == at(.wishlist, .oneByOne, row: 3, column: 0))
        #expect(pages[1].placements == [at(.library, .threeByTwo, row: 0, column: 0)])
    }

    @Test("a last page of one row stays whole")
    func aOneRowLastPageStaysWhole() {
        #expect(paginate([item(.search, .threeByOne)], rowsPerPage: 4).map(\.rows) == [1])
    }

    @Test("a last page where a widget crosses every row boundary stays whole")
    func aLastPageWithNoCleanBoundaryStaysWhole() {
        #expect(paginate([item(.series, .threeByTwo)], rowsPerPage: 4).map(\.rows) == [2])
    }

    @Test("every widget stays whole inside its page and the three columns", arguments: layoutsToCut, [4, 5, 6, 7, 8])
    func everyWidgetStaysWholeInsideItsPageForFourToEightRows(items: [HomeItem], rows: Int) {
        for page in paginate(items, rowsPerPage: rows) {
            for placement in page.placements {
                #expect(placement.row + placement.item.size.rows <= page.rows)
                #expect(placement.column + placement.item.size.columns <= 3)
            }
        }
    }

    @Test("every widget is placed once", arguments: layoutsToCut, [4, 5, 6, 7, 8])
    func everyWidgetIsPlacedOnce(items: [HomeItem], rows: Int) {
        let placed = paginate(items, rowsPerPage: rows).flatMap(\.placements).map(\.item.kind.rawValue)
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
            size: CGSize(width: 402, height: 800), hinge: nil, items: startingSetItems)
        let scroll = try #require(arrangement.scroll)
        #expect(scroll.placements == pack(startingSetItems))
        #expect(near(scroll.cell, 112.667))
    }

    @Test("wide but too short for four rows is one scroll")
    func wideButShortIsOneScroll() {
        let arrangement = HomeArrangement.resolve(
            size: CGSize(width: 851, height: 360), hinge: nil, items: startingSetItems)
        #expect(arrangement.scroll != nil)
    }

    @Test("851pt shows two pages, in order and at their sizes")
    func at851ItShowsTwoPagesInOrderAndSizes() throws {
        let spreads = try #require(
            HomeArrangement.resolve(size: CGSize(width: 851, height: 800), hinge: nil, items: longLayout).spreads)
        #expect(spreads.pages.map(\.rows) == [6, 5])
        #expect(spreads.pages.flatMap(\.placements).map(\.item) == longLayout)
        #expect(spreads.rowsPerPage == 6)
    }

    @Test("1024pt grows the cells past the phone's")
    func at1024TheCellsGrow() throws {
        let spreads = try #require(
            HomeArrangement.resolve(size: CGSize(width: 1024, height: 768), hinge: nil, items: longLayout).spreads)
        #expect(spreads.cell > cellSize(pageWidth: 402))
        #expect(spreads.pages.flatMap(\.placements).allSatisfy { $0.column + $0.item.size.columns <= 3 })
    }

    @Test("749pt is one scroll and 750pt is two pages, each as wide as the narrowest phone")
    func itIsOneScrollAt749AndTwoPagesAt750() {
        let narrow = HomeArrangement.resolve(size: CGSize(width: 749, height: 951), hinge: nil, items: startingSetItems)
        let wide = HomeArrangement.resolve(size: CGSize(width: 750, height: 951), hinge: nil, items: startingSetItems)
        #expect(narrow.scroll != nil)
        #expect(wide.spreads?.pageWidth == 375)
    }

    @Test("three rows a page is one scroll and four is two pages")
    func itIsOneScrollAtThreeRowsAndTwoPagesAtFour() {
        let three = HomeArrangement.resolve(size: CGSize(width: 851, height: 500), hinge: nil, items: startingSetItems)
        let four = HomeArrangement.resolve(size: CGSize(width: 851, height: 540), hinge: nil, items: startingSetItems)
        #expect(three.scroll != nil)
        #expect(four.spreads?.rowsPerPage == 4)
    }

    @Test("a hinge keeps a page to each side, standing in for their inner margins")
    func aHingeKeepsAPageToEachSide() throws {
        let arrangement = HomeArrangement.resolve(
            size: CGSize(width: 800, height: 800), hinge: 380...420, items: startingSetItems)
        let spreads = try #require(arrangement.spreads)
        #expect(spreads.pageWidth == 400)
        let frames = arrangement.frames(for: startingSetItems)
        // Current Read leads the leading page; Wishlist leads the trailing one, past the hinge.
        #expect(near(frames[0].minX, 20))
        #expect(near(frames[0].maxX, 380))
        #expect(near(frames[3].minX, 420))
    }

    /// An iPhone Duo opened flat, as the simulator measures it: Home 867 by 635 beside the side bar,
    /// and the hinge 455.5 to 495.5 across it.
    @Test("an open iPhone Duo puts three rows of the Starting Set on its leading screen and two on its trailing one")
    func anOpenDuoSharesTheStartingSetOutThreeAndTwo() throws {
        let arrangement = HomeArrangement.resolve(
            size: CGSize(width: 867, height: 635), hinge: 455.5...495.5, items: startingSetItems)
        let spreads = try #require(arrangement.spreads)
        #expect(spreads.rowsPerPage == 5)
        #expect(spreads.pages.map(kinds(of:)) == [
            [.currentRead, .clubs, .requests],
            [.wishlist, .stats, .shelves],
        ])
        let frames = arrangement.frames(for: startingSetItems)
        #expect(frames.allSatisfy { $0.maxX < 455.51 || $0.minX > 495.49 })
        #expect(near(frames[0].maxX, 455.5))
        #expect(near(frames[3].minX, 495.5))
        let edges = arrangement.contentEdges(width: 867)
        #expect(near(edges.leading, frames[0].minX))
        #expect(near(edges.trailing, 847))
    }
}

@Suite("The hero's slot")
struct HomeHeroSlotTests {
    private let phone = CGSize(width: 402, height: 800)

    @Test("the hero is as tall as its card and dots, and the next row starts under it")
    func theHeroIsAsTallAsItsCardAndDots() {
        let frames = HomeArrangement.resolve(size: phone, hinge: nil, items: startingSetItems)
            .frames(for: startingSetItems)
        // 176pt card + 10pt gap + 5pt dots.
        #expect(near(frames[0].height, 191))
        #expect(near(frames[1].minY, 191 + 12))
    }

    @Test("a Current Read of any other size is as tall as its rows")
    func anotherCurrentReadSizeIsAsTallAsItsRows() {
        let items = [item(.currentRead, .twoByTwo), item(.clubs, .oneByOne)]
        let frames = HomeArrangement.resolve(size: phone, hinge: nil, items: items).frames(for: items)
        #expect(near(frames[0].height, 237.333))
    }

    @Test("the hero moves the rows under it up on two pages too")
    func theHeroMovesRowsUpOnTwoPagesToo() {
        let frames = HomeArrangement
            .resolve(size: CGSize(width: 851, height: 800), hinge: nil, items: startingSetItems)
            .frames(for: startingSetItems)
        #expect(near(frames[0].height, 191))
        #expect(near(frames[1].minY, 191 + 12))
    }
}
