//  HighlightSelection.swift
//  Select mode's ticks on the Highlights tab, as a value: one highlight, a chapter's shown highlights at
//  once, and only ever what the filters show — changing a filter unticks what it hides, so a highlight
//  the reader can't see is never shared, recoloured or deleted. Pure, so its rules are tested without a screen.

import Foundation

/// How much of a chapter is ticked, for its box.
enum TickState: Equatable {
    case none, some, all
}

struct HighlightSelection: Equatable {
    private(set) var ticked: Set<Int64> = []

    var count: Int { ticked.count }

    func isTicked(_ highlight: Highlight) -> Bool {
        ticked.contains(highlight.id)
    }

    mutating func toggle(_ highlight: Highlight) {
        if ticked.remove(highlight.id) == nil { ticked.insert(highlight.id) }
    }

    /// Ticks every one of `shown`, or unticks them all when every one already is.
    mutating func toggle(chapter shown: [Highlight]) {
        let ids = Set(shown.map(\.id))
        if state(of: shown) == .all {
            ticked.subtract(ids)
        } else {
            ticked.formUnion(ids)
        }
    }

    /// How much of `shown` is ticked.
    func state(of shown: [Highlight]) -> TickState {
        let on = shown.filter { ticked.contains($0.id) }.count
        if on == 0 { return .none }
        return on == shown.count ? .all : .some
    }

    /// Unticks whatever `shown` leaves out: a highlight a filter hides can't stay picked.
    mutating func keep(only shown: [Highlight]) {
        ticked.formIntersection(shown.map(\.id))
    }

    /// The ticked ones among `list`, in its order.
    func picked(from list: [Highlight]) -> [Highlight] {
        list.filter { ticked.contains($0.id) }
    }

    /// The line the select bar leads with: how many are ticked, exactly.
    static func barLine(_ count: Int) -> String {
        count == 0 ? "Select highlights" : "\(count) selected"
    }
}
