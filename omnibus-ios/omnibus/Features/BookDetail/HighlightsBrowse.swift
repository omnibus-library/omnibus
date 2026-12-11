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

    /// The open rule's choice, taken once so that opening a chapter never reorders the rows under the
    /// reader's hand — save for a chapter that gains its first item while the rule opens every one.
    private var ruleOpen: Set<Int>
    /// Whether the open rule opened every chapter, as it does under `openAllBelow`.
    private let ruleOpensEvery: Bool
    /// The chapters that held something when the rows were last taken, so a newly filled one is known.
    private var known: Set<Int>
    /// The rows the tab opened with, which clearing a search returns to.
    private var startOpen: Set<RowKey>
    private var open: Set<RowKey>
    /// The rows the reader closed during this search: every row with a match is open until then.
    private var closedWhileSearching: Set<RowKey> = []
    private(set) var foldOpen = false

    init(map: BookMap, readingColumn: Int?) {
        ruleOpen = BookMapRules.initialOpen(map, position: readingColumn)
        ruleOpensEvery = map.total < BookMapRules.openAllBelow
        known = Set(map.filled.map { $0.index })
        var keys = Set(ruleOpen.map { RowKey.chapter($0) })
        // The groups come with the chapters only while every chapter does.
        if map.total < BookMapRules.openAllBelow { keys.formUnion([.pdfPages, .unplaced]) }
        startOpen = keys
        open = keys
    }

    /// Whether a search is narrowing the list: the query holds more than whitespace.
    var isSearching: Bool {
        filter.query.nilIfBlank != nil
    }

    /// Whether the rows end with a count of the chapters holding nothing. A colour or a search leaves
    /// most chapters empty of what it narrows to, which is not the same as holding no highlights.
    var countsEmptyChapters: Bool {
        !isSearching && filter.color == nil
    }

    func isOpen(_ key: RowKey) -> Bool {
        isSearching ? !closedWhileSearching.contains(key) : open.contains(key)
    }

    mutating func toggle(_ key: RowKey) {
        if isSearching {
            if closedWhileSearching.remove(key) == nil { closedWhileSearching.insert(key) }
        } else if open.remove(key) == nil {
            open.insert(key)
        }
    }

    /// Empties the query, and puts the rows back as the tab opened them, the fold shut.
    mutating func clearSearch() {
        filter.query = ""
        closedWhileSearching = []
        open = startOpen
        foldOpen = false
    }

    mutating func toggleFold() {
        foldOpen.toggle()
    }

    /// Takes in a later list: a chapter that gains its first item opens with the rest while the open
    /// rule opens every chapter, and otherwise waits, closed, behind the fold.
    mutating func reconcile(with map: BookMap) {
        let filled = Set(map.filled.map { $0.index })
        let fresh = filled.subtracting(known)
        known = filled
        guard ruleOpensEvery, !fresh.isEmpty, map.total < BookMapRules.openAllBelow else { return }
        ruleOpen.formUnion(fresh)
        startOpen.formUnion(fresh.map { RowKey.chapter($0) })
        open.formUnion(fresh.map { RowKey.chapter($0) })
    }

    /// The rows to list: the open rule's chapter leading with the rest folded, else every chapter with
    /// highlights — which is every one with a match while searching, none folded.
    func rows(in map: BookMap) -> (lead: [MapColumn], folded: [MapColumn]) {
        if isSearching { return (map.filled, []) }
        return BookMapRules.rows(map, open: ruleOpen)
    }

    /// What a jump to `column` does and where it lands, or `nil` for a column with nothing in it. In the
    /// All view it is the chapter's first highlight in book order; otherwise its row, opened, and the
    /// fold too when the row sits behind it. The All view lists no other reader's note, so a chapter
    /// holding only those is shown by chapter.
    mutating func jump(to column: Int, in map: BookMap) -> JumpTarget? {
        guard map.columns.indices.contains(column), !map.columns[column].isEmpty else { return nil }
        if view == .all {
            if let first = map.columns[column].highlights.first {
                sort = .book
                return .highlight(first.id)
            }
            view = .chapters
        }
        open.insert(.chapter(column))
        if !rows(in: map).lead.contains(where: { $0.index == column }) { foldOpen = true }
        return .row(.chapter(column))
    }
}
