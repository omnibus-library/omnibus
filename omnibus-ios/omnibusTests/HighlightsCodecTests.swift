//  HighlightsCodecTests.swift
//  What the Highlights tab reads off the wire: where a highlight sits in the
//  book, and the chapters route's table of contents.

import Foundation
import Testing

@testable import omnibus

private func decode<T: Decodable>(_ type: T.Type, _ json: String) throws -> T {
    try JSONDecoder().decode(type, from: Data(json.utf8))
}

@Suite("Highlight placement wire contract")
struct HighlightPlacementCodecTests {
    @Test("a placed highlight carries its document, chapter and percent")
    func decodesPlacementFields() throws {
        let highlight = try decode(
            Highlight.self,
            """
            {"id":7,"book_uuid":"b","epub_cfi_range":"epubcfi(/6/14!/4/2)","color":"rose",
             "note":null,"text":"kept","client_id":null,"created_at":100,
             "spine_index":6,"chapter_title":"The Burning","percent_through_book":61.5}
            """
        )

        #expect(highlight.spineIndex == 6)
        #expect(highlight.chapterTitle == "The Burning")
        #expect(highlight.percentThroughBook == 61.5)
    }

    @Test("a highlight from an older server, or the replica, decodes the placement as nil")
    func decodesMissingPlacementAsNil() throws {
        let highlight = try decode(
            Highlight.self,
            """
            {"id":7,"book_uuid":"b","epub_cfi_range":null,"color":"amber",
             "note":null,"text":null,"client_id":null,"created_at":100}
            """
        )

        #expect(highlight.spineIndex == nil)
        #expect(highlight.chapterTitle == nil)
        #expect(highlight.percentThroughBook == nil)
    }

    @Test("an unplaced highlight the server sent nulls for decodes the placement as nil")
    func decodesNullPlacementAsNil() throws {
        let highlight = try decode(
            Highlight.self,
            """
            {"id":7,"book_uuid":"b","epub_cfi_range":null,"color":"amber",
             "note":null,"text":null,"client_id":null,"created_at":100,
             "spine_index":null,"chapter_title":null,"percent_through_book":null}
            """
        )

        #expect(highlight.spineIndex == nil)
        #expect(highlight.percentThroughBook == nil)
    }

    @Test("a highlight round-trips through the replica with its placement")
    func roundTripsPlacement() throws {
        let original = Highlight(
            id: 1, bookUUID: "b", epubCFIRange: nil, color: .blue, note: nil, text: nil,
            clientID: nil, createdAt: 5, spineIndex: 3, chapterTitle: "Three",
            percentThroughBook: 40
        )

        let stored = try JSONEncoder().encode(original)
        let restored = try JSONDecoder().decode(Highlight.self, from: stored)

        #expect(restored == original)
    }
}

@Suite("Chapter list wire contract")
struct ChapterListCodecTests {
    @Test("the chapters route's table of contents decodes with its spine count")
    func decodesChapterList() throws {
        let list = try decode(
            ChapterList.self,
            """
            {"book_uuid":"b","has_text":true,"spine_count":12,
             "chapters":[{"ordinal":0,"title":"One","spine_index":2}]}
            """
        )

        #expect(list.hasText)
        #expect(list.spineCount == 12)
        #expect(list.chapters.count == 1)
        #expect(list.chapters.first?.spineIndex == 2)
        #expect(list.chapters.first?.title == "One")
    }

    @Test("a book with no text decodes with an empty list")
    func decodesBookWithoutText() throws {
        let list = try decode(
            ChapterList.self,
            #"{"book_uuid":"b","has_text":false,"spine_count":0,"chapters":[]}"#
        )

        #expect(!list.hasText)
        #expect(list.spineCount == 0)
        #expect(list.chapters.isEmpty)
    }
}
