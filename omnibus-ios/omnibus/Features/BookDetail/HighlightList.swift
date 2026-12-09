//  HighlightList.swift
//  How the Highlights tab narrows and orders its list: the colour filter, and the five sorts, with
//  book order following where a passage sits inside its document rather than when it was made.
//  Ported from the web client's `highlightList.ts`.

import Foundation

enum HighlightSort: CaseIterable {
    case book, newest, oldest, color, notes

    var label: String {
        switch self {
        case .book: "Book order"
        case .newest: "Newest first"
        case .oldest: "Oldest first"
        case .color: "Colour"
        case .notes: "With notes first"
        }
    }
}

struct HighlightFilter: Equatable {
    /// `nil` keeps every colour.
    var color: HighlightColor? = nil
}

enum HighlightList {
    /// The highlights that pass the filter, in the order given.
    static func filtered(_ list: [Highlight], by filter: HighlightFilter) -> [Highlight] {
        list.filter { filter.color == nil || $0.color == filter.color }
    }

    /// A sorted copy of the list.
    static func sorted(_ list: [Highlight], by sort: HighlightSort) -> [Highlight] {
        list.sorted { compare($0, $1, by: sort) < 0 }
    }

    // MARK: - Orders

    private static func compare(_ a: Highlight, _ b: Highlight, by sort: HighlightSort) -> Int {
        switch sort {
        case .book: bookOrder(a, b)
        case .oldest: oldestFirst(a, b)
        case .newest: oldestFirst(b, a)
        case .color: tiebreak(colorRank(a) - colorRank(b), then: bookOrder(a, b))
        case .notes: tiebreak(rank(hasNote: b) - rank(hasNote: a), then: bookOrder(a, b))
        }
    }

    private static func tiebreak(_ order: Int, then next: @autoclosure () -> Int) -> Int {
        order != 0 ? order : next()
    }

    private static func ordered<T: Comparable>(_ a: T, _ b: T) -> Int {
        a < b ? -1 : (a > b ? 1 : 0)
    }

    private static func colorRank(_ highlight: Highlight) -> Int {
        HighlightColor.allCases.firstIndex(of: highlight.color) ?? 0
    }

    private static func rank(hasNote highlight: Highlight) -> Int {
        highlight.note?.nilIfBlank == nil ? 0 : 1
    }

    private static func oldestFirst(_ a: Highlight, _ b: Highlight) -> Int {
        tiebreak(ordered(a.createdAt, b.createdAt), then: ordered(a.id, b.id))
    }

    private static func bookOrder(_ a: Highlight, _ b: Highlight) -> Int {
        tiebreak(byPlace(a, b), then: oldestFirst(a, b))
    }

    /// Spine document first (unplaced last); within one, where the range starts.
    private static func byPlace(_ a: Highlight, _ b: Highlight) -> Int {
        if a.spineIndex != b.spineIndex {
            guard let aSpine = a.spineIndex else { return 1 }
            guard let bSpine = b.spineIndex else { return -1 }
            return ordered(aSpine, bSpine)
        }
        let aSteps = a.epubCFIRange.flatMap { ChapterLocator.documentSteps(cfi: $0) }
        let bSteps = b.epubCFIRange.flatMap { ChapterLocator.documentSteps(cfi: $0) }
        // An unreadable position sorts after the readable ones, so the order stays total.
        guard let aSteps, let bSteps else {
            if aSteps == nil && bSteps == nil { return 0 }
            return aSteps == nil ? 1 : -1
        }
        if aSteps == bSteps { return 0 }
        return aSteps.lexicographicallyPrecedes(bSteps) ? -1 : 1
    }
}
