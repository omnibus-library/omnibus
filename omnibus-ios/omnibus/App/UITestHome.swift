//  UITestHome.swift
//  DEBUG-only launch arguments that let omnibusUITests drive Home with no
//  server: `--uitest-home-fixtures` feeds the Starting Set's widgets fixed data
//  (every other feed fails at once), `--uitest-home-corrupt` leaves an
//  unreadable layout behind, `--uitest-book-requests` turns book requests on
//  for the shell's cached user, and `--uitest-home-camera` offers Scanner on a
//  simulator with no camera. Pair them with `--uitest-reset --uitest-shell`.

#if DEBUG
import Foundation

enum UITestHome {
    static let fixturesArgument = "--uitest-home-fixtures"
    static let corruptArgument = "--uitest-home-corrupt"
    static let bookRequestsArgument = "--uitest-book-requests"
    static let cameraArgument = "--uitest-home-camera"

    private static var arguments: [String] { ProcessInfo.processInfo.arguments }

    /// The feeds Home reads: fixed data under the fixtures argument, else the live ones.
    static var feeds: HomeFeeds { arguments.contains(fixturesArgument) ? .fixtures : .live }

    /// Leaves unreadable text where Home's layout is kept, so its first load has to reset.
    static func corruptLayoutIfAsked() {
        guard arguments.contains(corruptArgument) else { return }
        UserDefaults.standard.set("{", forKey: HomeLayoutStore.layoutKey)
    }

    /// Whether Home may offer Scanner: the device's answer, or yes when the launch asked.
    static func hasCamera(_ device: Bool) -> Bool { device || arguments.contains(cameraArgument) }

    /// The shell's cached user, with book requests on when the launch asked.
    static func shellUser(_ user: UserSummary) -> UserSummary {
        guard arguments.contains(bookRequestsArgument) else { return user }
        var requesting = user
        requesting.bookRequests = true
        requesting.canStartRequests = true
        return requesting
    }
}

extension HomeFeeds {
    /// Fixed data for the six Starting Set widgets; every other feed fails at once.
    static let fixtures: HomeFeeds = {
        var feeds = HomeFeeds.failing
        feeds.currentRead = { fixtureStream([fixtureResume]) }
        feeds.clubs = { fixtureStream([fixtureClub]) }
        feeds.requests = { _ in fixtureStream(fixtureRequests) }
        feeds.wishlist = { fixtureStream(fixtureWishlist) }
        feeds.stats = { _ in fixtureStream(fixtureStats) }
        feeds.shelves = { fixtureStream(fixtureShelves) }
        return feeds
    }()
}

private func fixtureStream<T: Sendable>(_ value: T) -> HomeStream<T> {
    AsyncThrowingStream { continuation in
        continuation.yield(CacheRead(value: value, isFresh: true))
        continuation.finish()
    }
}

private let fixtureBook = Book(
    id: 9001, filename: "uitest.epub", title: "Fixture Book",
    creators: [Contributor(name: "Ada Fixture")], uniqueIdentifier: "uitest-book", formats: ["epub"]
)

private let fixtureResume = ResumePoint(
    record: ProgressRecord(
        bookUUID: "uitest-book", format: .epub, progressPercent: 62, updatedAt: 1_790_000_000),
    book: fixtureBook
)

private let fixtureClub = ClubSummary(
    id: 1, name: "Fixture Club", description: "", visibility: .private,
    owner: ClubPerson(userId: 1, name: "uitest", hasAvatar: false), memberCount: 2, yourRole: .owner,
    createdAt: 1_790_000_000,
    currentBook: ClubBook(book: fixtureBook, startedAt: 1_791_000_000, finishedAt: nil), booksRead: 0,
    progress: [
        ClubMemberProgress(userId: 1, state: .reading, percent: 62, lastReadAt: nil),
        ClubMemberProgress(userId: 2, state: .reading, percent: 30, lastReadAt: nil),
    ]
)

private func fixtureRequest(
    id: Int64, _ uuid: String, state: RequestState, progress: Double? = nil
) -> RequestListing {
    RequestListing(
        request: BookRequest(
            id: id, bookUUID: uuid, userID: 1, kind: .ebook, state: state, stuckReason: nil,
            stuckDetail: nil, chosenResultID: nil, createdAt: 1_790_000_000 + id,
            updatedAt: 1_790_000_000 + id, progress: progress, expectedDoneAt: nil, cancelAt: nil,
            cancelledBy: nil, note: nil, coverOffer: nil, versions: []),
        book: Book(id: 9100 + id, filename: "\(uuid).epub", title: uuid, uniqueIdentifier: uuid),
        requesterName: "uitest", requesterHasAvatar: false, cancelledByName: nil
    )
}

/// One request in each live state.
private let fixtureRequests = RequestsData(
    summary: RequestSummary(looking: 1, choose: 1, chosen: 0, onItsWay: 1, ready: 1, stuck: 1, cancelled: 0),
    listings: [
        fixtureRequest(id: 5, "Stuck Request", state: .stuck),
        fixtureRequest(id: 4, "Ready Request", state: .ready),
        fixtureRequest(id: 3, "On Its Way Request", state: .onItsWay, progress: 0.68),
        fixtureRequest(id: 2, "Choose Request", state: .choose),
        fixtureRequest(id: 1, "Looking Request", state: .looking),
    ]
)

/// Three wished books, the first now in the library.
private let fixtureWishlist: [WishlistBook] = ["Arrived", "Wanted One", "Wanted Two"].enumerated().map { index, title in
    WishlistBook(
        book: Book(id: 9200 + Int64(index), filename: "\(title).epub", title: title, uniqueIdentifier: "wish-\(index)"),
        addedAt: 1_793_000_000 - Int64(index),
        wantedBy: [WishlistWanter(id: 1, name: "uitest")],
        holdings: index == 0 ? [WishlistHolding(format: "EPUB", count: 1)] : []
    )
}

/// A four-day streak and 32 minutes today against a goal of 45.
private let fixtureStats: StatsData = {
    var week = StatsSummary()
    week.range = .week
    week.asOfDay = "2026-07-12"
    week.currentStreakDays = 4
    week.heatmap = [
        DayActivity(day: "2026-07-09", seconds: 1_200), DayActivity(day: "2026-07-10", seconds: 2_400),
        DayActivity(day: "2026-07-11", seconds: 900), DayActivity(day: "2026-07-12", seconds: 1_920),
    ]
    week.dailyGoals.minutes = DailyGoal(kind: "minutes", target: 45, current: 32, day: "2026-07-12")
    week.dailyGoals.minutesToday = 32
    return StatsData(figure: week, standing: week, month: week)
}()

/// Four shelves, the second a favorite.
private let fixtureShelves: [ShelfPreview] = ["Alpha", "Bravo", "Charlie", "Delta"].enumerated().map { index, name in
    ShelfPreview(
        shelf: ShelfSummary(
            id: Int64(index + 1), ownerUserId: 1, ownerUsername: "uitest", kind: .manual, name: name,
            visibility: .private, accent: nil, bookCount: 3, ownerHasAvatar: false, favorite: index == 1),
        covers: [fixtureBook]
    )
}
#endif
