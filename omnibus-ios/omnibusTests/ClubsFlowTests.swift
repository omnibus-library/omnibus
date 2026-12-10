//  ClubsFlowTests.swift
//  What the club screens say: the cards' lines, the invitation's kicker, dates,
//  the finish sheet's count, a lane's chapter — and the form's request bodies
//  and the answers that hide the tab.

import Foundation
import Testing

@testable import omnibus

private let utc: Calendar = {
    var calendar = Calendar(identifier: .gregorian)
    calendar.timeZone = TimeZone(identifier: "UTC") ?? .gmt
    calendar.locale = Locale(identifier: "en_US_POSIX")
    return calendar
}()

/// 2026-12-09 12:00 UTC.
private let now = Date(timeIntervalSince1970: 1_796_817_600)

struct ClubsFlowTests {
    // MARK: - Cards

    @Test func readersSaysOneReaderAndManyReaders() {
        #expect(ClubsFlow.readers(1) == "1 reader")
        #expect(ClubsFlow.readers(5) == "5 readers")
    }

    @Test func cardSubtitleNamesTheBookOrSaysBetweenBooks() {
        #expect(ClubsFlow.cardSubtitle(clubSummary(members: 5)) == "5 readers · Piranesi")
        #expect(ClubsFlow.cardSubtitle(clubSummary(members: 2, book: nil)) == "2 readers · Between books")
    }

    @Test func cardStatusSaysWhereYouAreAndHowManyFinished() {
        let summary = clubSummary(progress: [progress(1, .reading, 62), progress(2, .finished), progress(3, .notTracked)])
        #expect(ClubsFlow.cardStatus(summary, viewerId: 1) == "You’re at 62% · 1 finished")
    }

    @Test func cardStatusLeavesOutAFinishCountThatIsOnlyYours() {
        let summary = clubSummary(progress: [progress(1, .finished), progress(2, .reading, 10)])
        #expect(ClubsFlow.cardStatus(summary, viewerId: 1) == "You finished")
    }

    @Test func cardStatusIsTheCountAloneWhenYourPlaceIsNotTracked() {
        let summary = clubSummary(progress: [progress(1, .notTracked), progress(2, .finished)])
        #expect(ClubsFlow.cardStatus(summary, viewerId: 1) == "1 finished")
    }

    @Test func cardStatusSaysNothingBetweenBooks() {
        #expect(ClubsFlow.cardStatus(clubSummary(book: nil), viewerId: 1) == nil)
    }

    @Test func cardStatusOffersAnOpenClubToEveryone() {
        #expect(ClubsFlow.cardStatus(clubSummary(role: .outsider, visibility: .open), viewerId: 1) == "Open to everyone")
    }

    // MARK: - Invitations

    @Test func invitationKickerNamesTheInvitersFirstName() {
        let invitation = ClubInvitation(club: clubSummary(), invitedBy: person(9, "Theo Park"), invitedAt: 1)
        #expect(ClubsFlow.invitationKicker(invitation) == "Invitation from Theo")
    }

    @Test func invitationKickerIsBareOnceTheInvitersAccountIsGone() {
        let invitation = ClubInvitation(club: clubSummary(), invitedBy: nil, invitedAt: 1)
        #expect(ClubsFlow.invitationKicker(invitation) == "Invitation")
    }

    @Test func invitationDetailSaysVisibilityReadersAndBook() {
        #expect(ClubsFlow.invitationDetail(clubSummary(members: 4)) == "Private · 4 readers · Piranesi")
        #expect(ClubsFlow.invitationDetail(clubSummary(visibility: .open, members: 1, book: nil)) == "Open · 1 reader")
    }

    @Test func openToNamesBothChoices() {
        #expect(ClubsFlow.openTo(.private) == "Invited readers")
        #expect(ClubsFlow.openTo(.open) == "Everyone here")
    }

    // MARK: - Dates

    @Test func daySaysTodayYesterdayOrTheDate() {
        #expect(ClubsFlow.day(1_796_810_000, now: now, calendar: utc) == "today")
        #expect(ClubsFlow.day(1_796_731_200, now: now, calendar: utc) == "yesterday")
        #expect(ClubsFlow.day(1_796_212_800, now: now, calendar: utc) == "Dec 2")
        #expect(ClubsFlow.day(1_764_676_800, now: now, calendar: utc) == "Dec 2, 2025")
    }

    @Test func monthYearNamesTheMonthAndYear() {
        #expect(ClubsFlow.monthYear(1_735_776_000, calendar: utc) == "January 2025")
    }

    @Test func spanRunsFromStartMonthToFinishMonth() {
        let book = ClubBook(book: clubBook("u"), startedAt: 1_791_000_000, finishedAt: 1_793_500_000)
        #expect(ClubsFlow.span(book, calendar: utc) == "Oct – Nov")
    }

    @Test func spanIsOneMonthWhenStartedAndFinishedInIt() {
        let book = ClubBook(book: clubBook("u"), startedAt: 1_791_000_000, finishedAt: 1_791_100_000)
        #expect(ClubsFlow.span(book, calendar: utc) == "Oct")
    }

    // MARK: - Finishing

    @Test func stillReadingCountsOnlyMembersReading() {
        #expect(ClubsFlow.stillReading([progress(1, .finished), progress(2, .notTracked)]) == nil)
        #expect(ClubsFlow.stillReading([progress(1, .reading, 3)]) == "One member is still reading.")
        #expect(
            ClubsFlow.stillReading([progress(1, .reading, 3), progress(2, .reading, 9), progress(3, .reading, 50)])
                == "Three members are still reading."
        )
    }

    // MARK: - Chapters

    @Test func chapterIsTheLastOneStartingAtOrBeforeThePlace() {
        let starts = [0.0, 10, 25, 60]
        #expect(ClubsFlow.chapter(at: 0, starts: starts) == 1)
        #expect(ClubsFlow.chapter(at: 24, starts: starts) == 2)
        #expect(ClubsFlow.chapter(at: 25, starts: starts) == 3)
        #expect(ClubsFlow.chapter(at: 99, starts: starts) == 4)
        #expect(ClubsFlow.chapter(at: 50, starts: []) == nil)
    }

    // MARK: - The form

    @Test func formRefusesABlankOrOverlongName() {
        #expect(ClubForm(name: "  ").problem == "A club needs a name.")
        #expect(ClubForm(name: String(repeating: "x", count: 81)).problem != nil)
        #expect(ClubForm(name: "Long Books").problem == nil)
    }

    @Test func formCreateRequestTrimsTheNameAndDropsABlankDescription() {
        let request = ClubForm(name: " Long Books ", description: "  ", visibility: .open).createRequest
        #expect(request == CreateClubRequest(name: "Long Books", description: nil, visibility: .open))
    }

    @Test func formUpdateRequestSendsOnlyWhatChanged() {
        let original = ClubForm(name: "A", description: "D", visibility: .private)
        #expect(ClubForm(name: "A", description: "D", visibility: .private).updateRequest(from: original) == nil)
        #expect(
            ClubForm(name: "B", description: "D", visibility: .open).updateRequest(from: original)
                == UpdateClubRequest(name: "B", description: nil, visibility: .open)
        )
        #expect(
            ClubForm(name: "A", description: "", visibility: .private).updateRequest(from: original)
                == UpdateClubRequest(name: nil, description: "", visibility: nil)
        )
    }

    // MARK: - Failures

    @Test func failureReadsTheAdminSwitchsAnswerAsDisabled() {
        #expect(ClubFailure(APIError.http(status: 403, message: "clubs_disabled")) == .disabled)
        #expect(ClubFailure(APIError.http(status: 403, message: "forbidden")) == .other("forbidden"))
    }

    @Test func failureReadsAnUnreachableServerAsOffline() {
        #expect(ClubFailure(APIError.offline) == .offline)
        #expect(ClubFailure(APIError.transport("refused")) == .offline)
    }

    @Test func failureReadsA404AsNotFound() {
        #expect(ClubFailure(APIError.http(status: 404, message: "club not found")) == .notFound)
    }
}

@MainActor
struct ClubsAvailabilityTests {
    @Test func availabilityStartsOnAndTurnsOffOnlyOnTheSwitchsAnswer() {
        let availability = clubsAvailability()
        #expect(availability.isAvailable)
        availability.noteFailure(.offline)
        availability.noteFailure(.other("boom"))
        #expect(availability.isAvailable)
        availability.noteFailure(.disabled)
        #expect(!availability.isAvailable)
        availability.noteSuccess()
        #expect(availability.isAvailable)
    }

    @Test func availabilityIsRememberedAcrossLaunches() {
        let defaults = UserDefaults(suiteName: "ClubsAvailability-\(UUID().uuidString)") ?? .standard
        ClubsAvailability(defaults: defaults).noteFailure(.disabled)
        #expect(!ClubsAvailability(defaults: defaults).isAvailable)
    }

    @Test func probeHidesTheTabWhenTheServerHasClubsOff() async {
        let availability = clubsAvailability()
        await availability.probe(api: fakeClubsAPI(invitations: {
            throw APIError.http(status: 403, message: "clubs_disabled")
        }))
        #expect(!availability.isAvailable)
    }

    @Test func probeHidesTheTabOnAServerFromBeforeClubs() async {
        let availability = clubsAvailability()
        await availability.probe(api: fakeClubsAPI(invitations: { throw APIError.http(status: 404, message: "") }))
        #expect(!availability.isAvailable)
    }

    @Test func probeKeepsTheTabOfflineSoItsOfflineStateStaysReachable() async {
        let availability = clubsAvailability()
        await availability.probe(api: fakeClubsAPI(invitations: { throw APIError.offline }))
        #expect(availability.isAvailable)
    }

    @Test func clubsTabIsLeftOutOfTheBarWhileClubsAreOff() {
        #expect(AppTab.visible(clubsAvailable: true) == [.library, .search, .clubs, .stats, .you])
        #expect(AppTab.visible(clubsAvailable: false) == [.library, .search, .stats, .you])
    }
}
