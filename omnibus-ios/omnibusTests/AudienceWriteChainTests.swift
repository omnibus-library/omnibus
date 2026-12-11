//  AudienceWriteChainTests.swift
//  Quick "who can see it" ticks: writes land in order, and once the last for a
//  highlight answers, what the reader shows is what the server stored — not the
//  value a refused tick was made over. A screen that reads its list back keeps
//  a tick made during that read.

import Foundation
import Testing

@testable import omnibus

@MainActor
struct AudienceWriteChainTests {
    @Test func sendRunsWritesInOrderAndOnlyTheLastIsCurrent() async {
        let chain = AudienceWriteChain()
        let gate = Gate()
        var order: [Int] = []
        let first = Task { await chain.send { await gate.wait(); order.append(1) } }
        await Task.yield()
        let second = Task { await chain.send { order.append(2) } }
        await Task.yield()
        await gate.open()
        #expect(await first.value == false)
        #expect(await second.value == true)
        #expect(order == [1, 2])
    }

    @Test func changeAnswersTheStoredAudienceWhenEveryTickOfABurstIsRefused() async {
        let writes = StoredAudiences<SetAudience>()
        let gate = Gate()
        var failures = 0
        let tickA = Task {
            await writes.change(
                1, from: .onlyMe, to: .club(1),
                send: { await gate.wait(); throw APIError.offline }, failed: { _ in failures += 1 }
            )
        }
        await Task.yield()
        let tickB = Task {
            await writes.change(
                1, from: .club(1), to: .club(1, 2),
                send: { throw APIError.offline }, failed: { _ in failures += 1 }
            )
        }
        await Task.yield()
        await gate.open()
        #expect(await tickA.value == nil)
        #expect(await tickB.value == .onlyMe)
        #expect(failures == 2)
    }

    @Test func changeAnswersALaterSuccessAfterAnEarlierTickWasRefused() async {
        let writes = StoredAudiences<SetAudience>()
        let gate = Gate()
        let tickA = Task {
            await writes.change(
                1, from: .onlyMe, to: .club(1),
                send: { await gate.wait(); throw APIError.offline }, failed: { _ in }
            )
        }
        await Task.yield()
        let tickB = Task {
            await writes.change(1, from: .club(1), to: .club(1, 2), send: {}, failed: { _ in })
        }
        await Task.yield()
        await gate.open()
        #expect(await tickA.value == nil)
        #expect(await tickB.value == .club(1, 2))
    }

    @Test func changeAnswersTheLastLandedTickWhenALaterOneIsRefused() async {
        let writes = StoredAudiences<SetAudience>()
        let gate = Gate()
        let tickA = Task {
            await writes.change(1, from: .onlyMe, to: .club(1), send: { await gate.wait() }, failed: { _ in })
        }
        await Task.yield()
        let tickB = Task {
            await writes.change(
                1, from: .club(1), to: .club(1, 2), send: { throw APIError.offline }, failed: { _ in }
            )
        }
        await Task.yield()
        await gate.open()
        #expect(await tickA.value == nil)
        #expect(await tickB.value == .club(1))
    }

    @Test func changeSettlesEachHighlightOnItsOwn() async {
        let writes = StoredAudiences<SetAudience>()
        let gate = Gate()
        let one = Task {
            await writes.change(1, from: .onlyMe, to: .everyone, send: { await gate.wait() }, failed: { _ in })
        }
        await Task.yield()
        let two = Task {
            await writes.change(
                2, from: .onlyMe, to: .club(1), send: { throw APIError.offline }, failed: { _ in }
            )
        }
        await Task.yield()
        await gate.open()
        #expect(await one.value == .everyone)
        #expect(await two.value == .onlyMe)
    }

    @Test func draftsKeepATickMadeWhileTheReloadRuns() async {
        let drafts = AudienceDrafts()
        let screen = FakeHighlightList()
        let held = Gate()
        screen.holdFirstReload = held

        let tickA = drafts.change(
            [screen.list[0]], to: .club(1), clubs: [],
            send: { screen.server = .club(1) }, reload: { await screen.reload() }
        )
        #expect(await eventually { screen.reloads == 1 })

        let landing = Gate()
        let pickB = drafts.shown(screen.list[0]).audienceTarget.toggling(.club(2))
        let tickB = drafts.change(
            [screen.list[0]], to: pickB, clubs: [],
            send: { await landing.wait(); screen.server = pickB }, reload: { await screen.reload() }
        )
        await held.open()
        await tickA.value
        // The reload read the server before B landed; the tick still shows.
        #expect(screen.list[0].audienceTarget == .club(1))
        #expect(drafts.shown(screen.list[0]).audienceTarget == .club(1, 2))

        let pickC = drafts.shown(screen.list[0]).audienceTarget.toggling(.club(3))
        #expect(pickC == .club(1, 2, 3))
        let tickC = drafts.change(
            [screen.list[0]], to: pickC, clubs: [],
            send: { screen.server = pickC }, reload: { await screen.reload() }
        )
        await landing.open()
        await tickB.value
        await tickC.value
        #expect(screen.server == .club(1, 2, 3))
        #expect(screen.list[0].audienceTarget == .club(1, 2, 3))
        #expect(drafts.drafts.isEmpty)
    }

    @Test func draftsClearToWhatTheReloadReadWhenTheServerKeptTheOldAudience() async {
        let drafts = AudienceDrafts()
        let screen = FakeHighlightList()
        await drafts.change(
            [screen.list[0]], to: .club(1), clubs: [], send: {}, reload: { await screen.reload() }
        ).value
        #expect(drafts.drafts.isEmpty)
        #expect(drafts.shown(screen.list[0]).audienceTarget == .onlyMe)
    }
}

/// A screen's highlight list over a fake server; the first reload can be held after it has read.
@MainActor
private final class FakeHighlightList {
    var server = SetAudience.onlyMe
    var list = [aHighlight(id: 1)]
    var reloads = 0
    var holdFirstReload: Gate?

    func reload() async {
        reloads += 1
        let read = server
        if reloads == 1, let gate = holdFirstReload { await gate.wait() }
        list[0].setAudience(read, clubs: [])
    }
}
