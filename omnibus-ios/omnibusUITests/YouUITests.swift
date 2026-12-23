//  YouUITests.swift
//  You's Stats row, which keeps Stats one tap away while Home holds its place on
//  the tab bar, and the temporary Start on Library switch that puts the old bar
//  back. Hermetic: launched into the signed-in shell, offline.

import XCTest

final class YouUITests: XCTestCase {
    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    private static let shell = ["--uitest-shell", "--uitest-offline"]

    private func launch(reset: Bool = true) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments += (reset ? ["--uitest-reset"] : []) + Self.shell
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

    func testStartOnLibraryBringsBackLibrarySearchStatsYou() throws {
        let app = launch()
        openYou(app)

        let toggle = app.switches["you-start-on-library"].firstMatch
        for _ in 0..<10 where !(toggle.exists && toggle.isHittable) { app.swipeUp() }
        XCTAssertTrue(toggle.exists && toggle.isHittable, "the switch should scroll into reach")
        // The element spans the label too, and a tap on the label doesn't flip a SwiftUI toggle.
        toggle.coordinate(withNormalizedOffset: CGVector(dx: 0.95, dy: 0.5)).tap()

        for label in ["Library", "Search", "Stats", "You"] {
            XCTAssertTrue(app.buttons[label].firstMatch.waitForExistence(timeout: 5), "the bar should hold \(label)")
        }
        XCTAssertFalse(app.buttons["Home"].firstMatch.exists, "Home leaves the bar")
        app.terminate()

        let again = launch(reset: false)
        XCTAssertTrue(again.buttons["Stats"].firstMatch.waitForExistence(timeout: 20), "the switch should be kept")
        XCTAssertFalse(again.buttons["Home"].firstMatch.exists)
    }
}
