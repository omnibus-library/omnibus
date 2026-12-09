//  NoteAudienceChoiceTests.swift
//  Who a highlight may be shown to, as every picker offers it: the default in
//  and out of a club read, the options and their order, the labels, and the
//  shared-note byline.

import Foundation
import Testing

@testable import omnibus

@MainActor
struct NoteAudienceChoiceTests {
    private let piranesi = clubBook("u-p", title: "Piranesi")
    private let other = clubBook("u-o", title: "Other")

    @Test func defaultTargetIsTheClubWhenExactlyOneOfYoursIsReadingTheBook() {
        let clubs = [clubSummary(id: 4, book: piranesi), clubSummary(id: 5, book: other)]
        #expect(NoteAudienceChoice.defaultTarget(reading: "u-p", in: clubs) == .club(4))
    }

    @Test func defaultTargetIsOnlyMeWhenSeveralClubsOrNoneAreReadingTheBook() {
        let two = [clubSummary(id: 4, book: piranesi), clubSummary(id: 5, role: .member, book: piranesi)]
        #expect(NoteAudienceChoice.defaultTarget(reading: "u-p", in: two) == .onlyMe)
        #expect(NoteAudienceChoice.defaultTarget(reading: "u-p", in: [clubSummary(book: other)]) == .onlyMe)
        #expect(NoteAudienceChoice.defaultTarget(reading: "u-p", in: []) == .onlyMe)
    }

    @Test func clubsReadingIgnoresClubsYouAreNotIn() {
        let clubs = [clubSummary(id: 4, role: .invitee, book: piranesi), clubSummary(id: 5, role: .outsider, book: piranesi)]
        #expect(NoteAudienceChoice.clubsReading("u-p", in: clubs).isEmpty)
    }

    @Test func optionsListOnlyMeEachClubReadingTheBookThenEveryone() {
        let clubs = [
            clubSummary(id: 4, name: "Sunday Readers", book: piranesi),
            clubSummary(id: 5, name: "Elsewhere", book: other),
            clubSummary(id: 6, name: "Night Owls", role: .member, book: piranesi),
        ]
        let options = NoteAudienceChoice.options(reading: "u-p", in: clubs)
        #expect(options.map(\.label) == ["Only me", "Sunday Readers", "Night Owls", "Everyone"])
        #expect(options.map(\.target) == [.onlyMe, .club(4), .club(6), .everyone])
    }

    @Test func optionsKeepAClubAHighlightAlreadyHasThoughItHasMovedOn() {
        let clubs = [clubSummary(id: 5, name: "Elsewhere", book: other)]
        let options = NoteAudienceChoice.options(reading: "u-p", in: clubs, keeping: .club(5))
        #expect(options.map(\.label) == ["Only me", "Elsewhere", "Everyone"])
    }

    @Test func labelNamesTheAudience() {
        let clubs = [clubSummary(id: 4, name: "Sunday Readers")]
        #expect(NoteAudienceChoice.label(.onlyMe, clubs: clubs) == "Only me")
        #expect(NoteAudienceChoice.label(.club(4), clubs: clubs) == "Sunday Readers")
        #expect(NoteAudienceChoice.label(.club(9), clubs: clubs) == "Club")
        #expect(NoteAudienceChoice.label(.everyone, clubs: clubs) == "Everyone")
    }

    @Test func lockedLineCountsNotesAheadAndSaysNothingForNone() {
        #expect(NoteAudienceChoice.lockedLine(0) == nil)
        #expect(NoteAudienceChoice.lockedLine(1) == "1 note ahead of you")
        #expect(NoteAudienceChoice.lockedLine(4) == "4 notes ahead of you")
    }

    @Test func bylineMarksANoteTheAssistantWrote() {
        let now = Date(timeIntervalSince1970: 1_792_000_000)
        let day = DetailFormat.shortDay(unix: 1_792_000_000, now: now)
        #expect(
            SharedNoteLine.byline(name: "Maya", byAssistant: false, middle: "Part One", createdAt: 1_792_000_000, now: now)
                == "Maya \u{b7} Part One \u{b7} \(day)"
        )
        #expect(
            SharedNoteLine.byline(name: "Maya", byAssistant: true, middle: nil, createdAt: 1_792_000_000, now: now)
                == "Maya \u{b7} via assistant \u{b7} \(day)"
        )
    }

    @Test func myClubsKeepsItsLastAnswerWhenARefreshFails() async {
        let clubs = MyClubs()
        let availability = clubsAvailability()
        await clubs.refresh(api: fakeClubsAPI(myClubs: { [clubSummary(id: 4)] }), availability: availability)
        #expect(clubs.clubs.map(\.id) == [4])
        await clubs.refresh(api: fakeClubsAPI(myClubs: { throw APIError.offline }), availability: availability)
        #expect(clubs.clubs.map(\.id) == [4])
        await clubs.refresh(
            api: fakeClubsAPI(myClubs: { throw APIError.http(status: 403, message: "clubs_disabled") }),
            availability: availability
        )
        #expect(clubs.clubs.isEmpty)
    }
}
