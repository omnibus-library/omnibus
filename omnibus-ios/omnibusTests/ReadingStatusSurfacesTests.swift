//  ReadingStatusSurfacesTests.swift
//  The rest of the app following the six statuses: the library's Status
//  filter (server-only, like Shelf), the goal's rereads note, and Siri's
//  finished answer.

import Foundation
import Testing

@testable import omnibus

@Suite("Reading status across the app")
struct ReadingStatusSurfacesTests {
    @Test("a status clause needs the server, like a shelf clause")
    func statusFilterIsServerOnly() {
        var filter = LibraryFilter()
        filter.clauses = [FilterClause(field: .status, mode: .include, values: ["reading"])]
        #expect(!filter.isMirrorAnswerable)
        #expect(LibraryIndex.clauseSQL(filter.clauses[0]) == nil)
        filter.clauses = [FilterClause(field: .tag, mode: .include, values: ["x"])]
        #expect(filter.isMirrorAnswerable)
    }

    @Test("the Status facet is last, offers six statuses, and names them by label")
    func statusFacet() {
        #expect(FilterField.allCases.last == .status)
        #expect(FilterOption.statuses.map(\.value)
            == ["unread", "want_to_read", "reading", "rereading", "finished", "dnf"])
        let clause = FilterClause(field: .status, mode: .exclude, values: ["dnf", "finished"])
        #expect(clause.facetValue(shelves: .loading, viewerId: nil) == "not DNF +1")
    }

    @Test("a status rule takes is and is not")
    func statusRuleOperators() {
        #expect(RuleField.status.acceptedOps == [.is, .isNot])
    }

    @Test("the goal says rereads count")
    func goalSaysRereadsCount() {
        #expect(YearProjection.rereadsNote == "Rereads count toward it.")
    }

    @Test("Siri calls only a finished book finished, not one being reread")
    func siriFinishedFollowsTheFullStatus() {
        let rereading = ReadStatusRecord(
            bookUUID: "b", status: .reading, readingStatus: .rereading, updatedAt: 0, hasFinishedRead: true
        )
        let finished = ReadStatusRecord(bookUUID: "b", status: .finished, updatedAt: 0)
        #expect(!SiriLibrary.isFinished(rereading))
        #expect(SiriLibrary.isFinished(finished))
        #expect(!SiriLibrary.isFinished(nil))
    }
}
