//  HomeUITests.swift
//  Home as the app's first tab: a fresh install lands on it showing the
//  Starting Set, and a layout the app can't read is replaced, with a toast the
//  once. Hermetic: launched into the signed-in shell with Home reading fixed
//  fixtures (`--uitest-home-fixtures`), and the server never answers.

import XCTest

final class HomeUITests: XCTestCase {
    override func setUpWithError() throws {
        continueAfterFailure = false
    }

    private static let shell = [
        "--uitest-shell", "--uitest-offline", "--uitest-home-fixtures", "--uitest-book-requests",
    ]

    private func launch(_ extra: [String] = [], reset: Bool = true) -> XCUIApplication {
        let app = XCUIApplication()
        app.launchArguments += (reset ? ["--uitest-reset"] : []) + Self.shell + extra
        app.launch()
        return app
    }

    private func element(_ identifier: String, in app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any).matching(identifier: identifier).firstMatch
    }

    /// Adds `kind` at `size` through the pencil, then scrolls Home until the widget can be tapped.
    private func addWidget(_ kind: String, size: String, in app: XCUIApplication) {
        let pencil = app.buttons["home-edit"].firstMatch
        XCTAssertTrue(pencil.waitForExistence(timeout: 20), "the pencil should be on Home")
        pencil.tap()
        let add = app.buttons["home-add"].firstMatch
        XCTAssertTrue(add.waitForExistence(timeout: 5), "editing should offer +")
        add.tap()
        let row = app.buttons["home-add-row-\(kind)"].firstMatch
        XCTAssertTrue(row.waitForExistence(timeout: 5), "\(kind) should be offered")
        row.tap()
        let option = app.buttons["home-add-size-\(size)"].firstMatch
        XCTAssertTrue(option.waitForExistence(timeout: 5), "the size page should open")
        option.tap()
        app.buttons["home-add-confirm"].firstMatch.tap()
        app.buttons["home-done"].firstMatch.tap()

        let widget = element("home-widget-\(kind)", in: app)
        for _ in 0..<10 where !(widget.exists && widget.isHittable) { app.swipeUp() }
        XCTAssertTrue(widget.exists && widget.isHittable, "\(kind) should scroll into reach")
    }

    /// Read off the field itself: it stays true when a hardware keyboard hides the software one.
    private func hasKeyboardFocus(_ field: XCUIElement) -> Bool {
        field.value(forKey: "hasKeyboardFocus") as? Bool ?? false
    }

    func testAFreshInstallLandsOnHomeShowingTheStartingSet() throws {
        let app = launch()
        let home = app.buttons["Home"].firstMatch
        XCTAssertTrue(home.waitForExistence(timeout: 20), "the shell should show a Home tab")
        XCTAssertTrue(home.isSelected, "the app should open on Home")

        let startingSet = [
            ("current_read", "3x2"), ("clubs", "2x1"), ("requests", "1x1"),
            ("wishlist", "1x1"), ("stats", "2x1"), ("shelves", "3x1"),
        ]
        var frames: [CGRect] = []
        for (kind, size) in startingSet {
            let widget = element("home-widget-\(kind)", in: app)
            XCTAssertTrue(widget.waitForExistence(timeout: 10), "\(kind) should be on Home")
            XCTAssertEqual(widget.value as? String, size, "\(kind) should be \(size)")
            frames.append(widget.frame)
        }
        for ((before, after), index) in zip(zip(frames, frames.dropFirst()), 1...) {
            let below = after.minY > before.minY + 1
            let beside = abs(after.minY - before.minY) <= 1 && after.minX > before.minX
            XCTAssertTrue(below || beside, "\(startingSet[index].0) should follow \(startingSet[index - 1].0)")
        }
        XCTAssertFalse(element("home-widget-library", in: app).exists, "Library waits in Add a Widget")
    }

    func testACorruptLayoutResetsWithAToastOnce() throws {
        let app = launch(["--uitest-home-corrupt"])
        XCTAssertTrue(
            element("home-toast", in: app).waitForExistence(timeout: 20),
            "a layout that can't be read should say it was reset"
        )
        XCTAssertTrue(element("home-widget-shelves", in: app).exists, "Home should show the Starting Set")
        app.terminate()

        let again = launch(reset: false)
        XCTAssertTrue(element("home-widget-shelves", in: again).waitForExistence(timeout: 20))
        XCTAssertFalse(element("home-toast", in: again).exists, "the notice shows once")
    }

    func testTheTabsAreHomeLibrarySearchYou() throws {
        let app = launch()
        let labels = ["Home", "Library", "Search", "You"]
        var edges: [CGFloat] = []
        for label in labels {
            let tab = app.buttons[label].firstMatch
            XCTAssertTrue(tab.waitForExistence(timeout: 20), "the bar should hold \(label)")
            edges.append(tab.frame.minX)
        }
        XCTAssertEqual(edges, edges.sorted(), "the tabs should run Home, Library, Search, You")
        XCTAssertFalse(app.buttons["Stats"].exists, "Stats leaves the bar")
    }
    func testTheSearchWidgetFocusesTheFieldOnceNotWheneverSearchReappears() throws {
        let app = launch()
        addWidget("search", size: "3x1", in: app)
        element("home-widget-search", in: app).tap()

        let field = app.textFields["search-query"].firstMatch
        XCTAssertTrue(field.waitForExistence(timeout: 10), "the widget should open Search")
        let focused = NSPredicate { _, _ in self.hasKeyboardFocus(field) }
        expectation(for: focused, evaluatedWith: nil)
        waitForExpectations(timeout: 5)

        app.buttons["Cancel"].firstMatch.tap()
        app.buttons["Library"].firstMatch.tap()
        app.buttons["Search"].firstMatch.tap()
        XCTAssertTrue(field.waitForExistence(timeout: 10), "Search should come back")
        let refocused = XCTNSPredicateExpectation(predicate: focused, object: nil)
        XCTAssertEqual(
            XCTWaiter().wait(for: [refocused], timeout: 2), .timedOut, "coming back to Search shouldn't take focus again")
    }
    func testTheScannerWidgetsGlyphOnlyScanButtonStaysAVoiceOverButton() throws {
        // The simulator has no camera, so the launch says it has one for Scanner to be offered.
        let app = launch(["--uitest-home-camera"])
        addWidget("scanner", size: "2x1", in: app)
        XCTAssertTrue(
            app.buttons["Scan a barcode"].firstMatch.waitForExistence(timeout: 5),
            "the Scan button carries no text, so its label must keep it a button")
    }

    func testAHomeWidgetOpensTheTabItAsksForOnItsRoot() throws {
        let app = launch()
        addWidget("search", size: "3x1", in: app)

        app.buttons["Search"].firstMatch.tap()
        let shelves = app.buttons.matching(NSPredicate(format: "label BEGINSWITH 'Shelves'")).firstMatch
        XCTAssertTrue(shelves.waitForExistence(timeout: 10), "Search should browse to Shelves")
        shelves.tap()
        let pushed = app.navigationBars["Shelves"]
        XCTAssertTrue(pushed.waitForExistence(timeout: 10), "Shelves should be pushed on Search")

        app.buttons["Home"].firstMatch.tap()
        let widget = element("home-widget-search", in: app)
        for _ in 0..<10 where !(widget.exists && widget.isHittable) { app.swipeUp() }
        widget.tap()

        XCTAssertTrue(element("search-query", in: app).waitForExistence(timeout: 10), "Search should open on its root")
        XCTAssertFalse(pushed.exists, "what Search had pushed should be gone")
    }
}
