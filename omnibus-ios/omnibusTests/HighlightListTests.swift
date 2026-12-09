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
}
