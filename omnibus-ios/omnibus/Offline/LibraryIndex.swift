//  LibraryIndex.swift
//  The whole library, held locally.
//
//  The replica cache holds whatever a screen last asked for; this holds the
//  library itself — every book, not the sixty that fit on the first page. It is
//  what makes paging work with no network and what search runs against, and it
//  is refreshed as a unit rather than a page at a time.

import Foundation

/// Which books a query is restricted to. Mirrors the server's `formats` and
/// `filter` params, plus the client-only "on this device" bucket.
struct LibraryFilter: Equatable, Sendable {
    var formats: [String] = []
    var downloadedOnly = false
    /// The viewer's hidden-formats preference (`UserSummary.hiddenFormats`).
    /// A book is excluded only when every format it carries is hidden; a
    /// formats-less row (physical-only) is never hidden — mirroring the
    /// server's predicate.
    var hiddenFormats: [String] = []
    /// The viewer's Stack series preference: fold each series into one tile.
    var stackSeries = false
    /// The reader's library filter, ANDed with everything above.
    var clauses: [FilterClause] = []

    /// Whether the mirror can answer this filter. A shelf or status clause it
    /// can't: who is on which shelf, and where the reader is with each book,
    /// are the server's to say, and guessing would serve unfiltered rows as if
    /// they were filtered.
    var isMirrorAnswerable: Bool { !clauses.contains { $0.field.isServerOnly } }

    static let none = LibraryFilter()
}

actor LibraryIndex {
    static let shared = LibraryIndex()

    /// How many books to pull per request while mirroring. Larger than the
    /// grid's page size — this is one background pass, not something a scroll
    /// is waiting on.
    private static let syncPageSize = 200

    /// Hard stop on one pass. A cursor that never advances would otherwise page
    /// forever against the server; nothing observed does that, which is exactly
    /// why it should be bounded rather than trusted.
    private static let maxSyncedBooks = 50_000

    /// Don't re-mirror more often than this. Foreground fires on every return
    /// to the app, including the one two seconds after leaving it.
    private static let minSyncInterval: TimeInterval = 300

    /// How long a half-finished pass may be resumed before it is restarted.
    ///
    /// Resuming spends fewer requests, but a keyset pass assumes the collection
    /// it is walking hasn't moved underneath it. Over an afternoon that stops
    /// being true — books get added, retitled, reindexed — and the resumed
    /// halves would no longer describe one library. An hour is long enough to
    /// survive the interruptions that actually happen (a tunnel, a locked
    /// phone) and short enough that the assumption still holds.
    private static let resumeWindow: TimeInterval = 3600

    /// Meta keys for a pass that outlives the process.
    private enum Key {
        static let cursor = "library_sync_cursor"
        static let startedAt = "library_sync_started_at"
        static let completedAt = "library_sync_completed_at"
    }

    private var syncing = false

    /// Whether the index has anything in it. Callers fall back to the network
    /// when it doesn't — a cold first launch has no mirror yet.
    func isPopulated() async -> Bool {
        await OfflineStore.shared.bookCount() > 0
    }

    /// Pull the library down and swap it in.
    ///
    /// A pass accumulates in `books_staging`, one committed page at a time, and
    /// only becomes the mirror once it finishes. Interrupting it costs nothing:
    /// the fetched pages stay staged and the next pass resumes from the stored
    /// cursor rather than starting over.
    ///
    /// Safe to call on every foreground — it no-ops while one pass is running
    /// and while the last completed one is recent. `force` is for the
    /// pull-to-refresh path, where the reader has explicitly asked. Answers
    /// whether this call completed a pass, which also refreshes Spotlight.
    @discardableResult
    func sync(force: Bool = false) async -> Bool {
        guard !syncing else { return false }
        if !force, await recentlySynced() { return false }
        syncing = true
        defer { syncing = false }

        var cursor = await resumeCursor()
        if cursor == nil { await beginPass() }
        var fetched = await OfflineStore.shared.stagedCount()
        var exhausted = false

        while fetched < Self.maxSyncedBooks {
            guard let page = await fetchPage(cursor: cursor) else {
                // Unreachable, or the server gave up part-way. Keep what this
                // pass has fetched — it resumes from `cursor` next time.
                await handleInterruption()
                return false
            }

            await OfflineStore.shared.appendStagedBooks(Self.rows(for: page.value.books))
            fetched += page.value.books.count

            guard let next = page.nextCursor else {
                exhausted = true
                break
            }
            cursor = next
            await OfflineStore.shared.metaPut(Key.cursor, next)
        }

        // Stopping at the ceiling is not the same as reaching the end of the
        // library. Promoting there would publish a truncated pass as a complete
        // one, and the swap treats absence as deletion — so every book past the
        // bound would be dropped from the mirror on each sync.
        guard exhausted else {
            await handleInterruption()
            return false
        }

        await OfflineStore.shared.promoteCompletedStaging()
        await clearPass()
        await OfflineStore.shared.metaPut(
            Key.completedAt, String(Int64(Date().timeIntervalSince1970))
        )
        await pruneOrphanedDownloads()
        // Not awaited: pull-to-refresh and the widget refresh wait on `sync`,
        // and a whole-library index pass is nothing they need.
        Task { await LibrarySpotlight.shared.refresh() }
        return true
    }

    /// Drop downloads for books the library no longer has.
    ///
    /// A completed pass is the only moment this device knows what the library
    /// actually contains, and a book deleted on the server otherwise left its
    /// file on disk forever — gone from the "Downloaded" filter, which reads
    /// through `books`, while still counted under "Storage used" and
    /// undeletable from any screen.
    ///
    /// Guarded on a non-empty mirror: a server that answers with nothing is
    /// indistinguishable here from one whose library is genuinely empty, and
    /// wiping every downloaded book on the strength of that is not a trade
    /// worth making.
    ///
    /// Guarded per *format* for the same reason one step down. `GET
    /// /api/ebooks` lists the books under whichever library paths the server's
    /// settings currently name, so an audiobook path that is unset — or empty
    /// for as long as a reindex takes — drops every audiobook out of an
    /// otherwise complete pass. The non-empty check still passes on the
    /// strength of the ebooks, and pruning on that deleted every downloaded
    /// audiobook file on the device.
    private func pruneOrphanedDownloads() async {
        guard await OfflineStore.shared.bookCount() > 0 else { return }

        var kinds: Set<DownloadKind> = []
        for kind in DownloadKind.allCases {
            if await OfflineStore.shared.libraryHasKind(kind) { kinds.insert(kind) }
        }
        guard !kinds.isEmpty else { return }

        let removed = await OfflineStore.shared.pruneDownloadsMissingFromLibrary(kinds: kinds)
        guard !removed.isEmpty else { return }
        await DownloadManager.shared.forget(removed)
    }

    /// Whether a completed pass is recent enough to skip another.
    ///
    /// Stored rather than held in memory: an in-process timestamp resets on
    /// every launch, so the throttle never applied to the one sync that is
    /// guaranteed to happen — and quitting and reopening the app re-paged the
    /// entire library each time.
    private func recentlySynced() async -> Bool {
        guard let raw = await OfflineStore.shared.metaGet(Key.completedAt),
              let completed = TimeInterval(raw)
        else { return false }
        let age = Date().timeIntervalSince1970 - completed
        // A clock that moved backwards shouldn't wedge the throttle on.
        return age >= 0 && age < Self.minSyncInterval
    }

    /// The cursor to resume from, or `nil` to start a fresh pass. A pass that
    /// has aged out of `resumeWindow` is discarded rather than stitched onto.
    private func resumeCursor() async -> String? {
        guard let cursor = await OfflineStore.shared.metaGet(Key.cursor) else { return nil }
        guard let startedRaw = await OfflineStore.shared.metaGet(Key.startedAt),
              let started = TimeInterval(startedRaw),
              Date().timeIntervalSince1970 - started < Self.resumeWindow
        else {
            await OfflineStore.shared.clearStaging()
            return nil
        }
        return cursor
    }

    private func beginPass() async {
        await OfflineStore.shared.clearStaging()
        await OfflineStore.shared.metaPut(
            Key.startedAt, String(Int64(Date().timeIntervalSince1970))
        )
    }

    private func clearPass() async {
        await OfflineStore.shared.metaDelete(Key.cursor)
        await OfflineStore.shared.metaDelete(Key.startedAt)
    }

    /// A pass that stopped early.
    ///
    /// With a mirror already in place, the old one stays — it describes one
    /// coherent library, and half of a newer one doesn't. With no mirror yet
    /// there is nothing to protect and no deletion question to get wrong, so
    /// publish what was fetched: on a first sync, most of the library beats
    /// none of it, which is the whole reason the mirror exists.
    private func handleInterruption() async {
        guard await OfflineStore.shared.bookCount() == 0,
              await OfflineStore.shared.stagedCount() > 0
        else { return }
        await OfflineStore.shared.publishPartialStaging()
    }

    private func fetchPage(
        cursor: String?
    ) async -> (value: EbookLibrary, nextCursor: String?)? {
        var query: [String: String?] = [
            "sort": SortKey.title.rawValue,
            "dir": SortDirection.asc.rawValue,
            "limit": String(Self.syncPageSize),
        ]
        if let cursor { query["cursor"] = cursor }
        return try? await APIClient.shared.getPaged("/api/ebooks", query: query)
    }

    private static func rows(for books: [Book]) -> [OfflineStore.BookRow] {
        let encoder = JSONEncoder()
        return books.compactMap { book in
            guard let payload = try? encoder.encode(book) else { return nil }
            return row(for: book, payload: payload)
        }
    }

    /// Flatten a `Book` into its indexable columns. `internal` so the
    /// format-dedupe invariant the hidden-formats predicate relies on is
    /// testable.
    static func row(for book: Book, payload: Data) -> OfflineStore.BookRow {
        let author = book.creators.map(\.name).joined(separator: ", ")
        // One haystack per book so a match is a single LIKE rather than a scan
        // across five columns. Subjects are in it because a reader looking for
        // "cyberpunk" is searching the library the same way they'd search a
        // shelf, and the server's palette endpoint matches tags too.
        let haystack = [
            book.displayTitle,
            author,
            book.series ?? "",
            book.subjects.joined(separator: " "),
            book.publisher ?? "",
        ]
        .joined(separator: " ")
        .lowercased()

        return OfflineStore.BookRow(
            uuid: book.uuid,
            title: book.displayTitle.lowercased(),
            author: author.lowercased(),
            authorSort: book.creators.first.map {
                DictionaryOrder.creatorSortKey(fileAs: $0.fileAs, name: $0.name)
            } ?? "",
            titleSort: book.displayTitle,
            series: (book.series ?? "").lowercased(),
            seriesSort: book.series ?? "",
            seriesIndex: Double(book.seriesIndex ?? "") ?? 0,
            addedAt: book.addedAt ?? "",
            modified: book.modified ?? book.addedAt ?? "",
            // Empty when no one has ever touched the book — which sorts last
            // under this axis's descending default, where the server's own
            // NULL lands.
            lastInteracted: book.lastInteractedAt ?? "",
            // Deduped: the hidden-formats predicate strips each hidden token
            // from the CSV once, so a duplicate would survive the strip and
            // read as "still visible". A physical copy rides as a pseudo-token
            // the pref can never name, so an owned book survives the strip
            // even with every file format hidden — the server's physical arm.
            formats: Self.formatsColumn(for: book),
            searchText: haystack,
            payload: payload
        )
    }

    /// The mirror's `formats` CSV: lowercase deduped file formats, plus a
    /// `physical` pseudo-token for owned books (see `row(for:payload:)`).
    static func formatsColumn(for book: Book) -> String {
        var tokens = Set(book.formats.map { $0.lowercased() })
        if book.hasPhysical { tokens.insert("physical") }
        return tokens.sorted().joined(separator: ",")
    }

    // MARK: - Reads

    /// One page out of the local mirror, ordered to match the server's sorts as
    /// closely as a local table can; `nil` when the filter is one the mirror
    /// can't answer.
    func page(
        sort: SortKey,
        direction: SortDirection,
        filter: LibraryFilter,
        limit: Int,
        offset: Int
    ) async -> LibraryPageResult? {
        await Self.page(
            from: OfflineStore.shared, sort: sort, direction: direction, filter: filter,
            limit: limit, offset: offset
        )
    }

    /// `page` over any store, so the read is testable against a scratch mirror.
    static func page(
        from store: OfflineStore,
        sort: SortKey,
        direction: SortDirection,
        filter: LibraryFilter,
        limit: Int,
        offset: Int
    ) async -> LibraryPageResult? {
        guard filter.isMirrorAnswerable else { return nil }
        let (clause, bindings) = Self.predicate(for: filter)
        let order = Self.order(sort: sort, direction: direction)
        let books: [Book]
        let stacks: [SeriesStack]?
        if filter.stackSeries {
            let read = await Self.stackedRead(
                from: store, clause: clause, bindings: bindings,
                order: order, limit: limit, offset: offset
            )
            books = read.books
            stacks = read.stacks
        } else {
            let payloads = await store.bookPayloads(
                whereClause: clause, orderClause: order, bindings: bindings,
                limit: limit, offset: offset
            )
            books = Self.decode(payloads)
            stacks = nil
        }
        let total = await store.bookMatchCount(whereClause: clause, bindings: bindings)
        // The receipt, computed the server's way: same filter with the
        // exclusion lifted, diffed. First page only, like the wire header.
        var hiddenCount: Int64?
        if offset == 0, !filter.hiddenFormats.isEmpty {
            var unhidden = filter
            unhidden.hiddenFormats = []
            let (allClause, allBindings) = Self.predicate(for: unhidden)
            let all = await store.bookMatchCount(whereClause: allClause, bindings: allBindings)
            hiddenCount = all - total
        }
        // A short page is the end of the library; anything else can be paged
        // for. The cursor is an offset because keyset ordering is the server's
        // contract, not this table's.
        let next = books.count < limit ? nil : Self.cursor(offset: offset + limit)
        return LibraryPageResult(
            books: books, nextCursor: next, total: total, hiddenCount: hiddenCount,
            stacks: stacks
        )
    }

    /// One book out of the local mirror.
    ///
    /// What the detail screen falls back to when the server can't be reached
    /// and this book's own replica entry was never written — which is every
    /// book whose detail page has not been opened before. The mirror stores the
    /// same `Book` the detail endpoint returns, so nothing is lost by answering
    /// from here.
    func book(uuid: String) async -> Book? {
        guard let payload = await OfflineStore.shared.bookPayload(uuid: uuid) else { return nil }
        return try? JSONDecoder().decode(Book.self, from: payload)
    }

    /// Every mirrored book in title order, a batch at a time, for a pass over
    /// the whole mirror. `rows` counts what was read, decodable or not, so the
    /// pass knows whether more remain.
    func allBooks(limit: Int, offset: Int) async -> (books: [Book], rows: Int) {
        let payloads = await OfflineStore.shared.bookPayloads(
            // uuid breaks title ties, so offset paging neither skips nor repeats a row.
            whereClause: "", orderClause: Self.order(sort: .title, direction: .asc) + ", uuid ASC",
            bindings: [],
            limit: limit, offset: offset
        )
        return (Self.decode(payloads), payloads.count)
    }

    /// Books whose title, author, series, subjects, or publisher contain
    /// `query`, held to `formats` when any are named. Ordered by where the
    /// match landed — a title hit is what the reader meant far more often
    /// than a subject hit.
    func search(_ query: String, limit: Int = 50, formats: [String] = []) async -> [Book] {
        await Self.search(query, in: .shared, limit: limit, formats: formats)
    }

    /// `search` against `store`, which the suite injects.
    static func search(
        _ query: String, in store: OfflineStore, limit: Int = 50, formats: [String] = []
    ) async -> [Book] {
        let needle = query.trimmingCharacters(in: .whitespaces).lowercased()
        guard !needle.isEmpty else { return [] }
        let pattern = "%\(Self.escapeLike(needle))%"
        let (formatClause, formatBindings) = Self.predicate(for: LibraryFilter(formats: formats))

        let payloads = await store.bookPayloads(
            whereClause: "search_text LIKE ? ESCAPE '\\'"
                + (formatClause.isEmpty ? "" : " AND \(formatClause)"),
            orderClause: """
                CASE
                    WHEN title = ? THEN 0
                    WHEN title LIKE ? ESCAPE '\\' THEN 1
                    WHEN author LIKE ? ESCAPE '\\' THEN 2
                    WHEN series LIKE ? ESCAPE '\\' THEN 3
                    ELSE 4
                END,
                title
                """,
            bindings: [pattern] + formatBindings + [
                needle, "\(Self.escapeLike(needle))%", pattern, pattern,
            ],
            limit: limit,
            offset: 0
        )
        return Self.decode(payloads)
    }

    /// Books filed under `name` in `facet`, matched as the server's facet
    /// matches — the whole name, case-insensitively — rather than as a
    /// substring of the haystack.
    func books(in facet: SearchFacet, named name: String, limit: Int = 500) async -> [Book] {
        let trimmed = name.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return [] }
        let payloads = await OfflineStore.shared.bookPayloads(
            whereClause: Self.facetClause(facet),
            orderClause: Self.order(sort: .title, direction: .asc),
            bindings: [trimmed],
            limit: limit,
            offset: 0
        )
        return Self.decode(payloads)
    }

    /// Membership in one taxonomy list of the mirrored `Book` payload, bound
    /// to the name. `internal` so the SQL is testable against a scratch table.
    static func facetClause(_ facet: SearchFacet) -> String {
        """
        EXISTS (SELECT 1 FROM json_each(CAST(payload AS TEXT), '$.\(facet.payloadKey)') \
        WHERE value = ? COLLATE NOCASE)
        """
    }

    /// The synthetic cursor `page` hands back, so `LibraryService` can tell a
    /// local cursor from one the server minted and resume in the right place.
    static func cursor(offset: Int) -> String { "local:\(offset)" }

    static func offset(fromCursor cursor: String?) -> Int? {
        guard let cursor, cursor.hasPrefix("local:") else { return nil }
        return Int(cursor.dropFirst("local:".count))
    }

    // MARK: - Stack series

    /// The mirror's stacking key: the stored lowercased `series`, space-trimmed; NULL for none.
    static let groupKey = "NULLIF(trim(series), '')"

    /// A stacked mirror page: each series with 2+ matching books folded onto its first-sorting member.
    static func stackedRead(
        from store: OfflineStore,
        clause: String,
        bindings: [String],
        order: String,
        limit: Int,
        offset: Int
    ) async -> (books: [Book], stacks: [SeriesStack]) {
        let repPayloads = await store.bookPayloads(
            whereClause: representativeClause(clause, order: order),
            orderClause: order, bindings: bindings, limit: limit, offset: offset
        )
        let reps = decode(repPayloads)
        let keys = Array(Set(reps.compactMap { stackKey($0.series) })).sorted()
        guard !keys.isEmpty else { return (reps, []) }
        let inKeys = "\(groupKey) IN (\(keys.map { _ in "?" }.joined(separator: ", ")))"
        let memberPayloads = await store.bookPayloads(
            whereClause: clause.isEmpty ? inKeys : "\(clause) AND \(inKeys)",
            orderClause: order, bindings: bindings + keys,
            limit: Int(Int32.max), offset: 0
        )
        return (reps, stacks(reps: reps, members: decode(memberPayloads)))
    }

    /// Keeps each series' first member under `order`, windowed over the whole filtered mirror so pages agree.
    static func representativeClause(_ clause: String, order: String) -> String {
        """
        uuid IN (SELECT uuid FROM (
            SELECT uuid, \(groupKey) AS k,
                   ROW_NUMBER() OVER (PARTITION BY \(groupKey) ORDER BY \(order), uuid) AS rn
              FROM books\(clause.isEmpty ? "" : " WHERE \(clause)"))
         WHERE k IS NULL OR rn = 1)
        """
    }

    /// Groups `members` under the page's representatives; a series stacks only with 2+ members.
    static func stacks(reps: [Book], members: [Book]) -> [SeriesStack] {
        let groups = Dictionary(grouping: members) { stackKey($0.series) ?? "" }
        return reps.compactMap { rep in
            guard let key = stackKey(rep.series), let group = groups[key], group.count >= 2 else {
                return nil
            }
            return SeriesStack(
                leadUuid: rep.uuid,
                name: rep.series?.trimmingCharacters(in: CharacterSet(charactersIn: " ")) ?? "",
                seriesId: rep.seriesId,
                members: group.sorted(by: seriesOrder)
            )
        }
    }

    /// Swift twin of `stack_books`: stacks a whole client-side list, each series with 2+ books in its first book's slot.
    static func stackBooks(_ books: [Book]) -> (books: [Book], stacks: [SeriesStack]) {
        let sizes = Dictionary(books.compactMap { stackKey($0.series) }.map { ($0, 1) }, uniquingKeysWith: +)
        var placed = Set<String>()
        let rows = books.filter { book in
            guard let key = stackKey(book.series), sizes[key, default: 0] >= 2 else { return true }
            return placed.insert(key).inserted
        }
        return (rows, stacks(reps: rows, members: books))
    }

    /// Swift twin of `groupKey`; Unicode `lowercased()` vs the server's ASCII `lower()` is an accepted offline-only edge.
    static func stackKey(_ series: String?) -> String? {
        let key = (series ?? "").lowercased().trimmingCharacters(in: CharacterSet(charactersIn: " "))
        return key.isEmpty ? nil : key
    }

    /// Series order: index ascending with the unnumbered last, then title, then id — the server's.
    static func seriesOrder(_ a: Book, _ b: Book) -> Bool {
        switch (seriesNumber(a), seriesNumber(b)) {
        case let (x?, y?) where x != y: return x < y
        case (_?, nil): return true
        case (nil, _?): return false
        default:
            let byTitle = DictionaryOrder.compare(a.displayTitle, b.displayTitle)
            return byTitle != 0 ? byTitle < 0 : a.id < b.id
        }
    }

    private static func seriesNumber(_ book: Book) -> Double? {
        guard let raw = book.seriesIndex?.nilIfBlank, let value = Double(raw), value.isFinite
        else { return nil }
        return value
    }

    // MARK: - Query building

    /// SQL fragment + bindings for a filter. Every produced fragment is built
    /// from a closed set of cases; the only user-controlled values are bound.
    /// `internal` (not private) so the hidden-formats visibility rule is
    /// testable as a pure function.
    static func predicate(for filter: LibraryFilter) -> (String, [String]) {
        var clauses: [String] = []
        var bindings: [String] = []

        if !filter.formats.isEmpty {
            // `formats` is comma-joined, so match against a comma-delimited
            // haystack — otherwise "epub" would also match a hypothetical
            // "epub3" sitting in the same list.
            let matches = filter.formats.map { _ in "(',' || formats || ',') LIKE ? ESCAPE '\\'" }
            clauses.append("(\(matches.joined(separator: " OR ")))")
            bindings += filter.formats.map { "%,\(escapeLike($0.lowercased())),%" }
        }

        if !filter.hiddenFormats.isEmpty {
            // Visible iff stripping every hidden token from the CSV leaves a
            // non-empty remainder — i.e. some format is NOT hidden — or the
            // row has no formats at all (physical-only, never hidden). The
            // row writer stores lowercase deduped tokens, so one REPLACE per
            // token strips it completely.
            var expr = "(',' || formats || ',')"
            for token in filter.hiddenFormats.sorted() {
                expr = "REPLACE(\(expr), ?, ',')"
                bindings.append(",\(token.lowercased()),")
            }
            clauses.append("(formats = '' OR TRIM(\(expr), ',') <> '')")
        }

        if filter.downloadedOnly {
            // Scoping this in SQL rather than over the loaded page is what
            // makes "Downloaded" mean the whole library instead of whichever
            // sixty books happened to be on screen.
            clauses.append(
                "uuid IN (SELECT book_uuid FROM downloads WHERE state = 'complete')"
            )
        }

        for clause in filter.clauses {
            guard let match = clauseSQL(clause) else { continue }
            clauses.append(match.sql)
            bindings += match.bindings
        }

        return (clauses.joined(separator: " AND "), bindings)
    }

    /// One filter clause over the mirrored `Book` payload, matched the way the
    /// server matches: whole values, ASCII case folded, values ORed, and an
    /// exclude keeping the books that carry no value at all. `nil` for a clause
    /// with no usable value, which filters nothing, and for a shelf clause,
    /// which the payload can't answer.
    static func clauseSQL(_ clause: FilterClause) -> (sql: String, bindings: [String])? {
        let values = clause.values
            .map { $0.trimmingCharacters(in: .whitespacesAndNewlines) }
            .filter { !$0.isEmpty }
        guard !values.isEmpty else { return nil }
        let list = "(\(values.map { _ in "?" }.joined(separator: ", ")))"
        let member: String
        switch clause.field {
        case .tag: member = "\(eachElement(of: SearchFacet.tag.payloadKey)) value"
        case .genre: member = "\(eachElement(of: SearchFacet.genre.payloadKey)) value"
        case .format: member = "\(eachElement(of: "formats")) value"
        case .author: member = "\(eachElement(of: "creators")) json_extract(value, '$.name')"
        case .series: member = "WHERE json_extract(CAST(payload AS TEXT), '$.series')"
        case .shelf, .status: return nil
        }
        let not = clause.mode == .exclude ? "NOT " : ""
        return (sql: "\(not)EXISTS (SELECT 1 \(member) COLLATE NOCASE IN \(list))", bindings: values)
    }

    /// The rows of one list in the mirrored payload, ready for a `WHERE` on each element.
    private static func eachElement(of key: String) -> String {
        "FROM json_each(CAST(payload AS TEXT), '$.\(key)') WHERE"
    }

    /// `ORDER BY` fragment for one sort axis. `internal` (not private) on the
    /// same grounds as `predicate`: the ordering each axis produces is
    /// testable as a pure function against a scratch table.
    ///
    /// The three text axes compare their unlowered sort values in the server's
    /// dictionary order — the Author axis on the surname-first key the server
    /// files under.
    static func order(sort: SortKey, direction: SortDirection) -> String {
        let dir = direction == .asc ? "ASC" : "DESC"
        let title = sortValue("title_sort", else: "title")
        switch sort {
        case .title: return "\(title) \(dir)"
        case .author: return "\(sortValue("author_sort", else: "author")) \(dir), \(title) ASC"
        case .series:
            return "\(sortValue("series_sort", else: "series")) \(dir), series_index ASC, \(title) ASC"
        case .recentlyInteracted: return "last_interacted \(dir), title ASC"
        case .lastUpdated: return "modified \(dir), title ASC"
        case .newestAdded: return "added_at \(dir), title ASC"
        }
    }

    /// `column` in dictionary order, or its lowercased search column for a row
    /// mirrored before the sort columns existed (they read `''` until the
    /// next pass rewrites it).
    private static func sortValue(_ column: String, else fallback: String) -> String {
        "CASE \(column) WHEN '' THEN \(fallback) ELSE \(column) END COLLATE \(DictionaryOrder.collation)"
    }

    /// `LIKE` treats `%` and `_` as wildcards; a reader typing either means the
    /// literal character. Paired with `ESCAPE '\'` at every call site.
    private static func escapeLike(_ value: String) -> String {
        value
            .replacingOccurrences(of: "\\", with: "\\\\")
            .replacingOccurrences(of: "%", with: "\\%")
            .replacingOccurrences(of: "_", with: "\\_")
    }

    private static func decode(_ payloads: [Data]) -> [Book] {
        let decoder = JSONDecoder()
        return payloads.compactMap { try? decoder.decode(Book.self, from: $0) }
    }
}
