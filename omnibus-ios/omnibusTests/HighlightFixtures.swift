//  HighlightFixtures.swift
//  Builders for highlights, table-of-contents entries and maps, so a Highlights-tab
//  test names only the fields it is about.

import Foundation

@testable import omnibus

func aHighlight(
    id: Int64 = 1, color: HighlightColor = .amber, anchor: String? = nil, spine: Int64? = nil,
    createdAt: Int64 = 0, text: String? = nil, note: String? = nil, clientID: String? = nil
) -> Highlight {
    Highlight(
        id: id, bookUUID: "book", epubCFIRange: anchor, color: color, note: note, text: text,
        clientID: clientID, createdAt: createdAt, spineIndex: spine
    )
}

/// A highlight in spine document `spine`, `at` steps into it.
func onSpine(_ id: Int64, _ spine: Int64, at: Int = 2) -> Highlight {
    aHighlight(
        id: id, anchor: "epubcfi(/6/\((spine + 1) * 2)!/4/\(at),/1:0,/1:5)", spine: spine,
        createdAt: id
    )
}

/// A highlight a PDF reader made on 0-based `page`.
func onPage(_ id: Int64, _ page: Int64) -> Highlight {
    aHighlight(id: id, anchor: "pdf:\(page)", spine: page)
}

func ids(_ list: [Highlight]) -> [Int64] {
    list.map { $0.id }
}

/// Table-of-contents entries from a title, the spine document it starts in and its percent of the book.
func toc(_ entries: (title: String, spine: Int64, percent: Double)...) -> [AlignmentEbookChapter] {
    entries.map {
        AlignmentEbookChapter(title: $0.title, percent: $0.percent, spineIndex: $0.spine, anchorPath: nil)
    }
}

func epubStructure(_ entries: (title: String, spine: Int64, percent: Double)...) -> BookStructure {
    BookStructure(format: .epub, chapters: entries.map {
        AlignmentEbookChapter(title: $0.title, percent: $0.percent, spineIndex: $0.spine, anchorPath: nil)
    })
}

func pdfStructure(_ entries: (title: String, spine: Int64, percent: Double)...) -> BookStructure {
    BookStructure(format: .pdf, chapters: entries.map {
        AlignmentEbookChapter(title: $0.title, percent: $0.percent, spineIndex: $0.spine, anchorPath: nil)
    })
}

/// The chapters route's answer for a book with text and `entries` as its table of contents.
func chapterList(
    spineCount: Int64, _ entries: [(title: String, spine: Int64)] = [], hasText: Bool = true
) -> ChapterList {
    ChapterList(
        hasText: hasText, spineCount: spineCount,
        chapters: entries.enumerated().map {
            ChapterListEntry(ordinal: Int64($0.offset), title: $0.element.title, spineIndex: $0.element.spine)
        }
    )
}

/// A 40-chapter map holding `counts[i]` highlights in chapter `i`, plus `unplaced` outside the columns.
func aMap(_ counts: [Int: Int], unplaced: Int = 0) -> BookMap {
    func some(_ count: Int, from base: Int64) -> [Highlight] {
        (0..<count).map { aHighlight(id: base + Int64($0)) }
    }
    return BookMap(
        columns: (0..<40).map { index in
            MapColumn(
                index: index, title: "Chapter \(index + 1)", weight: 2.5,
                highlights: some(counts[index] ?? 0, from: Int64(index) * 1000)
            )
        },
        marks: .dots, unplaced: some(unplaced, from: 99_000), pdfPages: []
    )
}
