//  HighlightListTests.swift
//  How the Highlights tab orders and narrows its list. Ported from the web client's
//  `highlightList.test.ts`.

import Foundation
import Testing

@testable import omnibus

private func cfi(_ docSteps: String) -> String {
    "epubcfi(/6/6!\(docSteps),/1:0,/1:5)"
}

@Suite("Highlight sorts")
struct HighlightSortTests {
    @Test("orders two highlights in one document by position not creation time")
    func ordersTwoHighlightsInOneDocumentByPositionNotCreationTime() {
        let later = aHighlight(id: 1, anchor: cfi("/4/10"), spine: 2, createdAt: 100)
        let earlier = aHighlight(id: 2, anchor: cfi("/4/2"), spine: 2, createdAt: 300)

        #expect(ids(HighlightList.sorted([later, earlier], by: .book)) == [2, 1])
    }

    @Test("sorts an unreadable position after the readable ones in its document")
    func sortsAnUnreadablePositionAfterTheReadableOnesInItsDocument() {
        let a = aHighlight(id: 1, anchor: cfi("/4/10"), spine: 2, createdAt: 1)
        let pdf = aHighlight(id: 2, anchor: "pdf:2", spine: 2, createdAt: 2)
        let c = aHighlight(id: 3, anchor: cfi("/4/2"), spine: 2, createdAt: 3)

        #expect(ids(HighlightList.sorted([a, pdf, c], by: .book)) == [3, 1, 2])
    }

    @Test("puts highlights without a spine index last in book order")
    func putsHighlightsWithoutASpineIndexLastInBookOrder() {
        let list = [
            aHighlight(id: 1, createdAt: 50),
            aHighlight(id: 2, createdAt: 40),
            aHighlight(id: 3, anchor: cfi("/4/2"), spine: 5),
            aHighlight(id: 4, anchor: cfi("/4/2"), spine: 1),
        ]

        #expect(ids(HighlightList.sorted(list, by: .book)) == [4, 3, 2, 1])
    }

    @Test("reads a row's document off its CFI when the server sent no spine index")
    func readsARowsDocumentOffItsCFIWhenTheServerSentNoSpineIndex() {
        let later = aHighlight(id: 1, anchor: "epubcfi(/6/22!/4/2,/1:0,/1:5)", createdAt: 1)
        let earlier = aHighlight(id: 2, anchor: "epubcfi(/6/4!/4/20,/1:0,/1:5)", createdAt: 2)

        #expect(ids(HighlightList.sorted([later, earlier], by: .book)) == [2, 1])
    }

    @Test("sets a row with no spine index among the rows that have one by its CFI")
    func setsARowWithNoSpineIndexAmongTheRowsThatHaveOneByItsCFI() {
        let placed = aHighlight(id: 1, anchor: cfi("/4/2"), spine: 5)
        let offline = aHighlight(id: 2, anchor: "epubcfi(/6/8!/4/2,/1:0,/1:5)")
        let first = aHighlight(id: 3, anchor: cfi("/4/2"), spine: 1)

        #expect(ids(HighlightList.sorted([placed, offline, first], by: .book)) == [3, 2, 1])
    }

    @Test("sorts the same from an index built once as from one built per call")
    func sortsTheSameFromAnIndexBuiltOnce() {
        let list = [
            aHighlight(id: 1, anchor: cfi("/4/10"), spine: 2, createdAt: 100),
            aHighlight(id: 2, anchor: "epubcfi(/6/4!/4/2,/1:0,/1:5)", createdAt: 5),
            aHighlight(id: 3, anchor: cfi("/4/2"), spine: 2, createdAt: 300),
        ]

        let once = HighlightList.sorted(list, by: .book, index: HighlightIndex(list))

        #expect(ids(once) == ids(HighlightList.sorted(list, by: .book)))
        #expect(ids(once) == [2, 3, 1])
    }

    @Test("orders by creation time for newest and oldest", arguments: [
        (HighlightSort.newest, [3, 2, 1]), (HighlightSort.oldest, [1, 2, 3]),
    ])
    func ordersByCreationTime(_ sort: HighlightSort, _ expected: [Int]) {
        let list = [
            aHighlight(id: 2, createdAt: 300),
            aHighlight(id: 1, createdAt: 100),
            aHighlight(id: 3, createdAt: 300),
        ]

        #expect(ids(HighlightList.sorted(list, by: sort)).map { Int($0) } == expected)
    }

    @Test("orders by colour then book order")
    func ordersByColourThenBookOrder() {
        let list = [
            aHighlight(id: 1, color: .violet, spine: 1),
            aHighlight(id: 2, color: .amber, spine: 4),
            aHighlight(id: 3, color: .amber, spine: 2),
            aHighlight(id: 4, color: .green, spine: 3),
        ]

        #expect(ids(HighlightList.sorted(list, by: .color)) == [3, 2, 4, 1])
    }

    @Test("puts highlights with notes first")
    func putsHighlightsWithNotesFirst() {
        let list = [
            aHighlight(id: 1, spine: 1),
            aHighlight(id: 2, spine: 3, note: "x"),
            aHighlight(id: 3, spine: 2, note: "y"),
            aHighlight(id: 4, spine: 0),
        ]

        #expect(ids(HighlightList.sorted(list, by: .notes)) == [3, 2, 4, 1])
    }

    @Test("leaves the list it was given as it was")
    func leavesTheListItWasGivenAsItWas() {
        let list = [aHighlight(id: 1, spine: 3), aHighlight(id: 2, spine: 1)]

        #expect(ids(HighlightList.sorted(list, by: .book)) == [2, 1])
        #expect(ids(list) == [1, 2])
    }
}

@Suite("Highlight colour filter")
struct HighlightColorFilterTests {
    private let list = [
        aHighlight(id: 1, color: .amber),
        aHighlight(id: 2, color: .rose),
        aHighlight(id: 3, color: .rose),
    ]

    @Test("keeps only the chosen colour")
    func keepsOnlyTheChosenColour() {
        let found = HighlightList.filtered(list, by: HighlightFilter(color: .rose))

        #expect(ids(found) == [2, 3])
    }

    @Test("keeps every highlight when no colour is chosen")
    func keepsEveryHighlightWhenNoColourIsChosen() {
        let found = HighlightList.filtered(list, by: HighlightFilter())

        #expect(ids(found) == [1, 2, 3])
    }

    @Test("narrows is set by a search, a colour or Not shared yet, never by a blank query or a scope")
    func narrowsIsSetByASearchAColourOrUnsharedOnly() {
        #expect(!HighlightFilter(scope: .notes, query: "  ").narrows)
        #expect(HighlightFilter(query: "fire").narrows)
        #expect(HighlightFilter(color: .rose).narrows)
        #expect(HighlightFilter(unsharedOnly: true).narrows)
    }
}

private func noted(_ id: Int64, _ note: String) -> Highlight {
    aHighlight(id: id, note: note)
}

@Suite("Highlight search")
struct HighlightSearchTests {
    @Test("matches a query in the note's displayed text, ignoring case")
    func matchesAQueryInTheNotesDisplayedText() {
        let list = [noted(1, "fire imagery again"), noted(2, "nothing here")]

        let found = HighlightList.filtered(list, by: HighlightFilter(query: "FIRE"))

        #expect(ids(found) == [1])
    }

    @Test("matches a query in the passage text")
    func matchesAQueryInThePassageText() {
        let list = [aHighlight(id: 1, text: "The fire spreads"), aHighlight(id: 2, text: "Rain falls")]

        let found = HighlightList.filtered(list, by: HighlightFilter(query: "fire"))

        #expect(ids(found) == [1])
    }

    @Test("leaves out a passage-only match in notes scope")
    func leavesOutAPassageOnlyMatchInNotesScope() {
        let list = [aHighlight(id: 1, text: "The fire spreads"), noted(2, "fire notes")]

        let found = HighlightList.filtered(list, by: HighlightFilter(scope: .notes, query: "fire"))

        #expect(ids(found) == [2])
    }

    @Test("leaves out a note-only match in passages scope")
    func leavesOutANoteOnlyMatchInPassagesScope() {
        let list = [aHighlight(id: 1, text: "The fire spreads"), noted(2, "fire notes")]

        let found = HighlightList.filtered(list, by: HighlightFilter(scope: .passages, query: "fire"))

        #expect(ids(found) == [1])
    }

    @Test("keeps every highlight for a blank query whatever the scope")
    func keepsEveryHighlightForABlankQueryWhateverTheScope() {
        let list = [aHighlight(id: 1), noted(2, "fire")]

        let found = HighlightList.filtered(list, by: HighlightFilter(scope: .notes, query: "   "))

        #expect(ids(found) == [1, 2])
    }

    @Test("matches a phrase across two paragraphs of a note")
    func matchesAPhraseAcrossTwoParagraphsOfANote() {
        let list = [noted(1, "fire\n\nplace")]

        let found = HighlightList.filtered(list, by: HighlightFilter(query: "fire place"))

        #expect(ids(found) == [1])
    }

    @Test("matches a phrase across a line break in the passage")
    func matchesAPhraseAcrossALineBreakInThePassage() {
        let list = [aHighlight(id: 1, text: "The fire\n  spreads")]

        let found = HighlightList.filtered(list, by: HighlightFilter(query: " fire   spreads "))

        #expect(ids(found) == [1])
    }

    @Test("does not join two paragraphs of a note into one word")
    func doesNotJoinTwoParagraphsOfANoteIntoOneWord() {
        let list = [noted(1, "fire\n\nplace")]

        let found = HighlightList.filtered(list, by: HighlightFilter(query: "fireplace"))

        #expect(found.isEmpty)
    }

    @Test("never matches a link's address, but matches its text")
    func neverMatchesALinksAddressButMatchesItsText() {
        let list = [noted(1, "[link](https://fire.example)")]

        #expect(HighlightList.filtered(list, by: HighlightFilter(query: "fire")).isEmpty)
        #expect(ids(HighlightList.filtered(list, by: HighlightFilter(query: "link"))) == [1])
    }

    @Test("never matches text inside a spoiler")
    func neverMatchesTextInsideASpoiler() {
        let list = [noted(1, "She ||fire|| later.")]

        #expect(HighlightList.filtered(list, by: HighlightFilter(query: "fire")).isEmpty)
        #expect(ids(HighlightList.filtered(list, by: HighlightFilter(query: "later"))) == [1])
    }

    @Test("narrows by colour and query together")
    func narrowsByColourAndQueryTogether() {
        let list = [
            aHighlight(id: 1, color: .rose, text: "fire"),
            aHighlight(id: 2, color: .amber, text: "fire"),
            aHighlight(id: 3, color: .rose, text: "rain"),
        ]

        let found = HighlightList.filtered(list, by: HighlightFilter(color: .rose, query: "fire"))

        #expect(ids(found) == [1])
    }
}

@Suite("Note text")
struct NoteTextTests {
    @Test("sets blocks apart with a space and collapses whitespace")
    func setsBlocksApartWithASpaceAndCollapsesWhitespace() {
        #expect(HighlightList.noteText("fire\n\nplace\n- one\n- two") == "fire place one two")
    }

    @Test("drops a spoiler and a link's address")
    func dropsASpoilerAndALinksAddress() {
        #expect(HighlightList.noteText("a ||secret|| b [site](https://x.example)") == "a b site")
    }

    @Test("is empty without a note")
    func isEmptyWithoutANote() {
        #expect(HighlightList.noteText(nil) == "")
    }
}

@Suite("Match ranges")
struct MatchRangesTests {
    @Test("finds every case-insensitive match in order")
    func findsEveryCaseInsensitiveMatchInOrder() {
        let text = "Fire and fire"

        let ranges = HighlightList.matchRanges(in: text, query: "fire")

        #expect(ranges.map { String(text[$0]) } == ["Fire", "fire"])
    }

    @Test("finds a phrase across a line break")
    func findsAPhraseAcrossALineBreak() {
        let text = "The fire\n  spreads fast"

        let ranges = HighlightList.matchRanges(in: text, query: "fire spreads")

        #expect(ranges.map { String(text[$0]) } == ["fire\n  spreads"])
    }

    @Test("finds nothing for a text without the query")
    func findsNothingForATextWithoutTheQuery() {
        #expect(HighlightList.matchRanges(in: "Rain falls", query: "fire").isEmpty)
    }

    @Test("finds nothing for a blank query")
    func findsNothingForABlankQuery() {
        #expect(HighlightList.matchRanges(in: "Rain falls", query: "  ").isEmpty)
    }

    @Test("treats a query's punctuation as plain text")
    func treatsAQuerysPunctuationAsPlainText() {
        let text = "a (b) c"

        #expect(HighlightList.matchRanges(in: text, query: "(b)").map { String(text[$0]) } == ["(b)"])
    }
}

@Suite("Search without a map")
struct FlatSearchTests {
    private let list = [
        aHighlight(id: 1, color: .amber, text: "A fortune of ships", note: nil),
        aHighlight(id: 2, color: .rose, text: "The sea", note: "Fortune again"),
        aHighlight(id: 3, color: .rose, text: "Fortune favours", note: nil),
    ]

    @Test("finds passage and note matches in a plain list, narrowed by colour too")
    func findsPassageAndNoteMatchesInAPlainListNarrowedByColourToo() {
        let found = HighlightList.filtered(list, by: HighlightFilter(query: "fortune"))
        #expect(ids(found) == [1, 2, 3])

        var rose = HighlightFilter(query: "fortune")
        rose.color = .rose
        #expect(ids(HighlightList.filtered(list, by: rose)) == [2, 3])

        var notes = HighlightFilter(query: "fortune")
        notes.scope = .notes
        #expect(ids(HighlightList.filtered(list, by: notes)) == [2])
    }

    @Test("says how many matches a plain list holds, with no chapters to count")
    func saysHowManyMatchesAPlainListHoldsWithNoChaptersToCount() {
        #expect(HighlightList.flatSearchSummary(1) == "1 match")
        #expect(HighlightList.flatSearchSummary(12) == "12 matches")
    }
}

@Suite("Search summary")
struct SearchSummaryTests {
    @Test("counts matches and the chapters holding them")
    func countsMatchesAndTheChaptersHoldingThem() {
        let map = aMap([1: 2, 2: 2, 3: 2, 4: 2, 5: 2, 6: 2, 7: 2])

        #expect(HighlightList.searchSummary(map) == "14 matches in 7 chapters")
    }

    @Test("uses the singular for one match in one chapter")
    func usesTheSingularForOneMatchInOneChapter() {
        #expect(HighlightList.searchSummary(aMap([3: 1])) == "1 match in 1 chapter")
    }

    @Test("counts the PDF pages and unplaced groups as a group each")
    func countsThePdfPagesAndUnplacedGroupsAsAGroupEach() {
        var map = aMap([3: 2], unplaced: 1)
        map.pdfPages = [aHighlight(id: 90_000)]

        #expect(HighlightList.searchSummary(map) == "4 matches in 3 chapters")
    }
}

@Suite("Highlight index")
struct HighlightIndexTests {
    @Test("searches a note from the text it worked out when it was built")
    func searchesANoteFromTheTextItWorkedOutWhenItWasBuilt() {
        let list = [noted(1, "fire\n\nplace"), noted(2, "rain")]

        let found = HighlightList.filtered(
            list, by: HighlightFilter(query: "fire place"), index: HighlightIndex(list)
        )

        #expect(ids(found) == [1])
    }

    @Test("still places a highlight the index was not built for")
    func stillPlacesAHighlightTheIndexWasNotBuiltFor() {
        let known = aHighlight(id: 1, anchor: "epubcfi(/6/22!/4/2,/1:0,/1:5)")
        let newer = aHighlight(id: 2, anchor: "epubcfi(/6/4!/4/2,/1:0,/1:5)")

        let sorted = HighlightList.sorted([known, newer], by: .book, index: HighlightIndex([known]))

        #expect(ids(sorted) == [2, 1])
    }
}
