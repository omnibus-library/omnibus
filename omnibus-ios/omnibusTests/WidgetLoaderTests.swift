//  WidgetLoaderTests.swift
//  One widget's cache-first loader, and the in-memory last value an uncached
//  feed keeps for the session. Mirrors the Android client's WidgetLoaderTest.

import Foundation
import Testing

@testable import omnibus

/// A stream of reads that ends, or fails, once they are delivered.
private func reads(_ values: [String], thenFail: Bool = false) -> HomeStream<String> {
    AsyncThrowingStream { continuation in
        for value in values { continuation.yield(CacheRead(value: value, isFresh: true)) }
        if thenFail { continuation.finish(throwing: FakeFailure()) } else { continuation.finish() }
    }
}

/// A stream that stays open until the test finishes it.
private final class LoaderGate: @unchecked Sendable {
    var continuation: HomeStream<String>.Continuation?

    func stream() -> HomeStream<String> {
        AsyncThrowingStream { self.continuation = $0 }
    }

    func deliver(_ value: String) {
        continuation?.yield(CacheRead(value: value, isFresh: true))
    }

    func finish() { continuation?.finish() }
}

@MainActor
@Suite("A widget's loader")
struct WidgetLoaderTests {
    @Test("starts loading, then holds the value that loaded")
    func startsLoadingThenHoldsTheValue() async {
        let gate = LoaderGate()
        let loader = WidgetLoader<String>(stream: gate.stream)
        loader.run()
        #expect(loader.state == .loading)

        gate.deliver("a")
        gate.finish()
        await loader.finished()

        #expect(loader.state == .loaded("a"))
    }

    @Test("fails when the first load fails")
    func failsWhenTheFirstLoadFails() async {
        let loader = WidgetLoader<String> { reads([], thenFail: true) }
        loader.run()
        await loader.finished()
        #expect(loader.state == .failed)
    }

    @Test("fails when the stream ends with nothing")
    func failsWhenTheStreamEndsWithNothing() async {
        let loader = WidgetLoader<String> { reads([]) }
        loader.run()
        await loader.finished()
        #expect(loader.state == .failed)
    }

    @Test("loads again on retry after a failure, showing loading meanwhile")
    func retryAfterAFailureLoadsAgain() async {
        let gate = LoaderGate()
        var answers: [HomeStream<String>] = [reads([], thenFail: true)]
        let loader = WidgetLoader<String> { answers.isEmpty ? gate.stream() : answers.removeFirst() }
        loader.run()
        await loader.finished()
        #expect(loader.state == .failed)

        loader.run()
        #expect(loader.state == .loading)
        gate.deliver("b")
        gate.finish()
        await loader.finished()

        #expect(loader.state == .loaded("b"))
    }

    @Test("shows the cached value while it loads")
    func showsTheCachedValueWhileLoading() {
        let gate = LoaderGate()
        let loader = WidgetLoader<String>(cached: "old", stream: gate.stream)
        loader.run()
        #expect(loader.state == .loaded("old"))
    }

    @Test("keeps the cached value when the load fails")
    func keepsTheCachedValueWhenTheLoadFails() async {
        let loader = WidgetLoader<String>(cached: "old") { reads([], thenFail: true) }
        loader.run()
        await loader.finished()
        #expect(loader.state == .loaded("old"))
    }

    @Test("replaces the cached value when the load succeeds")
    func replacesTheCachedValueWhenTheLoadSucceeds() async {
        let loader = WidgetLoader<String>(cached: "old") { reads(["new"]) }
        loader.run()
        await loader.finished()
        #expect(loader.state == .loaded("new"))
    }

    @Test("keeps the replica's value when the server's answer then fails")
    func keepsTheFirstValueWhenTheStreamThenFails() async {
        let loader = WidgetLoader<String> { reads(["replica"], thenFail: true) }
        loader.run()
        await loader.finished()
        #expect(loader.state == .loaded("replica"))
    }

    @Test("shows the later answer over the replica's")
    func showsTheLaterAnswerOverTheReplicas() async {
        let loader = WidgetLoader<String> { reads(["replica", "server"]) }
        loader.run()
        await loader.finished()
        #expect(loader.state == .loaded("server"))
    }

    @Test("ignores a second request to load while one is in flight")
    func ignoresASecondLoadInFlight() async {
        let gate = LoaderGate()
        var loads = 0
        let loader = WidgetLoader<String> {
            loads += 1
            return gate.stream()
        }
        loader.run()
        loader.run()
        #expect(loads == 1)

        gate.finish()
        await loader.finished()
    }

    @Test("one loader failing leaves another loaded")
    func oneLoaderFailingLeavesAnotherLoaded() async {
        let failing = WidgetLoader<String> { reads([], thenFail: true) }
        let working = WidgetLoader<String> { reads(["ok"]) }
        failing.run()
        working.run()
        await failing.finished()
        await working.finished()
        #expect(failing.state == .failed)
        #expect(working.state == .loaded("ok"))
    }
}

/// Holds a fetch until the test opens it, and says once the fetch has begun.
private actor FetchGate {
    private var hasBegun = false
    private var isOpen = false
    private var waitingToBegin: CheckedContinuation<Void, Never>?
    private var waitingToOpen: CheckedContinuation<Void, Never>?

    func hold() async {
        hasBegun = true
        waitingToBegin?.resume()
        waitingToBegin = nil
        if !isOpen { await withCheckedContinuation { waitingToOpen = $0 } }
    }

    func begun() async {
        if !hasBegun { await withCheckedContinuation { waitingToBegin = $0 } }
    }

    func open() {
        isOpen = true
        waitingToOpen?.resume()
        waitingToOpen = nil
    }
}

// Serialized: `forgetSession()` clears every key, and the revisit tests read the memory between two collects.
@Suite("The last value an uncached feed keeps", .serialized)
struct HomeRememberedTests {
    private func collect(_ stream: HomeStream<String>) async -> (values: [String], fresh: [Bool], failed: Bool) {
        var values: [String] = []
        var fresh: [Bool] = []
        do {
            for try await read in stream {
                values.append(read.value)
                fresh.append(read.isFresh)
            }
        } catch {
            return (values, fresh, true)
        }
        return (values, fresh, false)
    }

    @Test("a first read answers once, fresh")
    func aFirstReadAnswersOnceFresh() async {
        let key = "test:\(UUID().uuidString)"
        let result = await collect(homeRemembered(key) { "one" })
        #expect(result.values == ["one"])
        #expect(result.fresh == [true])
    }

    @Test("a revisit paints the last answer at once, then the new one")
    func aRevisitPaintsTheLastAnswerAtOnce() async {
        let key = "test:\(UUID().uuidString)"
        _ = await collect(homeRemembered(key) { "one" })
        let result = await collect(homeRemembered(key) { "two" })
        #expect(result.values == ["one", "two"])
        #expect(result.fresh == [false, true])
    }

    @Test("a revisit whose fetch fails still paints the last answer, then fails")
    func aRevisitWhoseFetchFailsKeepsTheLastAnswer() async {
        let key = "test:\(UUID().uuidString)"
        _ = await collect(homeRemembered(key) { "one" })
        let result = await collect(homeRemembered(key) { () async throws -> String in throw FakeFailure() })
        #expect(result.values == ["one"])
        #expect(result.failed)
    }

    @Test("a fetch still in flight at sign-out leaves nothing for the next reader")
    func aFetchInFlightAtSignOutLeavesNothingForTheNextReader() async {
        let key = "test:\(UUID().uuidString)"
        let gate = FetchGate()
        let inFlight = Task {
            await collect(homeRemembered(key) { await gate.hold(); return "A" })
        }
        await gate.begun()
        await HomeFeeds.forgetSession()
        await gate.open()

        #expect(await inFlight.value.values == ["A"])
        let next = await collect(homeRemembered(key) { () async throws -> String in throw FakeFailure() })
        #expect(next.values.isEmpty)
        #expect(next.failed)
    }
}
