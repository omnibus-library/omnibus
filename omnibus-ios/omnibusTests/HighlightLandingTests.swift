//  HighlightLandingTests.swift
//  Taking the server's copy of a highlight made on this device. A row left on its
//  stand-in id reads as never having reached the server, which keeps its Seen by
//  row switched off for as long as the reader stays open.

import Foundation
import Testing

@testable import omnibus

@Suite("Taking the server's copy of a new highlight")
struct HighlightLandingTests {
    @Test("a stand-in finds the server's row that carries its handle")
    func landedFindsTheServerRowThatCarriesItsHandle() {
        let standIn = aHighlight(id: -7, clientID: "h1")
        let server = aHighlight(id: 42, color: .green, clientID: "h1")

        #expect(standIn.landed(in: [aHighlight(id: 9, clientID: "other"), server]) == server)
    }

    @Test("a stand-in finds nothing while the list still holds only the stand-in")
    func landedFindsNothingWhileTheListHoldsOnlyTheStandIn() {
        let standIn = aHighlight(id: -7, clientID: "h1")

        #expect(standIn.landed(in: [standIn]) == nil)
    }

    @Test("a row the server already numbered is never swapped")
    func landedIgnoresARowTheServerAlreadyNumbered() {
        let stored = aHighlight(id: 42, clientID: "h1")

        #expect(stored.landed(in: [aHighlight(id: 43, clientID: "h1")]) == nil)
    }

    @Test("only stand-ins are swapped, in place, and every other row is left alone")
    func adoptingLandedSwapsOnlyStandInsInPlace() {
        let web = aHighlight(id: 3, clientID: nil)
        let landed = aHighlight(id: -7, clientID: "h1")
        let stillQueued = aHighlight(id: -8, clientID: "h2")
        let server = aHighlight(id: 42, clientID: "h1")

        let adopted = [web, landed, stillQueued].adoptingLanded(from: [server, web])

        #expect(adopted.map(\.id) == [3, 42, -8])
    }
}
