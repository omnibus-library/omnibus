//  UserDataService.swift
//  Per-user reads and writes: progress, reviews, read status, annotations,
//  journals, shelves, and stats.
//
//  Every write is offline-tolerant: it hits the server when reachable, and
//  otherwise lands in the outbox and updates the replica optimistically so the
//  UI reflects the change immediately either way.

import Foundation

enum UserDataService {

    // MARK: - Progress

    /// How many resume points the Continue carousel pages through.
    ///
    /// The server defaults `?limit=` to **1**, so omitting it — which this used
    /// to do — left the carousel with a single card and its page dots dead.
    private static let resumeLimit = 5

    /// How many audiobooks `recentAudio()` holds — the car's Continue list,
    /// which CarPlay may cut to twelve rows while driving.
    static let recentAudioLimit = 12

    /// The position for one book in one format.
    ///
    /// `?format=` narrows the endpoint's envelope to the one record this
    /// reconcile is about; without it the server answers with every format the
    /// reader holds a position in. `nil` is a real answer — a book nobody has
    /// opened in this format has no row.
    static func progress(
        uuid: String, format: ProgressFormat
    ) -> AsyncThrowingStream<CacheRead<ProgressRecord?>, Error> {
        Cache.live(CacheKey.progress(uuid, format)) {
            let progress: BookProgress? = try await APIClient.shared.get(
                "/api/progress/\(uuid)", query: ["format": format.rawValue]
            )
            return progress?.record(for: format)
        }
    }

    /// The position this device last knew about, with no network in the path.
    /// The reader opens on this; anything the server has to add arrives through
    /// `progress(uuid:format:)` afterwards.
    ///
    /// Compares the replica row against a still-queued `progress:` op and
    /// returns whichever is further along (#1860). The two can disagree: a
    /// queued op that is later lost — a terminal rejection, six retryable
    /// failures, a drained response whose body fails to decode — leaves the
    /// replica holding whatever the server answered with last, while the
    /// outbox row is still this device's own record of somewhere further on.
    /// Reading the replica alone would open there and, worse, immediately
    /// re-save it with a fresh clock — coalesce-deleting any surviving op that
    /// still remembered the real position.
    static func localProgress(uuid: String, format: ProgressFormat) async -> ProgressRecord? {
        let replica = await Cache.read(CacheKey.progress(uuid, format), as: ProgressRecord.self)
        let queued = await queuedProgress(uuid: uuid, format: format)
        return PositionSync.newest(replica, queued)
    }

    /// The still-queued `progress:` op for (uuid, format), decoded as the
    /// record it asserts. `nil` when nothing is queued, or the body no longer
    /// decodes as a `ProgressUpdate` — the shape every write to this kind
    /// encodes.
    private static func queuedProgress(
        uuid: String, format: ProgressFormat
    ) async -> ProgressRecord? {
        guard let op = await OfflineStore.shared.latestOp(kind: OpKind.progress(uuid, format)),
              let body = op.body,
              var update = try? JSONDecoder().decode(ProgressUpdate.self, from: body)
        else { return nil }
        // `clientUpdatedAt` defaults to `Date()` in `ProgressUpdate`'s own
        // decoding, so a body queued before the field existed — or any body
        // that simply omits it — would otherwise decode as "just now" and
        // make a stale op look newest, which is the exact failure this
        // restore exists to prevent. `op.createdAt`, the outbox's own enqueue
        // timestamp, is what the write actually happened on when the field
        // itself is missing.
        if !Self.bodyHasClientUpdatedAt(body) {
            update.clientUpdatedAt = op.createdAt
        }
        return update.asRecord
    }

    /// Whether a queued op's raw body carries `client_updated_at`, as opposed
    /// to `ProgressUpdate`'s decoder silently filling the gap with now.
    static func bodyHasClientUpdatedAt(_ body: Data) -> Bool {
        guard let object = try? JSONSerialization.jsonObject(with: body) as? [String: Any]
        else { return false }
        return object["client_updated_at"] != nil
    }

    static func recentProgress(
        subject: StatsSubject = .you
    ) -> AsyncThrowingStream<CacheRead<[ResumePoint]>, Error> {
        recentProgressReads(subject: subject) {
            try await APIClient.shared.get(
                "/api/progress/recent", query: recentProgressQuery(userID: subject.userID)
            )
        }
    }

    /// The audiobooks you were listening to, newest first, each at its latest
    /// listening position even when you have read it since — which the rail
    /// would show as its ebook card. `confirmsAnswer`: see `Cache.live`.
    static func recentAudio(
        confirmsAnswer: Bool = false
    ) -> AsyncThrowingStream<CacheRead<[ResumePoint]>, Error> {
        Cache.live(CacheKey.recentAudio, confirmsAnswer: confirmsAnswer) { try await fetchRecentAudio() }
    }

    /// `recentAudio()` settled to one answer for a caller acting once on the
    /// list — a car waiting to play: the server's if it answers within
    /// `PositionSync.openDeadline`, else the replica's. With no replica there
    /// is nothing to fall back on, so it waits the server's read out.
    static func settledRecentAudio() async -> [ResumePoint] {
        await Cache.settled(CacheKey.recentAudio, within: PositionSync.openDeadline) {
            try await fetchRecentAudio()
        } ?? []
    }

    private static func fetchRecentAudio() async throws -> [ResumePoint] {
        try await APIClient.shared.get("/api/progress/recent", query: recentAudioQuery)
    }

    /// `recentProgress()` settled to one answer, as `settledRecentAudio()` is;
    /// `nil` when neither the server nor the replica has one.
    static func settledRecentProgress() async -> [ResumePoint]? {
        await Cache.settled(
            CacheKey.recentProgress, within: PositionSync.openDeadline, adopted: offerRail
        ) {
            try await APIClient.shared.get("/api/progress/recent", query: recentProgressQuery(userID: nil))
        }
    }

    /// Your own resume query, held to audio and lengthened to the car's list.
    static var recentAudioQuery: [String: String?] {
        var query = recentProgressQuery(userID: nil)
        query["limit"] = String(recentAudioLimit)
        query["format"] = ProgressFormat.audio.rawValue
        return query
    }

    /// Routing seam: another reader's in-progress list must never enter
    /// `CacheKey.recentProgress`, which the Continue rail and the widget
    /// snapshot also read.
    static func recentProgressReads(
        subject: StatsSubject,
        fetch: @escaping @Sendable () async throws -> [ResumePoint]
    ) -> AsyncThrowingStream<CacheRead<[ResumePoint]>, Error> {
        switch subject {
        case .you: Cache.live(CacheKey.recentProgress, adopted: offerRail, fetch: fetch)
        case .reader: Cache.uncached(fetch: fetch)
        }
    }

    /// Re-offers Siri a rail the server sent once the replica holds it, which
    /// is what Siri's suggestions read back.
    private static let offerRail: @Sendable ([ResumePoint]) async -> Void = { points in
        await ShortcutParameters.shared.railChanged(points)
    }

    /// `user_id` only for another reader, so your own request is unchanged.
    static func recentProgressQuery(userID: Int64?) -> [String: String?] {
        var query: [String: String?] = ["limit": String(resumeLimit)]
        if let userID { query["user_id"] = String(userID) }
        return query
    }

    /// Save a reading or listening position. Coalesced — the reader emits one
    /// of these every few seconds and only the newest matters.
    ///
    /// The replica and the resume rail move first, then the write goes through
    /// the outbox. What comes back from the server — which may be a *different*
    /// position, if another device read further and this one was offline —
    /// lands via `SyncEngine`'s response hook.
    ///
    /// `push` spends a round trip on this particular save. The periodic ones
    /// don't: they queue, coalescing onto whatever is already there, and the
    /// moments that matter for handoff — closing the book, backgrounding,
    /// opening another — pass `true`. See `SyncEngine.record`.
    static func saveProgress(_ update: ProgressUpdate, push: Bool = true) async {
        let key = CacheKey.progress(update.bookUUID, update.format)
        let optimistic = ProgressRecord(
            bookUUID: update.bookUUID,
            format: update.format,
            epubCFI: update.epubCFI,
            audioPositionSeconds: update.audioPositionSeconds,
            progressPercent: update.progressPercent,
            // The device clock on both, because that is what this write will
            // be ordered on when it reaches the server. Leaving `clientUpdatedAt`
            // unset here would make the optimistic row the one thing in the
            // replica that couldn't be compared against a server answer.
            updatedAt: update.clientUpdatedAt,
            clientUpdatedAt: update.clientUpdatedAt,
            bookFileID: update.bookFileID
        )
        await Cache.write(key, optimistic)
        await noteResumePoint(optimistic)

        let kind = OpKind.progress(update.bookUUID, update.format)
        if push {
            await SyncEngine.shared.write(
                kind: kind, path: "/api/progress", body: update, coalesce: true
            )
        } else {
            await SyncEngine.shared.record(
                kind: kind, path: "/api/progress", body: update, coalesce: true
            )
        }
    }

    /// Move a book to the front of the cached Continue rail.
    ///
    /// The rail is a server read, and while a position write is queued the
    /// outbox holds off revalidating it — correctly, since the server's answer
    /// predates the write. But nothing wrote the local side, so reading offline
    /// left the rail showing where you were *before* the session, and a book
    /// started offline never appeared on it at all. Splicing here is what makes
    /// the rail move without the network, the same way the shelf lists already
    /// did.
    static func noteResumePoint(_ record: ProgressRecord) async {
        let points: [ResumePoint] = await Cache.cachedOnly(CacheKey.recentProgress) ?? []
        // Only a card the rail has never held needs the book resolved.
        let book = points.contains { $0.matches(record) }
            ? nil
            : await bookForResume(record.bookUUID)
        if let spliced = splice(record, book: book, into: points) {
            await Cache.write(CacheKey.recentProgress, spliced)
            await ShortcutParameters.shared.railChanged(spliced)
        }
        // A listening position moves the audiobook list too.
        guard record.format == .audio else { return }
        let audio: [ResumePoint] = await Cache.cachedOnly(CacheKey.recentAudio) ?? []
        var audioBook: Book?
        if !audio.contains(where: { $0.matches(record) }) {
            audioBook = book
            if audioBook == nil { audioBook = await bookForResume(record.bookUUID) }
        }
        if let spliced = splice(record, book: audioBook, into: audio, limit: recentAudioLimit) {
            await Cache.write(CacheKey.recentAudio, spliced)
        }
    }

    /// Put `record`'s card at the front of `points`, replacing the book's
    /// existing one. The server sends one card per book, in the format used
    /// last, so a save in the other format replaces the card rather than adding
    /// a second.
    ///
    /// `book` is consulted only when no such card exists yet. `nil` for a book
    /// that isn't already on the rail returns `nil`: better to leave the rail
    /// alone than to add a card with no metadata to draw.
    static func splice(
        _ record: ProgressRecord, book: Book?, into points: [ResumePoint],
        limit: Int = resumeLimit
    ) -> [ResumePoint]? {
        var points = points
        var point: ResumePoint
        if let existing = points.firstIndex(where: { $0.matches(record) }) {
            point = points[existing]
            if point.record.format == record.format {
                // Keep the duration and resolved position the server computed —
                // this device can't derive either, and a locally-written record
                // carries only the position, so overwriting wholesale would blank
                // the card's progress bar on every save.
                var merged = record
                merged.totalDurationSeconds =
                    record.totalDurationSeconds ?? point.record.totalDurationSeconds
                merged.resolved = record.resolved ?? point.record.resolved
                point.record = merged
            } else {
                // A drained answer older than the card's newer position in the other format.
                if point.record.orderingClock > record.orderingClock { return points }
                // The old card's duration, position and part describe the other format.
                point.record = record
                point.audioPart = nil
                point.audioPartCount = nil
            }
            // All matches, not just `existing`: a cache written before one card per book
            // can hold both formats.
            points.removeAll { $0.matches(record) }
        } else {
            guard let book else { return nil }
            point = ResumePoint(
                record: record, book: book, audioPart: nil, audioPartCount: nil
            )
        }
        points.insert(point, at: 0)
        return Array(points.prefix(limit))
    }

    /// The book behind a resume card. The mirror holds every book in the
    /// library, so this answers for one whose detail screen has never been
    /// opened — which is exactly the book a first offline session is about.
    private static func bookForResume(_ uuid: String) async -> Book? {
        if let cached: Book = await Cache.cachedOnly(CacheKey.book(uuid)) { return cached }
        return await LibraryIndex.shared.book(uuid: uuid)
    }

    static func reportSessions(_ reports: [SessionReport]) async {
        guard !reports.isEmpty else { return }
        await SyncEngine.shared.write(
            kind: OpKind.session, path: "/api/progress/sessions", body: reports, coalesce: false
        )
    }

    // MARK: - Reviews

    /// A book's reviews, replica first: yours with its private notes, every
    /// other reader's, and the household summary when the server sends one.
    static func reviews(uuid: String) -> AsyncThrowingStream<CacheRead<BookReviews>, Error> {
        reviewsReads(uuid: uuid) {
            try await APIClient.shared.get("/api/reviews/\(uuid)")
        }
    }

    /// The reviews read with its fetch injected. Guards writes: a page read
    /// that went out before a stars tap and answers after it must not store
    /// the old stars over the tap, or refuse the tap's own refresh by doing so.
    static func reviewsReads(
        uuid: String, fetch: @escaping @Sendable () async throws -> BookReviews
    ) -> AsyncThrowingStream<CacheRead<BookReviews>, Error> {
        Cache.live(CacheKey.reviews(uuid), guardsWrites: true, adopted: reviewsAdopted(uuid), fetch: fetch)
    }

    /// What every read storing a book's reviews from the server runs after:
    /// your reviews list follows the page, so a refused write leaves it too.
    static func reviewsAdopted(
        _ uuid: String, in store: OfflineStore = .shared
    ) -> @Sendable (BookReviews) async -> Void {
        { _ in await patchMyReviews(uuid, in: store) }
    }

    /// Change your review field by field, offline or not, answering with what
    /// the replica holds once the write has been made.
    ///
    /// The patch reaches the replica before it is queued, so it shows at once
    /// and survives a relaunch; queued patches for one book fold field by
    /// field (`SyncEngine.writeFieldPatch`). The refresh runs whether or not
    /// the write landed: held off while it is still queued, it reads back the
    /// rendered text once it lands, and what the server kept if it was refused.
    @discardableResult
    static func patchReview(uuid: String, _ patch: ReviewPatch) async -> BookReviews? {
        if !patch.isEmpty {
            let now = Int64(Date().timeIntervalSince1970)
            await mutateLocalReviews(uuid) { $0 = $0.applying(patch, uuid: uuid, now: now) }
            let op = ReviewOutbox.patch(uuid: uuid)
            await SyncEngine.shared.writeFieldPatch(
                kind: op.kind, path: op.path, body: patch, legacyStars: op.legacyStars
            )
            await refreshReviews(uuid)
        }
        return await Cache.cachedOnly(CacheKey.reviews(uuid))
    }

    /// Delete your stars, text and notes together. Coalesced, so it replaces
    /// every patch still queued for the book — and any pre-upgrade stars write
    /// for it — since it would clear them anyway.
    @discardableResult
    static func deleteReview(uuid: String) async -> BookReviews? {
        await mutateLocalReviews(uuid) { $0 = $0.deletingMine() }
        let op = ReviewOutbox.delete(uuid: uuid)
        await SyncEngine.shared.write(
            kind: op.kind, path: op.path, method: op.method, body: nil, coalesce: true,
            superseding: op.superseding
        )
        await refreshReviews(uuid)
        return await Cache.cachedOnly(CacheKey.reviews(uuid))
    }

    /// Read the book's reviews back after a write. Stored only if nothing has
    /// written the replica since the request went out: two writes in a row
    /// each refresh, and the first one's answer can arrive last, describing
    /// the server before the second landed.
    private static func refreshReviews(_ uuid: String) async {
        let key = CacheKey.reviews(uuid)
        let generation = await OfflineStore.shared.cacheGeneration(key)
        guard await canAdoptServerState(for: key),
              let fresh: BookReviews = try? await APIClient.shared.get("/api/reviews/\(uuid)"),
              await canAdoptServerState(for: key),
              let data = try? JSONEncoder().encode(fresh)
        else { return }
        guard await OfflineStore.shared.cachePut(key, data, ifGeneration: generation) == .stored
        else { return }
        await reviewsAdopted(uuid)(fresh)
    }

    /// Apply a change to the cached reviews in one store step, so a stars tap
    /// and a text save made together can't each start from the same read and
    /// drop the other's field. Starts from `.empty` when nothing is cached
    /// yet, as the journal and highlight lists start from `[]`: a write made
    /// before the first read must still be in the replica after a relaunch.
    ///
    /// Your cached reviews list follows, since a queued write holds it on the
    /// replica too; with no list cached there is nothing to patch.
    static func mutateLocalReviews(
        _ uuid: String, in store: OfflineStore = .shared,
        _ mutate: @escaping @Sendable (inout BookReviews) -> Void
    ) async {
        let stored = await store.cacheUpdate(CacheKey.reviews(uuid)) { data in
            var reviews = data.flatMap { try? JSONDecoder().decode(BookReviews.self, from: $0) }
                ?? .empty
            mutate(&reviews)
            return try? JSONEncoder().encode(reviews)
        }
        guard stored != nil else { return }
        await patchMyReviews(uuid, in: store)
    }

    /// Put your review as the replica's page for `uuid` now holds it in its
    /// place in your cached reviews list. The page is read in the same store
    /// step, so a patch running late can't put back what a newer write
    /// replaced. With no list or page cached there is nothing to patch.
    static func patchMyReviews(_ uuid: String, in store: OfflineStore = .shared) async {
        await store.cacheUpdate(CacheKey.myReviews, reading: CacheKey.reviews(uuid)) { data, page in
            guard let data, let list = try? JSONDecoder().decode([Review].self, from: data),
                  let page, let reviews = try? JSONDecoder().decode(BookReviews.self, from: page)
            else { return nil }
            return try? JSONEncoder().encode(list.replacingReview(of: uuid, with: reviews.mine))
        }
    }

    // MARK: - Read status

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

    /// The stored status the readers' auto transitions decide against.
    ///
    /// The replica answers when a queued write makes it the newest truth, and
    /// again when the server can't be asked; otherwise the server does. `nil`
    /// here means nothing is known, and the caller must stay inert — acting on
    /// a guess could downgrade an unfetched `finished`.
    static func storedReadStatus(uuid: String) async -> ReadStatus? {
        let key = CacheKey.readStatus(uuid)
        let cached: ReadStatusRecord? = await Cache.cachedOnly(key)
        // Same guard as `Cache.live`'s revalidation: with a write queued for
        // this book, the server's answer predates the replica.
        if await Cache.isBlocked(key) { return cached?.status }
        do {
            return try await fetchReadStatus(uuid: uuid).status
        } catch {
            return cached?.status
        }
    }

    static func setReadStatus(uuid: String, status: ReadStatus) async {
        let update = SetReadStatus(bookUUID: uuid, status: status)
        await Cache.write(
            CacheKey.readStatus(uuid),
            ReadStatusRecord(
                bookUUID: uuid, status: status,
                updatedAt: Int64(Date().timeIntervalSince1970),
                finishedAt: status == .finished ? Int64(Date().timeIntervalSince1970) : nil
            )
        )
        for key in [CacheKey.recentProgress, CacheKey.recentAudio] {
            await Cache.mutate(key) { (points: inout [ResumePoint]) in
                points = resumePoints(points, marking: uuid, as: status)
            }
        }
        await SyncEngine.shared.write(
            kind: OpKind.readStatus(uuid), path: "/api/read-status",
            method: "PUT", body: update, coalesce: true
        )
    }

    /// The Continue rail after marking `uuid`: the server's rail leaves out
    /// unread and finished books, so the replica drops every card for it too.
    static func resumePoints(
        _ points: [ResumePoint], marking uuid: String, as status: ReadStatus
    ) -> [ResumePoint] {
        guard status != .reading else { return points }
        return points.filter { $0.record.bookUUID != uuid && $0.book.uuid != uuid }
    }

    // MARK: - Highlights

    static func highlights(uuid: String) -> AsyncThrowingStream<CacheRead<[Highlight]>, Error> {
        Cache.live(CacheKey.highlights(uuid)) {
            try await APIClient.shared.get("/api/highlights/book/\(uuid)")
        }
    }

    /// The annotations this device already holds. The reader draws these on
    /// first paint and folds in anything the server adds afterwards.
    static func localHighlights(uuid: String) async -> [Highlight] {
        await Cache.cachedOnly(CacheKey.highlights(uuid)) ?? []
    }

    /// Create a highlight, offline or not.
    ///
    /// The optimistic row goes into the replica *before* the request, so a
    /// highlight made offline is still there after a relaunch. Writing it only
    /// on the success path is what used to make an offline highlight vanish the
    /// moment the book was closed — it looked fine until then, because the
    /// reader had drawn it into the web view from its own state.
    ///
    /// The caller always gets the local row: it carries the minted `client_id`,
    /// which is what every later op addresses, so a note can hang off the
    /// passage before the create has reached the server at all.
    @discardableResult
    static func createHighlight(_ payload: CreateHighlight) async -> Highlight? {
        let optimistic = payload.optimistic
        await mutateLocalHighlights(payload.bookUUID) { $0.append(optimistic) }
        let landed = await SyncEngine.shared.write(
            kind: OpKind.highlight, path: "/api/highlights", body: payload, coalesce: false
        )
        if landed { await refreshHighlights(payload.bookUUID) }
        return optimistic
    }

    static func setHighlightColor(_ highlight: Highlight, color: HighlightColor) async {
        struct Body: Encodable { let color: HighlightColor }
        let bookUUID = highlight.bookUUID
        await mutateLocalHighlights(bookUUID) { list in
            guard let index = list.firstIndex(where: { $0.id == highlight.id }) else { return }
            list[index].color = color
        }
        let landed = await SyncEngine.shared.write(
            kind: OpKind.highlight, path: "/api/highlights/\(highlight.pathID)/color",
            method: "PATCH", body: Body(color: color), coalesce: false
        )
        if landed { await refreshHighlights(bookUUID) }
    }

    static func setHighlightNote(_ highlight: Highlight, note: String?) async {
        struct Body: Encodable { let note: String? }
        let bookUUID = highlight.bookUUID
        await mutateLocalHighlights(bookUUID) { list in
            guard let index = list.firstIndex(where: { $0.id == highlight.id }) else { return }
            list[index].note = note
        }
        let landed = await SyncEngine.shared.write(
            kind: OpKind.highlight, path: "/api/highlights/\(highlight.pathID)/note",
            method: "PATCH", body: Body(note: note), coalesce: false
        )
        if landed { await refreshHighlights(bookUUID) }
    }

    static func deleteHighlight(_ highlight: Highlight) async {
        let bookUUID = highlight.bookUUID
        await mutateLocalHighlights(bookUUID) { $0.removeAll { $0.id == highlight.id } }
        let landed = await SyncEngine.shared.write(
            kind: OpKind.highlight, path: "/api/highlights/\(highlight.pathID)",
            method: "DELETE", body: nil, coalesce: false
        )
        if landed { await refreshHighlights(bookUUID) }
    }

    /// Change who can see a highlight already made. Direct, never queued: the
    /// create carries the audience chosen with the passage, but a later change
    /// is a decision to publish or withdraw that the server may refuse (the club
    /// isn't reading the book, you've left it), and a refusal has to reach the
    /// reader now rather than surface from the outbox days later. Throws; the
    /// replica changes only once the server has said yes.
    static func setHighlightAudience(_ highlight: Highlight, to target: SetAudience) async throws {
        let _: Empty = try await APIClient.shared.put(
            "/api/highlights/\(highlight.pathID)/audience", body: target
        )
        await patchLocalAudience(highlight.bookUUID, ids: [highlight.id], to: target)
    }

    /// One audience for several highlights in a book, all or nothing. Direct, like one.
    static func setHighlightsAudience(_ highlights: [Highlight], to target: SetAudience) async throws {
        let ids = highlights.map(\.id).filter { !AnnotationID.isPending($0) }
        guard !ids.isEmpty else { return }
        let _: Empty = try await APIClient.shared.put(
            "/api/highlights/audience", body: BulkSetAudience(highlightIds: ids, target: target)
        )
        for uuid in Set(highlights.map(\.bookUUID)) {
            await patchLocalAudience(uuid, ids: Set(ids), to: target)
        }
    }

    private static func patchLocalAudience(_ uuid: String, ids: Set<Int64>, to target: SetAudience) async {
        await mutateLocalHighlights(uuid) { list in
            for index in list.indices where ids.contains(list[index].id) {
                list[index].audience = target.audience
                list[index].audienceClubId = target.audience == .club ? target.clubId : nil
            }
        }
    }

    /// Whether a server list may replace the cached one.
    ///
    /// Same reasoning as `Cache.live`'s guard: with writes still queued the
    /// server's list is missing them by definition, so adopting it drops rows
    /// the outbox hasn't landed. These refreshes run right after a *successful*
    /// mutation, which is exactly when an earlier op can still be waiting.
    ///
    /// Scoped per key for the same reason as that guard — a queued position
    /// write says nothing about whether a highlight list can be trusted.
    ///
    /// Asked twice per refresh, before the request and again before the write.
    /// Checking only up front proves the queue was clear when the request went
    /// out, which is not the question — the question is whether it is clear
    /// when the answer replaces the replica, and a gesture made while the
    /// request was in flight sits exactly in between.
    private static func canAdoptServerState(for key: String) async -> Bool {
        !OutboxScope.isBlocked(key, by: await OfflineStore.shared.pendingKinds())
    }

    private static func refreshHighlights(_ uuid: String) async {
        let key = CacheKey.highlights(uuid)
        guard await canAdoptServerState(for: key),
              let fresh: [Highlight] = try? await APIClient.shared.get("/api/highlights/book/\(uuid)"),
              await canAdoptServerState(for: key)
        else { return }
        await Cache.write(key, fresh)
    }

    /// Apply a change to the cached highlight list for a book.
    ///
    /// This is what keeps the replica honest between the gesture and the sync:
    /// every write goes through it, so the list on disk always reflects what
    /// the reader last saw, whether or not the server has heard about it.
    private static func mutateLocalHighlights(
        _ uuid: String, _ mutate: (inout [Highlight]) -> Void
    ) async {
        var list: [Highlight] = await Cache.cachedOnly(CacheKey.highlights(uuid)) ?? []
        mutate(&list)
        await Cache.write(CacheKey.highlights(uuid), list)
    }

    // MARK: - Bookmarks

    static func bookmarks(uuid: String) -> AsyncThrowingStream<CacheRead<[Bookmark]>, Error> {
        Cache.live(CacheKey.bookmarks(uuid)) {
            try await APIClient.shared.get("/api/bookmarks/book/\(uuid)")
        }
    }

    static func localBookmarks(uuid: String) async -> [Bookmark] {
        await Cache.cachedOnly(CacheKey.bookmarks(uuid)) ?? []
    }

    @discardableResult
    static func createBookmark(_ payload: CreateBookmark) async -> Bookmark? {
        let optimistic = payload.optimistic
        await mutateLocalBookmarks(payload.bookUUID) { $0.append(optimistic) }
        let landed = await SyncEngine.shared.write(
            kind: OpKind.bookmark, path: "/api/bookmarks", body: payload, coalesce: false
        )
        if landed { await refreshBookmarks(payload.bookUUID) }
        return optimistic
    }

    static func deleteBookmark(_ bookmark: Bookmark) async {
        let bookUUID = bookmark.bookUUID
        await mutateLocalBookmarks(bookUUID) { $0.removeAll { $0.id == bookmark.id } }
        let landed = await SyncEngine.shared.write(
            kind: OpKind.bookmark, path: "/api/bookmarks/\(bookmark.pathID)",
            method: "DELETE", body: nil, coalesce: false
        )
        if landed { await refreshBookmarks(bookUUID) }
    }

    private static func refreshBookmarks(_ uuid: String) async {
        let key = CacheKey.bookmarks(uuid)
        guard await canAdoptServerState(for: key),
              let fresh: [Bookmark] = try? await APIClient.shared.get("/api/bookmarks/book/\(uuid)"),
              await canAdoptServerState(for: key)
        else { return }
        await Cache.write(key, fresh)
    }

    private static func mutateLocalBookmarks(
        _ uuid: String, _ mutate: (inout [Bookmark]) -> Void
    ) async {
        var list: [Bookmark] = await Cache.cachedOnly(CacheKey.bookmarks(uuid)) ?? []
        mutate(&list)
        await Cache.write(CacheKey.bookmarks(uuid), list)
    }

    // MARK: - Journals

    static func journals(uuid: String) -> AsyncThrowingStream<CacheRead<[JournalEntry]>, Error> {
        Cache.live(CacheKey.journals(uuid)) {
            try await APIClient.shared.get("/api/journals/book/\(uuid)")
        }
    }

    @discardableResult
    static func createJournal(
        _ payload: CreateJournalEntry, author: UserSummary?
    ) async -> JournalEntry? {
        let optimistic = optimisticJournalEntry(for: payload, author: author)
        await mutateLocalJournals(payload.bookUUID) { $0.insert(optimistic, at: 0) }
        let landed = await SyncEngine.shared.write(
            kind: OpKind.journal, path: "/api/journals", body: payload, coalesce: false
        )
        if landed { await refreshJournals(payload.bookUUID) }
        return optimistic
    }

    /// The optimistic record shown the instant a journal entry is created,
    /// before the outbox has landed the write or the server has rendered the
    /// markdown. Display name + avatar match what the server's re-read will
    /// say, so the card doesn't flicker to a different identity; a local
    /// markdown renderer here would only disagree with the real one, so the
    /// body stays as the source until the server has rendered it.
    static func optimisticJournalEntry(
        for payload: CreateJournalEntry, author: UserSummary?
    ) -> JournalEntry {
        JournalEntry(
            id: AnnotationID.pending(),
            bookUUID: payload.bookUUID,
            authorId: author?.id ?? 0,
            authorName: author?.display ?? "You",
            authorHasAvatar: author?.hasAvatar ?? false,
            bodyMd: payload.bodyMd,
            bodyHtml: "",
            progress: payload.progress,
            status: payload.status,
            clientID: payload.clientID,
            createdAt: payload.clientCreatedAt,
            updatedAt: payload.clientCreatedAt
        )
    }

    static func updateJournal(_ entry: JournalEntry, payload: UpdateJournalEntry) async {
        let bookUUID = entry.bookUUID
        await mutateLocalJournals(bookUUID) { list in
            guard let index = list.firstIndex(where: { $0.id == entry.id }) else { return }
            list[index].bodyMd = payload.bodyMd
            list[index].progress = payload.progress
            if let status = payload.status { list[index].status = status }
            list[index].updatedAt = Int64(Date().timeIntervalSince1970)
        }
        let landed = await SyncEngine.shared.write(
            kind: OpKind.journal, path: "/api/journals/\(entry.pathID)",
            method: "PATCH", body: payload, coalesce: false
        )
        // The refresh is what replaces the locally-patched row with the one the
        // server rendered the markdown for.
        if landed { await refreshJournals(bookUUID) }
    }

    static func deleteJournal(_ entry: JournalEntry) async {
        let bookUUID = entry.bookUUID
        await mutateLocalJournals(bookUUID) { $0.removeAll { $0.id == entry.id } }
        let landed = await SyncEngine.shared.write(
            kind: OpKind.journal, path: "/api/journals/\(entry.pathID)",
            method: "DELETE", body: nil, coalesce: false
        )
        if landed { await refreshJournals(bookUUID) }
    }

    private static func refreshJournals(_ uuid: String) async {
        let key = CacheKey.journals(uuid)
        guard await canAdoptServerState(for: key),
              let fresh: [JournalEntry] = try? await APIClient.shared.get("/api/journals/book/\(uuid)"),
              await canAdoptServerState(for: key)
        else { return }
        await Cache.write(key, fresh)
    }

    private static func mutateLocalJournals(
        _ uuid: String, _ mutate: (inout [JournalEntry]) -> Void
    ) async {
        var list: [JournalEntry] = await Cache.cachedOnly(CacheKey.journals(uuid)) ?? []
        mutate(&list)
        await Cache.write(CacheKey.journals(uuid), list)
    }

    // MARK: - Shelves

    // The shelf reads guard writes: a favorite toggle patches them in place,
    // and a read already out when it lands would put the old flag back.
    static func shelves() -> AsyncThrowingStream<CacheRead<[ShelfSummary]>, Error> {
        Cache.live(CacheKey.shelves, guardsWrites: true) {
            try await fetchShelves()
        }
    }

    /// `GET /api/shelves`, minus any shelf this app can't read: an older server still
    /// lists wishlists, and one unreadable kind mustn't blank every shelf surface.
    private static func fetchShelves() async throws -> [ShelfSummary] {
        let list: ShelfSummaryList = try await APIClient.shared.get("/api/shelves")
        return list.shelves
    }

    /// Shelves paired with the first few covers on each.
    ///
    /// `GET /api/shelves` carries only a count, so the artwork needs one page
    /// read per shelf. They run concurrently and the whole set is cached as a
    /// unit, which keeps this to a single round of requests on a cold open and
    /// none at all on a warm one.
    static func shelfPreviews() -> AsyncThrowingStream<CacheRead<[ShelfPreview]>, Error> {
        Cache.live(CacheKey.shelfPreviews, guardsWrites: true) {
            let shelves = try await fetchShelves()

            return await withTaskGroup(of: (Int, ShelfPreview).self) { group in
                for (index, shelf) in shelves.enumerated() {
                    group.addTask {
                        guard shelf.bookCount > 0,
                              let page: ShelfPage = try? await APIClient.shared
                                  .get("/api/shelves/\(shelf.id)/page")
                        else { return (index, ShelfPreview(shelf: shelf, covers: [])) }
                        return (
                            index,
                            ShelfPreview(shelf: shelf, covers: Array(page.books.prefix(4)))
                        )
                    }
                }
                // Task groups complete out of order; restore the server's
                // ordering so the rail doesn't reshuffle between loads.
                var collected: [(Int, ShelfPreview)] = []
                for await result in group { collected.append(result) }
                return collected.sorted { $0.0 < $1.0 }.map(\.1)
            }
        }
    }

    static func shelf(id: Int64) -> AsyncThrowingStream<CacheRead<Shelf>, Error> {
        Cache.live(CacheKey.shelf(id), guardsWrites: true) {
            try await APIClient.shared.get("/api/shelves/\(id)")
        }
    }

    /// A shelf's members, narrowed by the library filter when it has clauses.
    static func shelfBooks(
        id: Int64, filter: [FilterClause] = []
    ) -> AsyncThrowingStream<CacheRead<ShelfPage>, Error> {
        Cache.live(CacheKey.shelfPage(id, filter: filter)) {
            try await APIClient.shared.get("/api/shelves/\(id)/page", query: shelfPageQuery(filter))
        }
    }

    /// The shelf page's query: `?filter=` when the filter has clauses, else nothing.
    static func shelfPageQuery(_ filter: [FilterClause]) -> [String: String?] {
        guard let clauses = FilterClause.queryValue(filter) else { return [:] }
        return ["filter": clauses]
    }

    /// Forget a shelf's cached members, filtered copies included.
    static func dropShelfPages(_ id: Int64) async {
        await dropShelfPages(id, in: .shared)
    }

    /// `dropShelfPages(_:)` over any store, so the drop is testable against a scratch replica.
    static func dropShelfPages(_ id: Int64, in store: OfflineStore) async {
        await store.cacheDelete(CacheKey.shelfPage(id))
        await store.cacheDeletePrefix(CacheKey.shelfPageFilteredPrefix(id))
    }

    /// Forget every page keyed on a shelf clause, on the library or any shelf:
    /// the clause reads shelf membership, so a write that moves it stales them.
    static func dropShelfClausePages() async {
        await dropShelfClausePages(in: .shared)
    }

    /// `dropShelfClausePages()` over any store, for the same reason.
    static func dropShelfClausePages(in store: OfflineStore) async {
        await store.cacheDeletePrefix(CacheKey.libraryPagePrefix, containing: CacheKey.shelfClauseMarker)
        await store.cacheDeletePrefix("shelf_page:", containing: CacheKey.shelfClauseMarker)
    }

    /// Before a membership write: a filtered copy of the shelf can't be patched
    /// truthfully, since whether a book belongs under a filter is the server's
    /// to say, and every page keyed on a shelf clause reads this membership.
    private static func dropPagesAMembershipWriteStales(_ shelfId: Int64) async {
        await OfflineStore.shared.cacheDeletePrefix(CacheKey.shelfPageFilteredPrefix(shelfId))
        await dropShelfClausePages()
    }

    /// Create a shelf. The one write here that genuinely needs the server.
    ///
    /// A shelf has no client-minted identity the way an annotation does, and
    /// everything that follows a create — adding books, a smart shelf's rule —
    /// is keyed on the id the server assigns. Queueing the create would mean
    /// queueing every subsequent op against an id that doesn't exist yet, so
    /// this surfaces the failure instead of pretending.
    @discardableResult
    static func createShelf(_ payload: CreateShelfRequest) async throws -> Shelf {
        let shelf: Shelf = try await APIClient.shared.post("/api/shelves", body: payload)
        await shelvesChanged()
        return shelf
    }

    /// Rename a shelf, change its visibility or description, or replace a
    /// smart shelf's rules. Direct, like the create: a second reader — or an
    /// admin — can change the same shelf while this device is away, and a
    /// week-old rename replayed over theirs is a surprise nobody asked for.
    /// Rule 08 keeps configuration out of the outbox for exactly that reason.
    @discardableResult
    static func updateShelf(id: Int64, _ payload: UpdateShelfRequest) async throws -> Shelf {
        let shelf: Shelf = try await APIClient.shared.patch("/api/shelves/\(id)", body: payload)
        await OfflineStore.shared.cacheDelete(CacheKey.shelf(id))
        // A rule change recomputes membership on the server, and the cached
        // page is the only copy an offline open would show.
        await dropShelfPages(id)
        await shelvesChanged()
        return shelf
    }

    /// Favorite a shelf, or stop, for the signed-in reader. Direct and never
    /// queued: rule 08 keeps configuration out of the outbox, so the toggle is
    /// disabled offline rather than replayed later. The cached lists take the
    /// new flag at once and the mounted ones re-read — the rail and lists
    /// only, since no shelf's membership moved.
    static func setFavorite(id: Int64, _ favorite: Bool) async throws {
        let path = "/api/shelves/\(id)/favorite"
        let _: Empty = favorite
            ? try await APIClient.shared.put(path, body: Empty())
            : try await APIClient.shared.delete(path)
        await markFavoriteLocally(id: id, favorite)
        await MainActor.run {
            ReplicaInvalidations.shared.note(keys: [ReplicaInvalidations.shelfFavorites])
        }
    }

    /// Put the flag on every cached copy of the shelf, each in one store step.
    /// A write the guarded shelf reads see, so an answer fetched before it is
    /// refused rather than stored over it.
    static func markFavoriteLocally(
        id: Int64, _ favorite: Bool, in store: OfflineStore = .shared
    ) async {
        await updateCached(CacheKey.shelves, in: store) { (shelves: inout [ShelfSummary]) in
            ShelfFavorite.mark(&shelves, id: id, favorite)
        }
        await updateCached(CacheKey.shelfPreviews, in: store) { (previews: inout [ShelfPreview]) in
            ShelfFavorite.mark(&previews, id: id, favorite)
        }
        await updateCached(CacheKey.shelf(id), in: store) { (shelf: inout Shelf) in
            shelf.favorite = favorite
        }
    }

    /// `Cache.mutate` over any store, read and written in one actor step.
    private static func updateCached<T: Codable & Sendable>(
        _ key: String, in store: OfflineStore, _ change: @escaping @Sendable (inout T) -> Void
    ) async {
        await store.cacheUpdate(key) { data in
            guard let data, var value = try? JSONDecoder().decode(T.self, from: data) else { return nil }
            change(&value)
            return try? JSONEncoder().encode(value)
        }
    }

    /// Delete a shelf. Unlike a create this has a real server id to name, so it
    /// queues like any other write and applies on reconnect.
    static func deleteShelf(id: Int64) async {
        await OfflineStore.shared.cacheDelete(CacheKey.shelf(id))
        await dropShelfPages(id)
        await dropShelfClausePages()
        // Splice the shelf out of the cached lists rather than dropping them.
        // Dropping was fine online, where a refetch follows immediately, but
        // offline it left the Shelves tab with no replica and nothing to fetch
        // — so deleting one shelf blanked all of them, and the empty state read
        // as "you have no shelves" until the device reconnected.
        await removeShelfLocally(id)
        let landed = await SyncEngine.shared.write(
            kind: OpKind.shelfMembership, path: "/api/shelves/\(id)",
            method: "DELETE", body: nil, coalesce: false
        )
        if landed { await invalidateShelves() }
    }

    /// Splice the shelf out of the cached lists, each in one store step.
    static func removeShelfLocally(_ id: Int64, in store: OfflineStore = .shared) async {
        await updateCached(CacheKey.shelves, in: store) { (shelves: inout [ShelfSummary]) in
            shelves.removeAll { $0.id == id }
        }
        await updateCached(CacheKey.shelfPreviews, in: store) { (previews: inout [ShelfPreview]) in
            previews.removeAll { $0.shelf.id == id }
        }
    }

    static func addBooks(shelfId: Int64, uuids: [String]) async {
        struct Body: Encodable {
            let bookUUIDs: [String]
            enum CodingKeys: String, CodingKey { case bookUUIDs = "book_uuids" }
        }
        let body = Body(bookUUIDs: uuids)
        // Before the request, so the checkmark is right whether or not it
        // lands. Without this an add made offline read as unchecked on the next
        // visit, inviting a second tap that queues a duplicate.
        for uuid in uuids {
            await mutateShelfMembership(uuid) { $0.insert(shelfId) }
        }
        await addBooksLocally(shelfId: shelfId, uuids: uuids)
        await dropPagesAMembershipWriteStales(shelfId)
        let landed = await SyncEngine.shared.write(
            kind: OpKind.shelfMembership, path: "/api/shelves/\(shelfId)/books",
            body: body, coalesce: false
        )
        if landed {
            await invalidateShelves()
            await dropShelfPages(shelfId)
        }
    }

    /// Put the books on the cached shelf page and bump the counts.
    ///
    /// The remove path has spliced the page since it was written; the add path
    /// only ever ticked the checkmark, so a book added offline was checked on
    /// its own screen and absent from the shelf it had just been added to.
    private static func addBooksLocally(shelfId: Int64, uuids: [String]) async {
        var added: [Book] = []
        for uuid in uuids {
            guard let book = await bookForResume(uuid) else { continue }
            added.append(book)
        }
        guard !added.isEmpty else { return }
        await Cache.mutate(CacheKey.shelfPage(shelfId)) { (page: inout ShelfPage) in
            let known = Set(page.books.map(\.uuid))
            page.books.append(contentsOf: added.filter { !known.contains($0.uuid) })
        }
        await adjustShelfCount(shelfId, by: added.count)
    }

    static func removeBook(shelfId: Int64, uuid: String) async {
        await mutateShelfMembership(uuid) { $0.remove(shelfId) }
        // The page can be filtered locally, so a shelf still reads correctly
        // offline instead of being dropped and coming back empty.
        var removed = false
        await Cache.mutate(CacheKey.shelfPage(shelfId)) { (page: inout ShelfPage) in
            let before = page.books.count
            page.books.removeAll { $0.uuid == uuid }
            removed = page.books.count < before
        }
        if removed { await adjustShelfCount(shelfId, by: -1) }
        await dropPagesAMembershipWriteStales(shelfId)
        let landed = await SyncEngine.shared.write(
            kind: OpKind.shelfMembership, path: "/api/shelves/\(shelfId)/books/\(uuid)",
            method: "DELETE", body: nil, coalesce: false
        )
        if landed {
            await invalidateShelves()
            await dropShelfPages(shelfId)
        }
    }

    /// Keep the "N books" on the shelf lists in step with a membership change,
    /// so a shelf edited offline doesn't read as the count it had beforehand.
    /// Each list in one store step, so a favorite landing alongside survives.
    static func adjustShelfCount(_ shelfId: Int64, by delta: Int, in store: OfflineStore = .shared) async {
        await updateCached(CacheKey.shelves, in: store) { (shelves: inout [ShelfSummary]) in
            guard let index = shelves.firstIndex(where: { $0.id == shelfId }) else { return }
            shelves[index].bookCount = max(0, shelves[index].bookCount + Int64(delta))
        }
        await updateCached(CacheKey.shelfPreviews, in: store) { (previews: inout [ShelfPreview]) in
            guard let index = previews.firstIndex(where: { $0.shelf.id == shelfId }) else { return }
            previews[index].shelf.bookCount = max(0, previews[index].shelf.bookCount + Int64(delta))
        }
    }

    private static func mutateShelfMembership(
        _ uuid: String, _ mutate: (inout Set<Int64>) -> Void
    ) async {
        let key = CacheKey.shelvesContaining(uuid)
        guard var ids: [Int64] = await Cache.cachedOnly(key) else { return }
        var set = Set(ids)
        mutate(&set)
        ids = set.sorted()
        await Cache.write(key, ids)
    }

    /// Which shelves currently hold `uuid`.
    ///
    /// One request. This used to fan out over every visible shelf's page — a
    /// request per shelf, on every book screen opened — because the server had
    /// no endpoint for the question. It does now; the fan-out survives only as
    /// the fallback for a server too old to answer, since the app is deployed
    /// separately from the instance it points at.
    ///
    /// This also used to refuse to cache, on the grounds that a stale checkmark
    /// invites a toggle that silently no-ops. But refusing didn't avoid the
    /// stale answer, it produced a *worse* one: offline the whole set came back
    /// empty, so every shelf the book was already on read as unchecked, and
    /// tapping one queued an add that the server would reject as a duplicate.
    /// A remembered answer is right far more often than a blank one, and the
    /// live read corrects it a moment later.
    static func shelvesContaining(uuid: String) -> AsyncThrowingStream<CacheRead<[Int64]>, Error> {
        Cache.live(CacheKey.shelvesContaining(uuid)) {
            do {
                return try await APIClient.shared.get("/api/shelves/containing/\(uuid)")
            } catch APIError.http(status: 404, _) {
                return await shelvesContainingByScan(uuid: uuid)
            }
        }
    }

    /// The smart shelves whose rules match the book right now. Apart from
    /// `shelvesContaining` because a smart shelf's membership can't be toggled.
    static func smartShelvesContaining(uuid: String) -> AsyncThrowingStream<CacheRead<[Int64]>, Error> {
        Cache.live(CacheKey.smartShelvesContaining(uuid)) {
            try await APIClient.shared.get("/api/shelves/containing/\(uuid)/smart")
        }
    }

    /// Pre-endpoint fallback: read every manual shelf's page and look. Smart
    /// shelves are skipped — their membership is derived and can't be toggled.
    private static func shelvesContainingByScan(uuid: String) async -> [Int64] {
        guard let all = try? await fetchShelves() else {
            return []
        }
        let manual = all.filter { $0.kind == .manual }

        return await withTaskGroup(of: Int64?.self) { group in
            for shelf in manual {
                group.addTask {
                    guard let page: ShelfPage = try? await APIClient.shared
                        .get("/api/shelves/\(shelf.id)/page")
                    else { return nil }
                    return page.books.contains { $0.uuid == uuid } ? shelf.id : nil
                }
            }
            var found: [Int64] = []
            for await id in group { if let id { found.append(id) } }
            return found.sorted()
        }
    }

    static func previewRule(_ request: RulePreviewRequest) async throws -> RulePreview {
        try await APIClient.shared.post("/api/shelves/preview", body: request)
    }

    private static func invalidateShelves() async {
        await OfflineStore.shared.cacheDelete(CacheKey.shelves)
        await OfflineStore.shared.cacheDelete(CacheKey.shelfPreviews)
    }

    /// Drop the cached shelf lists after a direct write and have the mounted
    /// ones re-read — the outbox announces its own writes, never these.
    static func shelvesChanged() async {
        await invalidateShelves()
        await MainActor.run {
            ReplicaInvalidations.shared.note(keys: [CacheKey.shelves, CacheKey.shelfPreviews])
        }
    }

    /// The server no longer has this shelf for this reader — deleted, or
    /// unshared, somewhere else. Forget every cached trace, so no card keeps
    /// offering it.
    static func forgetShelf(id: Int64) async {
        await OfflineStore.shared.cacheDelete(CacheKey.shelf(id))
        await dropShelfPages(id)
        await removeShelfLocally(id)
        await MainActor.run {
            ReplicaInvalidations.shared.note(keys: [CacheKey.shelves, CacheKey.shelfPreviews])
        }
    }

    // MARK: - Wishlist

    /// The caller's wishlist entry for a book, or `nil` when not tracked.
    /// Adds (the scan flow, the Wishlists Add sheet) fail rule 08's test 3 — the
    /// payload comes from the server's lookup — so they never queue offline.
    static func wishlistEntry(uuid: String) -> AsyncThrowingStream<CacheRead<WishlistEntry?>, Error> {
        Cache.live(CacheKey.wishlistEntry(uuid)) {
            try await APIClient.shared.get("/api/physical/\(uuid)/wishlist")
        }
    }

    /// Stop tracking a book on the caller's wishlist. Direct call, never
    /// queued — the caller surfaces the failure.
    ///
    /// A removal names its target with a uuid it already holds, so on its own
    /// it would pass rule 08's four tests. Its other half wouldn't: the add is
    /// what fails test 3, and a queue that accepts one direction of a toggle
    /// but not the other is a worse contract than an online-only pair — you
    /// could clear the wishlist on a plane and not put anything back. The
    /// control is disabled while offline, per the rule's corollary.
    ///
    /// Returns whether the book itself went with the entry — a wishlist-only
    /// book nobody else wants has no reason left to exist, and the screen
    /// showing it has to leave.
    static func removeWishlistEntry(uuid: String) async throws -> Bool {
        let removal: WishlistRemoval = try await APIClient.shared.delete("/api/physical/\(uuid)/wishlist")
        // Record "not tracked" rather than dropping the key: an absent replica
        // makes the next read throw offline, and the answer is now known.
        await Cache.write(CacheKey.wishlistEntry(uuid), WishlistEntry?.none)
        if removal.bookDeleted {
            // The purged book would otherwise linger on its cached detail and on cached library and shelf pages.
            await OfflineStore.shared.cacheDelete(CacheKey.book(uuid))
            await UploadService.invalidateLibrary()
        }
        await shelvesChanged()
        return removal.bookDeleted
    }

    /// The caller's wishlist entry read straight from the server, bypassing the
    /// replica: the Add sheet needs the live answer to decide whether Undo is safe.
    static func wishlistEntryNow(uuid: String) async throws -> WishlistEntry? {
        try await APIClient.shared.get("/api/physical/\(uuid)/wishlist")
    }

    /// Wishlist a library book or a provider's record (`POST /api/scan/wishlist`);
    /// the book's uuid. Direct call, never queued — the payload comes from a lookup.
    static func addScannedToWishlist(_ request: WishlistAddRequest) async throws -> String {
        let ref: BookRef = try await APIClient.shared.post("/api/scan/wishlist", body: request)
        // The reply carries no entry, so forget the cached one rather than write a guess.
        await OfflineStore.shared.cacheDelete(CacheKey.wishlistEntry(ref.bookUUID))
        await shelvesChanged()
        return ref.bookUUID
    }

    /// Put a library book on the caller's wishlist (Undo of a remove). Direct
    /// call, never queued — same contract as `removeWishlistEntry`, with the
    /// same cache and shelf invalidations.
    static func addWishlistEntry(uuid: String) async throws {
        let entry: WishlistEntry = try await APIClient.shared.post("/api/physical/\(uuid)/wishlist", body: Empty())
        await Cache.write(CacheKey.wishlistEntry(uuid), Optional(entry))
        await shelvesChanged()
    }

    // MARK: - Household wishlists

    /// Every reader and the size of their wishlists. Online-only, like the
    /// lists: another reader's wishlist is never mirrored on this device.
    static func wishlistReaders() async throws -> WishlistReaders {
        try await APIClient.shared.get("/api/wishlists/readers")
    }

    /// The books on `scope`'s wishlist, newest add first.
    static func wishlists(scope: WishlistScope) async throws -> [WishlistBook] {
        try await APIClient.shared.get("/api/wishlists", query: ["user": scope.userParam])
    }

    // MARK: - Stats

    /// The reader's stats over `range`.
    ///
    /// Declares this device's UTC offset, which is what the server cuts every
    /// day boundary in the answer on — the heatmap, the streak, both daily
    /// goals, and where the window itself opens (rule 10). Without it the
    /// server falls back to the offset of the reader's most recent session,
    /// which is where they last read rather than where they are.
    ///
    /// The **cache key stays `range` alone**, deliberately. Keying it on the
    /// offset too would be more correct after a flight — the stale entry would
    /// miss instead of briefly showing yesterday's boundary — but it would also
    /// leave the reader with nothing at all to show offline in the new zone,
    /// and this app is local-first. `Cache.live` corrects it as soon as the
    /// live read lands.
    static func stats(
        range: StatsRange, subject: StatsSubject = .you
    ) -> AsyncThrowingStream<CacheRead<StatsSummary>, Error> {
        statsReads(range: range, subject: subject) {
            try await APIClient.shared.get(
                "/api/stats", query: statsQuery(range: range, userID: subject.userID)
            )
        }
    }

    /// Routing seam: `subject.cacheKey(range)` sends `.you` through the
    /// replica as always, and sends another reader straight to the server —
    /// their stats must never be read from or written to `CacheKey.stats`.
    static func statsReads(
        range: StatsRange, subject: StatsSubject,
        fetch: @escaping @Sendable () async throws -> StatsSummary
    ) -> AsyncThrowingStream<CacheRead<StatsSummary>, Error> {
        guard let key = subject.cacheKey(range) else { return Cache.uncached(fetch: fetch) }
        return Cache.live(key, fetch: fetch)
    }

    /// The `/api/stats` query: this device's UTC offset always, and `user_id`
    /// only when asking about another reader — omitted rather than sent
    /// blank, so the server's `Option<i64>` sees "not asked" for your own.
    static func statsQuery(range: StatsRange, userID: Int64?) -> [String: String?] {
        var query: [String: String?] = [
            "range": range.rawValue,
            "utc_offset_minutes": localOffsetQuery(),
        ]
        if let userID { query["user_id"] = String(userID) }
        return query
    }

    /// This device's UTC offset as a query value, for the stats reads and the
    /// goal writes.
    ///
    /// Shared so the reads and the writes cannot come to declare different
    /// places: a goal save answers with today's progress, so a write that named
    /// a different day than the read it replaces would appear to move the
    /// ground it measures.
    private static func localOffsetQuery() -> String {
        String(SessionReport.localOffsetMinutes())
    }

    /// Every household reader currently sharing, "you" first. Online only: a
    /// cached list would offer choices that then fail offline, and it would
    /// mean persisting other people's names on this device for no benefit.
    static func householdReaders() async throws -> [HouseholdReader] {
        try await APIClient.shared.get("/api/users")
    }

    /// How big the library is in words, pages, and hours of audio.
    ///
    /// Its own read rather than a field on `stats` — the answer is
    /// library-wide and only moves on a reindex, so folding it in would
    /// re-fetch it on every range change.
    static func librarySize() -> AsyncThrowingStream<CacheRead<LibrarySize>, Error> {
        Cache.live(CacheKey.librarySize) {
            try await APIClient.shared.get("/api/library-size")
        }
    }

    /// Set, change (`target`), or clear (`nil`) the caller's annual reading
    /// goal, returning the server's recomputed goal.
    ///
    /// Rule 08 test 1: a goal is account configuration — set rarely and
    /// deliberately, and a replay days later would silently reset a target the
    /// reader has since raised. So this is a direct call that `throws`, never a
    /// queued op, and the control is disabled while offline.
    static func setReadingGoal(target: Int64?) async throws -> ReadingGoal? {
        let goal: ReadingGoal? = try await APIClient.shared.put(
            "/api/stats/goal",
            query: ["utc_offset_minutes": localOffsetQuery()],
            body: ReadingGoalUpdate(target: target)
        )
        // Every cached summary carries the goal, not just the range the picker
        // happens to be on, so all four are now behind.
        for range in StatsRange.allCases {
            await OfflineStore.shared.cacheDelete(CacheKey.stats(range))
        }
        return goal
    }

    /// Set, change (`target`), or clear (`nil`) one of the caller's standing
    /// daily goals, returning **both** kinds with today's progress recomputed.
    ///
    /// The server answers with the whole `DailyGoals` object rather than the
    /// one kind that moved, so the card redraws from one response instead of
    /// following a save with a read that could observe a different day.
    ///
    /// Rule 08 test 1, exactly as `setReadingGoal`: a daily target is account
    /// configuration — set rarely and deliberately — so this is a direct call
    /// that `throws` and never a queued op, and the control that reaches it is
    /// disabled while offline. The write path is **per kind**, so adopting two
    /// goals is two calls and each can fail on its own.
    static func setDailyGoal(kind: DailyGoalKind, target: Int64?) async throws -> DailyGoals {
        let goals: DailyGoals = try await APIClient.shared.put(
            "/api/stats/goal/daily",
            query: ["utc_offset_minutes": localOffsetQuery()],
            body: DailyGoalUpdate(kind: kind, target: target)
        )
        // Every cached summary carries the daily goals, not just the range the
        // picker happens to be on, so all four are now behind.
        for range in StatsRange.allCases {
            await OfflineStore.shared.cacheDelete(CacheKey.stats(range))
        }
        return goals
    }

    /// What the library is made of — format, language, publisher, decade, and
    /// genre mix. Its own read for the same reason `librarySize` is.
    static func libraryComposition() -> AsyncThrowingStream<CacheRead<LibraryComposition>, Error> {
        Cache.live(CacheKey.libraryComposition) {
            try await APIClient.shared.get("/api/library-composition")
        }
    }

    /// One page of the reader's own session log, newest sitting first. `book`
    /// scopes it to a single book; `before` is the previous page's
    /// `nextBefore`, echoed back verbatim.
    ///
    /// A direct read rather than a `Cache.live` one: a page is keyed by a
    /// cursor the device only learns from the page before it, so a cached
    /// page one would be the only thing a reader could ever see offline. The
    /// section surfaces the error instead.
    static func sessionLog(book: String? = nil, before: String? = nil) async throws
        -> SessionLogPage
    {
        try await APIClient.shared.get(
            "/api/stats/sessions", query: ["book": book, "before": before])
    }

    /// A book's whole session log, replica first, so a page reopened offline still
    /// has its sittings. A single book's log is small, dozens of sittings and not
    /// thousands, and the cap keeps a pathological one from looping forever. A
    /// failed page fails the read, rather than storing a partial list as the whole.
    static func bookSessions(
        uuid: String
    ) -> AsyncThrowingStream<CacheRead<[SessionLogEntry]>, Error> {
        Cache.live(CacheKey.bookSessions(uuid)) {
            var entries: [SessionLogEntry] = []
            var before: String?
            for _ in 0..<12 {
                let page = try await sessionLog(book: uuid, before: before)
                entries += page.entries
                guard let next = page.nextBefore else { break }
                before = next
            }
            return entries
        }
    }

    // MARK: - Offline prefetch

    /// Pull down everything a book needs to be *usable* with no network: where
    /// you are in it, what you've marked in it, and what you've written about
    /// it.
    ///
    /// Taking a book offline used to mean the file and its cover, and nothing
    /// else. The replica only holds what a screen has already asked for, so
    /// for a book downloaded from the shelf and never opened on this device
    /// that was nothing — download it, go offline, open it, and it started at
    /// the beginning with no highlights, however far along you were on another
    /// device. The file was the one part that had never been the problem.
    ///
    /// Best-effort by construction: each leg is a `live` read whose failure is
    /// dropped, so a server that goes away mid-prefetch costs only whatever it
    /// hadn't reached yet. Runs alongside the transfer rather than gating it.
    static func prefetchForOffline(uuid: String) async {
        await withTaskGroup(of: Void.self) { group in
            group.addTask { for await _ in progress(uuid: uuid, format: .epub).values() {} }
            group.addTask { for await _ in progress(uuid: uuid, format: .audio).values() {} }
            group.addTask { for await _ in highlights(uuid: uuid).values() {} }
            group.addTask { for await _ in bookmarks(uuid: uuid).values() {} }
            group.addTask { for await _ in journals(uuid: uuid).values() {} }
            group.addTask { for await _ in reviews(uuid: uuid).values() {} }
            group.addTask { for await _ in readStatus(uuid: uuid).values() {} }
        }
    }
}

/// How a book's review writes queue, named in one place so the suite can pin
/// that both absorb the book's pre-review `rating:` op rather than race it.
enum ReviewOutbox {
    struct Write: Equatable {
        let kind: String
        let path: String
        let method: String
        /// A stars write a patch folds in as its oldest value.
        let legacyStars: String?
        /// Kinds whose pending ops this write drops.
        let superseding: [String]
    }

    static func patch(uuid: String) -> Write {
        Write(
            kind: OpKind.review(uuid), path: "/api/reviews/\(uuid)", method: "PATCH",
            legacyStars: OpKind.rating(uuid), superseding: []
        )
    }

    static func delete(uuid: String) -> Write {
        Write(
            kind: OpKind.review(uuid), path: "/api/reviews/\(uuid)", method: "DELETE",
            legacyStars: nil, superseding: [OpKind.rating(uuid)]
        )
    }
}

// MARK: - Cross-format sync (rule 08: configuration-shaped — never queued)

extension UserDataService {
    /// The mapped "resume in the other format" candidate. A plain network
    /// read — no cache, no offline fallback: a prompt that can't be
    /// fetched is a prompt that doesn't appear.
    static func crossFormatResume(
        uuid: String,
        target: ProgressFormat
    ) async throws -> CrossFormatResume {
        try await APIClient.shared.get(
            "/api/books/\(uuid)/cross-format-resume",
            query: ["target": target.rawValue]
        )
    }

    /// Alignment payload for the sheet — network-only, like the resume read.
    static func alignment(uuid: String) async throws -> AlignmentView {
        try await APIClient.shared.get("/api/books/\(uuid)/alignment")
    }

    /// Confirm (or re-confirm) the cross-format link. Rule 08 test 1: this
    /// is per-user configuration — a deliberate declaration versioned by
    /// the server-side audio snapshot — so it calls the API directly and
    /// fails visibly offline; it must never queue.
    static func confirmCrossFormatLink(
        uuid: String,
        mode: CrossFormatLinkMode,
        primaryBookFileID: Int64?
    ) async throws {
        let body = ConfirmCrossFormatLink(
            bookUUID: uuid,
            mode: mode,
            primaryBookFileID: primaryBookFileID,
            audioOrder: nil
        )
        let _: Empty = try await APIClient.shared.post(
            "/api/books/\(uuid)/cross-format-link",
            body: body
        )
    }

    /// Turn sync off. Same never-queued contract as the confirm.
    static func unlinkCrossFormat(uuid: String) async throws {
        let _: Empty = try await APIClient.shared.delete("/api/books/\(uuid)/cross-format-link")
    }

    /// Flip follow mode on an existing link — whether opening one format
    /// jumps to the spot the other reached. Off keeps the alignment the
    /// reader confirmed and only stops the jumps; `unlinkCrossFormat` is
    /// what discards it. Same never-queued contract as the confirm (rule 08
    /// test 1). 409 when there is no link to flip.
    static func setCrossFormatFollow(uuid: String, enabled: Bool) async throws {
        let _: Empty = try await APIClient.shared.post(
            "/api/books/\(uuid)/cross-format-follow",
            body: SetFollowMode(enabled: enabled)
        )
    }

    /// A "synced here" declaration: records the declaring surface's own
    /// position as a user anchor, leaving an existing link's follow setting
    /// alone. Rule 08: a deferred declaration would calibrate positions
    /// that no longer correspond — direct call only, disabled offline.
    static func declareSyncPoint(_ decl: DeclareSyncPoint) async throws {
        let _: Empty = try await APIClient.shared.post(
            "/api/books/\(decl.bookUUID)/sync-point",
            body: decl
        )
    }
}
