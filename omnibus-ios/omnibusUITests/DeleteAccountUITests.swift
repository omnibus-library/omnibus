//  DeleteAccountUITests.swift
//  The You tab's Delete account row and its confirmation sheet, driven offline:
//  launched into the signed-in shell in simulated airplane mode, so a delete is
//  refused without dialling anything and the reader is shown to stay signed in.
//  Hermetic: nothing here reaches a server, and no account is ever deleted.

import XCTest

final class DeleteAccountUITests: XCTestCase {
    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    /// SwiftUI applies `.disabled` state asynchronously to the accessibility
    /// tree, so a bare `isEnabled` read right after typing can race it.
    private func waitUntilEnabled(_ element: XCUIElement, timeout: TimeInterval = 5) {
        let exp = expectation(for: NSPredicate(format: "isEnabled == true"), evaluatedWith: element)
        wait(for: [exp], timeout: timeout)
    }

    private func waitUntilGone(_ element: XCUIElement, timeout: TimeInterval = 5) {
        let exp = expectation(for: NSPredicate(format: "exists == false"), evaluatedWith: element)
        wait(for: [exp], timeout: timeout)
    }

    func testDeleteAccountWaitsForAPasswordAndKeepsTheReaderSignedInWhenRefused() throws {
        let app = XCUIApplication()
        app.launchArguments += ["--uitest-reset", "--uitest-shell", "--uitest-offline"]
        app.launch()

        let you = app.buttons["You"].firstMatch
        XCTAssertTrue(you.waitForExistence(timeout: 20), "the shell should show a You tab")
        you.tap()
        let row = app.buttons["you-delete-account"].firstMatch
        for _ in 0..<6 where !(row.exists && row.isHittable) { app.swipeUp() }
        XCTAssertTrue(row.exists, "You should offer Delete account")
        row.tap()

        let confirm = app.buttons["delete-account-confirm"].firstMatch
        XCTAssertTrue(confirm.waitForExistence(timeout: 5), "the sheet should open")
        XCTAssertFalse(confirm.isEnabled, "Delete should wait for a password")

        let password = app.descendants(matching: .any)
            .matching(identifier: "delete-account-password").firstMatch
        XCTAssertTrue(password.waitForExistence(timeout: 5), "the sheet should ask for a password")
        password.tap()
        password.typeText("hunter2")
        waitUntilEnabled(confirm)
        XCTAssertTrue(confirm.isEnabled, "a typed password should enable Delete")

        // Offline, the refusal is the client's own: nothing reaches a server.
        let refusal = app.staticTexts["You're offline."].firstMatch
        XCTAssertFalse(refusal.exists, "nothing is refused before Delete is tapped")
        confirm.tap()
        XCTAssertTrue(refusal.waitForExistence(timeout: 5), "an offline delete should say so")
        XCTAssertTrue(confirm.exists, "a refusal should leave the sheet open")

        app.buttons["Cancel"].firstMatch.tap()
        waitUntilGone(confirm)
        XCTAssertTrue(row.waitForExistence(timeout: 5), "the reader should still be signed in")
    }
}
