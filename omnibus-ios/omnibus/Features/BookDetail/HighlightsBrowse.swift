//  HighlightsBrowse.swift
//  The Highlights tab's own state as a value: which rows are open, whether the fold is, and where a
//  jump from the map lands. A value type, so its rules are tested without a screen.

import Foundation

/// What an open or closed row is keyed by: a chapter's 0-based column, or one of the groups after the chapters.
enum RowKey: Hashable {
    case chapter(Int)
    case pdfPages
    case unplaced
}

/// What a jump from the map scrolls to.
enum JumpTarget: Hashable {
    case row(RowKey)
    case highlight(Int64)
}

/// How the tab lists its highlights: grouped into chapter rows, or as one list.
enum HighlightsView: CaseIterable {
    case chapters, all

    var label: String {
        switch self {
        case .chapters: "By chapter"
        case .all: "All"
        }
    }
}

struct HighlightsBrowse {
    var view = HighlightsView.chapters
    var sort = HighlightSort.book
    var filter = HighlightFilter()

    /// The open rule's choice, taken once so that opening a chapter never reorders the rows under the reader's hand.
    private let ruleOpen: Set<Int>
    private var open: Set<RowKey>
    private(set) var foldOpen = false

    init(map: BookMap, readingColumn: Int?) {
        ruleOpen = BookMapRules.initialOpen(map, position: readingColumn)
        var keys = Set(ruleOpen.map { RowKey.chapter($0) })
        // The groups come with the chapters only while every chapter does.
        if map.total < BookMapRules.openAllBelow { keys.formUnion([.pdfPages, .unplaced]) }
        open = keys
    }

    func isOpen(_ key: RowKey) -> Bool {
        open.contains(key)
    }

    mutating func toggle(_ key: RowKey) {
        if open.remove(key) == nil { open.insert(key) }
    }

    mutating func toggleFold() {
        foldOpen.toggle()
    }

    /// The rows to list: the open rule's chapter leading with the rest folded, else every chapter with highlights.
    func rows(in map: BookMap) -> (lead: [MapColumn], folded: [MapColumn]) {
        BookMapRules.rows(map, open: ruleOpen)
    }

    /// What a jump to `column` does and where it lands, or `nil` for a column with no highlights. In the
    /// All view it is the chapter's first highlight in book order; otherwise its row, opened, and the
    /// fold too when the row sits behind it.
    mutating func jump(to column: Int, in map: BookMap) -> JumpTarget? {
        guard map.columns.indices.contains(column), let first = map.columns[column].highlights.first else {
            return nil
        }
        if view == .all {
            sort = .book
            return .highlight(first.id)
        }
        open.insert(.chapter(column))
        if !rows(in: map).lead.contains(where: { $0.index == column }) { foldOpen = true }
        return .row(.chapter(column))
    }
}
