//  NoteAudienceChoice.swift
//  Who a highlight can be shown to, as every picker offers it: Only me, each of
//  your clubs reading the book, and Everyone. One place works out the options,
//  the default and the labels, so the reader's menu, the book page and the
//  club's notes never disagree. Pure, so each rule is pinned by a test.
//
//  `MyClubs` holds the last answer to `GET /api/clubs` in memory only — clubs
//  keep nothing on disk — so a highlight made after the connection drops can
//  still name the club the reader picked from while it was up.

import Foundation
import Observation

/// One row of an audience picker.
struct AudienceOption: Hashable, Identifiable {
    let target: SetAudience
    let label: String
    let icon: String

    var id: String { "\(target.audience.rawValue)-\(target.clubId ?? 0)" }
}

enum NoteAudienceChoice {
    static let onlyMeLabel = "Only me"
    static let everyoneLabel = "Everyone"

    /// Your clubs whose current book is `uuid`, in the order the server listed them.
    static func clubsReading(_ uuid: String, in clubs: [ClubSummary]) -> [ClubSummary] {
        clubs.filter { club in
            (club.yourRole == .owner || club.yourRole == .member) && club.currentBook?.book.uuid == uuid
        }
    }

    /// What a new highlight starts as: the club when exactly one of yours is
    /// reading this book, else only you.
    static func defaultTarget(reading uuid: String, in clubs: [ClubSummary]) -> SetAudience {
        let reading = clubsReading(uuid, in: clubs)
        return reading.count == 1 ? .club(reading[0].id) : .onlyMe
    }

    /// Only me, each club reading `uuid`, then Everyone. `keeping` adds the
    /// club a highlight already has when that club has since moved on, so the
    /// picker still shows where it is.
    static func options(
        reading uuid: String, in clubs: [ClubSummary], keeping current: SetAudience? = nil
    ) -> [AudienceOption] {
        var options = [AudienceOption(target: .onlyMe, label: onlyMeLabel, icon: "lock")]
        var listed = Set<Int64>()
        for club in clubsReading(uuid, in: clubs) {
            options.append(AudienceOption(target: .club(club.id), label: club.name, icon: "person.2"))
            listed.insert(club.id)
        }
        if let current, current.audience == .club, let id = current.clubId, !listed.contains(id) {
            let name = clubs.first { $0.id == id }?.name ?? "Club"
            options.append(AudienceOption(target: .club(id), label: name, icon: "person.2"))
        }
        options.append(AudienceOption(target: .everyone, label: everyoneLabel, icon: "person.3"))
        return options
    }

    /// The word for an audience: `Only me`, the club's name, `Everyone`.
    static func label(_ target: SetAudience, clubs: [ClubSummary]) -> String {
        switch target.audience {
        case .private: onlyMeLabel
        case .everyone: everyoneLabel
        case .club: clubs.first { $0.id == target.clubId }?.name ?? "Club"
        }
    }

    /// The symbol beside an audience.
    static func icon(_ audience: NoteAudience) -> String {
        switch audience {
        case .private: "lock"
        case .club: "person.2"
        case .everyone: "person.3"
        }
    }

    /// `4 notes ahead of you`, or nil when none are.
    static func lockedLine(_ count: Int64) -> String? {
        guard count > 0 else { return nil }
        return count == 1 ? "1 note ahead of you" : "\(count) notes ahead of you"
    }

    /// `13 club notes ahead`: the book page's count of notes still locked, or nil when none are.
    static func clubNotesAhead(_ count: Int64) -> String? {
        guard count > 0 else { return nil }
        return count == 1 ? "1 club note ahead" : "\(count) club notes ahead"
    }

    /// Where another reader's note is shared, for its card on the book page: the club's name, or `Everyone`.
    static func audienceWord(_ note: SharedNote) -> String? {
        switch note.audience {
        case .club: note.club?.name
        case .everyone: everyoneLabel
        case .private: nil
        }
    }

    /// Whether the book page says nothing about sharing: you are in no club, have shared none of your
    /// highlights in the book, and can see no note from anyone on it, unlocked or still ahead.
    static func isQuiet(clubs: [ClubSummary], highlights: [Highlight], shared: SharedNotes?) -> Bool {
        clubs.isEmpty
            && highlights.allSatisfy { $0.audience == .private }
            && (shared?.notes.isEmpty ?? true)
            && (shared?.lockedCount ?? 0) == 0
    }

    /// `3 highlights shared.`
    static func sharedToast(_ count: Int) -> String {
        count == 1 ? "1 highlight shared." : "\(count) highlights shared."
    }
}

/// Your clubs as `GET /api/clubs` last answered, kept in memory for this run of the app.
@Observable @MainActor
final class MyClubs {
    static let shared = MyClubs()

    private(set) var clubs: [ClubSummary] = []

    /// Ask again; a failure keeps the last answer, and clubs turned off clear it.
    func refresh(api: ClubsAPI = .live, availability: ClubsAvailability? = nil) async {
        let availability = availability ?? .shared
        guard availability.isAvailable else {
            clubs = []
            return
        }
        do {
            clubs = try await api.myClubs()
            availability.noteSuccess()
        } catch {
            let failure = ClubFailure(error)
            availability.noteFailure(failure)
            if failure == .disabled { clubs = [] }
        }
    }

    /// Adopt a list another screen just read.
    func adopt(_ fresh: [ClubSummary]) { clubs = fresh }

    /// A different account or server.
    func reset() { clubs = [] }
}
