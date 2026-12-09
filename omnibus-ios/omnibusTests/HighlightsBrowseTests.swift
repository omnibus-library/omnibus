//  HighlightsBrowseTests.swift
//  The Highlights tab's own state: which rows start open, what opening and folding do,
//  and where a jump from the map lands.

import Foundation
import Testing

@testable import omnibus

@Suite("Highlights rows")
struct HighlightsRowsTests {
    @Test("starts every chapter with highlights, and the groups, open under 30 highlights")
    func startsEveryChapterAndTheGroupsOpenUnder30() {
        let browse = HighlightsBrowse(map: aMap([26: 10, 28: 10], unplaced: 5), readingColumn: 27)

        #expect(browse.isOpen(.chapter(26)))
        #expect(browse.isOpen(.chapter(28)))
        #expect(browse.isOpen(.pdfPages))
        #expect(browse.isOpen(.unplaced))
        #expect(!browse.isOpen(.chapter(3)))
    }

    @Test("starts only the open rule's chapter, with the groups closed, at 30 highlights")
    func startsOnlyTheRulesChapterAt30() {
        let browse = HighlightsBrowse(map: aMap([26: 15, 28: 15]), readingColumn: 27)

        #expect(browse.isOpen(.chapter(26)))
        #expect(!browse.isOpen(.chapter(28)))
        #expect(!browse.isOpen(.pdfPages))
        #expect(!browse.isOpen(.unplaced))
    }

    @Test("starts with the fold closed")
    func startsWithTheFoldClosed() {
        let browse = HighlightsBrowse(map: aMap([26: 15, 28: 15]), readingColumn: 27)

        #expect(!browse.foldOpen)
    }

    @Test("toggles one row and leaves the others")
    func togglesOneRowAndLeavesTheOthers() {
        var browse = HighlightsBrowse(map: aMap([26: 15, 28: 15]), readingColumn: 27)

        browse.toggle(.chapter(28))
        #expect(browse.isOpen(.chapter(28)))
        #expect(browse.isOpen(.chapter(26)))

        browse.toggle(.chapter(26))
        #expect(!browse.isOpen(.chapter(26)))
        browse.toggle(.chapter(28))
        #expect(!browse.isOpen(.chapter(28)))
    }

    @Test("toggles the fold")
    func togglesTheFold() {
        var browse = HighlightsBrowse(map: aMap([26: 15, 28: 15]), readingColumn: 27)

        browse.toggleFold()
        #expect(browse.foldOpen)
        browse.toggleFold()
        #expect(!browse.foldOpen)
    }

    @Test("lists the open rule's chapter alone, the rest folded")
    func listsTheOpenRulesChapterAloneWithTheRestFolded() {
        let map = aMap([26: 15, 28: 15])
        let browse = HighlightsBrowse(map: map, readingColumn: 27)

        let rows = browse.rows(in: map)

        #expect(rows.lead.map { $0.index } == [26])
        #expect(rows.folded.map { $0.index } == [28])
    }

    @Test("keeps its rows when a later list of highlights would have the rule open another chapter")
    func keepsItsRowsWhenALaterListWouldOpenAnotherChapter() {
        let browse = HighlightsBrowse(map: aMap([26: 15, 28: 15]), readingColumn: 27)
        let later = aMap([10: 40, 26: 15, 28: 15])

        #expect(browse.rows(in: later).lead.map { $0.index } == [26])
    }
}

@Suite("Highlights jump")
struct HighlightsJumpTests {
    /// 28 chapters of two highlights each: the reader's chapter leads, the other 27 fold.
    private let long = aMap(Dictionary(uniqueKeysWithValues: (0..<28).map { ($0, 2) }))

    @Test("opens a folded chapter and the fold, and lands on its row")
    func opensAFoldedChapterAndTheFoldAndLandsOnItsRow() {
        var browse = HighlightsBrowse(map: long, readingColumn: 27)

        let target = browse.jump(to: 3, in: long)

        #expect(target == .row(.chapter(3)))
        #expect(browse.isOpen(.chapter(3)))
        #expect(browse.foldOpen)
    }

    @Test("opens a closed chapter that already leads without opening the fold")
    func opensAClosedChapterThatAlreadyLeadsWithoutTheFold() {
        var browse = HighlightsBrowse(map: long, readingColumn: 27)
        browse.toggle(.chapter(27))
        #expect(!browse.isOpen(.chapter(27)))

        let target = browse.jump(to: 27, in: long)

        #expect(target == .row(.chapter(27)))
        #expect(browse.isOpen(.chapter(27)))
        #expect(!browse.foldOpen)
    }

    @Test("lands nowhere for a chapter with no highlights")
    func landsNowhereForAChapterWithNoHighlights() {
        let map = aMap([26: 15, 28: 15])
        var browse = HighlightsBrowse(map: map, readingColumn: 27)

        #expect(browse.jump(to: 5, in: map) == nil)
        #expect(!browse.foldOpen)
    }
}
