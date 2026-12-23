//  HomeLayoutStore.swift
//  Reads and writes Home's layout in UserDefaults. The layout is device-local
//  and never touches the offline outbox: it is configuration, not content.

import Foundation

struct HomeLayoutStore {
    static let layoutKey = "omnibus.home.layout"
    /// The temporary toggle that puts the app back on Library, with Stats on the bar.
    static let startOnLibraryKey = "omnibus.startOnLibrary"

    var defaults: UserDefaults = .standard

    /// The saved layout, the kinds it has never met, and whether it had to be replaced.
    /// With nothing saved, or text this app can't read, the Starting Set is saved in its place;
    /// a layout that reads is returned as read, and written back once when it was saved before
    /// cells were stored. Every kind counts as offered here: whether one is available changes
    /// while the app runs, so the dot and Add a Widget apply that themselves.
    func load(context: AvailabilityContext) -> (layout: HomeLayout, newKinds: Set<HomeWidgetKind>, didReset: Bool) {
        guard let text = defaults.string(forKey: Self.layoutKey) else {
            return replacedWithStartingSet(context: context, didReset: false)
        }
        switch decodeHomeLayout(text, offered: Set(HomeWidgetKind.allCases)) {
        case let .loaded(layout, newKinds, upgraded):
            if upgraded { save(layout) }
            return (layout, newKinds, false)
        case .reset: return replacedWithStartingSet(context: context, didReset: true)
        }
    }

    func save(_ layout: HomeLayout) {
        defaults.set(encodeHomeLayout(layout), forKey: Self.layoutKey)
    }

    private func replacedWithStartingSet(
        context: AvailabilityContext, didReset: Bool
    ) -> (layout: HomeLayout, newKinds: Set<HomeWidgetKind>, didReset: Bool) {
        let layout = startingSet(context: context)
        save(layout)
        let met = layout.seen.union(layout.items.map(\.kind))
        return (layout, Set(HomeWidgetKind.allCases).subtracting(met), didReset)
    }
}
