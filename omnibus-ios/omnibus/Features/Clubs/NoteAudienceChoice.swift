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
    let pick: AudiencePick
    let label: String
    let icon: String

    var id: AudiencePick { pick }

    /// Clubs combine, so ticking one keeps the menu open; Only me and Everyone settle it.
    var keepsMenuOpen: Bool {
        if case .club = pick { true } else { false }
    }
}

enum NoteAudienceChoice {
    static let onlyMeLabel = "Only me"
    static let everyoneLabel = "Everyone"
    /// A club this device has no name for yet.
    static let unnamedClub = "Club"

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
    /// clubs a highlight already has that have since moved on, so the picker
    /// still shows where it is.
    static func options(
        reading uuid: String, in clubs: [ClubSummary], keeping current: [NoteClub] = []
    ) -> [AudienceOption] {
        var options = [AudienceOption(pick: .onlyMe, label: onlyMeLabel, icon: "lock")]
        var listed = Set<Int64>()
        for club in clubsReading(uuid, in: clubs) {
            options.append(AudienceOption(pick: .club(club.id), label: club.name, icon: "person.2"))
            listed.insert(club.id)
        }
        for kept in current where !listed.contains(kept.id) {
            let name = clubName(kept, in: clubs)
            options.append(AudienceOption(pick: .club(kept.id), label: name, icon: "person.2"))
            listed.insert(kept.id)
        }
        options.append(AudienceOption(pick: .everyone, label: everyoneLabel, icon: "person.3"))
        return options
    }

    /// A club's name: as your clubs list has it, else as the highlight carried it.
    static func clubName(_ club: NoteClub, in clubs: [ClubSummary]) -> String {
        clubs.first { $0.id == club.id }?.name ?? club.name.nilIfBlank ?? unnamedClub
    }

    /// The clubs an audience reaches, named and sorted by name as the server sends a
    /// highlight's. `known` supplies names for clubs no longer in your list.
    static func noteClubs(_ target: SetAudience, known: [NoteClub] = [], clubs: [ClubSummary]) -> [NoteClub] {
        target.clubIds.map { id in
            NoteClub(id: id, name: clubName(known.first { $0.id == id } ?? NoteClub(id: id, name: ""), in: clubs))
        }
        .sorted { $0.name.localizedStandardCompare($1.name) == .orderedAscending }
    }

    /// The names of the clubs an audience reaches, sorted.
    static func clubNames(_ target: SetAudience, known: [NoteClub] = [], clubs: [ClubSummary]) -> [String] {
        noteClubs(target, known: known, clubs: clubs).map(\.name)
    }

    /// The word for an audience, short enough for a row's value: `Only me`,
    /// the club's name, `Sunday Readers + 1`, `Everyone`.
    static func label(_ target: SetAudience, known: [NoteClub] = [], clubs: [ClubSummary]) -> String {
        switch target.audience {
        case .private: return onlyMeLabel
        case .everyone: return everyoneLabel
        case .club:
            let names = clubNames(target, known: known, clubs: clubs)
            guard let first = names.first else { return onlyMeLabel }
            return names.count == 1 ? first : "\(first) + \(names.count - 1)"
        }
    }

    /// The clubs an audience reaches, for a tag or for VoiceOver: `Sunday Readers, Night Owls`;
    /// past `limit` names the rest are counted.
    static func fullLabel(
        _ target: SetAudience, known: [NoteClub] = [], clubs: [ClubSummary], showing limit: Int = .max
    ) -> String {
        switch target.audience {
        case .club: listed(clubNames(target, known: known, clubs: clubs), showing: limit)
        default: label(target, clubs: clubs)
        }
    }

    /// Names joined with commas, the third and later folded into a count:
    /// `A, B` or `A, B + 2`.
    static func listed(_ names: [String], showing limit: Int = 2) -> String {
        guard names.count > limit else { return names.joined(separator: ", ") }
        return names.prefix(limit).joined(separator: ", ") + " + \(names.count - limit)"
    }

    /// The symbol beside an audience.
    static func icon(_ audience: NoteAudience) -> String {
        switch audience {
        case .private: "lock"
        case .club: "person.2"
        case .everyone: "person.3"
        }
    }

    /// `4 highlights ahead of you`, or nil when none are.
    static func lockedLine(_ count: Int64) -> String? {
        guard count > 0 else { return nil }
        return count == 1 ? "1 highlight ahead of you" : "\(count) highlights ahead of you"
    }

    /// `13 club highlights ahead`: the book page's count of those still locked, or nil when none are.
    static func clubNotesAhead(_ count: Int64) -> String? {
        guard count > 0 else { return nil }
        return count == 1 ? "1 club highlight ahead" : "\(count) club highlights ahead"
    }

    /// Where another reader's note is shared, for its card on the book page: its clubs' names
    /// (`Sunday Readers, Night Owls`, the third on counted), or `Everyone`.
    static func audienceWord(_ note: SharedNote) -> String? {
        switch note.audience {
        case .club: note.clubs.isEmpty ? nil : listed(note.clubs.map(\.name).sorted())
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

extension Highlight {
    /// Give it `target`, naming its clubs from `clubs` or the names it already carries.
    mutating func setAudience(_ target: SetAudience, clubs: [ClubSummary]) {
        audienceClubs = NoteAudienceChoice.noteClubs(target, known: audienceClubs, clubs: clubs)
        audience = target.audience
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
