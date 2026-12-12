//  ReadOutbox.swift
//  How read-status writes queue: which queued choices a new one replaces, the
//  path a read's delete takes, and the positions a Reread from the beginning
//  writes. Pure, so the suite can pin each without a server.

import Foundation

/// Coalescing for the `read_status:` kind.
enum ReadStatusQueue {
    /// Whether a queued `PUT /api/read-status` body closes a read: Finished or
    /// DNF, by `reading_status`, else the legacy `status` of a body queued
    /// before the upgrade.
    static func closesARead(_ body: Data?) -> Bool {
        guard let token = token(body) else { return false }
        return token == ReadingStatus.finished.rawValue || token == ReadingStatus.dnf.rawValue
    }

    /// Whether a queued body is an Unread or Want to read choice, which the
    /// status falls back to once a read opened after it is deleted.
    static func isAChoice(_ body: Data?) -> Bool {
        guard let token = token(body) else { return false }
        return token == ReadingStatus.unread.rawValue || token == ReadingStatus.wantToRead.rawValue
    }

    /// Whether a queued body is a Reading or Rereading choice.
    static func opensARead(_ body: Data?) -> Bool {
        guard let token = token(body) else { return false }
        return token == ReadingStatus.reading.rawValue || token == ReadingStatus.rereading.rawValue
    }

    private static func token(_ body: Data?) -> String? {
        guard let body,
              let object = (try? JSONSerialization.jsonObject(with: body)) as? [String: Any]
        else { return nil }
        return (object["reading_status"] as? String) ?? (object["status"] as? String)
    }

    /// The ids of the pending choices (oldest first) that `body`, a new
    /// choice, replaces. One that closes a read replaces none, so the read it
    /// closes replays whole, opening choice included; any other replaces those
    /// queued after the last close, which nothing would miss — except that
    /// Reading or Rereading never replaces an Unread or Want to read, which
    /// the status returns to if the read it opens is deleted.
    static func replaced(by pending: [PendingOp], adding body: Data?) -> [Int64] {
        guard !closesARead(body) else { return [] }
        let lastClose = pending.lastIndex { closesARead($0.body) }
        let after = lastClose.map { pending.index(after: $0) } ?? pending.startIndex
        let keepsChoices = opensARead(body)
        return pending[after...].filter { !(keepsChoices && isAChoice($0.body)) }.map(\.id)
    }
}

enum ReadOutbox {
    static let statusPath = "/api/read-status"

    /// Where a delete of `read` goes: by server id, else by the handle the
    /// device opened it with. `nil` for a read neither names, which the server
    /// never recorded either.
    static func deletePath(_ read: ReadingAttempt) -> String? {
        if let id = read.serverID { return "/api/reads/\(id)" }
        guard let handle = read.clientID?.nilIfBlank,
              let escaped = handle.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed)
        else { return nil }
        return "/api/reads/client/\(escaped)"
    }

    /// Where a Reread from the beginning puts a listening position. Not 0: the
    /// server refuses a write under 1 s against a position past ten minutes in
    /// the same file as a player teardown (`is_audio_teardown_zero_write`), and
    /// a reread of a single-file audiobook is exactly that write.
    static let audioStartSeconds: Double = 1.0

    /// What confirming the Reread prompt queues, in order: the status choice,
    /// then — with the box ticked — the start positions, stamped with the
    /// choice's own time.
    static func rereadPlan(
        _ status: SetReadStatus, fromBeginning: Bool, epub: ProgressRecord?, audio: ProgressRecord?,
        firstAudioFileID: Int64?
    ) -> (status: SetReadStatus, positions: [ProgressUpdate]) {
        guard fromBeginning else { return (status, []) }
        let starts = startPositions(
            uuid: status.bookUUID, epub: epub, audio: audio, firstAudioFileID: firstAudioFileID,
            now: status.at ?? Int64(Date().timeIntervalSince1970)
        )
        return (status, starts)
    }

    /// The start positions a Reread from the beginning writes, one per format
    /// the reader has a position in, all stamped `now`. An ebook goes to
    /// percent 0 with no CFI, a PDF or comic to its first page, and audio to
    /// `audioStartSeconds` in the narration it was in (else the first).
    static func startPositions(
        uuid: String, epub: ProgressRecord?, audio: ProgressRecord?,
        firstAudioFileID: Int64?, now: Int64
    ) -> [ProgressUpdate] {
        var writes: [ProgressUpdate] = []
        if let epub {
            let anchor = epub.epubCFI ?? ""
            let cfi: String? = anchor.hasPrefix(PDFPosition.anchorPrefix)
                ? PDFPosition.anchor(page: 0)
                : anchor.hasPrefix("comic-page:") ? ComicPosition.anchor(page: 0) : nil
            writes.append(ProgressUpdate(
                bookUUID: uuid, format: .epub, epubCFI: cfi, progressPercent: 0,
                clientUpdatedAt: now
            ))
        }
        if audio != nil {
            writes.append(ProgressUpdate(
                bookUUID: uuid, format: .audio, audioPositionSeconds: audioStartSeconds,
                clientUpdatedAt: now, bookFileID: audio?.bookFileID ?? firstAudioFileID
            ))
        }
        return writes
    }
}
