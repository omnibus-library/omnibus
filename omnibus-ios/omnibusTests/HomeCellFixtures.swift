//  HomeCellFixtures.swift
//  The layouts the Home tests share, with the same cells as the Android client's HomeCellFixtures.
//  Cells are (column, row).

import CoreGraphics

@testable import omnibus

/// `kind` at `size` on the cell at `column` and `row`.
func at(_ kind: HomeWidgetKind, _ size: WidgetSize, _ column: Int, _ row: Int) -> Placement {
    Placement(item: HomeItem(kind: kind, size: size), column: column, row: row)
}

/// Every feature available, as on a server with clubs and book requests on and a device with a camera.
let allAvailable = AvailabilityContext(clubsDisabled: false, bookRequests: true, hasCamera: true)

/// `allAvailable` with clubs turned off.
let clubsOff = AvailabilityContext(clubsDisabled: true, bookRequests: true, hasCamera: true)

/// Home as the Gaps · Editing comp draws it: cells (2,1) and (1,2) and the whole of row 3 are empty.
let gapsPlacements: [Placement] = [
    at(.shelves, .threeByOne, 0, 0),
    at(.stats, .twoByOne, 0, 1),
    at(.library, .oneByOne, 0, 2),
    at(.requests, .oneByOne, 2, 2),
    at(.currentRead, .threeByTwo, 0, 4),
]

/// The Gaps · Dragging comp before the drop: `gapsPlacements` with Library at (1,2).
let gapsBeforePlacements: [Placement] = gapsPlacements.map { placement in
    placement.item.kind == .library ? Placement(item: placement.item, column: 1, row: placement.row) : placement
}

/// A small layout for the editor's rules: Clubs 2×1 at (0,0), Requests 1×1 at (1,1) and Shelves 3×1 at (0,2).
let stepsPlacements: [Placement] = [
    at(.clubs, .twoByOne, 0, 0),
    at(.requests, .oneByOne, 1, 1),
    at(.shelves, .threeByOne, 0, 2),
]

/// A layout holding `placements`, having met every kind unless `seen` says otherwise.
func homeLayout(
    of placements: [Placement], seen: Set<HomeWidgetKind> = Set(HomeWidgetKind.allCases),
    lastSizes: [HomeWidgetKind: WidgetSize] = [:]
) -> HomeLayout {
    HomeLayout(placements: placements, seen: seen, lastSizes: lastSizes)
}

extension HomeArrangement {
    /// The scroll's widgets, rows and cell, or nil when Home is cut into pages.
    var scroll: (placements: [Placement], rows: Int, cell: CGFloat)? {
        guard case let .scroll(placements, rows, cell) = self else { return nil }
        return (placements, rows, cell)
    }

    /// The pages' layout, or nil when Home is one scroll.
    var spreads: (pages: [HomePage], rowsPerPage: Int, cell: CGFloat, pageWidth: CGFloat, hinge: ClosedRange<CGFloat>?)? {
        guard case let .spreads(pages, rowsPerPage, cell, pageWidth, hinge) = self else { return nil }
        return (pages, rowsPerPage, cell, pageWidth, hinge)
    }
}
