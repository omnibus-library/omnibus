//  YouSectionsTests.swift
//  The list of sections You opens with, which Stats now lives in. Mirrors the
//  Android client's You screen.

import Testing

@testable import omnibus

struct YouSectionsTests {
    @Test("lists every section in order with everything on")
    func everySectionInOrderWithEverythingOn() {
        #expect(YouSection.visible(clubsAvailable: true, bookRequests: true)
            == [.library, .shelves, .series, .stats, .clubs, .wishlist, .requests])
    }

    @Test("leaves out Clubs and Requests when they are off")
    func clubsAndRequestsAreGoneWhenOff() {
        #expect(YouSection.visible(clubsAvailable: false, bookRequests: true).contains(.clubs) == false)
        #expect(YouSection.visible(clubsAvailable: true, bookRequests: false).contains(.requests) == false)
        #expect(YouSection.visible(clubsAvailable: false, bookRequests: false)
            == [.library, .shelves, .series, .stats, .wishlist])
    }

    @Test("each section but Library opens its own screen")
    func eachSectionOpensItsOwnScreen() {
        #expect(YouSection.library.destination == nil)
        #expect(YouSection.shelves.destination == .shelves)
        #expect(YouSection.series.destination == .seriesIndex)
        #expect(YouSection.stats.destination == .stats)
        #expect(YouSection.clubs.destination == .clubs)
        #expect(YouSection.wishlist.destination == .wishlists)
        #expect(YouSection.requests.destination == .requests)
    }
}
