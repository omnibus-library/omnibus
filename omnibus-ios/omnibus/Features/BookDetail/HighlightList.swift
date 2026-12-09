//  HighlightList.swift
//  How the Highlights tab narrows and orders its list: the colour filter, search over passages and
//  notes as the reader sees them, and the five sorts, with book order following where a passage sits
//  inside its document rather than when it was made. Ported from the web client's `highlightList.ts`;
//  what each sort and search reads off a highlight is worked out once, in `HighlightIndex`.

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

/// What sorting and searching read off each highlight — the document it sits in, where in it, and its
/// note as the reader sees it — worked out once for a list rather than in every comparison and keystroke.
/// Built where the highlights arrive, so a redraw never parses a CFI or a note's markdown again.
struct HighlightIndex {
    struct Entry {
        /// The spine document: the server's, else the one the CFI names, so a row the server never
        /// placed (made offline, or stored before the field existed) still sorts where it sits.
        let spine: Int64?
        /// Where the range starts inside that document; `nil` for an anchor that is not a CFI.
        let steps: [Int]?
        let noteText: String
    }

    private let entries: [Int64: Entry]

    init(_ list: [Highlight]) {
        entries = Dictionary(list.map { ($0.id, Self.makeEntry($0)) }, uniquingKeysWith: { _, last in last })
    }

    /// The entry for `highlight`, worked out on the spot for one the index was not built for.
    func entry(for highlight: Highlight) -> Entry {
        entries[highlight.id] ?? Self.makeEntry(highlight)
    }

    private static func makeEntry(_ highlight: Highlight) -> Entry {
        Entry(
            spine: highlight.spineIndex
                ?? highlight.epubCFIRange.flatMap { ChapterLocator.spineIndex(cfi: $0) },
            steps: highlight.epubCFIRange.flatMap { ChapterLocator.documentSteps(cfi: $0) },
            noteText: HighlightList.noteText(highlight.note)
        )
    }
}

enum HighlightList {
    /// The highlights that pass the colour and search filters, in the order given. `index` is the one
    /// built for `list`; without it one is worked out for the call.
    static func filtered(
        _ list: [Highlight], by filter: HighlightFilter, index: HighlightIndex? = nil
    ) -> [Highlight] {
        let query = collapse(filter.query.trimmingCharacters(in: .whitespacesAndNewlines)).lowercased()
        guard filter.color != nil || !query.isEmpty else { return list }
        let index = index ?? HighlightIndex(list)
        return list.filter { highlight in
            (filter.color == nil || highlight.color == filter.color)
                && (query.isEmpty
                    || matches(highlight, query: query, scope: filter.scope, index: index))
        }
    }

    // MARK: - Search

    /// Whitespace runs as one space, the way the page draws them, so a query can span a line break.
    private static func collapse(_ text: String) -> String {
        text.replacingOccurrences(of: #"\s+"#, with: " ", options: .regularExpression)
    }

    private static func matches(
        _ highlight: Highlight, query: String, scope: HighlightScope, index: HighlightIndex
    ) -> Bool {
        let inPassage = scope != .notes && collapse(highlight.text ?? "").lowercased().contains(query)
        return inPassage
            || (scope != .passages
                && index.entry(for: highlight).noteText.lowercased().contains(query))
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

    /// A sorted copy of the list. `index` is the one built for `list`; without it one is worked out
    /// for the call.
    static func sorted(
        _ list: [Highlight], by sort: HighlightSort, index: HighlightIndex? = nil
    ) -> [Highlight] {
        let index = index ?? HighlightIndex(list)
        return list.sorted { compare($0, $1, by: sort, index: index) < 0 }
    }

    private static func compare(
        _ a: Highlight, _ b: Highlight, by sort: HighlightSort, index: HighlightIndex
    ) -> Int {
        switch sort {
        case .book: bookOrder(a, b, index)
        case .oldest: oldestFirst(a, b)
        case .newest: oldestFirst(b, a)
        case .color: tiebreak(colorRank(a) - colorRank(b), then: bookOrder(a, b, index))
        case .notes: tiebreak(rank(hasNote: b) - rank(hasNote: a), then: bookOrder(a, b, index))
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

    private static func bookOrder(_ a: Highlight, _ b: Highlight, _ index: HighlightIndex) -> Int {
        tiebreak(byPlace(index.entry(for: a), index.entry(for: b)), then: oldestFirst(a, b))
    }

    /// Spine document first (unplaced last); within one, where the range starts.
    private static func byPlace(_ a: HighlightIndex.Entry, _ b: HighlightIndex.Entry) -> Int {
        if a.spine != b.spine {
            guard let aSpine = a.spine else { return 1 }
            guard let bSpine = b.spine else { return -1 }
            return ordered(aSpine, bSpine)
        }
        // An unreadable position sorts after the readable ones, so the order stays total.
        guard let aSteps = a.steps, let bSteps = b.steps else {
            if a.steps == nil && b.steps == nil { return 0 }
            return a.steps == nil ? 1 : -1
        }
        if aSteps == bSteps { return 0 }
        return aSteps.lexicographicallyPrecedes(bSteps) ? -1 : 1
    }
}
