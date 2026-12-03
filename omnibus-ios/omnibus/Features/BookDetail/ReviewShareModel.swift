//  ReviewShareModel.swift
//  Your review's public link, as the card's link tool and the Share sheet see
//  it: whether the server hands links out, the link if you made one, and the
//  make and stop that change it. Behind an API seam of closures so every
//  transition is tested without a server.
//
//  A command under rule 08: nothing is queued, so offline the sheet says so
//  and a failed write leaves the link as the server last told it.

import Foundation
import Observation

/// The calls the Share sheet makes, as closures so tests can hand in a fake.
struct ReviewShareAPI: Sendable {
    var status: @Sendable (String) async throws -> ReviewShare
    var share: @Sendable (String) async throws -> ReviewShare
    var stop: @Sendable (String) async throws -> Void

    static let live = ReviewShareAPI(
        status: { try await ReviewShareService.status(uuid: $0) },
        share: { try await ReviewShareService.share(uuid: $0) },
        stop: { try await ReviewShareService.stop(uuid: $0) }
    )
}

/// What the Share sheet says, decided apart from the view.
enum ReviewShareCopy {
    static let create =
        "Make a link anyone can open, without an account, to read your stars and review, with your name and the book\u{2019}s title and cover. Your private notes stay private."
    static let made =
        "Anyone with this link can read your stars and review, with your name and the book. Your private notes stay private."
    static let spoiler =
        "Your review is marked as giving away the story, so the page keeps it hidden until the reader chooses to see it."
    static let stopped = "Sharing stopped. The old link no longer opens your review."
    static let loadFailed = "Couldn\u{2019}t check whether your review can be shared."
    static let offline = "You\u{2019}re offline. Sharing needs a connection to the server."

    /// Why there is no link to make, and for an admin, where that is changed.
    static func unavailable(_ block: ReviewShareBlock?, isAdmin: Bool) -> String {
        switch block {
        case .noPublicURL:
            "Review links are built on this server\u{2019}s public address, and it doesn\u{2019}t have one yet. "
                + (isAdmin
                    ? "Set it in Server settings \u{203A} Public server URL."
                    : "An admin sets it in Server settings.")
        default:
            "Review links are turned off on this server. "
                + (isAdmin
                    ? "Turn them on in Server settings \u{203A} Review links."
                    : "An admin can turn them on in Server settings.")
        }
    }

    /// The admin's way to the setting that's missing.
    static func fix(_ block: ReviewShareBlock?) -> (label: String, destination: Destination) {
        block == .noPublicURL
            ? ("Set the public URL", .publicServerURL)
            : ("Open Review links", .reviewLinks)
    }
}

@Observable @MainActor
final class ReviewShareModel {
    let uuid: String
    /// Nil until the first read answers.
    private(set) var share: ReviewShare?
    private(set) var loadFailed = false
    private(set) var isLoading = false
    private(set) var isCreating = false
    private(set) var isStopping = false
    /// True from a landed stop until a new link is made.
    private(set) var stopped = false
    /// Why the last make or stop failed.
    private(set) var error: String?

    private let api: ReviewShareAPI

    init(uuid: String, api: ReviewShareAPI = .live) {
        self.uuid = uuid
        self.api = api
    }

    var isBusy: Bool { isCreating || isStopping }

    /// Whether the card offers the link tool: an admin always may, to be shown
    /// what's missing; anyone else only once links are known to work.
    func offersShare(isAdmin: Bool) -> Bool {
        isAdmin || share?.available == true
    }

    /// Reads the link. A failure is shown only while nothing has answered; a
    /// cancelled read leaves it to the next one.
    func load() async {
        guard !isLoading else { return }
        isLoading = true
        defer { isLoading = false }
        do {
            share = try await api.status(uuid)
            loadFailed = false
        } catch {
            if isCancellation(error) { return }
            if share == nil { loadFailed = true }
        }
    }

    /// Makes the link. Answers whether it landed.
    @discardableResult
    func create() async -> Bool {
        guard !isBusy else { return false }
        isCreating = true
        error = nil
        defer { isCreating = false }
        do {
            share = try await api.share(uuid)
            stopped = false
            return true
        } catch {
            self.error = Self.message(error)
            return false
        }
    }

    /// Ends the link for good. Answers whether it landed.
    @discardableResult
    func stop() async -> Bool {
        guard !isBusy else { return false }
        isStopping = true
        error = nil
        defer { isStopping = false }
        do {
            try await api.stop(uuid)
            share?.url = nil
            stopped = true
            return true
        } catch {
            self.error = Self.message(error)
            return false
        }
    }

    /// Forgets the link: the review stopped being shareable, and the server
    /// dropped its link with it.
    func reset() {
        share = nil
        loadFailed = false
        stopped = false
        error = nil
    }

    nonisolated static func message(_ error: Error) -> String {
        (error as? APIError)?.errorDescription ?? error.localizedDescription
    }
}
