//  PublicURLModel.swift
//  The Public server URL screen's state: the address every link that leaves
//  the app is built on, the field that edits it, and its save and clear.
//  Behind an API seam of closures so every transition is tested without a server.
//
//  Instance configuration under rule 08: every write goes straight to the
//  server and nothing is queued, so a refusal keeps what was typed and says why.

import Foundation
import Observation

/// The calls the Public server URL screen makes, as closures so tests can hand in a fake.
struct PublicURLAPI: Sendable {
    var read: @Sendable () async throws -> PublicURLStatus
    /// Saves the URL, or clears the saved one when nil; answers what is now in effect.
    var save: @Sendable (String?) async throws -> PublicURLStatus

    static let live = PublicURLAPI(
        read: { try await NotificationService.publicURL() },
        save: { try await NotificationService.setPublicURL($0) }
    )
}

@Observable @MainActor
final class PublicURLModel {
    /// Nil until the first read answers.
    private(set) var status: PublicURLStatus?
    /// Why the first read failed; shown only while nothing else is on screen.
    private(set) var failure: String?
    /// What the field holds. Editing it clears the last save's outcome.
    var text = "" {
        didSet {
            guard text != oldValue else { return }
            error = nil
            saved = false
        }
    }
    private(set) var error: String?
    private(set) var isSaving = false
    /// True from a landed save until the field is edited again.
    private(set) var saved = false
    /// Handed each landed save, and each read that lands after the last save.
    @ObservationIgnored var onAnswer: (PublicURLStatus) -> Void = { _ in }

    /// The field's value as last seeded, so a refresh doesn't overwrite typing.
    private var seededText = ""
    /// Moved by every save that lands; a read started before one is stale.
    private var epoch = 0
    private let api: PublicURLAPI

    init(api: PublicURLAPI = .live) {
        self.api = api
    }

    /// Whether the field differs from what the server last said, so there is something to save.
    var isEdited: Bool { text != seededText }

    /// Reads the URL in effect. A first read that gets no server answer shows
    /// `fallback`, the last answer known; a server's refusal still says why.
    func load(fallback: PublicURLStatus? = nil) async {
        let started = epoch
        do {
            let fresh = try await api.read()
            // A save landed while this read was out, so it may predate it.
            guard epoch == started else { return }
            seed(fresh)
            failure = nil
            onAnswer(fresh)
        } catch {
            if isCancellation(error) || status != nil { return }
            if let fallback, !Self.isServerAnswer(error) {
                seed(fallback)
                failure = nil
            } else {
                failure = Self.message(error)
            }
        }
    }

    /// Saves what the field holds; a blank field clears the saved URL.
    func save() async {
        await write(text.nilIfBlank)
    }

    func clear() async {
        await write(nil)
    }

    /// A refusal keeps what was typed and shows the server's reason under it.
    private func write(_ url: String?) async {
        guard !isSaving else { return }
        isSaving = true
        defer { isSaving = false }
        do {
            let fresh = try await api.save(url)
            epoch += 1
            status = fresh
            seededText = Self.fieldText(fresh)
            text = seededText
            // Unchanged text skips `didSet`, so a failed try's error is cleared here.
            error = nil
            saved = true
            onAnswer(fresh)
        } catch {
            self.error = Self.message(error)
            saved = false
        }
    }

    /// The server's own words for a refused address (422), in the screen's.
    nonisolated static func message(_ error: Error) -> String {
        switch error as? APIError {
        case .http(status: 404, _)?:
            "The public server URL isn\u{2019}t available on this server. Updating the server adds it."
        case .http(status: 403, _)?: "Only an admin can change the public server URL."
        case let api?: api.errorDescription ?? "Something went wrong."
        case nil: error.localizedDescription
        }
    }

    /// True when the server answered, so its refusal says more than a stale value would.
    private nonisolated static func isServerAnswer(_ error: Error) -> Bool {
        if case .http? = error as? APIError { return true }
        return false
    }

    /// Only a value saved here fills the field: an environment value isn't one to edit.
    nonisolated static func fieldText(_ status: PublicURLStatus) -> String {
        status.source == .settings ? status.url ?? "" : ""
    }

    private func seed(_ fresh: PublicURLStatus) {
        status = fresh
        let next = Self.fieldText(fresh)
        // Untouched since the last seed, so it follows the server.
        if text == seededText { text = next }
        seededText = next
    }
}
