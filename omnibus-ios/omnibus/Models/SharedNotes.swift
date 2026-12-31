//  SharedNotes.swift
//  Wire types for shared notes — the Swift side of `omnibus_shared::shared_notes`:
//  who can see a highlight, the bodies that set it, the notes other readers
//  shared, as the server lets this reader see them, and whose the reader marks. Online-only like clubs, so
//  nothing here is cached except the audience a highlight itself carries.

import Foundation

/// Who can see a highlight: only you, the clubs you pick, or every reader on the server.
enum NoteAudience: String, Codable, Hashable, Sendable, CaseIterable {
    case `private`, club, everyone
}

/// Whose shared highlights the EPUB reader marks on the page: an account setting, the same on
/// every device. The book page and a club's page list everyone's whatever it is.
enum OthersHighlights: String, Codable, Hashable, Sendable, CaseIterable {
    /// `none` on the wire. Not in Swift, where `.none` given to an optional means no value at all.
    case nobody = "none"
    case clubs, everyone

    /// A value a newer server added reads as the default rather than failing the whole `/me` read.
    init(from decoder: Decoder) throws {
        self = Self(rawValue: try decoder.singleValueContainer().decode(String.self)) ?? .everyone
    }

    var label: String {
        switch self {
        case .nobody: "None"
        case .clubs: "Book clubs"
        case .everyone: "Everyone"
        }
    }

    /// Whether the reader marks this highlight. One shared with everyone is no club's, whoever
    /// shared it, as on the club's page.
    func includes(_ note: SharedNote) -> Bool {
        switch self {
        case .nobody: false
        case .clubs: note.audience == .club
        case .everyone: true
        }
    }
}

/// Body of `POST /api/account/others-highlights`.
struct OthersHighlightsUpdate: Encodable, Hashable, Sendable {
    var othersHighlights: OthersHighlights

    enum CodingKeys: String, CodingKey {
        case othersHighlights = "others_highlights"
    }
}

/// An audience to give a highlight; `clubIds` names the clubs when `audience` is `club`.
/// The ids are kept sorted and distinct, so two values naming the same clubs are equal.
struct SetAudience: Codable, Hashable, Sendable {
    let audience: NoteAudience
    /// Empty unless `audience` is `club`.
    let clubIds: [Int64]

    /// A club audience with no clubs is only you.
    init(audience: NoteAudience, clubIds: some Sequence<Int64> = [Int64]()) {
        let ids = audience == .club ? Array(Set(clubIds)).sorted() : []
        self.audience = audience == .club && ids.isEmpty ? .private : audience
        self.clubIds = ids
    }

    static let onlyMe = SetAudience(audience: .private)
    static let everyone = SetAudience(audience: .everyone)

    static func club(_ ids: Int64...) -> SetAudience { SetAudience(audience: .club, clubIds: ids) }

    /// Whether a picker row shows ticked.
    func includes(_ pick: AudiencePick) -> Bool {
        switch pick {
        case .onlyMe: audience == .private
        case .everyone: audience == .everyone
        case let .club(id): clubIds.contains(id)
        }
    }

    /// The audience after ticking one row. Clubs combine; Only me and Everyone each
    /// clear every club; unticking the last club leaves only you.
    func toggling(_ pick: AudiencePick) -> SetAudience {
        switch pick {
        case .onlyMe: return .onlyMe
        case .everyone: return .everyone
        case let .club(id):
            var ids = Set(clubIds)
            if ids.remove(id) == nil { ids.insert(id) }
            return SetAudience(audience: .club, clubIds: ids)
        }
    }

    /// This audience with `id` among its clubs, ticking it only if it isn't already.
    func adding(club id: Int64) -> SetAudience {
        includes(.club(id)) ? self : toggling(.club(id))
    }

    enum CodingKeys: String, CodingKey {
        case audience
        case clubIds = "club_ids"
        case legacyClubId = "club_id"
    }

    /// Lenient: missing ids are none, and a single `club_id` queued by an older build is one.
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        let legacy = try c.decodeIfPresent(Int64.self, forKey: .legacyClubId).map { [$0] } ?? []
        self.init(
            audience: try c.decode(NoteAudience.self, forKey: .audience),
            clubIds: try c.decodeIfPresent([Int64].self, forKey: .clubIds) ?? legacy
        )
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(audience, forKey: .audience)
        try c.encode(clubIds, forKey: .clubIds)
    }
}

/// One row of an audience picker: only you, one club, or everyone.
enum AudiencePick: Hashable, Sendable {
    case onlyMe
    case club(Int64)
    case everyone
}

/// The body of `PUT /api/highlights/audience`: one audience for several highlights at once.
struct BulkSetAudience: Encodable, Hashable, Sendable {
    var highlightIds: [Int64]
    var target: SetAudience

    init(highlightIds: [Int64], target: SetAudience) {
        self.highlightIds = highlightIds
        self.target = target
    }

    enum CodingKeys: String, CodingKey {
        case audience
        case highlightIds = "highlight_ids"
        case clubIds = "club_ids"
    }

    func encode(to encoder: Encoder) throws {
        var c = encoder.container(keyedBy: CodingKeys.self)
        try c.encode(highlightIds, forKey: .highlightIds)
        try c.encode(target.audience, forKey: .audience)
        try c.encode(target.clubIds, forKey: .clubIds)
    }
}

/// The club a note is shared with.
struct NoteClub: Codable, Hashable, Sendable {
    var id: Int64
    var name: String
}

/// Another reader's highlight shared with you, unlocked because you've read past it or your EPUB
/// page shows it.
struct SharedNote: Codable, Hashable, Sendable, Identifiable {
    var id: Int64
    var bookUUID: String
    var author: ClubPerson
    /// Written by the author's assistant; every surface marks it "via assistant".
    var byAssistant: Bool
    var audience: NoteAudience
    /// The clubs it is shared with that you're in; empty unless `audience` is `club`.
    var clubs: [NoteClub] = []
    var color: HighlightColor
    /// The passage.
    var text: String?
    /// The author's note, as Markdown.
    var note: String?
    var noteHtml: String?
    /// The passage's range: where the reader marks it and Open in book lands, and its order among
    /// your own highlights in its chapter.
    var epubCFIRange: String? = nil
    var spineIndex: Int64?
    var chapterTitle: String?
    /// Where the passage ends, in hundredths of a percent, rounded up; notes arrive in this order.
    var bookPositionBp: Int64
    var createdAt: Int64

    enum CodingKeys: String, CodingKey {
        case id, author, audience, clubs, color, text, note
        case bookUUID = "book_uuid"
        case byAssistant = "by_assistant"
        case noteHtml = "note_html"
        case epubCFIRange = "epub_cfi_range"
        case spineIndex = "spine_index"
        case chapterTitle = "chapter_title"
        case bookPositionBp = "book_position_bp"
        case createdAt = "created_at"
    }
}

// In an extension so the memberwise initializer survives.
extension SharedNote {
    /// Lenient about `clubs`, as the other shared-note models are.
    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        id = try c.decode(Int64.self, forKey: .id)
        bookUUID = try c.decode(String.self, forKey: .bookUUID)
        author = try c.decode(ClubPerson.self, forKey: .author)
        byAssistant = try c.decodeIfPresent(Bool.self, forKey: .byAssistant) ?? false
        audience = try c.decode(NoteAudience.self, forKey: .audience)
        clubs = try c.decodeIfPresent([NoteClub].self, forKey: .clubs) ?? []
        color = try c.decode(HighlightColor.self, forKey: .color)
        text = try c.decodeIfPresent(String.self, forKey: .text)
        note = try c.decodeIfPresent(String.self, forKey: .note)
        noteHtml = try c.decodeIfPresent(String.self, forKey: .noteHtml)
        epubCFIRange = try c.decodeIfPresent(String.self, forKey: .epubCFIRange)
        spineIndex = try c.decodeIfPresent(Int64.self, forKey: .spineIndex)
        chapterTitle = try c.decodeIfPresent(String.self, forKey: .chapterTitle)
        bookPositionBp = try c.decode(Int64.self, forKey: .bookPositionBp)
        createdAt = try c.decode(Int64.self, forKey: .createdAt)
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
