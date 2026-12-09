//  ClubsIndexModel.swift
//  The Clubs screen's state: your invitations, your clubs and the open ones, read
//  together, and the answers a reader gives from the page.
//
//  Online-only. A read that fails offline shows the offline state at once —
//  `APIClient` throws `APIError.offline` without dialling while its back-off is
//  armed — and never keeps a previous answer on screen as if it were current.

import Foundation
import Observation

/// What the Clubs page draws.
enum ClubsIndexPhase: Equatable {
    case loading
    case offline
    case failed(String)
    case loaded
}

@Observable @MainActor
final class ClubsIndexModel {
    private(set) var phase: ClubsIndexPhase = .loading
    private(set) var invitations: [ClubInvitation] = []
    private(set) var clubs: [ClubSummary] = []
    private(set) var openClubs: [ClubSummary] = []
    /// The invitation whose answer is in flight, so its buttons can't be pressed twice.
    private(set) var answering: Int64?
    /// What the last write's failure said, for an alert.
    var writeError: String?

    private let api: ClubsAPI
    private let availability: ClubsAvailability

    init(api: ClubsAPI = .live, availability: ClubsAvailability? = nil) {
        self.api = api
        self.availability = availability ?? .shared
    }

    /// Whether there is nothing at all to show: no invitations, no clubs, none open.
    var isEmpty: Bool { invitations.isEmpty && clubs.isEmpty && openClubs.isEmpty }

    /// Reads all three lists. Any failure decides the page: half a Clubs page
    /// would show "No clubs yet" to someone whose clubs simply didn't load.
    func load() async {
        do {
            async let invitations = api.invitations()
            async let clubs = api.myClubs()
            async let open = api.browse()
            let answered = try await (invitations, clubs, open)
            self.invitations = answered.0
            self.clubs = answered.1
            openClubs = answered.2
            phase = .loaded
            availability.noteSuccess()
        } catch {
            guard !(error is CancellationError) else { return }
            let failure = ClubFailure(error)
            availability.noteFailure(failure)
            switch failure {
            case .offline: phase = .offline
            // These are list routes: a 404 is a server from before clubs, not a club gone.
            case .notFound: phase = .failed("This server doesn't have clubs.")
            case .disabled, .other: phase = .failed(failure.message)
            }
        }
    }

    /// Accept or decline. Accepting answers with the club's id so the page can open it.
    @discardableResult
    func answer(_ invitation: ClubInvitation, accept: Bool) async -> Int64? {
        guard answering == nil else { return nil }
        answering = invitation.id
        defer { answering = nil }
        do {
            try await api.answer(invitation.id, accept)
            invitations.removeAll { $0.id == invitation.id }
            await load()
            return accept ? invitation.id : nil
        } catch {
            fail(error)
            return nil
        }
    }

    /// Make a club. Answers with the new club so the page can open it.
    func create(_ request: CreateClubRequest) async throws -> Club {
        let club = try await api.create(request)
        await load()
        return club
    }

    private func fail(_ error: Error) {
        let failure = ClubFailure(error)
        availability.noteFailure(failure)
        writeError = failure.message
    }
}
