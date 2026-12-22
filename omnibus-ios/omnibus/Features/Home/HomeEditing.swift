//  HomeEditing.swift
//  The edits Home's edit mode makes to a layout, and where a dragged widget
//  lands. Each edit is pure and returns a new layout; one that can't apply
//  returns the layout as it was.

import CoreGraphics

extension HomeLayout {
    // Until Home places widgets by cell, an edit that changes the order or a size packs the new order again.

    /// Takes `kind` off Home and remembers the size it had, so Add a Widget starts on it.
    func remove(_ kind: HomeWidgetKind) -> HomeLayout {
        guard let item = items.first(where: { $0.kind == kind }) else { return self }
        var edited = self
        edited.placements = pack(items.filter { $0.kind != kind })
        edited.lastSizes[kind] = item.size
        return edited
    }

    /// Gives `kind` the size `size`, which its kind must allow.
    func resize(_ kind: HomeWidgetKind, to size: WidgetSize) -> HomeLayout {
        guard kind.sizes.contains(size), items.contains(where: { $0.kind == kind }) else { return self }
        var edited = updating(kind) { $0.size = size }
        edited.placements = pack(edited.items)
        return edited
    }

    /// Stores `value` under `key` for `kind`, when that is a setting its kind offers and a value it takes.
    func setOption(_ kind: HomeWidgetKind, key: String, value: String) -> HomeLayout {
        guard let option = kind.option, option.key == key, option.values.contains(value) else { return self }
        return updating(kind) { $0.options[key] = value }
    }

    /// Adds `kind` last at `size`, marking it seen. Does nothing when it is already on Home or its
    /// kind doesn't allow `size`.
    func add(_ kind: HomeWidgetKind, size: WidgetSize) -> HomeLayout {
        guard !items.contains(where: { $0.kind == kind }), kind.sizes.contains(size) else { return self }
        var edited = self
        edited.placements = pack(items + [HomeItem(kind: kind, size: size)])
        edited.seen.insert(kind)
        edited.lastSizes[kind] = nil
        return edited
    }

    /// Puts `kind` at `index` of the stored order, which counts hidden widgets too, so one keeps its
    /// slot through a reorder. An index past either end is clamped.
    func move(_ kind: HomeWidgetKind, to index: Int) -> HomeLayout {
        guard let item = items.first(where: { $0.kind == kind }) else { return self }
        var order = items.filter { $0.kind != kind }
        order.insert(item, at: min(max(index, 0), order.count))
        var edited = self
        edited.placements = pack(order)
        return edited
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

    private func updating(_ kind: HomeWidgetKind, _ change: (inout HomeItem) -> Void) -> HomeLayout {
        guard let index = placements.firstIndex(where: { $0.item.kind == kind }) else { return self }
        var edited = self
        change(&edited.placements[index].item)
        return edited
    }
}

/// Where a widget dropped at `point` lands: the index of the widget under it, or of the nearest one
/// when it is in a gap. `frames` are the shown widgets' boxes in layout order.
func dropIndex(frames: [CGRect], point: CGPoint) -> Int {
    var best = (index: 0, distance: CGFloat.greatestFiniteMagnitude)
    for (index, frame) in frames.enumerated() {
        let reach = distance(from: point, to: frame)
        if reach < best.distance { best = (index, reach) }
    }
    return best.index
}

/// The position in `items` to move `dragged` to with the finger at `point`, or nil to leave it: the
/// widget under the finger's, if repacking there puts `dragged` nearer the finger than it is now, else
/// the position whose repack puts it nearest, since first-fit can leave it where it was. A move that
/// doesn't bring it nearer is refused, or a wider neighbour slides back under the finger and the two swap.
func dropTarget(of dragged: HomeWidgetKind, in items: [HomeItem], at point: CGPoint, arrangement: HomeArrangement) -> Int? {
    guard let current = items.firstIndex(where: { $0.kind == dragged }) else { return nil }
    let under = dropIndex(frames: arrangement.frames(for: items), point: point)
    guard under != current, items.indices.contains(under),
        let here = arrangement.rearranged(items).frames(for: [items[current]]).first
    else { return nil }
    let reach = distance(from: point, to: here)

    func distanceAfter(_ target: Int) -> CGFloat? {
        var moved = items
        moved.insert(moved.remove(at: current), at: target)
        guard let there = arrangement.rearranged(moved).frames(for: [items[current]]).first else { return nil }
        return distance(from: point, to: there)
    }

    if let after = distanceAfter(under), after < reach { return under }
    var best: Int?
    var bestDistance = reach
    for target in items.indices where target != current && target != under {
        guard let after = distanceAfter(target), after < bestDistance else { continue }
        best = target
        bestDistance = after
    }
    return best
}

private func distance(from point: CGPoint, to frame: CGRect) -> CGFloat {
    let dx = max(frame.minX - point.x, point.x - frame.maxX, 0)
    let dy = max(frame.minY - point.y, point.y - frame.maxY, 0)
    return (dx * dx + dy * dy).squareRoot()
}
