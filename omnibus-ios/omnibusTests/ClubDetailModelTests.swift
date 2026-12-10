//  ClubDetailModelTests.swift
//  The club page's model against a fake API: reading a club and its states,
//  who may do what, the lanes, and each write — that it calls the right route
//  and re-reads the club, and that a failure is said rather than swallowed.

import Foundation
import Testing

@testable import omnibus

@MainActor
private func loaded(
    _ value: Club,
    api: (ClubsAPI) -> ClubsAPI = { $0 }
) async -> ClubDetailModel {
    let base = fakeClubsAPI(club: { _ in value })
    let model = ClubDetailModel(id: value.id, api: api(base), availability: clubsAvailability())
    await model.load()
    return model
}

@MainActor
struct ClubDetailModelTests {
    // MARK: - Reading

    @Test func loadShowsTheClubAndReadsItsBooksChapters() async {
        var api = fakeClubsAPI(club: { _ in club() })
        api.chapters = { uuid in
            uuid == "u-p" ? [0, 20, 60].map { AlignmentEbookChapter(title: "c", percent: $0) } : []
        }
        let model = ClubDetailModel(id: 1, api: api, availability: clubsAvailability())
        await model.load()
        #expect(model.phase == .loaded)
        #expect(model.club?.summary.name == "Sunday Readers")
        #expect(model.chapterStarts == [0, 20, 60])
    }

    @Test func loadShowsTheOfflineStateAtOnce() async {
        let model = ClubDetailModel(
            id: 1, api: fakeClubsAPI(club: { _ in throw APIError.offline }), availability: clubsAvailability()
        )
        await model.load()
        #expect(model.phase == .offline)
    }

    @Test func loadShowsAMissingOrPrivateClubAsNotFound() async {
        let model = ClubDetailModel(
            id: 1, api: fakeClubsAPI(club: { _ in throw APIError.http(status: 404, message: "club not found") }),
            availability: clubsAvailability()
        )
        await model.load()
        #expect(model.phase == .notFound)
    }

    @Test func loadHidesClubsWhenClubsAreOff() async {
        let availability = clubsAvailability()
        let model = ClubDetailModel(
            id: 1, api: fakeClubsAPI(club: { _ in throw APIError.http(status: 403, message: "clubs_disabled") }),
            availability: availability
        )
        await model.load()
        #expect(!availability.isAvailable)
    }

    @Test func aFailedChaptersReadIsAskedAgainOnTheNextLoad() async {
        let calls = CallCounter()
        var api = fakeClubsAPI(club: { _ in club() })
        api.chapters = { _ in
            if await calls.next() == 1 { throw APIError.offline }
            return [0, 50].map { AlignmentEbookChapter(title: "c", percent: $0) }
        }
        let model = ClubDetailModel(id: 1, api: api, availability: clubsAvailability())
        await model.load()
        #expect(model.chapterStarts.isEmpty)
        #expect(model.chaptersAnswer == .failed)
        await model.load()
        #expect(model.chapterStarts == [0, 50])
        #expect(model.chaptersAnswer == .known)
    }

    @Test func loadReadsTheBooksOwnTableOfContentsForTheNotesMap() async {
        var api = fakeClubsAPI(club: { _ in club() })
        api.chapterList = { uuid in
            ChapterList(hasText: uuid == "u-p", spineCount: 12, chapters: [])
        }
        let model = ClubDetailModel(id: 1, api: api, availability: clubsAvailability())
        #expect(model.chapterListAnswer == .waiting)
        await model.load()
        #expect(model.chapterListAnswer == .known)
        #expect(model.chapterList?.spineCount == 12)
    }

    @Test func aFailedTableOfContentsReadSaysSoAndIsAskedAgain() async {
        let calls = CallCounter()
        var api = fakeClubsAPI(club: { _ in club() })
        api.chapterList = { _ in
            if await calls.next() == 1 { throw APIError.offline }
            return ChapterList(hasText: true, spineCount: 3, chapters: [])
        }
        let model = ClubDetailModel(id: 1, api: api, availability: clubsAvailability())
        await model.load()
        #expect(model.chapterListAnswer == .failed)
        await model.load()
        #expect(model.chapterListAnswer == .known)
    }

    @Test func aBookWhoseChaptersFailedIsAskedAgainWhenTheClubReturnsToIt() async {
        let reads = CallCounter()
        let log = CallLog()
        var api = fakeClubsAPI(club: { _ in
            let n = await reads.next()
            return club(clubSummary(book: clubBook(n == 2 ? "u-b" : "u-a")))
        })
        api.chapters = { uuid in
            await log.record(uuid)
            if uuid == "u-b" { throw APIError.offline }
            return [0, 50].map { AlignmentEbookChapter(title: "c", percent: $0) }
        }
        let model = ClubDetailModel(id: 1, api: api, availability: clubsAvailability())
        await model.load()
        await model.load()
        await model.load()
        #expect(await log.calls == ["u-a", "u-b", "u-a"])
        #expect(model.chapterStarts == [0, 50])
    }

    @Test func aMissingClubLeavesClubsShown() async {
        let availability = clubsAvailability()
        let model = ClubDetailModel(
            id: 1, api: fakeClubsAPI(club: { _ in throw APIError.http(status: 404, message: "club not found") }),
            availability: availability
        )
        await model.load()
        #expect(availability.isAvailable)
    }

    @Test func anInviteeLearnsWhoInvitedThem() async {
        let value = club(clubSummary(id: 9, role: .invitee))
        let model = await loaded(value) { api in
            var api = api
            api.invitations = { [ClubInvitation(club: value.summary, invitedBy: person(4, "Theo"), invitedAt: 1)] }
            return api
        }
        #expect(model.inviter?.name == "Theo")
        #expect(model.isPreview)
    }

    @Test func aBookWithNoFilesIsNotInTheLibrary() async {
        let model = await loaded(club(clubSummary(book: clubBook("u-w", files: false))))
        #expect(model.currentBookHasNoFile)
    }

    // MARK: - Roles

    @Test(arguments: [
        (ClubRole.owner, true, true, false),
        (.admin, true, false, false),
        (.member, false, true, false),
        (.invitee, false, false, true),
        (.outsider, false, false, true),
    ])
    func eachRoleGetsItsPowers(_ role: ClubRole, _ runs: Bool, _ member: Bool, _ preview: Bool) async {
        let model = await loaded(club(clubSummary(role: role)))
        #expect(model.canRun == runs)
        #expect(model.isMember == member)
        #expect(model.isPreview == preview)
    }

    @Test func onlyTheInviterOwnerOrAdminCancelsAnInvitation() async {
        let invitation = ClubPendingInvitation(person: person(7, "Rae"), invitedBy: 2, invitedAt: 1)
        let asMember = await loaded(club(clubSummary(role: .member)))
        #expect(asMember.canCancel(invitation, viewerId: 2))
        #expect(!asMember.canCancel(invitation, viewerId: 3))
        let asOwner = await loaded(club(clubSummary(role: .owner)))
        #expect(asOwner.canCancel(invitation, viewerId: 1))
    }

    @Test func aMemberRemovesOnlyTheirOwnSuggestion() async {
        let mine = ClubSuggestion(book: clubBook("a"), suggestedBy: person(2, "Ben"))
        let theirs = ClubSuggestion(book: clubBook("b"), suggestedBy: person(3, "Cy"))
        let model = await loaded(club(clubSummary(role: .member)))
        #expect(model.canRemove(mine, viewerId: 2))
        #expect(!model.canRemove(theirs, viewerId: 2))
        let owner = await loaded(club(clubSummary(role: .owner)))
        #expect(owner.canRemove(theirs, viewerId: 1))
    }

    @Test func ownershipCanGoToAnyoneButTheOwner() async {
        let model = await loaded(club())
        #expect(model.handOverCandidates.map(\.id) == [2, 3])
    }

    // MARK: - Lanes

    @Test func lanesFollowTheMembersWithEachOnesProgress() async {
        let summary = clubSummary(progress: [progress(1, .reading, 62, at: 1), progress(2, .finished, 100, at: 1)])
        let model = await loaded(club(summary))
        let lanes = model.lanes(viewerId: 1)
        #expect(lanes.map(\.name) == ["You", "Ben", "Cy"])
        #expect(lanes.map(\.stateLabel) == ["62%", "Finished", "Not tracked"])
        #expect(lanes.map(\.fraction) == [0.62, 1, 0])
    }

    @Test func lanesHaveNoBarBetweenBooks() async {
        let model = await loaded(club(clubSummary(book: nil)))
        #expect(model.lanes(viewerId: 1).allSatisfy { $0.progress == nil && $0.stateLabel == nil })
    }

    @Test func aLaneSaysItsChapterAndWhenTheyLastRead() {
        let member = ClubMember(person: person(2, "Ben"), isOwner: false, joinedAt: 1)
        var utc = Calendar(identifier: .gregorian)
        utc.timeZone = TimeZone(identifier: "UTC") ?? .gmt
        let now = Date(timeIntervalSince1970: 1_796_817_600)
        let reading = ClubLane(member: member, isYou: false, progress: progress(2, .reading, 38, at: 1_796_810_000))
        #expect(reading.detail(chapterStarts: [0, 10, 30, 60], now: now, calendar: utc) == "Ch. 3 · last read today")
        let finished = ClubLane(member: member, isYou: false, progress: progress(2, .finished, 100, at: 1_796_810_000))
        #expect(finished.detail(chapterStarts: [], now: now, calendar: utc) == "Last read today")
        let untracked = ClubLane(member: member, isYou: false, progress: progress(2, .notTracked))
        #expect(untracked.detail(chapterStarts: [], now: now, calendar: utc) == nil)
    }

    // MARK: - Writes

    @Test func joiningCallsJoinRereadsAndSaysJoined() async {
        let log = CallLog()
        let model = await loaded(club(clubSummary(role: .outsider, visibility: .open))) { api in
            var api = api
            api.join = { await log.record("join \($0)") }
            return api
        }
        await model.join()
        #expect(await log.calls == ["join 1"])
        #expect(model.toast == "Joined.")
    }

    @Test func acceptingAnswersYes() async {
        let log = CallLog()
        let model = await loaded(club(clubSummary(role: .invitee))) { api in
            var api = api
            api.answer = { await log.record("answer \($0) \($1)") }
            return api
        }
        await model.accept()
        #expect(await log.calls == ["answer 1 true"])
    }

    @Test func decliningLeavingAndDeletingCloseThePageOnlyWhenTheyWentThrough() async {
        let model = await loaded(club()) { api in
            var api = api
            api.answer = { _, _ in }
            api.leave = { _ in throw APIError.http(status: 400, message: "hand ownership on first") }
            api.delete = { _ in }
            return api
        }
        #expect(await model.decline())
        #expect(!(await model.leave()))
        #expect(model.writeError == "hand ownership on first")
        #expect(await model.delete())
    }

    @Test func invitingTurnsTheRowToInvitedInPlace() async {
        let model = await loaded(club()) { api in
            var api = api
            api.invite = { _, _ in }
            return api
        }
        await model.invite(7)
        #expect(model.invitedNow == [7])
        model.endInviting()
        #expect(model.invitedNow.isEmpty)
    }

    @Test func aFailedInviteSaysWhyAndLeavesTheRow() async {
        let model = await loaded(club()) { api in
            var api = api
            api.invite = { _, _ in throw APIError.http(status: 400, message: "they're already invited") }
            return api
        }
        await model.invite(7)
        #expect(model.invitedNow.isEmpty)
        #expect(model.writeError == "they're already invited")
    }

    @Test func aFailedInvitesErrorOutlastsTheNextSearch() async {
        let model = await loaded(club()) { api in
            var api = api
            api.invite = { _, _ in throw APIError.http(status: 400, message: "they're already invited") }
            api.invitable = { _, _ in [person(5, "Eve")] }
            return api
        }
        await model.invite(7)
        _ = await model.invitable("ev")
        #expect(model.writeError == "they're already invited")
    }

    @Test func editingSendsOnlyWhatChangedAndShowsTheAnswer() async throws {
        let log = CallLog()
        let model = await loaded(club()) { api in
            var api = api
            api.update = { id, request in
                await log.record("update \(id) \(request.name ?? "-") \(request.visibility?.rawValue ?? "-")")
                return club(clubSummary(name: request.name ?? "?"))
            }
            return api
        }
        try await model.update(ClubForm(name: "Renamed", description: "", visibility: .private))
        #expect(await log.calls == ["update 1 Renamed -"])
        #expect(model.club?.summary.name == "Renamed")
    }

    @Test func handingOverRemovingAndCancellingCallTheirRoutes() async {
        let log = CallLog()
        let model = await loaded(club()) { api in
            var api = api
            api.handOver = { await log.record("owner \($0) \($1)") }
            api.removeMember = { await log.record("remove \($0) \($1)") }
            api.cancelInvitation = { await log.record("cancel \($0) \($1)") }
            return api
        }
        await model.handOver(to: 2)
        await model.remove(3)
        await model.cancelInvitation(7)
        #expect(await log.calls == ["owner 1 2", "remove 1 3", "cancel 1 7"])
    }

    @Test func finishingThenStartingTheNextInLineStartsIt() async {
        let log = CallLog()
        let model = await loaded(club()) { api in
            var api = api
            api.finishBook = { await log.record("finish \($0)") }
            api.startBook = { await log.record("start \($0) \($1)") }
            return api
        }
        #expect(await model.finish(then: .start("u-b")) == .finished(opensPicker: false, startError: nil))
        #expect(await log.calls == ["finish 1", "start 1 u-b"])
    }

    @Test func finishingToPickAnotherOpensThePicker() async {
        let model = await loaded(club()) { api in
            var api = api
            api.finishBook = { _ in }
            return api
        }
        #expect(await model.finish(then: .pick) == .finished(opensPicker: true, startError: nil))
        #expect(await model.finish(then: .later) == .finished(opensPicker: false, startError: nil))
    }

    @Test func aFailedFinishStartsNothing() async {
        let log = CallLog()
        let model = await loaded(club()) { api in
            var api = api
            api.finishBook = { _ in throw FakeFailure() }
            api.startBook = { await log.record("start \($0) \($1)") }
            return api
        }
        #expect(await model.finish(then: .start("u-b")) == .notFinished)
        #expect(await log.calls.isEmpty)
        #expect(model.writeError == "boom")
    }

    @Test func finishingWhenTheNextBookWontStartSaysSoOnceTheBookIsFinished() async {
        let reads = CallCounter()
        let model = await loaded(club()) { api in
            var api = api
            api.club = { _ in await reads.next() == 1 ? club() : club(clubSummary(book: nil)) }
            api.finishBook = { _ in }
            api.startBook = { _, _ in throw APIError.http(status: 400, message: "that book isn't here") }
            return api
        }
        let outcome = await model.finish(then: .start("u-b"))
        #expect(model.currentBook == nil)
        #expect(outcome == .finished(opensPicker: false, startError: "that book isn't here"))
        // Not in the Finish sheet, which would offer to finish the finished book again.
        #expect(model.writeError == nil)
    }

    @Test func aWriteThatGoesThroughClearsTheLastOnesFailure() async {
        let calls = CallCounter()
        let model = await loaded(club()) { api in
            var api = api
            api.startBook = { _, _ in
                if await calls.next() == 1 { throw APIError.http(status: 400, message: "that book isn't here") }
            }
            return api
        }
        await model.start("u-a")
        #expect(model.writeError == "that book isn't here")
        await model.start("u-b")
        #expect(model.writeError == nil)
    }

    @Test func aSearchThatAnswersClearsTheLastOnesFailure() async {
        let calls = CallCounter()
        let model = await loaded(club()) { api in
            var api = api
            api.invitable = { _, _ in
                if await calls.next() == 1 { throw FakeFailure() }
                return [person(5, "Eve")]
            }
            return api
        }
        _ = await model.invitable("e")
        #expect(model.writeError == "boom")
        #expect(await model.invitable("ev").map(\.name) == ["Eve"])
        #expect(model.writeError == nil)
    }

    @Test func suggestingAndRemovingCallTheirRoutes() async {
        let log = CallLog()
        let model = await loaded(club()) { api in
            var api = api
            api.suggest = { await log.record("suggest \($0) \($1)") }
            api.removeSuggestion = { await log.record("unsuggest \($0) \($1)") }
            return api
        }
        await model.suggest("u-b")
        await model.removeSuggestion("u-b")
        #expect(await log.calls == ["suggest 1 u-b", "unsuggest 1 u-b"])
    }

    @Test func reorderingShowsTheNewOrderAndSendsIt() async {
        let log = CallLog()
        let upNext = ["a", "b", "c"].map { ClubSuggestion(book: clubBook($0), suggestedBy: nil) }
        let value = club(upNext: upNext)
        let model = await loaded(value) { api in
            var api = api
            // The re-read answers the old order, so what's on screen after is the server's.
            api.reorder = { await log.record("order \($0) \($1.joined(separator: ","))") }
            return api
        }
        await model.reorder(["c", "a", "b"])
        #expect(await log.calls == ["order 1 c,a,b"])
    }

    @Test func pickerNotesKnowUpNextAndPastBooks() async {
        let value = club(
            pastBooks: [ClubBook(book: clubBook("old"), startedAt: 1, finishedAt: 2)],
            upNext: [ClubSuggestion(book: clubBook("next"), suggestedBy: nil)]
        )
        let model = await loaded(value)
        #expect(model.upNextUUIDs == ["next"])
        #expect(model.pastUUIDs == ["old"])
    }
}
