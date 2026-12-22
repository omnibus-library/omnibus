//  HomeEditUITests.swift
//  Arranging Home: the pencil and what it turns on, the size picker, Add a
//  Widget, dragging a widget onto empty cells, and an edit that outlives a
//  relaunch. Hermetic: launched into the signed-in shell with Home reading
//  fixed fixtures, and the server never answers.

import XCTest

final class HomeEditUITests: XCTestCase {
    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    private static let shell = [
        "--uitest-shell", "--uitest-offline", "--uitest-home-fixtures", "--uitest-book-requests",
    ]

    private func launch(reset: Bool = true) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments += (reset ? ["--uitest-reset"] : []) + Self.shell
        app.launch()
        XCTAssertTrue(
            element("home-widget-shelves", in: app).waitForExistence(timeout: 20), "Home should show its widgets")
        return app
    }

    private func element(_ identifier: String, in app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any).matching(identifier: identifier).firstMatch
    }

    private func startEditing(_ app: XCUIApplication) {
        let pencil = app.buttons["home-edit"].firstMatch
        XCTAssertTrue(pencil.waitForExistence(timeout: 10), "the pencil should be on Home")
        pencil.tap()
        XCTAssertTrue(app.buttons["home-done"].firstMatch.waitForExistence(timeout: 5), "editing should offer Done")
    }

    func testThePencilBecomesAddAndDoneAndBadgesShow() throws {
        let app = launch()
        startEditing(app)
        XCTAssertTrue(app.buttons["home-add"].firstMatch.exists, "editing should offer +")
        XCTAssertFalse(app.buttons["home-edit"].firstMatch.exists, "the pencil should give way")
        for kind in ["current_read", "clubs", "requests", "wishlist", "stats", "shelves"] {
            XCTAssertTrue(app.buttons["home-remove-\(kind)"].firstMatch.exists, "\(kind) should have a remove badge")
        }

        app.buttons["home-done"].firstMatch.tap()
        XCTAssertTrue(app.buttons["home-edit"].firstMatch.waitForExistence(timeout: 5), "Done should bring the pencil back")
        XCTAssertFalse(app.buttons["home-remove-clubs"].firstMatch.exists, "the badges should go with editing")
    }

    func testResizeShelvesToThreeByTwo() throws {
        let app = launch()
        startEditing(app)

        element("home-widget-shelves", in: app).tap()
        let size = app.buttons["home-size-3x2"].firstMatch
        XCTAssertTrue(size.waitForExistence(timeout: 5), "tapping a widget should open its sizes")
        size.tap()

        let shelves = element("home-widget-shelves", in: app)
        let resized = NSPredicate(format: "value == %@", "3x2")
        expectation(for: resized, evaluatedWith: shelves)
        waitForExpectations(timeout: 5)
    }

    func testTheSizePickerOffersNoRemove() throws {
        let app = launch()
        startEditing(app)

        element("home-widget-clubs", in: app).tap()
        XCTAssertTrue(app.buttons["home-size-1x1"].firstMatch.waitForExistence(timeout: 5))
        let remove = app.popovers.buttons.matching(NSPredicate(format: "label CONTAINS[c] 'remove'"))
        XCTAssertEqual(remove.count, 0, "removing is the badge's job, not the size picker's")
    }

    func testRemoveStatsAndAddItBackStartingOnTwoByOne() throws {
        let app = launch()
        startEditing(app)

        app.buttons["home-remove-stats"].firstMatch.tap()
        XCTAssertTrue(element("home-widget-stats", in: app).waitForNonExistence(timeout: 5), "Stats should leave Home")

        app.buttons["home-add"].firstMatch.tap()
        let row = app.buttons["home-add-row-stats"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 5), "a removed widget should wait in Add a Widget")
        row.tap()
        let start = app.buttons["home-add-size-2x1"].firstMatch
        XCTAssertTrue(start.waitForExistence(timeout: 5), "the size page should open")
        XCTAssertTrue(start.isSelected, "it should start on the size Stats had")
        app.buttons["home-add-confirm"].firstMatch.tap()

        let stats = element("home-widget-stats", in: app)
        XCTAssertTrue(stats.waitForExistence(timeout: 5), "Stats should be back on Home")
        XCTAssertEqual(stats.value as? String, "2x1")
    }

    func testAddSeriesAtTwoByOneFromPlus() throws {
        let app = launch()
        startEditing(app)

        app.buttons["home-add"].firstMatch.tap()
        let row = app.buttons["home-add-row-series"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 5), "Series should be offered")
        row.tap()
        let size = app.buttons["home-add-size-2x1"].firstMatch
        XCTAssertTrue(size.waitForExistence(timeout: 5))
        size.tap()
        app.buttons["home-add-confirm"].firstMatch.tap()

        let series = element("home-widget-series", in: app)
        XCTAssertTrue(series.waitForExistence(timeout: 5), "Series should be on Home")
        XCTAssertEqual(series.value as? String, "2x1")
    }

    func testDraggingShelvesDownARowLeavesItsRowEmpty() throws {
        let app = launch()
        startEditing(app)

        let shelves = element("home-widget-shelves", in: app)
        let stats = element("home-widget-stats", in: app)
        let statsBefore = stats.frame
        let before = shelves.frame.minY
        let pitch = shelves.frame.minY - stats.frame.minY
        XCTAssertGreaterThan(pitch, 0, "Shelves should sit a row under Stats")
        let start = shelves.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5))
        start.press(forDuration: 0.8, thenDragTo: start.withOffset(CGVector(dx: 0, dy: pitch)))

        // Widgets jiggle in edit mode, so frames are compared to within a few points, not exactly.
        let moved = NSPredicate { _, _ in abs(shelves.frame.minY - (before + pitch)) < 6 }
        expectation(for: moved, evaluatedWith: app)
        waitForExpectations(timeout: 5)
        XCTAssertEqual(stats.frame.minX, statsBefore.minX, accuracy: 6, "no other widget should move to fill the row Shelves left")
        XCTAssertEqual(stats.frame.minY, statsBefore.minY, accuracy: 6, "no other widget should move to fill the row Shelves left")
    }

    func testHoldingAWidgetStillLiftsItWithoutOpeningItsSizes() throws {
        let app = launch()
        startEditing(app)

        element("home-widget-clubs", in: app).press(forDuration: 1.0)

        XCTAssertFalse(
            app.buttons["home-size-1x1"].firstMatch.waitForExistence(timeout: 2), "a long press lifts, it doesn't tap")
    }

    func testASwipeOnAWidgetScrollsHomeWhileEditing() throws {
        let app = launch()
        startEditing(app)

        let shelves = element("home-widget-shelves", in: app)
        let before = shelves.frame.minY
        element("home-widget-stats", in: app).swipeUp()

        let scrolled = NSPredicate { _, _ in shelves.frame.minY < before - 20 }
        expectation(for: scrolled, evaluatedWith: app)
        waitForExpectations(timeout: 5)
    }

    func testAnOfflineEditSurvivesARelaunch() throws {
        let app = launch()
        startEditing(app)
        app.buttons["home-remove-wishlist"].firstMatch.tap()
        XCTAssertTrue(element("home-widget-wishlist", in: app).waitForNonExistence(timeout: 5))
        app.buttons["home-done"].firstMatch.tap()
        XCTAssertTrue(app.buttons["home-edit"].firstMatch.waitForExistence(timeout: 5))
        app.terminate()

        let again = launch(reset: false)
        XCTAssertTrue(element("home-widget-shelves", in: again).exists)
        XCTAssertFalse(element("home-widget-wishlist", in: again).exists, "the removal should have been kept")
    }
}
