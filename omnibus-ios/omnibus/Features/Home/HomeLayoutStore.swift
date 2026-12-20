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
    /// a layout that reads is returned untouched.
    func load(context: AvailabilityContext) -> (layout: HomeLayout, newKinds: Set<HomeWidgetKind>, didReset: Bool) {
        let offered = Set(HomeWidgetKind.allCases.filter { available($0, context: context) })
        guard let text = defaults.string(forKey: Self.layoutKey) else {
            return (saveStartingSet(context: context), [], false)
        }
        switch decodeHomeLayout(text, offered: offered) {
        case let .loaded(layout, newKinds): return (layout, newKinds, false)
        case .reset: return (saveStartingSet(context: context), [], true)
        }
    }

    func save(_ layout: HomeLayout) {
        defaults.set(encodeHomeLayout(layout), forKey: Self.layoutKey)
    }

    private func saveStartingSet(context: AvailabilityContext) -> HomeLayout {
        let layout = startingSet(context: context)
        save(layout)
        return layout
    }
}
