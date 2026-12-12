//  ReadRules.swift
//  The server's read-status rules, ported so the replica can show a choice or
//  a delete at once, offline included. `derive` is `db/src/read_status/derive.rs`
//  line for line and is tested against the same table; `predictChoose` and
//  `predictDelete` follow `rules.rs`'s choice table and `delete_read_tx`.
//
//  They are predictions, not the answer: whether a switch-away removes a read
//  or closes it as DNF depends on reading other devices may have added, so the
//  server's answer replaces them once the write lands.

import Foundation

enum ReadRules {
    /// What a prediction changed: the reads, newest first, and the reader's last
    /// Unread / Want to read with when they chose it.
    struct Outcome: Equatable {
        var reads: [ReadingAttempt]
        var chosen: ReadingStatus?
        var chosenAt: Int64?

        var choice: (ReadingStatus, Int64)? {
            guard let chosen, let chosenAt else { return nil }
            return (chosen, chosenAt)
        }
    }

    // MARK: - Derive

    /// The status `reads` and the reader's last `chosen` Unread / Want to read work out to.
    nonisolated static func derive(
        _ reads: [ReadingAttempt], chosen: (ReadingStatus, Int64)?
    ) -> ReadingStatus {
        let hasFinished = reads.contains { $0.outcome == .finished }
        if reads.contains(where: \.isOpen) { return hasFinished ? .rereading : .reading }
        let latest = latestClosed(reads)
        if let choice = chosen {
            // `>=`: choosing Unread closes the open read in the same second, and the choice wins that tie.
            let afterLatest = latest.map { read in read.endedAt.map { choice.1 >= $0 } ?? true } ?? true
            if afterLatest { return choice.0 }
        }
        switch latest?.outcome {
        case .finished: return .finished
        case .some: return .dnf
        case .none: return .unread
        }
    }

    /// The closed read that ended last, an unknown end sorting before every known one.
    nonisolated static func latestClosed(_ reads: [ReadingAttempt]) -> ReadingAttempt? {
        reads.filter { !$0.isOpen }.max { order($0) < order($1) }
    }

    /// `(has an end, end, id)`: a read only this device knows is newer than any the server numbered.
    private nonisolated static func order(_ read: ReadingAttempt) -> (Int, Int64, Int64) {
        (read.endedAt == nil ? 0 : 1, read.endedAt ?? 0, read.serverID ?? Int64.max)
    }

    // MARK: - Choose

    /// The reads and choice after choosing `status` at `now`, a read this choice
    /// records taking `handle` unless a read already carries it.
    nonisolated static func predictChoose(
        _ status: ReadingStatus, reads: [ReadingAttempt], chosen: (ReadingStatus, Int64)?,
        now: Int64, handle: String?
    ) -> Outcome {
        var reads = reads
        let usable = usableHandle(handle, in: reads)
        var outcome = Outcome(reads: reads, chosen: chosen?.0, chosenAt: chosen?.1)
        switch status {
        case .reading, .rereading:
            if !reads.contains(where: \.isOpen) {
                reads.append(ReadingAttempt(
                    clientID: usable, startedAt: now, outcome: .open, origin: "manual",
                    hasReading: false
                ))
            }
            outcome.reads = reads
        case .finished, .dnf:
            closeOrRecord(status == .finished ? .finished : .dnf, &reads, now: now, handle: usable)
            outcome.reads = reads
            // An explicit close overrides a choice that would still win.
            if let choice = chosen, derive(reads, chosen: choice) == choice.0 {
                outcome.chosen = nil
                outcome.chosenAt = nil
            }
        case .unread, .wantToRead:
            if let open = reads.firstIndex(where: \.isOpen) {
                if reads[open].hasReading == false {
                    reads.remove(at: open)
                } else {
                    close(&reads[open], as: .dnf, at: now)
                }
            }
            outcome.reads = reads
            outcome.chosen = status
            outcome.chosenAt = now
        }
        outcome.reads = numbered(outcome.reads)
        return outcome
    }

    /// The Finished and DNF rows: close the open read (Finished first removes
    /// one with no reading in it), else record a closed read unless the latest
    /// already ended that way.
    private nonisolated static func closeOrRecord(
        _ ending: ReadOutcome, _ reads: inout [ReadingAttempt], now: Int64, handle: String?
    ) {
        if let open = reads.firstIndex(where: \.isOpen) {
            if ending == .finished, reads[open].hasReading == false {
                reads.remove(at: open)
            } else {
                close(&reads[open], as: ending, at: now)
                return
            }
        }
        if latestClosed(reads)?.outcome == ending { return }
        reads.append(ReadingAttempt(clientID: handle, endedAt: now, outcome: ending, origin: "manual"))
    }

    private nonisolated static func close(_ read: inout ReadingAttempt, as ending: ReadOutcome, at now: Int64) {
        read.outcome = ending
        // A read never ends before it started.
        read.endedAt = max(now, read.startedAt ?? now)
    }

    /// The handle a new read may carry. One a listed read already carries is
    /// never written onto a second, the read this choice removes included: the
    /// server spends a removed read's handle, and opens a read without one
    /// over a closed read's. Callers move to a fresh handle first
    /// (`needsFreshHandle`), so this drops one only for a direct caller.
    private nonisolated static func usableHandle(_ handle: String?, in reads: [ReadingAttempt]) -> String? {
        handle.flatMap { h in reads.contains { $0.clientID == h } ? nil : h }
    }

    /// Whether `handle` must move on before a write that may record a read: a
    /// listed read carries it, so a read the write records would have no name
    /// for an offline delete. The open read keeps its handle through a write
    /// that leaves it open (`choosing` Reading or Rereading, or `nil` for a
    /// position or a sitting), so that read's positions and sittings name it.
    nonisolated static func needsFreshHandle(
        _ handle: String, reads: [ReadingAttempt], choosing status: ReadingStatus?
    ) -> Bool {
        guard let holder = reads.first(where: { $0.clientID == handle }) else { return false }
        guard holder.isOpen else { return true }
        return status.map { !$0.isOpen } ?? false
    }

    /// Whether an offline delete can name every read in `reads`, by server id or handle.
    nonisolated static func allNameable(_ reads: [ReadingAttempt]) -> Bool {
        reads.allSatisfy { ReadOutbox.deletePath($0) != nil }
    }

    // MARK: - Activity

    /// The reads after a saved position moved at `now`: an Unread or Want to
    /// read book opens a read, as the server's position rule does. A DNF or
    /// finished book opens one only on real reading, which this device can't
    /// judge from a position alone, so it predicts nothing there. `forward`
    /// marks the open read as read in.
    nonisolated static func predictActivity(
        status: ReadingStatus, reads: [ReadingAttempt], chosen: (ReadingStatus, Int64)?,
        moved: Bool, forward: Bool, now: Int64, handle: String?
    ) -> [ReadingAttempt]? {
        if let open = reads.firstIndex(where: \.isOpen) {
            guard forward, reads[open].hasReading == false else { return nil }
            var reads = reads
            reads[open].hasReading = true
            return reads
        }
        guard moved, status == .unread || status == .wantToRead,
              now > (chosen?.1 ?? 0)
        else { return nil }
        let usable = usableHandle(handle, in: reads)
        var reads = reads
        reads.append(ReadingAttempt(
            clientID: usable, startedAt: now, outcome: .open, origin: "ios", hasReading: forward
        ))
        return numbered(reads)
    }

    // MARK: - Delete

    /// The reads after deleting `read`; the choice is untouched and the status
    /// re-derives from what is left.
    nonisolated static func predictDelete(_ read: ReadingAttempt, reads: [ReadingAttempt]) -> [ReadingAttempt] {
        numbered(reads.filter { $0.id != read.id })
    }

    /// The server's reads, keeping this device's knowledge that a read it
    /// opened has no reading in it yet: the server doesn't say, and without
    /// it the next switch-away would predict a DNF where the server removes.
    /// A read holding a minute of sittings has reading in it whatever was known.
    nonisolated static func carryingFlags(
        _ fresh: [ReadingAttempt], from held: [ReadingAttempt]
    ) -> [ReadingAttempt] {
        fresh.map { read in
            guard read.isOpen, read.seconds < 60,
                  let local = held.first(where: { same($0, read) }), local.hasReading == false
            else { return read }
            var read = read
            read.hasReading = false
            return read
        }
    }

    private nonisolated static func same(_ lhs: ReadingAttempt, _ rhs: ReadingAttempt) -> Bool {
        if let l = lhs.serverID, let r = rhs.serverID { return l == r }
        if let l = lhs.clientID, let r = rhs.clientID { return l == r }
        return false
    }

    // MARK: - Summary

    /// Number reads oldest first by start (else end), and list them newest first.
    nonisolated static func numbered(_ reads: [ReadingAttempt]) -> [ReadingAttempt] {
        let oldestFirst = reads.enumerated().sorted { lhs, rhs in
            let l = lhs.element, r = rhs.element
            let lk = l.startedAt ?? l.endedAt ?? Int64.max
            let rk = r.startedAt ?? r.endedAt ?? Int64.max
            if lk != rk { return lk < rk }
            return (l.serverID ?? Int64.max, lhs.offset) < (r.serverID ?? Int64.max, rhs.offset)
        }
        var numbered = oldestFirst.map(\.element)
        for index in numbered.indices { numbered[index].number = Int64(index + 1) }
        return numbered.reversed()
    }

    /// The summary record `reads` and the choice work out to, as the server's
    /// `rewrite_summary_tx` writes it. `prior` lends the fields a prediction
    /// can't know.
    nonisolated static func record(
        uuid: String, outcome: Outcome, prior: ReadStatusRecord?, now: Int64
    ) -> ReadStatusRecord {
        let reads = outcome.reads
        let status = derive(reads, chosen: outcome.choice)
        let latestEnd = { (ending: ReadOutcome) in
            latestClosed(reads.filter { $0.outcome == ending })?.endedAt
        }
        return ReadStatusRecord(
            bookUUID: uuid,
            status: status.legacy,
            readingStatus: status,
            updatedAt: prior?.effective == status ? (prior?.updatedAt ?? now) : now,
            finishedAt: status == .finished ? latestEnd(.finished) : nil,
            startedAt: status.isOpen ? reads.first(where: \.isOpen)?.startedAt : nil,
            stoppedAt: status == .dnf ? latestEnd(.dnf) : nil,
            readCount: Int64(reads.count),
            hasFinishedRead: reads.contains { $0.outcome == .finished },
            chosen: outcome.chosen,
            chosenAt: outcome.chosenAt
        )
    }

    /// Reads standing in for a book whose list this device never fetched,
    /// built from what its summary record says, so a prediction still knows
    /// whether the book was finished or has a read open.
    nonisolated static func synthesized(from record: ReadStatusRecord) -> [ReadingAttempt] {
        var reads: [ReadingAttempt] = []
        if record.finishedBefore {
            reads.append(ReadingAttempt(
                endedAt: record.finishedAt ?? record.startedAt.map { $0 - 1 }, outcome: .finished
            ))
        }
        switch record.effective {
        case .reading, .rereading:
            reads.append(ReadingAttempt(startedAt: record.startedAt, outcome: .open))
        case .dnf:
            reads.append(ReadingAttempt(endedAt: record.stoppedAt ?? record.updatedAt, outcome: .dnf))
        case .finished, .unread, .wantToRead:
            break
        }
        return numbered(reads)
    }
}
