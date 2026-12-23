//  YouUITests.swift
//  You's Stats row, which keeps Stats one tap away while Home holds its place on
//  the tab bar. Hermetic: launched into the signed-in shell, offline.

import XCTest

final class YouUITests: XCTestCase {
    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    private static let shell = ["--uitest-shell", "--uitest-offline"]

    private func launch() -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments += ["--uitest-reset"] + Self.shell
        app.launch()
        return app
    }

    private func openYou(_ app: XCUIApplication) {
        let you = app.buttons["You"].firstMatch
        XCTAssertTrue(you.waitForExistence(timeout: 20), "the shell should show a You tab")
        you.tap()
    }

    func testStatsOpensFromYou() throws {
        let app = launch()
        openYou(app)

        let stats = app.buttons["you-stats"].firstMatch
        for _ in 0..<10 where !(stats.exists && stats.isHittable) { app.swipeUp() }
        XCTAssertTrue(stats.exists && stats.isHittable, "You should list Stats")
        stats.tap()

        XCTAssertTrue(stats.waitForNonExistence(timeout: 10), "the row should push Stats over You")
        let masthead = app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'Stats'")).firstMatch
        XCTAssertTrue(masthead.waitForExistence(timeout: 10), "the Stats masthead should show")
    }
}
