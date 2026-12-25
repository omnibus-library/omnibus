//  ClubsAPI.swift
//  Every call the club screens and shared notes make, as closures so the models
//  can be tested against a fake, and the one place that reads the admin
//  switch's answer.
//
//  Clubs are online-only by design: these go straight to `APIClient`, with no
//  `Cache.live` and nothing queued. That client already fails fast with
//  `APIError.offline` while its back-off says the server is gone, which is what
//  lets a club screen show its offline state at once instead of after a timeout.

import Foundation
import Observation

struct ClubsAPI: Sendable {
    var myClubs: @Sendable () async throws -> [ClubSummary]
    var browse: @Sendable () async throws -> [ClubSummary]
    var invitations: @Sendable () async throws -> [ClubInvitation]
    /// Accepts (true) or declines (false) the invitation to the club with this id.
    var answer: @Sendable (Int64, Bool) async throws -> Void
    var create: @Sendable (CreateClubRequest) async throws -> Club
    var club: @Sendable (Int64) async throws -> Club
    var update: @Sendable (Int64, UpdateClubRequest) async throws -> Club
    var delete: @Sendable (Int64) async throws -> Void
    var join: @Sendable (Int64) async throws -> Void
    var leave: @Sendable (Int64) async throws -> Void
    /// The club, then the member to remove.
    var removeMember: @Sendable (Int64, Int64) async throws -> Void
    /// The club, then the member who takes it over.
    var handOver: @Sendable (Int64, Int64) async throws -> Void
    /// Readers who could be invited, matching the query.
    var invitable: @Sendable (Int64, String) async throws -> [ClubPerson]
    var invite: @Sendable (Int64, Int64) async throws -> Void
    var cancelInvitation: @Sendable (Int64, Int64) async throws -> Void
    /// The club, then the book's uuid.
    var startBook: @Sendable (Int64, String) async throws -> Void
    var finishBook: @Sendable (Int64) async throws -> Void
    var suggest: @Sendable (Int64, String) async throws -> Void
    var removeSuggestion: @Sendable (Int64, String) async throws -> Void
    var reorder: @Sendable (Int64, [String]) async throws -> Void
    /// A book's chapters, in order: where each starts, for the lanes' divisions, and the
    /// spine document it opens in, for filing notes under it. Book data, not club data.
    var chapters: @Sendable (String) async throws -> [AlignmentEbookChapter]
    /// A book's own table of contents and how many documents it has, which the Notes map falls back
    /// on for a book whose chapters above are too few. Book data, not club data.
    var chapterList: @Sendable (String) async throws -> ChapterList
    /// Other members' notes on the club's current book.
    var clubNotes: @Sendable (Int64) async throws -> SharedNotes
    /// Every note others shared on a book that you may see.
    var bookNotes: @Sendable (String) async throws -> SharedNotes
    /// Those, and every one up to where the EPUB page on screen ends, for the reader to mark:
    /// the book's uuid, then that place as a CFI in the EPUB the server serves by default.
    var pageHighlights: @Sendable (String, String) async throws -> SharedNotes
    /// Your own highlights in a book, as the server holds them now.
    var myHighlights: @Sendable (String) async throws -> [Highlight]
    /// Your saved position in every format of a book and which is furthest, nil when you have none:
    /// where the Notes map's marker goes.
    var readingPosition: @Sendable (String) async throws -> BookProgress?
    /// Who can see one highlight of yours.
    var setAudience: @Sendable (Highlight, SetAudience) async throws -> Void
    /// One audience for several highlights of yours.
    var setAudiences: @Sendable ([Highlight], SetAudience) async throws -> Void

    static let live = ClubsAPI(
        myClubs: { try await APIClient.shared.get("/api/clubs") },
        browse: { try await APIClient.shared.get("/api/clubs/browse") },
        invitations: { try await APIClient.shared.get("/api/club-invitations") },
        answer: { id, accept in
            let _: Empty = try await APIClient.shared.post(
                "/api/club-invitations/\(id)", body: ClubInvitationAnswer(accept: accept)
            )
        },
        create: { try await APIClient.shared.post("/api/clubs", body: $0) },
        club: { try await APIClient.shared.get("/api/clubs/\($0)") },
        update: { try await APIClient.shared.patch("/api/clubs/\($0)", body: $1) },
        delete: { let _: Empty = try await APIClient.shared.delete("/api/clubs/\($0)") },
        join: { let _: Empty = try await APIClient.shared.post("/api/clubs/\($0)/join", body: Empty()) },
        leave: { let _: Empty = try await APIClient.shared.post("/api/clubs/\($0)/leave", body: Empty()) },
        removeMember: { club, user in
            let _: Empty = try await APIClient.shared.delete("/api/clubs/\(club)/members/\(user)")
        },
        handOver: { club, user in
            let _: Empty = try await APIClient.shared.put(
                "/api/clubs/\(club)/owner", body: ClubUserRequest(userId: user)
            )
        },
        invitable: { club, query in
            try await APIClient.shared.get(
                "/api/clubs/\(club)/invitable", query: ["q": query.trimmingCharacters(in: .whitespaces).nilIfBlank]
            )
        },
        invite: { club, user in
            let _: Empty = try await APIClient.shared.post(
                "/api/clubs/\(club)/invitations", body: ClubUserRequest(userId: user)
            )
        },
        cancelInvitation: { club, user in
            let _: Empty = try await APIClient.shared.delete("/api/clubs/\(club)/invitations/\(user)")
        },
        startBook: { club, uuid in
            let _: Empty = try await APIClient.shared.post(
                "/api/clubs/\(club)/books", body: ClubBookRequest(bookUUID: uuid)
            )
        },
        finishBook: { club in
            let _: Empty = try await APIClient.shared.post("/api/clubs/\(club)/books/finish", body: Empty())
        },
        suggest: { club, uuid in
            let _: Empty = try await APIClient.shared.post(
                "/api/clubs/\(club)/suggestions", body: ClubBookRequest(bookUUID: uuid)
            )
        },
        removeSuggestion: { club, uuid in
            let path = "/api/clubs/\(club)/suggestions/\(ClubsAPI.pathSegment(uuid))"
            let _: Empty = try await APIClient.shared.delete(path)
        },
        reorder: { club, uuids in
            let _: Empty = try await APIClient.shared.put(
                "/api/clubs/\(club)/suggestions/order", body: ReorderSuggestionsRequest(bookUUIDs: uuids)
            )
        },
        chapters: { uuid in
            let alignment: AlignmentView = try await APIClient.shared.get("/api/books/\(uuid)/alignment")
            return alignment.ebook?.chapters ?? []
        },
        chapterList: { try await APIClient.shared.get("/api/ebooks/\(ClubsAPI.pathSegment($0))/chapters") },
        clubNotes: { try await APIClient.shared.get("/api/clubs/\($0)/notes") },
        bookNotes: { try await APIClient.shared.get("/api/books/\(ClubsAPI.pathSegment($0))/shared-notes") },
        pageHighlights: { uuid, through in
            try await APIClient.shared.get(
                "/api/books/\(ClubsAPI.pathSegment(uuid))/shared-notes", query: ["through": through]
            )
        },
        myHighlights: { try await APIClient.shared.get("/api/highlights/book/\(ClubsAPI.pathSegment($0))") },
        // Unfiltered, so `furthest` is decided from every format in the same answer.
        readingPosition: { try await APIClient.shared.get("/api/progress/\(ClubsAPI.pathSegment($0))") },
        setAudience: { try await UserDataService.setHighlightAudience($0, to: $1) },
        setAudiences: { try await UserDataService.setHighlightsAudience($0, to: $1) }
    )

    /// A uuid made safe for a path segment; book uuids are normally URL-safe already.
    static func pathSegment(_ value: String) -> String {
        value.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed.subtracting(["/"])) ?? value
    }
}

/// How a club call failed, in the terms a club screen draws.
enum ClubFailure: Equatable {
    /// The server can't be reached; the screen shows its offline state.
    case offline
    /// An admin turned clubs off; Clubs go away.
    case disabled
    /// The club is gone, or private to someone else.
    case notFound
    /// Anything else, with the server's own words when it gave some.
    case other(String)

    init(_ error: Error) {
        switch error {
        case APIError.offline, APIError.transport:
            self = .offline
        case let APIError.http(status, message) where ClubFailure.isDisabled(status: status, body: message):
            self = .disabled
        case APIError.http(404, _):
            self = .notFound
        default:
            self = .other((error as? LocalizedError)?.errorDescription ?? error.localizedDescription)
        }
    }

    /// Whether an answer is the admin switch's "clubs are off".
    static func isDisabled(status: Int, body: String) -> Bool {
        status == 403 && body.trimmingCharacters(in: .whitespacesAndNewlines) == clubsDisabledBody
    }

    /// What a write's failure says in a toast or alert.
    var message: String {
        switch self {
        case .offline: "You're offline."
        case .disabled: "Clubs are turned off on this server."
        case .notFound: "This club is gone."
        case let .other(text): text
        }
    }
}

/// Whether this server has clubs on, as the last club answer said.
///
/// Remembered across launches so Clubs don't appear and then vanish on a
/// server with clubs off. Only the admin switch's own answer, or a probe of a
/// server from before clubs, turns it off, and any successful club read turns it
/// back on; an offline launch keeps the last
/// answer, which is what keeps the offline state reachable.
@Observable @MainActor
final class ClubsAvailability {
    static let shared = ClubsAvailability()
    static let defaultsKey = "omnibus.clubs.available"

    private(set) var isAvailable: Bool
    private let defaults: UserDefaults

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
        isAvailable = defaults.object(forKey: Self.defaultsKey) as? Bool ?? true
    }

    /// Record a failed club call: only `clubs_disabled` turns Clubs off.
    func noteFailure(_ failure: ClubFailure) {
        if failure == .disabled { set(false) }
    }

    /// Record a club call that answered: clubs are on.
    func noteSuccess() { set(true) }

    /// A different server: assume on until it says otherwise.
    func reset() { set(true) }

    /// Ask the server with the cheapest club read there is.
    func probe(api: ClubsAPI = .live) async {
        do {
            _ = try await api.invitations()
            noteSuccess()
        } catch {
            let failure = ClubFailure(error)
            // A server from before clubs has no such route; elsewhere a 404 is one club gone.
            if failure == .notFound { set(false) } else { noteFailure(failure) }
        }
    }

    private func set(_ value: Bool) {
        guard value != isAvailable else { return }
        isAvailable = value
        defaults.set(value, forKey: Self.defaultsKey)
    }
}
