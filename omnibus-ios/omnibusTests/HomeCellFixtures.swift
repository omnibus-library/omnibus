//  HomeCellFixtures.swift
//  The layouts the Home tests share, with the same cells as the Android client's HomeCellFixtures.
//  Cells are (column, row).

@testable import omnibus

private func at(_ kind: HomeWidgetKind, _ size: WidgetSize, column: Int, row: Int) -> Placement {
    Placement(item: HomeItem(kind: kind, size: size), column: column, row: row)
}

/// Home as the Gaps · Editing comp draws it: cells (2,1) and (1,2) and the whole of row 3 are empty.
let gapsPlacements: [Placement] = [
    at(.shelves, .threeByOne, column: 0, row: 0),
    at(.stats, .twoByOne, column: 0, row: 1),
    at(.library, .oneByOne, column: 0, row: 2),
    at(.requests, .oneByOne, column: 2, row: 2),
    at(.currentRead, .threeByTwo, column: 0, row: 4),
]

/// The Gaps · Dragging comp before the drop: `gapsPlacements` with Library at (1,2).
let gapsBeforePlacements: [Placement] = [
    at(.shelves, .threeByOne, column: 0, row: 0),
    at(.stats, .twoByOne, column: 0, row: 1),
    at(.library, .oneByOne, column: 1, row: 2),
    at(.requests, .oneByOne, column: 2, row: 2),
    at(.currentRead, .threeByTwo, column: 0, row: 4),
]

/// A small layout for the editor's rules: Clubs 2×1 at (0,0), Requests 1×1 at (1,1) and Shelves 3×1 at (0,2).
let stepsPlacements: [Placement] = [
    at(.clubs, .twoByOne, column: 0, row: 0),
    at(.requests, .oneByOne, column: 1, row: 1),
    at(.shelves, .threeByOne, column: 0, row: 2),
]

/// A layout holding `placements`, having met every kind unless `seen` says otherwise.
func homeLayout(
    of placements: [Placement], seen: Set<HomeWidgetKind> = Set(HomeWidgetKind.allCases),
    lastSizes: [HomeWidgetKind: WidgetSize] = [:]
) -> HomeLayout {
    HomeLayout(placements: placements, seen: seen, lastSizes: lastSizes)
}
