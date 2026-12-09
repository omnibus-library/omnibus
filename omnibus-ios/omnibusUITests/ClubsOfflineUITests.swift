//  ClubsOfflineUITests.swift
//  The Clubs tab with the server out of reach: launched into the signed-in
//  shell in simulated airplane mode (`--uitest-offline`), the tab shows its
//  offline state as soon as it opens — `APIClient` refuses without dialling —
//  rather than a spinner that waits out a request timeout. Hermetic: nothing
//  here reaches a server.

import XCTest

final class ClubsOfflineUITests: XCTestCase {
    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    func testClubsTabShowsTheOfflineStateAtOnce() throws {
        let app = XCUIApplication()
        app.launchArguments += ["--uitest-reset", "--uitest-shell", "--uitest-offline"]
        app.launch()

        let tab = app.buttons["Clubs"].firstMatch
        XCTAssertTrue(tab.waitForExistence(timeout: 20), "the shell should show a Clubs tab")
        tab.tap()

        // Well inside the client's 10 s request timeout: the state comes from
        // the back-off, not from waiting a request out.
        XCTAssertTrue(
            app.staticTexts["You\u{2019}re offline"].waitForExistence(timeout: 3),
            "Clubs should show its offline state at once"
        )
        XCTAssertTrue(app.buttons["Try again"].exists)
    }
}
