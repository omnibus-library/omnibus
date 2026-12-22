//  DebugScreenLink.swift
//  DEBUG-only `omnibus://debug/screen/…` links that open any tab at any
//  screen, so a scripted screenshot tour reaches a page without tapping its
//  way there. The tab comes first, then the screens to push, in order:
//  `…/screen/you`, `…/screen/library/shelves/shelf/3`, `…/screen/search/author/12`.
//  A club may name the tab its page opens on: `…/screen/you/clubs/club/3/notes`,
//  and Home may open editing or its Add a Widget sheet: `…/screen/home/edit`, `…/home/add`.
//  Consumed in `RootView` before the deep-link router, like `DebugOffline`,
//  and applied by `MainTabView` once it is on screen.

#if DEBUG
import Foundation
import Observation

/// What Home opens in when a link names one.
enum HomeDebugMode: Equatable {
    case edit, add
}

/// One tab and the stack to push on it.
struct ScreenRoute: Equatable {
    var tab: AppTab
    var path: [Destination]
    /// The tab a club page opens on, when the route named one.
    var clubTab: ClubTab? = nil
    /// Whether Home opens editing, or its Add a Widget sheet.
    var homeMode: HomeDebugMode? = nil

    /// This route placed on a bar that may not hold its tab: Stats off the bar opens as Home's
    /// stack with Stats pushed first, and any other tab the bar lacks opens on its first.
    func placed(onBar bar: [AppTab]) -> ScreenRoute {
        guard !bar.contains(tab) else { return self }
        var placed = self
        if tab == .stats, bar.contains(.home) {
            placed.tab = .home
            placed.path = [.stats] + path
        } else {
            placed.tab = bar.first ?? .library
        }
        return placed
    }
}

@Observable
@MainActor
final class DebugScreenLink {
    static let shared = DebugScreenLink()

    /// The route waiting for `MainTabView`, which clears it once applied.
    var pending: ScreenRoute?
    /// The tab the next club page opens on; taken by that page.
    private var clubTab: ClubTab?
    /// What Home opens in next; taken by Home.
    private var homeMode: HomeDebugMode?

    static let screenPath = "screen"

    /// Handle `url` if it is a screen link. Answers whether it was consumed;
    /// one that names no route is consumed too, and logged.
    @discardableResult
    static func handle(_ url: URL) -> Bool {
        guard let segments = screenSegments(url) else { return false }
        if let route = route(from: segments) {
            shared.pending = route
            shared.clubTab = route.clubTab
            shared.homeMode = route.homeMode
        } else {
            print("omnibus.debug.screen: no route for \(url)")
        }
        return true
    }

    /// The tab a club page was asked to open on, once.
    func takeClubTab() -> ClubTab? {
        defer { clubTab = nil }
        return clubTab
    }

    /// What Home was asked to open in, once.
    func takeHomeMode() -> HomeDebugMode? {
        defer { homeMode = nil }
        return homeMode
    }

    /// The path after `screen/`, or nil when `url` is not a screen link.
    nonisolated static func screenSegments(_ url: URL) -> [String]? {
        DebugLink.segments(url, after: screenPath)
    }

    /// A tab name, then one destination per word, each with its argument.
    nonisolated static func route(from segments: [String]) -> ScreenRoute? {
        guard let first = segments.first, let tab = tab(named: first) else { return nil }
        var path: [Destination] = []
        var clubTab: ClubTab? = nil
        var homeMode: HomeDebugMode? = nil
        var rest = segments.dropFirst()[...]
        if tab == .home, let named = rest.first.flatMap(homeModeNamed) {
            homeMode = named
            rest.removeFirst()
        }
        while let word = rest.popFirst() {
            guard let destination = destination(word.lowercased(), rest: &rest) else { return nil }
            path.append(destination)
            if case .club = destination, let named = rest.first.flatMap(clubTabNamed) {
                clubTab = named
                rest.removeFirst()
            }
        }
        return ScreenRoute(tab: tab, path: path, clubTab: clubTab, homeMode: homeMode)
    }

    nonisolated static func tab(named name: String) -> AppTab? {
        AppTab.allCases.first { $0.label.lowercased() == name.lowercased() }
    }

    nonisolated static func homeModeNamed(_ name: String) -> HomeDebugMode? {
        switch name.lowercased() {
        case "edit": .edit
        case "add": .add
        default: nil
        }
    }

    nonisolated static func clubTabNamed(_ name: String) -> ClubTab? {
        switch name.lowercased() {
        case "overview": .overview
        case "notes": .notes
        case "books": .books
        default: nil
        }
    }

    private nonisolated static func destination(
        _ word: String, rest: inout ArraySlice<String>
    ) -> Destination? {
        switch word {
        case "shelves": return .shelves
        case "authors": return .authorsIndex
        case "tags": return .tags
        case "genres": return .genres
        case "settings": return .settings
        case "notifications": return .notifications
        case "public-url": return .publicServerURL
        case "review-links": return .reviewLinks
        case "goals": return .readingGoals
        case "stats-exclusions": return .statsExclusions
        case "downloads": return .downloads
        case "requests": return .requests
        // A bare `series` is the index; `series/<id>` one series.
        case "series":
            guard let id = rest.first.flatMap(Int64.init) else { return .seriesIndex }
            rest.removeFirst()
            return .series(id: id)
        case "request": return rest.popFirst().map { .bookRequest(uuid: $0) }
        case "book": return rest.popFirst().map { .book(uuid: $0) }
        case "author": return rest.popFirst().flatMap(Int64.init).map { .author(id: $0) }
        case "shelf": return rest.popFirst().flatMap(Int64.init).map { .shelf(id: $0) }
        case "clubs": return .clubs
        case "club": return rest.popFirst().flatMap(Int64.init).map { .club(id: $0) }
        case "tag": return rest.popFirst().map { .tag(name: $0) }
        case "genre": return rest.popFirst().map { .genre(name: $0) }
        case "results": return rest.popFirst().map { .searchResults(query: $0) }
        default: return nil
        }
    }
}
#endif
