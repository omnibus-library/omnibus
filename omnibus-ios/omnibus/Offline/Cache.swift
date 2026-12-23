//  Cache.swift
//  Local-first replica cache over `OfflineStore`.
//
//  Reads go through `live`: the replica answers immediately and the server's answer follows if it differs,
//  so no screen ever waits on the network to paint.

import Foundation

enum CacheKey {
    static let library = "books"
    static let me = "me"
    static let recentProgress = "recent_progress"
    /// Audiobooks only, each at its latest listening position even when it was
    /// read since — the rail above shows such a book as its ebook card.
    static let recentAudio = "recent_audio"
    static let authors = "authors"
    static let series = "series"
    static let tags = "tags"
    static let genres = "genres"
    static let shelves = "shelves"
    static let shelfPreviews = "shelf_previews"

    static func book(_ uuid: String) -> String { "book:\(uuid)" }
    static func author(_ id: Int64) -> String { "author:\(id)" }
    static func seriesDetail(_ id: Int64) -> String { "series:\(id)" }
    static func shelf(_ id: Int64) -> String { "shelf:\(id)" }
    static func shelfPage(_ id: Int64) -> String { "shelf_page:\(id)" }
    /// A shelf's members under a filter; no clauses is the unfiltered page.
    static func shelfPage(_ id: Int64, filter: [FilterClause]) -> String {
        filter.isEmpty ? shelfPage(id) : "\(shelfPageFilteredPrefix(id))\(FilterClause.signature(filter))"
    }
    /// Every filtered copy of one shelf's members carries this; the unfiltered page does not.
    static func shelfPageFilteredPrefix(_ id: Int64) -> String { "shelf_page:\(id)|" }
    /// What a page key filtered by a shelf clause holds, in the clause JSON it is keyed on.
    static let shelfClauseMarker = #""field":"shelf""#
    /// Scoped by format as well as book: a dual-format book has two positions
    /// and they are not interchangeable. Sharing one slot meant the reader and
    /// the player overwrote each other's place in the same book.
    static func progress(_ uuid: String, _ format: ProgressFormat) -> String {
        "progress:\(uuid):\(format.rawValue)"
    }
    static func highlights(_ uuid: String) -> String { "highlights:\(uuid)" }
    static func bookmarks(_ uuid: String) -> String { "bookmarks:\(uuid)" }
    static func journals(_ uuid: String) -> String { "journals:\(uuid)" }
    static func bookSessions(_ uuid: String) -> String { "book-sessions:\(uuid)" }
    /// The stars-only reads the book page used before reviews; nothing reads
    /// them now. `rating` is still what a replayed legacy `rating:` op moves,
    /// and the wipe-coverage test names both so an upgraded device's leftover
    /// blobs stay covered by the `rating:` / `ratings_others:` prefixes.
    static func rating(_ uuid: String) -> String { "rating:\(uuid)" }
    static func ratingsOthers(_ uuid: String) -> String { "ratings_others:\(uuid)" }
    /// `GET /api/reviews/{uuid}`: your review, notes included, and everyone else's.
    static func reviews(_ uuid: String) -> String { "reviews:\(uuid)" }
    /// `GET /api/reviews/mine`: your own reviews across books, newest first.
    static let myReviews = "my_reviews"
    /// How many reviews that list holds: its `?limit=`, and where a local write trims it.
    static let myReviewsLimit = 20
    static func readStatus(_ uuid: String) -> String { "read_status:\(uuid)" }
    /// `GET /api/read-status/{uuid}/reads`: your reads of the book, newest first.
    static func reads(_ uuid: String) -> String { "reads:\(uuid)" }
    /// `GET /api/reads/{id}/sessions`: one read's sittings, newest first.
    static func readSessions(_ readID: Int64) -> String { "read_sessions:\(readID)" }
    /// What a page key filtered by a status clause holds, in the clause JSON it is keyed on.
    static let statusClauseMarker = #""field":"status""#
    static func stats(_ range: StatsRange) -> String { "stats:\(range.rawValue)" }
    /// `GET /api/library-size`. Unkeyed: the answer is library-wide, so there
    /// is nothing to scope it by.
    static let librarySize = "library_size"
    /// `GET /api/library-composition`. Unkeyed, for the same reason.
    static let libraryComposition = "library_composition"
    /// Scoped by file as well as book when a specific `book_files` row is
    /// requested: each file lays out its own timeline, so a manifest cached
    /// for one narration must never answer for another. The no-file key is
    /// unchanged so manifests cached before selection existed stay valid.
    static func manifest(_ uuid: String, fileID: Int64? = nil) -> String {
        fileID.map { "manifest:\(uuid):\($0)" } ?? "manifest:\(uuid)"
    }
    /// Prefix every paged-library key carries, so an invalidation can drop
    /// the whole set without restating the literal.
    static let libraryPagePrefix = "books_page:"
    static func libraryPage(_ signature: String) -> String {
        "\(libraryPagePrefix)\(signature)"
    }
    static func playbackRate(_ uuid: String) -> String { "audio_rate:\(uuid)" }
    static func suggestions(_ uuid: String) -> String { "suggestions:\(uuid)" }
    static func bookHousehold(_ uuid: String) -> String { "book_household:\(uuid)" }
    static func bookChapters(_ uuid: String) -> String { "book_chapters:\(uuid)" }
    /// `GET /api/ebooks/{uuid}/chapters`: the table of contents or outline and the spine count.
    static func chapterList(_ uuid: String) -> String { "chapter_list:\(uuid)" }
    static func shelvesContaining(_ uuid: String) -> String { "shelves_with:\(uuid)" }
    static func smartShelvesContaining(_ uuid: String) -> String { "smart_shelves_with:\(uuid)" }
    static func wishlistEntry(_ uuid: String) -> String { "wishlist:\(uuid)" }
}

/// Which replica keys a queued write would make the server's answer wrong for.
///
/// Revalidation used to be gated on the outbox's total depth, so a single
/// pending op of any kind held every read in the app on the replica. That is
/// far more than the invariant needs — a queued session report cannot make the
/// server's shelf list stale — and it turned one op that could not land into an
/// app-wide freeze on fresh data. This narrows the hold to the keys the pending
/// writes actually describe.
enum OutboxScope {
    /// Whether any of `kinds` describes a write the server has not seen that
    /// would make its answer for `key` older than what this device holds.
    static func isBlocked(_ key: String, by kinds: Set<String>) -> Bool {
        kinds.contains { touches(key, kind: $0) }
    }

    private static func touches(_ key: String, kind: String) -> Bool {
        switch kind {
        case OpKind.highlight: return key.hasPrefix("highlights:")
        case OpKind.bookmark: return key.hasPrefix("bookmarks:")
        // Journal entries feed the completion side of the stats summary.
        case OpKind.journal: return key.hasPrefix("journals:") || key.hasPrefix("stats:")
        // A session can open or fill a read, and carries no uuid to narrow which.
        case OpKind.session: return key.hasPrefix("stats:") || key.hasPrefix("reads:")
        case OpKind.shelfMembership:
            return key == CacheKey.shelves
                || key == CacheKey.shelfPreviews
                || key.hasPrefix("shelf:")
                || key.hasPrefix("shelf_page:")
                || key.hasPrefix("shelves_with:")
                // A library page filtered by shelf answers who is on a shelf too.
                || (key.hasPrefix(CacheKey.libraryPagePrefix) && key.contains(CacheKey.shelfClauseMarker))
        default: break
        }

        // The rest are book-scoped and carry their uuid — and, for a position,
        // its format — in the kind itself, so each names only its own book's
        // keys, plus any book-independent summaries the write moves.
        if let uuid = suffix(of: kind, after: "playback_rate:") {
            return key == CacheKey.playbackRate(uuid)
        }
        if let uuid = suffix(of: kind, after: "review:") {
            // Stars feed the stats summary's average and histogram, and a
            // book's reviews carry the household summary the stars move.
            return key == CacheKey.reviews(uuid) || key == CacheKey.myReviews
                || key.hasPrefix("stats:")
        }
        if let uuid = suffix(of: kind, after: "rating:") {
            // The pre-review stars write, still replayed for a device that
            // queued one before upgrading. It moves the same rows a review's
            // stars do.
            return key == CacheKey.rating(uuid)
                || key == CacheKey.reviews(uuid) || key == CacheKey.myReviews
                || key.hasPrefix("stats:")
        }
        if let uuid = suffix(of: kind, after: "read_status:") {
            // Marking a book finished is one of the two events the stats
            // summary counts as a completion (`FINISHED_EVENTS` in
            // `db/src/stats/mod.rs`) — the other is a 100% journal entry,
            // which has always declared it. Leaving this one undeclared let
            // the stats screen revalidate against a server that had not seen
            // the change and read back the pre-change count.
            //
            // The Continue rail is the third: `db::progress::recent_progress`
            // filters out books marked `unread` or `finished`, so a queued
            // status write changes which cards it returns. A revalidation
            // against a server that has not seen the write would put a
            // finished book back on the rail.
            //
            // A status is worked out from the book's reads, which the write
            // opens, closes or records, and a status-filtered page answers it.
            return key == CacheKey.readStatus(uuid)
                || key == CacheKey.reads(uuid)
                || key == CacheKey.recentProgress
                || key == CacheKey.recentAudio
                || key.hasPrefix("stats:")
                || isStatusFiltered(key)
        }
        if let uuid = suffix(of: kind, after: "read:") {
            // Deleting a read re-derives the status, takes a finish out of the
            // stats and can move the book on or off the Continue rail.
            return key == CacheKey.readStatus(uuid)
                || key == CacheKey.reads(uuid)
                || key == CacheKey.recentProgress
                || key == CacheKey.recentAudio
                || key.hasPrefix("stats:")
                || isStatusFiltered(key)
        }
        if kind.hasPrefix("progress:") {
            // The kind is the progress key verbatim, and any position write
            // also changes what the Continue rail shows — a listening one, the
            // audiobook list too. A move can open a read, which the replica
            // predicts, so the book's status and reads wait on it too.
            let uuid = kind.dropFirst("progress:".count).split(separator: ":").first.map(String.init)
            return key == kind || key == CacheKey.recentProgress
                || (key == CacheKey.recentAudio && kind.hasSuffix(":\(ProgressFormat.audio.rawValue)"))
                || uuid.map { key == CacheKey.readStatus($0) || key == CacheKey.reads($0) } ?? false
        }

        // An unrecognised kind blocks everything. A write path that grows a new
        // kind without declaring its scope here should be over-cautious rather
        // than quietly let a stale answer overwrite what it queued.
        return true
    }

    /// A library or shelf page narrowed by a status clause, which answers the reader's statuses.
    static func isStatusFiltered(_ key: String) -> Bool {
        (key.hasPrefix(CacheKey.libraryPagePrefix) || key.hasPrefix("shelf_page:"))
            && key.contains(CacheKey.statusClauseMarker)
    }

    private static func suffix(of kind: String, after prefix: String) -> String? {
        guard kind.hasPrefix(prefix) else { return nil }
        return String(kind.dropFirst(prefix.count))
    }
}

/// One answer from a `Cache.live` read.
struct CacheRead<T: Sendable>: Sendable {
    let value: T
    /// False while this is the replica's answer and the server has not
    /// confirmed it. Callers that must not act on a provisional value — the
    /// reader deciding where to open — branch on this.
    let isFresh: Bool
}

enum Cache {
    private static let encoder = JSONEncoder()
    private static let decoder = JSONDecoder()

    static func read<T: Codable & Sendable>(_ key: String, as type: T.Type = T.self) async -> T? {
        guard let data = await OfflineStore.shared.cacheGet(key) else { return nil }
        return try? decoder.decode(T.self, from: data)
    }

    static func write<T: Codable & Sendable>(_ key: String, _ value: T) async {
        guard let data = try? encoder.encode(value) else { return }
        await OfflineStore.shared.cachePut(key, data)
    }

    /// A read that answers twice: the replica now, the server's answer when it
    /// lands and only if it actually differs.
    ///
    /// This is what makes the app local-first. The previous policies each
    /// returned once, so anything volatile had to be network-first — which
    /// meant every screen paid a full round trip before it could paint, and a
    /// server that was reachable-but-dead cost the entire request timeout per
    /// read. Here nothing waits: the caller draws the replica immediately and
    /// the view updates underneath it if the server disagrees.
    ///
    /// The stream finishing means the read settled. It throws only when there
    /// was no replica to fall back on — once a value has gone out, an offline
    /// failure ends the stream quietly rather than replacing good data with an
    /// error.
    ///
    /// `storing` shapes what the replica keeps; the caller still gets the full answer.
    ///
    /// `guardsWrites` stores the answer only if nothing wrote `key` while the
    /// request was out, yielding the replica instead — for a key a local write
    /// and its own refresh also store (a review), where an answer fetched
    /// before the write would otherwise put the old state back. Off for keys
    /// written constantly, such as positions, which would refuse every answer.
    ///
    /// `confirmsAnswer` yields an answer the replica adopted as fresh even when it
    /// repeats the replica, so a last answer still not fresh means the server's
    /// never landed. For a caller that acts on that; others would only churn.
    /// It doesn't apply with `guardsWrites`.
    ///
    /// `adopted` runs once the server's answer is stored, whether or not anyone
    /// still reads the stream — for a key whose answer other state follows.
    static func live<T: Codable & Sendable>(
        _ key: String,
        storing: (@Sendable (T) -> T)? = nil,
        guardsWrites: Bool = false,
        confirmsAnswer: Bool = false,
        adopted: (@Sendable (T) async -> Void)? = nil,
        fetch: @escaping @Sendable () async throws -> T
    ) -> AsyncThrowingStream<CacheRead<T>, Error> {
        AsyncThrowingStream { continuation in
            let task = Task {
                let cachedData = await OfflineStore.shared.cacheGet(key)
                var delivered = false
                if let cachedData, let value = try? decoder.decode(T.self, from: cachedData) {
                    continuation.yield(CacheRead(value: value, isFresh: false))
                    delivered = true
                }

                guard await revalidationIsSafe(for: key) else {
                    // Finishing empty here is what let an invalidated key read
                    // as "there is nothing" rather than "this can't be
                    // answered": deleting a shelf offline wiped the shelves
                    // cache, and the next read then rendered the no-shelves
                    // empty state. With no replica to fall back on, the honest
                    // answer is a failure the caller can show.
                    continuation.finish(throwing: delivered ? nil : APIError.offline)
                    return
                }

                do {
                    if guardsWrites {
                        try await revalidateGuarded(
                            key, cachedData: cachedData, storing: storing,
                            store: .shared, adopted: adopted, fetch: fetch, into: continuation
                        )
                        return
                    }
                    let fresh = try await fetch()

                    // Re-checked *after* the fetch as well as before it. The
                    // guard above proves the queue was clear when the request
                    // went out, which says nothing about a write made while it
                    // was in flight — and a request is a long time on the
                    // connections where this matters. Adopting the answer then
                    // overwrites the optimistic row that write just left,
                    // which is the exact failure the pre-fetch guard exists to
                    // prevent, arrived at through a window one request wide.
                    if await isBlocked(key) {
                        await yieldReplica(key, since: cachedData, to: continuation)
                        continuation.finish()
                        return
                    }

                    // Cached before the cancellation check, not after. SwiftUI
                    // tears these streams down on every navigation, so an
                    // answer that lands as the view leaves is common — and
                    // discarding it threw away data the app had already paid to
                    // fetch, leaving the replica stale for the next screen that
                    // asks. Nothing is yielded to a consumer that has gone; the
                    // replica is written either way.
                    let freshData = try? encoder.encode(fresh)
                    let storedData = storing.map { try? encoder.encode($0(fresh)) } ?? freshData
                    if let storedData {
                        await OfflineStore.shared.cachePut(key, storedData)
                        await adopted?(fresh)
                    }
                    guard !Task.isCancelled else {
                        continuation.finish()
                        return
                    }
                    // Byte-compare rather than `Equatable`: the store holds
                    // `Data` on both sides already, and re-yielding an
                    // identical answer would churn every observing view for
                    // nothing.
                    if confirmsAnswer || freshData == nil || freshData != cachedData {
                        continuation.yield(CacheRead(value: fresh, isFresh: true))
                    }
                    continuation.finish()
                } catch {
                    // A cancelled read is the consumer going away, not a
                    // failure worth reporting to it.
                    guard !isCancellation(error) else {
                        continuation.finish()
                        return
                    }
                    // Only an offline failure is absorbed, and only once the
                    // replica has gone out. A 401 or a decode failure still
                    // propagates — swallowing those would leave a caller
                    // treating an expired session as a successful read.
                    let offline = (error as? APIError)?.isRecoverableOffline ?? false
                    continuation.finish(throwing: delivered && offline ? nil : error)
                }
            }
            continuation.onTermination = { _ in task.cancel() }
        }
    }

    /// `live`'s revalidation for a `guardsWrites` key: the answer is stored
    /// only if nothing wrote the key while the request was out.
    ///
    /// When something did, the replica is newer than this answer and is shown
    /// at once — and since that write's own refresh may never come, the
    /// server is asked once more if the write has already left the queue. A
    /// key moved only by another read storing this same answer, with nothing
    /// queued for it, counts as stored: asking again would buy nothing. A local
    /// write that leaves the same bytes doesn't, since it may not be queued yet. A
    /// retry that fails after the replica went out ends quietly when offline,
    /// as `live` does. A store that never opened (online-only) has nothing to
    /// protect, and the answer goes out as it would without the guard; so does
    /// one the replica has nothing to replace with. `store` is injectable for
    /// the suite.
    static func revalidateGuarded<T: Codable & Sendable>(
        _ key: String,
        cachedData: Data?,
        storing: (@Sendable (T) -> T)? = nil,
        store: OfflineStore,
        adopted: (@Sendable (T) async -> Void)? = nil,
        fetch: @Sendable () async throws -> T,
        into continuation: AsyncThrowingStream<CacheRead<T>, Error>.Continuation
    ) async throws {
        // The bytes the caller last saw, so nothing is shown to it twice.
        var shown = cachedData
        for attempt in 0..<2 {
            let generation = await store.cacheGeneration(key)
            let fresh: T
            do {
                fresh = try await fetch()
            } catch {
                let offline = (error as? APIError)?.isRecoverableOffline ?? false
                if attempt > 0, shown != nil, offline { break }
                throw error
            }
            let queued = OutboxScope.isBlocked(key, by: await store.pendingKinds())
            let freshData = try? encoder.encode(fresh)
            let storedData = storing.map { try? encoder.encode($0(fresh)) } ?? freshData
            var outcome = GuardedPut.stored
            // The replica as a refused put found it, and whether a write for it
            // is still queued — read together, so they describe one state.
            var replica: Data?
            var stillQueued = queued
            if !queued, let storedData {
                outcome = await store.cachePut(key, storedData, ifGeneration: generation)
                if outcome == .moved {
                    let held = await store.heldReplica(key)
                    replica = held.data
                    stillQueued = OutboxScope.isBlocked(key, by: held.pendingKinds)
                    if held.isAnswer, !stillQueued, let replica, sameJSON(replica, storedData) {
                        outcome = .stored
                    }
                }
                if outcome == .stored { await adopted?(fresh) }
            }
            if queued || outcome == .moved {
                guard !Task.isCancelled else { break }
                if queued { replica = await store.cacheGet(key) }
                if let current = replica, current != shown,
                   let value = try? decoder.decode(T.self, from: current)
                {
                    continuation.yield(CacheRead(value: value, isFresh: false))
                    shown = current
                }
                // Ask again only once the write that moved it has landed: a
                // queued one is still ahead of the server.
                if attempt == 0, !stillQueued { continue }
                if shown != nil { break }
                // Nothing held at all: this answer is still the best there is.
            }
            guard !Task.isCancelled else { break }
            if freshData == nil || freshData != shown {
                continuation.yield(CacheRead(value: fresh, isFresh: true))
            }
            break
        }
        continuation.finish()
    }

    /// Whether two stored answers hold the same JSON. Bytes alone can't say:
    /// `JSONEncoder` orders an object's keys differently from one encode to the next.
    private static func sameJSON(_ lhs: Data, _ rhs: Data) -> Bool {
        if lhs == rhs { return true }
        guard let left = try? JSONSerialization.jsonObject(with: lhs, options: .fragmentsAllowed),
              let right = try? JSONSerialization.jsonObject(with: rhs, options: .fragmentsAllowed)
        else { return false }
        return (left as? NSObject)?.isEqual(right) ?? false
    }

    /// Whether the server's answer can be trusted to replace the replica.
    ///
    /// It can't while writes are still queued: the server has not seen them, so
    /// its answer describes a state this device has already moved past, and the
    /// `cachePut` below would make that stale answer the replica — erasing the
    /// optimistic row the outbox is still carrying. A highlight made offline
    /// disappeared exactly this way, the moment anything read the list back.
    ///
    /// Draining first is what usually makes the answer safe rather than merely
    /// avoided; only a drain that couldn't finish holds the read off.
    ///
    /// Scoped to the keys the queue actually describes, via [`OutboxScope`] —
    /// gating on the queue's depth alone meant one stuck op froze every read in
    /// the app, not just the rows it was about.
    private static func revalidationIsSafe(for key: String) async -> Bool {
        guard await isBlocked(key) else { return true }
        await SyncEngine.shared.drain()
        return !(await isBlocked(key))
    }

    /// Whether the queue currently holds a write the server's answer for `key`
    /// would predate. Deliberately does not drain — the post-fetch check runs
    /// inside a read, and draining there would push writes from a code path
    /// whose whole job is to pull.
    static func isBlocked(_ key: String) async -> Bool {
        OutboxScope.isBlocked(key, by: await OfflineStore.shared.pendingKinds())
    }

    /// Hand back whatever the replica holds *now*, when the server's answer had
    /// to be discarded. The write that arrived mid-fetch has already updated
    /// it, so this is the newest truth the device has — and a caller that
    /// never got a first value (nothing was cached when the read began) would
    /// otherwise be left with nothing at all.
    private static func yieldReplica<T: Codable & Sendable>(
        _ key: String,
        since delivered: Data?,
        to continuation: AsyncThrowingStream<CacheRead<T>, Error>.Continuation
    ) async {
        guard !Task.isCancelled,
              let current = await OfflineStore.shared.cacheGet(key),
              current != delivered,
              let value = try? decoder.decode(T.self, from: current)
        else { return }
        continuation.yield(CacheRead(value: value, isFresh: false))
    }

    /// One server answer, never read from or written to the replica — for a
    /// read whose subject makes the replica the wrong place to look, such as
    /// another household reader's stats.
    static func uncached<T: Sendable>(
        fetch: @escaping @Sendable () async throws -> T
    ) -> AsyncThrowingStream<CacheRead<T>, Error> {
        AsyncThrowingStream { continuation in
            let task = Task {
                do {
                    let value = try await fetch()
                    guard !Task.isCancelled else {
                        continuation.finish()
                        return
                    }
                    continuation.yield(CacheRead(value: value, isFresh: true))
                    continuation.finish()
                } catch {
                    guard !isCancellation(error) else {
                        continuation.finish()
                        return
                    }
                    continuation.finish(throwing: error)
                }
            }
            continuation.onTermination = { _ in task.cancel() }
        }
    }

    /// Collapse a `live` read to a single settled value. For callers with
    /// nowhere to put an intermediate answer — a share sheet, a one-shot
    /// export — never for anything that paints.
    static func settled<T: Codable & Sendable>(
        _ key: String,
        guardsWrites: Bool = false,
        adopted: (@Sendable (T) async -> Void)? = nil,
        fetch: @escaping @Sendable () async throws -> T
    ) async throws -> T {
        var latest: T?
        let reads = live(key, guardsWrites: guardsWrites, adopted: adopted, fetch: fetch)
        for try await read in reads { latest = read.value }
        guard let latest else { throw APIError.offline }
        return latest
    }

    /// A `live` read settled within `deadline`, for a caller that acts once on
    /// it while someone waits: the settled answer if it lands in time, else the
    /// replica — on any failure too, not only an offline one, so a server
    /// mid-deploy can't hide what the device holds. Only with no replica does
    /// it wait the read out; `nil` when that fails too. `guardsWrites`, `adopted`: see `live`.
    static func settled<T: Codable & Sendable>(
        _ key: String,
        within deadline: Duration,
        guardsWrites: Bool = false,
        adopted: (@Sendable (T) async -> Void)? = nil,
        fetch: @escaping @Sendable () async throws -> T
    ) async -> T? {
        // Not cancelled on the deadline: the read goes on to refresh the replica.
        let answer = Task { try? await settled(key, guardsWrites: guardsWrites, adopted: adopted, fetch: fetch) }
        if let settled = await firstResult(of: answer, within: deadline) { return settled }
        if let replica: T = await read(key) { return replica }
        return await answer.value
    }

    /// Apply a change to a cached value in place. A no-op when nothing is
    /// cached — the next read fetches the real thing anyway.
    static func mutate<T: Codable & Sendable>(_ key: String, _ change: (inout T) -> Void) async {
        guard var value: T = await read(key) else { return }
        change(&value)
        await write(key, value)
    }

    /// Serve whatever is cached without touching the network.
    static func cachedOnly<T: Codable & Sendable>(_ key: String) async -> T? {
        await read(key)
    }
}

extension AsyncThrowingStream {
    /// The values from a `live` read with the phase and the failure dropped —
    /// for views that render whatever is newest and have nothing useful to say
    /// about an error. A failed read simply yields nothing, leaving whatever
    /// the view already had on screen.
    func values<T>() -> AsyncStream<T> where Element == CacheRead<T>, Failure == Error {
        AsyncStream { continuation in
            let task = Task {
                do {
                    for try await read in self { continuation.yield(read.value) }
                } catch {}
                continuation.finish()
            }
            continuation.onTermination = { _ in task.cancel() }
        }
    }
}
