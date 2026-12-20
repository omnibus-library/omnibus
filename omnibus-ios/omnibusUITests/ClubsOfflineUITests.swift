//  ClubsOfflineUITests.swift
//  Clubs with the server out of reach: launched into the signed-in shell in
//  simulated airplane mode (`--uitest-offline`), Clubs (under You while clubs
//  are in beta) shows its offline state as soon as it opens — `APIClient` refuses without dialling —
//  rather than a spinner that waits out a request timeout. Hermetic: nothing
//  here reaches a server.

import XCTest

final class ClubsOfflineUITests: XCTestCase {
    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    func testClubsShowsTheOfflineStateAtOnce() throws {
        let app = XCUIApplication()
        app.launchArguments += ["--uitest-reset", "--uitest-shell", "--uitest-offline"]
        app.launch()

        let you = app.buttons["You"].firstMatch
        XCTAssertTrue(you.waitForExistence(timeout: 20), "the shell should show a You tab")
        you.tap()
        let row = app.buttons["you-clubs"].firstMatch
        for _ in 0..<10 where !(row.exists && row.isHittable) { app.swipeUp() }
        XCTAssertTrue(row.exists, "You should list Clubs")
        row.tap()

        // Well inside the client's 10 s request timeout: the state comes from
        // the back-off, not from waiting a request out.
        XCTAssertTrue(
            app.staticTexts["You\u{2019}re offline"].waitForExistence(timeout: 3),
            "Clubs should show its offline state at once"
        )
        XCTAssertTrue(app.buttons["Try again"].exists)
    }
}
