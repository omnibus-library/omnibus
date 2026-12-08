//  ReviewShareService.swift
//  One static func per review-link route: your review's link, and the admin's
//  switch and list. Sharing is a command and the switch is configuration, so
//  nothing here is ever queued offline (rule 08): each call goes straight to
//  the server and throws, and a 409 carries the server's own sentence.

import Foundation

enum ReviewShareService {
    static func sharePath(_ uuid: String) -> String {
        "/api/reviews/\(uuid)/share"
    }

    static let linksPath = "/api/settings/review-links"
    static let sharesPath = "/api/admin/review-shares"

    // MARK: - Your review

    /// Whether this server hands out links, and your review's if you made one.
    static func status(uuid: String) async throws -> ReviewShare {
        try await APIClient.shared.get(sharePath(uuid))
    }

    /// Makes your review's link, or answers the one it already has.
    static func share(uuid: String) async throws -> ReviewShare {
        try await APIClient.shared.post(sharePath(uuid), body: Empty())
    }

    /// Ends your review's link for good. Answers 204 whether or not it was shared.
    static func stop(uuid: String) async throws {
        let _: Empty = try await APIClient.shared.delete(sharePath(uuid))
    }

    // MARK: - Admin

    static func links() async throws -> ReviewLinksStatus {
        try await APIClient.shared.get(linksPath)
    }

    /// Answers 204.
    static func setLinks(enabled: Bool) async throws {
        let _: Empty = try await APIClient.shared.post(linksPath, body: ReviewLinksStatus(enabled: enabled))
    }

    /// Every shared review, newest link first.
    static func shared() async throws -> [SharedReviewListing] {
        try await APIClient.shared.get(sharesPath)
    }

    /// Ends one reader's link. Answers 204.
    static func stopShared(reviewId: Int64) async throws {
        let _: Empty = try await APIClient.shared.delete("\(sharesPath)/\(reviewId)")
    }
}
