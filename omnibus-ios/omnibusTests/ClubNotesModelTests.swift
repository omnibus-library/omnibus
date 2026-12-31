//  ClubNotesModelTests.swift
//  The club's Notes tab against a fake `ClubsAPI`: what it reads, which state
//  it shows, the notes it hands the Book Map and their order, which highlights
//  the picker offers, and sharing with its Undo.

import Foundation
import Testing

@testable import omnibus

private func note(
    _ id: Int64, spine: Int64?, bp: Int64, author: Int64 = 2, range: String? = nil
) -> SharedNote {
    SharedNote(
        id: id, bookUUID: "u-p", author: person(author, "Maya Lin"), byAssistant: false,
        audience: .club, clubs: [NoteClub(id: 1, name: "Sunday Readers")], color: .amber,
        text: "passage \(id)", note: nil, noteHtml: nil, epubCFIRange: range, spineIndex: spine, chapterTitle: nil,
        bookPositionBp: bp, createdAt: 1
    )
}

private func highlight(
    _ id: Int64, spine: Int64? = 1, made: Int64 = 1, audience: SetAudience = .onlyMe
) -> Highlight {
    var row = Highlight(
        id: id, bookUUID: "u-p", epubCFIRange: spine.map { "epubcfi(/6/\(($0 + 1) * 2)!/4/2,/1:0,/1:5)" }, color: .amber, note: nil,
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

/// Turned on partway through a test, to fail the calls after it.
private actor Switch {
    private(set) var on = false

    func flip() { on = true }
}

@MainActor
struct ClubNotesModelTests {
    @Test func anotherMembersHighlightOpensInTheBookAtItsPassage() async {
        let range = "epubcfi(/6/6!/4/2,/1:0,/1:5)"
        let model = ClubNotesModel(
            clubId: 1,
            api: fakeClubsAPI(clubNotes: { _ in
                SharedNotes(notes: [note(9, spine: 2, bp: 3000, range: range), note(10, spine: 2, bp: 3100)], lockedCount: 0)
            })
        )
        await model.load(bookUUID: "u-p")
        let opens = model.notes.map { DetailRead.opensInBook(hasEpub: true, anchor: $0.epubCFIRange) }
        #expect(model.notes.map(\.epubCFIRange) == [range, nil])
        #expect(opens == [true, false])
    }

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
        #expect(model.notes.map(\.id) == [5, 9])
        #expect(model.state(hasBook: true, tracked: true) == .notes)
    }

    @Test func loadReadsYourReadingPositionInTheBook() async {
        let model = ClubNotesModel(
            clubId: 1,
            api: fakeClubsAPI(readingPosition: { uuid in
                BookProgress(
                    bookUUID: uuid,
                    records: [ProgressRecord(bookUUID: uuid, format: .epub, epubCFI: "epubcfi(/6/58!/4/2)", updatedAt: 1)],
                    furthest: .epub
                )
            })
        )
        await model.load(bookUUID: "u-p")
        #expect(model.readingPosition?.furthest == .epub)
        #expect(model.readingPosition?.record(for: .epub)?.epubCFI == "epubcfi(/6/58!/4/2)")
    }

    @Test func loadKeepsTheNotesWhenYourReadingPositionCantBeRead() async {
        let model = ClubNotesModel(
            clubId: 1,
            api: fakeClubsAPI(
                clubNotes: { _ in SharedNotes(notes: [note(9, spine: 2, bp: 3000)], lockedCount: 0) },
                readingPosition: { _ in throw APIError.offline }
            )
        )
        await model.load(bookUUID: "u-p")
        #expect(model.phase == .loaded)
        #expect(model.readingPosition == nil)
        #expect(model.notes.map(\.id) == [9])
    }

    @Test func loadDropsTheLastReadingPositionWhenAReloadFails() async {
        let failing = Switch()
        let model = ClubNotesModel(
            clubId: 1,
            api: fakeClubsAPI(
                clubNotes: { _ in
                    if await failing.on { throw APIError.offline }
                    return .none
                },
                readingPosition: { uuid in BookProgress(bookUUID: uuid, records: [], furthest: .epub) }
            )
        )
        await model.load(bookUUID: "u-p")
        #expect(model.readingPosition != nil)
        await failing.flip()
        await model.load(bookUUID: "u-q")
        #expect(model.readingPosition == nil)
        #expect(model.state(hasBook: true, tracked: true) == .offline)
    }

    @Test func loadForAnotherBookDropsThePreviousReadingPositionBeforeItsAnswerLands() async {
        let started = Gate()
        let release = Gate()
        let model = ClubNotesModel(
            clubId: 1,
            api: fakeClubsAPI(readingPosition: { uuid in
                if uuid == "u-q" {
                    await started.open()
                    await release.wait()
                }
                return BookProgress(
                    bookUUID: uuid, records: [ProgressRecord(bookUUID: uuid, format: .epub, updatedAt: 1)],
                    furthest: .epub
                )
            })
        )
        await model.load(bookUUID: "u-p")
        #expect(model.readingPosition?.bookUUID == "u-p")
        let loading = Task { await model.load(bookUUID: "u-q") }
        await started.wait()
        #expect(model.readingPosition == nil)
        await release.open()
        _ = await loading.result
        #expect(model.readingPosition?.bookUUID == "u-q")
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

    @Test func notesAreYoursSharedWithTheClubAndOthersInBookOrderByTheirIndex() async {
        let model = ClubNotesModel(
            clubId: 1,
            api: fakeClubsAPI(
                clubNotes: { _ in
                    SharedNotes(notes: [note(1, spine: 3, bp: 6000), note(2, spine: 1, bp: 1500), note(3, spine: 1, bp: 900)], lockedCount: 0)
                },
                myHighlights: { _ in [highlight(7, spine: 1, audience: .club(1)), highlight(8, spine: 2)] }
            )
        )
        await model.load(bookUUID: "u-p")
        #expect(Set(model.notes.map(\.id)) == [7, 1, 2, 3])
        // Yours carry their place in the document; others' are kept in passage order after them.
        #expect(HighlightList.sorted(model.notes, by: .book, index: model.index).map(\.id) == [7, 3, 2, 1])
        #expect(model.sharedIndex.author(of: model.notes.first { $0.id == 2 }!)?.name == "Maya Lin")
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

    @Test func setAudienceKeepsATickMadeWhileTheReloadRunsSoTheNextTickBuildsOnIt() async {
        let server = FakeAudienceServer()
        let readHeld = Gate()
        let secondHeld = Gate()
        let model = ClubNotesModel(
            clubId: 1,
            api: fakeClubsAPI(
                myHighlights: { _ in
                    let (read, call) = await server.read()
                    // The reload after the first tick answers late, with what it read before B landed.
                    if call == 2 { await readHeld.wait() }
                    return [highlight(5, audience: read)]
                },
                setAudience: { _, target in
                    if target == .club(1, 2) { await secondHeld.wait() }
                    await server.write(target)
                }
            )
        )
        await model.load(bookUUID: "u-p")

        let tickA = Task { await model.setAudience(model.mine[0], to: .club(1)) }
        #expect(await eventually { server.reads == 2 })
        let tickB = Task { await model.setAudience(model.mine[0], to: .club(1, 2)) }
        #expect(await eventually { model.mine.first?.audienceTarget == .club(1, 2) })
        await readHeld.open()
        await tickA.value
        #expect(model.mine.first?.audienceTarget == .club(1, 2))

        let pickC = model.mine[0].audienceTarget.toggling(.club(3))
        let tickC = Task { await model.setAudience(model.mine[0], to: pickC) }
        await secondHeld.open()
        await tickB.value
        await tickC.value
        #expect(server.writes == [.club(1), .club(1, 2), .club(1, 2, 3)])
        #expect(server.audience == .club(1, 2, 3))
        #expect(model.mine.first?.audienceTarget == .club(1, 2, 3))
    }
}

/// One highlight's audience as a fake server holds it, and the reads and writes it took.
@MainActor
private final class FakeAudienceServer {
    var audience = SetAudience.onlyMe
    var reads = 0
    var writes: [SetAudience] = []

    func read() -> (SetAudience, Int) {
        reads += 1
        return (audience, reads)
    }

    func write(_ target: SetAudience) {
        writes.append(target)
        audience = target
    }
}
