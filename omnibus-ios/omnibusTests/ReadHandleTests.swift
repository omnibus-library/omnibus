//  ReadHandleTests.swift
//  The read handle through the replica: every read a choice, a position or a
//  delete leaves on screen can be named by an offline delete, a handle another
//  device's finish took moves on before it is sent, and the queued writes of an
//  offline start and delete name the same read.

import Foundation
import Testing

@testable import omnibus

/// `.serialized`: these read and write the shared replica, each under a book of its own.
@Suite("Read handles on the replica", .serialized)
struct ReadHandleReplicaTests {
    /// A book of its own in the shared replica, holding `reads` as the server last sent them.
    private func book(_ reads: (String) -> [ReadingAttempt]) async -> (uuid: String, handle: String) {
        await OfflineStore.shared.open()
        let uuid = "read-handle-\(UUID().uuidString)"
        let handle = await ReadHandleStore.current(uuid)
        let listed = ReadRules.numbered(reads(handle))
        let outcome = ReadRules.Outcome(reads: listed, chosen: nil, chosenAt: nil)
        await Cache.write(CacheKey.reads(uuid), listed)
        await Cache.write(CacheKey.readStatus(uuid), ReadRules.record(uuid: uuid, outcome: outcome, prior: nil, now: 1))
        return (uuid, handle)
    }

    private func clear(_ uuid: String) async {
        for key in [CacheKey.reads(uuid), CacheKey.readStatus(uuid), ReadHandleStore.key(uuid)] {
            await OfflineStore.shared.cacheDelete(key)
        }
    }

    private func held(_ uuid: String) async -> [ReadingAttempt] {
        await Cache.cachedOnly(CacheKey.reads(uuid)) ?? []
    }

    /// Where the replica can start: nothing, or one read of each kind carrying the current handle.
    private let starts: [(String, (String) -> [ReadingAttempt])] = [
        ("no reads", { _ in [] }),
        ("finished elsewhere", { h in [ReadingAttempt(serverID: 5, clientID: h, startedAt: 10, endedAt: 20, outcome: .finished)] }),
        ("stopped elsewhere", { h in [ReadingAttempt(serverID: 5, clientID: h, startedAt: 10, endedAt: 20, outcome: .dnf)] }),
        ("open, read in", { h in [ReadingAttempt(serverID: 5, clientID: h, startedAt: 10, outcome: .open, seconds: 900)] }),
        ("open, empty", { h in [ReadingAttempt(clientID: h, startedAt: 10, outcome: .open, hasReading: false)] }),
    ]

    @Test("every read a choice, a position or a delete leaves in the replica can be deleted by id or handle")
    func everyReadTheReplicaShowsIsDeletable() async {
        for (name, reads) in starts {
            for first in ReadingStatus.allCases {
                for second in ReadingStatus.allCases {
                    let (uuid, _) = await book(reads)
                    let before = Set(await held(uuid).map(\.id))
                    let one = await UserDataService.chooseLocally(uuid: uuid, status: first, at: Date(timeIntervalSince1970: 100))
                    #expect(ReadRules.allNameable(await held(uuid)), "\(name) → \(first)")
                    // A read the choice recorded carries the handle the choice sends.
                    let recorded = await held(uuid).filter { !before.contains($0.id) }
                    #expect(recorded.allSatisfy { $0.clientID == one.body.readClientID }, "\(name) → \(first): sent handle")

                    await UserDataService.noteActivity(uuid: uuid, moved: true, forward: true, at: 150)
                    _ = await UserDataService.chooseLocally(uuid: uuid, status: second, at: Date(timeIntervalSince1970: 200))
                    #expect(ReadRules.allNameable(await held(uuid)), "\(name) → \(first) → \(second)")

                    if let newest = await held(uuid).first {
                        let delete = await UserDataService.deleteReadLocally(newest, uuid: uuid)
                        #expect(delete != nil, "\(name) → \(first) → \(second): delete")
                        #expect(ReadRules.allNameable(await held(uuid)))
                    }
                    await clear(uuid)
                }
            }
        }
    }

    @Test("a reread after another device finished the read this device's handle named sends a fresh one")
    func rereadAfterAnotherDeviceFinishedSendsAFreshHandle() async throws {
        // iOS opened read 5 with its handle; a Kobo finished it; offline, iOS rereads and deletes.
        let (uuid, old) = await book { h in
            [ReadingAttempt(serverID: 5, clientID: h, startedAt: 10, endedAt: 20, outcome: .finished)]
        }
        let choice = await UserDataService.chooseLocally(uuid: uuid, status: .rereading)
        let fresh = try #require(choice.body.readClientID)
        #expect(fresh != old)
        let reread = try #require(await held(uuid).first { $0.isOpen })
        #expect(reread.clientID == fresh)
        let delete = try #require(await UserDataService.deleteReadLocally(reread, uuid: uuid))
        #expect(delete.path == "/api/reads/client/\(fresh)")
        #expect(delete.record.effective == .finished)
        await clear(uuid)
    }

    @Test("Reading then Finished offline names the finish the empty read's removal records")
    func readingThenFinishedOnAnEmptyReadNamesTheFinish() async throws {
        let (uuid, _) = await book { _ in [] }
        let opened = await UserDataService.chooseLocally(uuid: uuid, status: .reading, at: Date(timeIntervalSince1970: 100))
        let finished = await UserDataService.chooseLocally(uuid: uuid, status: .finished, at: Date(timeIntervalSince1970: 200))
        // The server spends the removed read's handle, so the finish needs another.
        #expect(finished.body.readClientID != opened.body.readClientID)
        let reads = await held(uuid)
        #expect(reads.map(\.outcome) == [.finished])
        #expect(reads.first?.clientID == finished.body.readClientID)
        #expect(finished.record.effective == .finished)
        await clear(uuid)
    }

    @Test("a position keeps the open read's handle and moves past a closed read's")
    func activityHandleMovesPastAClosedRead() async {
        let (open, openHandle) = await book { h in [ReadingAttempt(serverID: 5, clientID: h, startedAt: 10, outcome: .open)] }
        #expect(await UserDataService.activityHandle(uuid: open) == openHandle)
        let (closed, closedHandle) = await book { h in
            [ReadingAttempt(serverID: 5, clientID: h, startedAt: 10, endedAt: 20, outcome: .dnf)]
        }
        let moved = await UserDataService.activityHandle(uuid: closed)
        #expect(moved != closedHandle)
        #expect(await ReadHandleStore.current(closed) == moved)
        await clear(open)
        await clear(closed)
    }

    @Test("a read with neither id nor handle is left in place, not deleted where the server can't hear")
    func aNamelessReadIsNotDeletedLocally() async {
        let (uuid, _) = await book { _ in [ReadingAttempt(startedAt: 10, endedAt: 20, outcome: .finished)] }
        let nameless = await held(uuid)[0]
        #expect(await UserDataService.deleteReadLocally(nameless, uuid: uuid) == nil)
        #expect(await held(uuid).count == 1)
        await clear(uuid)
    }

    @Test("another device already had a read open: the queued start and delete name only this device's read")
    func anotherDeviceAlreadyHadAReadOpen() async throws {
        let (uuid, _) = await book { _ in [] }
        let (store, file) = await scratchStore(filePrefix: "read-handle")
        defer { try? FileManager.default.removeItem(atPath: file) }

        // Offline: Reading on an Unread book, then delete that read.
        let start = await UserDataService.chooseLocally(uuid: uuid, status: .reading)
        await store.enqueueReadStatus(
            kind: OpKind.readStatus(uuid), path: ReadOutbox.statusPath, body: try JSONEncoder().encode(start.body)
        )
        let opened = try #require(await held(uuid).first)
        let delete = try #require(await UserDataService.deleteReadLocally(opened, uuid: uuid))
        await store.enqueue(kind: OpKind.read(uuid), path: delete.path, method: "DELETE", body: nil, coalesce: false)
        #expect(await held(uuid).isEmpty)
        #expect(delete.record.effective == .unread)

        let handle = try #require(start.body.readClientID)
        #expect(await store.listOps().map(\.path) == [ReadOutbox.statusPath, "/api/reads/client/\(handle)"])

        // The Kobo's open read carries no handle of this device's, so the delete can't reach it,
        // and once the queue drains the server's list replaces the prediction.
        let kobo = ReadingAttempt(serverID: 9, number: 1, startedAt: 5, outcome: .open, seconds: 900, origin: "kobo")
        let adopted = ReadRules.carryingFlags([kobo], from: await held(uuid))
        #expect(adopted == [kobo])
        #expect(ReadRules.derive(adopted, chosen: nil) == .reading)
        await clear(uuid)
    }

    @Test("the start arrives after the delete: both name the same handle, and later writes don't")
    func theStartArrivesAfterTheDelete() async throws {
        let (uuid, _) = await book { _ in [] }
        let (store, file) = await scratchStore(filePrefix: "read-handle")
        defer { try? FileManager.default.removeItem(atPath: file) }

        let start = await UserDataService.chooseLocally(uuid: uuid, status: .reading)
        let handle = try #require(start.body.readClientID)
        // The position read in the new read names it too, so it opens nothing once the handle is spent.
        #expect(await UserDataService.activityHandle(uuid: uuid) == handle)
        let opened = try #require(await held(uuid).first)
        let delete = try #require(await UserDataService.deleteReadLocally(opened, uuid: uuid))
        #expect(delete.path == "/api/reads/client/\(handle)")
        // Anything after the delete opens a read of its own.
        #expect(await UserDataService.activityHandle(uuid: uuid) != handle)

        // A later choice coalesces only status choices; the delete stays queued.
        let status = OpKind.readStatus(uuid)
        await store.enqueueReadStatus(kind: status, path: ReadOutbox.statusPath, body: try JSONEncoder().encode(start.body))
        await store.enqueue(kind: OpKind.read(uuid), path: delete.path, method: "DELETE", body: nil, coalesce: false)
        let later = SetReadStatus(bookUUID: uuid, readingStatus: .reading, readClientID: "later")
        await store.enqueueReadStatus(kind: status, path: ReadOutbox.statusPath, body: try JSONEncoder().encode(later))
        #expect(await store.listOps().contains { $0.path == delete.path && $0.method == "DELETE" })
        await clear(uuid)
    }
}

@Suite("Read state after a drain")
struct ReadStateRefreshTests {
    @Test("a retired status choice or read delete names its book for a refresh; nothing else does")
    func readStateBookNamesTheBookOfAStatusOrDeleteOp() {
        #expect(SyncEngine.readStateBook(of: OpKind.readStatus("b")) == "b")
        #expect(SyncEngine.readStateBook(of: OpKind.read("b")) == "b")
        #expect(SyncEngine.readStateBook(of: OpKind.progress("b", .epub)) == nil)
        #expect(SyncEngine.readStateBook(of: OpKind.session) == nil)
        #expect(SyncEngine.readStateBook(of: OpKind.review("b")) == nil)
    }
}
