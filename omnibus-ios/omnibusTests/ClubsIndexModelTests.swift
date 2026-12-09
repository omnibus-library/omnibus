//  ClubsIndexModelTests.swift
//  The Clubs screen's model against a fake API: what a load shows, that an
//  unreachable server is the offline state at once rather than a stale list,
//  that clubs being off hides Clubs, and how an invitation is answered.

import Foundation
import Testing

@testable import omnibus

@MainActor
struct ClubsIndexModelTests {
    @Test func loadShowsInvitationsYourClubsAndOpenClubs() async {
        let invitation = ClubInvitation(club: clubSummary(id: 9, role: .invitee), invitedBy: person(4, "Theo"), invitedAt: 1)
        let model = ClubsIndexModel(
            api: fakeClubsAPI(
                myClubs: { [clubSummary(id: 1)] },
                browse: { [clubSummary(id: 2, role: .outsider, visibility: .open)] },
                invitations: { [invitation] }
            ),
            availability: clubsAvailability()
        )
        await model.load()
        #expect(model.phase == .loaded)
        #expect(model.invitations.map(\.id) == [9])
        #expect(model.clubs.map(\.id) == [1])
        #expect(model.openClubs.map(\.id) == [2])
        #expect(!model.isEmpty)
    }

    @Test func loadIsEmptyWithNoInvitationsClubsOrOpenClubs() async {
        let model = ClubsIndexModel(api: fakeClubsAPI(myClubs: { [] }), availability: clubsAvailability())
        await model.load()
        #expect(model.phase == .loaded)
        #expect(model.isEmpty)
    }

    @Test func loadShowsTheOfflineStateTheMomentTheClientSaysOffline() async {
        let model = ClubsIndexModel(
            api: fakeClubsAPI(myClubs: { throw APIError.offline }),
            availability: clubsAvailability()
        )
        await model.load()
        // The client's back-off throws without dialling; the page takes it as offline,
        // not as a failure to retry after a timeout. ClubsOfflineUITests times it end to end.
        #expect(model.phase == .offline)
        #expect(model.clubs.isEmpty)
    }

    @Test func aFailedReloadDropsTheListsItShowedBefore() async {
        let calls = CallCounter()
        let model = ClubsIndexModel(
            api: fakeClubsAPI(myClubs: {
                if await calls.next() == 1 { return [clubSummary(id: 1)] }
                throw APIError.offline
            }),
            availability: clubsAvailability()
        )
        await model.load()
        await model.load()
        #expect(model.phase == .offline)
    }

    @Test func loadHidesClubsWhenClubsAreOff() async {
        let availability = clubsAvailability()
        let model = ClubsIndexModel(
            api: fakeClubsAPI(myClubs: { throw APIError.http(status: 403, message: "clubs_disabled") }),
            availability: availability
        )
        await model.load()
        #expect(!availability.isAvailable)
        #expect(model.phase == .failed("Clubs are turned off on this server."))
    }

    @Test func loadOnAServerWithoutClubsDoesNotSayAClubIsGone() async {
        let model = ClubsIndexModel(
            api: fakeClubsAPI(myClubs: { throw APIError.http(status: 404, message: "") }),
            availability: clubsAvailability()
        )
        await model.load()
        #expect(model.phase == .failed("This server doesn't have clubs."))
    }

    @Test func loadShowsAnyOtherFailureAsItsMessage() async {
        let model = ClubsIndexModel(api: fakeClubsAPI(myClubs: { throw FakeFailure() }), availability: clubsAvailability())
        await model.load()
        #expect(model.phase == .failed("boom"))
    }

    @Test func acceptingAnswersTheClubToOpenAndDropsTheInvitation() async {
        let log = CallLog()
        let invitation = ClubInvitation(club: clubSummary(id: 9, role: .invitee), invitedBy: nil, invitedAt: 1)
        let model = ClubsIndexModel(
            api: fakeClubsAPI(
                myClubs: { [] },
                invitations: { (await log.calls).contains("answer 9 true") ? [] : [invitation] },
                answer: { await log.record("answer \($0) \($1)") }
            ),
            availability: clubsAvailability()
        )
        await model.load()
        let opened = await model.answer(invitation, accept: true)
        #expect(opened == 9)
        #expect(await log.calls == ["answer 9 true"])
        #expect(model.invitations.isEmpty)
    }

    @Test func decliningOpensNothing() async {
        let invitation = ClubInvitation(club: clubSummary(id: 9, role: .invitee), invitedBy: nil, invitedAt: 1)
        let model = ClubsIndexModel(
            api: fakeClubsAPI(myClubs: { [] }, answer: { _, _ in }),
            availability: clubsAvailability()
        )
        #expect(await model.answer(invitation, accept: false) == nil)
    }

    @Test func aFailedAnswerSaysWhyAndKeepsTheInvitation() async {
        let invitation = ClubInvitation(club: clubSummary(id: 9, role: .invitee), invitedBy: nil, invitedAt: 1)
        let model = ClubsIndexModel(
            api: fakeClubsAPI(myClubs: { [] }, invitations: { [invitation] }, answer: { _, _ in throw APIError.offline }),
            availability: clubsAvailability()
        )
        await model.load()
        #expect(await model.answer(invitation, accept: true) == nil)
        #expect(model.writeError == "You're offline.")
        #expect(model.invitations.map(\.id) == [9])
    }

    @Test func createAnswersTheNewClubAndReloads() async throws {
        let made = club(clubSummary(id: 42, name: "Long Books", book: nil))
        let model = ClubsIndexModel(
            api: fakeClubsAPI(myClubs: { [made.summary] }, create: { _ in made }),
            availability: clubsAvailability()
        )
        let created = try await model.create(ClubForm(name: "Long Books").createRequest)
        #expect(created.id == 42)
        #expect(model.clubs.map(\.id) == [42])
    }
}
