//  HomeLayoutTests.swift
//  Home's saved layout: how a stored one is read back, what the device makes
//  available, the Starting Set, and the store that keeps it in UserDefaults.
//  Mirrors the Android client's HomeLayoutTest case for case.

import Foundation
import Testing

@testable import omnibus

private let everyKind = Set(HomeWidgetKind.allCases)
private let everyKey = HomeWidgetKind.allCases.map { "\"\($0.rawValue)\"" }.joined(separator: ",")
private let allAvailable = AvailabilityContext(clubsDisabled: false, bookRequests: true, hasCamera: true)

private struct NotLoaded: Error {}

private func stored(_ items: String, seen: String? = nil, version: String = "\"version\":1") -> String {
    #"{\#(version),"items":[\#(items)],"seen":[\#(seen ?? everyKey)],"last_sizes":{}}"#
}

private func loaded(
    _ json: String, offered: Set<HomeWidgetKind> = everyKind
) throws -> (layout: HomeLayout, newKinds: Set<HomeWidgetKind>) {
    guard case let .loaded(layout, newKinds) = decodeHomeLayout(json, offered: offered) else {
        throw NotLoaded()
    }
    return (layout, newKinds)
}

private func scratchDefaults() -> UserDefaults {
    let name = "omnibus.tests.homeLayout.\(UUID().uuidString)"
    let defaults = UserDefaults(suiteName: name)!
    defaults.removePersistentDomain(forName: name)
    return defaults
}

private func context(
    clubsDisabled: Bool = false, bookRequests: Bool = true, hasCamera: Bool = true
) -> AvailabilityContext {
    AvailabilityContext(clubsDisabled: clubsDisabled, bookRequests: bookRequests, hasCamera: hasCamera)
}

private func layout(_ items: [HomeItem], seen: Set<HomeWidgetKind> = [], lastSizes: [HomeWidgetKind: WidgetSize] = [:])
    -> HomeLayout
{
    HomeLayout(items: items, seen: seen, lastSizes: lastSizes)
}

private let everyKindSmall = layout(
    HomeWidgetKind.allCases.map { kind in
        HomeItem(kind: kind, size: .oneByOne, options: kind.option.map { [$0.key: $0.values[1]] } ?? [:])
    },
    seen: everyKind,
    lastSizes: [.clubs: .threeByTwo, .stats: .twoByOne]
)

private let layoutsToRoundTrip: [HomeLayout] = [
    layout([]),
    startingSet(context: allAvailable),
    everyKindSmall,
]

private let contexts: [AvailabilityContext] = [
    allAvailable,
    context(clubsDisabled: true),
    context(bookRequests: false),
    context(hasCamera: false),
    context(clubsDisabled: true, bookRequests: false, hasCamera: false),
]

@Suite("Decoding a stored Home layout")
struct HomeLayoutDecodeTests {
    @Test(
        "text that isn't a layout object resets",
        arguments: ["", "{", "not json", "[]", "null", "\"clubs\"", #"{"version":1}"#]
    )
    func anUnparseableLayoutResets(text: String) {
        #expect(decodeHomeLayout(text, offered: everyKind) == .reset)
    }

    @Test(
        "a missing, newer or string version resets",
        arguments: [
            #"{"items":[],"seen":[]}"#,
            #"{"version":\#(homeLayoutVersion + 1),"items":[],"seen":[]}"#,
            #"{"version":"1","items":[],"seen":[]}"#,
        ]
    )
    func aMissingNewerOrStringVersionResets(text: String) {
        #expect(decodeHomeLayout(text, offered: everyKind) == .reset)
    }

    @Test("an item naming an unknown kind is dropped and the rest load")
    func anUnknownKindIsDroppedSilently() throws {
        let json = stored(#"{"kind":"authors","size":"1x1"},{"kind":"clubs","size":"2x1"}"#)
        #expect(try loaded(json).layout.items == [HomeItem(kind: .clubs, size: .twoByOne)])
    }

    @Test(
        "an item with a size its kind doesn't allow is dropped and the rest load",
        arguments: [
            #"{"kind":"scanner","size":"2x2"}"#,
            #"{"kind":"search","size":"3x2"}"#,
            #"{"kind":"clubs","size":"4x4"}"#,
        ]
    )
    func aSizeItsKindDoesNotAllowIsDropped(bad: String) throws {
        let json = stored(#"\#(bad),{"kind":"stats","size":"1x1"}"#)
        #expect(try loaded(json).layout.items == [HomeItem(kind: .stats, size: .oneByOne)])
    }

    @Test("a kind listed twice keeps the first")
    func aDuplicateKindKeepsTheFirst() throws {
        let json = stored(#"{"kind":"clubs","size":"2x1"},{"kind":"clubs","size":"3x1"}"#)
        #expect(try loaded(json).layout.items == [HomeItem(kind: .clubs, size: .twoByOne)])
    }

    @Test("an option value its kind doesn't know is kept and reads as the default")
    func anUnknownOptionValueReadsAsTheDefault() throws {
        let json = stored(#"{"kind":"requests","size":"2x1","options":{"scope":"household"}}"#)
        let item = try #require(loaded(json).layout.items.first)
        #expect(item.kind == .requests)
        #expect(item.options == ["scope": "household"])
        #expect(item.optionValue == "mine")
    }

    @Test("a layout with every item removed loads rather than resetting")
    func anEmptyLayoutLoadsRatherThanResetting() throws {
        #expect(try loaded(stored("")).layout.items.isEmpty)
    }

    @Test("an offered kind the layout never met waits in Add a Widget as new")
    func anUnseenOfferedKindWaitsInAddAWidgetAsNew() throws {
        let json = stored(#"{"kind":"clubs","size":"2x1"}"#, seen: #""clubs""#)
        let result = try loaded(json, offered: [.clubs, .series])
        #expect(result.layout.items == [HomeItem(kind: .clubs, size: .twoByOne)])
        #expect(result.newKinds == [.series])
        #expect(addable(result.layout, context: allAvailable).contains(.series))
    }

    @Test("an unseen kind that isn't offered is not new")
    func anUnseenKindThatIsNotOfferedIsNotNew() throws {
        let json = stored(#"{"kind":"clubs","size":"2x1"}"#, seen: #""clubs""#)
        #expect(try loaded(json, offered: [.clubs]).newKinds.isEmpty)
    }

    @Test("encoding then decoding gives the same layout back", arguments: layoutsToRoundTrip)
    func encodingRoundTripsEveryLayout(original: HomeLayout) throws {
        #expect(try loaded(encodeHomeLayout(original)).layout == original)
    }
}

@Suite("The widgets a Home layout can hold")
struct HomeWidgetKindTests {
    @Test("Stats reads minutes today until another figure is stored")
    func statsReadsMinutesTodayUntilAnotherFigureIsStored() {
        #expect(HomeItem(kind: .stats, size: .twoByOne).optionValue == "minutes_today")
    }

    @Test("Search and Scanner stop at 3x1", arguments: [HomeWidgetKind.search, .scanner])
    func searchAndScannerStopAtThreeByOne(kind: HomeWidgetKind) {
        #expect(kind.sizes == [.oneByOne, .twoByOne, .threeByOne])
        #expect(!kind.hasFeed)
    }

    @Test("every other kind comes in all five sizes")
    func everyOtherKindComesInAllFiveSizes() {
        for kind in HomeWidgetKind.allCases where kind != .search && kind != .scanner {
            #expect(kind.sizes == WidgetSize.allCases, "\(kind)")
            #expect(kind.hasFeed, "\(kind)")
        }
    }
}

@Suite("What Home shows")
struct HomeAvailabilityTests {
    private let clubsInTheMiddle = stored(
        #"{"kind":"stats","size":"2x1"},{"kind":"clubs","size":"3x1"},{"kind":"shelves","size":"3x1"}"#
    )

    @Test("clubs off hides Clubs while the saved layout keeps it")
    func clubsOffHidesClubsButKeepsItSaved() throws {
        let saved = try loaded(clubsInTheMiddle).layout
        let shown = visibleItems(saved, context: context(clubsDisabled: true))
        #expect(shown.map(\.kind) == [.stats, .shelves])
        #expect(saved.items[1] == HomeItem(kind: .clubs, size: .threeByOne))
    }

    @Test("clubs back shows Clubs at its saved size and place")
    func clubsBackShowsItAtItsSavedSizeAndPlace() throws {
        let saved = try loaded(clubsInTheMiddle).layout
        #expect(visibleItems(saved, context: allAvailable)[1] == HomeItem(kind: .clubs, size: .threeByOne))
    }

    @Test("requests off hides Requests and no camera hides Scanner")
    func requestsOffAndNoCameraHideTheirWidgets() throws {
        let saved = try loaded(stored(#"{"kind":"requests","size":"1x1"},{"kind":"scanner","size":"1x1"}"#)).layout
        #expect(visibleItems(saved, context: context(bookRequests: false)).map(\.kind) == [.scanner])
        #expect(visibleItems(saved, context: context(hasCamera: false)).map(\.kind) == [.requests])
    }

    @Test("Add a Widget offers no unavailable kind")
    func addAWidgetOffersNoUnavailableKind() {
        let empty = layout([])
        let offered = addable(empty, context: context(clubsDisabled: true, hasCamera: false))
        #expect(!offered.contains(.clubs))
        #expect(!offered.contains(.scanner))
    }

    @Test("Add a Widget never lists a kind already on Home", arguments: layoutsToRoundTrip, contexts)
    func addAWidgetNeverListsAKindOnHome(home: HomeLayout, context: AvailabilityContext) {
        let placed = Set(home.items.map(\.kind))
        #expect(addable(home, context: context).allSatisfy { !placed.contains($0) })
    }

    @Test("Add a Widget lists every available kind that isn't on Home, in kind order", arguments: layoutsToRoundTrip, contexts)
    func addAWidgetListsEveryAvailableKindNotOnHome(home: HomeLayout, context: AvailabilityContext) {
        let placed = Set(home.items.map(\.kind))
        let expected = HomeWidgetKind.allCases.filter { !placed.contains($0) && available($0, context: context) }
        #expect(addable(home, context: context) == expected)
    }
}

@Suite("The Starting Set")
struct HomeStartingSetTests {
    @Test("is Current Read 3x2, Clubs 2x1, Requests 1x1, Wishlist 1x1, Stats 2x1 and Shelves 3x1")
    func theStartingSetIsTheSixInOrder() {
        #expect(startingSet(context: allAvailable).items == [
            HomeItem(kind: .currentRead, size: .threeByTwo),
            HomeItem(kind: .clubs, size: .twoByOne),
            HomeItem(kind: .requests, size: .oneByOne),
            HomeItem(kind: .wishlist, size: .oneByOne),
            HomeItem(kind: .stats, size: .twoByOne),
            HomeItem(kind: .shelves, size: .threeByOne),
        ])
    }

    @Test("leaves Library, Series, Search and Scanner waiting with no new kind")
    func theStartingSetLeavesLibrarySeriesSearchScannerWaitingWithNoNewKind() throws {
        let set = startingSet(context: allAvailable)
        #expect(addable(set, context: allAvailable) == [.library, .series, .search, .scanner])
        #expect(try loaded(encodeHomeLayout(set)).newKinds.isEmpty)
    }

    @Test("without book requests has no Requests and waits for them as new")
    func theStartingSetWithoutRequests() throws {
        let off = context(bookRequests: false)
        let set = startingSet(context: off)
        #expect(!set.items.map(\.kind).contains(.requests))
        #expect(!addable(set, context: off).contains(.requests))
        let reread = try loaded(encodeHomeLayout(set))
        #expect(reread.newKinds == [.requests])
        #expect(addable(reread.layout, context: allAvailable).contains(.requests))
    }

    @Test("without clubs has no Clubs")
    func theStartingSetWithoutClubs() {
        let set = startingSet(context: context(clubsDisabled: true))
        #expect(!set.items.map(\.kind).contains(.clubs))
    }

    @Test("a kind left out of it is new once it is available")
    func aKindLeftOutOfTheStartingSetIsNewOnceAvailable() throws {
        let saved = encodeHomeLayout(startingSet(context: context(clubsDisabled: true)))
        #expect(try loaded(saved).newKinds == [.clubs])
    }
}

@Suite("The sort a Library widget reads its covers in")
struct HomeLibrarySortTests {
    private func library(sort: String? = nil) -> HomeItem {
        HomeItem(kind: .library, size: .twoByOne, options: sort.map { ["sort": $0] } ?? [:])
    }

    @Test("is Newest Added, newest first, when none is picked")
    func noSortIsNewestAddedNewestFirst() {
        #expect(librarySort(of: library()) == LibrarySortPreference(sort: .newestAdded, direction: .desc))
    }

    @Test("is the sort picked, names running A to Z and dates newest first")
    func aPickedSortRunsNamesAToZAndDatesNewestFirst() {
        let picked = Dictionary(uniqueKeysWithValues: SortKey.allCases.map { ($0.rawValue, librarySort(of: library(sort: $0.rawValue))) })
        #expect(picked == [
            "title": LibrarySortPreference(sort: .title, direction: .asc),
            "author": LibrarySortPreference(sort: .author, direction: .asc),
            "series": LibrarySortPreference(sort: .series, direction: .asc),
            "recently_interacted": LibrarySortPreference(sort: .recentlyInteracted, direction: .desc),
            "last_updated": LibrarySortPreference(sort: .lastUpdated, direction: .desc),
            "newest_added": LibrarySortPreference(sort: .newestAdded, direction: .desc),
        ])
    }

    @Test("is Newest Added for a sort this app doesn't know")
    func anUnknownSortIsNewestAdded() {
        #expect(librarySort(of: library(sort: "shoe_size")) == LibrarySortPreference(sort: .newestAdded, direction: .desc))
    }
}

@Suite("The Home layout store")
struct HomeLayoutStoreTests {
    @Test("no saved layout saves the Starting Set with no notice")
    func noSavedLayoutSavesTheStartingSetWithNoNotice() {
        let defaults = scratchDefaults()
        let result = HomeLayoutStore(defaults: defaults).load(context: allAvailable)
        let expected = startingSet(context: allAvailable)
        #expect(result.layout == expected)
        #expect(result.newKinds.isEmpty)
        #expect(!result.didReset)
        #expect(defaults.string(forKey: HomeLayoutStore.layoutKey) == encodeHomeLayout(expected))
    }

    @Test("a Starting Set saved without requests reports them as a kind it hasn't met")
    func aStartingSetWithoutRequestsLeavesThemUnmet() {
        let off = context(bookRequests: false)
        let result = HomeLayoutStore(defaults: scratchDefaults()).load(context: off)
        #expect(result.newKinds == [.requests])
        #expect(!result.didReset)
    }

    @Test("a saved layout is read and nothing is written")
    func aSavedLayoutIsReadAndNothingIsWritten() {
        let defaults = scratchDefaults()
        let text = stored(#"{"kind":"clubs","size":"3x1"}"#, seen: #""clubs""#)
        defaults.set(text, forKey: HomeLayoutStore.layoutKey)
        let result = HomeLayoutStore(defaults: defaults).load(context: allAvailable)
        #expect(result.layout.items == [HomeItem(kind: .clubs, size: .threeByOne)])
        #expect(result.newKinds.contains(.series))
        #expect(!result.didReset)
        #expect(defaults.string(forKey: HomeLayoutStore.layoutKey) == text)
    }

    @Test("saving then loading gives the layout back")
    func aSavedLayoutRoundTripsThroughTheStore() {
        let defaults = scratchDefaults()
        let store = HomeLayoutStore(defaults: defaults)
        store.save(everyKindSmall)
        #expect(store.load(context: allAvailable).layout == everyKindSmall)
    }

    @Test("an unreadable layout is replaced by the Starting Set and noticed once")
    func anUnreadableLayoutIsReplacedAndNoticedOnce() {
        let defaults = scratchDefaults()
        defaults.set("{", forKey: HomeLayoutStore.layoutKey)
        let store = HomeLayoutStore(defaults: defaults)
        let first = store.load(context: allAvailable)
        #expect(first.layout == startingSet(context: allAvailable))
        #expect(first.didReset)
        let second = store.load(context: allAvailable)
        #expect(second.layout == first.layout)
        #expect(!second.didReset)
    }
}
