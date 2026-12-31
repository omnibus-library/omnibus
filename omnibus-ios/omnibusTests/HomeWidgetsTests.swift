//  HomeWidgetsTests.swift
//  The decisions Home's widgets make before drawing: what each figure says,
//  which rows and bars a size holds, and where each widget's numbers come
//  from. Mirrors the Android client's widget tests.

import Foundation
import SwiftUI
import Testing

@testable import omnibus

private let chooser = RequestViewer(id: 1, canStart: true, canChoose: true)
private let nonChooser = RequestViewer(id: 1, canStart: true, canChoose: false)

private func counts(
    looking: Int64 = 0, choose: Int64 = 0, chosen: Int64 = 0, onItsWay: Int64 = 0, ready: Int64 = 0,
    stuck: Int64 = 0, cancelled: Int64 = 0
) -> RequestSummary {
    RequestSummary(
        looking: looking, choose: choose, chosen: chosen, onItsWay: onItsWay, ready: ready, stuck: stuck,
        cancelled: cancelled)
}

@Suite("The Requests widget")
struct RequestsWidgetTests {
    @Test("a Chosen request and an On its way one count together in On its way")
    func chosenFoldsIntoOnItsWay() {
        #expect(requestsPie(counts(chosen: 1, onItsWay: 1), viewer: chooser) == [PieSlice(group: .onItsWay, count: 2)])
    }

    @Test("only a cancelled request has no slices, so the widget shows its empty state")
    func onlyCancelledHasNoSlices() {
        #expect(requestsPie(counts(cancelled: 1), viewer: chooser).isEmpty)
    }

    @Test("every state makes the Requests page's groups in its order, cancelled left out")
    func everyStateMakesTheRequestsPageGroupsInOrderWithoutCancelled() {
        let all = counts(looking: 1, choose: 2, chosen: 3, onItsWay: 4, ready: 5, stuck: 6, cancelled: 7)
        #expect(requestsPie(all, viewer: chooser) == [
            PieSlice(group: .needsYou, count: 2),
            PieSlice(group: .onItsWay, count: 7),
            PieSlice(group: .looking, count: 1),
            PieSlice(group: .stuck, count: 6),
            PieSlice(group: .ready, count: 5),
        ])
    }

    @Test("the slices take the Requests page's tones")
    func slicesTakeTheRequestsPageTones() {
        let all = counts(looking: 1, choose: 2, chosen: 3, onItsWay: 4, ready: 5, stuck: 6, cancelled: 7)
        #expect(requestsPie(all, viewer: chooser).map(\.group.tone) == [.accent, .ink1, .ink1, .bad, .ok])
    }

    @Test("a request waiting on a version is Looking for a reader who can't choose")
    func chooseIsLookingForAReaderWhoCantChoose() {
        #expect(requestsPie(counts(looking: 1, choose: 2), viewer: nonChooser) == [PieSlice(group: .looking, count: 3)])
    }

    @Test("a request waiting on a version is Needs you for a reader who can")
    func chooseIsNeedsYouForAReaderWhoCan() {
        #expect(requestsPie(counts(choose: 2), viewer: chooser) == [PieSlice(group: .needsYou, count: 2)])
    }

    @Test("a reader who can start requests is offered one, and one who can't is told there are none")
    func theEmptyStateOffersARequestOnlyToAStarter() {
        #expect(requestsNudge(canStart: true) == "Request a book")
        #expect(requestsNudge(canStart: false) == "No requests yet")
    }

    private let others = [listing("o1", id: 1, userID: 2), listing("o2", id: 2, userID: 2)]
    private let mine = [
        listing("m1", id: 3, userID: 1), listing("m2", id: 4, userID: 1), listing("m3", id: 5, userID: 1),
    ]

    private var newestFirst: [RequestListing] { [others[0], mine[0], others[1], mine[1], mine[2]] }

    @Test("Mine lists the viewer's own requests, newest first")
    func mineListsTheViewersOwnNewestFirst() {
        #expect(requestsListing(newestFirst, scope: .mine, viewer: chooser, limit: 3) == mine)
    }

    @Test("Everyone lists every reader's requests, newest first")
    func everyoneListsEveryReaders() {
        #expect(requestsListing(newestFirst, scope: .everyone, viewer: chooser, limit: 3) == Array(newestFirst.prefix(3)))
    }

    @Test("the list stops at the limit")
    func theListStopsAtTheLimit() {
        #expect(requestsListing(newestFirst, scope: .everyone, viewer: chooser, limit: 2).count == 2)
    }

    @Test("an unknown scope reads as Mine")
    func anUnknownScopeReadsAsMine() {
        let item = HomeItem(kind: .requests, size: .twoByOne, options: ["scope": "household"])
        #expect(requestsScope(of: item) == .mine)
    }

    @Test("a request waiting on a pick says Choose a version to a reader who can pick")
    func aRequestWaitingOnAPickSaysSoToAChooser() {
        #expect(requestStatus(listing("b", state: .choose), viewer: chooser) == "Choose a version")
        #expect(requestStatus(listing("b", state: .choose), viewer: nonChooser) == "Looking")
    }

    @Test("a downloading request says On its way with its percent")
    func aDownloadingRequestSaysOnItsWayWithItsPercent() {
        #expect(requestStatus(listing("b", state: .onItsWay, progress: 0.68), viewer: chooser) == "On its way \u{b7} 68%")
        #expect(requestStatus(listing("b", state: .onItsWay), viewer: chooser) == "On its way")
        #expect(requestStatus(listing("b", state: .ready), viewer: chooser) == "Ready")
    }
}

@Suite("The Clubs widget")
struct ClubsWidgetTests {
    private let viewer: Int64 = 7
    private var club: ClubSummary {
        clubSummary(
            id: 1, name: "Sunday Readers", members: 5, book: clubBook("c1"),
            progress: [progress(2, .reading, 10), progress(7, .reading, 64), progress(3, .reading, nil)])
    }

    @Test("at 1x1 it is the name and the reader's own percent, with no count or bars")
    func oneByOneIsTheNameAndTheReadersPercent() {
        let card = clubCard(club, viewerID: viewer, size: .oneByOne)
        #expect(card.name == "Sunday Readers")
        #expect(card.viewerPercent == 64)
        #expect(card.memberCount == nil)
        #expect(card.members.isEmpty)
        #expect(card.bars.isEmpty)
        #expect(card.book?.uuid == "c1")
    }

    @Test("at 2x1 and 3x1 it adds the member count and no bars", arguments: [WidgetSize.twoByOne, .threeByOne])
    func twoByOneAddsTheMemberCountAndNoBars(size: WidgetSize) {
        let card = clubCard(club, viewerID: viewer, size: size)
        #expect(card.memberCount == 5)
        #expect(card.bars.isEmpty)
    }

    @Test("at 2x1 and 3x1 it adds the members' pictures, the reader first", arguments: [WidgetSize.twoByOne, .threeByOne])
    func twoByOneAddsTheMembersPicturesTheReaderFirst(size: WidgetSize) {
        #expect(clubCard(club, viewerID: viewer, size: size).members == [7, 2, 3])
    }

    @Test("at 2x2 and 3x2 it has a bar for each member, the reader first", arguments: [WidgetSize.twoByTwo, .threeByTwo])
    func twoByTwoHasABarPerMemberTheReaderFirst(size: WidgetSize) {
        #expect(clubCard(club, viewerID: viewer, size: size).bars == [
            ClubBar(userID: 7, isViewer: true, percent: 64),
            ClubBar(userID: 2, isViewer: false, percent: 10),
            ClubBar(userID: 3, isViewer: false, percent: nil),
        ])
    }

    @Test("a club with no progress for the reader has no percent for them")
    func noProgressForTheReaderHasNoPercent() {
        let others = clubSummary(id: 1, progress: [progress(2, .reading, 10)])
        #expect(clubCard(others, viewerID: viewer, size: .oneByOne).viewerPercent == nil)
    }

    @Test("a club with no current book has no cover or wash")
    func noCurrentBookHasNoCoverOrWash() {
        let between = clubSummary(id: 1, book: nil, progress: [])
        #expect(clubCard(between, viewerID: viewer, size: .twoByTwo).book == nil)
    }
}

@Suite("The Wishlist widget")
struct WishlistWidgetTests {
    @Test("counts the books wanted and how many are now in the library")
    func countsWantedAndArrived() {
        var arrived = wishlistBook("a")
        arrived.holdings = [WishlistHolding(format: "EPUB", count: 1)]
        var alsoArrived = wishlistBook("c")
        alsoArrived.holdings = [WishlistHolding(format: "M4B", count: 1)]
        let books = [arrived, wishlistBook("b"), alsoArrived]
        #expect(wishlistSummary(books) == WishlistSummary(wanted: 3, arrived: 2))
    }

    @Test("a reader who wants nothing has an empty summary")
    func emptyForAReaderWhoWantsNothing() {
        #expect(wishlistSummary([]) == WishlistSummary(wanted: 0, arrived: 0))
    }
}

private func summary(
    streak: Int64 = 0, booksThisYear: Int64? = nil, sessions: Int64 = 0, readingSeconds: Int64 = 0,
    listeningSeconds: Int64 = 0, minutesToday: Int64? = nil, goal: Int64? = nil, asOf: String = "2026-07-12"
) -> StatsSummary {
    var summary = StatsSummary()
    summary.currentStreakDays = streak
    summary.booksThisYear = booksThisYear
    summary.sessions = sessions
    summary.readingSeconds = readingSeconds
    summary.listeningSeconds = listeningSeconds
    summary.dailyGoals.minutesToday = minutesToday
    summary.dailyGoals.minutes = goal.map { DailyGoal(kind: "minutes", target: $0, current: minutesToday ?? 0, day: asOf) }
    summary.asOfDay = asOf
    return summary
}

/// The last value a feed yields before it ends or fails.
private func lastValue<T: Sendable>(of stream: HomeStream<T>) async -> T? {
    var last: T?
    do { for try await read in stream { last = read.value } } catch {}
    return last
}

/// A stats read per range: it yields each summary given, the replica's answers stale and the last one fresh, or nothing.
/// A range in `replicaOnly` yields every answer stale, as a cache read does when the server's matches the replica.
private func fakeStatsRead(
    _ answers: [StatsRange: [StatsSummary]], replicaOnly: Set<StatsRange> = []
) -> @Sendable (StatsRange) -> HomeStream<StatsSummary> {
    { range in
        AsyncThrowingStream { continuation in
            let given = answers[range] ?? []
            for (index, answer) in given.enumerated() {
                let isFresh = index == given.count - 1 && !replicaOnly.contains(range)
                continuation.yield(CacheRead(value: answer, isFresh: isFresh))
            }
            continuation.finish()
        }
    }
}

@Suite("The Stats widget")
struct StatsWidgetTests {
    @Test("an unknown or missing stored figure is minutes today")
    func anUnknownOrMissingFigureIsMinutesToday() {
        #expect(StatsFigure.from("miles_walked") == .minutesToday)
        #expect(StatsFigure.from(nil) == .minutesToday)
        #expect(HomeItem(kind: .stats, size: .oneByOne, options: ["figure": "miles_walked"]).optionValue == "minutes_today")
    }

    @Test("each figure maps to the one range it needs")
    func eachFigureMapsToItsStatsRange() {
        let ranges = Dictionary(uniqueKeysWithValues: StatsFigure.allCases.map { ($0.rawValue, $0.range) })
        #expect(ranges == [
            "streak": .week, "books_this_year": .week, "minutes_today": .week,
            "hours_this_month": .month, "sessions_this_week": .week,
        ])
    }

    @Test("Books this year is the books finished this year")
    func booksThisYear() {
        #expect(statsHeadline(figure: .booksThisYear, summary: summary(booksThisYear: 18)) == .booksThisYear(18))
    }

    @Test("Books this year is none when the server sent none")
    func noBooksThisYearWhenTheServerSentNone() {
        #expect(statsHeadline(figure: .booksThisYear, summary: summary(booksThisYear: nil)) == .booksThisYear(0))
    }

    @Test("the day streak is the current run")
    func theStreakIsTheCurrentRun() {
        #expect(statsHeadline(figure: .streak, summary: summary(streak: 6)) == .streak(6))
    }

    @Test("Sessions this week is the week's sessions")
    func sessionsThisWeek() {
        #expect(statsHeadline(figure: .sessionsThisWeek, summary: summary(sessions: 9)) == .sessions(9))
    }

    @Test("Hours this month is reading and listening in hours, to a tenth")
    func hoursThisMonthRoundsToATenth() {
        #expect(statsHeadline(figure: .hoursThisMonth, summary: summary(readingSeconds: 27_000, listeningSeconds: 18_000)) == .hours(12.5))
        // 151,100 seconds is 41.97 hours, which is 42.0 to the tenth.
        #expect(statsHeadline(figure: .hoursThisMonth, summary: summary(readingSeconds: 151_100)) == .hours(42.0))
    }

    @Test("minutes today with a goal is the minutes against the goal")
    func minutesTodayAgainstTheGoal() {
        #expect(statsHeadline(figure: .minutesToday, summary: summary(minutesToday: 34, goal: 45)) == .minutes(today: 34, goal: 45))
    }

    @Test("minutes today with no goal is the minutes alone")
    func minutesTodayAloneWithoutAGoal() {
        #expect(statsHeadline(figure: .minutesToday, summary: summary(minutesToday: 34)) == .minutes(today: 34, goal: nil))
    }

    @Test("minutes today is zero when the server couldn't measure it")
    func minutesTodayIsZeroWhenUnmeasured() {
        #expect(statsHeadline(figure: .minutesToday, summary: summary()) == .minutes(today: 0, goal: nil))
    }

    @Test("at 2x2 the minutes figure's second slot is the streak, never the minutes again")
    func minutesTodaysSecondarySlotIsTheStreak() {
        let day = summary(streak: 4, minutesToday: 32, goal: 45)
        #expect(statsSecondary(figure: .minutesToday, summary: day, size: .twoByTwo) == .streak(4))
        #expect(statsSecondary(figure: .minutesToday, summary: summary(minutesToday: 32), size: .twoByTwo) == .empty)
        #expect(statsSecondary(figure: .streak, summary: day, size: .twoByTwo) == .goalRing(minutes: 32, goal: 45))
        #expect(statsSecondary(figure: .minutesToday, summary: day, size: .twoByOne) == .empty)
    }

    @Test("the 3x2 month column never repeats the headline")
    func theMonthColumnNeverRepeatsTheHeadline() {
        let week = summary(booksThisYear: 31)
        let month = summary(readingSeconds: 151_100)
        let data = StatsData(figure: week, standing: week, month: month)
        #expect(statsMonthColumn(figure: .minutesToday, data: data) == [.booksThisYear(31), .hoursThisMonth(42.0)])
        #expect(statsMonthColumn(figure: .booksThisYear, data: data) == [.hoursThisMonth(42.0)])
        #expect(statsMonthColumn(figure: .hoursThisMonth, data: data) == [.booksThisYear(31)])
    }

    @Test("the week is seven days, oldest first, ending on the day the stats are as of")
    func theWeekIsSevenDaysOldestFirstEndingAsOf() {
        let days = [
            DayActivity(day: "2026-07-12", seconds: 60), DayActivity(day: "2026-07-06", seconds: 600),
            DayActivity(day: "2026-07-10", seconds: 120),
        ]
        #expect(weekBars(days, asOf: "2026-07-12") == [600, 0, 0, 0, 120, 0, 60])
    }

    @Test("a day without reading is zero, and days before the week are left out")
    func aDayWithoutReadingIsZero() {
        #expect(weekBars([DayActivity(day: "2026-07-05", seconds: 999)], asOf: "2026-07-12") == Array(repeating: 0, count: 7))
        #expect(weekBars([], asOf: "not a day") == Array(repeating: 0, count: 7))
    }

    @Test("the week crosses a month's end")
    func theWeekCrossesAMonthEnd() {
        #expect(weekBars([DayActivity(day: "2026-06-30", seconds: 5)], asOf: "2026-07-02") == [0, 0, 0, 0, 5, 0, 0])
    }

    @Test(
        "the bars cover the last seven days on any weekday, not just the days since Monday",
        arguments: [
            (
                "2026-07-13", ["2026-07-13"],
                ["2026-07-07", "2026-07-08", "2026-07-09", "2026-07-10", "2026-07-11", "2026-07-12", "2026-07-13"]
            ),
            (
                "2026-07-15", ["2026-07-13", "2026-07-14", "2026-07-15"],
                ["2026-07-09", "2026-07-10", "2026-07-11", "2026-07-12", "2026-07-13", "2026-07-14", "2026-07-15"]
            ),
        ]
    )
    func theBarsCoverTheLastSevenDaysOnAnyWeekday(asOf: String, sinceMonday: [String], lastSeven: [String]) async throws {
        var week = summary(asOf: asOf)
        week.heatmap = sinceMonday.map { DayActivity(day: $0, seconds: 5) }
        var standing = summary(asOf: asOf)
        standing.range = .allTime
        standing.heatmap = zip(lastSeven, [100, 200, 300, 400, 500, 600, 700]).map { DayActivity(day: $0, seconds: $1) }
        let read = fakeStatsRead([.week: [week], .month: [summary(asOf: asOf)], .allTime: [standing]])

        let data = try #require(await lastValue(of: statsFeed(.minutesToday, read: read)))

        #expect(statsBars(data) == [100, 200, 300, 400, 500, 600, 700])
    }

    @Test("the bars follow the server's all-time answer over the replica's once it lands")
    func theBarsFollowTheServersAnswerOverTheReplicas() async throws {
        var replica = summary(asOf: "2026-07-14")
        replica.heatmap = [DayActivity(day: "2026-07-14", seconds: 600)]
        var server = summary(asOf: "2026-07-15")
        server.heatmap = [DayActivity(day: "2026-07-14", seconds: 600), DayActivity(day: "2026-07-15", seconds: 1_800)]
        let read = fakeStatsRead([
            .week: [summary(asOf: "2026-07-14"), summary(asOf: "2026-07-15")],
            .month: [summary(asOf: "2026-07-15")], .allTime: [replica, server],
        ])

        let data = try #require(await lastValue(of: statsFeed(.minutesToday, read: read)))

        #expect(statsBars(data) == [0, 0, 0, 0, 0, 600, 1_800])
    }

    @Test("the bars follow the server's all-time answer when the figure's answer matches its replica")
    func theBarsFollowTheServersAllTimeAnswerWithoutTheFiguresFreshPass() async throws {
        var stale = summary(asOf: "2026-07-15")
        stale.heatmap = [DayActivity(day: "2026-07-14", seconds: 600)]
        var server = summary(asOf: "2026-07-15")
        server.heatmap = [DayActivity(day: "2026-07-14", seconds: 600), DayActivity(day: "2026-07-15", seconds: 1_800)]
        let read = fakeStatsRead(
            [
                .week: [summary(minutesToday: 30, asOf: "2026-07-15")], .month: [summary(asOf: "2026-07-15")],
                .allTime: [stale, server],
            ],
            replicaOnly: [.week])

        let data = try #require(await lastValue(of: statsFeed(.minutesToday, read: read)))

        #expect(statsBars(data) == [0, 0, 0, 0, 0, 600, 1_800])
    }

    @Test("the figure paints while the all-time and month reads are still out", .timeLimit(.minutes(1)))
    func theFigurePaintsWhileTheOtherReadsAreStillOut() async throws {
        let held = Gate()
        let answered = fakeStatsRead([.week: [summary(sessions: 3)]])
        let read: @Sendable (StatsRange) -> HomeStream<StatsSummary> = { range in
            range == .week ? answered(range) : homeStream { _ in await held.wait() }
        }

        let data = try #require(await firstValue(of: statsFeed(.minutesToday, read: read)))
        await held.open()

        #expect(data.figure.sessions == 3)
    }

    @Test("the bars keep the all-time replica when the server's all-time read fails")
    func theBarsKeepTheAllTimeReplicaWhenItsReadFails() async throws {
        var day = summary(asOf: "2026-07-15")
        day.heatmap = [DayActivity(day: "2026-07-14", seconds: 600)]
        let replica = day
        let answered = fakeStatsRead([.week: [summary(asOf: "2026-07-15")]])
        let read: @Sendable (StatsRange) -> HomeStream<StatsSummary> = { range in
            guard range == .allTime else { return answered(range) }
            return AsyncThrowingStream { continuation in
                continuation.yield(CacheRead(value: replica, isFresh: false))
                continuation.finish(throwing: APIError.offline)
            }
        }

        let data = try #require(await lastValue(of: statsFeed(.minutesToday, read: read)))

        #expect(statsBars(data) == [0, 0, 0, 0, 0, 600, 0])
    }

    @Test("the bars fall back to the figure's own days when the all-time read never lands")
    func theBarsFallBackToTheFiguresOwnDays() {
        var figure = summary(asOf: "2026-07-12")
        figure.heatmap = [DayActivity(day: "2026-07-12", seconds: 60), DayActivity(day: "2026-07-10", seconds: 120)]
        #expect(statsBars(StatsData(figure: figure)) == [0, 0, 0, 0, 120, 0, 60])
    }

    @Test(
        "the figure reads its own range and the month column reads the month",
        arguments: [(StatsFigure.minutesToday, Int64(3)), (StatsFigure.hoursThisMonth, Int64(11))]
    )
    func theFeedReadsTheFigureFromItsOwnRange(figure: StatsFigure, sessions: Int64) async throws {
        let read = fakeStatsRead([
            .week: [summary(sessions: 3)], .month: [summary(sessions: 11)], .allTime: [summary(sessions: 99)],
        ])

        let data = try #require(await lastValue(of: statsFeed(figure, read: read)))

        #expect(data.figure.sessions == sessions)
        #expect(data.month?.sessions == 11)
    }

    @Test("the letters under the bars are the weekdays of the seven days ending as of, oldest first")
    func theLettersAreTheWeekdaysOldestFirst() {
        // 2026-03-15 is a Sunday.
        #expect(weekdayLetters(endingAt: "2026-03-15") == ["M", "T", "W", "T", "F", "S", "S"])
        // 2026-03-12 is a Thursday, so the week began on the Friday before.
        #expect(weekdayLetters(endingAt: "2026-03-12") == ["F", "S", "S", "M", "T", "W", "T"])
    }

    @Test("the headline's words fit the size: the 1x1 spells the unit out, wider cards take an m")
    func theHeadlineWordsFitTheSize() {
        #expect(
            statsText(.minutes(today: 34, goal: 45), size: .oneByOne, asOf: "2026-07-12")
                == StatsText(value: "34", caption: "of 45 min today"))
        #expect(
            statsText(.minutes(today: 34, goal: 45), size: .twoByOne, asOf: "2026-07-12")
                == StatsText(value: "34m", caption: "today \u{b7} goal 45m"))
        #expect(
            statsText(.hours(42.0), size: .twoByOne, asOf: "2026-12-31")
                == StatsText(value: "42h", caption: "read in December"))
        #expect(statsText(.hours(42.5), size: .twoByOne, asOf: "2026-12-31").value == "42.5h")
        #expect(
            statsText(.booksThisYear(18), size: .oneByOne, asOf: "2026-07-12")
                == StatsText(value: "18", caption: "books in 2026"))
    }

    @Test("a figure's caption names the year or month of the day the stats are as of")
    func aCaptionNamesTheYearAndMonth() {
        #expect(yearName(of: "2026-12-31") == "2026")
        #expect(monthName(of: "2026-12-31") == "December")
    }
}

@Suite("The Current Read widget")
struct CurrentReadWidgetTests {
    private func point(_ uuid: String, format: ProgressFormat = .epub, formats: [String] = ["epub", "m4b"]) -> ResumePoint {
        ResumePoint(
            record: ProgressRecord(bookUUID: uuid, format: format, updatedAt: 1),
            book: clubBook(uuid, formats: formats))
    }

    @Test("the cards are the hero's, in its order")
    func theCardsAreTheHerosInItsOrder() {
        let points = (1...7).map { point("b\($0)") }
        #expect(currentReadCards(points).map(\.book.uuid) == ["b1", "b2", "b3", "b4", "b5"])
    }

    @Test("the button reads Read or Play by the book's format")
    func theButtonReadsReadOrPlayByFormat() {
        #expect(resumeLabel(for: point("a", format: .epub)) == "Read")
        #expect(resumeLabel(for: point("a", format: .audio)) == "Play")
        // A format the book doesn't carry resumes in the one it does.
        #expect(resumeLabel(for: point("a", format: .audio, formats: ["epub"])) == "Read")
    }

    @Test("the player gets the recorded file for a place in the audiobook")
    func thePlayerGetsTheRecordedFileForAnAudioPlace() {
        var audio = point("a", format: .audio, formats: ["m4b"])
        audio.record.bookFileID = 7
        #expect(playerFileID(for: audio) == 7)
    }

    @Test("the player gets no file for an ebook place on a book now only an audiobook")
    func thePlayerGetsNoFileForAnEbookPlace() {
        var ebook = point("a", format: .epub, formats: ["m4b"])
        ebook.record.bookFileID = 7
        #expect(playerFileID(for: ebook) == nil)
    }

    @Test(
        "the dots take the top corner, and the foot of the 1x1, whose percent fills that corner",
        arguments: [
            (WidgetSize.oneByOne, Alignment.bottom), (.twoByOne, .topTrailing), (.threeByOne, .topTrailing),
            (.twoByTwo, .topTrailing),
        ] as [(WidgetSize, Alignment)]
    )
    func theDotsSitWhereTheSizeHasRoom(size: WidgetSize, expected: Alignment) {
        #expect(currentReadDots(count: 2, size: size) == expected)
    }

    @Test("a single book has no dots")
    func aSingleBookHasNoDots() {
        #expect(currentReadDots(count: 1, size: .twoByOne) == nil)
    }

    @Test("the chapter shows only at 3x1")
    func theChapterShowsOnlyAtThreeByOne() {
        #expect(WidgetSize.allCases.filter { showsChapter(size: $0) } == [.threeByOne])
    }

    @Test("the place names the chapter when the server is sure, else the part")
    func thePlaceNamesTheChapterOrThePart() {
        var chapter = point("a")
        chapter.record.resolved = ResolvedPosition(chapterOrdinal: 31, chaptersTotal: 45, confidence: .high)
        #expect(placeLabel(of: chapter) == "Ch. 31 of 45")
        var part = point("a", format: .audio)
        part.audioPart = 2
        part.audioPartCount = 4
        #expect(placeLabel(of: part) == "Part 2 of 4")
        #expect(placeLabel(of: point("a")) == nil)
    }
}

@Suite("The Library widget")
struct LibraryWidgetTests {
    @Test("shows 4, 6, 8 and 12 covers from 2x1, 3x1, 2x2 and 3x2, and none at 1x1")
    func coversAre4_6_8_12AndNoneAtOneByOne() {
        let counts = Dictionary(uniqueKeysWithValues: WidgetSize.allCases.map { ($0.rawValue, libraryCoverCount(size: $0)) })
        #expect(counts == ["1x1": 0, "2x1": 4, "3x1": 6, "2x2": 8, "3x2": 12])
    }

    @Test("counts books with a thousands separator and the singular for one")
    func theCountsReadAsWords() {
        #expect(libraryCountLine(LibraryData(books: [], total: 1284, audiobooks: 312), size: .twoByTwo) == "1,284 books \u{b7} 312 audiobooks")
        #expect(libraryCountLine(LibraryData(books: [], total: 1284, audiobooks: 312), size: .twoByOne) == "1,284 books")
        #expect(libraryCountLine(LibraryData(books: [], total: 1, audiobooks: nil), size: .threeByTwo) == "1 book")
    }
}

private func shelf(_ id: Int64, favorite: Bool?) -> ShelfPreview {
    ShelfPreview(
        shelf: ShelfSummary(
            id: id, ownerUserId: 1, ownerUsername: "ada", kind: .manual, name: "Shelf \(id)",
            visibility: .private, accent: nil, bookCount: 3, ownerHasAvatar: false, favorite: favorite),
        covers: [])
}

@Suite("The Shelves widget")
struct ShelvesWidgetTests {
    @Test("one favorite at 3x1 comes first, then the next two shelves")
    func oneFavoriteAtThreeByOneComesFirstThenTwoMore() {
        let shelves = [shelf(1, favorite: false), shelf(2, favorite: false), shelf(3, favorite: true), shelf(4, favorite: false)]
        #expect(shelvesPick(shelves, size: .threeByOne).map(\.id) == [3, 1, 2])
    }

    @Test("several favorites come first in the server's order, before any other shelf")
    func severalFavoritesComeFirstInServerOrder() {
        let shelves = [shelf(1, favorite: false), shelf(2, favorite: true), shelf(3, favorite: true)]
        #expect(shelvesPick(shelves, size: .threeByTwo).map(\.id) == [2, 3, 1])
    }

    @Test("with no favorites it is the shelves in the server's order")
    func noFavoritesIsServerOrder() {
        let shelves = (1...5).map { shelf(Int64($0), favorite: $0 == 2 ? nil : false) }
        #expect(shelvesPick(shelves, size: .threeByTwo).map(\.id) == [1, 2, 3, 4])
    }

    @Test("the count per size is 1, 3, 2 and 4, and none at 1x1")
    func theCountsPerSizeAre1_3_2_4AndNoneAtOneByOne() {
        let shelves = (1...6).map { shelf(Int64($0), favorite: false) }
        let counts = Dictionary(uniqueKeysWithValues: WidgetSize.allCases.map { ($0.rawValue, shelvesPick(shelves, size: $0).count) })
        #expect(counts == ["1x1": 0, "2x1": 1, "3x1": 3, "2x2": 2, "3x2": 4])
    }

    @Test("with fewer shelves than room it shows every one")
    func fewerShelvesThanRoomShowsEvery() {
        let shelves = [shelf(1, favorite: false), shelf(2, favorite: false)]
        #expect(shelvesPick(shelves, size: .threeByTwo).map(\.id) == [1, 2])
    }

    @Test("the 1x1 draws a spine for each shelf, up to six")
    func theOneByOneDrawsASpinePerShelfUpToSix() {
        #expect(shelfSpines((1...4).map { shelf(Int64($0), favorite: false) }).count == 4)
        #expect(shelfSpines((1...8).map { shelf(Int64($0), favorite: false) }).count == 6)
    }

    @Test("each spine takes the tone of its shelf's first cover")
    func eachSpineTakesItsFirstCoversTone() {
        var warm = shelf(1, favorite: false)
        warm.covers = [accentedBook("w", accent: "oklch(0.6 0.12 40)"), accentedBook("x", accent: "oklch(0.6 0.12 300)")]
        var cool = shelf(2, favorite: false)
        cool.covers = [accentedBook("c", accent: "oklch(0.6 0.12 200)")]
        #expect(shelfSpines([warm, cool]).map(\.tone.h) == [40, 200])
    }

    @Test("a shelf with no covers takes a tone from its name, so two empty shelves differ")
    func anEmptyShelfTakesAToneFromItsName() {
        var comfort = shelf(1, favorite: false)
        comfort.shelf.name = "Comfort reads"
        var scifi = shelf(2, favorite: false)
        scifi.shelf.name = "Sci-fi"
        let hues = shelfSpines([comfort, scifi]).map(\.tone.h)
        let apart = abs(hues[0] - hues[1])
        #expect(min(apart, 360 - apart) >= 20)
    }

    @Test("a shelf with no covers but its own accent takes the accent's tone")
    func anEmptyShelfWithAnAccentTakesTheAccent() {
        var accented = shelf(1, favorite: false)
        accented.shelf.accent = "oklch(0.6 0.12 140)"
        #expect(shelfSpines([accented]).map(\.tone.h) == [140])
    }
}

private func accentedBook(_ uuid: String, accent: String) -> Book {
    var book = Book(id: 1, filename: "\(uuid).epub", title: "Book \(uuid)", uniqueIdentifier: uuid, formats: ["epub"])
    book.accent = accent
    return book
}

private func seriesBook(_ uuid: String, index: String?, title: String = "Book", formats: [String] = ["epub"]) -> Book {
    var book = Book(id: 1, filename: "\(uuid).epub", title: title, uniqueIdentifier: uuid, formats: formats)
    book.seriesIndex = index
    return book
}

private func inProgress(
    _ books: [Book], next: String, read: Set<String> = [], opened: [String: Double] = [:]
) -> SeriesInProgress {
    let reading = books.compactMap { book -> SeriesBookReading? in
        if read.contains(book.uuid) { return SeriesBookReading(bookUUID: book.uuid, status: "finished", percent: 100) }
        return opened[book.uuid].map { SeriesBookReading(bookUUID: book.uuid, status: "reading", percent: $0) }
    }
    return SeriesInProgress(id: 1, name: "The Expanse", books: books, reading: reading, nextBookUUID: next)
}

@Suite("The Series widget")
struct SeriesWidgetTests {
    private let one = seriesBook("a", index: "1")
    private let two = seriesBook("b", index: "2", title: "Caliban's War")
    private let three = seriesBook("c", index: "3")

    @Test("a row has a segment per book, the read ones filled")
    func aSegmentPerBookTheReadOnesFilled() {
        #expect(seriesRow(inProgress([one, two, three], next: "b", read: ["a", "c"])).segments == [true, false, true])
    }

    @Test("the next book is named by its number and title")
    func theNextBookIsNamedByNumberAndTitle() {
        let row = seriesRow(inProgress([one, two, three], next: "b"))
        #expect(row.nextNumber == "2")
        #expect(row.nextTitle == "Caliban's War")
    }

    @Test("a next book with no number is numbered by its place in the series")
    func aNextBookWithoutANumberIsNumberedByPlace() {
        #expect(seriesRow(inProgress([one, seriesBook("b", index: nil)], next: "b")).nextNumber == "2")
    }

    @Test("a next book not yet opened offers Start")
    func anUnopenedNextBookOffersStart() {
        #expect(seriesRow(inProgress([one, two], next: "b", read: ["a"])).control == .start)
    }

    @Test("a next book with a position offers Resume")
    func aNextBookWithAPositionOffersResume() {
        #expect(seriesRow(inProgress([one, two], next: "b", read: ["a"], opened: ["b": 40])).control == .resume)
    }

    @Test("the row keeps the next book, which the control opens")
    func theRowKeepsTheNextBook() {
        #expect(seriesRow(inProgress([one, two], next: "b")).nextBook == two)
    }

    @Test("the control opens the reader for an epub, even with an audiobook too")
    func theControlOpensTheReaderForAnEpub() {
        #expect(seriesOpen(for: seriesBook("x", index: nil, formats: ["epub", "m4b"]), reading: nil) == .reader)
    }

    @Test("the row keeps the next book's reading, which says where the control resumes")
    func theRowKeepsTheNextBooksReading() {
        let place = SeriesBookReading(bookUUID: "b", status: "reading", percent: 40, format: .audio, bookFileID: 42)
        var series = inProgress([one, two], next: "b", read: ["a"])
        series.reading.append(place)
        #expect(seriesRow(series).nextReading == place)
    }

    @Test("the control opens the player when the reader's place is in the audiobook, even with an epub too")
    func theControlOpensThePlayerWhenThePlaceIsInTheAudiobook() {
        let book = seriesBook("x", index: nil, formats: ["epub", "m4b"])
        let place = SeriesBookReading(bookUUID: "x", status: "reading", percent: 40, format: .audio, bookFileID: 42)
        #expect(seriesOpen(for: book, reading: place) == .player(fileID: 42))
    }

    @Test("the control opens the book's page for an audio place on a book with no files")
    func theBookPageForAnAudioPlaceOnABookWithNoFiles() {
        let place = SeriesBookReading(bookUUID: "x", status: "reading", percent: 40, format: .audio, bookFileID: 42)
        #expect(seriesOpen(for: seriesBook("x", index: nil, formats: []), reading: place) == .bookDetail)
    }

    @Test("the control opens the reader for an ebook place on a PDF with an audiobook")
    func theReaderForAnEbookPlaceOnAPdfWithAnAudiobook() {
        let place = SeriesBookReading(bookUUID: "x", status: "reading", percent: 40, format: .epub, bookFileID: 7)
        #expect(seriesOpen(for: seriesBook("x", index: nil, formats: ["pdf", "m4b"]), reading: place) == .reader)
    }

    @Test("the player gets a file only for a place in the audiobook")
    func thePlayerGetsAFileOnlyForAnAudioPlace() {
        let audiobook = seriesBook("x", index: nil, formats: ["m4b"])
        let ebookPlace = SeriesBookReading(bookUUID: "x", status: "reading", percent: 40, format: .epub, bookFileID: 7)
        #expect(seriesOpen(for: audiobook, reading: ebookPlace) == .player(fileID: nil))
        #expect(seriesOpen(for: audiobook, reading: nil) == .player(fileID: nil))
    }

    @Test("the control opens the player for an audiobook only, or one whose ebook the reader can't open")
    func thePlayerForAnAudiobookOnly() {
        #expect(seriesOpen(for: seriesBook("x", index: nil, formats: ["m4b"]), reading: nil) == .player(fileID: nil))
        #expect(seriesOpen(for: seriesBook("x", index: nil, formats: ["pdf", "m4b"]), reading: nil) == .player(fileID: nil))
    }

    @Test("the control opens the book's page when neither the reader nor the player can")
    func theBookPageForNeither() {
        #expect(seriesOpen(for: seriesBook("x", index: nil, formats: ["cbz"]), reading: nil) == .bookDetail)
        #expect(seriesOpen(for: seriesBook("x", index: nil, formats: []), reading: nil) == .bookDetail)
    }

    @Test("one series up to 3x1 and two at 2x2 and 3x2")
    func oneRowUpToThreeByOneAndTwoAtTwoRows() {
        let counts = Dictionary(uniqueKeysWithValues: WidgetSize.allCases.map { ($0.rawValue, seriesRowCount(size: $0)) })
        #expect(counts == ["1x1": 1, "2x1": 1, "3x1": 1, "2x2": 2, "3x2": 2])
    }

    @Test("the Start or Resume control shows at three columns only")
    func theControlShowsAtThreeColumnsOnly() {
        #expect(WidgetSize.allCases.filter { showsSeriesControl(size: $0) } == [.threeByOne, .threeByTwo])
    }
}

@Suite("Home's glyphs")
struct HomeGlyphTests {
    @Test("each widget's header draws the comps' Omnibus glyph")
    func eachHeaderDrawsTheCompsGlyph() {
        let glyphs = Dictionary(uniqueKeysWithValues: HomeWidgetKind.allCases.map { ($0.rawValue, $0.glyph) })
        #expect(glyphs == [
            "current_read": .book, "clubs": .people, "requests": .download, "wishlist": .heart, "stats": .barChart,
            "library": .book, "shelves": .shelf, "series": .stack, "search": .search, "scanner": .scan,
        ])
    }

    @Test("a 1x1 Stats widget marks its figure with the comps' glyph")
    func aOneByOneStatsMarksItsFigure() {
        let glyphs = Dictionary(uniqueKeysWithValues: StatsFigure.allCases.map {
            ($0.rawValue, statsFigureGlyph($0))
        })
        #expect(glyphs == [
            "streak": .sparkle, "books_this_year": .finished, "minutes_today": .barChart,
            "hours_this_month": .barChart, "sessions_this_week": .note,
        ])
    }

    @Test("the figure glyph shows only where the 1x1's content is at least 80pt wide")
    func theFigureGlyphNeedsEightyPointsOfRoom() {
        #expect(statsFigureGlyphFits(width: 80))
        #expect(!statsFigureGlyphFits(width: 79.5))
    }
}

@Suite("The cover fan")
struct CoverFanTests {
    @Test("a full fan's tilted right cover reaches about 5pt past its frame at a 24pt front cover")
    func aFullFansRightCoverReachesPastItsFrame() {
        #expect(abs(CoverFan.trailingReach(covers: 3, coverWidth: 24) - 4.96) < 0.05)
    }

    @Test("a fan of one or two ends at its front cover, inside its frame")
    func aShortFanEndsAtItsFrontCover() {
        #expect(abs(CoverFan.trailingReach(covers: 1, coverWidth: 24) + 8.4) < 0.01)
        #expect(abs(CoverFan.trailingReach(covers: 2, coverWidth: 24) + 8.4) < 0.01)
    }
}
