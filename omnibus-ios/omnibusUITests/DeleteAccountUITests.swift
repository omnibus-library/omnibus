//  DeleteAccountUITests.swift
//  The You tab's Delete account row, its confirmation sheet and what a delete
//  leaves behind. Hermetic: launched into the signed-in shell, and the server
//  never answers. `--uitest-delete-account-succeeds` stands in for a 204, and
//  `--uitest-delete-account-password` fills the password in, because these
//  tests must not drive the on-screen keyboard.

import XCTest

final class DeleteAccountUITests: XCTestCase {
    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    /// Launches into the signed-in shell, open on the You tab.
    private func launchToYou(_ arguments: [String]) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments += ["--uitest-reset", "--uitest-shell"] + arguments
        app.launch()
        let you = app.buttons["You"].firstMatch
        XCTAssertTrue(you.waitForExistence(timeout: 20), "the shell should show a You tab")
        you.tap()
        return app
    }

    /// Swipes the You tab up until the row with `identifier` can be tapped.
    private func reveal(_ identifier: String, in app: XCUIApplication) -> XCUIElement {
        let row = app.buttons[identifier].firstMatch
        for _ in 0..<10 where !(row.exists && row.isHittable) { app.swipeUp() }
        XCTAssertTrue(row.exists && row.isHittable, "\(identifier) should scroll into reach")
        return row
    }

    private func openDeleteSheet(in app: XCUIApplication) -> XCUIElement {
        reveal("you-delete-account", in: app).tap()
        let confirm = app.buttons["delete-account-confirm"].firstMatch
        XCTAssertTrue(confirm.waitForExistence(timeout: 5), "the sheet should open")
        return confirm
    }

    func testDeleteWaitsForAPassword() throws {
        let app = launchToYou(["--uitest-offline"])
        let confirm = openDeleteSheet(in: app)
        XCTAssertFalse(confirm.isEnabled, "Delete should wait for a password")

        app.buttons["Cancel"].firstMatch.tap()
        XCTAssertTrue(confirm.waitForNonExistence(timeout: 5), "Cancel should close the sheet")
    }

    func testARefusedDeleteKeepsTheReaderSignedIn() throws {
        let app = launchToYou(["--uitest-offline", "--uitest-delete-account-password"])
        let confirm = openDeleteSheet(in: app)
        XCTAssertTrue(confirm.wait(for: \.isEnabled, toEqual: true, timeout: 5), "a password should enable Delete")

        // Offline, the refusal is the client's own: nothing reaches a server.
        let refusal = app.staticTexts["You're offline."].firstMatch
        XCTAssertFalse(refusal.exists, "nothing is refused before Delete is tapped")
        confirm.tap()
        XCTAssertTrue(refusal.waitForExistence(timeout: 5), "an offline delete should say so")
        XCTAssertTrue(confirm.exists, "a refusal should leave the sheet open")

        app.buttons["Cancel"].firstMatch.tap()
        XCTAssertTrue(confirm.waitForNonExistence(timeout: 5), "Cancel should close the sheet")
        // Nothing was wiped: the identity the shell was seeded with is still on the header.
        let name = app.descendants(matching: .any)
            .matching(NSPredicate(format: "label CONTAINS 'uitest'")).firstMatch
        for _ in 0..<10 where !name.exists { app.swipeDown() }
        XCTAssertTrue(name.exists, "the reader should still be signed in as uitest")
    }

    func testADeletedAccountLandsOnSignInWithTheServerKept() throws {
        let app = launchToYou(["--uitest-delete-account-succeeds", "--uitest-delete-account-password"])
        let confirm = openDeleteSheet(in: app)
        XCTAssertTrue(confirm.wait(for: \.isEnabled, toEqual: true, timeout: 5), "a password should enable Delete")
        confirm.tap()

        XCTAssertTrue(
            app.staticTexts["Your account was deleted."].firstMatch.waitForExistence(timeout: 20),
            "the sign-in screen should say why it is there"
        )
        XCTAssertTrue(app.staticTexts["Welcome back"].firstMatch.exists, "the reader should land on sign-in")
        // The sign-in header names the server the shell was seeded with.
        XCTAssertTrue(app.staticTexts["127.0.0.1:9"].firstMatch.exists, "the server address should be kept")

        // No reset and no shell: a token left behind would carry this launch back in.
        app.terminate()
        app.launchArguments = []
        app.launch()
        XCTAssertTrue(
            app.staticTexts["Welcome back"].firstMatch.waitForExistence(timeout: 20),
            "a relaunch should find no session"
        )
        XCTAssertFalse(app.staticTexts["Your account was deleted."].firstMatch.exists, "the notice is for the moment only")
    }

    func testChangeServerLandsOnConnectWithTheAddressCleared() throws {
        let app = launchToYou(["--uitest-offline"])
        reveal("you-change-server", in: app).tap()
        XCTAssertTrue(
            app.staticTexts["Connect to Omnibus"].firstMatch.waitForExistence(timeout: 20),
            "Change server should ask for an address"
        )

        app.terminate()
        app.launchArguments = []
        app.launch()
        XCTAssertTrue(
            app.staticTexts["Connect to Omnibus"].firstMatch.waitForExistence(timeout: 20),
            "a relaunch should find no saved address"
        )
    }
}
