//  HighlightLandingTests.swift
//  Taking the server's copy of a highlight made on this device. A row left on its
//  stand-in id reads as never having reached the server, which keeps its Seen by
//  row switched off for as long as the reader stays open.

import Foundation
import Testing

@testable import omnibus

private func row(_ id: Int64, handle: String?, color: HighlightColor = .amber) -> Highlight {
    Highlight(
        id: id, bookUUID: "book", epubCFIRange: "epubcfi(/6/4!/4/2,/1:0,/1:5)", color: color,
        note: nil, text: nil, clientID: handle, createdAt: 0
    )
}

@Suite("Taking the server's copy of a new highlight")
struct HighlightLandingTests {
    @Test("a stand-in finds the server's row that carries its handle")
    func landedFindsTheServerRowThatCarriesItsHandle() {
        let standIn = row(-7, handle: "h1")
        let server = row(42, handle: "h1", color: .green)

        #expect(standIn.landed(in: [row(9, handle: "other"), server]) == server)
    }

    @Test("a stand-in finds nothing while the list still holds only the stand-in")
    func landedFindsNothingWhileTheListHoldsOnlyTheStandIn() {
        let standIn = row(-7, handle: "h1")

        #expect(standIn.landed(in: [standIn]) == nil)
    }

    @Test("a row the server already numbered is never swapped")
    func landedIgnoresARowTheServerAlreadyNumbered() {
        let stored = row(42, handle: "h1")

        #expect(stored.landed(in: [row(43, handle: "h1")]) == nil)
    }

    @Test("only stand-ins are swapped, in place, and every other row is left alone")
    func adoptingLandedSwapsOnlyStandInsInPlace() {
        let web = row(3, handle: nil)
        let landed = row(-7, handle: "h1")
        let stillQueued = row(-8, handle: "h2")
        let server = row(42, handle: "h1")

        let adopted = [web, landed, stillQueued].adoptingLanded(from: [server, web])

        #expect(adopted.map(\.id) == [3, 42, -8])
    }
}
