//  RequestSheetHandOffTests.swift
//  Home's Requests widget asks Requests for its Request a book sheet: the ask
//  is set before the tab opens, and taken once there, whether or not it can be met.

import Testing

@testable import omnibus

@MainActor
@Suite("The Request a book hand-off")
struct RequestSheetHandOffTests {
    @Test("the ask is set before the Requests tab is opened")
    func theAskIsSetBeforeTheTabOpens() {
        let presentation = Presentation()
        var askedWhenOpened: Bool?

        presentation.openRequests(withSheet: { askedWhenOpened = presentation.requestSheetRequested })

        #expect(askedWhenOpened == true)
    }

    @Test("Requests takes the ask once and puts the sheet up when it can add")
    func requestsTakesTheAskOnce() {
        let presentation = Presentation()
        presentation.requestSheetRequested = true

        #expect(presentation.takeRequestSheet(canAdd: true))
        #expect(!presentation.requestSheetRequested)
        #expect(!presentation.takeRequestSheet(canAdd: true))
    }

    @Test("Requests clears the ask even when it can't add, so it never waits for a later visit")
    func requestsClearsTheAskEvenWhenItCannotAdd() {
        let presentation = Presentation()
        presentation.requestSheetRequested = true

        #expect(!presentation.takeRequestSheet(canAdd: false))
        #expect(!presentation.requestSheetRequested)
        #expect(!presentation.takeRequestSheet(canAdd: true))
    }

    @Test("with no ask, Requests puts no sheet up")
    func withNoAskNoSheet() {
        #expect(!Presentation().takeRequestSheet(canAdd: true))
    }
}
