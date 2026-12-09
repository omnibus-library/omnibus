//  BookReviewsJournalTests.swift
//  The book page's Reviews and Highlights tabs, driven against the one
//  fixture book `--uitest-book` seeds into the app's replica. Hermetic and
//  offline like the rest of the suite, and no keyboard is ever raised.

import XCTest

final class BookReviewsJournalTests: XCTestCase {
    /// A cold simulator is slow to render the first screen after launch.
    private static let renderTimeout: TimeInterval = 120

    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    private func launchToFixtureBook() -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments += ["--uitest-reset", "--uitest-shell", "--uitest-book"]
        app.launch()
        return app
    }

    /// Swipes the page up until `element` can be tapped, at most four times.
    private func scrollIntoView(_ element: XCUIElement, in app: XCUIApplication) {
        var swipes = 0
        while !element.isHittable, swipes < 4 {
            app.swipeUp()
            swipes += 1
        }
    }

    func testJournalSitsOnReviewsNotHighlights() throws {
        let app = launchToFixtureBook()

        let reviewsTab = app.buttons["book-tab-reviews"].firstMatch
        XCTAssertTrue(
            reviewsTab.waitForExistence(timeout: Self.renderTimeout),
            "the fixture book's page should open"
        )
        scrollIntoView(reviewsTab, in: app)
        reviewsTab.tap()

        let newEntry = app.buttons["journal-new-entry"].firstMatch
        XCTAssertTrue(
            newEntry.waitForExistence(timeout: Self.renderTimeout),
            "the journal should end the Reviews tab"
        )
        scrollIntoView(newEntry, in: app)

        let highlightsTab = app.buttons["book-tab-highlights"].firstMatch
        scrollIntoView(highlightsTab, in: app)
        highlightsTab.tap()

        XCTAssertTrue(
            app.staticTexts["Highlight while you read to keep passages here."].firstMatch
                .waitForExistence(timeout: Self.renderTimeout),
            "the Highlights tab should show its own empty state"
        )
        // The panel turn briefly holds both panels, so wait for the old one to go.
        XCTAssertTrue(
            newEntry.waitForNonExistence(timeout: Self.renderTimeout),
            "the Highlights tab should hold no journal"
        )
    }
}
