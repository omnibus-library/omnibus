//  HomeWidgetsTests.swift
//  The decisions Home's widgets make before drawing: what each figure says,
//  which rows and bars a size holds, and where each widget's numbers come
//  from. Mirrors the Android client's widget tests.

import Foundation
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
        let data = StatsData(figure: week, week: week, month: month)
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
