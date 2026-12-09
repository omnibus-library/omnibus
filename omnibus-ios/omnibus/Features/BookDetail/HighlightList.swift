//  HighlightList.swift
//  How the Highlights tab narrows and orders its list: the colour filter, search over passages and
//  notes as the reader sees them, and the five sorts, with book order following where a passage sits
//  inside its document rather than when it was made. Ported from the web client's `highlightList.ts`.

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

/// Where a search looks.
enum HighlightScope: CaseIterable {
    case both, passages, notes

    var label: String {
        switch self {
        case .both: "Passages & notes"
        case .passages: "Passages"
        case .notes: "Notes"
        }
    }
}

struct HighlightFilter: Equatable {
    /// `nil` keeps every colour.
    var color: HighlightColor? = nil
    var scope = HighlightScope.both
    /// A blank query keeps every highlight and ignores `scope`.
    var query = ""
}

enum HighlightList {
    /// The highlights that pass the colour and search filters, in the order given.
    static func filtered(_ list: [Highlight], by filter: HighlightFilter) -> [Highlight] {
        let query = collapse(filter.query.trimmingCharacters(in: .whitespacesAndNewlines)).lowercased()
        return list.filter { highlight in
            (filter.color == nil || highlight.color == filter.color)
                && (query.isEmpty || matches(highlight, query: query, scope: filter.scope))
        }
    }

    // MARK: - Search

    /// Whitespace runs as one space, the way the page draws them, so a query can span a line break.
    private static func collapse(_ text: String) -> String {
        text.replacingOccurrences(of: #"\s+"#, with: " ", options: .regularExpression)
    }

    private static func matches(_ highlight: Highlight, query: String, scope: HighlightScope) -> Bool {
        let inPassage = scope != .notes && collapse(highlight.text ?? "").lowercased().contains(query)
        return inPassage
            || (scope != .passages && noteText(highlight.note).lowercased().contains(query))
    }

    /// What a reader sees of a note: outside any spoiler, never a link's address, blocks set apart.
    static func noteText(_ note: String?) -> String {
        guard let note else { return "" }
        let blocks = JournalMarkdown.blocks(note).map { block -> String in
            switch block {
            case .heading(_, let spans), .paragraph(let spans), .quote(let spans):
                return visibleText(spans)
            case .bullets(let items), .numbered(let items, _):
                return items.map { visibleText($0) }.joined(separator: " ")
            case .code(let source):
                return source
            case .rule:
                return ""
            }
        }
        return collapse(blocks.joined(separator: " ")).trimmingCharacters(in: .whitespaces)
    }

    private static func visibleText(_ spans: [JournalSpan]) -> String {
        spans.map { span -> String in
            guard case .prose(let text) = span else { return "" }
            return String(JournalMarkdown.inline(text).characters)
        }.joined()
    }

    /// Every case-insensitive, non-overlapping match of `query` in `text`, a run of whitespace in the
    /// query standing for any run in the text.
    static func matchRanges(in text: String, query: String) -> [Range<String.Index>] {
        let words = query.split(whereSeparator: { $0.isWhitespace })
            .map { NSRegularExpression.escapedPattern(for: String($0)) }
        guard !words.isEmpty,
              let regex = try? NSRegularExpression(
                  pattern: words.joined(separator: #"\s+"#), options: [.caseInsensitive]
              )
        else { return [] }
        return regex.matches(in: text, range: NSRange(text.startIndex..., in: text))
            .compactMap { Range($0.range, in: text) }
    }

    /// The line over the map while searching: "14 matches in 7 chapters". The PDF pages and unplaced
    /// groups count as one place each.
    static func searchSummary(_ map: BookMap) -> String {
        let groups = [map.pdfPages, map.unplaced].filter { !$0.isEmpty }.count
        let places = map.filled.count + groups
        let matches = map.total == 1 ? "1 match" : "\(map.total) matches"
        return "\(matches) in \(StatsFormat.counted(Int64(places), "chapter"))"
    }

    // MARK: - Order

    /// A sorted copy of the list.
    static func sorted(_ list: [Highlight], by sort: HighlightSort) -> [Highlight] {
        list.sorted { compare($0, $1, by: sort) < 0 }
    }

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
