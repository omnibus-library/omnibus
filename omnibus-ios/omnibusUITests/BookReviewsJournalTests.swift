//  BookReviewsJournalTests.swift
//  The book page's Reviews and Highlights tabs, driven against the one
//  fixture book `--uitest-book` seeds into the app's replica: the journal at
//  the end of Reviews, and the household's reviews in a row and in full.
//  Hermetic and offline like the rest of the suite, and no keyboard is ever
//  raised.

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

    /// Runs `gesture` until `element` can be tapped, at most four times.
    private func swipe(until element: XCUIElement, by gesture: () -> Void) {
        let app = XCUIApplication()
        var swipes = 0
        // `isHittable` throws for an element whose frame lies off-screen, so check the frame first.
        while !(app.windows.firstMatch.frame.contains(element.frame) && element.isHittable), swipes < 4 {
            gesture()
            swipes += 1
        }
    }

    /// The first element carrying `identifier` under `container`, whatever its type.
    private func element(_ identifier: String, in container: XCUIElement) -> XCUIElement {
        container.descendants(matching: .any).matching(identifier: identifier).firstMatch
    }

    private func openReviewsTab(in app: XCUIApplication) {
        let reviewsTab = app.buttons["book-tab-reviews"].firstMatch
        XCTAssertTrue(
            reviewsTab.waitForExistence(timeout: Self.renderTimeout),
            "the fixture book's page should open"
        )
        swipe(until: reviewsTab) { app.swipeUp() }
        reviewsTab.tap()
    }

    func testJournalSitsOnReviewsNotHighlights() throws {
        let app = launchToFixtureBook()
        openReviewsTab(in: app)

        let newEntry = app.buttons["journal-new-entry"].firstMatch
        XCTAssertTrue(
            newEntry.waitForExistence(timeout: Self.renderTimeout),
            "the journal should end the Reviews tab"
        )
        let row = element("household-row", in: app)
        XCTAssertTrue(
            row.waitForExistence(timeout: Self.renderTimeout),
            "the household's reviews should sit in a row"
        )
        XCTAssertTrue(
            newEntry.frame.minY > row.frame.maxY,
            "the journal should come after the household's reviews"
        )
        swipe(until: newEntry) { app.swipeUp() }

        let highlightsTab = app.buttons["book-tab-highlights"].firstMatch
        swipe(until: highlightsTab) { app.swipeUp() }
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

    func testSeeAllListsEveryHouseholdReview() throws {
        let app = launchToFixtureBook()
        openReviewsTab(in: app)

        let row = element("household-row", in: app)
        XCTAssertTrue(
            row.waitForExistence(timeout: Self.renderTimeout),
            "the household's reviews should sit in a row"
        )
        XCTAssertTrue(
            element("review-spoiler-cover", in: row).waitForExistence(timeout: Self.renderTimeout),
            "the row should veil a spoiler review the viewer has not finished the book for"
        )

        let seeAll = element("household-see-all", in: app)
        XCTAssertTrue(seeAll.waitForExistence(timeout: Self.renderTimeout))
        // The tile spans the row's full height, which is its tallest card's.
        XCTAssertTrue(
            abs(seeAll.frame.height - row.frame.height) < 2,
            "See all should be as tall as the row"
        )
        XCTAssertTrue(seeAll.frame.height >= 44, "See all should be a full-size tap target")

        swipe(until: row) { app.swipeUp() }
        swipe(until: seeAll) { row.swipeLeft() }
        seeAll.tap()

        let list = element("household-list", in: app)
        XCTAssertTrue(
            list.waitForExistence(timeout: Self.renderTimeout),
            "See all should open the full household list"
        )
        // Each byline is one combined element, which begins with the reader's name.
        for reader in ["Ada", "Bea", "Cy"] {
            let byline = list.descendants(matching: .any)
                .matching(NSPredicate(format: "label BEGINSWITH %@", reader)).firstMatch
            XCTAssertTrue(
                byline.waitForExistence(timeout: Self.renderTimeout),
                "\(reader)'s review should be listed"
            )
        }
        XCTAssertTrue(
            element("review-spoiler-cover", in: list).waitForExistence(timeout: Self.renderTimeout),
            "the list should veil the spoiler review too"
        )

        app.navigationBars.firstMatch.buttons.firstMatch.tap()

        XCTAssertTrue(
            app.buttons["journal-new-entry"].firstMatch.waitForExistence(timeout: Self.renderTimeout),
            "going back should land on the Reviews tab"
        )
        XCTAssertTrue(seeAll.exists)
    }
}
