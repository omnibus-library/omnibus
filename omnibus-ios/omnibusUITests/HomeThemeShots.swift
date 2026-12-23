//  HomeThemeShots.swift
//  Home's Starting Set drawn in each of the four themes, kept as screenshots a
//  person checks against the A2 comps' Themes row. The test asserts only that
//  the widgets drew; whether they look right is the reader's call, made from
//  the `home-screenshots` artifact CI uploads. A theme is picked with a launch
//  argument the app reads as its stored choice, which `--uitest-reset` leaves be.

import XCTest

final class HomeThemeShots: XCTestCase {
    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    func testStartingSetInEveryTheme() throws {
        for theme in ["atrium", "black", "light", "sepia"] {
            let app = XCUIApplication()
            app.launchArguments += [
                "--uitest-reset", "--uitest-shell", "--uitest-offline", "--uitest-home-fixtures",
                "--uitest-book-requests", "-omnibus.theme", theme,
            ]
            app.launch()

            for kind in ["current_read", "clubs", "requests", "wishlist", "stats", "shelves"] {
                let widget = app.descendants(matching: .any).matching(identifier: "home-widget-\(kind)").firstMatch
                XCTAssertTrue(widget.waitForExistence(timeout: 20), "\(kind) should draw in \(theme)")
            }
            // The hero's title is on screen once the fixtures have loaded.
            XCTAssertTrue(
                app.buttons["Fixture Book"].firstMatch.waitForExistence(timeout: 20),
                "the fixtures should have loaded in \(theme)"
            )

            let shot = XCTAttachment(screenshot: XCUIScreen.main.screenshot())
            shot.name = "home-starting-set-\(theme)"
            shot.lifetime = .keepAlways
            add(shot)
            app.terminate()
        }
    }
}
