//  HomeEditingTests.swift
//  The edits Home's edit mode makes to a layout, and where a drag lands.
//  Mirrors the Android client's HomeEditorTest one for one.

import CoreGraphics
import Testing

@testable import omnibus

private let allAvailable = AvailabilityContext(clubsDisabled: false, bookRequests: true, hasCamera: true)
private let clubsOff = AvailabilityContext(clubsDisabled: true, bookRequests: true, hasCamera: true)

private func item(
    _ kind: HomeWidgetKind, _ size: WidgetSize = .oneByOne, options: [String: String] = [:]
) -> HomeItem {
    HomeItem(kind: kind, size: size, options: options)
}

private func at(_ kind: HomeWidgetKind, _ size: WidgetSize, _ column: Int, _ row: Int) -> Placement {
    Placement(item: item(kind, size), column: column, row: row)
}

private func layout(
    _ items: HomeItem..., seen: Set<HomeWidgetKind> = [], lastSizes: [HomeWidgetKind: WidgetSize] = [:]
) -> HomeLayout {
    HomeLayout(placements: pack(items), seen: seen, lastSizes: lastSizes)
}

private func kinds(_ layout: HomeLayout) -> [HomeWidgetKind] {
    layout.items.map(\.kind)
}

private func without(_ kind: HomeWidgetKind, in layout: HomeLayout) -> [Placement] {
    layout.placements.filter { $0.item.kind != kind }
}

/// `placements` on a phone with the rows edit mode adds, which is what a drag runs over.
private func phone(_ placements: [Placement], plus extra: [Placement] = []) -> HomeArrangement {
    HomeArrangement.resolve(
        size: CGSize(width: 402, height: 800), hinge: nil, placements: placements + extra,
        rows: usedRows(placements) + homeEditRows)
}

/// Where the cell at `column` and `row` starts, in the points a drag reports, so a test names a cell instead of a point.
private func topLeft(of column: Int, _ row: Int, in arrangement: HomeArrangement) throws -> CGPoint {
    let slot = try #require(arrangement.slots().first { $0.column == column && $0.row == row })
    return slot.frame.origin
}

@Suite("Removing a widget")
struct HomeRemoveTests {
    @Test("takes it off Home and remembers the size it had")
    func removeTakesItOffAndRemembersItsSize() {
        let before = layout(item(.clubs, .twoByOne), item(.stats, .twoByOne), item(.shelves))
        let after = before.remove(.stats, context: allAvailable)
        #expect(kinds(after) == [.clubs, .shelves])
        #expect(after.lastSizes == [.stats: .twoByOne])
    }

    @Test("leaves its cells empty and moves nothing else")
    func removeLeavesItsCellsEmptyAndMovesNothingElse() {
        let before = homeLayout(of: gapsPlacements)
        #expect(before.remove(.stats, context: allAvailable).placements == without(.stats, in: before))
    }

    @Test("doesn't move a widget shown at its first gap into the cells that were freed")
    func removeDoesNotMoveAWidgetShownAtItsFirstGapIntoTheFreedCells() {
        let before = homeLayout(of: [
            at(.requests, .oneByOne, 0, 0), at(.shelves, .threeByOne, 0, 1), at(.clubs, .twoByOne, 0, 0),
        ])
        let after = before.remove(.requests, context: allAvailable)
        #expect(visiblePlacements(after, context: allAvailable) == [
            at(.clubs, .twoByOne, 1, 0), at(.shelves, .threeByOne, 0, 1),
        ])
    }

    @Test("takes a hidden widget off Home too, leaving the others as they were saved")
    func removeTakesAHiddenWidgetOffToo() {
        let before = homeLayout(of: gapsPlacements + [at(.clubs, .twoByOne, 0, 3)])
        #expect(before.remove(.clubs, context: clubsOff).items == gapsPlacements.map(\.item))
    }

    @Test("leaves the layout alone for a widget that isn't on it")
    func removeLeavesTheLayoutForAWidgetNotOnIt() {
        let before = layout(item(.clubs))
        #expect(before.remove(.stats, context: allAvailable) == before)
    }
}

@Suite("Resizing a widget")
struct HomeResizeTests {
    @Test("keeps its cell when the new size fits")
    func resizeKeepsItsCellWhenTheNewSizeFits() {
        let before = startingSet(context: allAvailable)
        let after = before.resize(.shelves, to: .threeByTwo, context: allAvailable)
        let expected = before.placements.map { placement -> Placement in
            guard placement.item.kind == .shelves else { return placement }
            return Placement(item: item(.shelves, .threeByTwo), column: placement.column, row: placement.row)
        }
        #expect(after.placements == expected)
    }

    @Test("keeps its options")
    func resizeKeepsItsOptions() {
        let before = layout(
            item(.currentRead, .threeByTwo), item(.library, .twoByOne, options: ["sort": "title"]))
        let after = before.resize(.library, to: .threeByOne, context: allAvailable)
        #expect(after.items == [
            item(.currentRead, .threeByTwo), item(.library, .threeByOne, options: ["sort": "title"]),
        ])
    }

    @Test("is refused when it would cover another widget")
    func resizeIsRefusedWhenItWouldCoverAnotherWidget() {
        let before = startingSet(context: allAvailable)
        #expect(before.resize(.clubs, to: .threeByOne, context: allAvailable) == before)
    }

    @Test("is refused when it would run past the 3 columns")
    func resizeIsRefusedWhenItWouldRunPastTheThreeColumns() {
        let before = startingSet(context: allAvailable)
        #expect(before.resize(.requests, to: .twoByOne, context: allAvailable) == before)
    }

    @Test("ignores a size the widget doesn't allow")
    func resizeIgnoresADisallowedSize() {
        let before = layout(item(.scanner, .oneByOne))
        #expect(before.resize(.scanner, to: .twoByTwo, context: allAvailable) == before)
    }
}

@Suite("Setting a widget's option")
struct HomeOptionTests {
    @Test("stores a value its kind offers")
    func setOptionStoresAValueItsKindOffers() {
        let before = layout(item(.library, .twoByOne))
        #expect(before.setOption(.library, key: "sort", value: "title").items.first?.options == ["sort": "title"])
    }

    @Test("ignores a value its kind doesn't offer, and a key it doesn't have")
    func setOptionIgnoresAnUnknownValueOrKey() {
        let before = layout(item(.library, .twoByOne))
        #expect(before.setOption(.library, key: "sort", value: "shoe_size") == before)
        #expect(before.setOption(.library, key: "scope", value: "everyone") == before)
        #expect(before.setOption(.clubs, key: "scope", value: "everyone") == before)
    }
}

@Suite("Adding a widget")
struct HomeAddTests {
    @Test("puts it in the first gap it fits, marks it seen and forgets its last size")
    func addPutsItInTheFirstGapMarksItSeenAndForgetsItsLastSize() {
        let before = homeLayout(
            of: [at(.clubs, .oneByOne, 0, 0)], seen: [.clubs], lastSizes: [.series: .threeByOne])
        let after = before.add(.series, size: .twoByOne, context: allAvailable)
        #expect(after.placements == [at(.clubs, .oneByOne, 0, 0), at(.series, .twoByOne, 1, 0)])
        #expect(after.seen == [.clubs, .series])
        #expect(after.lastSizes.isEmpty)
    }

    @Test("puts it in the first empty cell it fits, in reading order")
    func addPutsItInTheFirstEmptyCellItFits() throws {
        let after = homeLayout(of: gapsPlacements).add(.clubs, size: .oneByOne, context: allAvailable)
        let added = try #require(after.placements.first { $0.item.kind == .clubs })
        #expect(added == at(.clubs, .oneByOne, 2, 1))
    }

    @Test("puts it below the last row when no gap fits")
    func addPutsItBelowTheLastRowWhenNoGapFits() throws {
        let after = homeLayout(of: gapsPlacements).add(.series, size: .threeByTwo, context: allAvailable)
        let added = try #require(after.placements.first { $0.item.kind == .series })
        #expect(added == at(.series, .threeByTwo, 0, 6))
    }

    @Test("counts a hidden widget's saved cells as empty")
    func addCountsAHiddenWidgetsSavedCellsAsEmpty() throws {
        let before = homeLayout(of: [at(.stats, .oneByOne, 0, 0), at(.clubs, .twoByOne, 1, 0)])
        let after = before.add(.library, size: .oneByOne, context: clubsOff)
        let library = try #require(after.placements.first { $0.item.kind == .library })
        let clubs = try #require(after.placements.first { $0.item.kind == .clubs })
        #expect(library == at(.library, .oneByOne, 1, 0))
        #expect(clubs == at(.clubs, .twoByOne, 1, 0))
    }

    @Test("ignores a widget that is already on Home")
    func addIgnoresAWidgetAlreadyOnHome() {
        let before = layout(item(.clubs))
        #expect(before.add(.clubs, size: .twoByOne, context: allAvailable) == before)
    }

    @Test("ignores a size the widget doesn't allow")
    func addIgnoresADisallowedSize() {
        let before = layout(item(.clubs))
        #expect(before.add(.search, size: .threeByTwo, context: allAvailable) == before)
    }

    @Test("starts on the size it was removed at")
    func addStartsOnTheSizeItWasRemovedAt() {
        #expect(layout(lastSizes: [.stats: .twoByOne]).addSizeStart(for: .stats) == .twoByOne)
    }

    @Test("starts on its smallest size when it has never been placed")
    func addStartsOnTheSmallestWhenNeverPlaced() {
        #expect(layout().addSizeStart(for: .library) == .oneByOne)
    }
}

@Suite("Moving a widget")
struct HomeMoveTests {
    @Test("puts only that widget on the cells given")
    func moveSetsOnlyThatWidgetOnTheCellsGiven() {
        let before = homeLayout(of: gapsPlacements)
        #expect(before.move(.library, toColumn: 1, row: 2, context: allAvailable).placements == gapsBeforePlacements)
    }

    @Test("onto another widget is refused")
    func moveOntoAnotherWidgetIsRefused() {
        let before = homeLayout(of: gapsPlacements)
        #expect(before.move(.library, toColumn: 2, row: 2, context: allAvailable) == before)
    }

    @Test("may take cells the widget already covers")
    func moveMayTakeCellsTheWidgetAlreadyCovers() throws {
        let after = homeLayout(of: gapsPlacements).move(.stats, toColumn: 1, row: 1, context: allAvailable)
        let stats = try #require(after.placements.first { $0.item.kind == .stats })
        #expect(stats == at(.stats, .twoByOne, 1, 1))
    }

    @Test("puts a widget on the empty rows below the last one, leaving the rows it left empty")
    func moveToTheEmptyRowsBelowLeavesTheRowsItLeftEmpty() {
        let after = homeLayout(of: gapsPlacements).move(.currentRead, toColumn: 0, row: 6, context: allAvailable)
        let expected = gapsPlacements.map { placement -> Placement in
            guard placement.item.kind == .currentRead else { return placement }
            return Placement(item: placement.item, column: 0, row: 6)
        }
        #expect(after.placements == expected)
    }

    @Test("keeps a hidden widget at its saved cell")
    func moveKeepsAHiddenWidgetAtItsSavedCell() throws {
        let before = homeLayout(of: [
            at(.stats, .oneByOne, 0, 0), at(.clubs, .twoByOne, 1, 0), at(.requests, .oneByOne, 0, 1),
        ])
        let after = before.move(.requests, toColumn: 2, row: 1, context: clubsOff)
        let clubs = try #require(after.placements.first { $0.item.kind == .clubs })
        #expect(clubs == at(.clubs, .twoByOne, 1, 0))
    }

    @Test("ignores a widget that isn't on Home")
    func moveIgnoresAWidgetThatIsNotOnHome() {
        let before = homeLayout(of: gapsPlacements)
        #expect(before.move(.series, toColumn: 0, row: 3, context: allAvailable) == before)
    }

    @Test("marking kinds seen adds them to the kinds the layout has met")
    func markSeenAddsTheKinds() {
        #expect(layout(seen: [.clubs]).markSeen([.series]).seen == [.clubs, .series])
    }
}

@Suite("Saving an edit")
struct HomeSavingAnEditTests {
    @Test("stores each shown widget at the cell it is shown at, shown widgets first")
    func anEditStoresEachShownWidgetAtTheCellItIsShownAt() {
        let before = homeLayout(of: [at(.stats, .oneByOne, 0, 0), at(.library, .oneByOne, 0, 0)])
        let after = before.add(.series, size: .oneByOne, context: allAvailable)
        #expect(after.placements == [
            at(.stats, .oneByOne, 0, 0), at(.library, .oneByOne, 1, 0), at(.series, .oneByOne, 2, 0),
        ])
    }

    @Test("puts a widget that comes back from hidden behind the ones the reader arranged")
    func aWidgetComingBackFromHiddenEndsUpBehind() {
        let before = homeLayout(of: [at(.stats, .oneByOne, 0, 0), at(.clubs, .oneByOne, 1, 0)])
        let after = before.move(.stats, toColumn: 1, row: 0, context: clubsOff)
        #expect(after.placements == [at(.stats, .oneByOne, 1, 0), at(.clubs, .oneByOne, 1, 0)])
        #expect(visiblePlacements(after, context: allAvailable) == [
            at(.clubs, .oneByOne, 0, 0), at(.stats, .oneByOne, 1, 0),
        ])
    }
}

@Suite("The cell a widget moves to without dragging")
struct HomeNearestFitTests {
    @Test("is the next cell it fits for Move later, its own cells counting as empty")
    func moveLaterIsTheNextCellItFits() {
        #expect(nearestFit(stepsPlacements, kind: .clubs, later: true) == at(.clubs, .twoByOne, 1, 0))
    }

    @Test("is the nearest cell before it that it fits for Move earlier")
    func moveEarlierIsTheNearestCellBeforeItThatItFits() {
        #expect(nearestFit(stepsPlacements, kind: .requests, later: false) == at(.requests, .oneByOne, 0, 1))
    }

    @Test("is none for Move earlier when nothing fits before it")
    func thereIsNoMoveEarlierWhenNothingFitsBeforeIt() {
        #expect(nearestFit(stepsPlacements, kind: .clubs, later: false) == nil)
        #expect(nearestFit(stepsPlacements, kind: .shelves, later: false) == nil)
    }

    @Test("reaches the empty rows under the last widget for Move later")
    func moveLaterReachesTheEmptyRowsUnderTheLastWidget() {
        #expect(nearestFit(stepsPlacements, kind: .shelves, later: true) == at(.shelves, .threeByOne, 0, 3))
    }

    @Test("is none for a widget that isn't on Home")
    func thereIsNoMoveForAWidgetNotOnHome() {
        #expect(nearestFit(stepsPlacements, kind: .series, later: true) == nil)
    }
}

@Suite("Where a lifted widget lands")
struct HomeDropTests {
    private let library = item(.library)

    @Test("is the empty cell nearest the widget's top left")
    func aDropIsTheEmptyCellNearestTheWidgetsTopLeft() throws {
        let grid = phone(gapsBeforePlacements)
        let corner = try topLeft(of: 0, 2, in: grid)
        let near = CGPoint(x: corner.x + 6, y: corner.y + 6)
        #expect(
            dropTarget(of: .library, topLeft: near, arrangement: grid, ignoring: nil)
                == Placement(item: library, column: 0, row: 2))
    }

    @Test("is none over another widget")
    func aDropIsNoneOverAnotherWidget() throws {
        let grid = phone(gapsPlacements)
        let corner = try topLeft(of: 2, 2, in: grid)
        #expect(dropTarget(of: .library, topLeft: corner, arrangement: grid, ignoring: nil) == nil)
    }

    @Test("may cover the widget's own cells")
    func aDropMayCoverTheWidgetsOwnCells() throws {
        let grid = phone(gapsPlacements)
        let corner = try topLeft(of: 1, 1, in: grid)
        #expect(
            dropTarget(of: .stats, topLeft: corner, arrangement: grid, ignoring: nil)
                == Placement(item: item(.stats, .twoByOne), column: 1, row: 1))
    }

    @Test("keeps a wide widget inside the 3 columns")
    func aWideWidgetStaysInsideTheThreeColumns() throws {
        let grid = phone(gapsPlacements)
        let corner = try topLeft(of: 2, 3, in: grid)
        #expect(
            dropTarget(of: .stats, topLeft: corner, arrangement: grid, ignoring: nil)
                == Placement(item: item(.stats, .twoByOne), column: 1, row: 3))
    }

    @Test("is none when the widget would run past the last row")
    func aDropIsNoneWhenTheWidgetWouldRunPastTheLastRow() throws {
        let grid = phone(gapsPlacements)
        let corner = try topLeft(of: 0, 7, in: grid)
        #expect(dropTarget(of: .currentRead, topLeft: corner, arrangement: grid, ignoring: nil) == nil)
    }

    @Test("takes the + outline's cell")
    func aDropTakesTheOutlinesCell() throws {
        let ghost = item(.series)
        let grid = phone(gapsPlacements, plus: [placeAfter(ghost, in: gapsPlacements)])
        let corner = try topLeft(of: 0, 6, in: grid)
        #expect(
            dropTarget(of: .library, topLeft: corner, arrangement: grid, ignoring: .series)
                == Placement(item: library, column: 0, row: 6))
    }

    @Test("is none across a page cut")
    func aDropIsNoneAcrossAPageCut() throws {
        let grid = pages()
        let corner = try topLeft(of: 0, 3, in: grid)
        #expect(dropTarget(of: .clubs, topLeft: corner, arrangement: grid, ignoring: nil) == nil)
    }

    @Test("on the other page is that page's cells, counted in layout rows")
    func aDropOnTheOtherPageIsThatPagesCellsInLayoutRows() throws {
        let grid = pages()
        let spreads = try #require(grid.spreadPages)
        let corner = try topLeft(of: 0, 6, in: grid)
        #expect(
            dropTarget(of: .clubs, topLeft: corner, arrangement: grid, ignoring: nil)
                == Placement(item: item(.clubs, .twoByTwo), column: 0, row: spreads[1].firstRow + 2))
    }

    /// Two pages of four rows: three full rows, a gap row, then a 2x2 that starts the second page.
    private func pages() -> HomeArrangement {
        let full = pack([item(.shelves, .threeByOne), item(.stats, .threeByOne), item(.wishlist, .threeByOne)])
        let placements = full + [at(.clubs, .twoByTwo, 0, 4)]
        return HomeArrangement.resolve(
            size: CGSize(width: 851, height: 560), hinge: nil, placements: placements,
            rows: usedRows(placements) + homeEditRows)
    }
}

private extension HomeArrangement {
    var spreadPages: [HomePage]? {
        guard case let .spreads(pages, _, _, _, _) = self else { return nil }
        return pages
    }
}
