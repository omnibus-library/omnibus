//  MainTabChromeTests.swift
//  What decides whether the bottom bar is up: which destinations hold the
//  bottom edge, whether a stack is holding it, and that each tab reads the
//  stack it owns.

import Foundation
import Testing

@testable import omnibus

// MARK: - Which screens hold the bottom edge

@Test func onlyTheBookAndClubPagesYieldTheBottomEdge() {
    #expect(Destination.book(uuid: "u").hidesTabBar)
    #expect(Destination.club(id: 1).hidesTabBar)
    #expect(!Destination.author(id: 1).hidesTabBar)
    #expect(!Destination.shelves.hidesTabBar)
    #expect(!Destination.settings.hidesTabBar)
    #expect(!Destination.clubs.hidesTabBar)
}

@Test func aStackYieldsTheBottomEdgeUntilTheDetailItselfPops() {
    #expect(![Destination]().hidesTabBar)
    #expect(![Destination.shelves, .shelf(id: 1)].hidesTabBar)

    // A detail pushed over a detail, and an author pushed over one: both still
    // hold the edge, so the answer is about the whole stack rather than its top.
    #expect([Destination.book(uuid: "a"), .book(uuid: "b")].hidesTabBar)
    #expect([Destination.book(uuid: "a"), .author(id: 1)].hidesTabBar)

    // And popping the last detail is what brings the bar back.
    #expect(![Destination.author(id: 1)].hidesTabBar)
}

// MARK: - Each tab reads its own stack

@Test func tabPathsSubscriptReadsEachTabsOwnStack() {
    var paths = TabPaths()
    paths.home = [.stats]
    paths.library = [.book(uuid: "library")]
    paths.search = [.author(id: 1)]
    paths.stats = [.readingGoals]
    paths.you = [.settings]

    // A transposed case in the subscript type checks perfectly and would
    // simply answer for the wrong tab, so each pairing is pinned by hand.
    #expect(paths[.home] == [.stats])
    #expect(paths[.library] == [.book(uuid: "library")])
    #expect(paths[.search] == [.author(id: 1)])
    #expect(paths[.stats] == [.readingGoals])
    #expect(paths[.you] == [.settings])
}

@Test func tabPathsSubscriptWritesEachTabsOwnStack() {
    var paths = TabPaths()
    paths[.home] = [.stats]
    paths[.library] = [.book(uuid: "library")]
    paths[.search] = [.author(id: 1)]
    paths[.stats] = [.readingGoals]
    paths[.you] = [.settings]

    #expect(paths.home == [.stats])
    #expect(paths.library == [.book(uuid: "library")])
    #expect(paths.search == [.author(id: 1)])
    #expect(paths.stats == [.readingGoals])
    #expect(paths.you == [.settings])
}

// MARK: - Which tabs the bar holds

struct AppTabTests {
    @Test func theBarIsHomeLibrarySearchYou() {
        #expect(AppTab.bar(startOnLibrary: false) == [.home, .library, .search, .you])
    }

    @Test func theBarKeepsLibraryWhateverHomeHolds() {
        #expect(AppTab.bar(startOnLibrary: false).contains(.library))
        #expect(AppTab.bar(startOnLibrary: true).contains(.library))
    }

    @Test func startOnLibraryIsLibrarySearchStatsYou() {
        #expect(AppTab.bar(startOnLibrary: true) == [.library, .search, .stats, .you])
    }

    @Test func theHomeTabIsLabelledHomeWithAHouseIcon() {
        #expect(AppTab.home.label == "Home")
        #expect(AppTab.home.icon == "house")
        #expect(AppTab.home.selectedIcon == "house.fill")
    }

    #if DEBUG
    @Test func aStatsRouteOpensOnHomeWhenStatsIsOffTheBar() {
        let route = ScreenRoute(tab: .stats, path: [.book(uuid: "u")])
        #expect(
            route.placed(onBar: AppTab.bar(startOnLibrary: false))
                == ScreenRoute(tab: .home, path: [.stats, .book(uuid: "u")])
        )
    }

    @Test func aStatsRouteStaysOnStatsWhenItIsOnTheBar() {
        let route = ScreenRoute(tab: .stats, path: [])
        #expect(route.placed(onBar: AppTab.bar(startOnLibrary: true)) == route)
    }

    @Test func aHomeRouteOpensOnTheFirstTabWhenHomeIsOffTheBar() {
        let route = ScreenRoute(tab: .home, path: [])
        #expect(route.placed(onBar: AppTab.bar(startOnLibrary: true)).tab == .library)
    }
    #endif
}

// MARK: - What closes when clubs are turned off

@MainActor @Test func onlyTheClubsScreensCloseWhenClubsAreTurnedOff() {
    #expect(Destination.clubs.isClubScreen)
    #expect(Destination.club(id: 1).isClubScreen)
    #expect(Destination.clubList(ClubListRoute(list: .upNext, model: ClubDetailModel(id: 1))).isClubScreen)
    #expect(!Destination.book(uuid: "u").isClubScreen)
    #expect(!Destination.wishlists.isClubScreen)
}
