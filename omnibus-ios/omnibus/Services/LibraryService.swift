//  LibraryService.swift
//  Reads over the library, discovery, and search surfaces.
//
//  Every read is a
//  `Cache.live` stream: the replica paints immediately and the server's answer
//  follows if it differs, so a cold launch offline is indistinguishable from a
//  warm one until something actually needs the network.

import Foundation

/// Declaration order is the picker's order, and mirrors the web toolbar's
/// `SORT_KEYS`. Raw values are the shared wire vocabulary
/// (`shared/src/view_prefs.rs`), so a new case must be added there first.
enum SortKey: String, CaseIterable, Codable, Sendable {
    case title
    case author
    case series
    case recentlyInteracted = "recently_interacted"
    case lastUpdated = "last_updated"
    case newestAdded = "newest_added"

    var label: String {
        switch self {
        case .title: "Title"
        case .author: "Author"
        case .series: "Series"
        case .recentlyInteracted: "Recently interacted"
        case .lastUpdated: "Last updated"
        case .newestAdded: "Newest added"
        }
    }
}

enum SortDirection: String, Codable, Sendable {
    case asc, desc

    var toggled: SortDirection { self == .asc ? .desc : .asc }
}

/// The library's chosen sort, kept in `UserDefaults` so it survives a relaunch
/// rather than living only as long as the `LibraryModel` that holds it (#2347).
///
/// Stored as two raw strings rather than one blob, and decoded per field, so a
/// key a later build renames costs the reader that one choice, not both.
struct LibrarySortPreference: Equatable, Sendable {
    var sort: SortKey = .newestAdded
    var direction: SortDirection = .desc

    static let sortKey = "omnibus.library.sort"
    static let directionKey = "omnibus.library.sortDirection"

    static func load(from defaults: UserDefaults = .standard) -> LibrarySortPreference {
        var pref = LibrarySortPreference()
        if let raw = defaults.string(forKey: sortKey), let sort = SortKey(rawValue: raw) {
            pref.sort = sort
        }
        if let raw = defaults.string(forKey: directionKey),
           let direction = SortDirection(rawValue: raw) {
            pref.direction = direction
        }
        return pref
    }

    func save(to defaults: UserDefaults = .standard) {
        Self.save(sort, to: defaults)
        Self.save(direction, to: defaults)
    }

    /// Saves the sort alone, leaving the stored direction as it is.
    static func save(_ sort: SortKey, to defaults: UserDefaults = .standard) {
        defaults.set(sort.rawValue, forKey: sortKey)
    }

    /// Saves the direction alone, leaving the stored sort as it is.
    static func save(_ direction: SortDirection, to defaults: UserDefaults = .standard) {
        defaults.set(direction.rawValue, forKey: directionKey)
    }
}

/// `Codable` because the first page is cached verbatim — the cursor included,
/// so a replayed page can still scroll forward before the server answers.
struct LibraryPageResult: Codable, Sendable {
    var books: [Book]
    var nextCursor: String?
    var total: Int64?
    /// The "N hidden" receipt: how many books the hidden-formats exclusion
    /// removed. First page only; `nil` when nothing is hidden. Optional keeps
    /// pre-upgrade cached pages decoding.
    var hiddenCount: Int64?
    /// The page's series stacks when stacked; optional so pre-upgrade cached pages decode.
    var stacks: [SeriesStack]?

    /// The page minus the viewer's reading state, for the library-wide replica.
    var withoutViewerState: LibraryPageResult {
        var page = self
        page.stacks = stacks?.map { stack in
            var stack = stack
            stack.states = []
            return stack
        }
        return page
    }
}

enum LibraryService {
    static let pageSize = 60

    /// One keyset page of the library.
    ///
    /// The server is authoritative whenever it answers — it owns the sort
    /// collation and the keyset cursors. When it doesn't, this falls through to
    /// [`LibraryIndex`], the local mirror of the whole library, so scrolling
    /// past the first page offline reaches the rest of the shelf instead of a
    /// wall. A cursor the index minted (`local:<offset>`) is served from the
    /// index without trying the network at all — the server has never seen it.
    /// `confirmsAnswer`: see `firstPage`.
    static func page(
        sort: SortKey,
        direction: SortDirection,
        filter: LibraryFilter,
        cursor: String?,
        confirmsAnswer: Bool = false
    ) -> AsyncThrowingStream<CacheRead<LibraryPageResult>, Error> {
        let query = pageQuery(
            sort: sort, direction: direction, formats: filter.formats,
            excludeFormats: filter.hiddenFormats, stackSeries: filter.stackSeries,
            cursor: cursor, filter: filter.clauses
        )
        let signature = pageSignature(sort: sort, direction: direction, filter: filter)

        // A cursor the index minted, or a bucket the server can't express:
        // answered locally, no network attempted.
        if let offset = LibraryIndex.offset(fromCursor: cursor) {
            return localPage(sort: sort, direction: direction, filter: filter, offset: offset)
        }
        if filter.downloadedOnly {
            return localPage(sort: sort, direction: direction, filter: filter, offset: 0)
        }

        // Later pages are a scroll-position artefact, not state worth caching —
        // one shot at the server, then the mirror.
        guard cursor == nil else {
            return remotePage(query: query) {
                try await mirrorPage(sort: sort, direction: direction, filter: filter, offset: 0)
            }
        }

        return firstPage(signature: signature, confirmsAnswer: confirmsAnswer) {
            let (library, next, hidden): (EbookLibrary, String?, Int64?) =
                try await APIClient.shared.getPagedCounted("/api/ebooks", query: query)
            return LibraryPageResult(
                books: library.books, nextCursor: next,
                total: library.total, hiddenCount: hidden,
                stacks: library.stacks
            )
        } fallback: {
            try await mirrorPage(sort: sort, direction: direction, filter: filter, offset: 0)
        }
    }

    /// A page out of the local mirror, or `LibraryFilterError` when the filter
    /// holds a clause only the server can answer.
    private static func mirrorPage(
        sort: SortKey, direction: SortDirection, filter: LibraryFilter, offset: Int
    ) async throws -> LibraryPageResult {
        guard let page = await LibraryIndex.shared.page(
            sort: sort, direction: direction, filter: filter, limit: pageSize, offset: offset
        ) else {
            // The Offline view never asks the server, so reconnecting can't answer it.
            throw filter.downloadedOnly ? LibraryFilterError.shelfOnDevice : LibraryFilterError.needsConnection
        }
        return page
    }

    /// A page straight out of the local mirror.
    private static func localPage(
        sort: SortKey, direction: SortDirection, filter: LibraryFilter, offset: Int
    ) -> AsyncThrowingStream<CacheRead<LibraryPageResult>, Error> {
        AsyncThrowingStream { continuation in
            let task = Task {
                do {
                    let page = try await mirrorPage(
                        sort: sort, direction: direction, filter: filter, offset: offset
                    )
                    continuation.yield(CacheRead(value: page, isFresh: false))
                    continuation.finish()
                } catch {
                    continuation.finish(throwing: error)
                }
            }
            continuation.onTermination = { _ in task.cancel() }
        }
    }

    /// One shot at the server, falling back to the mirror rather than stranding
    /// the grid mid-scroll. The failed cursor was the server's, so the mirror
    /// can't resume from it — it restarts at the top, which still beats a wall.
    private static func remotePage(
        query: [String: String?],
        fallback: @escaping @Sendable () async throws -> LibraryPageResult
    ) -> AsyncThrowingStream<CacheRead<LibraryPageResult>, Error> {
        AsyncThrowingStream { continuation in
            let task = Task {
                do {
                    let (library, next, hidden): (EbookLibrary, String?, Int64?) =
                        try await APIClient.shared.getPagedCounted("/api/ebooks", query: query)
                    continuation.yield(
                        CacheRead(
                            value: LibraryPageResult(
                                books: library.books, nextCursor: next,
                                total: library.total, hiddenCount: hidden,
                                stacks: library.stacks
                            ),
                            isFresh: true
                        )
                    )
                    continuation.finish()
                } catch {
                    await settle(after: error, with: fallback, into: continuation)
                }
            }
            continuation.onTermination = { _ in task.cancel() }
        }
    }

    /// The mirror's answer once the server has failed: its page when it has
    /// books, the server's failure when it has none, and its own decline when
    /// it can't answer the filter and the server was only unreachable.
    private static func settle(
        after serverError: Error,
        with fallback: @Sendable () async throws -> LibraryPageResult,
        into continuation: AsyncThrowingStream<CacheRead<LibraryPageResult>, Error>.Continuation
    ) async {
        do {
            let page = try await fallback()
            if page.books.isEmpty {
                continuation.finish(throwing: serverError)
            } else {
                continuation.yield(CacheRead(value: page, isFresh: false))
                continuation.finish()
            }
        } catch {
            // A server that answered with a failure said something a connection won't fix.
            let unreachable = (serverError as? APIError)?.isRecoverableOffline ?? false
            continuation.finish(throwing: unreachable ? error : serverError)
        }
    }

    /// The first page: replica, then server, then — if the server can't be
    /// reached and nothing was cached — the mirror. The last hop is what makes
    /// a cold launch offline show a library instead of an error.
    ///
    /// `confirmsAnswer` is `Cache.live`'s, so a last answer not fresh means the
    /// server's never landed. An empty one then counts as nothing cached too;
    /// off, it stands, as an empty filter or library cached offline should.
    static func firstPage(
        signature: String,
        confirmsAnswer: Bool = false,
        fetch: @escaping @Sendable () async throws -> LibraryPageResult,
        fallback: @escaping @Sendable () async throws -> LibraryPageResult
    ) -> AsyncThrowingStream<CacheRead<LibraryPageResult>, Error> {
        AsyncThrowingStream { continuation in
            let task = Task {
                var delivered = false
                var lastIsEmptyReplica = false
                var failure: Error?
                do {
                    let live = Cache.live(
                        CacheKey.libraryPage(signature), storing: { $0.withoutViewerState },
                        confirmsAnswer: confirmsAnswer, fetch: fetch
                    )
                    for try await read in live {
                        delivered = true
                        lastIsEmptyReplica = !read.isFresh && read.value.books.isEmpty
                        continuation.yield(read)
                    }
                } catch {
                    failure = error
                }
                let unconfirmed = confirmsAnswer && lastIsEmptyReplica && !Task.isCancelled
                if unconfirmed || (failure != nil && !delivered) {
                    await settle(after: failure ?? APIError.offline, with: fallback, into: continuation)
                } else {
                    continuation.finish()
                }
            }
            continuation.onTermination = { _ in task.cancel() }
        }
    }

    static func pageQuery(
        sort: SortKey, direction: SortDirection, formats: [String],
        excludeFormats: [String], stackSeries: Bool, cursor: String?,
        filter: [FilterClause] = []
    ) -> [String: String?] {
        var query: [String: String?] = [
            "sort": sort.rawValue,
            "dir": direction.rawValue,
            "limit": String(pageSize),
        ]
        if !formats.isEmpty { query["formats"] = formats.joined(separator: ",") }
        if !excludeFormats.isEmpty {
            query["exclude_formats"] = excludeFormats.sorted().joined(separator: ",")
        }
        if stackSeries { query["stack_series"] = "true" }
        if let cursor { query["cursor"] = cursor }
        if let clauses = FilterClause.queryValue(filter) { query["filter"] = clauses }
        return query
    }

    static func pageSignature(
        sort: SortKey, direction: SortDirection, filter: LibraryFilter
    ) -> String {
        let formats = filter.formats.sorted().joined(separator: "-")
        // The hidden-formats pref keys the cached first page: a pref change
        // must miss the cache or a stale page serves right after a toggle.
        let hidden = filter.hiddenFormats.sorted().joined(separator: "-")
        let stacked = filter.stackSeries ? "|stack" : ""
        let clauses = filter.clauses.isEmpty ? "" : "|f:\(FilterClause.signature(filter.clauses))"
        return "\(sort.rawValue).\(direction.rawValue).\(formats)|hide:\(hidden)\(stacked)\(clauses)"
    }

    /// One book: replica, then the server, then the local mirror.
    ///
    /// The mirror hop is what makes a book openable offline that this device
    /// has never opened before. The replica only holds what a screen has
    /// already asked for, so without it the detail page of any unvisited book
    /// answered "Could not connect to the server" while the whole `Book` sat in
    /// the mirror a table away — the library grid has fallen back this way
    /// since it was written, and the detail page simply never did.
    static func book(uuid: String) -> AsyncThrowingStream<CacheRead<Book>, Error> {
        withMirrorFallback(
            Cache.live(CacheKey.book(uuid)) {
                try await APIClient.shared.get("/api/ebooks/\(uuid)")
            }
        ) {
            await LibraryIndex.shared.book(uuid: uuid)
        }
    }

    /// `book(uuid:)`'s first answer, for a caller acting once on it; `nil`
    /// when neither the replica, the server nor the mirror has the book.
    static func firstBook(uuid: String) async -> Book? {
        for await found in book(uuid: uuid).values() { return found }
        return nil
    }

    /// Back a live read with the local mirror, used only when the read failed
    /// having produced nothing.
    private static func withMirrorFallback<T: Codable & Sendable>(
        _ live: AsyncThrowingStream<CacheRead<T>, Error>,
        _ fallback: @escaping @Sendable () async -> T?
    ) -> AsyncThrowingStream<CacheRead<T>, Error> {
        AsyncThrowingStream { continuation in
            let task = Task {
                var delivered = false
                do {
                    for try await read in live {
                        delivered = true
                        continuation.yield(read)
                    }
                    continuation.finish()
                } catch {
                    // Something was already on screen, or the mirror has
                    // nothing either — in both cases the error is the read's to
                    // report, not the mirror's to paper over.
                    guard !delivered, let value = await fallback() else {
                        continuation.finish(throwing: delivered ? nil : error)
                        return
                    }
                    continuation.yield(CacheRead(value: value, isFresh: false))
                    continuation.finish()
                }
            }
            continuation.onTermination = { _ in task.cancel() }
        }
    }

    static func authors() -> AsyncThrowingStream<CacheRead<[AuthorSummary]>, Error> {
        Cache.live(CacheKey.authors) {
            try await APIClient.shared.get("/api/authors")
        }
    }

    static func author(id: Int64) -> AsyncThrowingStream<CacheRead<AuthorDetail>, Error> {
        Cache.live(CacheKey.author(id)) {
            try await APIClient.shared.get("/api/authors/\(id)")
        }
    }

    static func series() -> AsyncThrowingStream<CacheRead<[SeriesSummary]>, Error> {
        Cache.live(CacheKey.series) {
            try await APIClient.shared.get("/api/series")
        }
    }

    /// The series the reader is partway through, most recently read first.
    static func seriesInProgress() async throws -> [SeriesInProgress] {
        try await APIClient.shared.get("/api/series/in-progress")
    }

    static func series(id: Int64) -> AsyncThrowingStream<CacheRead<SeriesDetail>, Error> {
        Cache.live(CacheKey.seriesDetail(id)) {
            try await APIClient.shared.get("/api/series/\(id)")
        }
    }

    static func tags() -> AsyncThrowingStream<CacheRead<[TagWeight]>, Error> {
        Cache.live(CacheKey.tags) {
            try await APIClient.shared.get("/api/tags")
        }
    }

    static func genres() -> AsyncThrowingStream<CacheRead<[GenreWeight]>, Error> {
        Cache.live(CacheKey.genres) {
            try await APIClient.shared.get("/api/genres")
        }
    }

    /// One settled `Book`, for callers with nowhere to put a provisional one.
    static func settledBook(uuid: String) async throws -> Book {
        try await Cache.settled(CacheKey.book(uuid)) {
            try await APIClient.shared.get("/api/ebooks/\(uuid)")
        }
    }

    /// Which files make up an audiobook and how long each one runs.
    ///
    /// Settled rather than live: the manifest decides which URLs the player is
    /// built against, so swapping it underneath a prepared `AVPlayer` would
    /// mean rebuilding the queue mid-playback.
    ///
    /// Shared with the download path, which needs it cached *before* the
    /// device goes offline — the audio file alone doesn't say how to lay it
    /// out on a timeline, so a downloaded audiobook whose manifest had never
    /// been fetched could not be opened without a network.
    /// `fileID` targets one `book_files` row of a multi-file book; `nil` is
    /// the server's default (first audio file by ordinal). The server 404s an
    /// id that no longer names a file of this book — `book_files` rows churn
    /// on reindex — and the caller decides whether to fall back.
    static func audiobookManifest(uuid: String, fileID: Int64? = nil) async throws
        -> AudiobookManifest
    {
        var query: [String: String?] = [:]
        if let fileID { query["file_id"] = String(fileID) }
        return try await Cache.settled(CacheKey.manifest(uuid, fileID: fileID)) {
            try await APIClient.shared.get("/api/audiobooks/\(uuid)/manifest", query: query)
        }
    }

    /// How long the server leg of a search waits before firing, so a fast
    /// typist doesn't spend a rate-limited request per keystroke. The local leg
    /// isn't debounced — it reads a table the device already holds.
    private static let searchDebounce: Duration = .milliseconds(220)

    /// Grouped search for the results screen — local first, then the server.
    ///
    /// The stream answers twice, the same shape every other read uses: the
    /// local mirror matches immediately, and the server's richer answer (which
    /// knows authors, series, and tags as entities, and ranks by BM25) replaces
    /// it when it lands. Searching used to be the one surface that always
    /// waited on a round trip and returned nothing at all offline — on a
    /// library the device already holds, that was the wrong answer to a
    /// question it could answer itself.
    ///
    /// Cancelling the consuming task cancels the debounce with it, which is
    /// what makes this safe to restart on every keystroke.
    static func searchPalette(query: String) -> AsyncStream<PaletteResults> {
        search(mirror: { await LibraryIndex.shared.search(query, limit: 8) }) {
            try await APIClient.shared.get("/api/search/palette", query: ["q": query])
        } localAnswer: {
            PaletteResults(localBooks: $0)
        } emptyAnswer: {
            PaletteResults()
        }
    }

    /// The server's most hits per palette section (`MAX_SECTION_LIMIT`).
    static let paletteSectionCeiling: UInt32 = 500

    /// The palette asked for a whole section of `total` hits, server only: the
    /// local mirror knows no tags or genres to answer with.
    static func paletteSection(query: String, total: UInt32) async throws -> PaletteResults {
        try await APIClient.shared.get(
            "/api/search/palette", query: paletteSectionQuery(query, total: total)
        )
    }

    /// A server that predates `limit` ignores it and answers its usual five.
    static func paletteSectionQuery(_ query: String, total: UInt32) -> [String: String?] {
        ["q": query, "limit": String(min(max(total, 1), paletteSectionCeiling))]
    }

    /// Full result set for one query, local first then the server's ranking.
    static func searchFull(query: String) -> AsyncStream<[Book]> {
        search(mirror: { await LibraryIndex.shared.search(query, limit: 200) }) {
            try await searchBooks(query)
        } localAnswer: {
            $0
        } emptyAnswer: {
            []
        }
    }

    /// The books filed under one tag or genre. Not debounced: nobody is
    /// typing, the name was tapped.
    static func facetBooks(_ facet: SearchFacet, name: String) -> AsyncStream<[Book]> {
        search(mirror: { await LibraryIndex.shared.books(in: facet, named: name) }, debounce: nil) {
            try await searchBooks(facet.query(name))
        } localAnswer: {
            $0
        } emptyAnswer: {
            []
        }
    }

    private static func searchBooks(_ query: String) async throws -> [Book] {
        let library: EbookLibrary = try await APIClient.shared.get(
            "/api/search", query: ["q": query]
        )
        return library.books
    }

    /// Shared two-phase search: mirror now, server after the debounce.
    private static func search<T: Sendable>(
        mirror: @escaping @Sendable () async -> [Book],
        debounce: Duration? = searchDebounce,
        remote: @escaping @Sendable () async throws -> T,
        localAnswer: @escaping @Sendable ([Book]) -> T,
        emptyAnswer: @escaping @Sendable () -> T
    ) -> AsyncStream<T> {
        AsyncStream { continuation in
            let task = Task {
                let local = await mirror()
                guard !Task.isCancelled else { return continuation.finish() }
                if !local.isEmpty { continuation.yield(localAnswer(local)) }

                if let debounce { try? await Task.sleep(for: debounce) }
                guard !Task.isCancelled else { return continuation.finish() }

                if let answer = try? await remote(), !Task.isCancelled {
                    continuation.yield(answer)
                } else if local.isEmpty, !Task.isCancelled {
                    // Nothing locally and no server: an empty result is the
                    // honest answer, and the caller needs one to stop loading.
                    continuation.yield(emptyAnswer())
                }
                continuation.finish()
            }
            continuation.onTermination = { _ in task.cancel() }
        }
    }

    /// "Readers also enjoyed" for a book. Cached because it's an upstream
    /// Hardcover call behind the server — slow enough that re-fetching it on
    /// every visit to a book is felt, and stable enough that a remembered
    /// answer is a good one.
    static func suggestions(uuid: String) -> AsyncThrowingStream<CacheRead<BookSuggestions>, Error> {
        Cache.live(CacheKey.suggestions(uuid)) {
            try await APIClient.shared.get("/api/ebooks/\(uuid)/suggestions")
        }
    }

    /// The other readers who have spent time in this book and share their stats.
    static func household(uuid: String) -> AsyncThrowingStream<CacheRead<[BookHouseholdReader]>, Error> {
        Cache.live(CacheKey.bookHousehold(uuid)) {
            try await APIClient.shared.get("/api/books/\(uuid)/household")
        }
    }

    /// The ebook's chapters with where each starts in the book. Cached on its
    /// own rather than with the alignment it comes from: the chapters are all
    /// that is safe to remember, the positions beside them go stale at once.
    static func chapters(uuid: String) -> AsyncThrowingStream<CacheRead<[AlignmentEbookChapter]>, Error> {
        Cache.live(CacheKey.bookChapters(uuid)) {
            let alignment: AlignmentView = try await APIClient.shared.get(
                "/api/books/\(uuid)/alignment"
            )
            return alignment.ebook?.chapters ?? []
        }
    }

    /// The chapters route's table of contents — an EPUB's, or a PDF's outline —
    /// with how many spine documents the text has. It places highlights in a
    /// book the alignment has no chapters for.
    static func chapterList(uuid: String) -> AsyncThrowingStream<CacheRead<ChapterList>, Error> {
        Cache.live(CacheKey.chapterList(uuid)) {
            try await APIClient.shared.get("/api/ebooks/\(uuid)/chapters")
        }
    }

    // MARK: - Covers

    static func coverURL(for book: Book, size: ThumbSize = .md) async -> URL? {
        guard book.coverURL != nil else { return nil }
        return await APIClient.shared.absoluteURL("/api/thumbs/\(book.uuid)/\(size.rawValue)")
    }

    static func coverURL(uuid: String, size: ThumbSize = .md) async -> URL? {
        await APIClient.shared.absoluteURL("/api/thumbs/\(uuid)/\(size.rawValue)")
    }

    static func fullCoverURL(uuid: String) async -> URL? {
        await APIClient.shared.absoluteURL("/api/covers/\(uuid)")
    }

    /// Upload a replacement cover, already JPEG-encoded by the caller.
    /// Returns the merged record the server answers with — its
    /// `hasCoverOverride`/`coverURL` are what the editor renders next, and a
    /// book that had no art needs the fresh `hasCover` before any thumbnail
    /// request is made at all.
    static func uploadCover(uuid: String, jpegData: Data) async throws -> Book {
        let updated: Book = try await APIClient.shared.upload(
            "/api/ebooks/\(uuid)/cover",
            fileData: jpegData,
            fileName: "cover.jpg",
            fieldName: "cover",
            mimeType: "image/jpeg"
        )
        await invalidateCoverCaches(uuid: uuid)
        return updated
    }

    /// Revert an overridden cover to the scanned original.
    static func revertCover(uuid: String) async throws -> Book {
        let updated: Book = try await APIClient.shared.delete("/api/ebooks/\(uuid)/cover")
        await invalidateCoverCaches(uuid: uuid)
        return updated
    }

    /// Apply a cover by URL — a provider's art, or one a reader pasted. The
    /// server fetches it, so this is the one write neither the file-upload
    /// nor the revert path shares in.
    static func applyCoverFromURL(uuid: String, url: String) async throws -> Book {
        let updated: Book = try await APIClient.shared.post(
            "/api/ebooks/\(uuid)/cover/from-url", body: CoverFromURLRequest(url: url)
        )
        await invalidateCoverCaches(uuid: uuid)
        return updated
    }

    /// Drop every edit to a book, its cover included: the server deletes the
    /// override cover along with the row, so the images go stale too.
    static func revertOverrides(uuid: String) async throws {
        let _: Empty = try await APIClient.shared.delete("/api/ebooks/\(uuid)/overrides")
        await invalidateCoverCaches(uuid: uuid)
    }

    /// Drop every cached image a cover write invalidates. The paths don't
    /// change when the bytes do, so without this the old art keeps rendering
    /// from `ImageCache` until its revalidation window elapses — every thumb
    /// size, including the ones the current screen isn't showing, plus the
    /// full-size cover the readers fetch. The cached book record goes too:
    /// its `has_cover_override` predates the write.
    static func invalidateCoverCaches(uuid: String) async {
        for size in [ThumbSize.sm, .md, .lg] {
            await ImageCache.shared.invalidate("/api/thumbs/\(uuid)/\(size.rawValue)")
        }
        await ImageCache.shared.invalidate("/api/covers/\(uuid)")
        await OfflineStore.shared.cacheDelete(CacheKey.book(uuid))
    }
}

/// Mirrors `db::thumbs::ThumbSize` — the server serves exactly these three and
/// 404s anything else.
enum ThumbSize: String, Sendable {
    case sm, md, lg
}

/// One suggestion from Hardcover's curated lists. Mirrors
/// `omnibus_shared::BookSuggestion`.
struct BookSuggestion: Codable, Hashable, Sendable, Identifiable {
    var hardcoverId: Int64
    var title: String
    var author: String
    /// `/api/suggestions/{uuid}/{rank}/cover`, when the book has a cover.
    var coverURL: String?
    var hardcoverURL: String

    var id: Int64 { hardcoverId }

    enum CodingKeys: String, CodingKey {
        case title, author
        case hardcoverId = "hardcover_id"
        case coverURL = "cover_url"
        case hardcoverURL = "hardcover_url"
    }
}

/// A book's suggestions, or why there are none yet. Mirrors
/// `omnibus_shared::SuggestionsResponse`, tagged on `status`.
enum BookSuggestions: Codable, Equatable, Sendable {
    /// The server has no Hardcover key, so this will never have an answer.
    case notConfigured
    /// The server is fetching them in the background: ask again shortly.
    case pending
    /// The last lookup failed. The server retries it later.
    case unavailable
    case ready([BookSuggestion])

    private enum CodingKeys: String, CodingKey { case status, items }

    init(from decoder: Decoder) throws {
        let container = try decoder.container(keyedBy: CodingKeys.self)
        switch try container.decode(String.self, forKey: .status) {
        case "ready": self = .ready(try container.decode([BookSuggestion].self, forKey: .items))
        case "pending": self = .pending
        case "not_configured": self = .notConfigured
        // A status added later reads as nothing to show, not a failed page.
        default: self = .unavailable
        }
    }

    func encode(to encoder: Encoder) throws {
        var container = encoder.container(keyedBy: CodingKeys.self)
        switch self {
        case .notConfigured: try container.encode("not_configured", forKey: .status)
        case .pending: try container.encode("pending", forKey: .status)
        case .unavailable: try container.encode("unavailable", forKey: .status)
        case .ready(let items):
            try container.encode("ready", forKey: .status)
            try container.encode(items, forKey: .items)
        }
    }
}
