//  HomeLayout.swift
//  Home's layout as the app stores it: the widgets, their cells, sizes and
//  options, how a saved layout is read back, and which widgets this device can show.
//  Pure Foundation, so the decode and the availability rules are unit-tested
//  without a view. The stored JSON is the same text the Android client writes.

import Foundation

/// The version stored with a layout; a saved layout with a newer one can't be read and resets.
let homeLayoutVersion = 2

/// The lowest row a stored widget may sit at, so a damaged layout can't ask for a grid too tall to draw.
let homeMaxRow = 1000

/// A widget's footprint on Home's three-column grid.
enum WidgetSize: String, CaseIterable, Sendable {
    case oneByOne = "1x1"
    case twoByOne = "2x1"
    case threeByOne = "3x1"
    case twoByTwo = "2x2"
    case threeByTwo = "3x2"

    var columns: Int {
        switch self {
        case .oneByOne: 1
        case .twoByOne, .twoByTwo: 2
        case .threeByOne, .threeByTwo: 3
        }
    }

    var rows: Int {
        switch self {
        case .oneByOne, .twoByOne, .threeByOne: 1
        case .twoByTwo, .threeByTwo: 2
        }
    }

    /// The sizes a one-line shortcut widget comes in.
    static let strip: [WidgetSize] = [.oneByOne, .twoByOne, .threeByOne]
}

/// The widgets Home offers, in the order Add a Widget lists them; raw values are stored.
/// Not `WidgetKind`, which OmnibusShared already uses for the WidgetKit extension.
enum HomeWidgetKind: String, CaseIterable, Sendable {
    case currentRead = "current_read"
    case clubs, requests, wishlist, stats, library, shelves, series, search, scanner

    /// The sizes the widget comes in, smallest first.
    var sizes: [WidgetSize] {
        switch self {
        case .search, .scanner: WidgetSize.strip
        default: WidgetSize.allCases
        }
    }

    /// Search and Scanner are shortcuts, so they never load anything.
    var hasFeed: Bool { self != .search && self != .scanner }

    /// The one setting the widget offers, or nil for a widget that has none.
    var option: WidgetOption? {
        switch self {
        case .requests:
            WidgetOption(
                key: "scope", values: RequestScope.allCases.map(\.rawValue),
                defaultValue: RequestScope.mine.rawValue)
        case .stats:
            WidgetOption(
                key: "figure", values: StatsFigure.allCases.map(\.rawValue),
                defaultValue: StatsFigure.minutesToday.rawValue)
        case .library:
            WidgetOption(
                key: "sort", values: SortKey.allCases.map(\.rawValue),
                defaultValue: SortKey.newestAdded.rawValue)
        default: nil
        }
    }
}

/// A widget's setting, picked from the Options row of its size picker.
struct WidgetOption: Equatable, Sendable {
    let key: String
    /// Every value the setting takes, in menu order.
    let values: [String]
    /// What it reads as when nothing, or a value this app doesn't know, is stored.
    let defaultValue: String
}

/// The figure the Stats widget leads with; the raw value is stored in its `figure` option.
enum StatsFigure: String, CaseIterable, Sendable {
    case streak
    case booksThisYear = "books_this_year"
    case minutesToday = "minutes_today"
    case hoursThisMonth = "hours_this_month"
    case sessionsThisWeek = "sessions_this_week"

    /// The one stats read the figure needs: only hours this month asks for more than the week.
    var range: StatsRange { self == .hoursThisMonth ? .month : .week }

    /// The figure stored as `raw`, or minutes today when it is missing or unknown.
    static func from(_ raw: String?) -> StatsFigure {
        raw.flatMap(StatsFigure.init(rawValue:)) ?? .minutesToday
    }
}

/// One widget on Home: its kind, size and the value it holds for its option, keyed as stored.
struct HomeItem: Equatable, Sendable {
    var kind: HomeWidgetKind
    var size: WidgetSize
    var options: [String: String] = [:]

    /// The stored value when its kind knows it, else the default; nil for a kind with no setting.
    var optionValue: String? {
        guard let option = kind.option else { return nil }
        return options[option.key].flatMap { option.values.contains($0) ? $0 : nil } ?? option.defaultValue
    }
}

/// The sort and direction a Library widget reads its covers in, and hands the Library when tapped.
/// Names run A to Z and dates newest first, so the widget and the Library it opens show one order.
func librarySort(of item: HomeItem) -> LibrarySortPreference {
    let sort = item.optionValue.flatMap(SortKey.init(rawValue:)) ?? .newestAdded
    switch sort {
    case .title, .author, .series: return LibrarySortPreference(sort: sort, direction: .asc)
    case .recentlyInteracted, .lastUpdated, .newestAdded: return LibrarySortPreference(sort: sort, direction: .desc)
    }
}

/// A reader's Home, kept on the device.
struct HomeLayout: Equatable, Sendable {
    /// The widgets with their cells, each kind at most once, in the order they were saved; unavailable kinds stay in the list.
    var placements: [Placement]
    /// Every kind this layout has met, so a kind an update adds is told apart from one removed.
    var seen: Set<HomeWidgetKind>
    /// The size a removed widget had, so Add a Widget starts on it.
    var lastSizes: [HomeWidgetKind: WidgetSize]

    /// The widgets in saved order, without their cells.
    var items: [HomeItem] { placements.map(\.item) }
}

/// The outcome of reading a stored layout.
enum DecodedLayout: Equatable {
    /// The layout read, and the offered kinds it has never met, which wait in Add a Widget.
    /// `upgraded` is true when the text had no cells, so the layout was placed on reading and wants saving back.
    case loaded(HomeLayout, newKinds: Set<HomeWidgetKind>, upgraded: Bool)
    /// The text can't be read as a layout of a version this app knows.
    case reset
}

/// The facts that decide whether a widget's feature is available.
struct AvailabilityContext: Equatable, Sendable {
    /// True only when the server said clubs are off; unknown is not off.
    var clubsDisabled: Bool
    var bookRequests: Bool
    var hasCamera: Bool
}

// MARK: - Coding

/// The layout as the JSON the device stores.
func encodeHomeLayout(_ layout: HomeLayout) -> String {
    let items: [[String: Any]] = layout.placements.map { placement in
        [
            "kind": placement.item.kind.rawValue, "size": placement.item.size.rawValue,
            "options": placement.item.options, "column": placement.column, "row": placement.row,
        ]
    }
    let root: [String: Any] = [
        "version": homeLayoutVersion,
        "items": items,
        "seen": HomeWidgetKind.allCases.filter { layout.seen.contains($0) }.map(\.rawValue),
        "last_sizes": Dictionary(uniqueKeysWithValues: layout.lastSizes.map { ($0.key.rawValue, $0.value.rawValue) }),
    ]
    guard let data = try? JSONSerialization.data(withJSONObject: root, options: [.sortedKeys]) else { return "" }
    return String(decoding: data, as: UTF8.self)
}

/// Reads a stored layout in three steps: parse the JSON, drop the entries this app can't use, and
/// work out which `offered` kinds the layout has never met. Entries are read as raw values, so one
/// bad item drops itself and nothing else. A version 1 layout, an ordered list with no cells, is
/// placed once in its order and flagged as upgraded.
func decodeHomeLayout(_ json: String, offered: Set<HomeWidgetKind>) -> DecodedLayout {
    guard let root = parseHomeLayout(json) else { return .reset }
    let layout = cleanHomeLayout(root.object, items: root.items, version: root.version)
    let placed = Set(layout.items.map(\.kind))
    return .loaded(
        layout, newKinds: offered.subtracting(layout.seen).subtracting(placed),
        upgraded: root.version < homeLayoutVersion)
}

private func parseHomeLayout(_ json: String) -> (object: [String: Any], items: [Any], version: Int)? {
    guard let root = (try? JSONSerialization.jsonObject(with: Data(json.utf8))) as? [String: Any],
        let version = wholeNumber(root["version"]), (1...homeLayoutVersion).contains(version),
        let items = root["items"] as? [Any]
    else { return nil }
    return (root, items, version)
}

private func cleanHomeLayout(_ root: [String: Any], items raw: [Any], version: Int) -> HomeLayout {
    var placements: [Placement] = []
    if version < 2 {
        var items: [HomeItem] = []
        for entry in raw {
            guard let item = homeItem(from: entry), !items.contains(where: { $0.kind == item.kind }) else { continue }
            items.append(item)
        }
        placements = pack(items)
    } else {
        for entry in raw {
            guard let stored = storedPlacement(from: entry),
                !placements.contains(where: { $0.item.kind == stored.item.kind })
            else { continue }
            placements.append(stored)
        }
    }
    let seen = (root["seen"] as? [Any] ?? []).compactMap { ($0 as? String).flatMap(HomeWidgetKind.init(rawValue:)) }
    return HomeLayout(placements: placements, seen: Set(seen), lastSizes: lastSizes(from: root["last_sizes"]))
}

private func storedPlacement(from entry: Any) -> Placement? {
    guard let item = homeItem(from: entry), let object = entry as? [String: Any],
        let column = wholeNumber(object["column"]), (0..<homeColumns).contains(column),
        let row = wholeNumber(object["row"]), (0...homeMaxRow).contains(row)
    else { return nil }
    return Placement(item: item, column: column, row: row)
}

/// The number when it is a JSON number holding a whole value, which `1.0` is and a string, a boolean or `1.5` is not.
private func wholeNumber(_ value: Any?) -> Int? {
    guard let number = value as? NSNumber, CFGetTypeID(number) != CFBooleanGetTypeID() else { return nil }
    let double = number.doubleValue
    guard double == double.rounded(), abs(double) <= Double(Int32.max) else { return nil }
    return Int(double)
}

private func homeItem(from entry: Any) -> HomeItem? {
    guard let object = entry as? [String: Any],
        let kind = (object["kind"] as? String).flatMap(HomeWidgetKind.init(rawValue:)),
        let size = (object["size"] as? String).flatMap(WidgetSize.init(rawValue:)), kind.sizes.contains(size)
    else { return nil }
    let options = (object["options"] as? [String: Any] ?? [:]).compactMapValues { $0 as? String }
    return HomeItem(kind: kind, size: size, options: options)
}

private func lastSizes(from value: Any?) -> [HomeWidgetKind: WidgetSize] {
    var sizes: [HomeWidgetKind: WidgetSize] = [:]
    for (key, raw) in value as? [String: Any] ?? [:] {
        guard let kind = HomeWidgetKind(rawValue: key),
            let size = (raw as? String).flatMap(WidgetSize.init(rawValue:)), kind.sizes.contains(size)
        else { continue }
        sizes[kind] = size
    }
    return sizes
}

// MARK: - Availability

/// Whether `kind`'s feature is available. Rendering, Add a Widget and the Starting Set go through
/// this; the stored layout never does.
func available(_ kind: HomeWidgetKind, context: AvailabilityContext) -> Bool {
    switch kind {
    case .clubs: !context.clubsDisabled
    case .requests: context.bookRequests
    case .scanner: context.hasCamera
    default: true
    }
}

/// What Home shows: the layout's widgets whose feature is available, in reading order. Each keeps its
/// saved cell when it fits among those already kept, taken in saved order, so a hidden widget's cells
/// stay empty. The rest, a widget whose cells another took or that was saved outside the grid, go in
/// the same order to their first gap.
func visiblePlacements(_ layout: HomeLayout, context: AvailabilityContext) -> [Placement] {
    var kept: [Placement] = []
    var displaced: [HomeItem] = []
    for placement in layout.placements where available(placement.item.kind, context: context) {
        if fits(placement, among: kept) { kept.append(placement) } else { displaced.append(placement.item) }
    }
    for item in displaced { kept.append(firstGap(for: item, among: kept)) }
    return inReadingOrder(kept)
}

/// The kinds Add a Widget lists: every available kind not on the layout, in `HomeWidgetKind` order.
func addable(_ layout: HomeLayout, context: AvailabilityContext) -> [HomeWidgetKind] {
    let placed = Set(layout.items.map(\.kind))
    return HomeWidgetKind.allCases.filter { !placed.contains($0) && available($0, context: context) }
}

private let startingItems: [HomeItem] = [
    HomeItem(kind: .currentRead, size: .threeByTwo),
    HomeItem(kind: .clubs, size: .twoByOne),
    HomeItem(kind: .requests, size: .oneByOne),
    HomeItem(kind: .wishlist, size: .oneByOne),
    HomeItem(kind: .stats, size: .twoByOne),
    HomeItem(kind: .shelves, size: .threeByOne),
]

/// The layout a reader with none starts with, less what `context` makes unavailable. Only the
/// available kinds are marked seen, so one that comes back later waits in Add a Widget as new.
func startingSet(context: AvailabilityContext) -> HomeLayout {
    let offered = Set(HomeWidgetKind.allCases.filter { available($0, context: context) })
    return HomeLayout(
        placements: pack(startingItems.filter { offered.contains($0.kind) }), seen: offered, lastSizes: [:])
}
