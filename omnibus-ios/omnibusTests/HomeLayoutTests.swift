//  HomeLayoutTests.swift
//  Home's saved layout: how a stored one is read back, what the device makes
//  available, the Starting Set, and the store that keeps it in UserDefaults.
//  Mirrors the Android client's HomeLayoutTest case for case.

import Foundation
import Testing

@testable import omnibus

private let everyKind = Set(HomeWidgetKind.allCases)
private let everyKey = HomeWidgetKind.allCases.map { "\"\($0.rawValue)\"" }.joined(separator: ",")

private struct NotLoaded: Error {}

/// The default is an ordered list with no cells, which every older layout on a device is.
private func stored(_ items: String, seen: String? = nil, version: String = "\"version\":1") -> String {
    #"{\#(version),"items":[\#(items)],"seen":[\#(seen ?? everyKey)],"last_sizes":{}}"#
}

private func storedWithCells(_ items: String) -> String {
    stored(items, version: "\"version\":2")
}

private func loaded(
    _ json: String, offered: Set<HomeWidgetKind> = everyKind
) throws -> (layout: HomeLayout, newKinds: Set<HomeWidgetKind>, upgraded: Bool) {
    guard case let .loaded(layout, newKinds, upgraded) = decodeHomeLayout(json, offered: offered) else {
        throw NotLoaded()
    }
    return (layout, newKinds, upgraded)
}

private func cells(_ placements: [Placement]) -> [String] {
    placements.map { "\($0.item.kind.rawValue) \($0.item.size.rawValue) (\($0.column),\($0.row))" }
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
    HomeLayout(placements: pack(items), seen: seen, lastSizes: lastSizes)
}

private let everyKindSmall = layout(
    HomeWidgetKind.allCases.map { kind in
        HomeItem(kind: kind, size: .oneByOne, options: kind.option.map { [$0.key: $0.values[1]] } ?? [:])
    },
    seen: everyKind,
    lastSizes: [.clubs: .threeByTwo, .stats: .twoByOne]
)

private let gapsLayout = homeLayout(of: gapsPlacements)

private let layoutsToRoundTrip: [HomeLayout] = [
    layout([]),
    startingSet(context: allAvailable),
    everyKindSmall,
    gapsLayout,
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

    @Test("reads a version 1 layout first-fit in its order and marks it upgraded")
    func aVersionOneLayoutIsPlacedFirstFitAndMarkedUpgraded() throws {
        let json = stored(#"{"kind":"clubs","size":"2x1"},{"kind":"shelves","size":"3x1"},{"kind":"wishlist","size":"1x1"}"#)
        let result = try loaded(json)
        #expect(cells(result.layout.placements) == ["clubs 2x1 (0,0)", "shelves 3x1 (0,1)", "wishlist 1x1 (2,0)"])
        #expect(result.upgraded)
    }

    @Test("reads a version 2 layout's cells as saved and does not mark it upgraded")
    func aVersionTwoLayoutKeepsItsCells() throws {
        let json = storedWithCells(
            #"{"kind":"shelves","size":"3x1","column":0,"row":0},{"kind":"stats","size":"2x1","column":0,"row":1},"#
                + #"{"kind":"library","size":"1x1","column":0,"row":2},{"kind":"requests","size":"1x1","column":2,"row":2},"#
                + #"{"kind":"current_read","size":"3x2","column":0,"row":4}"#)
        let result = try loaded(json)
        #expect(result.layout.placements == gapsPlacements)
        #expect(!result.upgraded)
    }

    @Test(
        "drops an item whose column or row is missing, a string, a boolean, not a whole number or off the grid, and loads the rest",
        arguments: [
            #"{"kind":"clubs","size":"2x1","column":"1","row":0}"#,
            #"{"kind":"clubs","size":"2x1","column":0,"row":1.5}"#,
            #"{"kind":"clubs","size":"2x1","column":0}"#,
            #"{"kind":"clubs","size":"2x1","column":0,"row":true}"#,
            #"{"kind":"clubs","size":"2x1","column":0,"row":100000}"#,
            #"{"kind":"clubs","size":"2x1","column":3,"row":0}"#,
            #"{"kind":"clubs","size":"2x1","column":0,"row":-1}"#,
        ]
    )
    func anItemWithoutAWholeColumnAndRowIsDropped(bad: String) throws {
        let json = storedWithCells(#"\#(bad),{"kind":"stats","size":"1x1","column":1,"row":2}"#)
        let placements = try loaded(json).layout.placements
        #expect(cells(placements) == ["stats 1x1 (1,2)"])
    }

    @Test("reads a column or row written with a fraction of zero as that whole number")
    func aWholeValuedFloatReadsAsTheWholeNumber() throws {
        let json = storedWithCells(#"{"kind":"stats","size":"1x1","column":1.0,"row":2.0}"#)
        let placements = try loaded(json).layout.placements
        #expect(cells(placements) == ["stats 1x1 (1,2)"])
    }

    @Test("drops an item naming an unknown kind and loads the rest")
    func aUnknownKindIsDroppedFromACellLayout() throws {
        let json = storedWithCells(
            #"{"kind":"authors","size":"1x1","column":0,"row":0},{"kind":"clubs","size":"2x1","column":0,"row":0}"#)
        let items = try loaded(json).layout.items
        #expect(items == [HomeItem(kind: .clubs, size: .twoByOne)])
    }

    @Test(
        "drops an item with a size its kind doesn't allow and loads the rest",
        arguments: [
            #"{"kind":"scanner","size":"2x2","column":0,"row":0}"#,
            #"{"kind":"search","size":"3x2","column":0,"row":0}"#,
            #"{"kind":"clubs","size":"4x4","column":0,"row":0}"#,
        ]
    )
    func aDisallowedSizeIsDroppedFromACellLayout(bad: String) throws {
        let json = storedWithCells(#"\#(bad),{"kind":"stats","size":"1x1","column":1,"row":0}"#)
        let items = try loaded(json).layout.items
        #expect(items == [HomeItem(kind: .stats, size: .oneByOne)])
    }

    @Test("keeps the first of a kind listed twice and drops the second")
    func aDuplicateKindKeepsTheFirstInACellLayout() throws {
        let json = storedWithCells(
            #"{"kind":"clubs","size":"2x1","column":0,"row":0},{"kind":"clubs","size":"3x1","column":0,"row":1}"#)
        let placements = try loaded(json).layout.placements
        #expect(cells(placements) == ["clubs 2x1 (0,0)"])
    }

    @Test("keeps an item whose cells overlap another's or run past the 3 columns")
    func anItemInATakenOrOutOfGridCellIsKept() throws {
        let json = storedWithCells(
            #"{"kind":"clubs","size":"2x1","column":2,"row":0},"#
                + #"{"kind":"stats","size":"1x1","column":0,"row":0},{"kind":"library","size":"1x1","column":0,"row":0}"#)
        let placements = try loaded(json).layout.placements
        #expect(cells(placements) == ["clubs 2x1 (2,0)", "stats 1x1 (0,0)", "library 1x1 (0,0)"])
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

    @Test("encoding writes version 2 with each item's column and row")
    func encodingWritesVersionTwoWithCells() {
        let json = encodeHomeLayout(gapsLayout)
        #expect(json.contains(#""version":2"#))
        #expect(json.contains(#""column":2"#))
        #expect(json.contains(#""row":4"#))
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
    private let clubsInTheMiddle = homeLayout(
        of: [
            Placement(item: HomeItem(kind: .stats, size: .twoByOne), column: 0, row: 0),
            Placement(item: HomeItem(kind: .clubs, size: .threeByOne), column: 0, row: 1),
            Placement(item: HomeItem(kind: .shelves, size: .threeByOne), column: 0, row: 2),
        ])

    @Test("shows each widget at its saved cell, in reading order")
    func eachWidgetShowsAtItsSavedCellInReadingOrder() {
        let savedBackwards = homeLayout(of: gapsPlacements.reversed())
        #expect(visiblePlacements(savedBackwards, context: allAvailable) == gapsPlacements)
    }

    @Test("leaves the cell beside a 2x1 empty when a later 1x1 sits under it")
    func aGapStaysEmpty() {
        let layout = homeLayout(of: [at(.clubs, .twoByOne, 0, 0), at(.wishlist, .oneByOne, 0, 1)])
        #expect(visiblePlacements(layout, context: allAvailable) == [
            at(.clubs, .twoByOne, 0, 0), at(.wishlist, .oneByOne, 0, 1),
        ])
    }

    @Test("shows a widget whose cells an earlier-listed one took at its first gap")
    func aWidgetWhoseCellsAnEarlierOneTookShowsAtItsFirstGap() {
        let taken = homeLayout(of: [at(.stats, .oneByOne, 0, 0), at(.library, .oneByOne, 0, 0)])
        #expect(visiblePlacements(taken, context: allAvailable) == [
            at(.stats, .oneByOne, 0, 0), at(.library, .oneByOne, 1, 0),
        ])
    }

    @Test("shows a widget saved past the 3 columns at its first gap")
    func aWidgetSavedPastTheThreeColumnsShowsAtItsFirstGap() {
        let past = homeLayout(of: [at(.clubs, .twoByOne, 2, 0), at(.stats, .oneByOne, 0, 0)])
        #expect(visiblePlacements(past, context: allAvailable) == [
            at(.stats, .oneByOne, 0, 0), at(.clubs, .twoByOne, 1, 0),
        ])
    }

    @Test("leaves a hidden widget's cells empty, while the saved layout keeps it at its size and cell")
    func clubsOffLeavesItsCellsEmptyButKeepsItSaved() {
        let shown = visiblePlacements(clubsInTheMiddle, context: context(clubsDisabled: true))
        #expect(shown == [at(.stats, .twoByOne, 0, 0), at(.shelves, .threeByOne, 0, 2)])
        #expect(clubsInTheMiddle.placements[1] == at(.clubs, .threeByOne, 0, 1))
    }

    @Test("shows Clubs again at its saved size and cell once they are back")
    func clubsBackShowsItAtItsSavedSizeAndCell() {
        #expect(visiblePlacements(clubsInTheMiddle, context: allAvailable)[1] == at(.clubs, .threeByOne, 0, 1))
    }

    @Test("shows Clubs at its first gap when another widget took its cells while it was off")
    func clubsBackShowsAtItsFirstGapWhenAnotherTookItsCells() {
        let taken = homeLayout(of: [at(.stats, .oneByOne, 0, 0), at(.clubs, .twoByOne, 0, 0)])
        #expect(visiblePlacements(taken, context: allAvailable) == [
            at(.stats, .oneByOne, 0, 0), at(.clubs, .twoByOne, 1, 0),
        ])
    }

    @Test("requests off hides Requests and no camera hides Scanner")
    func requestsOffAndNoCameraHideTheirWidgets() throws {
        let saved = try loaded(stored(#"{"kind":"requests","size":"1x1"},{"kind":"scanner","size":"1x1"}"#)).layout
        #expect(visiblePlacements(saved, context: context(bookRequests: false)).map(\.item.kind) == [.scanner])
        #expect(visiblePlacements(saved, context: context(hasCamera: false)).map(\.item.kind) == [.requests])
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

    @Test("sits at the cells the A2 comp draws it at")
    func theStartingSetSitsAtTheA2Cells() {
        #expect(cells(startingSet(context: allAvailable).placements) == [
            "current_read 3x2 (0,0)", "clubs 2x1 (0,2)", "requests 1x1 (2,2)",
            "wishlist 1x1 (0,3)", "stats 2x1 (1,3)", "shelves 3x1 (0,4)",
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

    @Test("packs the widgets that are left, so no cell is held back for Clubs")
    func theStartingSetWithoutClubsIsPacked() {
        let set = startingSet(context: context(clubsDisabled: true))
        #expect(cells(set.placements) == [
            "current_read 3x2 (0,0)", "requests 1x1 (0,2)", "wishlist 1x1 (1,2)",
            "stats 2x1 (0,3)", "shelves 3x1 (0,4)",
        ])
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
        let text = encodeHomeLayout(layout([HomeItem(kind: .clubs, size: .threeByOne)], seen: [.clubs]))
        defaults.set(text, forKey: HomeLayoutStore.layoutKey)
        let result = HomeLayoutStore(defaults: defaults).load(context: allAvailable)
        #expect(result.layout.items == [HomeItem(kind: .clubs, size: .threeByOne)])
        #expect(result.newKinds.contains(.series))
        #expect(!result.didReset)
        #expect(defaults.string(forKey: HomeLayoutStore.layoutKey) == text)
    }

    @Test("a version 1 layout is written back as version 2 with its cells")
    func aVersionOneLayoutIsWrittenBackAsVersionTwo() throws {
        let defaults = scratchDefaults()
        let text = stored(
            #"{"kind":"clubs","size":"2x1"},{"kind":"shelves","size":"3x1"},{"kind":"wishlist","size":"1x1"}"#,
            seen: #""clubs""#)
        defaults.set(text, forKey: HomeLayoutStore.layoutKey)
        let result = HomeLayoutStore(defaults: defaults).load(context: allAvailable)
        #expect(cells(result.layout.placements) == ["clubs 2x1 (0,0)", "shelves 3x1 (0,1)", "wishlist 1x1 (2,0)"])
        #expect(!result.didReset)
        let written = try #require(defaults.string(forKey: HomeLayoutStore.layoutKey))
        #expect(written == encodeHomeLayout(result.layout))
        #expect(written.contains(#""version":2"#))
    }

    @Test("saving then loading gives the layout back", arguments: [everyKindSmall, gapsLayout])
    func aSavedLayoutRoundTripsThroughTheStore(saved: HomeLayout) {
        let defaults = scratchDefaults()
        let store = HomeLayoutStore(defaults: defaults)
        store.save(saved)
        #expect(store.load(context: allAvailable).layout == saved)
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
