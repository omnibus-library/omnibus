//  ReadingStatus.swift
//  Read-status wire types: the six statuses, the record the server keeps per
//  book, the reads it works the status out from, and the write that chooses one.
//
//  Mirrors `shared/src/read_status.rs`. The three-valued `ReadStatus` stays on
//  the wire for older clients; this app reads `reading_status` and falls back
//  to it only against a server that predates the six.

import Foundation

/// Where one reader is with a book, in the three values older servers know.
enum ReadStatus: String, Codable, CaseIterable, Sendable {
    case unread, reading, finished
}

/// Where one reader is with a book. Declaration order is the status menu's.
enum ReadingStatus: String, Codable, CaseIterable, Hashable, Sendable, Identifiable {
    case unread
    case wantToRead = "want_to_read"
    case reading, rereading, finished, dnf

    var id: Self { self }

    var label: String {
        switch self {
        case .unread: "Unread"
        case .wantToRead: "Want to read"
        case .reading: "Reading"
        case .rereading: "Rereading"
        case .finished: "Finished"
        case .dnf: "DNF"
        }
    }

    /// What VoiceOver says for it: DNF in words.
    var accessibilityLabel: String {
        self == .dnf ? "Did not finish" : label
    }

    /// The three-valued form an older server takes.
    var legacy: ReadStatus {
        switch self {
        case .unread, .wantToRead: .unread
        case .reading, .rereading, .dnf: .reading
        case .finished: .finished
        }
    }

    init(_ legacy: ReadStatus) {
        switch legacy {
        case .unread: self = .unread
        case .reading: self = .reading
        case .finished: self = .finished
        }
    }

    /// Whether a read is open in this status.
    var isOpen: Bool { self == .reading || self == .rereading }

    /// A token this build may not know yet reads as `nil`, so a status added
    /// later costs the field rather than the whole record.
    static func lenient(_ token: String?) -> ReadingStatus? {
        token.flatMap(ReadingStatus.init(rawValue:))
    }
}

/// The write `PUT /api/read-status` takes. Both status fields go out, so an
/// older server still understands the three-valued one.
struct SetReadStatus: Codable, Sendable {
    var bookUUID: String
    var status: ReadStatus
    var readingStatus: ReadingStatus?
    /// The handle of the read this choice may open or record; see `ReadHandleStore`.
    var readClientID: String?
    /// When the reader chose, in unix seconds, so a choice replayed later keeps its time.
    var at: Int64?

    init(
        bookUUID: String, readingStatus: ReadingStatus, readClientID: String? = nil, at: Int64? = nil
    ) {
        self.bookUUID = bookUUID
        status = readingStatus.legacy
        self.readingStatus = readingStatus
        self.readClientID = readClientID
        self.at = at
    }

    /// The status this body chooses: `reading_status` when sent, else `status`.
    var resolved: ReadingStatus { readingStatus ?? ReadingStatus(status) }

    enum CodingKeys: String, CodingKey {
        case status, at
        case bookUUID = "book_uuid"
        case readingStatus = "reading_status"
        case readClientID = "read_client_id"
    }
}

/// Your status for a book, as the server stores it. Every field past `status`
/// is optional: an older server sends none of them, and a record cached
/// before the upgrade holds none either.
struct ReadStatusRecord: Codable, Hashable, Sendable {
    var bookUUID: String
    var status: ReadStatus
    var readingStatus: ReadingStatus?
    var updatedAt: Int64
    /// The end of the latest finished read, while the status is finished.
    var finishedAt: Int64?
    /// The open read's start, while reading or rereading.
    var startedAt: Int64?
    /// The latest DNF read's end, while DNF.
    var stoppedAt: Int64?
    var readCount: Int64?
    var hasFinishedRead: Bool?
    /// The Unread or Want to read last chosen, which a delete falls back on.
    var chosen: ReadingStatus?
    var chosenAt: Int64?

    /// The full status: the server's, else the legacy one mapped up.
    var effective: ReadingStatus { readingStatus ?? ReadingStatus(status) }

    /// Whether any read finished. An older server says nothing, so a finished
    /// status stands in for it.
    var finishedBefore: Bool { hasFinishedRead ?? (status == .finished) }

    /// The choice the derivation weighs, when both halves are known.
    var chosenChoice: (ReadingStatus, Int64)? {
        guard let chosen, let chosenAt else { return nil }
        return (chosen, chosenAt)
    }

    init(
        bookUUID: String, status: ReadStatus, readingStatus: ReadingStatus? = nil,
        updatedAt: Int64, finishedAt: Int64? = nil, startedAt: Int64? = nil,
        stoppedAt: Int64? = nil, readCount: Int64? = nil, hasFinishedRead: Bool? = nil,
        chosen: ReadingStatus? = nil, chosenAt: Int64? = nil
    ) {
        self.bookUUID = bookUUID
        self.status = status
        self.readingStatus = readingStatus
        self.updatedAt = updatedAt
        self.finishedAt = finishedAt
        self.startedAt = startedAt
        self.stoppedAt = stoppedAt
        self.readCount = readCount
        self.hasFinishedRead = hasFinishedRead
        self.chosen = chosen
        self.chosenAt = chosenAt
    }

    /// The record for a book nobody has marked — what the server means by the
    /// `null` body it answers with when there is no row. Both clocks are zero
    /// because no write has ever happened.
    static func unmarked(uuid: String) -> ReadStatusRecord {
        ReadStatusRecord(
            bookUUID: uuid, status: .unread, readingStatus: .unread, updatedAt: 0,
            readCount: 0, hasFinishedRead: false
        )
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        bookUUID = try c.decode(String.self, forKey: .bookUUID)
        status = try c.decode(ReadStatus.self, forKey: .status)
        readingStatus = ReadingStatus.lenient(try c.decodeIfPresent(String.self, forKey: .readingStatus))
        updatedAt = try c.decode(Int64.self, forKey: .updatedAt)
        finishedAt = try c.decodeIfPresent(Int64.self, forKey: .finishedAt)
        startedAt = try c.decodeIfPresent(Int64.self, forKey: .startedAt)
        stoppedAt = try c.decodeIfPresent(Int64.self, forKey: .stoppedAt)
        readCount = try c.decodeIfPresent(Int64.self, forKey: .readCount)
        hasFinishedRead = try c.decodeIfPresent(Bool.self, forKey: .hasFinishedRead)
        chosen = ReadingStatus.lenient(try c.decodeIfPresent(String.self, forKey: .chosen))
        chosenAt = try c.decodeIfPresent(Int64.self, forKey: .chosenAt)
    }

    enum CodingKeys: String, CodingKey {
        case status, chosen
        case bookUUID = "book_uuid"
        case readingStatus = "reading_status"
        case updatedAt = "updated_at"
        case finishedAt = "finished_at"
        case startedAt = "started_at"
        case stoppedAt = "stopped_at"
        case readCount = "read_count"
        case hasFinishedRead = "has_finished_read"
        case chosenAt = "chosen_at"
    }
}

/// How a read ended, or that it hasn't.
enum ReadOutcome: String, Codable, Hashable, Sendable {
    case open, finished, dnf
}

/// One of your reads of a book, from `GET /api/read-status/{uuid}/reads`, or
/// one this device predicted before the server answered.
struct ReadingAttempt: Codable, Hashable, Sendable, Identifiable {
    /// The server's id; `nil` for a read only this device knows about yet.
    var serverID: Int64?
    /// The handle the device that opened the read gave it.
    var clientID: String?
    /// The place among your reads, 1 for the oldest. Renumbered locally after a prediction.
    var number: Int64
    var startedAt: Int64?
    var endedAt: Int64?
    var outcome: ReadOutcome
    var furthestPercent: Int64?
    /// Seconds of reading and listening in the read's sessions.
    var seconds: Int64
    var origin: String?
    /// Whether the read has reading in it, as far as this device knows. Never
    /// on the wire: `nil` for a read the server sent, which the predictions treat
    /// as read in — closing as DNF claims less than removing.
    var hasReading: Bool?

    var id: String {
        serverID.map { "id:\($0)" } ?? clientID.map { "client:\($0)" } ?? "local:\(number)"
    }

    /// Whether the read is open.
    var isOpen: Bool { outcome == .open }

    init(
        serverID: Int64? = nil, clientID: String? = nil, number: Int64 = 0,
        startedAt: Int64? = nil, endedAt: Int64? = nil, outcome: ReadOutcome,
        furthestPercent: Int64? = nil, seconds: Int64 = 0, origin: String? = nil,
        hasReading: Bool? = nil
    ) {
        self.serverID = serverID
        self.clientID = clientID
        self.number = number
        self.startedAt = startedAt
        self.endedAt = endedAt
        self.outcome = outcome
        self.furthestPercent = furthestPercent
        self.seconds = seconds
        self.origin = origin
        self.hasReading = hasReading
    }

    init(from decoder: Decoder) throws {
        let c = try decoder.container(keyedBy: CodingKeys.self)
        serverID = try c.decodeIfPresent(Int64.self, forKey: .serverID)
        clientID = try c.decodeIfPresent(String.self, forKey: .clientID)
        number = try c.decodeIfPresent(Int64.self, forKey: .number) ?? 0
        startedAt = try c.decodeIfPresent(Int64.self, forKey: .startedAt)
        endedAt = try c.decodeIfPresent(Int64.self, forKey: .endedAt)
        // An outcome this build doesn't know claims the least: DNF.
        let outcomeToken = try c.decodeIfPresent(String.self, forKey: .outcome)
        outcome = outcomeToken.flatMap(ReadOutcome.init(rawValue:)) ?? .dnf
        furthestPercent = try c.decodeIfPresent(Int64.self, forKey: .furthestPercent)
        seconds = try c.decodeIfPresent(Int64.self, forKey: .seconds) ?? 0
        origin = try c.decodeIfPresent(String.self, forKey: .origin)
        hasReading = try c.decodeIfPresent(Bool.self, forKey: .hasReading)
    }

    enum CodingKeys: String, CodingKey {
        case number, outcome, seconds, origin
        case serverID = "id"
        case clientID = "client_id"
        case startedAt = "started_at"
        case endedAt = "ended_at"
        case furthestPercent = "furthest_percent"
        // Local only; the server never sends it.
        case hasReading = "local_has_reading"
    }
}

/// A read in the stats window that ended DNF. Mirrors `omnibus_shared::DnfRead`.
struct DnfRead: Codable, Hashable, Sendable, Identifiable {
    var bookUUID: String
    var title: String
    var author: String?
    var coverURL: String?
    var endedAt: Int64
    var furthestPercent: Int64?

    var id: String { bookUUID + ":" + String(endedAt) }

    /// "DNF at 34%", or "DNF" with no recorded position.
    var label: String {
        furthestPercent.map { "DNF at \($0)%" } ?? "DNF"
    }

    enum CodingKeys: String, CodingKey {
        case title, author
        case bookUUID = "book_uuid"
        case coverURL = "cover_url"
        case endedAt = "ended_at"
        case furthestPercent = "furthest_percent"
    }
}
