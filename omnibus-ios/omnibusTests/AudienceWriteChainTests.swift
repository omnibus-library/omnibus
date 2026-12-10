//  AudienceWriteChainTests.swift
//  Quick "who can see it" ticks: writes land in order, and once the last for a
//  highlight answers, what the reader shows is what the server stored — not the
//  value a refused tick was made over.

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
}
