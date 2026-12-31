//  UserDataService+Reads.swift
//  Read status and reads: the book's status, its list of reads and each read's
//  sittings, replica first; and the writes that change them — a status choice,
//  deleting a read, and a Reread — each predicted into the replica at once by
//  `ReadRules`, queued through the outbox, and replaced by the server's answer
//  once it lands, as a journal entry is.

import Foundation

extension UserDataService {

    // MARK: - Reads

    /// A book's read state, replica first.
    ///
    /// `null` — no row — is an answer, not a failure: it says nobody has
    /// marked this book, which is `unread`. Decoding the record non-optionally
    /// made the two fail alike, so an unmarked book could never reach the
    /// replica however often it was read online. That is what left the readers
    /// with nothing to decide against offline (#2289).
    static func readStatus(
        uuid: String
    ) -> AsyncThrowingStream<CacheRead<ReadStatusRecord>, Error> {
        Cache.live(CacheKey.readStatus(uuid)) { try await fetchReadStatus(uuid: uuid) }
    }

    /// The server's status for a book, unmarked when it holds none.
    static func fetchReadStatus(uuid: String) async throws -> ReadStatusRecord {
        let record: ReadStatusRecord? = try await APIClient.shared.get("/api/read-status/\(uuid)")
        return record ?? .unmarked(uuid: uuid)
    }

    /// Your reads of a book, newest first, replica first. Guarded: a delete or
    /// a choice predicts this list, and an answer fetched before it would put
    /// the old list back.
    static func reads(uuid: String) -> AsyncThrowingStream<CacheRead<[ReadingAttempt]>, Error> {
        Cache.live(CacheKey.reads(uuid), guardsWrites: true) { try await fetchReads(uuid: uuid) }
    }

    /// The server's reads, carrying over what this device knows about reads it
    /// opened itself (`ReadRules.carryingFlags`). A handle the list shows on a
    /// closed read — one another device finished — moves on here.
    static func fetchReads(uuid: String) async throws -> [ReadingAttempt] {
        let fresh: [ReadingAttempt] = try await APIClient.shared.get("/api/read-status/\(uuid)/reads")
        let held: [ReadingAttempt]? = await Cache.cachedOnly(CacheKey.reads(uuid))
        _ = await writeHandle(uuid: uuid, reads: fresh, choosing: nil)
        return ReadRules.carryingFlags(fresh, from: held ?? [])
    }

    /// One read's sittings, newest first, replica first. Offline with nothing
    /// cached it fails, which the log shows as such.
    static func readSessions(readID: Int64) -> AsyncThrowingStream<CacheRead<[SessionLogEntry]>, Error> {
        Cache.live(CacheKey.readSessions(readID)) {
            try await APIClient.shared.get("/api/reads/\(readID)/sessions")
        }
    }

    /// The stored status the readers' auto transitions decide against.
    ///
    /// The replica answers when a queued write makes it the newest truth, and
    /// again when the server can't be asked; otherwise the server does. `nil`
    /// here means nothing is known, and the caller must stay inert — acting on
    /// a guess could downgrade an unfetched `finished`.
    static func storedReadStatus(uuid: String) async -> ReadingStatus? {
        let key = CacheKey.readStatus(uuid)
        let cached: ReadStatusRecord? = await Cache.cachedOnly(key)
        // Same guard as `Cache.live`'s revalidation: with a write queued for
        // this book, the server's answer predates the replica.
        if await Cache.isBlocked(key), let cached { return cached.effective }
        do {
            return try await fetchReadStatus(uuid: uuid).effective
        } catch {
            return cached?.effective
        }
    }

    // MARK: - Writes

    /// Choose `status` for a book, at the moment the reader acted: predicted
    /// into the replica, then queued and pushed. Answers the predicted record.
    @discardableResult
    static func setReadStatus(
        uuid: String, status: ReadingStatus, at moment: Date = Date()
    ) async -> ReadStatusRecord {
        let choice = await chooseLocally(uuid: uuid, status: status, at: moment)
        await sendReadStatus(choice.body)
        return choice.record
    }

    /// The replica half of a choice. The replica shows the predicted status and
    /// reads at once, offline included, and the book's handle moves on once the
    /// read it named has closed. Answers the record and the body to send: the
    /// choice, its time and the handle, so a replay hours later keeps both.
    static func chooseLocally(
        uuid: String, status: ReadingStatus, at moment: Date = Date()
    ) async -> (record: ReadStatusRecord, body: SetReadStatus) {
        let now = Int64(moment.timeIntervalSince1970)
        let state = await replicaState(uuid)
        let handle = await writeHandle(uuid: uuid, reads: state.reads, choosing: status)
        let outcome = ReadRules.predictChoose(
            status, reads: state.reads, chosen: state.record.chosenChoice, now: now, handle: handle
        )
        let record = await storePrediction(uuid, outcome: outcome, state: state, now: now)
        if !record.effective.isOpen { await ReadHandleStore.rotate(uuid) }
        let body = SetReadStatus(bookUUID: uuid, readingStatus: status, readClientID: handle, at: now)
        return (record, body)
    }

    /// The outbox half of a choice. Once it lands the sweep puts the server's
    /// answer in place of the prediction (`SyncEngine.applyResponse`).
    static func sendReadStatus(_ body: SetReadStatus) async {
        await SyncEngine.shared.writeReadStatus(
            kind: OpKind.readStatus(body.bookUUID), path: ReadOutbox.statusPath, body: body
        )
    }

    /// The book's handle for a write that may record a read, moved on first
    /// when one of `reads` already carries it (`ReadRules.needsFreshHandle`).
    static func writeHandle(
        uuid: String, reads: [ReadingAttempt]?, choosing status: ReadingStatus?
    ) async -> String {
        let handle = await ReadHandleStore.current(uuid)
        guard let reads, ReadRules.needsFreshHandle(handle, reads: reads, choosing: status) else {
            return handle
        }
        await ReadHandleStore.rotate(uuid)
        return await ReadHandleStore.current(uuid)
    }

    /// The handle a position or sitting for the book carries.
    static func activityHandle(uuid: String) async -> String {
        let held: [ReadingAttempt]? = await Cache.cachedOnly(CacheKey.reads(uuid))
        return await writeHandle(uuid: uuid, reads: held, choosing: nil)
    }

    /// Delete one read: predicted, then queued and pushed. `nil`, and nothing
    /// changed, for a read neither id nor handle names.
    @discardableResult
    static func deleteRead(_ read: ReadingAttempt, uuid: String) async -> ReadStatusRecord? {
        guard let delete = await deleteReadLocally(read, uuid: uuid) else { return nil }
        await sendDelete(path: delete.path, uuid: uuid)
        return delete.record
    }

    /// The replica half of a delete: the read leaves at once and the status
    /// re-derives from what is left. A handle the deleted read carried, or one
    /// waiting for the open read, moves on. Answers the record and the path the
    /// delete goes to; `nil`, with the read left in place, when nothing names
    /// it, so a delete is never shown that the server would never hear.
    static func deleteReadLocally(
        _ read: ReadingAttempt, uuid: String
    ) async -> (record: ReadStatusRecord, path: String)? {
        guard let path = ReadOutbox.deletePath(read) else { return nil }
        let now = Int64(Date().timeIntervalSince1970)
        let state = await replicaState(uuid)
        let outcome = ReadRules.Outcome(
            reads: ReadRules.predictDelete(read, reads: state.reads),
            chosen: state.record.chosen, chosenAt: state.record.chosenAt
        )
        let record = await storePrediction(uuid, outcome: outcome, state: state, now: now)
        let handle = await ReadHandleStore.current(uuid)
        if read.isOpen || read.clientID == handle { await ReadHandleStore.rotate(uuid) }
        return (record, path)
    }

    /// The outbox half of a delete, by id or handle, never coalesced. Once it
    /// lands the sweep puts the server's answer in place of the prediction.
    static func sendDelete(path: String, uuid: String) async {
        await SyncEngine.shared.write(
            kind: OpKind.read(uuid), path: path, method: "DELETE", body: nil, coalesce: false
        )
    }

    /// Start a reread: the status write, then — from the beginning — one start
    /// position per format the reader has a place in. Two ordinary writes the
    /// outbox carries, so it works offline; either landing first ends the same.
    @discardableResult
    static func reread(
        uuid: String, fromBeginning: Bool, epub: ProgressRecord?, audio: ProgressRecord?,
        firstAudioFileID: Int64?
    ) async -> ReadStatusRecord {
        let choice = await chooseLocally(uuid: uuid, status: .rereading)
        await queueReread(
            choice.body, fromBeginning: fromBeginning, epub: epub, audio: audio,
            firstAudioFileID: firstAudioFileID
        )
        await pushReread(uuid)
        return choice.record
    }

    /// Queue a reread's writes without pushing them: the status, then the
    /// start positions, which land in the replica here so a reader opened next
    /// starts there.
    static func queueReread(
        _ body: SetReadStatus, fromBeginning: Bool, epub: ProgressRecord?, audio: ProgressRecord?,
        firstAudioFileID: Int64?
    ) async {
        let plan = ReadOutbox.rereadPlan(
            body, fromBeginning: fromBeginning, epub: epub, audio: audio,
            firstAudioFileID: firstAudioFileID
        )
        await SyncEngine.shared.enqueueReadStatus(plan.status)
        for start in plan.positions { await saveProgress(start, push: false) }
    }

    /// Push a queued reread and take the server's answer once it has landed.
    static func pushReread(_ uuid: String) async {
        await SyncEngine.shared.drain()
        await refreshReadState(uuid)
    }

    // MARK: - Activity

    /// What a saved position says about the book's reads: a move on an Unread
    /// or Want to read book opens one, as the server's position rule does, and
    /// a forward move marks the open read as read in. Only against a status this
    /// device already holds — with none there is nothing to predict from.
    static func noteActivity(uuid: String, moved: Bool, forward: Bool, at now: Int64) async {
        guard moved || forward,
              let record: ReadStatusRecord = await Cache.cachedOnly(CacheKey.readStatus(uuid))
        else { return }
        let held: [ReadingAttempt]? = await Cache.cachedOnly(CacheKey.reads(uuid))
        let base = held ?? ReadRules.synthesized(from: record)
        let handle = await writeHandle(uuid: uuid, reads: held, choosing: nil)
        guard let reads = ReadRules.predictActivity(
            status: record.effective, reads: base, chosen: record.chosenChoice,
            moved: moved, forward: forward, now: now, handle: handle
        ) else { return }
        let state = ReplicaState(record: record, reads: base, readsKnown: held != nil)
        let outcome = ReadRules.Outcome(reads: reads, chosen: record.chosen, chosenAt: record.chosenAt)
        await storePrediction(uuid, outcome: outcome, state: state, now: now)
    }

    /// Whether a position moved, and moved forward, against the one held before it.
    static func positionMove(from held: ProgressRecord?, to update: ProgressUpdate) -> (moved: Bool, forward: Bool) {
        guard let held else {
            let started = (update.progressPercent ?? 0) > 0 || (update.audioPositionSeconds ?? 0) > 0
            return (update.epubCFI != nil || started, started)
        }
        let moved = held.epubCFI != update.epubCFI
            || held.progressPercent != update.progressPercent
            || held.audioPositionSeconds != update.audioPositionSeconds
            || held.bookFileID != update.bookFileID
        var forward = false
        if let new = update.progressPercent, new > (held.progressPercent ?? 0) { forward = true }
        if let new = update.audioPositionSeconds, held.bookFileID == update.bookFileID,
           new > (held.audioPositionSeconds ?? 0) + 1
        {
            forward = true
        }
        return (moved, forward)
    }

    /// Mark the open reads of the books these reports cover as read in, for a
    /// sitting the reading log would show (a minute or more).
    static func noteSessions(_ reports: [SessionReport]) async {
        var seconds: [String: Int64] = [:]
        for report in reports { seconds[report.bookUUID, default: 0] += report.endedAt - report.startedAt }
        for (uuid, total) in seconds where total >= 60 {
            await noteActivity(uuid: uuid, moved: false, forward: true, at: Int64(Date().timeIntervalSince1970))
        }
    }

    // MARK: - Replica

    /// A book's status and reads as the replica holds them, with stand-in reads
    /// when the list was never fetched.
    struct ReplicaState {
        var record: ReadStatusRecord
        var reads: [ReadingAttempt]
        var readsKnown: Bool
    }

    static func replicaState(_ uuid: String) async -> ReplicaState {
        let record: ReadStatusRecord =
            await Cache.cachedOnly(CacheKey.readStatus(uuid)) ?? .unmarked(uuid: uuid)
        let held: [ReadingAttempt]? = await Cache.cachedOnly(CacheKey.reads(uuid))
        return ReplicaState(
            record: record, reads: held ?? ReadRules.synthesized(from: record), readsKnown: held != nil
        )
    }

    /// Write a prediction into the replica — the record, the reads when the
    /// list was known, and the Continue rails — and answer the record.
    @discardableResult
    static func storePrediction(
        _ uuid: String, outcome: ReadRules.Outcome, state: ReplicaState, now: Int64
    ) async -> ReadStatusRecord {
        var record = ReadRules.record(uuid: uuid, outcome: outcome, prior: state.record, now: now)
        if !state.readsKnown {
            // Stand-in reads undercount; move the known count by what changed.
            let delta = Int64(outcome.reads.count - state.reads.count)
            record.readCount = max(0, (state.record.readCount ?? 0) + delta)
        } else {
            await Cache.write(CacheKey.reads(uuid), outcome.reads)
        }
        await Cache.write(CacheKey.readStatus(uuid), record)
        for key in [CacheKey.recentProgress, CacheKey.recentAudio] {
            // Written only when a card goes, so a choice for a book off the rail leaves the rail be.
            guard let points: [ResumePoint] = await Cache.cachedOnly(key) else { continue }
            let kept = resumePoints(points, marking: uuid, as: record.effective)
            if kept.count != points.count { await Cache.write(key, kept) }
        }
        return record
    }

    /// The Continue rail after marking `uuid`: the server's rail keeps only
    /// books being read or reread, so the replica drops every card for any other.
    static func resumePoints(
        _ points: [ResumePoint], marking uuid: String, as status: ReadingStatus
    ) -> [ResumePoint] {
        guard !status.isOpen else { return points }
        return points.filter { $0.record.bookUUID != uuid && $0.book.uuid != uuid }
    }

    /// Replace the prediction with the server's status and reads, each only
    /// if no write for it is queued before the request or after it, and tell
    /// a book page showing them to re-read the replica.
    static func refreshReadState(_ uuid: String) async {
        var adopted = false
        let statusKey = CacheKey.readStatus(uuid)
        if await canAdopt(statusKey),
           let fresh = try? await fetchReadStatus(uuid: uuid),
           await canAdopt(statusKey)
        {
            await Cache.write(statusKey, fresh)
            adopted = true
        }
        let readsKey = CacheKey.reads(uuid)
        if await canAdopt(readsKey),
           let fresh = try? await fetchReads(uuid: uuid),
           await canAdopt(readsKey)
        {
            await Cache.write(readsKey, fresh)
            adopted = true
        }
        guard adopted else { return }
        await MainActor.run { ReplicaInvalidations.shared.note(keys: [statusKey]) }
    }

    private static func canAdopt(_ key: String) async -> Bool {
        !OutboxScope.isBlocked(key, by: await OfflineStore.shared.pendingKinds())
    }
}
