//  ClubNotesMap.swift
//  The pure half of the club Notes tab's Book Map: the book's columns and the
//  reader's place on them, dots or bars, which chapters open first and in what
//  order, the colour, scope and search filters, the sorts, and the words the
//  tab says about them. Pure, so each rule is pinned by a unit test and the
//  views stay thin. The rules are the web Book Map's, counted over every note
//  on the tab rather than over the reader's own.

import SwiftUI

/// One column of the map: a table-of-contents entry and its share of the book, in percent.
struct MapColumn: Equatable, Identifiable {
    /// The chapter's place in the table of contents, from 0.
    let index: Int
    let title: String
    let start: Double
    let end: Double

    var id: Int { index }
    var weight: Double { end - start }
}

/// A map column's place across the map's width.
struct ColumnFrame: Equatable {
    let x: CGFloat
    let w: CGFloat
}

/// What the search matches against.
enum NoteScope: String, CaseIterable, Identifiable {
    case both, passages, notes

    var id: String { rawValue }

    var label: String {
        switch self {
        case .both: "Passages & notes"
        case .passages: "Passages"
        case .notes: "Notes"
        }
    }
}

/// How the All view orders the notes.
enum NoteSort: String, CaseIterable, Identifiable {
    case bookOrder, newest, oldest, colour, notesFirst

    var id: String { rawValue }

    var label: String {
        switch self {
        case .bookOrder: "Book order"
        case .newest: "Newest first"
        case .oldest: "Oldest first"
        case .colour: "Colour"
        case .notesFirst: "With notes first"
        }
    }
}

/// The colour, scope and query the tab is narrowed by.
struct NoteFilter: Equatable {
    var colour: HighlightColor?
    var scope: NoteScope = .both
    var query = ""

    var trimmedQuery: String { query.trimmingCharacters(in: .whitespacesAndNewlines) }
    var isSearching: Bool { !trimmedQuery.isEmpty }
}

/// One line of the By chapter view.
enum NoteRow: Equatable, Identifiable {
    case chapter(ClubNoteGroup)
    /// The chapters the open-chapter rule folded away, as one row that expands in place.
    case others(count: Int)

    var id: String {
        switch self {
        case let .chapter(group): group.id
        case .others: "others"
        }
    }
}

enum ClubNotesMap {
    /// The most notes a column may hold before the map draws bars instead of dots.
    static let dotLimit = 8
    /// Below this many notes, every chapter starts open.
    static let openAllBelow = 30
    /// The filter chips' colours, in the order the Book Map names them.
    static let colours: [HighlightColor] = [.amber, .rose, .blue, .green, .violet]

    // MARK: - Columns

    /// One column per table-of-contents entry, each as wide as its share of the
    /// book. The first starts at 0, so a note before it counts in it. Entries
    /// that open at the same place split that stretch evenly.
    static func columns(_ chapters: [AlignmentEbookChapter]) -> [MapColumn] {
        guard !chapters.isEmpty else { return [] }
        var starts = chapters.map { min(max($0.percent, 0), 100) }
        starts[0] = 0
        var out: [MapColumn] = []
        var first = 0
        while first < starts.count {
            var last = first
            while last + 1 < starts.count, starts[last + 1] <= starts[first] { last += 1 }
            let end = last + 1 < starts.count ? starts[last + 1] : 100
            let share = max(end - starts[first], 0) / Double(last - first + 1)
            for index in first...last {
                let start = starts[first] + share * Double(index - first)
                out.append(MapColumn(index: index, title: chapters[index].title, start: start, end: start + share))
            }
            first = last + 1
        }
        return out
    }

    /// The column holding a place in the book, in percent; nil with no place.
    static func column(at percent: Double?, in columns: [MapColumn]) -> Int? {
        guard let percent, !columns.isEmpty else { return nil }
        return (columns.last { $0.start <= percent } ?? columns.first)?.index
    }

    /// Each column's notes, by chapter index.
    static func notesByColumn(_ groups: [ClubNoteGroup]) -> [Int: [ClubNoteItem]] {
        var out: [Int: [ClubNoteItem]] = [:]
        for group in groups {
            guard let number = group.number else { continue }
            out[number - 1, default: []] += group.items
        }
        return out
    }

    /// Dots while no column passes the limit and every column's dots fit inside its box, else bars.
    static func drawsDots(_ byColumn: [Int: [ClubNoteItem]], widths: [CGFloat], boxHeight: CGFloat) -> Bool {
        byColumn.allSatisfy { index, notes in
            notes.count <= dotLimit
                && (notes.isEmpty || widths.indices.contains(index) && dotsFit(notes.count, width: widths[index], boxHeight: boxHeight))
        }
    }

    /// Each column's x and width: its share of the book over a minimum width, with gaps that shrink as columns multiply.
    static func frames(_ columns: [MapColumn], width: CGFloat) -> [ColumnFrame] {
        let count = columns.count
        guard count > 0 else { return [] }
        let gap: CGFloat = count > 24 ? 1 : count > 12 ? 2 : 4
        let minimum: CGFloat = count > 24 ? 2 : 6
        let available = max(width - gap * CGFloat(count - 1), 0)
        let spare = max(available - minimum * CGFloat(count), 0)
        let total = columns.reduce(0) { $0 + $1.weight }
        var x: CGFloat = 0
        return columns.map { column in
            let share = total > 0 ? column.weight / total : 1 / Double(count)
            let w = minimum + spare * share
            defer { x += w + gap }
            return ColumnFrame(x: x, w: w)
        }
    }

    static let dotSize: CGFloat = 7
    static let dotStep: CGFloat = 11

    /// Whether this many dots fit inside a box of this size, rows and all.
    static func dotsFit(_ count: Int, width: CGFloat, boxHeight: CGFloat) -> Bool {
        let rows = max(Int((boxHeight - 6 - dotSize) / dotStep) + 1, 0)
        return width >= 4 + dotSize && count <= dotsPerRow(width) * rows
    }

    private static func dotsPerRow(_ width: CGFloat) -> Int {
        max(Int((width - 8 + (dotStep - dotSize)) / dotStep), 1)
    }

    /// Where a column's nth dot sits, from the top-left of its box: rows fill from the bottom.
    static func dotOffset(_ index: Int, width: CGFloat, boxHeight: CGFloat) -> CGPoint {
        let perRow = dotsPerRow(width)
        return CGPoint(
            x: 4 + CGFloat(index % perRow) * dotStep,
            y: boxHeight - 6 - dotSize - CGFloat(index / perRow) * dotStep
        )
    }

    // MARK: - Which chapters open

    /// Every chapter under 30 notes; otherwise the nearest chapter with notes
    /// at or before the reader's, else the first.
    static func initialOpen(_ groups: [ClubNoteGroup], readerColumn: Int?) -> Set<String> {
        let total = groups.reduce(0) { $0 + $1.items.count }
        if total < openAllBelow { return Set(groups.map(\.id)) }
        return lead(groups, readerColumn: readerColumn).map { [$0] } ?? []
    }

    /// The chapter the rule leaves open, when it leaves only one: listed first.
    static func lead(_ groups: [ClubNoteGroup], readerColumn: Int?) -> String? {
        let total = groups.reduce(0) { $0 + $1.items.count }
        guard total >= openAllBelow else { return nil }
        let placed = groups.filter { $0.number != nil }
        if let readerColumn, let near = placed.last(where: { ($0.number ?? 0) - 1 <= readerColumn }) {
            return near.id
        }
        return (placed.first ?? groups.first)?.id
    }

    /// The open chapters once the groups change: the rule again when the chapters they are
    /// filed under changed, else the reader's folds, plus any new chapter while the rule opens every one.
    static func reopened(
        _ open: Set<String>?, was: [String], groups: [ClubNoteGroup], readerColumn: Int?, rekeyed: Bool
    ) -> Set<String>? {
        guard !groups.isEmpty else { return open }
        guard let open, !rekeyed else { return initialOpen(groups, readerColumn: readerColumn) }
        let fresh = Set(groups.map(\.id)).subtracting(was)
        let total = groups.reduce(0) { $0 + $1.items.count }
        return total < openAllBelow ? open.union(fresh) : open
    }

    /// The By chapter view's rows: book order, or the lead chapter first and the
    /// rest folded into one row until it is expanded.
    static func rows(_ groups: [ClubNoteGroup], lead: String?, othersExpanded: Bool) -> [NoteRow] {
        guard let lead, let first = groups.first(where: { $0.id == lead }) else {
            return groups.map(NoteRow.chapter)
        }
        let rest = groups.filter { $0.id != lead }
        guard !rest.isEmpty else { return [.chapter(first)] }
        return [.chapter(first)] + (othersExpanded ? rest.map(NoteRow.chapter) : [.others(count: rest.count)])
    }

    // MARK: - Filters

    /// Whether a note passes the colour filter and, while searching, matches in the chosen scope.
    static func matches(_ item: ClubNoteItem, _ filter: NoteFilter) -> Bool {
        if let colour = filter.colour, item.color != colour { return false }
        let query = filter.trimmedQuery
        guard !query.isEmpty else { return true }
        let passage = filter.scope != .notes && (item.text ?? "").localizedCaseInsensitiveContains(query)
        let note = filter.scope != .passages && visibleText(item.note).localizedCaseInsensitiveContains(query)
        return passage || note
    }

    /// The groups with only their matching notes, and none left empty.
    static func filtered(_ groups: [ClubNoteGroup], _ filter: NoteFilter) -> [ClubNoteGroup] {
        groups.compactMap { group in
            let items = group.items.filter { matches($0, filter) }
            return items.isEmpty ? nil : ClubNoteGroup(id: group.id, number: group.number, title: group.title, items: items)
        }
    }

    /// A note's text as the reader sees it: Markdown resolved, link addresses
    /// dropped, and nothing from inside a spoiler.
    static func visibleText(_ markdown: String?) -> String {
        visibleBlocks(markdown).map { String($0.characters) }.joined(separator: "\n")
    }

    /// A note's blocks with their inline formatting and links, and nothing from inside a spoiler.
    static func visibleBlocks(_ markdown: String?) -> [AttributedString] {
        guard let markdown = markdown?.nilIfBlank else { return [] }
        func prose(_ spans: [JournalSpan]) -> AttributedString {
            spans.reduce(into: AttributedString()) { out, span in
                switch span {
                case let .prose(text): out += JournalMarkdown.inline(text)
                case .spoiler: out += AttributedString(" ")
                }
            }
        }
        func lines(_ items: [[JournalSpan]]) -> AttributedString {
            items.enumerated().reduce(into: AttributedString()) { out, item in
                if item.offset > 0 { out += AttributedString("\n") }
                out += prose(item.element)
            }
        }
        return JournalMarkdown.blocks(markdown).map { block in
            switch block {
            case let .heading(_, spans), let .paragraph(spans), let .quote(spans): prose(spans)
            case let .bullets(items), let .numbered(items, _): lines(items)
            case let .code(source): AttributedString(source)
            case .rule: AttributedString()
            }
        }
    }

    /// A note's blocks while searching, formatting kept and the matches marked.
    static func markedNote(_ markdown: String, query: String, colour: Color) -> [AttributedString] {
        visibleBlocks(markdown).map { marked($0, query: query, colour: colour) }
    }

    // MARK: - Sorts

    /// The notes in one list, in the chosen order. Book order is the order they came in.
    static func sorted(_ items: [ClubNoteItem], by sort: NoteSort) -> [ClubNoteItem] {
        let indexed = Array(items.enumerated())
        func colourRank(_ item: ClubNoteItem) -> Int { colours.firstIndex(of: item.color) ?? colours.count }
        let ordered: [(offset: Int, element: ClubNoteItem)] = switch sort {
        case .bookOrder: indexed
        case .newest: indexed.sorted { ($0.element.createdAt, -$0.offset) > ($1.element.createdAt, -$1.offset) }
        case .oldest: indexed.sorted { ($0.element.createdAt, $0.offset) < ($1.element.createdAt, $1.offset) }
        case .colour: indexed.sorted { (colourRank($0.element), $0.offset) < (colourRank($1.element), $1.offset) }
        case .notesFirst:
            indexed.sorted { ($0.element.hasNote ? 0 : 1, $0.offset) < ($1.element.hasNote ? 0 : 1, $1.offset) }
        }
        return ordered.map(\.element)
    }

    // MARK: - Words

    /// `14 matches in 7 chapters`.
    static func summary(matches: Int, chapters: Int) -> String {
        "\(matches) \(matches == 1 ? "match" : "matches") in \(chapters) \(chapters == 1 ? "chapter" : "chapters")"
    }

    /// `27 other chapters`.
    static func othersLine(_ count: Int) -> String {
        "\(count) other \(count == 1 ? "chapter" : "chapters")"
    }

    /// `4 more chapters, no notes yet`; nil when every chapter has a note.
    static func trailingLine(chapters: Int, withNotes: Int) -> String? {
        let rest = chapters - withNotes
        guard rest > 0 else { return nil }
        return "\(rest) more \(rest == 1 ? "chapter" : "chapters"), no notes yet"
    }

    /// `Notes from 5 club members`, for a column's avatars.
    static func avatarsLabel(_ count: Int) -> String {
        count == 1 ? "Notes from 1 club member" : "Notes from \(count) club members"
    }

    /// The text with every match of the query marked in the given colour, underlined.
    static func marked(_ text: String, query: String, colour: Color) -> AttributedString {
        marked(AttributedString(text), query: query, colour: colour)
    }

    /// Marks matches the way `matches` finds them: case-insensitive, accents count.
    static func marked(_ text: AttributedString, query: String, colour: Color) -> AttributedString {
        var out = text
        let needle = query.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !needle.isEmpty else { return out }
        let plain = String(text.characters)
        var from = plain.startIndex
        while let range = plain.range(of: needle, options: .caseInsensitive, range: from..<plain.endIndex, locale: .current) {
            let lower = out.characters.index(out.startIndex, offsetBy: plain.distance(from: plain.startIndex, to: range.lowerBound))
            let upper = out.characters.index(lower, offsetBy: plain.distance(from: range.lowerBound, to: range.upperBound))
            out[lower..<upper].foregroundColor = colour
            out[lower..<upper].underlineStyle = .single
            from = range.upperBound
        }
        return out
    }
}

extension ClubNoteItem {
    var color: HighlightColor {
        switch self {
        case let .theirs(note): note.color
        case let .mine(highlight): highlight.color
        }
    }

    var text: String? {
        switch self {
        case let .theirs(note): note.text
        case let .mine(highlight): highlight.text
        }
    }

    var note: String? {
        switch self {
        case let .theirs(note): note.note
        case let .mine(highlight): highlight.note
        }
    }

    var createdAt: Int64 {
        switch self {
        case let .theirs(note): note.createdAt
        case let .mine(highlight): highlight.createdAt
        }
    }

    var hasNote: Bool { note?.nilIfBlank != nil }

    /// The author, for map avatars; nil for your own.
    var clubmate: ClubPerson? {
        if case let .theirs(note) = self { return note.author }
        return nil
    }
}
