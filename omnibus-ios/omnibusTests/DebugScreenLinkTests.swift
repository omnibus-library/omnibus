//  DebugScreenLinkTests.swift
//  The DEBUG-only `omnibus://debug/screen/…` links a screenshot tour opens
//  screens with: which URLs are screen links, and the tab and stack each names.

import Foundation
import Testing

@testable import omnibus

private func route(_ link: String) -> ScreenRoute? {
    URL(string: link).flatMap(DebugScreenLink.screenSegments).flatMap(DebugScreenLink.route)
}

struct DebugScreenLinkTests {
    @Test func aTabAloneOpensItsRoot() {
        #expect(route("omnibus://debug/screen/you") == ScreenRoute(tab: .you, path: []))
    }

    @Test func eachWordPushesOneScreenInOrder() {
        #expect(
            route("omnibus://debug/screen/library/shelves/shelf/3")
                == ScreenRoute(tab: .library, path: [.shelves, .shelf(id: 3)])
        )
        #expect(
            route("omnibus://debug/screen/search/author/12/book/u-1")
                == ScreenRoute(tab: .search, path: [.author(id: 12), .book(uuid: "u-1")])
        )
    }

    @Test func seriesIsTheIndexUnlessAnIdFollows() {
        #expect(route("omnibus://debug/screen/you/series")?.path == [.seriesIndex])
        #expect(route("omnibus://debug/screen/you/series/5")?.path == [.series(id: 5)])
        #expect(route("omnibus://debug/screen/you/series/shelves")?.path == [.seriesIndex, .shelves])
    }

    @Test func clubOpensAClubPageFromClubsUnderYou() {
        #expect(route("omnibus://debug/screen/you/clubs/club/3") == ScreenRoute(tab: .you, path: [.clubs, .club(id: 3)]))
    }

    @Test func clubMayNameTheTabItsPageOpensOn() {
        #expect(
            route("omnibus://debug/screen/you/clubs/club/3/notes")
                == ScreenRoute(tab: .you, path: [.clubs, .club(id: 3)], clubTab: .notes)
        )
        #expect(ClubTab.notes.label == "Highlights")
        #expect(
            route("omnibus://debug/screen/you/clubs/club/3/books/book/u-1")
                == ScreenRoute(tab: .you, path: [.clubs, .club(id: 3), .book(uuid: "u-1")], clubTab: .books)
        )
    }

    @Test func requestOpensABooksRequestPageOverTheList() {
        #expect(
            route("omnibus://debug/screen/you/requests/request/u-1")
                == ScreenRoute(tab: .you, path: [.requests, .bookRequest(uuid: "u-1")])
        )
        #expect(route("omnibus://debug/screen/you/request") == nil)
    }

    @Test func aNameArgumentIsPercentDecoded() {
        #expect(route("omnibus://debug/screen/you/tag/Science%20Fiction")?.path == [.tag(name: "Science Fiction")])
    }

    @Test func anEncodedSlashStaysInsideItsArgument() {
        #expect(route("omnibus://debug/screen/you/tag/Sci-Fi%2FFantasy")?.path == [.tag(name: "Sci-Fi/Fantasy")])
        #expect(route("omnibus://debug/screen/search/results/a%2Fb")?.path == [.searchResults(query: "a/b")])
    }

    @Test func anUnknownTabOrWordOrAMissingArgumentNamesNoRoute() {
        #expect(route("omnibus://debug/screen/library/nowhere") == nil)
        #expect(route("omnibus://debug/screen/library/shelf") == nil)
        #expect(route("omnibus://debug/screen/library/shelf/abc") == nil)
        #expect(route("omnibus://debug/screen") == nil)
    }

    @Test func homeOpensHomeAndMayNameEditOrAdd() {
        #expect(route("omnibus://debug/screen/home") == ScreenRoute(tab: .home, path: []))
        #expect(route("omnibus://debug/screen/home/edit") == ScreenRoute(tab: .home, path: [], homeMode: .edit))
        #expect(route("omnibus://debug/screen/home/add") == ScreenRoute(tab: .home, path: [], homeMode: .add))
    }

    @Test func statsOpensPushedOnHomeSinceItIsNotATab() {
        #expect(route("omnibus://debug/screen/stats") == ScreenRoute(tab: .home, path: [.stats]))
        #expect(route("omnibus://debug/screen/stats/book/u") == ScreenRoute(tab: .home, path: [.stats, .book(uuid: "u")]))
        #expect(route("omnibus://debug/screen/stats/edit") == nil)
    }

    @Test func anUnknownHomeModeNamesNoRoute() {
        #expect(route("omnibus://debug/screen/home/nowhere") == nil)
    }

    @Test func onlyDebugScreenURLsAreScreenLinks() {
        #expect(URL(string: "omnibus://debug/screen/you").flatMap(DebugScreenLink.screenSegments) == ["you"])
        #expect(URL(string: "omnibus://debug/offline?on=1").flatMap(DebugScreenLink.screenSegments) == nil)
        #expect(URL(string: "omnibus://book/u-1").flatMap(DebugScreenLink.screenSegments) == nil)
        #expect(URL(string: "https://debug/screen/you").flatMap(DebugScreenLink.screenSegments) == nil)
    }
}
