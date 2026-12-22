//  HomeEditing.swift
//  The edits Home's edit mode makes to a layout, and where a dragged widget
//  lands. Each edit is pure and returns a new layout; one that can't apply
//  returns the layout as it was. A widget keeps its cell until an edit moves it,
//  and a drop is taken only onto empty cells the widget fits, so nothing reflows.

import CoreGraphics

extension HomeLayout {
    /// Takes `kind` off Home and remembers the size it had, so Add a Widget starts on it. Its cells
    /// stay empty and nothing else moves.
    func remove(_ kind: HomeWidgetKind, context: AvailabilityContext) -> HomeLayout {
        guard let gone = placements.first(where: { $0.item.kind == kind }) else { return self }
        let shown = visiblePlacements(self, context: context).filter { $0.item.kind != kind }
        var edited = self
        edited.placements.removeAll { $0.item.kind == kind }
        edited.lastSizes[kind] = gone.item.size
        return edited.storing(shown)
    }

    /// Gives `kind` the size `size`, where it sits, when its kind allows `size` and every cell it
    /// would cover is empty or its own.
    func resize(_ kind: HomeWidgetKind, to size: WidgetSize, context: AvailabilityContext) -> HomeLayout {
        let shown = visiblePlacements(self, context: context)
        guard kind.sizes.contains(size), let current = shown.first(where: { $0.item.kind == kind }) else { return self }
        var resized = current
        resized.item.size = size
        guard fits(resized, among: shown) else { return self }
        return storing(shown.map { $0.item.kind == kind ? resized : $0 })
    }

    /// Stores `value` under `key` for `kind`, when that is a setting its kind offers and a value it takes.
    func setOption(_ kind: HomeWidgetKind, key: String, value: String) -> HomeLayout {
        guard let option = kind.option, option.key == key, option.values.contains(value) else { return self }
        return updating(kind) { $0.options[key] = value }
    }

    /// Adds `kind` at `size` in the first gap it fits among the widgets shown, or below the last row,
    /// marking it seen. Does nothing when it is already on Home or its kind doesn't allow `size`.
    func add(_ kind: HomeWidgetKind, size: WidgetSize, context: AvailabilityContext) -> HomeLayout {
        guard !placements.contains(where: { $0.item.kind == kind }), kind.sizes.contains(size) else { return self }
        let shown = visiblePlacements(self, context: context)
        var edited = self
        edited.seen.insert(kind)
        edited.lastSizes[kind] = nil
        return edited.storing(shown + [firstGap(for: HomeItem(kind: kind, size: size), among: shown)])
    }

    /// Puts `kind`, and no other widget, on the cells at `column` and `row`, when every one is on the
    /// grid and empty or its own.
    func move(_ kind: HomeWidgetKind, toColumn column: Int, row: Int, context: AvailabilityContext) -> HomeLayout {
        let shown = visiblePlacements(self, context: context)
        guard let current = shown.first(where: { $0.item.kind == kind }) else { return self }
        let moved = Placement(item: current.item, column: column, row: row)
        guard fits(moved, among: shown) else { return self }
        return storing(shown.map { $0.item.kind == kind ? moved : $0 })
    }

    /// The size Add a Widget starts `kind` on: the one it was removed at, else its smallest.
    func addSizeStart(for kind: HomeWidgetKind) -> WidgetSize {
        lastSizes[kind] ?? kind.sizes[0]
    }

    /// Records that this layout has met `kinds`, so they are no longer new.
    func markSeen(_ kinds: Set<HomeWidgetKind>) -> HomeLayout {
        var edited = self
        edited.seen.formUnion(kinds)
        return edited
    }

    /// This layout with `shown` first, in reading order at the cells they show at, then every other
    /// widget as it was saved. The saved layout is then what the screen shows, and a widget that comes
    /// back from hidden never displaces one the reader placed.
    private func storing(_ shown: [Placement]) -> HomeLayout {
        let kinds = Set(shown.map(\.item.kind))
        var edited = self
        edited.placements = inReadingOrder(shown) + placements.filter { !kinds.contains($0.item.kind) }
        return edited
    }

    private func updating(_ kind: HomeWidgetKind, _ change: (inout HomeItem) -> Void) -> HomeLayout {
        guard let index = placements.firstIndex(where: { $0.item.kind == kind }) else { return self }
        var edited = self
        change(&edited.placements[index].item)
        return edited
    }
}

/// The nearest cell before (or, with `later`, after) `kind`'s own, in reading order, where it fits
/// among `placements`, its own cells counting as empty, or nil when there is none. Rows run from 0 to
/// the last row plus the empty rows edit mode adds.
func nearestFit(_ placements: [Placement], kind: HomeWidgetKind, later: Bool) -> Placement? {
    guard let own = placements.first(where: { $0.item.kind == kind }) else { return nil }
    let rows = usedRows(placements) + homeEditRows
    var cells: [Placement] = []
    for row in 0...(rows - own.item.size.rows) {
        for column in 0...(homeColumns - own.item.size.columns) {
            cells.append(Placement(item: own.item, column: column, row: row))
        }
    }
    if later {
        return cells.first { $0.isAfter(own) && fits($0, among: placements) }
    }
    return cells.last { $0.isBefore(own) && fits($0, among: placements) }
}

extension Placement {
    fileprivate func isBefore(_ other: Placement) -> Bool {
        row < other.row || (row == other.row && column < other.column)
    }

    fileprivate func isAfter(_ other: Placement) -> Bool {
        row > other.row || (row == other.row && column > other.column)
    }
}

/// Where the widget `kind` lands if it is let go with its top left at `topLeft`, in points from the
/// grid's corner, or nil when it would land nowhere. The target is the cell whose top left is nearest,
/// among the cells where the widget's columns fit, and it is taken only when every cell the widget
/// would cover is on that cell's page and is empty or the widget's own. `ghost` is the kind standing
/// in for the + outline, which takes no cells.
func dropTarget(
    of kind: HomeWidgetKind, topLeft: CGPoint, arrangement: HomeArrangement, ignoring ghost: HomeWidgetKind?
) -> Placement? {
    guard let lifted = arrangement.cells().first(where: { $0.item.kind == kind })?.item else { return nil }
    let slots = arrangement.slots()
    var nearest: GridSlot?
    var reach = CGFloat.greatestFiniteMagnitude
    for slot in slots where slot.column <= homeColumns - lifted.size.columns {
        let dx = slot.frame.minX - topLeft.x
        let dy = slot.frame.minY - topLeft.y
        let distance = (dx * dx + dy * dy).squareRoot()
        if distance < reach {
            nearest = slot
            reach = distance
        }
    }
    guard let anchor = nearest else { return nil }
    let taken = arrangement.covered(ignoring: [kind] + (ghost.map { [$0] } ?? []))
    let exists = Set(slots.map { GridCellKey(page: $0.page, row: $0.row, column: $0.column) })
    for dr in 0..<lifted.size.rows {
        for dc in 0..<lifted.size.columns {
            let key = GridCellKey(page: anchor.page, row: anchor.row + dr, column: anchor.column + dc)
            if !exists.contains(key) || taken.contains(key) { return nil }
        }
    }
    return Placement(item: lifted, column: anchor.column, row: anchor.row)
}
