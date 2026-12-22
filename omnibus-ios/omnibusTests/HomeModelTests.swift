//  HomeModelTests.swift
//  What Home shows and how an edit session behaves, against a fake set of
//  feeds and a throwaway UserDefaults. Mirrors the Android client's
//  HomeViewModelTest and HomeWashTest for the cases that apply on iOS.

import Foundation
import Testing

@testable import omnibus

private let requestsOff = AvailabilityContext(clubsDisabled: false, bookRequests: false, hasCamera: true)

private func scratchDefaults() -> UserDefaults {
    let name = "omnibus.tests.homeModel.\(UUID().uuidString)"
    let defaults = UserDefaults(suiteName: name)!
    defaults.removePersistentDomain(forName: name)
    return defaults
}

/// Writes a layout of `kinds`, each at `size`, that has met every kind unless told otherwise.
@discardableResult
private func save(
    _ kinds: [HomeWidgetKind], size: WidgetSize = .oneByOne, seen: Set<HomeWidgetKind> = Set(HomeWidgetKind.allCases),
    in defaults: UserDefaults
) -> HomeLayout {
    let layout = HomeLayout(
        placements: pack(kinds.map { HomeItem(kind: $0, size: size) }), seen: seen, lastSizes: [:])
    HomeLayoutStore(defaults: defaults).save(layout)
    return layout
}

private func stored(_ defaults: UserDefaults, context: AvailabilityContext = allAvailable) -> HomeLayout {
    HomeLayoutStore(defaults: defaults).load(context: context).layout
}

private func storedText(_ defaults: UserDefaults) -> String? {
    defaults.string(forKey: HomeLayoutStore.layoutKey)
}

private func kinds(_ items: [HomeItem]) -> [HomeWidgetKind] { items.map(\.kind) }

/// What a feed was asked for, in order.
private final class FeedLog: @unchecked Sendable {
    var calls: [String] = []
}

private func just<T: Sendable>(_ value: T) -> HomeStream<T> {
    AsyncThrowingStream { continuation in
        continuation.yield(CacheRead(value: value, isFresh: true))
        continuation.finish()
    }
}

private func feeds(
    log: FeedLog = FeedLog(), currentRead: [ResumePoint]? = nil, clubs: [ClubSummary]? = nil
) -> HomeFeeds {
    var feeds = HomeFeeds.failing
    feeds.currentRead = {
        log.calls.append("current_read")
        return currentRead.map { just($0) } ?? homeFailingStream()
    }
    feeds.clubs = {
        log.calls.append("clubs")
        return clubs.map { just($0) } ?? homeFailingStream()
    }
    feeds.stats = { figure in
        log.calls.append("stats:\(figure.rawValue)")
        return homeFailingStream()
    }
    feeds.wishlist = {
        log.calls.append("wishlist")
        return homeFailingStream()
    }
    return feeds
}

private func point(_ uuid: String) -> ResumePoint {
    ResumePoint(
        record: ProgressRecord(bookUUID: uuid, format: .epub, updatedAt: 1), book: clubBook(uuid, title: uuid))
}

@MainActor
private func model(
    _ defaults: UserDefaults, feeds: HomeFeeds = .failing, context: AvailabilityContext = allAvailable
) -> HomeModel {
    HomeModel(store: HomeLayoutStore(defaults: defaults), feeds: feeds, context: context)
}

private let startingKinds: [HomeWidgetKind] = [.currentRead, .clubs, .requests, .wishlist, .stats, .shelves]

@MainActor
@Suite("What Home shows")
struct HomeModelShownTests {
    @Test("with no saved layout it is the Starting Set, saved with no notice")
    func noSavedLayoutShowsTheStartingSetSavedWithNoNotice() {
        let defaults = scratchDefaults()
        let home = model(defaults)
        #expect(kinds(home.shownItems) == startingKinds)
        #expect(stored(defaults).items == home.shownItems)
        #expect(!home.resetNotice)
    }

    @Test("with requests off it leaves Requests out of what is shown and what is saved")
    func requestsOffLeavesRequestsOutOfShownAndSaved() {
        let defaults = scratchDefaults()
        let home = model(defaults, context: requestsOff)
        #expect(!kinds(home.shownItems).contains(.requests))
        #expect(!kinds(stored(defaults, context: requestsOff).items).contains(.requests))
    }

    @Test("a saved layout shows in order and saves nothing")
    func aSavedLayoutShowsInOrderAndSavesNothing() {
        let defaults = scratchDefaults()
        save([.stats, .library, .clubs], in: defaults)
        let before = storedText(defaults)
        let home = model(defaults)
        #expect(kinds(home.shownItems) == [.stats, .library, .clubs])
        #expect(storedText(defaults) == before)
    }

    @Test("requests off hides a saved Requests but keeps it saved")
    func requestsOffHidesASavedRequestsButKeepsIt() {
        let defaults = scratchDefaults()
        save([.stats, .requests], in: defaults)
        let before = storedText(defaults)
        let home = model(defaults, context: requestsOff)
        #expect(kinds(home.shownItems) == [.stats])
        #expect(kinds(home.layout.items) == [.stats, .requests])
        #expect(storedText(defaults) == before)
    }

    @Test("no camera hides Scanner")
    func noCameraHidesScanner() {
        let defaults = scratchDefaults()
        save([.scanner, .stats], in: defaults)
        let home = model(defaults, context: AvailabilityContext(clubsDisabled: false, bookRequests: true, hasCamera: false))
        #expect(kinds(home.shownItems) == [.stats])
    }

    @Test("clubs off drops Clubs from what is shown but not from what is saved")
    func clubsDisabledDropsClubsFromShownNotSaved() {
        let defaults = scratchDefaults()
        save([.stats, .clubs, .shelves], in: defaults)
        let before = storedText(defaults)
        let home = model(defaults)
        home.update(context: clubsOff)
        #expect(kinds(home.shownItems) == [.stats, .shelves])
        #expect(kinds(home.layout.items) == [.stats, .clubs, .shelves])
        #expect(storedText(defaults) == before)
    }

    @Test("clubs off leaves Clubs out of a Starting Set saved for the first time")
    func clubsDisabledLeavesClubsOutOfAFirstStartingSet() {
        let defaults = scratchDefaults()
        _ = model(defaults, context: clubsOff)
        #expect(!kinds(stored(defaults, context: clubsOff).items).contains(.clubs))
    }

    @Test("clubs back shows Clubs again at its saved place")
    func clubsBackShowsClubsAtItsSavedPlace() {
        let defaults = scratchDefaults()
        save([.stats, .clubs, .shelves], in: defaults)
        let home = model(defaults, context: clubsOff)
        home.update(context: allAvailable)
        #expect(kinds(home.shownItems) == [.stats, .clubs, .shelves])
    }

    @Test("an unreadable layout is replaced by the Starting Set and noticed once")
    func anUnreadableLayoutIsReplacedAndNoticedOnce() {
        let defaults = scratchDefaults()
        defaults.set("{", forKey: HomeLayoutStore.layoutKey)
        let home = model(defaults)
        #expect(kinds(home.shownItems) == startingKinds)
        #expect(home.resetNotice)
        home.noticeShown()
        #expect(!home.resetNotice)
        #expect(kinds(stored(defaults).items) == startingKinds)
    }

    @Test("a second model after a reset shows no notice")
    func aSecondModelAfterAResetShowsNoNotice() {
        let defaults = scratchDefaults()
        defaults.set("{", forKey: HomeLayoutStore.layoutKey)
        _ = model(defaults)
        #expect(!model(defaults).resetNotice)
    }
}

@MainActor
@Suite("Editing Home")
struct HomeModelEditingTests {
    @Test("Home starts not editing")
    func startsNotEditing() {
        #expect(!model(scratchDefaults()).isEditing)
    }

    @Test("Done writes the layout once, with every edit in it")
    func doneWritesOnceWithEveryEdit() {
        let defaults = scratchDefaults()
        save([.clubs, .stats], in: defaults)
        let home = model(defaults)
        home.startEditing()
        home.remove(.stats)
        home.resize(.clubs, to: .threeByOne)
        home.add(.library, size: .twoByOne)
        home.done()

        let saved = stored(defaults)
        #expect(!home.isEditing)
        #expect(saved.items == [
            HomeItem(kind: .clubs, size: .threeByOne), HomeItem(kind: .library, size: .twoByOne),
        ])
        #expect(saved.lastSizes == [.stats: .oneByOne])
    }

    @Test("a second model over the store shows the saved edits")
    func aSecondModelOverTheStoreShowsTheSavedEdits() {
        let defaults = scratchDefaults()
        save([.clubs, .stats], in: defaults)
        let first = model(defaults)
        first.startEditing()
        first.remove(.clubs)
        first.done()
        #expect(model(defaults).shownItems == first.shownItems)
    }

    @Test("edits show at once but write nothing until Done")
    func editsShowAtOnceButWriteNothingUntilDone() {
        let defaults = scratchDefaults()
        save([.clubs, .stats], in: defaults)
        let before = storedText(defaults)
        let home = model(defaults)
        home.startEditing()
        home.remove(.stats)
        #expect(kinds(home.shownItems) == [.clubs])
        #expect(storedText(defaults) == before)
    }

    @Test("a removed widget is addable at the size it had")
    func aRemovedWidgetIsAddableAtItsLastSize() {
        let defaults = scratchDefaults()
        save([.clubs, .stats], size: .twoByOne, in: defaults)
        let home = model(defaults)
        home.remove(.stats)
        #expect(home.addableWidgets.contains(AddableWidget(kind: .stats, startSize: .twoByOne)))
    }

    @Test("a widget never placed starts on its smallest size and goes in the first gap it fits")
    func aNeverPlacedWidgetStartsSmallestAndGoesInTheFirstGapItFits() {
        let defaults = scratchDefaults()
        save([.clubs], in: defaults)
        let home = model(defaults)
        #expect(home.addableWidgets.contains(AddableWidget(kind: .library, startSize: .oneByOne)))
        home.add(.library, size: .twoByOne)
        #expect(home.shownPlacements.last == Placement(item: HomeItem(kind: .library, size: .twoByOne), column: 1, row: 0))
    }

    @Test("adding fills the first gap it fits")
    func addingFillsTheFirstGapItFits() {
        let defaults = scratchDefaults()
        HomeLayoutStore(defaults: defaults).save(homeLayout(of: gapsPlacements))
        let home = model(defaults)
        home.startEditing()
        home.add(.clubs, size: .oneByOne)
        let added = home.shownPlacements.first { $0.item.kind == .clubs }
        #expect(added == Placement(item: HomeItem(kind: .clubs, size: .oneByOne), column: 2, row: 1))
    }

    @Test("requests off doesn't offer Requests in Add a Widget")
    func requestsOffIsNotAddable() {
        let home = model(scratchDefaults(), context: requestsOff)
        #expect(!home.addableWidgets.map(\.kind).contains(.requests))
    }

    @Test("a move puts the widget on the cells given, and the wash follows the new first widget")
    func aMovePutsTheWidgetOnTheCellsGivenAndTheWashFollowsTheNewFirstWidget() async {
        let defaults = scratchDefaults()
        save([.currentRead, .requests], in: defaults)
        let points = [point("a")]
        let home = model(defaults, feeds: feeds(currentRead: points))
        await home.refresh()
        home.startEditing()
        let before = home.washBook

        home.move(.currentRead, toColumn: 2, row: 0)

        #expect(kinds(home.shownItems) == [.requests, .currentRead])
        #expect(home.shownPlacements.map { [$0.column, $0.row] } == [[1, 0], [2, 0]])
        #expect(before == points[0].book)
        #expect(home.washBook == nil)
    }

    @Test("a move it can't make leaves the layout")
    func aMoveItCannotMakeLeavesTheLayout() {
        let defaults = scratchDefaults()
        save([.stats, .library], in: defaults)
        let home = model(defaults)
        home.startEditing()

        home.move(.stats, toColumn: 1, row: 0)
        home.done()

        #expect(kinds(home.shownItems) == [.stats, .library])
        #expect(home.shownPlacements.map { [$0.column, $0.row] } == [[0, 0], [1, 0]])
    }

    @Test("a hidden widget keeps its saved cell through a move")
    func aHiddenWidgetKeepsItsSavedCellThroughAMove() {
        let defaults = scratchDefaults()
        save([.currentRead, .clubs, .requests, .stats], in: defaults)
        let home = model(defaults, context: clubsOff)
        home.startEditing()
        home.move(.currentRead, toColumn: 1, row: 0)
        home.done()

        #expect(kinds(home.shownItems) == [.currentRead, .requests, .stats])
        let clubs = stored(defaults).placements.first { $0.item.kind == .clubs }
        #expect(clubs == Placement(item: HomeItem(kind: .clubs, size: .oneByOne), column: 1, row: 0))
    }

    @Test("a widget that comes back over cells another took shows at its first gap")
    func aWidgetThatComesBackOverCellsAnotherTookShowsAtItsFirstGap() {
        let defaults = scratchDefaults()
        save([.clubs, .requests], in: defaults)
        let home = model(defaults, context: clubsOff)
        home.startEditing()
        home.move(.requests, toColumn: 0, row: 0)
        home.done()

        home.update(context: allAvailable)

        #expect(home.shownPlacements.map { "\($0.item.kind.rawValue) \($0.column),\($0.row)" } == [
            "requests 0,0", "clubs 1,0",
        ])
    }

    @Test("a layout with blank spaces is what a second model over the store shows")
    func aLayoutWithBlankSpacesIsWhatASecondModelShows() {
        let defaults = scratchDefaults()
        HomeLayoutStore(defaults: defaults).save(homeLayout(of: gapsPlacements))
        let first = model(defaults)
        first.startEditing()
        first.move(.library, toColumn: 1, row: 2)
        first.done()

        #expect(model(defaults).shownPlacements == gapsBeforePlacements)
    }

    @Test("the dot shows until edit mode opens, then the kind is seen")
    func theDotShowsUntilEditModeOpensThenTheKindIsSeen() {
        let defaults = scratchDefaults()
        save([.stats], seen: [.stats], in: defaults)
        let home = model(defaults)
        #expect(home.hasNewKinds)

        home.startEditing()
        home.done()

        #expect(!home.hasNewKinds)
        #expect(stored(defaults).seen == Set(HomeWidgetKind.allCases))
    }

    @Test("an unavailable new kind shows no dot and stays new")
    func anUnavailableNewKindShowsNoDotAndStaysNew() {
        let defaults = scratchDefaults()
        save([.stats], seen: Set(HomeWidgetKind.allCases).subtracting([.requests]), in: defaults)
        let home = model(defaults, context: requestsOff)
        #expect(!home.hasNewKinds)

        home.startEditing()
        home.resize(.stats, to: .twoByOne)
        home.done()

        #expect(!stored(defaults).seen.contains(.requests))
    }

    @Test("a new kind that becomes available shows the dot")
    func aNewKindThatBecomesAvailableShowsTheDot() {
        let defaults = scratchDefaults()
        save([.stats], seen: Set(HomeWidgetKind.allCases).subtracting([.requests]), in: defaults)
        let home = model(defaults, context: requestsOff)
        home.update(context: allAvailable)
        #expect(home.hasNewKinds)
    }

    @Test("leaving while editing ends edit mode the way Done does")
    func leavingWhileEditingEndsLikeDone() {
        let defaults = scratchDefaults()
        save([.stats, .library], in: defaults)
        let home = model(defaults)
        home.startEditing()
        home.remove(.library)
        home.leave()

        #expect(!home.isEditing)
        #expect(kinds(stored(defaults).items) == [.stats])
    }
}

@MainActor
@Suite("Loading Home's widgets")
struct HomeModelLoadingTests {
    @Test("a refresh asks only for the widgets as they are now")
    func refreshAsksOnlyForWidgetsAsTheyAreNow() async {
        let defaults = scratchDefaults()
        save([.stats, .clubs], in: defaults)
        let log = FeedLog()
        let home = model(defaults, feeds: feeds(log: log))
        home.remove(.clubs)

        await home.refresh()

        #expect(log.calls == ["stats:minutes_today"])
    }

    @Test("a refresh asks for a widget by its option")
    func refreshAsksForAWidgetByItsOption() async {
        let defaults = scratchDefaults()
        save([.stats], size: .twoByOne, in: defaults)
        let log = FeedLog()
        let home = model(defaults, feeds: feeds(log: log))
        home.setOption(.stats, key: "figure", value: "streak")

        await home.refresh()

        #expect(log.calls == ["stats:streak"])
    }

    @Test("the shortcut widgets load nothing")
    func shortcutsLoadNothing() async {
        let defaults = scratchDefaults()
        save([.search, .scanner], in: defaults)
        let log = FeedLog()
        let home = model(defaults, feeds: feeds(log: log))

        await home.refresh()

        #expect(log.calls.isEmpty)
    }

    @Test("one widget failing leaves the others loaded")
    func oneWidgetFailingLeavesTheOthers() async {
        let defaults = scratchDefaults()
        save([.clubs, .currentRead], in: defaults)
        let home = model(defaults, feeds: feeds(currentRead: [point("a")]))

        await home.refresh()

        #expect(home.state(for: HomeItem(kind: .clubs, size: .oneByOne)).isFailed)
        #expect(home.state(for: HomeItem(kind: .currentRead, size: .oneByOne)).isLoaded)
    }

    @Test("a widget is loading before it has been asked for")
    func aWidgetIsLoadingBeforeItHasBeenAskedFor() {
        let defaults = scratchDefaults()
        save([.clubs], in: defaults)
        let home = model(defaults)
        #expect(home.state(for: HomeItem(kind: .clubs, size: .oneByOne)).isLoading)
    }
}

@MainActor
@Suite("Previewing a widget on Add a Widget")
struct HomeModelPreviewTests {
    @Test("a preview loads a kind that is not on Home by its default option")
    func aPreviewLoadsAKindNotOnHomeByItsDefaultOption() async {
        let defaults = scratchDefaults()
        save([.clubs], in: defaults)
        let log = FeedLog()
        let home = model(defaults, feeds: feeds(log: log))

        await home.preview(.stats)

        #expect(log.calls == ["stats:minutes_today"])
        #expect(home.state(for: HomeItem(kind: .stats, size: .oneByOne)).isFailed)
    }

    @Test("a preview loads a widget removed earlier this session again")
    func aPreviewLoadsAWidgetRemovedEarlierThisSessionAgain() async {
        let defaults = scratchDefaults()
        save([.currentRead], in: defaults)
        let log = FeedLog()
        let home = model(defaults, feeds: feeds(log: log, currentRead: [point("a")]))
        await home.refresh()
        home.remove(.currentRead)

        await home.preview(.currentRead)

        #expect(log.calls == ["current_read", "current_read"])
    }

    @Test("a preview shows at whichever size the page picks")
    func aPreviewShowsAtWhicheverSizeThePagePicks() async {
        let defaults = scratchDefaults()
        save([.clubs], in: defaults)
        let home = model(defaults, feeds: feeds(currentRead: [point("a")]))

        await home.preview(.currentRead)

        #expect(home.state(for: HomeItem(kind: .currentRead, size: .oneByOne)).isLoaded)
        #expect(home.state(for: HomeItem(kind: .currentRead, size: .twoByOne)).isLoaded)
    }

    @Test("ending a preview that was not added lets go of it")
    func endingAPreviewThatWasNotAddedLetsGoOfIt() async {
        let defaults = scratchDefaults()
        save([.clubs], in: defaults)
        let home = model(defaults, feeds: feeds(currentRead: [point("a")]))
        await home.preview(.currentRead)

        home.endPreview(.currentRead)

        #expect(home.state(for: HomeItem(kind: .currentRead, size: .oneByOne)).isLoading)
    }

    @Test("ending a preview after adding keeps the widget loaded")
    func endingAPreviewAfterAddingKeepsTheWidgetLoaded() async {
        let defaults = scratchDefaults()
        save([.clubs], in: defaults)
        let home = model(defaults, feeds: feeds(currentRead: [point("a")]))
        await home.preview(.currentRead)
        home.add(.currentRead, size: .twoByOne)

        home.endPreview(.currentRead)

        #expect(home.state(for: HomeItem(kind: .currentRead, size: .twoByOne)).isLoaded)
    }

    @Test("ending a preview leaves Home's widgets loaded")
    func endingAPreviewLeavesHomesWidgetsLoaded() async {
        let defaults = scratchDefaults()
        save([.currentRead], in: defaults)
        let home = model(defaults, feeds: feeds(currentRead: [point("a")]))
        await home.refresh()
        await home.preview(.clubs)

        home.endPreview(.clubs)

        #expect(home.state(for: HomeItem(kind: .currentRead, size: .oneByOne)).isLoaded)
    }
}

@MainActor
@Suite("The wash at the top of Home")
struct HomeWashTests {
    private let points = [point("a"), point("b")]

    private func loaded(_ kinds: [HomeWidgetKind], feeds: HomeFeeds) async -> HomeModel {
        let defaults = scratchDefaults()
        save(kinds, size: .threeByTwo, in: defaults)
        let home = model(defaults, feeds: feeds)
        await home.refresh()
        return home
    }

    @Test("is the book Current Read shows when it is first")
    func theWashIsTheBookCurrentReadShows() async {
        let home = await loaded([.currentRead, .stats], feeds: feeds(currentRead: points))
        #expect(home.leadingWashBook(items: home.shownItems, shownPage: 0) == points[0].book)
        #expect(home.washBook == points[0].book)
    }

    @Test("follows the page Current Read swipes to")
    func theWashFollowsThePageCurrentReadSwipesTo() async {
        let home = await loaded([.currentRead, .clubs], feeds: feeds(currentRead: points))
        home.pageShown(.currentRead, page: 1)
        home.pageShown(.clubs, page: 0)
        #expect(home.washBook == points[1].book)
    }

    @Test("is none when another widget is first")
    func theWashIsNoneWhenAnotherWidgetIsFirst() async {
        let home = await loaded([.requests, .currentRead], feeds: feeds(currentRead: points))
        #expect(home.washBook == nil)
    }

    @Test("is none before Current Read loads, when it fails, or with nothing in progress")
    func theWashIsNoneBeforeCurrentReadLoadsOrWithNothingInProgress() async {
        let defaults = scratchDefaults()
        save([.currentRead], size: .threeByTwo, in: defaults)
        let beforeLoad = model(defaults, feeds: feeds(currentRead: points))
        #expect(beforeLoad.washBook == nil)

        let failed = await loaded([.currentRead], feeds: feeds(currentRead: nil))
        #expect(failed.washBook == nil)

        let empty = await loaded([.currentRead], feeds: feeds(currentRead: []))
        #expect(empty.washBook == nil)
    }

    @Test("is the current book of the club shown")
    func theWashIsTheClubsCurrentBook() async {
        let clubs = [clubSummary(id: 1, book: clubBook("c1")), clubSummary(id: 2, book: nil)]
        let home = await loaded([.clubs], feeds: feeds(clubs: clubs))
        #expect(home.washBook?.uuid == "c1")
    }

    @Test("is none for a club between books")
    func theWashIsNoneForAClubBetweenBooks() async {
        let clubs = [clubSummary(id: 1, book: clubBook("c1")), clubSummary(id: 2, book: nil)]
        let home = await loaded([.clubs], feeds: feeds(clubs: clubs))
        home.pageShown(.clubs, page: 1)
        #expect(home.washBook == nil)
    }

    @Test("is none with no widgets")
    func theWashIsNoneWithNoWidgets() async {
        let home = await loaded([], feeds: feeds(currentRead: points))
        #expect(home.leadingWashBook(items: [], shownPage: 0) == nil)
    }

    @Test("the tone is lightness 0.24 on a dark ground, its chroma scaled by 0.6")
    func theWashIsTheToneAt024OnDarkWithChromaScaled() {
        let wash = OKLCH(0.5, 0.1, 250).continueWash(onLightGround: false)
        #expect(abs(wash.l - 0.24) < 1e-9)
        #expect(abs(wash.c - 0.06) < 1e-9)
        #expect(wash.h == 250)
    }

    @Test("the tone is lightness 0.93 on a light ground")
    func theWashIsTheToneAt093OnLight() {
        let wash = OKLCH(0.5, 0.1, 250).continueWash(onLightGround: true)
        #expect(abs(wash.l - 0.93) < 1e-9)
        #expect(abs(wash.c - 0.06) < 1e-9)
    }
}
