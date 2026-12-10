//  ClubNotesModelTests.swift
//  The club's Notes tab against a fake `ClubsAPI`: what it reads, which state
//  it shows, the order notes come in, which highlights the picker offers, and
//  sharing with its Undo.

import Foundation
import Testing

@testable import omnibus

private func note(_ id: Int64, spine: Int64?, bp: Int64, author: Int64 = 2) -> SharedNote {
    SharedNote(
        id: id, bookUUID: "u-p", author: person(author, "Maya Lin"), byAssistant: false,
        audience: .club, clubs: [NoteClub(id: 1, name: "Sunday Readers")], color: .amber,
        text: "passage \(id)", note: nil, noteHtml: nil, spineIndex: spine, chapterTitle: nil,
        bookPositionBp: bp, createdAt: 1
    )
}

private func highlight(
    _ id: Int64, spine: Int64? = 1, made: Int64 = 1, audience: SetAudience = .onlyMe
) -> Highlight {
    var row = Highlight(
        id: id, bookUUID: "u-p", epubCFIRange: "epubcfi(/6/4)", color: .amber, note: nil,
        text: "mine \(id)", clientID: nil, createdAt: made, spineIndex: spine
    )
    row.setAudience(audience, clubs: [])
    return row
}

/// Records each audience write as `ids→audience`.
private actor AudienceLog {
    private(set) var writes: [String] = []

    func record(_ highlights: [Highlight], _ target: SetAudience) {
        let ids = highlights.map { String($0.id) }.sorted().joined(separator: ",")
        let clubs = target.clubIds.map(String.init).joined(separator: "+")
        writes.append("\(ids)→\(target.audience.rawValue)\(clubs.isEmpty ? "" : ":\(clubs)")")
    }
}

@MainActor
struct ClubNotesModelTests {
    @Test func loadReadsTheClubsNotesAndYourHighlightsInTheBook() async {
        let model = ClubNotesModel(
            clubId: 1,
            api: fakeClubsAPI(
                clubNotes: { _ in SharedNotes(notes: [note(9, spine: 2, bp: 3000)], lockedCount: 4) },
                myHighlights: { _ in [highlight(5, audience: .club(1)), highlight(6)] }
            )
        )
        await model.load(bookUUID: "u-p")
        #expect(model.phase == .loaded)
        #expect(model.shared.lockedCount == 4)
        #expect(model.items.map(\.id) == ["h-5", "n-9"])
        #expect(model.state(hasBook: true, tracked: true) == .notes)
    }

    @Test func loadShowsTheOfflineStateWhenTheServerCantBeReached() async {
        let model = ClubNotesModel(clubId: 1, api: fakeClubsAPI(clubNotes: { _ in throw APIError.offline }))
        await model.load(bookUUID: "u-p")
        #expect(model.state(hasBook: true, tracked: true) == .offline)
    }

    @Test func loadBetweenBooksAsksNothingAndShowsTheEmptyState() async {
        let model = ClubNotesModel(clubId: 1, api: fakeClubsAPI(clubNotes: { _ in throw FakeFailure() }))
        await model.load(bookUUID: nil)
        #expect(model.state(hasBook: false, tracked: false) == .empty)
    }

    @Test func stateIsNotTrackedWhenYourPlaceIsUnknownAndNothingUnlocked() async {
        let model = ClubNotesModel(
            clubId: 1, api: fakeClubsAPI(clubNotes: { _ in SharedNotes(notes: [], lockedCount: 3) })
        )
        await model.load(bookUUID: "u-p")
        #expect(model.state(hasBook: true, tracked: false) == .notTracked)
        #expect(model.state(hasBook: true, tracked: true) == .notes)
    }

    @Test func stateIsEmptyWithNoNotesAndNoneAhead() async {
        let model = ClubNotesModel(clubId: 1, api: fakeClubsAPI())
        await model.load(bookUUID: "u-p")
        #expect(model.state(hasBook: true, tracked: true) == .empty)
    }

    @Test func orderedPutsNotesInBookOrderWithYoursAfterOthersInTheirDocument() {
        let items = ClubNotesModel.ordered(
            theirs: [note(1, spine: 3, bp: 6000), note(2, spine: 1, bp: 1500), note(3, spine: nil, bp: 9000)],
            mine: [highlight(7, spine: 1, made: 9), highlight(8, spine: 1, made: 2), highlight(9, spine: 2)]
        )
        #expect(items.map(\.id) == ["n-2", "h-8", "h-7", "h-9", "n-1", "n-3"])
    }

    @Test func shareableLeavesOutWhatIsAlreadyWithThisClub() async {
        let model = ClubNotesModel(
            clubId: 1,
            api: fakeClubsAPI(myHighlights: { _ in
                [highlight(5, audience: .club(1)), highlight(6, spine: 2), highlight(7, spine: 1, audience: .everyone)]
            })
        )
        await model.load(bookUUID: "u-p")
        #expect(model.shareable.map(\.id) == [7, 6])
    }

    @Test func shareSendsTheClubAndUndoPutsEachBackWhereItWas() async {
        let log = AudienceLog()
        let model = ClubNotesModel(
            clubId: 1,
            api: fakeClubsAPI(
                myHighlights: { _ in [highlight(6), highlight(7, audience: .everyone)] },
                setAudiences: { await log.record($0, $1) }
            )
        )
        await model.load(bookUUID: "u-p")
        let picked = model.shareable
        #expect(await model.share(picked))
        #expect(model.undo?.text == "2 highlights shared.")

        await model.undoShare()
        #expect(model.undo == nil)
        let writes = await log.writes
        #expect(writes.first == "6,7→club:1")
        #expect(Set(writes.dropFirst()) == ["6→private", "7→everyone"])
    }

    @Test func aRefusedShareSaysWhyAndOffersNoUndo() async {
        let model = ClubNotesModel(
            clubId: 1,
            api: fakeClubsAPI(
                myHighlights: { _ in [highlight(6)] },
                setAudiences: { _, _ in throw APIError.http(status: 400, message: "the club isn't reading this book") }
            )
        )
        await model.load(bookUUID: "u-p")
        #expect(await model.share(model.shareable) == false)
        #expect(model.undo == nil)
        #expect(model.writeError == "the club isn't reading this book")
    }

    @Test func setAudienceSkipsTheCallWhenNothingChanges() async {
        let log = AudienceLog()
        let mine = highlight(5, audience: .club(1))
        let model = ClubNotesModel(
            clubId: 1,
            api: fakeClubsAPI(myHighlights: { _ in [mine] }, setAudience: { await log.record([$0], $1) })
        )
        await model.load(bookUUID: "u-p")
        await model.setAudience(mine, to: .club(1))
        await model.setAudience(mine, to: .onlyMe)
        #expect(await log.writes == ["5→private"])
    }

    @Test func setAudienceShowsTheChangeBeforeTheServerAnswers() async {
        let gate = AsyncStream<Void>.makeStream()
        let mine = highlight(5, audience: .club(1))
        let model = ClubNotesModel(
            clubId: 1,
            api: fakeClubsAPI(
                myHighlights: { _ in [mine] },
                setAudience: { _, _ in for await _ in gate.stream { break } }
            )
        )
        await model.load(bookUUID: "u-p")
        let write = Task { await model.setAudience(mine, to: .club(1, 2)) }
        await Task.yield()
        #expect(model.mine.first?.audienceTarget == .club(1, 2))
        gate.continuation.yield()
        await write.value
    }

    @Test func aNoteSharedWithSeveralClubsCountsAsSharedWithThisOne() async {
        let model = ClubNotesModel(
            clubId: 1,
            api: fakeClubsAPI(
                clubNotes: { _ in .none },
                myHighlights: { _ in [highlight(5, audience: .club(1, 2)), highlight(6, audience: .club(2))] }
            )
        )
        await model.load(bookUUID: "u-p")
        #expect(model.mineShared.map(\.id) == [5])
        #expect(model.shareable.map(\.id) == [6])
    }

    @Test func shareAddsThisClubAndKeepsTheOthersEachHighlightHas() async {
        let log = AudienceLog()
        let model = ClubNotesModel(
            clubId: 1,
            api: fakeClubsAPI(
                myHighlights: { _ in [highlight(6, audience: .club(2)), highlight(7)] },
                setAudiences: { await log.record($0, $1) }
            )
        )
        await model.load(bookUUID: "u-p")
        #expect(await model.share(model.shareable))
        #expect(Set(await log.writes) == ["6→club:1+2", "7→club:1"])
    }

    // MARK: - Chapters

    private func chapter(_ title: String, spine: Int64?) -> AlignmentEbookChapter {
        AlignmentEbookChapter(title: title, percent: 0, spineIndex: spine)
    }

    @Test func groupedFilesEachNoteUnderTheChapterItsSpineDocumentBelongsTo() {
        let items: [ClubNoteItem] = [
            .theirs(note(1, spine: 2, bp: 100)), .mine(highlight(2, spine: 3)), .theirs(note(3, spine: 5, bp: 900))
        ]
        let groups = ClubNotesModel.grouped(
            items, chapters: [chapter("Down the Hole", spine: 2), chapter("  ", spine: 5)]
        )
        #expect(groups.map(\.id) == ["c1", "c2"])
        #expect(groups.map(\.number) == [1, 2])
        #expect(groups.map(\.title) == ["Down the Hole", nil])
        #expect(groups.map { $0.items.map(\.id) } == [["n-1", "h-2"], ["n-3"]])
    }

    @Test func groupedPicksAmongChaptersSharingADocumentByTheNotesTitleAndKeepsBookOrder() {
        var third = note(1, spine: 2, bp: 100)
        third.chapterTitle = "III"
        var fourth = note(2, spine: 2, bp: 300)
        fourth.chapterTitle = "IV"
        var mine = highlight(3, spine: 2)
        mine.chapterTitle = "III"
        let groups = ClubNotesModel.grouped(
            [.theirs(third), .theirs(fourth), .mine(mine), .theirs(note(4, spine: 1, bp: 50))],
            chapters: [chapter("I", spine: 1), chapter("III", spine: 2), chapter("IV", spine: 2)]
        )
        #expect(groups.map(\.id) == ["c1", "c2", "c3"])
        #expect(groups.map { $0.items.map(\.id) } == [["n-4"], ["n-1", "h-3"], ["n-2"]])
    }

    @Test func groupedFallsBackToTheServersTitleThenToNoChapter() {
        var titled = note(1, spine: nil, bp: 100)
        titled.chapterTitle = "Prologue"
        let groups = ClubNotesModel.grouped(
            [.theirs(titled), .theirs(note(2, spine: 0, bp: 200))], chapters: [chapter("One", spine: 1)]
        )
        #expect(groups.map(\.id) == ["t-Prologue", "none"])
        #expect(groups.map(\.number) == [nil, nil])
        #expect(groups.map(\.title) == ["Prologue", nil])
    }

    @Test func aChapterRowNamesItsTitleItsNumberOrNeither() {
        let both = ClubNoteGroup(id: "c2", number: 2, title: "The Pool", items: [])
        let numbered = ClubNoteGroup(id: "c3", number: 3, title: nil, items: [])
        let neither = ClubNoteGroup(id: "none", number: nil, title: nil, items: [])
        #expect(ClubChapterRow.title(both) == "The Pool")
        #expect(ClubChapterRow.eyebrow(both) == "Ch. 2")
        #expect(ClubChapterRow.title(numbered) == "Chapter 3")
        #expect(ClubChapterRow.eyebrow(numbered) == nil)
        #expect(ClubChapterRow.title(neither) == "No chapter")
        #expect(ClubChapterRow.eyebrow(neither) == nil)
    }

    @Test func aCardsFooterLeadsWithItsChapterWhenItHasOne() {
        let made: Int64 = 1_796_817_600
        let day = DetailFormat.shortDay(unix: made)
        #expect(ClubNoteLine.footer(chapter: 2, createdAt: made) == "Ch. 2 \u{b7} \(day)")
        #expect(ClubNoteLine.footer(chapter: nil, createdAt: made) == day)
    }
}
