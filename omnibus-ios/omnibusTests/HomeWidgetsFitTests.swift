//  HomeWidgetsFitTests.swift
//  Every Home widget at every size it comes in, laid out in the cells of the
//  narrowest page Home shows, with data that fills it. A widget taller or
//  wider than its cell spills over its neighbours, so nothing may be. Mirrors
//  the Android client's HomeWidgetsFitTest.

import SwiftUI
import Testing

@testable import omnibus

struct FitCase: CustomTestStringConvertible, Sendable {
    let kind: HomeWidgetKind
    let size: WidgetSize
    var testDescription: String { "\(kind.rawValue) at \(size.rawValue)" }
}

/// Every widget but the hero, which is the Library's Continue card and sizes itself.
private let fitCases = HomeWidgetKind.allCases.flatMap { kind in
    kind.sizes.filter { !(kind == .currentRead && $0 == .threeByTwo) }.map { FitCase(kind: kind, size: $0) }
}

private let books = (0..<12).map { index in
    Book(
        id: 7000 + Int64(index), filename: "book-\(index).epub", title: "The Book of Number \(index) and Its Sequel",
        creators: [Contributor(name: "Rowan Longername-Hartley")], uniqueIdentifier: "book-\(index)", formats: ["epub"])
}

private func listing(_ index: Int, _ state: RequestState, progress: Double? = nil) -> RequestListing {
    RequestListing(
        request: BookRequest(
            id: Int64(index), bookUUID: books[index].uuid, userID: 1, kind: .ebook, state: state, stuckReason: nil,
            stuckDetail: nil, chosenResultID: nil, createdAt: 1_790_000_000, updatedAt: 1_790_000_000,
            progress: progress, expectedDoneAt: nil, cancelAt: nil, cancelledBy: nil, note: nil, coverOffer: nil,
            versions: []),
        book: books[index], requesterName: "Rowan", requesterHasAvatar: false, cancelledByName: nil)
}

private let stats: StatsData = {
    var week = StatsSummary()
    week.range = .week
    week.asOfDay = "2026-07-12"
    week.currentStreakDays = 14
    week.heatmap = (6...12).map { DayActivity(day: "2026-07-\(String(format: "%02d", $0))", seconds: 600 * Int64($0)) }
    week.dailyGoals.minutes = DailyGoal(kind: "minutes", target: 45, current: 32, day: "2026-07-12")
    week.dailyGoals.minutesToday = 32
    return StatsData(figure: week, standing: week, month: week)
}()

@MainActor
private func widget(_ item: HomeItem) -> some View {
    Group {
        switch item.kind {
        case .currentRead:
            CurrentReadWidget(
                item: item,
                state: .loaded(books.prefix(2).map { book in
                    ResumePoint(
                        record: ProgressRecord(
                            bookUUID: book.uuid, format: .epub, progressPercent: 62, updatedAt: 1_790_000_000),
                        book: book)
                }),
                retry: {}, pageShown: { _ in })
        case .clubs:
            ClubsWidget(
                item: item,
                state: .loaded([
                    ClubSummary(
                        id: 1, name: "The Hollow Oak Evening Readers", description: "", visibility: .private,
                        owner: ClubPerson(userId: 1, name: "Rowan", hasAvatar: false), memberCount: 4, yourRole: .owner,
                        createdAt: 1_790_000_000,
                        currentBook: ClubBook(book: books[1], startedAt: 1_791_000_000, finishedAt: nil), booksRead: 3,
                        progress: (1...4).map {
                            ClubMemberProgress(userId: Int64($0), state: .reading, percent: 80 - 15 * Int64($0), lastReadAt: nil)
                        })
                ]),
                retry: {}, pageShown: { _ in })
        case .requests:
            RequestsWidget(
                item: HomeItem(kind: .requests, size: item.size, options: ["scope": RequestScope.everyone.rawValue]),
                state: .loaded(RequestsData(
                    summary: RequestSummary(
                        looking: 1, choose: 1, chosen: 0, onItsWay: 2, ready: 2, stuck: 1, cancelled: 0),
                    listings: [listing(2, .onItsWay, progress: 0.68), listing(3, .choose), listing(4, .looking)])),
                retry: {})
        case .wishlist:
            WishlistWidget(
                item: item,
                state: .loaded(books.prefix(8).enumerated().map { index, book in
                    WishlistBook(
                        book: book, addedAt: 1_793_000_000, wantedBy: [WishlistWanter(id: 1, name: "Rowan")],
                        holdings: index % 3 == 1 ? [WishlistHolding(format: "EPUB", count: 1)] : [])
                }),
                retry: {})
        case .stats:
            StatsWidget(item: item, state: .loaded(stats), retry: {})
        case .library:
            LibraryWidget(item: item, state: .loaded(LibraryData(books: books, total: 12_284, audiobooks: 312)), retry: {})
        case .shelves:
            ShelvesWidget(
                item: item,
                state: .loaded((1...6).map { index in
                    ShelfPreview(
                        shelf: ShelfSummary(
                            id: Int64(index), ownerUserId: 1, ownerUsername: "rowan", kind: .manual,
                            name: "Shelf number \(index)", visibility: .private, accent: nil, bookCount: 40 + Int64(index),
                            ownerHasAvatar: false, favorite: false),
                        covers: Array(books.prefix(3)))
                }),
                retry: {})
        case .series:
            SeriesWidget(
                item: item,
                state: .loaded([
                    SeriesInProgress(
                        id: 1, name: "The Stormlight Archive", books: Array(books.prefix(7)),
                        reading: [SeriesBookReading(bookUUID: books[0].uuid, status: "finished", percent: 100)],
                        nextBookUUID: books[1].uuid, lastReadAt: 1_790_000_000),
                    SeriesInProgress(
                        id: 2, name: "Mistborn", books: Array(books.dropFirst(5).prefix(4)), reading: [],
                        nextBookUUID: books[5].uuid, lastReadAt: nil),
                ]),
                retry: {})
        case .search:
            SearchWidget(item: item)
        case .scanner:
            ScannerWidget(item: item, scan: {})
        }
    }
    .environment(AppState())
}

@Suite("Home's widgets on the narrowest page")
struct HomeWidgetsFitTests {
    @MainActor @Test("every widget at every size stays inside its cell", arguments: fitCases)
    func everyWidgetStaysInsideItsCell(fit: FitCase) throws {
        let cell = cellSize(pageWidth: homeMinPageWidth)
        let width = cell * CGFloat(fit.size.columns) + homeGutter * CGFloat(fit.size.columns - 1)
        let height = cell * CGFloat(fit.size.rows) + homeGutter * CGFloat(fit.size.rows - 1)
        let renderer = ImageRenderer(content: widget(HomeItem(kind: fit.kind, size: fit.size)))
        renderer.proposedSize = ProposedViewSize(width: width, height: height)
        renderer.scale = 3

        let drawn = try #require(renderer.uiImage?.size)

        #expect(drawn.width <= width + 0.5, "\(fit.testDescription) is \(drawn.width)pt wide in a \(width)pt cell")
        #expect(drawn.height <= height + 0.5, "\(fit.testDescription) is \(drawn.height)pt tall in a \(height)pt cell")
    }
}
