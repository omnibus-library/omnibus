package com.omnibus.omnibus.data.home

/** [kind] at [size] on the cell at [column] and [row]. */
fun at(kind: WidgetKind, size: WidgetSize, column: Int, row: Int) = Placement(HomeItem(kind, size), column, row)

/** Every feature available, as on a server with clubs and book requests on and a device with a camera. */
val AllAvailable = AvailabilityContext(clubsDisabled = false, bookRequests = true, hasCamera = true)

/** [AllAvailable] with clubs turned off. */
val ClubsOff = AllAvailable.copy(clubsDisabled = true)

/** Home as the Gaps · Editing comp draws it: cells (2,1) and (1,2) and the whole of row 3 are empty. Cells are (column, row). */
val GapsPlacements: List<Placement> = listOf(
    at(WidgetKind.Shelves, WidgetSize.ThreeByOne, column = 0, row = 0),
    at(WidgetKind.Stats, WidgetSize.TwoByOne, column = 0, row = 1),
    at(WidgetKind.Library, WidgetSize.OneByOne, column = 0, row = 2),
    at(WidgetKind.Requests, WidgetSize.OneByOne, column = 2, row = 2),
    at(WidgetKind.CurrentRead, WidgetSize.ThreeByTwo, column = 0, row = 4),
)

/** The Gaps · Dragging comp before the drop: [GapsPlacements] with Library at (1,2). */
val GapsBeforePlacements: List<Placement> = GapsPlacements.map { if (it.item.kind == WidgetKind.Library) it.copy(column = 1) else it }

/** A small layout for the editor's rules: Clubs 2×1 at (0,0), Requests 1×1 at (1,1) and Shelves 3×1 at (0,2). */
val StepsPlacements: List<Placement> = listOf(
    at(WidgetKind.Clubs, WidgetSize.TwoByOne, column = 0, row = 0),
    at(WidgetKind.Requests, WidgetSize.OneByOne, column = 1, row = 1),
    at(WidgetKind.Shelves, WidgetSize.ThreeByOne, column = 0, row = 2),
)

/** A layout holding [placements], having met every kind unless [seen] says otherwise. */
fun homeLayoutOf(
    placements: List<Placement>,
    seen: Set<WidgetKind> = WidgetKind.entries.toSet(),
    lastSizes: Map<WidgetKind, WidgetSize> = emptyMap(),
): HomeLayout = HomeLayout(placements, seen, lastSizes)
