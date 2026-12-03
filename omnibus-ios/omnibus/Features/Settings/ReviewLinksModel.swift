//  ReviewLinksModel.swift
//  The Review links screen's state: the switch that lets readers share a
//  review by link, the public URL links are built on, and every review shared
//  so far with a stop for each. Behind an API seam of closures so every
//  transition is tested without a server.
//
//  Instance configuration under rule 08: every write goes straight to the
//  server and nothing is queued, so a failed one puts the screen back and says why.

import Foundation
import Observation

/// The calls the Review links screen makes, as closures so tests can hand in a fake.
struct ReviewLinksAPI: Sendable {
    var links: @Sendable () async throws -> ReviewLinksStatus
    var setLinks: @Sendable (Bool) async throws -> Void
    var publicURL: @Sendable () async throws -> PublicURLStatus
    var shared: @Sendable () async throws -> [SharedReviewListing]
    var stop: @Sendable (Int64) async throws -> Void

    static let live = ReviewLinksAPI(
        links: { try await ReviewShareService.links() },
        setLinks: { try await ReviewShareService.setLinks(enabled: $0) },
        publicURL: { try await NotificationService.publicURL() },
        shared: { try await ReviewShareService.shared() },
        stop: { try await ReviewShareService.stopShared(reviewId: $0) }
    )
}

/// What the Review links screen says, decided apart from the view.
enum ReviewLinksCopy {
    static let explainer =
        "A reader can share their own review by link. Anyone holding the link can read that review\u{2019}s stars and text, with the reader\u{2019}s name and the book, without an account. Private notes are never shown."
    static let on = "Readers can share their own reviews by link."
    static let off = "Readers can\u{2019}t share reviews, and existing links don\u{2019}t work until this is turned back on."
    static let noURL = "No public server URL is set. Review links won\u{2019}t work until one is."
    static let closed = "This link will work once review links are on and a public server URL is set."
    static let empty = "No reviews are shared. When a reader shares one, it is listed here."

    static func title(_ shared: SharedReviewListing) -> String { shared.bookTitle ?? "Untitled" }

    /// Whose review of what, as a sentence names it.
    static func describe(_ shared: SharedReviewListing) -> String {
        "\(shared.username)\u{2019}s review of \(title(shared))"
    }

    static func stopBody(_ shared: SharedReviewListing) -> String {
        "The link stops working for good. \(shared.username) can share the review again, which makes a new link."
    }

    /// Server settings' row: whether links are on, and how many are out when
    /// that is known.
    static func summary(enabled: Bool, count: Int?) -> String {
        guard enabled else { return "Off \u{00B7} readers can\u{2019}t share reviews" }
        switch count {
        case nil: return "On \u{00B7} readers can share reviews"
        case 0: return "On \u{00B7} no reviews shared"
        case 1: return "On \u{00B7} 1 review shared"
        case let count?: return "On \u{00B7} \(count) reviews shared"
        }
    }
}

@Observable @MainActor
final class ReviewLinksModel {
    /// Nil until the first read answers.
    private(set) var enabled: Bool?
    private(set) var publicURL: PublicURLStatus?
    private(set) var shares: [SharedReviewListing]?
    /// Why the first read failed; shown only while nothing else is on screen.
    private(set) var failure: String?
    private(set) var isToggling = false
    private(set) var toggleError: String?
    /// The review whose link is being stopped.
    private(set) var stopping: Int64?
    private(set) var stopError: String?
    /// What the last landed stop did, for the line under the list.
    private(set) var notice: String?

    /// Moved when a write starts and again when it lands; a read started before
    /// either is stale.
    private var epoch = 0
    static let loadAttempts = 3
    private let api: ReviewLinksAPI

    init(api: ReviewLinksAPI = .live) {
        self.api = api
    }

    var isLoaded: Bool { enabled != nil && publicURL != nil && shares != nil }

    /// Reads the switch, the URL and the list together. A failure shows only
    /// while nothing is on screen; a failed refresh leaves it as it was.
    func load() async {
        for _ in 0..<Self.loadAttempts {
            let started = epoch
            do {
                async let links = api.links()
                async let url = api.publicURL()
                async let list = api.shared()
                let (freshLinks, freshURL, freshList) = try await (links, url, list)
                guard epoch == started else { continue }
                // A switch still being written outranks what the server said before it.
                if !isToggling { enabled = freshLinks.enabled }
                publicURL = freshURL
                shares = freshList
                failure = nil
                return
            } catch {
                if isCancellation(error) { return }
                if !isLoaded { failure = Self.message(error) }
                return
            }
        }
    }

    /// Takes the public URL another screen saved or read; a read that answers replaces it.
    func adopt(_ status: PublicURLStatus) {
        publicURL = status
    }

    /// Turns links on or off in place; a refusal turns the switch back and says why.
    /// The list is read again after, since each row's link shows only while it would open.
    func setEnabled(_ on: Bool) async {
        guard !isToggling, let was = enabled else { return }
        isToggling = true
        toggleError = nil
        enabled = on
        epoch += 1
        do {
            try await api.setLinks(on)
            epoch += 1
            isToggling = false
            let started = epoch
            if let list = try? await api.shared(), epoch == started { shares = list }
        } catch {
            enabled = was
            toggleError = Self.message(error)
            isToggling = false
        }
    }

    /// Ends one reader's link. Answers whether it landed; one already gone counts.
    @discardableResult
    func stop(_ shared: SharedReviewListing) async -> Bool {
        guard stopping == nil else { return false }
        stopping = shared.reviewId
        stopError = nil
        notice = nil
        defer { stopping = nil }
        do {
            try await api.stop(shared.reviewId)
        } catch {
            guard case .http(status: 404, _)? = error as? APIError else {
                stopError = "Couldn\u{2019}t stop sharing it: \(Self.message(error))"
                return false
            }
        }
        epoch += 1
        shares?.removeAll { $0.reviewId == shared.reviewId }
        notice = "Stopped sharing \(ReviewLinksCopy.describe(shared))."
        return true
    }

    nonisolated static func message(_ error: Error) -> String {
        switch error as? APIError {
        case .http(status: 403, _)?: "Only an admin can change review links."
        case .http(status: 404, _)?: "Review links aren\u{2019}t available on this server. Updating the server adds them."
        case let api?: api.errorDescription ?? "Something went wrong."
        case nil: error.localizedDescription
        }
    }
}
