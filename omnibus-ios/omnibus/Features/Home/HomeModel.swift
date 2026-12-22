//  HomeModel.swift
//  What Home shows and how an edit session behaves. The layout is read from
//  the device once; availability filters it for drawing without touching what
//  is saved; edits change a working copy that shows at once and is written
//  once, on Done. Each widget with a feed loads on its own (`WidgetLoader`).

import Foundation
import Observation

/// A widget Add a Widget lists, with the size its size page starts on.
struct AddableWidget: Equatable {
    var kind: HomeWidgetKind
    var startSize: WidgetSize
}

@Observable @MainActor
final class HomeModel {
    /// The working copy: what edits change and what Home draws, before availability filters it.
    private(set) var layout: HomeLayout
    private(set) var isEditing = false
    /// True once after Home was reset to its starting layout, until `noticeShown()`.
    private(set) var resetNotice: Bool
    private(set) var context: AvailabilityContext

    @ObservationIgnored private let store: HomeLayoutStore
    @ObservationIgnored private let feeds: HomeFeeds
    /// The layout as the device holds it, so Done writes only when an edit changed something.
    @ObservationIgnored private var onDevice: HomeLayout
    /// The kinds the app offers that the saved layout has never met.
    private var newKinds: Set<HomeWidgetKind>
    private var loaders: [LoaderKey: WidgetLoader<WidgetData>] = [:]
    private var shownPages: [HomeWidgetKind: Int] = [:]

    init(store: HomeLayoutStore, feeds: HomeFeeds, context: AvailabilityContext) {
        let loaded = store.load(context: context)
        self.store = store
        self.feeds = feeds
        self.context = context
        layout = loaded.layout
        onDevice = loaded.layout
        newKinds = loaded.newKinds
        resetNotice = loaded.didReset
    }

    // MARK: What is shown

    /// The widgets to draw, each at its cell and in reading order, with every unavailable one left out.
    var shownPlacements: [Placement] { visiblePlacements(layout, context: context) }

    /// The widgets to draw, in reading order, without their cells.
    var shownItems: [HomeItem] { shownPlacements.map(\.item) }

    /// What Add a Widget lists, each with the size its size page starts on.
    var addableWidgets: [AddableWidget] {
        addable(layout, context: context).map { AddableWidget(kind: $0, startSize: layout.addSizeStart(for: $0)) }
    }

    /// Whether an update added a widget this layout hasn't met, which the pencil's dot says.
    var hasNewKinds: Bool { newKinds.contains { available($0, context: context) } }

    /// Changes when the set of feeds Home needs does, so the view loads again exactly then.
    var feedKeys: [String] {
        shownItems.filter { $0.kind.hasFeed }.map { "\($0.kind.rawValue):\($0.optionValue ?? "")" }
    }

    /// The facts availability is decided by changed: a session arrived, clubs came back.
    func update(context newContext: AvailabilityContext) {
        context = newContext
    }

    func noticeShown() {
        resetNotice = false
    }

    // MARK: Editing

    /// Turns on edit mode. Every available kind the layout has never met is marked seen in the
    /// working copy, so the pencil's dot is gone from then on.
    func startEditing() {
        let fresh = newKinds.filter { available($0, context: context) }
        newKinds.subtract(fresh)
        layout = layout.markSeen(fresh)
        isEditing = true
    }

    /// Ends edit mode and writes the layout, once, when an edit changed it.
    func done() {
        isEditing = false
        guard layout != onDevice else { return }
        onDevice = layout
        store.save(layout)
    }

    /// Leaving the tab while editing ends it the way Done does.
    func leave() {
        if isEditing { done() }
    }

    func remove(_ kind: HomeWidgetKind) {
        layout = layout.remove(kind, context: context)
    }

    func resize(_ kind: HomeWidgetKind, to size: WidgetSize) {
        layout = layout.resize(kind, to: size, context: context)
    }

    func setOption(_ kind: HomeWidgetKind, key: String, value: String) {
        layout = layout.setOption(kind, key: key, value: value)
    }

    func add(_ kind: HomeWidgetKind, size: WidgetSize) {
        layout = layout.add(kind, size: size, context: context)
    }

    /// Moves `kind` onto the cells at `column` and `row`, when they are empty. A hidden widget keeps its saved cell.
    func move(_ kind: HomeWidgetKind, toColumn column: Int, row: Int) {
        layout = layout.move(kind, toColumn: column, row: row, context: context)
    }

    // MARK: Loading

    /// Loads every shown widget that has a feed, each on its own, and returns once they have ended.
    func refresh() async {
        let running = shownItems.filter { $0.kind.hasFeed }.map { loader(for: $0) }
        for loader in running { loader.run() }
        for loader in running { await loader.finished() }
    }

    /// Loads `kind`'s widget for Add a Widget's size page, with its default option, and returns once the load has ended.
    func preview(_ kind: HomeWidgetKind) async {
        guard kind.hasFeed else { return }
        // Not named `loader`, which would shadow the method.
        let previewed = loader(for: HomeItem(kind: kind, size: kind.sizes[0]))
        previewed.run()
        await previewed.finished()
    }

    /// Lets go of `kind`'s preview, unless it is now on Home, whose widget keeps the load.
    func endPreview(_ kind: HomeWidgetKind) {
        guard !layout.items.contains(where: { $0.kind == kind }) else { return }
        // shortcut: a read in flight finishes into the dropped loader; add a cancel to WidgetLoader if previews ever load something heavy
        loaders = loaders.filter { $0.key.kind != kind }
    }

    /// Where `item`'s widget stands; loading until it has been asked for.
    func state(for item: HomeItem) -> WidgetState<WidgetData> {
        loaders[loaderKey(for: item)]?.state ?? .loading
    }

    /// Loads `item`'s widget again after it failed.
    func retry(_ item: HomeItem) {
        loaders[loaderKey(for: item)]?.run()
    }

    private struct LoaderKey: Hashable {
        var kind: HomeWidgetKind
        var option: String?
    }

    /// A widget's data depends on its kind and the option that shapes its feed, not on its size.
    private func loaderKey(for item: HomeItem) -> LoaderKey {
        LoaderKey(kind: item.kind, option: item.optionValue)
    }

    private func loader(for item: HomeItem) -> WidgetLoader<WidgetData> {
        let key = loaderKey(for: item)
        if let existing = loaders[key] { return existing }
        let feeds = self.feeds
        let loader = WidgetLoader<WidgetData> { feeds.stream(for: item) ?? homeFailingStream() }
        loaders[key] = loader
        return loader
    }

    // MARK: The wash

    /// Records that `kind` has settled on `page`, so the wash follows the book it shows.
    func pageShown(_ kind: HomeWidgetKind, page: Int) {
        shownPages[kind] = page
    }

    /// The book the top of Home takes its tone from.
    var washBook: Book? {
        let items = shownItems
        return leadingWashBook(items: items, shownPage: items.first.flatMap { shownPages[$0.kind] } ?? 0)
    }

    /// The book the first widget shows, when it is about one book and has loaded: Current Read's on
    /// the page it shows, or the current book of the club shown (none between books).
    func leadingWashBook(items: [HomeItem], shownPage: Int) -> Book? {
        guard let first = items.first, case let .loaded(data) = state(for: first) else { return nil }
        switch data {
        case let .currentRead(points):
            let cards = currentReadCards(points)
            return cards.indices.contains(shownPage) ? cards[shownPage].book : nil
        case let .clubs(clubs):
            return clubs.indices.contains(shownPage) ? clubs[shownPage].currentBook?.book : nil
        default:
            return nil
        }
    }
}
