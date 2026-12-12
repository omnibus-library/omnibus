//  ReadOutboxTests.swift
//  How read-status writes queue offline: closing choices kept in order, the
//  rest coalesced; deletes never coalesced and named by id or handle; the read
//  handle on every write, rotated after a delete; and the keys each kind holds
//  off revalidating.

import Foundation
import Testing

@testable import omnibus

@Suite("Read outbox")
struct ReadOutboxTests {
    private let uuid = "book-1"

    private func body(_ status: ReadingStatus, at: Int64) throws -> Data {
        try JSONEncoder().encode(SetReadStatus(bookUUID: uuid, readingStatus: status, readClientID: "h", at: at))
    }

    private func queuedStatuses(_ store: OfflineStore) async -> [String] {
        await store.listOps().compactMap { op in
            guard let body = op.body,
                  let object = (try? JSONSerialization.jsonObject(with: body)) as? [String: Any]
            else { return nil }
            return object["reading_status"] as? String
        }
    }

    @Test("Finished then Unread offline queues both, in order")
    func finishedThenUnreadOfflineKeepsBothOps() async throws {
        let (store, file) = await scratchStore(filePrefix: "read-outbox")
        defer { try? FileManager.default.removeItem(atPath: file) }
        let kind = OpKind.readStatus(uuid)
        await store.enqueueReadStatus(kind: kind, path: ReadOutbox.statusPath, body: try body(.finished, at: 1))
        await store.enqueueReadStatus(kind: kind, path: ReadOutbox.statusPath, body: try body(.unread, at: 2))
        #expect(await queuedStatuses(store) == ["finished", "unread"])
    }

    @Test("Reading then Unread offline coalesces to the last choice")
    func readingThenUnreadOfflineCoalesces() async throws {
        let (store, file) = await scratchStore(filePrefix: "read-outbox")
        defer { try? FileManager.default.removeItem(atPath: file) }
        let kind = OpKind.readStatus(uuid)
        await store.enqueueReadStatus(kind: kind, path: ReadOutbox.statusPath, body: try body(.reading, at: 1))
        await store.enqueueReadStatus(kind: kind, path: ReadOutbox.statusPath, body: try body(.unread, at: 2))
        #expect(await queuedStatuses(store) == ["unread"])
    }

    @Test("choices before a queued finish stay, so the read it closes replays whole")
    func choicesBeforeAFinishStay() async throws {
        let (store, file) = await scratchStore(filePrefix: "read-outbox")
        defer { try? FileManager.default.removeItem(atPath: file) }
        let kind = OpKind.readStatus(uuid)
        for (status, at) in [(ReadingStatus.reading, 1), (.finished, 2), (.unread, 3), (.wantToRead, 4)] {
            await store.enqueueReadStatus(
                kind: kind, path: ReadOutbox.statusPath, body: try body(status, at: Int64(at))
            )
        }
        #expect(await queuedStatuses(store) == ["reading", "finished", "want_to_read"])
    }

    @Test("Reading never replaces a queued Want to read, so deleting the read leaves Want to read")
    func readingNeverReplacesAQueuedWantToRead() async throws {
        let (store, file) = await scratchStore(filePrefix: "read-outbox")
        defer { try? FileManager.default.removeItem(atPath: file) }
        let kind = OpKind.readStatus(uuid)
        for (status, at) in [(ReadingStatus.wantToRead, 1), (.reading, 2), (.rereading, 3)] {
            await store.enqueueReadStatus(
                kind: kind, path: ReadOutbox.statusPath, body: try body(status, at: Int64(at))
            )
        }
        #expect(await queuedStatuses(store) == ["want_to_read", "rereading"])
        // The replica agrees: with the read gone the choice shows again.
        let opened = ReadRules.predictChoose(.reading, reads: [], chosen: (.wantToRead, 1), now: 2, handle: "h")
        let left = ReadRules.predictDelete(opened.reads[0], reads: opened.reads)
        #expect(ReadRules.derive(left, chosen: opened.choice) == .wantToRead)
        // A later Unread or Want to read still replaces every choice before it.
        await store.enqueueReadStatus(kind: kind, path: ReadOutbox.statusPath, body: try body(.unread, at: 4))
        #expect(await queuedStatuses(store) == ["unread"])
    }

    @Test("a body queued before the upgrade counts as closing by its legacy status")
    func legacyFinishCountsAsClosing() {
        #expect(ReadStatusQueue.closesARead(Data(#"{"book_uuid":"b","status":"finished"}"#.utf8)))
        #expect(!ReadStatusQueue.closesARead(Data(#"{"book_uuid":"b","status":"reading"}"#.utf8)))
        #expect(ReadStatusQueue.closesARead(Data(#"{"status":"reading","reading_status":"dnf"}"#.utf8)))
    }

    @Test("two deletes queue as two ops")
    func deleteKindIsNotCoalesced() async {
        let (store, file) = await scratchStore(filePrefix: "read-outbox")
        defer { try? FileManager.default.removeItem(atPath: file) }
        for path in ["/api/reads/1", "/api/reads/2"] {
            await store.enqueue(kind: OpKind.read(uuid), path: path, method: "DELETE", body: nil, coalesce: false)
        }
        #expect(await store.listOps().map(\.path) == ["/api/reads/1", "/api/reads/2"])
    }

    @Test("a read the server hasn't numbered is deleted by its handle")
    func deleteNamesAnUnsyncedReadByHandle() {
        #expect(ReadOutbox.deletePath(ReadingAttempt(clientID: "abc", outcome: .open)) == "/api/reads/client/abc")
        #expect(ReadOutbox.deletePath(ReadingAttempt(serverID: 7, clientID: "abc", outcome: .open)) == "/api/reads/7")
        #expect(ReadOutbox.deletePath(ReadingAttempt(outcome: .finished)) == nil)
    }

    @Test("the handle rides on status, position and session bodies")
    func handleRidesOnStatusPositionAndSessionWrites() async throws {
        let (store, file) = await scratchStore(filePrefix: "read-outbox")
        defer { try? FileManager.default.removeItem(atPath: file) }
        let handle = await ReadHandleStore.current(uuid, in: store)
        #expect(await ReadHandleStore.current(uuid, in: store) == handle)

        var position = ProgressUpdate(bookUUID: uuid, format: .epub, progressPercent: 4)
        position.readClientID = handle
        var session = SessionReport(bookUUID: uuid, format: .epub, startedAt: 1, endedAt: 2, progressUnits: 0)
        session.readClientID = handle
        let status = SetReadStatus(bookUUID: uuid, readingStatus: .reading, readClientID: handle)
        for encoded in [
            try JSONEncoder().encode(position), try JSONEncoder().encode(session),
            try JSONEncoder().encode(status),
        ] {
            let object = try #require(JSONSerialization.jsonObject(with: encoded) as? [String: Any])
            #expect(object["read_client_id"] as? String == handle)
        }
    }

    @Test("the handle moves on after a local delete, and an account switch wipes it")
    func handleRotatesAfterALocalDelete() async {
        let (store, file) = await scratchStore(filePrefix: "read-outbox")
        defer { try? FileManager.default.removeItem(atPath: file) }
        let first = await ReadHandleStore.current(uuid, in: store)
        await ReadHandleStore.rotate(uuid, in: store)
        let second = await ReadHandleStore.current(uuid, in: store)
        #expect(first != second)
        #expect(OfflineStore.isUserScoped(ReadHandleStore.key(uuid)))
    }

    @Test("a delete holds off only the keys it moves")
    func readKindBlocksOnlyItsDeclaredKeys() {
        let kinds: Set<String> = [OpKind.read(uuid)]
        for key in [
            CacheKey.readStatus(uuid), CacheKey.reads(uuid), CacheKey.recentProgress,
            CacheKey.recentAudio, CacheKey.stats(.year),
        ] {
            #expect(OutboxScope.isBlocked(key, by: kinds), "\(key)")
        }
        for key in [
            CacheKey.highlights(uuid), CacheKey.reads("other"), CacheKey.readStatus("other"),
            CacheKey.shelves, CacheKey.library,
        ] {
            #expect(!OutboxScope.isBlocked(key, by: kinds), "\(key)")
        }
    }

    @Test("status, position and session writes hold off the reads key too")
    func otherKindsDeclareTheReadsKey() {
        #expect(OutboxScope.isBlocked(CacheKey.reads(uuid), by: [OpKind.readStatus(uuid)]))
        #expect(OutboxScope.isBlocked(CacheKey.reads(uuid), by: [OpKind.progress(uuid, .epub)]))
        #expect(OutboxScope.isBlocked(CacheKey.reads(uuid), by: [OpKind.session]))
        #expect(!OutboxScope.isBlocked(CacheKey.reads("other"), by: [OpKind.progress(uuid, .audio)]))
    }

    @Test("a status write holds off a status-filtered library page, and only that one")
    func statusWriteBlocksStatusFilteredPages() {
        var filter = LibraryFilter()
        filter.clauses = [FilterClause(field: .status, mode: .include, values: ["dnf"])]
        let filtered = CacheKey.libraryPage(
            LibraryService.pageSignature(sort: .title, direction: .asc, filter: filter)
        )
        #expect(OutboxScope.isBlocked(filtered, by: [OpKind.readStatus(uuid)]))
        #expect(!OutboxScope.isBlocked(CacheKey.libraryPage("title.asc."), by: [OpKind.readStatus(uuid)]))
        #expect(OfflineStore.isUserScoped(filtered))
    }
}

@Suite("Reread")
struct RereadTests {
    private let uuid = "book-1"

    private func record(_ format: ProgressFormat, cfi: String? = nil, file: Int64? = nil) -> ProgressRecord {
        ProgressRecord(
            bookUUID: uuid, format: format, epubCFI: cfi, audioPositionSeconds: format == .audio ? 900 : nil,
            progressPercent: 100, updatedAt: 1, bookFileID: file
        )
    }

    @Test("with the box ticked, the status goes first and a start position for each format follows")
    func rereadWithTheBoxTickedQueuesStatusThenStartPositions() {
        let status = SetReadStatus(bookUUID: uuid, readingStatus: .rereading, readClientID: "h", at: 50)
        let plan = ReadOutbox.rereadPlan(
            status, fromBeginning: true, epub: record(.epub, cfi: "epubcfi(/6/8!/4)"),
            audio: record(.audio, file: 3), firstAudioFileID: 9
        )
        #expect(plan.status.readingStatus == .rereading)
        #expect(plan.positions.map(\.format) == [.epub, .audio])
        #expect(plan.positions[0].progressPercent == 0)
        #expect(plan.positions[0].epubCFI == nil)
        #expect(plan.positions[1].audioPositionSeconds == ReadOutbox.audioStartSeconds)
        #expect(plan.positions[1].bookFileID == 3)
        #expect(plan.positions.allSatisfy { $0.clientUpdatedAt == 50 })
    }

    @Test("unticked, only the status is queued")
    func rereadUntickedQueuesOnlyTheStatus() {
        let status = SetReadStatus(bookUUID: uuid, readingStatus: .rereading)
        let plan = ReadOutbox.rereadPlan(
            status, fromBeginning: false, epub: record(.epub), audio: nil, firstAudioFileID: nil
        )
        #expect(plan.positions.isEmpty)
    }

    @Test("a PDF or comic goes back to its first page; audio with no file takes the first")
    func startPositionsPerFormat() {
        let pdf = ReadOutbox.startPositions(
            uuid: uuid, epub: record(.epub, cfi: "pdf-page:40"), audio: nil, firstAudioFileID: nil, now: 1
        )
        #expect(pdf.first?.epubCFI == "pdf-page:0")
        let comic = ReadOutbox.startPositions(
            uuid: uuid, epub: record(.epub, cfi: "comic-page:12"), audio: record(.audio), firstAudioFileID: 9,
            now: 1
        )
        #expect(comic.first?.epubCFI == "comic-page:0")
        #expect(comic.last?.bookFileID == 9)
    }

    @Test("offline, the replica shows Rereading at once")
    func rereadOfflineShowsRereadingAtOnce() {
        let finished = ReadingAttempt(serverID: 1, endedAt: 10, outcome: .finished)
        let outcome = ReadRules.predictChoose(.rereading, reads: [finished], chosen: nil, now: 20, handle: "h")
        let record = ReadRules.record(uuid: uuid, outcome: outcome, prior: nil, now: 20)
        #expect(record.effective == .rereading)
        #expect(record.status == .reading)
        #expect(record.startedAt == 20)
        #expect(record.readCount == 2)
    }

    @Test("the menu lists Rereading only once a read finished")
    func menuHidesRereadingWithoutAFinishedRead() {
        #expect(!BookDetailModel.menuStatuses(hasFinishedRead: false).contains(.rereading))
        #expect(BookDetailModel.menuStatuses(hasFinishedRead: true) == ReadingStatus.allCases)
    }

    @Test("Reading or Rereading on a finished book asks first; nothing else does")
    func pickingReadingOnAFinishedBookAsksFirst() {
        #expect(BookDetailModel.picksAskFirst(.reading, current: .finished))
        #expect(BookDetailModel.picksAskFirst(.rereading, current: .finished))
        #expect(!BookDetailModel.picksAskFirst(.dnf, current: .finished))
        #expect(!BookDetailModel.picksAskFirst(.reading, current: .dnf))
    }
}

@Suite("Reading log")
struct ReadingLogModelTests {
    private let us = Locale(identifier: "en_US")

    private func reads() -> [ReadingAttempt] {
        ReadRules.numbered([
            ReadingAttempt(serverID: 1, startedAt: 1_709_467_200, endedAt: 1_713_441_600, outcome: .finished, seconds: 42_120),
            ReadingAttempt(
                serverID: 2, startedAt: 1_749_470_400, endedAt: 1_751_457_600, outcome: .dnf,
                furthestPercent: 34, seconds: 11_100
            ),
            ReadingAttempt(serverID: 3, startedAt: 1_764_590_400, outcome: .open, seconds: 15_120),
        ])
    }

    @Test("the log opens on the newest read")
    func opensOnTheNewestRead() {
        let list = reads()
        #expect(ReadingLogText.picked(nil, in: list)?.serverID == 3)
        #expect(ReadingLogText.picked(list[2].id, in: list)?.serverID == 1)
        // A picked read that was deleted falls back to the newest.
        #expect(ReadingLogText.picked("id:99", in: list)?.serverID == 3)
    }

    @Test("captions say how each read ended, its dates and its time")
    func captions() {
        let list = reads()
        #expect(list.map(ReadingLogText.title) == ["Read 3", "Read 2", "Read 1"])
        #expect(list.map(ReadingLogText.outcome) == ["Reading now", "Stopped at 34%", "Finished"])
        #expect(ReadingLogText.end(list[0]) == nil)
        #expect(ReadingLogText.time(list[1]) == "3 h 05 m")
        #expect(ReadingLogText.start(ReadingAttempt(outcome: .finished)) == "Unknown")
        #expect(ReadingLogText.head(list[0], sessions: 9) == "Read 03 · 9 sessions")
        #expect(ReadingLogText.head(list[0], sessions: 0) == "Read 03 · 0 sessions")
        #expect(ReadingLogText.spoken(list[1], locale: us).hasPrefix("Read 2, stopped at 34%, "))
    }

    @Test("a read only this device knows shows neither a session count nor No sessions")
    func anUnsyncedReadShowsNoCountOrEmptyNote() {
        let local = ReadingAttempt(clientID: "h", number: 2, startedAt: 10, outcome: .open)
        #expect(ReadingLogText.head(local, sessions: 0) == "Read 02")
        #expect(!ReadingLogText.saysNoSessions(local, sessions: []))
        let synced = ReadingAttempt(serverID: 4, number: 2, startedAt: 10, outcome: .open)
        #expect(ReadingLogText.saysNoSessions(synced, sessions: []))
        #expect(!ReadingLogText.saysNoSessions(synced, sessions: nil))
    }

    @Test("session times are a 24-hour clock whatever the locale")
    func sessionTimesUseA24HourClock() throws {
        let utc = try #require(TimeZone(identifier: "UTC"))
        // 2026-03-04 17:05 and 09:03 UTC.
        #expect(ReadingLogText.sessionTime(unix: 1_772_643_900, timeZone: utc) == "17:05")
        #expect(ReadingLogText.sessionTime(unix: 1_772_614_980, timeZone: utc) == "09:03")
    }

    @Test("numbers close up after a delete")
    func numbersCloseUpAfterADelete() {
        let list = reads()
        let left = ReadRules.predictDelete(list[1], reads: list)
        #expect(left.map(ReadingLogText.title) == ["Read 2", "Read 1"])
    }

    @Test("only a finished read warns that its finish leaves the stats")
    func deleteWarnsAboutStatsOnlyForAFinishedRead() {
        let list = reads()
        #expect(ReadingLogText.deleteMessage(list[2]) == "Its finish comes out of your stats. Your reading time stays.")
        #expect(ReadingLogText.deleteMessage(list[1]) == nil)
        #expect(ReadingLogText.deleteMessage(list[0]) == nil)
    }

    @Test("deleting the open reread predicts Finished")
    func deletingTheOpenRereadPredictsFinished() {
        let list = reads()
        let left = ReadRules.predictDelete(list[0], reads: list)
        // The DNF read ended after the finish, so the latest close is the DNF.
        #expect(ReadRules.derive(left, chosen: nil) == .dnf)
        let finishedOnly = ReadRules.predictDelete(list[0], reads: [list[0], list[2]])
        #expect(ReadRules.derive(finishedOnly, chosen: nil) == .finished)
    }

    @Test("the server's answer replaces the prediction once it syncs")
    func serverAnswerReplacesThePredictionAfterSync() {
        // Offline: Reading on an unread book, then delete it. The replica has no read.
        let opened = ReadRules.predictChoose(.reading, reads: [], chosen: nil, now: 10, handle: "h")
        let predicted = ReadRules.predictDelete(opened.reads[0], reads: opened.reads)
        #expect(predicted.isEmpty)
        // The Kobo already had a read open; the server keeps it, and so does the replica now.
        let kobo = ReadingAttempt(serverID: 5, number: 1, startedAt: 5, outcome: .open, seconds: 900, origin: "kobo")
        let adopted = ReadRules.carryingFlags([kobo], from: predicted)
        #expect(adopted == [kobo])
        #expect(ReadRules.derive(adopted, chosen: nil) == .reading)
    }

    @Test("a read this device opened keeps its no-reading-yet flag across a refresh")
    func refreshKeepsTheNoReadingFlag() {
        let local = ReadingAttempt(clientID: "h", startedAt: 10, outcome: .open, hasReading: false)
        let server = ReadingAttempt(serverID: 8, clientID: "h", number: 1, startedAt: 10, outcome: .open, seconds: 0)
        #expect(ReadRules.carryingFlags([server], from: [local]).first?.hasReading == false)
        var read = server
        read.seconds = 600
        #expect(ReadRules.carryingFlags([read], from: [local]).first?.hasReading == nil)
    }
}
