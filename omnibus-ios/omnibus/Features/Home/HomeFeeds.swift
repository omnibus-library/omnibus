//  HomeFeeds.swift
//  What each Home widget reads, as one closure per feed so the model can be
//  tested against a fake, like `ClubsAPI`. Cached reads keep the replica's
//  cache-first stream; the reads the app doesn't cache keep their last answer
//  in memory for the session, so a revisit paints at once.

import Foundation

/// The Continue hero shows this many books, and Current Read swipes between the same ones.
let homeResumeLimit = 5
/// The most covers any Library widget size draws.
let homeLibraryCovers = 12

/// The books Current Read swipes between: the hero's, in its order.
func currentReadCards(_ points: [ResumePoint]) -> [ResumePoint] {
    Array(points.prefix(homeResumeLimit))
}

struct RequestsData: Sendable {
    var summary: RequestSummary
    /// Every reader's requests, newest first; the widget narrows them to its scope.
    var listings: [RequestListing]
}

struct StatsData: Sendable {
    /// The range the widget's figure needs.
    var figure: StatsSummary
    /// All time: its heatmap holds every day, where a Week or Month summary's starts at the window.
    var standing: StatsSummary?
    /// The month the 3x2's month column reads hours from.
    var month: StatsSummary?
}

struct LibraryData: Sendable {
    var books: [Book]
    var total: Int64
    var audiobooks: Int64?
}

/// What one widget loaded.
enum WidgetData: Sendable {
    case currentRead([ResumePoint])
    case clubs([ClubSummary])
    case requests(RequestsData)
    case wishlist([WishlistBook])
    case stats(StatsData)
    case library(LibraryData)
    case shelves([ShelfPreview])
    case series([SeriesInProgress])
}

struct HomeFeeds: Sendable {
    var currentRead: @Sendable () -> HomeStream<[ResumePoint]>
    var clubs: @Sendable () -> HomeStream<[ClubSummary]>
    var requests: @Sendable (RequestScope) -> HomeStream<RequestsData>
    var wishlist: @Sendable () -> HomeStream<[WishlistBook]>
    var stats: @Sendable (StatsFigure) -> HomeStream<StatsData>
    var library: @Sendable (SortKey, SortDirection) -> HomeStream<LibraryData>
    var shelves: @Sendable () -> HomeStream<[ShelfPreview]>
    var series: @Sendable () -> HomeStream<[SeriesInProgress]>

    /// Every feed fails at once: the base a test or a UI fixture overrides one feed of.
    static let failing = HomeFeeds(
        currentRead: { homeFailingStream() },
        clubs: { homeFailingStream() },
        requests: { _ in homeFailingStream() },
        wishlist: { homeFailingStream() },
        stats: { _ in homeFailingStream() },
        library: { _, _ in homeFailingStream() },
        shelves: { homeFailingStream() },
        series: { homeFailingStream() }
    )

    /// The feed behind `item`'s widget, shaped by its option, or nil for a shortcut that reads nothing.
    func stream(for item: HomeItem) -> HomeStream<WidgetData>? {
        switch item.kind {
        case .currentRead: return mapReads(currentRead()) { WidgetData.currentRead($0) }
        case .clubs: return mapReads(clubs()) { WidgetData.clubs($0) }
        case .requests:
            return mapReads(requests(requestsScope(of: item))) { WidgetData.requests($0) }
        case .wishlist: return mapReads(wishlist()) { WidgetData.wishlist($0) }
        case .stats: return mapReads(stats(StatsFigure.from(item.optionValue))) { WidgetData.stats($0) }
        case .library:
            let sort = librarySort(of: item)
            return mapReads(library(sort.sort, sort.direction)) { WidgetData.library($0) }
        case .shelves: return mapReads(shelves()) { WidgetData.shelves($0) }
        case .series: return mapReads(series()) { WidgetData.series($0) }
        case .search, .scanner: return nil
        }
    }
}

// MARK: - Stream helpers

/// A stream that fails at once.
func homeFailingStream<T: Sendable>() -> HomeStream<T> {
    AsyncThrowingStream { $0.finish(throwing: APIError.offline) }
}

/// A stream fed by `produce`, which ends it by returning or throwing and is cancelled with it.
func homeStream<T: Sendable>(
    _ produce: @escaping @Sendable (HomeStream<T>.Continuation) async throws -> Void
) -> HomeStream<T> {
    AsyncThrowingStream { continuation in
        let task = Task {
            do {
                try await produce(continuation)
                continuation.finish()
            } catch {
                continuation.finish(throwing: error)
            }
        }
        continuation.onTermination = { _ in task.cancel() }
    }
}

private func mapReads<A: Sendable, B: Sendable>(
    _ source: HomeStream<A>, _ transform: @escaping @Sendable (A) -> B
) -> HomeStream<B> {
    homeStream { continuation in
        for try await read in source {
            continuation.yield(CacheRead(value: transform(read.value), isFresh: read.isFresh))
        }
    }
}

/// The first value a read yields, or nil when it ends without one.
func firstValue<T: Sendable>(of stream: HomeStream<T>) async throws -> T? {
    for try await read in stream { return read.value }
    return nil
}

// MARK: - Session memory

private actor HomeSession {
    static let shared = HomeSession()
    private var values: [String: any Sendable] = [:]
    /// Bumped by `clear()`, so a fetch begun before it can't write its answer back.
    private var generation = 0

    /// The last answer for `key`, with the generation it was read in.
    func recall(_ key: String) -> (value: (any Sendable)?, generation: Int) { (values[key], generation) }

    func remember(_ value: any Sendable, for key: String, from generation: Int) {
        if generation == self.generation { values[key] = value }
    }

    func clear() {
        values = [:]
        generation += 1
    }
}

/// A read the app doesn't cache: the last answer this session first, stale, then the fetch.
func homeRemembered<T: Sendable>(
    _ key: String, fetch: @escaping @Sendable () async throws -> T
) -> HomeStream<T> {
    homeStream { continuation in
        let recalled = await HomeSession.shared.recall(key)
        if let last = recalled.value as? T {
            continuation.yield(CacheRead(value: last, isFresh: false))
        }
        let fresh = try await fetch()
        await HomeSession.shared.remember(fresh, for: key, from: recalled.generation)
        continuation.yield(CacheRead(value: fresh, isFresh: true))
    }
}

extension HomeFeeds {
    /// Drops what the session remembered, so the next reader to sign in never paints this one's.
    static func forgetSession() async {
        await HomeSession.shared.clear()
    }
}

// MARK: - Live

extension HomeFeeds {
    static let live = HomeFeeds(
        currentRead: { UserDataService.recentProgress() },
        clubs: { homeRemembered("clubs", fetch: liveClubs) },
        requests: { scope in
            homeRemembered("requests:\(scope.rawValue)") { try await liveRequests(scope) }
        },
        wishlist: {
            homeRemembered("wishlist") { try await UserDataService.wishlists(scope: .you) }
        },
        stats: { statsFeed($0) { UserDataService.stats(range: $0) } },
        library: { sort, direction in liveLibrary(sort: sort, direction: direction) },
        shelves: { UserDataService.shelfPreviews() },
        series: { homeRemembered("series") { try await LibraryService.seriesInProgress() } }
    )
}

/// The reader's clubs, telling the app whether clubs are on: only the admin switch's answer turns them off.
private func liveClubs() async throws -> [ClubSummary] {
    do {
        let clubs = try await ClubsAPI.live.myClubs()
        await MainActor.run { ClubsAvailability.shared.noteSuccess() }
        return clubs
    } catch {
        let failure = ClubFailure(error)
        await MainActor.run { ClubsAvailability.shared.noteFailure(failure) }
        throw error
    }
}

private func liveRequests(_ scope: RequestScope) async throws -> RequestsData {
    async let summary = RequestService.summary(scope: scope)
    async let listings = RequestService.list()
    return try await RequestsData(summary: summary, listings: listings)
}

/// The figure's range, plus the all-time read the bars draw from and, for the month column, the month.
/// Each is read on its own, so the figure never waits on the others and every newest answer shows as it lands.
func statsFeed(
    _ figure: StatsFigure, read: @escaping @Sendable (StatsRange) -> HomeStream<StatsSummary>
) -> HomeStream<StatsData> {
    homeStream { continuation in
        let ranges = [figure.range] + [StatsRange.allTime, .month].filter { $0 != figure.range }
        let (answers, answer) = AsyncThrowingStream<(StatsRange, CacheRead<StatsSummary>), Error>.makeStream()
        let reads = Task {
            await withTaskGroup(of: Void.self) { group in
                for range in ranges {
                    group.addTask {
                        do {
                            for try await summary in read(range) { answer.yield((range, summary)) }
                        } catch {
                            // Only the figure's failure is the widget's; another read keeps what it answered.
                            if range == figure.range { answer.finish(throwing: error) }
                        }
                    }
                }
            }
            answer.finish()
        }
        defer { reads.cancel() }
        var latest: [StatsRange: CacheRead<StatsSummary>] = [:]
        for try await (range, summary) in answers {
            latest[range] = summary
            guard let shown = latest[figure.range] else { continue }
            let data = StatsData(figure: shown.value, standing: latest[.allTime]?.value, month: latest[.month]?.value)
            continuation.yield(CacheRead(value: data, isFresh: shown.isFresh))
        }
    }
}

private func liveLibrary(sort: SortKey, direction: SortDirection) -> HomeStream<LibraryData> {
    homeStream { continuation in
        var audiobooks: Int64?
        for try await read in LibraryService.page(
            sort: sort, direction: direction, filter: LibraryFilter(), cursor: nil
        ) {
            if audiobooks == nil {
                let audioPage = try? await firstValue(
                    of: LibraryService.page(
                        sort: sort, direction: direction, filter: LibraryCategory.audiobooks.filter,
                        cursor: nil))
                audiobooks = audioPage?.total
            }
            let page = read.value
            let data = LibraryData(
                books: Array(page.books.prefix(homeLibraryCovers)),
                total: page.total ?? Int64(page.books.count), audiobooks: audiobooks)
            continuation.yield(CacheRead(value: data, isFresh: read.isFresh))
        }
    }
}
