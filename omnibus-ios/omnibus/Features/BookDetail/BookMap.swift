//  BookMap.swift
//  The Highlights tab's book map as pure rules: the columns a book's structure gives, the column
//  each highlight sits in, dots or bars, which chapters start open, and where the reader's
//  marker goes. Ported from the web client's `bookMap.ts`, so both place a passage in one chapter.

import Foundation

/// The book's columns, every fallback already turned into chapter entries — the alignment's own
/// type, as the web's `Chapter` is.
struct BookStructure: Equatable {
    enum Format: Equatable { case epub, pdf }

    var format: Format
    var chapters: [AlignmentEbookChapter]
}

struct MapColumn: Equatable, Identifiable {
    /// 0-based; the key for open state.
    var index: Int
    var title: String
    /// This column's share of the map; every column's weight sums to 100.
    var weight: Double
    /// In book order.
    var highlights: [Highlight]

    var id: Int { index }
}

struct BookMap: Equatable {
    enum Marks: Equatable { case dots, bars }

    var columns: [MapColumn]
    var marks: Marks
    /// Highlights with no readable place, in book order.
    var unplaced: [Highlight]
    /// A PDF-anchored highlight in a book whose map is the EPUB's, in book order.
    var pdfPages: [Highlight]

    /// The columns that hold highlights, in book order.
    var filled: [MapColumn] { columns.filter { !$0.highlights.isEmpty } }

    /// Every highlight the map holds, placed or not.
    var total: Int {
        columns.reduce(0) { $0 + $1.highlights.count } + unplaced.count + pdfPages.count
    }
}

struct ReaderMark: Equatable {
    /// 0-based: the column the shown position falls in.
    var column: Int
    /// How far through that column the marker sits, 0 to 100.
    var fill: Double
    /// The whole-book percent, rounded for "You · N%".
    var percent: Int
}

/// The size, spacing and wrapping of a column's dots.
struct DotLayout: Equatable {
    var size: Double
    var gap: Double
    /// How many dots stand side by side, at least one.
    var perRow: Int

    /// How tall `count` dots stand, wrapped to `perRow` a row.
    func height(for count: Int) -> Double {
        let rows = (max(count, 0) + perRow - 1) / perRow
        return Double(rows) * size + Double(max(rows - 1, 0)) * gap
    }
}

/// What the tab can say about the book's structure yet.
enum HighlightsStructure: Equatable {
    case waiting
    case failed
    /// A book with no text, or only one document: no map, a plain list.
    case unmapped
    case ready(BookStructure)

    /// The chapters a card's footer names its place by: the map's own once there is one, so a card and
    /// its column agree.
    func footerChapters(alignment: [AlignmentEbookChapter]) -> [AlignmentEbookChapter] {
        if case .ready(let structure) = self { return structure.chapters }
        return alignment
    }
}

enum BookMapRules {
    /// The map draws dots until a column holds more highlights than this, then bars.
    static let dotLimit = 12
    /// Under this many highlights in a book, every chapter that has some starts open.
    static let openAllBelow = 30
    /// The pages in one column of a PDF without an outline.
    static let pagesPerRange: Int64 = 25
    /// A map needs at least this many columns; fewer is a single-document book.
    private static let minColumns = 2
    /// Up to this many columns each is numbered where its number fits; past it only the first and last are.
    private static let numberEveryColumnUpTo = 12
    /// How much of the map, in percent, each digit of a column's number needs under it.
    private static let weightPerDigit = 4.0

    // MARK: - Structure

    /// The columns for a book: the alignment's table of contents, else the chapters route's table of
    /// contents or outline, else one section per spine document (EPUB) or 25-page ranges (PDF). Each
    /// needs two entries to count. `nil` for a book with no text or a single document, which gets no map.
    static func structure(
        toc: [AlignmentEbookChapter], list: ChapterList, hasEpub: Bool
    ) -> BookStructure? {
        if toc.count >= minColumns { return BookStructure(format: .epub, chapters: toc) }
        guard list.hasText else { return nil }
        // An outline may arrive out of page order.
        let listed = list.chapters
            .sorted { ($0.spineIndex, $0.ordinal) < ($1.spineIndex, $1.ordinal) }
            .map { entry(title: $0.title, spineIndex: $0.spineIndex, spineCount: list.spineCount) }
        let fallback = hasEpub ? sections(count: list.spineCount) : pageRanges(count: list.spineCount)
        let chapters = listed.count >= minColumns ? listed : fallback
        guard chapters.count >= minColumns else { return nil }
        return BookStructure(format: hasEpub ? .epub : .pdf, chapters: chapters)
    }

    private static func entry(title: String, spineIndex: Int64, spineCount: Int64) -> AlignmentEbookChapter {
        AlignmentEbookChapter(
            title: title, percent: Double(spineIndex) / Double(max(spineCount, 1)) * 100,
            spineIndex: spineIndex, anchorPath: nil
        )
    }

    private static func sections(count: Int64) -> [AlignmentEbookChapter] {
        (0..<max(count, 0)).map { entry(title: "Section \($0 + 1)", spineIndex: $0, spineCount: count) }
    }

    private static func pageRanges(count: Int64) -> [AlignmentEbookChapter] {
        let ranges = (max(count, 0) + pagesPerRange - 1) / pagesPerRange
        return (0..<ranges).map { range in
            let first = range * pagesPerRange
            let last = min(first + pagesPerRange, count)
            return entry(title: "Pages \(first + 1)\u{2013}\(last)", spineIndex: first, spineCount: count)
        }
    }

    /// What the tab shows of the book's structure. A map needs both chapter reads and the reader's
    /// position, which the open rule and the marker are taken from and never retaken; a book that will
    /// not get a map does not wait for the position.
    static func tabStructure(
        hasText: Bool, hasEpub: Bool, chapters: [AlignmentEbookChapter], chaptersAnswer: ReadAnswer,
        list: ChapterList?, listAnswer: ReadAnswer, progress: ReadAnswer
    ) -> HighlightsStructure {
        guard hasText else { return .unmapped }
        if chaptersAnswer == .waiting || listAnswer == .waiting { return .waiting }
        if chaptersAnswer == .failed || listAnswer == .failed { return .failed }
        guard let list, let built = structure(toc: chapters, list: list, hasEpub: hasEpub) else {
            return .unmapped
        }
        return progress == .waiting ? .waiting : .ready(built)
    }

    // MARK: - Columns

    /// The bar's weights for each chapter: its span up to the next one's start, the first starting the
    /// book however late its chapter opens.
    private static func spans(_ chapters: [AlignmentEbookChapter]) -> [Double] {
        let starts = chapters.enumerated().map { $0.offset == 0 ? 0 : $0.element.percent }
        return starts.enumerated().map { index, start in
            (index + 1 < starts.count ? starts[index + 1] : 100) - start
        }
    }

    /// The chapters' spans, with entries opening in one spine document sharing its span evenly.
    private static func columnWeights(_ chapters: [AlignmentEbookChapter]) -> [Double] {
        let own = spans(chapters)
        var runs: [[Double]] = []
        for (index, chapter) in chapters.enumerated() {
            let shares = index > 0 && chapter.spineIndex != nil
                && chapters[index - 1].spineIndex == chapter.spineIndex
            if shares, !runs.isEmpty {
                runs[runs.count - 1].append(own[index])
            } else {
                runs.append([own[index]])
            }
        }
        return runs.flatMap { run in
            [Double](repeating: run.reduce(0, +) / Double(run.count), count: run.count)
        }
    }

    private enum Place {
        case column(Int)
        case pdfPages
        case unplaced
    }

    /// Where an anchor sits: a column, the PDF pages group for a PDF anchor in an EPUB's map, or nowhere.
    private static func place(_ anchor: String?, in structure: BookStructure) -> Place {
        guard let anchor else { return .unplaced }
        let page = PDFAnchor.page(of: anchor)
        switch structure.format {
        case .pdf:
            guard let page else { return .unplaced }
            let covering = structure.chapters.lastIndex { ($0.spineIndex ?? .max) <= Int64(page) }
            return .column(covering ?? 0)
        case .epub:
            if page != nil { return .pdfPages }
            guard ChapterLocator.spineIndex(cfi: anchor) != nil else { return .unplaced }
            return .column(ChapterLocator.chapterIndex(chapters: structure.chapters, cfi: anchor) ?? 0)
        }
    }

    /// Puts each highlight in its column, or in unplaced or PDF pages, and picks the marks.
    static func build(
        _ highlights: [Highlight], structure: BookStructure, index: HighlightIndex? = nil
    ) -> BookMap {
        let weights = columnWeights(structure.chapters)
        var columns = structure.chapters.enumerated().map { index, chapter in
            MapColumn(
                index: index,
                title: chapter.title.nilIfBlank ?? "Section \((chapter.spineIndex ?? Int64(index)) + 1)",
                weight: weights[index], highlights: []
            )
        }
        var unplaced: [Highlight] = []
        var pdfPages: [Highlight] = []
        for highlight in HighlightList.sorted(highlights, by: .book, index: index) {
            switch place(highlight.epubCFIRange, in: structure) {
            case .column(let index) where columns.indices.contains(index):
                columns[index].highlights.append(highlight)
            case .pdfPages:
                pdfPages.append(highlight)
            default:
                unplaced.append(highlight)
            }
        }
        let crowded = columns.contains { $0.highlights.count > dotLimit }
        return BookMap(columns: columns, marks: crowded ? .bars : .dots, unplaced: unplaced, pdfPages: pdfPages)
    }

    // MARK: - Open rows

    /// The chapters that start open; `position` is the reader's 0-based column, or `nil` when unknown.
    static func initialOpen(_ map: BookMap, position: Int?) -> Set<Int> {
        let filled = map.filled
        if map.total < openAllBelow { return Set(filled.map { $0.index }) }
        let before = position.flatMap { position in filled.lastIndex { $0.index <= position } }
        guard let start = before.map({ filled[$0] }) ?? filled.first else { return [] }
        return [start.index]
    }

    /// The rows to list: the one open chapter alone with the rest folded, else every chapter with highlights.
    static func rows(_ map: BookMap, open: Set<Int>) -> (lead: [MapColumn], folded: [MapColumn]) {
        let filled = map.filled
        guard open.count == 1, let only = filled.first(where: { open.contains($0.index) }) else {
            return (filled, [])
        }
        return ([only], filled.filter { $0.index != only.index })
    }

    // MARK: - The reader's marker

    /// The reading position the marker is placed by: the saved CFI, else the one the server derived for
    /// a percent-only save — and none while the percent is a listening one.
    static func readingCFI(listening: Bool, cfi: String?, derived: String?) -> String? {
        listening ? nil : (cfi ?? derived)
    }

    /// Where the marker sits. `percent` is the whole-book percent the page shows, and `readingCFI` the
    /// reading position it came from — absent when the percent is a listening one.
    static func readerMark(
        _ structure: BookStructure, percent: Double?, readingCFI: String?
    ) -> ReaderMark? {
        guard let percent else { return nil }
        let chapters = structure.chapters
        let byCFI = readingCFI.flatMap { ChapterLocator.chapterIndex(chapters: chapters, cfi: $0) }
        let column = byCFI ?? max(chapters.lastIndex { $0.percent <= percent } ?? 0, 0)
        return ReaderMark(
            column: column, fill: fill(of: column, in: chapters, at: percent), percent: Int(percent.rounded())
        )
    }

    /// How much of `column` the book's `percent` has covered: all of the chapters behind it, none of those ahead.
    private static func fill(of column: Int, in chapters: [AlignmentEbookChapter], at percent: Double) -> Double {
        let starts = chapters.enumerated().map { $0.offset == 0 ? 0 : $0.element.percent }
        let current = percent >= 100 ? -1 : (starts.lastIndex { $0 <= percent } ?? -1)
        if percent >= 100 || column < current { return 100 }
        if column > current { return 0 }
        let weight = (column + 1 < starts.count ? starts[column + 1] : 100) - starts[column]
        guard weight > 0 else { return 100 }
        return min(max((percent - starts[column]) / weight * 100, 0), 100)
    }

    // MARK: - Drawing

    /// How many highlights each colour has, in the palette's order, without the colours with none.
    static func colorMix(_ highlights: [Highlight]) -> [(color: HighlightColor, count: Int)] {
        HighlightColor.allCases
            .map { color in (color: color, count: highlights.filter { $0.color == color }.count) }
            .filter { $0.count > 0 }
    }

    /// The biggest a dot is drawn, and the smallest it shrinks to in a column too narrow for full-size ones.
    static let dotMaxSize = 6.0
    static let dotMinSize = 2.0
    /// Room kept clear round a column's dots, in the width and the height.
    static let dotInset = 2.0

    /// How the dots of a column `width` wide and `height` high are sized and wrapped: the largest dots
    /// that fit `count` of them on the plate, so up to `dotLimit` always do. Whether the map draws dots
    /// at all is the count rule alone, the same at every width.
    static func dotLayout(count: Int, width: Double, height: Double) -> DotLayout {
        var size = dotMaxSize
        while true {
            let gap = size / 2
            let layout = DotLayout(
                size: size, gap: gap, perRow: max(1, Int((width - dotInset + gap) / (size + gap)))
            )
            if size <= dotMinSize || layout.height(for: count) <= height - dotInset { return layout }
            size -= 0.5
        }
    }

    /// The columns that carry their 1-based number under them; the first and last always do.
    static func numberedColumns(weights: [Double]) -> Set<Int> {
        let everyColumn = weights.count <= numberEveryColumnUpTo
        var numbered: Set<Int> = []
        for (index, weight) in weights.enumerated() {
            let fits = weight >= Double(String(index + 1).count) * weightPerDigit
            let edge = index == 0 || index == weights.count - 1
            if edge || (everyColumn && fits) { numbered.insert(index) }
        }
        return numbered
    }

    /// What a column or a row is called to a screen reader: its title and how many highlights it holds,
    /// led by where the reader is when it is theirs.
    static func chapterLabel(_ title: String, highlights: Int, reading: Bool = false) -> String {
        let label = "\(title), \(StatsFormat.counted(Int64(highlights), "highlight"))"
        return reading ? "Reading now, \(label)" : label
    }
}
