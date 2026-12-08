//  ShelfFavoriteTests.swift
//  The favorite flag on the wire: read when the server sends it, absent from
//  an older one, and sent with every new shelf the create sheet builds.

import Foundation
import Testing

@testable import omnibus

private func decode<T: Decodable>(_ type: T.Type, _ json: String) throws -> T {
    try JSONDecoder().decode(type, from: Data(json.utf8))
}

private func encoded(_ request: CreateShelfRequest) throws -> [String: Any] {
    let data = try JSONEncoder().encode(request)
    return try #require(try JSONSerialization.jsonObject(with: data) as? [String: Any])
}

private func sheetRequest(kind: ShelfKind = .manual, favorite: Bool) -> CreateShelfRequest {
    CreateShelfSheet.request(
        kind: kind, name: "Reread", description: " ", visibility: .private, matchMode: .all,
        rules: [ShelfRule(field: .tag, op: .is, value: "")], bookUUIDs: ["b1"], favorite: favorite
    )
}

private func summary(_ id: Int64, favorite: Bool) -> ShelfSummary {
    ShelfSummary(
        id: id, ownerUserId: 7, ownerUsername: "ana", kind: .manual, name: "Shelf \(id)",
        visibility: .private, accent: nil, bookCount: 0, favorite: favorite
    )
}

private func storedFlags(_ store: OfflineStore) async throws -> [Bool?] {
    let data = try #require(await store.cacheGet(CacheKey.shelfPreviews))
    return try JSONDecoder().decode([ShelfPreview].self, from: data).map(\.shelf.favorite)
}

/// Counts the shelf reads a revalidation makes.
private actor ReadCount {
    private(set) var count = 0
    func next() -> Int {
        count += 1
        return count
    }
}

@Suite("Favorite against a shelf read already out")
struct ShelfFavoriteRaceTests {
    @Test func aFavoriteMadeWhileTheShelvesAreBeingReadIsNotPutBack() async throws {
        let (store, file) = await scratchStore(filePrefix: "favorite-race")
        defer { try? FileManager.default.removeItem(atPath: file) }
        let before = [ShelfPreview(shelf: summary(1, favorite: false), covers: [])]
        let after = [ShelfPreview(shelf: summary(1, favorite: true), covers: [])]
        let seed = try JSONEncoder().encode(before)
        await store.cachePut(CacheKey.shelfPreviews, seed)

        let reads = ReadCount()
        let stream = AsyncThrowingStream<CacheRead<[ShelfPreview]>, Error> { continuation in
            Task {
                do {
                    try await Cache.revalidateGuarded(
                        CacheKey.shelfPreviews, cachedData: seed, store: store,
                        fetch: {
                            guard await reads.next() == 1 else { return after }
                            // The star lands while the first read is still out.
                            await UserDataService.markFavoriteLocally(id: 1, true, in: store)
                            return before
                        },
                        into: continuation
                    )
                } catch {
                    continuation.finish(throwing: error)
                }
            }
        }
        var shown: [[Bool?]] = []
        for try await read in stream { shown.append(read.value.map(\.shelf.favorite)) }

        #expect(await reads.count == 2)
        #expect(shown.first == [true], "the star shows as soon as it lands")
        #expect(shown.allSatisfy { $0 == [true] }, "the old flag is never shown once the star lands")
        #expect(try await storedFlags(store) == [true])
    }

    @Test func markingAFavoriteReachesEveryCachedCopyOfTheShelf() async throws {
        let (store, file) = await scratchStore(filePrefix: "favorite-mark")
        defer { try? FileManager.default.removeItem(atPath: file) }
        let encoder = JSONEncoder()
        await store.cachePut(
            CacheKey.shelves, try encoder.encode([summary(1, favorite: true), summary(2, favorite: true)])
        )
        await store.cachePut(
            CacheKey.shelfPreviews, try encoder.encode([ShelfPreview(shelf: summary(1, favorite: true), covers: [])])
        )

        await UserDataService.markFavoriteLocally(id: 1, false, in: store)

        let list = try JSONDecoder().decode(
            [ShelfSummary].self, from: try #require(await store.cacheGet(CacheKey.shelves))
        )
        #expect(list.map(\.favorite) == [false, true])
        #expect(try await storedFlags(store) == [false])
        #expect(await store.cacheGet(CacheKey.shelf(1)) == nil, "nothing cached is nothing to patch")
    }

    @Test func aFavoriteLandingBesideACountChangeOrADeleteKeepsAllThree() async throws {
        let (store, file) = await scratchStore(filePrefix: "favorite-count")
        defer { try? FileManager.default.removeItem(atPath: file) }
        let encoder = JSONEncoder()
        let shelves = [summary(1, favorite: false), summary(2, favorite: false), summary(3, favorite: false)]
        var lost = 0
        // Each change is a whole read-change-write, so any order of the three must keep all of them.
        for _ in 0..<200 {
            await store.cachePut(CacheKey.shelves, try encoder.encode(shelves))
            await store.cachePut(
                CacheKey.shelfPreviews, try encoder.encode(shelves.map { ShelfPreview(shelf: $0, covers: []) })
            )
            await withTaskGroup(of: Void.self) { group in
                group.addTask { await UserDataService.adjustShelfCount(1, by: 1, in: store) }
                group.addTask { await UserDataService.markFavoriteLocally(id: 2, true, in: store) }
                group.addTask { await UserDataService.removeShelfLocally(3, in: store) }
            }
            let list = try JSONDecoder().decode(
                [ShelfSummary].self, from: try #require(await store.cacheGet(CacheKey.shelves))
            )
            let previews = try JSONDecoder().decode(
                [ShelfPreview].self, from: try #require(await store.cacheGet(CacheKey.shelfPreviews))
            )
            for kept in [list, previews.map(\.shelf)]
            where kept.map(\.id) != [1, 2] || kept.map(\.bookCount) != [1, 0]
                || kept.map(\.favorite) != [false, true]
            {
                lost += 1
            }
        }
        #expect(lost == 0, "a change was written over by one that read the list before it")
    }
}

@Suite("What a failed favorite says")
struct ShelfFavoriteFailureTests {
    @Test func aShelfTheServerNoLongerHasSaysSo() {
        let message = ShelfFavorite.failureMessage(APIError.http(status: 404, message: "shelf not found"))
        #expect(message == "This shelf was deleted, or is no longer shared with you.")
    }

    @Test func noConnectionAsksToCheckIt() {
        #expect(ShelfFavorite.failureMessage(APIError.offline) == "Check your connection and try again.")
        #expect(
            ShelfFavorite.failureMessage(APIError.transport("The request timed out."))
                == "Check your connection and try again."
        )
    }

    @Test func anotherServerErrorSaysWhatTheServerSaid() {
        #expect(ShelfFavorite.failureMessage(APIError.http(status: 500, message: "")) == "Server error (500).")
        #expect(ShelfFavorite.failureMessage(APIError.unauthorized) == "Your session expired. Sign in again.")
    }
}

struct ShelfFavoriteTests {
    @Test func shelfListReadsEachShelfsFavoriteFlag() throws {
        let list = try decode(
            ShelfSummaryList.self,
            """
            [{"id":1,"owner_user_id":7,"owner_username":"ana","kind":"manual",
              "name":"Faves","visibility":"private","accent":null,"book_count":5,"favorite":true},
             {"id":2,"owner_user_id":7,"owner_username":"ana","kind":"smart",
              "name":"Later","visibility":"public","accent":null,"book_count":0,"favorite":false}]
            """
        )
        #expect(list.shelves.map(\.favorite) == [true, false])
    }

    @Test @MainActor func anOlderServersShelfDecodesWithNoFlag() throws {
        let shelf = try decode(
            Shelf.self,
            """
            {"id":1,"owner_user_id":7,"owner_username":"ana","kind":"manual","name":"Faves",
             "visibility":"private","accent":null,"rules":[],"book_count":5}
            """
        )
        #expect(shelf.favorite == nil)
        #expect(ShelfDetailView.summary(shelf).favorite == nil)
    }

    @Test @MainActor func shelfDetailCarriesItsFlagIntoTheSummaryTheHeaderReads() throws {
        let shelf = try decode(
            Shelf.self,
            """
            {"id":1,"owner_user_id":7,"owner_username":"ana","kind":"manual","name":"Faves",
             "visibility":"private","accent":null,"rules":[],"book_count":5,"favorite":true}
            """
        )
        #expect(ShelfDetailView.summary(shelf).favorite == true)
    }

    @Test func createRequestSendsFavoriteOnByDefault() throws {
        let request = CreateShelfRequest(kind: .manual, name: "Reread")
        #expect(try encoded(request)["favorite"] as? Bool == true)
    }

    @Test func createSheetSendsTheTogglesState() throws {
        #expect(try encoded(sheetRequest(favorite: true))["favorite"] as? Bool == true)
        #expect(try encoded(sheetRequest(favorite: false))["favorite"] as? Bool == false)
    }

    @Test func createSheetKeepsStartingBooksOnAHandPickedShelfAndRulesOnASmartOne() {
        let manual = sheetRequest(kind: .manual, favorite: true)
        #expect(manual.bookUUIDs == ["b1"])
        #expect(manual.rules.isEmpty)
        #expect(manual.description == nil)

        let smart = sheetRequest(kind: .smart, favorite: true)
        #expect(smart.bookUUIDs.isEmpty)
        #expect(smart.matchMode == .all)
        // The one condition is blank, so nothing is sent.
        #expect(smart.rules.isEmpty)
    }
}
