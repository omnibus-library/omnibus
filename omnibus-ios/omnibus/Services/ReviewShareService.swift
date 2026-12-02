//  ReviewShareService.swift
//  Your review's public link: read it, make it, end it. Straight to the
//  server, never the outbox: a link is a command whose answer is the point
//  (rule 08), so offline these fail and the share sheet says so.

import Foundation

enum ReviewShareService {
    static func path(uuid: String) -> String { "/api/reviews/\(uuid)/share" }

    /// Whether the server hands out links, and your review's link if it has one.
    static func read(uuid: String) async throws -> ReviewShare {
        try await APIClient.shared.get(path(uuid: uuid))
    }

    /// Make your review's link, or answer the one it already has.
    static func share(uuid: String) async throws -> ReviewShare {
        try await APIClient.shared.post(path(uuid: uuid), body: Empty())
    }

    /// End your review's link for good; sharing again makes a new one.
    static func stop(uuid: String) async throws {
        let _: Empty = try await APIClient.shared.delete(path(uuid: uuid))
    }
}
