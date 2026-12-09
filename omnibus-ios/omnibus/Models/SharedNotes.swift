//  SharedNotes.swift
//  Wire types for shared notes — the Swift side of `omnibus_shared::shared_notes`:
//  who can see a highlight, the bodies that set it, and the notes other readers
//  shared, as the server lets this reader see them. Online-only like clubs, so
//  nothing here is cached except the audience a highlight itself carries.

import Foundation

/// Who can see a highlight: only you, one club you're in, or every reader on the server.
enum NoteAudience: String, Codable, Hashable, Sendable, CaseIterable {
    case `private`, club, everyone
}

/// An audience to give a highlight; `clubId` names the club when `audience` is `club`.
struct SetAudience: Codable, Hashable, Sendable {
    var audience: NoteAudience
    var clubId: Int64?

    static let onlyMe = SetAudience(audience: .private, clubId: nil)
    static let everyone = SetAudience(audience: .everyone, clubId: nil)

    static func club(_ id: Int64) -> SetAudience { SetAudience(audience: .club, clubId: id) }

    enum CodingKeys: String, CodingKey {
        case audience
        case clubId = "club_id"
    }
}

/// The body of `PUT /api/highlights/audience`: one audience for several highlights at once.
struct BulkSetAudience: Codable, Hashable, Sendable {
    var highlightIds: [Int64]
    var audience: NoteAudience
    var clubId: Int64?

    init(highlightIds: [Int64], target: SetAudience) {
        self.highlightIds = highlightIds
        audience = target.audience
        clubId = target.clubId
    }

    enum CodingKeys: String, CodingKey {
        case audience
        case highlightIds = "highlight_ids"
        case clubId = "club_id"
    }
}

/// The club a note is shared with.
struct NoteClub: Codable, Hashable, Sendable {
    var id: Int64
    var name: String
}

/// Another reader's highlight shared with you, unlocked because you've read past it.
struct SharedNote: Codable, Hashable, Sendable, Identifiable {
    var id: Int64
    var bookUUID: String
    var author: ClubPerson
    /// Written by the author's assistant; every surface marks it "via assistant".
    var byAssistant: Bool
    var audience: NoteAudience
    /// Set when `audience` is `club`.
    var club: NoteClub?
    var color: HighlightColor
    /// The passage.
    var text: String?
    /// The author's note, as Markdown.
    var note: String?
    var noteHtml: String?
    var spineIndex: Int64?
    var chapterTitle: String?
    /// Where the passage ends, in hundredths of a percent, rounded up; notes arrive in this order.
    var bookPositionBp: Int64
    var createdAt: Int64

    enum CodingKeys: String, CodingKey {
        case id, author, audience, club, color, text, note
        case bookUUID = "book_uuid"
        case byAssistant = "by_assistant"
        case noteHtml = "note_html"
        case spineIndex = "spine_index"
        case chapterTitle = "chapter_title"
        case bookPositionBp = "book_position_bp"
        case createdAt = "created_at"
    }
}

/// The notes you can read, and how many more lie ahead of you — only counted.
struct SharedNotes: Codable, Hashable, Sendable {
    var notes: [SharedNote]
    /// Your place unknown counts every note as ahead.
    var lockedCount: Int64

    static let none = SharedNotes(notes: [], lockedCount: 0)

    enum CodingKeys: String, CodingKey {
        case notes
        case lockedCount = "locked_count"
    }
}
