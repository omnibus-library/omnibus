//  HomeEditingTests.swift
//  The edits Home's edit mode makes to a layout, and where a drag lands.
//  Mirrors the Android client's HomeEditorTest one for one.

import CoreGraphics
import Testing

@testable import omnibus

private func item(
    _ kind: HomeWidgetKind, _ size: WidgetSize = .oneByOne, options: [String: String] = [:]
) -> HomeItem {
    HomeItem(kind: kind, size: size, options: options)
}

private func layout(
    _ items: HomeItem..., seen: Set<HomeWidgetKind> = [], lastSizes: [HomeWidgetKind: WidgetSize] = [:]
) -> HomeLayout {
    HomeLayout(items: items, seen: seen, lastSizes: lastSizes)
}

private func kinds(_ layout: HomeLayout) -> [HomeWidgetKind] {
    layout.items.map(\.kind)
}

@Suite("Removing a widget")
struct HomeRemoveTests {
    @Test("takes it off Home and remembers the size it had")
    func removeTakesItOffAndRemembersItsSize() {
        let before = layout(item(.clubs, .twoByOne), item(.stats, .twoByOne), item(.shelves))
        let after = before.remove(.stats)
        #expect(kinds(after) == [.clubs, .shelves])
        #expect(after.lastSizes == [.stats: .twoByOne])
    }

    @Test("leaves the layout alone for a widget that isn't on it")
    func removeLeavesTheLayoutForAWidgetNotOnIt() {
        let before = layout(item(.clubs))
        #expect(before.remove(.stats) == before)
    }
}

@Suite("Resizing a widget")
struct HomeResizeTests {
    @Test("changes its size and keeps its place and options")
    func resizeKeepsPlaceAndOptions() {
        let before = layout(
            item(.currentRead, .threeByTwo), item(.library, .twoByOne, options: ["sort": "title"]))
        let after = before.resize(.library, to: .threeByOne)
        #expect(after.items == [
            item(.currentRead, .threeByTwo), item(.library, .threeByOne, options: ["sort": "title"]),
        ])
    }

    @Test("ignores a size the widget doesn't allow")
    func resizeIgnoresADisallowedSize() {
        let before = layout(item(.scanner, .oneByOne))
        #expect(before.resize(.scanner, to: .twoByTwo) == before)
    }
}

@Suite("Setting a widget's option")
struct HomeOptionTests {
    @Test("stores a value its kind offers")
    func setOptionStoresAValueItsKindOffers() {
        let before = layout(item(.library, .twoByOne))
        #expect(before.setOption(.library, key: "sort", value: "title").items.first?.options == ["sort": "title"])
    }

    @Test("ignores a value its kind doesn't offer, and a key it doesn't have")
    func setOptionIgnoresAnUnknownValueOrKey() {
        let before = layout(item(.library, .twoByOne))
        #expect(before.setOption(.library, key: "sort", value: "shoe_size") == before)
        #expect(before.setOption(.library, key: "scope", value: "everyone") == before)
        #expect(before.setOption(.clubs, key: "scope", value: "everyone") == before)
    }
}

@Suite("Adding a widget")
struct HomeAddTests {
    @Test("puts it last at the size picked, marks it seen and forgets its last size")
    func addPutsItLastMarksItSeenAndForgetsItsLastSize() {
        let before = layout(item(.clubs), seen: [.clubs], lastSizes: [.series: .threeByOne])
        let after = before.add(.series, size: .twoByOne)
        #expect(after.items == [item(.clubs), item(.series, .twoByOne)])
        #expect(after.seen == [.clubs, .series])
        #expect(after.lastSizes.isEmpty)
    }

    @Test("ignores a widget that is already on Home")
    func addIgnoresAWidgetAlreadyOnHome() {
        let before = layout(item(.clubs))
        #expect(before.add(.clubs, size: .twoByOne) == before)
    }

    @Test("ignores a size the widget doesn't allow")
    func addIgnoresADisallowedSize() {
        let before = layout(item(.clubs))
        #expect(before.add(.search, size: .threeByTwo) == before)
    }

    @Test("starts on the size it was removed at")
    func addStartsOnTheSizeItWasRemovedAt() {
        #expect(layout(lastSizes: [.stats: .twoByOne]).addSizeStart(for: .stats) == .twoByOne)
    }

    @Test("starts on its smallest size when it has never been placed")
    func addStartsOnTheSmallestWhenNeverPlaced() {
        #expect(layout().addSizeStart(for: .library) == .oneByOne)
    }
}

@Suite("Moving a widget")
struct HomeMoveTests {
    private let clubs = item(.clubs)
    private let stats = item(.stats)
    private let hero = item(.currentRead, .threeByTwo)

    @Test("puts it at the index, the widgets around it keeping their order")
    func moveKeepsTheOthersInOrder() {
        #expect(layout(hero, clubs, stats).move(.currentRead, to: 1).items == [clubs, hero, stats])
    }

    @Test("moves a widget up as well as down")
    func moveGoesUpAsWellAsDown() {
        #expect(layout(hero, clubs, stats).move(.stats, to: 0).items == [stats, hero, clubs])
    }

    @Test("clamps an index past either end")
    func moveClampsPastEitherEnd() {
        #expect(layout(hero, clubs, stats).move(.currentRead, to: 99).items == [clubs, stats, hero])
        #expect(layout(hero, clubs, stats).move(.stats, to: -4).items == [stats, hero, clubs])
    }

    @Test("marking kinds seen adds them to the kinds the layout has met")
    func markSeenAddsTheKinds() {
        #expect(layout(seen: [.clubs]).markSeen([.series]).seen == [.clubs, .series])
    }
}

@Suite("Where a drag lands")
struct HomeDropTests {
    private let frames = [
        CGRect(x: 0, y: 0, width: 100, height: 100),
        CGRect(x: 112, y: 0, width: 100, height: 100),
        CGRect(x: 0, y: 112, width: 212, height: 100),
    ]

    @Test("is the widget under the finger")
    func aDragLandsOnTheWidgetUnderTheFinger() {
        #expect(dropIndex(frames: frames, point: CGPoint(x: 150, y: 50)) == 1)
        #expect(dropIndex(frames: frames, point: CGPoint(x: 10, y: 150)) == 2)
    }

    @Test("is the nearest widget when the finger is in a gap")
    func aDragInAGapLandsOnTheNearest() {
        #expect(dropIndex(frames: frames, point: CGPoint(x: 106, y: 50)) == 0)
        #expect(dropIndex(frames: frames, point: CGPoint(x: 108, y: 50)) == 1)
    }

    @Test("is the first slot when there are no widgets")
    func aDragWithNoWidgetsLandsFirst() {
        #expect(dropIndex(frames: [], point: CGPoint(x: 5, y: 5)) == 0)
    }

    @Test("a 1x1 held over the 2x1 it slid past stays put")
    func aOneByOneHeldOverTheTwoByOneItSlidPastStaysPut() {
        let items = [item(.requests), item(.clubs, .twoByOne)]
        let phone = HomeArrangement.resolve(size: CGSize(width: 402, height: 800), hinge: nil, items: items)
        // The middle column: Clubs' leading half now, and Clubs' trailing half once Requests moved past it.
        let middle = phone.frames(for: items)[1].minX + 56

        #expect(dropTarget(of: .requests, in: items, at: CGPoint(x: middle, y: 50), arrangement: phone) == nil)
    }

    @Test("a widget moves to the place that puts it under the finger")
    func aWidgetMovesToThePlaceThatPutsItUnderTheFinger() {
        let items = [item(.requests), item(.clubs, .twoByOne)]
        let phone = HomeArrangement.resolve(size: CGSize(width: 402, height: 800), hinge: nil, items: items)
        let trailing = phone.frames(for: items)[1].maxX - 20

        #expect(dropTarget(of: .requests, in: items, at: CGPoint(x: trailing, y: 50), arrangement: phone) == 1)
    }

    @Test("a widget dropped on the other page moves later in the order")
    func aDropOnTheOtherPageMovesTheWidgetLater() {
        let items = [
            item(.currentRead, .threeByTwo), item(.clubs, .twoByOne), item(.requests), item(.wishlist),
            item(.stats, .twoByOne), item(.shelves, .threeByTwo), item(.library, .threeByOne),
        ]
        let spreads = HomeArrangement.resolve(size: CGSize(width: 851, height: 560), hinge: nil, items: items)
        let shelves = spreads.frames(for: items)[5]

        let target = dropIndex(frames: spreads.frames(for: items), point: CGPoint(x: shelves.midX, y: shelves.midY))
        let moved = HomeLayout(items: items, seen: [], lastSizes: [:]).move(.currentRead, to: target)

        #expect(target == 5)
        #expect(kinds(moved).firstIndex(of: .currentRead) == 5)
    }

    @Test("a 3x1 after three 1x1s moves to the first place when the finger is over the second")
    func aThreeByOneMovesToTheFirstPlaceThoughTheSecondsWouldLeaveItOnItsOwnRow() {
        let items = [item(.requests), item(.wishlist), item(.stats), item(.shelves, .threeByOne)]
        let phone = onPhone(items)
        let second = phone.frames(for: items)[1]

        #expect(
            dropTarget(of: .shelves, in: items, at: CGPoint(x: second.midX, y: second.midY), arrangement: phone) == 0)
    }

    @Test("a 2x1 dropped on the centre of the 3x1 after it stays put")
    func aTwoByOneDroppedOnAThreeByOneItWouldFillTheSameCellsBesideStaysPut() {
        let items = [item(.clubs, .twoByOne), item(.requests), item(.shelves, .threeByOne)]
        let phone = onPhone(items)
        let shelves = phone.frames(for: items)[2]

        #expect(
            dropTarget(of: .clubs, in: items, at: CGPoint(x: shelves.midX, y: shelves.midY), arrangement: phone) == nil)
    }

    @Test("a widget that has taken the first place is not moved again by the same drag")
    func aWidgetMovedToTheFirstPlaceIsNotMovedAgainAtTheSamePoint() throws {
        let items = [item(.requests), item(.wishlist), item(.stats), item(.shelves, .threeByOne)]
        let phone = onPhone(items)
        let second = phone.frames(for: items)[1]
        let point = CGPoint(x: second.midX, y: second.midY)
        let target = try #require(dropTarget(of: .shelves, in: items, at: point, arrangement: phone))

        let moved = HomeLayout(items: items, seen: [], lastSizes: [:]).move(.shelves, to: target).items

        #expect(dropTarget(of: .shelves, in: moved, at: point, arrangement: phone.rearranged(moved)) == nil)
    }

    private func onPhone(_ items: [HomeItem]) -> HomeArrangement {
        HomeArrangement.resolve(size: CGSize(width: 402, height: 800), hinge: nil, items: items)
    }
}
