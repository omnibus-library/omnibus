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
        #expect(options.map(\.pick) == [.onlyMe, .club(4), .club(6), .everyone])
    }

    @Test func optionsKeepTheClubsAHighlightAlreadyHasThoughTheyHaveMovedOn() {
        let clubs = [clubSummary(id: 5, name: "Elsewhere", book: other), clubSummary(id: 4, book: piranesi)]
        let kept = [NoteClub(id: 4, name: "Sunday Readers"), NoteClub(id: 5, name: ""), NoteClub(id: 8, name: "Gone")]
        let options = NoteAudienceChoice.options(reading: "u-p", in: clubs, keeping: kept)
        #expect(options.map(\.pick) == [.onlyMe, .club(4), .club(5), .club(8), .everyone])
        #expect(options.map(\.label) == ["Only me", "Sunday Readers", "Elsewhere", "Gone", "Everyone"])
        #expect(options.map(\.keepsMenuOpen) == [false, true, true, true, false])
    }

    @Test func labelNamesTheAudienceAndCountsClubsPastTheFirst() {
        let clubs = [
            clubSummary(id: 4, name: "Sunday Readers"), clubSummary(id: 5, name: "Night Owls"),
            clubSummary(id: 6, name: "Tuesday Book Club"),
        ]
        #expect(NoteAudienceChoice.label(.onlyMe, clubs: clubs) == "Only me")
        #expect(NoteAudienceChoice.label(.club(4), clubs: clubs) == "Sunday Readers")
        #expect(NoteAudienceChoice.label(.club(4, 5), clubs: clubs) == "Night Owls + 1")
        #expect(NoteAudienceChoice.label(.club(9), clubs: clubs) == "Club")
        #expect(NoteAudienceChoice.label(.club(9), known: [NoteClub(id: 9, name: "Old")], clubs: clubs) == "Old")
        #expect(NoteAudienceChoice.label(.everyone, clubs: clubs) == "Everyone")
        #expect(NoteAudienceChoice.fullLabel(.club(4, 5, 6), clubs: clubs) == "Night Owls, Sunday Readers, Tuesday Book Club")
        #expect(NoteAudienceChoice.fullLabel(.club(4, 5, 6), clubs: clubs, showing: 2) == "Night Owls, Sunday Readers + 1")
        #expect(NoteAudienceChoice.fullLabel(.everyone, clubs: clubs) == "Everyone")
    }

    // MARK: - Ticking

    @Test func tickingAClubFromOnlyMeOrEveryoneSharesWithThatClubAlone() {
        #expect(SetAudience.onlyMe.toggling(.club(4)) == .club(4))
        #expect(SetAudience.everyone.toggling(.club(4)) == .club(4))
    }

    @Test func tickingAnotherClubAddsItToTheClubsAlreadyTicked() {
        #expect(SetAudience.club(4).toggling(.club(6)) == .club(4, 6))
        #expect(SetAudience.club(4, 6).toggling(.club(5)) == .club(4, 5, 6))
    }

    @Test func untickingAClubDropsItAndTheLastFallsBackToOnlyMe() {
        #expect(SetAudience.club(4, 6).toggling(.club(4)) == .club(6))
        #expect(SetAudience.club(6).toggling(.club(6)) == .onlyMe)
    }

    @Test func tickingEveryoneOrOnlyMeClearsEveryClub() {
        #expect(SetAudience.club(4, 6).toggling(.everyone) == .everyone)
        #expect(SetAudience.club(4, 6).toggling(.onlyMe) == .onlyMe)
        #expect(SetAudience.onlyMe.toggling(.everyone) == .everyone)
        #expect(SetAudience.everyone.toggling(.onlyMe) == .onlyMe)
    }

    @Test func tickingOnlyMeOrEveryoneAgainLeavesItAsItIs() {
        #expect(SetAudience.onlyMe.toggling(.onlyMe) == .onlyMe)
        #expect(SetAudience.everyone.toggling(.everyone) == .everyone)
    }

    @Test func includesTicksOnlyTheRowsInForce() {
        let two = SetAudience.club(4, 6)
        #expect(two.includes(.club(4)) && two.includes(.club(6)))
        #expect(!two.includes(.club(5)) && !two.includes(.onlyMe) && !two.includes(.everyone))
        #expect(SetAudience.onlyMe.includes(.onlyMe) && !SetAudience.onlyMe.includes(.everyone))
    }

    @Test func audiencesNamingTheSameClubsAreEqualWhateverTheOrder() {
        #expect(SetAudience.club(6, 4) == .club(4, 6))
        #expect(SetAudience.club(4, 4) == .club(4))
        #expect(SetAudience(audience: .club, clubIds: []) == .onlyMe)
        #expect(SetAudience(audience: .everyone, clubIds: [4]) == .everyone)
        #expect(Set([SetAudience.club(6, 4), .club(4, 6)]).count == 1)
    }

    @Test func addingAClubKeepsTheOthersAndLeavesOneAlreadyThere() {
        #expect(SetAudience.club(2).adding(club: 1) == .club(1, 2))
        #expect(SetAudience.club(1, 2).adding(club: 1) == .club(1, 2))
        #expect(SetAudience.everyone.adding(club: 1) == .club(1))
    }

    @Test func lockedLineCountsNotesAheadAndSaysNothingForNone() {
        #expect(NoteAudienceChoice.lockedLine(0) == nil)
        #expect(NoteAudienceChoice.lockedLine(1) == "1 note ahead of you")
        #expect(NoteAudienceChoice.lockedLine(4) == "4 notes ahead of you")
    }

    @Test func clubNotesAheadCountsTheBookPagesLockedNotesAndSaysNothingForNone() {
        #expect(NoteAudienceChoice.clubNotesAhead(0) == nil)
        #expect(NoteAudienceChoice.clubNotesAhead(1) == "1 club note ahead")
        #expect(NoteAudienceChoice.clubNotesAhead(13) == "13 club notes ahead")
    }

    @Test func audienceWordNamesWhereAnotherReadersNoteIsShared() {
        var note = sharedNote(audience: .club)
        #expect(NoteAudienceChoice.audienceWord(note) == "Sunday Readers")
        note.clubs = [
            NoteClub(id: 1, name: "Sunday Readers"), NoteClub(id: 2, name: "Night Owls"), NoteClub(id: 3, name: "Attic"),
        ]
        #expect(NoteAudienceChoice.audienceWord(note) == "Attic, Night Owls + 1")
        note.clubs = []
        note.audience = .everyone
        #expect(NoteAudienceChoice.audienceWord(note) == "Everyone")
    }

    @Test func theTabIsQuietOnlyWithNoClubNothingSharedAndNoNoteFromAnyone() {
        let mine = Highlight(
            id: 1, bookUUID: "u", epubCFIRange: nil, color: .amber, note: nil, text: "t", clientID: nil,
            createdAt: 0
        )
        var shared = mine
        shared.audience = .everyone
        #expect(NoteAudienceChoice.isQuiet(clubs: [], highlights: [mine], shared: nil))
        #expect(NoteAudienceChoice.isQuiet(clubs: [], highlights: [mine], shared: SharedNotes.none))
        #expect(!NoteAudienceChoice.isQuiet(clubs: [clubSummary(id: 4)], highlights: [mine], shared: nil))
        #expect(!NoteAudienceChoice.isQuiet(clubs: [], highlights: [shared], shared: nil))
        #expect(!NoteAudienceChoice.isQuiet(
            clubs: [], highlights: [mine], shared: SharedNotes(notes: [sharedNote(audience: .everyone)], lockedCount: 0)
        ))
        #expect(!NoteAudienceChoice.isQuiet(
            clubs: [], highlights: [mine], shared: SharedNotes(notes: [], lockedCount: 2)
        ))
    }

    private func sharedNote(audience: NoteAudience) -> SharedNote {
        SharedNote(
            id: 9, bookUUID: "u", author: person(2, "Maya Lin"), byAssistant: false, audience: audience,
            clubs: audience == .club ? [NoteClub(id: 1, name: "Sunday Readers")] : [], color: .rose,
            text: "p", note: nil, noteHtml: nil, spineIndex: 1, chapterTitle: nil, bookPositionBp: 10,
            createdAt: 1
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
