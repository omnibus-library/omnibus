//  ConnectivityEchoTests.swift
//  The online flag shared by `APIClient` and `Connectivity` settles after a
//  burst of opposite answers instead of chasing its own echo.
//
//  Each side tells the other when it moves, so two answers landing before the
//  first echo returns once kept the pair swapping forever — the book page's
//  Listen button, gated on the flag, flickered several times a second.

import Foundation
import Testing

@testable import omnibus

@MainActor
@Suite("Connectivity echo", .serialized)
struct ConnectivityEchoTests {
    @Test("two opposite answers in a row settle instead of oscillating")
    func oppositeAnswersSettle() async throws {
        let connectivity = Connectivity.shared
        await APIClient.shared.setOnline(true)
        try await Task.sleep(for: .milliseconds(200))

        let posts = PostCounter()
        let observer = NotificationCenter.default.addObserver(
            forName: .omnibusConnectivityChanged, object: nil, queue: .main
        ) { _ in posts.bump() }
        defer { NotificationCenter.default.removeObserver(observer) }

        // A request failing and another succeeding before the main actor runs.
        await APIClient.shared.setOnline(false)
        await APIClient.shared.setOnline(true)
        try await Task.sleep(for: .seconds(1))

        let settled = posts.value
        try await Task.sleep(for: .milliseconds(500))
        #expect(posts.value == settled, "still posting: \(settled) → \(posts.value)")
        #expect(posts.value <= 4)
        #expect(connectivity.isOnline == (await APIClient.shared.isOnline))
    }
}

private final class PostCounter: @unchecked Sendable {
    private let lock = NSLock()
    private var count = 0
    var value: Int { lock.withLock { count } }
    func bump() { lock.withLock { count += 1 } }
}
