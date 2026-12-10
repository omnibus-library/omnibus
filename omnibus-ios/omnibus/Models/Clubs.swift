//  Clubs.swift
//  Wire types for the book club routes — the Swift side of `omnibus_shared::clubs`
//  (`/api/clubs*`, `/api/club-invitations*`). Clubs are online-only, so nothing
//  here is cached; the types exist only to decode answers and encode requests.
//
//  Two Rust types flatten another into their own keys (`ClubMember` and
//  `ClubPendingInvitation` carry a `ClubPerson`; `Club` carries a
//  `ClubSummary`), so those decode the flattened half from the same object.

import Foundation

/// The body a club route answers with beside a 403 while an admin has turned clubs off.
let clubsDisabledBody = "clubs_disabled"

/// Who can find a club: `open` is listed to everyone, `private` only to members, invitees and admins.
enum ClubVisibility: String, Codable, Hashable, Sendable, CaseIterable {
    case open
    case `private`
}

/// Your relation to a club. `admin` is a server admin outside the club; `outsider`
/// (wire `none`) an open club you haven't joined — renamed so it can never be
/// confused with `Optional.none`.
enum ClubRole: String, Codable, Hashable, Sendable, CaseIterable {
    case owner, member, invitee, admin
    case outsider = "none"
}

/// A reader as clubs show one.
struct ClubPerson: Codable, Hashable, Sendable, Identifiable {
    var userId: Int64
    var name: String
    var hasAvatar: Bool

    var id: Int64 { userId }

    enum CodingKeys: String, CodingKey {
        case name
        case userId = "user_id"
        case hasAvatar = "has_avatar"
    }
}

/// A book a club is reading or has read.
struct ClubBook: Codable, Hashable, Sendable {
    /// Without its description; no `book_files` means the library has no file for it.
    var book: Book
    var startedAt: Int64
    /// Nil for the current book.
    var finishedAt: Int64?

    enum CodingKeys: String, CodingKey {
        case book
        case startedAt = "started_at"
        case finishedAt = "finished_at"
    }
}

/// A book on a club's up-next list.
struct ClubSuggestion: Codable, Hashable, Sendable, Identifiable {
    var book: Book
    /// Nil once that reader's account is gone.
    var suggestedBy: ClubPerson?

    var id: String { book.uuid }

    enum CodingKeys: String, CodingKey {
        case book
        case suggestedBy = "suggested_by"
    }
}

/// Where a member is in the club's current book.
enum ClubReadingState: String, Codable, Hashable, Sendable, CaseIterable {
    case reading, finished
    case notTracked = "not_tracked"
}

/// One member's place in the club's current book.
struct ClubMemberProgress: Codable, Hashable, Sendable {
    var userId: Int64
    var state: ClubReadingState
    /// Whole-book percent, floored, from their furthest format. Nil with no position.
    var percent: Int64?
    var lastReadAt: Int64?

    enum CodingKeys: String, CodingKey {
        case state, percent
        case userId = "user_id"
        case lastReadAt = "last_read_at"
    }
}

/// A club as the Clubs page lists it.
struct ClubSummary: Codable, Hashable, Sendable, Identifiable {
    var id: Int64
    var name: String
    /// Empty when the club has none.
    var description: String
    var visibility: ClubVisibility
    var owner: ClubPerson
    var memberCount: Int64
    var yourRole: ClubRole
    var createdAt: Int64
    /// Nil between books.
    var currentBook: ClubBook?
    var booksRead: Int64
    /// Empty unless you are a member and the club has a current book.
    var progress: [ClubMemberProgress]

    enum CodingKeys: String, CodingKey {
        case id, name, description, visibility, owner, progress
        case memberCount = "member_count"
        case yourRole = "your_role"
        case createdAt = "created_at"
        case currentBook = "current_book"
        case booksRead = "books_read"
    }
}

/// One member of a club; `ClubPerson`'s keys sit flattened beside its own.
struct ClubMember: Codable, Hashable, Sendable, Identifiable {
    var person: ClubPerson
    var isOwner: Bool
    var joinedAt: Int64

    var id: Int64 { person.userId }

    enum CodingKeys: String, CodingKey {
        case isOwner = "is_owner"
        case joinedAt = "joined_at"
    }

    init(person: ClubPerson, isOwner: Bool, joinedAt: Int64) {
        self.person = person
        self.isOwner = isOwner
        self.joinedAt = joinedAt
    }

    init(from decoder: Decoder) throws {
        person = try ClubPerson(from: decoder)
        let container = try decoder.container(keyedBy: CodingKeys.self)
        isOwner = try container.decode(Bool.self, forKey: .isOwner)
        joinedAt = try container.decode(Int64.self, forKey: .joinedAt)
    }

    func encode(to encoder: Encoder) throws {
        try person.encode(to: encoder)
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(isOwner, forKey: .isOwner)
        try container.encode(joinedAt, forKey: .joinedAt)
    }
}

/// A reader invited to a club who hasn't answered yet; `ClubPerson`'s keys flattened beside its own.
struct ClubPendingInvitation: Codable, Hashable, Sendable, Identifiable {
    var person: ClubPerson
    /// Who invited them, by user id. Nil once that account is gone.
    var invitedBy: Int64?
    var invitedAt: Int64

    var id: Int64 { person.userId }

    enum CodingKeys: String, CodingKey {
        case invitedBy = "invited_by"
        case invitedAt = "invited_at"
    }

    init(person: ClubPerson, invitedBy: Int64?, invitedAt: Int64) {
        self.person = person
        self.invitedBy = invitedBy
        self.invitedAt = invitedAt
    }

    init(from decoder: Decoder) throws {
        person = try ClubPerson(from: decoder)
        let container = try decoder.container(keyedBy: CodingKeys.self)
        invitedBy = try container.decodeIfPresent(Int64.self, forKey: .invitedBy)
        invitedAt = try container.decode(Int64.self, forKey: .invitedAt)
    }

    func encode(to encoder: Encoder) throws {
        try person.encode(to: encoder)
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(invitedBy, forKey: .invitedBy)
        try container.encode(invitedAt, forKey: .invitedAt)
    }
}

/// One club in full: its summary flattened, then members, invitations and books.
struct Club: Codable, Hashable, Sendable, Identifiable {
    var summary: ClubSummary
    /// The owner first, then in the order they joined.
    var members: [ClubMember]
    /// Empty unless you are a member or an admin.
    var invitations: [ClubPendingInvitation]
    /// The latest first.
    var pastBooks: [ClubBook]
    /// In the owner's order.
    var upNext: [ClubSuggestion]

    var id: Int64 { summary.id }

    enum CodingKeys: String, CodingKey {
        case members, invitations
        case pastBooks = "past_books"
        case upNext = "up_next"
    }

    init(
        summary: ClubSummary, members: [ClubMember], invitations: [ClubPendingInvitation] = [],
        pastBooks: [ClubBook] = [], upNext: [ClubSuggestion] = []
    ) {
        self.summary = summary
        self.members = members
        self.invitations = invitations
        self.pastBooks = pastBooks
        self.upNext = upNext
    }

    init(from decoder: Decoder) throws {
        summary = try ClubSummary(from: decoder)
        let container = try decoder.container(keyedBy: CodingKeys.self)
        members = try container.decode([ClubMember].self, forKey: .members)
        invitations = try container.decode([ClubPendingInvitation].self, forKey: .invitations)
        pastBooks = try container.decode([ClubBook].self, forKey: .pastBooks)
        upNext = try container.decode([ClubSuggestion].self, forKey: .upNext)
    }

    func encode(to encoder: Encoder) throws {
        try summary.encode(to: encoder)
        var container = encoder.container(keyedBy: CodingKeys.self)
        try container.encode(members, forKey: .members)
        try container.encode(invitations, forKey: .invitations)
        try container.encode(pastBooks, forKey: .pastBooks)
        try container.encode(upNext, forKey: .upNext)
    }
}

/// An invitation waiting for your answer.
struct ClubInvitation: Codable, Hashable, Sendable, Identifiable {
    var club: ClubSummary
    var invitedBy: ClubPerson?
    var invitedAt: Int64

    var id: Int64 { club.id }

    enum CodingKeys: String, CodingKey {
        case club
        case invitedBy = "invited_by"
        case invitedAt = "invited_at"
    }
}

// MARK: - Requests

/// The body of `POST /api/clubs`.
struct CreateClubRequest: Codable, Hashable, Sendable {
    var name: String
    var description: String?
    var visibility: ClubVisibility
}

/// The body of `PATCH /api/clubs/{id}`: only the fields sent change; an empty description clears it.
struct UpdateClubRequest: Codable, Hashable, Sendable {
    var name: String?
    var description: String?
    var visibility: ClubVisibility?
}

/// Names one reader: who to invite, or who takes the club over.
struct ClubUserRequest: Codable, Hashable, Sendable {
    var userId: Int64

    enum CodingKeys: String, CodingKey { case userId = "user_id" }
}

/// Names one book: the one to start, or to suggest.
struct ClubBookRequest: Codable, Hashable, Sendable {
    var bookUUID: String

    enum CodingKeys: String, CodingKey { case bookUUID = "book_uuid" }
}

/// The body of `PUT /api/clubs/{id}/suggestions/order`: every up-next uuid in the new order.
struct ReorderSuggestionsRequest: Codable, Hashable, Sendable {
    var bookUUIDs: [String]

    enum CodingKeys: String, CodingKey { case bookUUIDs = "book_uuids" }
}

/// Your answer to an invitation: true joins, false declines.
struct ClubInvitationAnswer: Codable, Hashable, Sendable {
    var accept: Bool
}

/// The limits `shared::clubs` checks, mirrored so a form can stop at them.
enum ClubLimits {
    static let nameMaxLength = 80
    static let descriptionMaxLength = 1000
}
