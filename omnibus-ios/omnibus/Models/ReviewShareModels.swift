//  ReviewShareModels.swift
//  Wire mirrors of the review-link types in `shared/src/reviews.rs`: your
//  review's public link and why a server isn't handing links out, the admin's
//  switch, and the list of every review shared so far.

import Foundation

/// Why a server isn't handing out review links.
enum ReviewShareBlock: Hashable, Sendable {
    /// An admin hasn't turned review links on.
    case disabled
    /// Links are on, but the server has no public URL to build them on.
    case noPublicURL
    /// A reason a newer server names; the sheet treats it as links being off.
    case unknown(String)

    init(rawValue: String) {
        switch rawValue {
        case "disabled": self = .disabled
        case "no_public_url": self = .noPublicURL
        default: self = .unknown(rawValue)
        }
    }

    var rawValue: String {
        switch self {
        case .disabled: "disabled"
        case .noPublicURL: "no_public_url"
        case let .unknown(raw): raw
        }
    }
}

extension ReviewShareBlock: Codable {
    init(from decoder: Decoder) throws {
        self.init(rawValue: try decoder.singleValueContainer().decode(String.self))
    }

    func encode(to encoder: Encoder) throws {
        var container = encoder.singleValueContainer()
        try container.encode(rawValue)
    }
}

/// Your review's public link: whether this server hands links out, and yours if you made one.
struct ReviewShare: Codable, Hashable, Sendable {
    var available: Bool
    /// Null while `available` is true.
    var blockedBy: ReviewShareBlock?
    /// Null when the review isn't shared, or while links are unavailable.
    var url: String?

    enum CodingKeys: String, CodingKey {
        case available, url
        case blockedBy = "blocked_by"
    }
}

/// Whether readers may share a review by public link.
struct ReviewLinksStatus: Codable, Hashable, Sendable {
    var enabled: Bool
}

/// One review a reader has shared by link, as an admin lists them.
struct SharedReviewListing: Codable, Hashable, Sendable, Identifiable {
    var reviewId: Int64
    var userId: Int64
    /// The reviewer's display name, or their username.
    var username: String
    var bookUUID: String
    var bookTitle: String?
    /// Unix seconds.
    var sharedAt: Int64
    /// Null while the link wouldn't open: links off, or no public URL.
    var url: String?

    var id: Int64 { reviewId }

    enum CodingKeys: String, CodingKey {
        case username, url
        case reviewId = "review_id"
        case userId = "user_id"
        case bookUUID = "book_uuid"
        case bookTitle = "book_title"
        case sharedAt = "shared_at"
    }
}
