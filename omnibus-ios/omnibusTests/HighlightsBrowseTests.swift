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

@Suite("Highlights All view")
struct HighlightsAllViewTests {
    @Test("a jump in the All view switches to book order and lands on the chapter's first highlight")
    func aJumpInAllSwitchesToBookOrderAndLandsOnTheChaptersFirstHighlight() {
        let map = aMap([5: 3, 9: 3])
        var browse = HighlightsBrowse(map: map, readingColumn: 9)
        browse.view = .all
        browse.sort = .newest

        let target = browse.jump(to: 5, in: map)

        #expect(target == .highlight(5000))
        #expect(browse.sort == .book)
    }

    @Test("a jump in the All view leaves the rows as they were")
    func aJumpInAllLeavesTheRowsAsTheyWere() {
        let map = aMap([5: 15, 9: 15])
        var browse = HighlightsBrowse(map: map, readingColumn: 9)
        browse.view = .all

        _ = browse.jump(to: 5, in: map)

        #expect(!browse.isOpen(.chapter(5)))
        #expect(!browse.foldOpen)
    }

    @Test("lists every chapter with a match when the leading chapter has none of the chosen colour")
    func listsEveryFilledChapterWhenTheLeadChapterHasNoneOfTheChosenColour() {
        let browse = HighlightsBrowse(map: aMap([26: 15, 28: 15]), readingColumn: 27)
        let rose = aMap([28: 4, 30: 2])

        let rows = browse.rows(in: rose)

        #expect(rows.lead.map { $0.index } == [28, 30])
        #expect(rows.folded.isEmpty)
    }
}

@Suite("Highlights search state")
struct HighlightsSearchStateTests {
    /// 30 highlights, so only the reader's chapter, 26, starts open.
    private let map = aMap([26: 15, 28: 15])

    private func searching(_ browse: HighlightsBrowse, for query: String) -> HighlightsBrowse {
        var next = browse
        next.filter.query = query
        return next
    }

    @Test("is searching once the query holds more than whitespace")
    func isSearchingOnceTheQueryHoldsMoreThanWhitespace() {
        let browse = HighlightsBrowse(map: map, readingColumn: 27)

        #expect(!browse.isSearching)
        #expect(!searching(browse, for: "  ").isSearching)
        #expect(searching(browse, for: "fire").isSearching)
    }

    @Test("opens every row while searching")
    func opensEveryRowWhileSearching() {
        let browse = searching(HighlightsBrowse(map: map, readingColumn: 27), for: "fire")

        #expect(browse.isOpen(.chapter(26)))
        #expect(browse.isOpen(.chapter(28)))
        #expect(browse.isOpen(.unplaced))
    }

    @Test("lists every chapter with a match, none folded, whatever the open rule chose")
    func listsEveryChapterWithAMatchNoneFolded() {
        let browse = searching(HighlightsBrowse(map: map, readingColumn: 27), for: "fire")

        let rows = browse.rows(in: map)

        #expect(rows.lead.map { $0.index } == [26, 28])
        #expect(rows.folded.isEmpty)
    }

    @Test("keeps a row the reader closed shut while the query changes")
    func keepsARowTheReaderClosedShutWhileTheQueryChanges() {
        var browse = searching(HighlightsBrowse(map: map, readingColumn: 27), for: "fire")

        browse.toggle(.chapter(26))
        browse = searching(browse, for: "fires")

        #expect(!browse.isOpen(.chapter(26)))
        #expect(browse.isOpen(.chapter(28)))
    }

    @Test("clearing the search empties the query and restores the rows the tab opened with")
    func clearingTheSearchEmptiesTheQueryAndRestoresTheRowsTheTabOpenedWith() {
        var browse = HighlightsBrowse(map: map, readingColumn: 27)
        browse.toggle(.chapter(28))
        browse.toggleFold()
        browse = searching(browse, for: "fire")
        browse.toggle(.chapter(26))

        browse.clearSearch()

        #expect(browse.filter.query.isEmpty)
        #expect(!browse.isSearching)
        #expect(browse.isOpen(.chapter(26)))
        #expect(!browse.isOpen(.chapter(28)))
        #expect(!browse.foldOpen)
    }

    @Test("clearing the search keeps the colour and scope the reader chose")
    func clearingTheSearchKeepsTheColourAndScope() {
        var browse = HighlightsBrowse(map: map, readingColumn: 27)
        browse.filter = HighlightFilter(color: .rose, scope: .notes, query: "fire")

        browse.clearSearch()

        #expect(browse.filter == HighlightFilter(color: .rose, scope: .notes, query: ""))
    }
}

@Suite("Highlights empty chapters")
struct HighlightsEmptyChaptersTests {
    private let map = aMap([26: 15, 28: 15])

    @Test("counts the chapters with nothing yet when nothing narrows the list")
    func countsTheChaptersWithNothingYetWhenNothingNarrowsTheList() {
        #expect(HighlightsBrowse(map: map, readingColumn: 27).countsEmptyChapters)
    }

    @Test("leaves them out while a colour is chosen, since they hold other colours")
    func leavesThemOutWhileAColourIsChosen() {
        var browse = HighlightsBrowse(map: map, readingColumn: 27)
        browse.filter.color = .rose

        #expect(!browse.countsEmptyChapters)
    }

    @Test("leaves them out while a search is narrowing the list")
    func leavesThemOutWhileASearchIsNarrowingTheList() {
        var browse = HighlightsBrowse(map: map, readingColumn: 27)
        browse.filter.query = "fire"

        #expect(!browse.countsEmptyChapters)
    }

    @Test("counts them again once the colour is cleared")
    func countsThemAgainOnceTheColourIsCleared() {
        var browse = HighlightsBrowse(map: map, readingColumn: 27)
        browse.filter.color = .rose
        browse.filter.color = nil

        #expect(browse.countsEmptyChapters)
    }
}
