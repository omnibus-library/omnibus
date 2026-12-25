//  BookMapSharedNotesTests.swift
//  The Book Map with other readers' notes in it: a shared note placed by the spine document and title
//  the server filed it under, listed beside the reader's highlights but never counted, kept in passage
//  order, found by the search, and the faces and words the map and rows show for them. Also select
//  mode's ticks, and the club Notes tab's rules that now run on the same map.

import Foundation
import SwiftUI
import Testing

@testable import omnibus

/// Another reader's note, as the server sends it: a spine document, a passage position and, when the
/// server could place it in the text, its range.
private func shared(
    _ id: Int64, spine: Int64?, title: String? = nil, at bp: Int64 = 0, author: Int64 = 2,
    color: HighlightColor = .amber, text: String = "passage", note: String? = nil, range: String? = nil
) -> SharedNote {
    SharedNote(
        id: id, bookUUID: "book", author: person(author, "Reader \(author)"), byAssistant: false,
        audience: .club, clubs: [NoteClub(id: 1, name: "Sunday Readers")], color: color, text: text, note: note,
        noteHtml: nil, epubCFIRange: range, spineIndex: spine, chapterTitle: title, bookPositionBp: bp,
        createdAt: id
    )
}

@Suite("Book map with shared notes")
struct BookMapSharedPlacementTests {
    private let structure = epubStructure(("I", 1, 0), ("III", 2, 30), ("IV", 2, 30), ("V", 5, 70))

    @Test("places another reader's note in the chapter its spine document opens")
    func placesASharedNoteInTheChapterItsDocumentOpens() {
        let map = BookMapRules.build([], others: [shared(1, spine: 5).asHighlight], structure: structure)

        #expect(ids(map.columns[3].others) == [1])
    }

    @Test("lets the server's chapter title pick among the entries sharing one document")
    func letsTheTitlePickAmongEntriesSharingADocument() {
        let notes = [shared(1, spine: 2, title: "IV"), shared(2, spine: 2, title: "III"), shared(3, spine: 2)]

        let map = BookMapRules.build([], others: notes.map(\.asHighlight), structure: structure)

        #expect(ids(map.columns[1].others) == [2, 3])
        #expect(ids(map.columns[2].others) == [1])
        #expect(map.placedColumns[1] == 2)
    }

    @Test("files a note in the chapter it falls in when no entry opens in its document")
    func filesANoteInTheChapterItFallsIn() {
        let map = BookMapRules.build([], others: [shared(1, spine: 4).asHighlight], structure: structure)

        #expect(ids(map.columns[2].others) == [1])
    }

    @Test("lists a note with no document, or in a PDF's map, apart and uncounted")
    func listsANoteWithNoPlaceApartAndUncounted() {
        let pdf = pdfStructure(("Cover", 0, 0), ("One", 9, 50))

        let unfiled = BookMapRules.build([], others: [shared(1, spine: nil).asHighlight], structure: structure)
        let inPdf = BookMapRules.build([], others: [shared(2, spine: 3).asHighlight], structure: pdf)

        #expect(ids(unfiled.othersUnplaced) == [1])
        #expect(ids(inPdf.othersUnplaced) == [2])
        #expect(unfiled.total == 0)
    }
}

@Suite("Shared notes never count")
struct BookMapSharedCountingTests {
    private let structure = epubStructure(("A", 0, 0), ("B", 4, 50))

    @Test("lists a chapter holding only other readers' notes without counting them")
    func listsAChapterOfOnlyOthersNotesUncounted() {
        let others = (1...20).map { shared(Int64($0), spine: 4).asHighlight }

        let map = BookMapRules.build([onSpine(100, 0)], others: others, structure: structure)

        #expect(map.filled.map { $0.index } == [0, 1])
        #expect(map.total == 1)
        #expect(map.othersTotal == 20)
        #expect(map.marks == .dots)
        #expect(map.columns[1].highlights.isEmpty)
    }

    @Test("never lets a chapter of other readers' notes lead the open rule")
    func neverLetsOthersNotesLeadTheOpenRule() {
        var map = aMap([10: 30])
        map.columns[27].others = [shared(1, spine: 27).asHighlight]

        #expect(BookMapRules.initialOpen(map, position: 28) == [10])
    }

    @Test("opens a chapter of other readers' notes with the rest under the threshold")
    func opensAChapterOfOthersNotesUnderTheThreshold() {
        var map = aMap([3: 2])
        map.columns[5].others = [shared(1, spine: 5).asHighlight]

        #expect(BookMapRules.initialOpen(map, position: nil) == [3, 5])
    }

    @Test("counts other readers' notes among a search's matches")
    func countsOthersNotesAmongMatches() {
        var map = aMap([3: 2])
        map.columns[5].others = [shared(1, spine: 5).asHighlight]

        #expect(HighlightList.searchSummary(map) == "3 matches in 2 chapters")
    }

    @Test("jumps from the All view to a chapter of only other readers' notes by chapter")
    func jumpsFromAllToAChapterOfOnlyOthersNotes() {
        var map = aMap([3: 2])
        map.columns[5].others = [shared(1, spine: 5).asHighlight]
        var browse = HighlightsBrowse(map: map, readingColumn: nil)
        browse.view = .all

        #expect(browse.jump(to: 5, in: map) == .row(.chapter(5)))
        #expect(browse.view == .chapters)
    }
}

@Suite("Shared note index")
struct SharedNoteIndexTests {
    @Test("sorts other readers' notes among the reader's own in one document by where each passage starts")
    func sortsOthersNotesAmongTheReadersOwnByRange() {
        let notes = SharedNoteIndex([
            shared(1, spine: 2, at: 900, range: "epubcfi(/6/6!/4/10,/1:0,/1:5)"),
            shared(2, spine: 2, at: 300, range: "epubcfi(/6/6!/4/4,/1:0,/1:5)"),
        ])
        let mine = [onSpine(3, 2, at: 2), onSpine(4, 2, at: 6), onSpine(5, 2, at: 12)]
        let index = HighlightIndex(mine).merging(notes.index)

        #expect(ids(HighlightList.sorted(mine + notes.items, by: .book, index: index)) == [3, 2, 4, 1, 5])
    }

    @Test("keeps other readers' notes with no range in passage order, after the reader's own")
    func keepsOthersNotesInPassageOrder() {
        let notes = SharedNoteIndex([shared(1, spine: 2, at: 900), shared(2, spine: 2, at: 300)])
        let mine = onSpine(3, 2)
        let index = HighlightIndex([mine]).merging(notes.index)

        #expect(ids(HighlightList.sorted(notes.items + [mine], by: .book, index: index)) == [3, 2, 1])
    }

    @Test("names each note's writer, and each writer once in the order their notes come")
    func namesEachWriterOnce() {
        let notes = SharedNoteIndex([shared(1, spine: 1, author: 7), shared(2, spine: 1, author: 8), shared(3, spine: 1, author: 7)])

        #expect(notes.author(of: notes.items[1])?.userId == 8)
        #expect(notes.author(of: onSpine(9, 1)) == nil)
        #expect(notes.people(in: notes.items + [onSpine(9, 1)]).map(\.userId) == [7, 8])
    }

    @Test("turns a shared note into a highlight that keeps its range, place and audience")
    func turnsASharedNoteIntoAHighlight() {
        let range = "epubcfi(/6/8!/4/2,/1:0,/1:5)"
        let item = shared(4, spine: 3, title: "Three", color: .rose, range: range).asHighlight

        #expect(item.epubCFIRange == range)
        #expect(item.spineIndex == 3)
        #expect(item.chapterTitle == "Three")
        #expect(item.color == .rose)
        #expect(item.audienceTarget == .club(1))
    }
}

@Suite("Open in book on others' highlights")
struct SharedOpenInBookTests {
    @Test("offers it for a passage in the EPUB, and never for one with no place there")
    func offersOpenInBookForAPlacedPassage() {
        let placed = shared(1, spine: 3, range: "epubcfi(/6/8!/4/2,/1:0,/1:5)").asHighlight
        let unplaced = shared(2, spine: 3).asHighlight

        #expect(DetailRead.opensInBook(hasEpub: true, anchor: placed.epubCFIRange))
        #expect(!DetailRead.opensInBook(hasEpub: true, anchor: unplaced.epubCFIRange))
        #expect(!DetailRead.opensInBook(hasEpub: false, anchor: placed.epubCFIRange))
    }

    @Test("places a passage by its range in the chapter it falls in")
    func placesAPassageByItsRange() {
        let structure = epubStructure(("I", 1, 0), ("III", 2, 30), ("V", 5, 70))
        let item = shared(1, spine: 2, range: "epubcfi(/6/6!/4/2,/1:0,/1:5)").asHighlight

        #expect(ids(BookMapRules.build([], others: [item], structure: structure).columns[1].others) == [1])
    }
}

@Suite("Highlights rows taking in a later list")
struct HighlightsReconcileTests {
    @Test("opens a chapter that gains its first item while the rule opens every chapter")
    func opensANewlyFilledChapterUnderTheThreshold() {
        var browse = HighlightsBrowse(map: aMap([3: 1]), readingColumn: nil)
        browse.reconcile(with: aMap([3: 1, 6: 1]))

        #expect(browse.isOpen(.chapter(6)))
        #expect(browse.rows(in: aMap([3: 1, 6: 1])).folded.isEmpty)
    }

    @Test("keeps a newly filled chapter closed when the rule chose one chapter")
    func keepsANewlyFilledChapterClosedOverTheThreshold() {
        var browse = HighlightsBrowse(map: aMap([26: 15, 28: 15]), readingColumn: 27)
        browse.reconcile(with: aMap([10: 1, 26: 15, 28: 15]))

        #expect(!browse.isOpen(.chapter(10)))
        #expect(browse.rows(in: aMap([10: 1, 26: 15, 28: 15])).lead.map { $0.index } == [26])
    }

    @Test("leaves a chapter the reader closed closed")
    func leavesAClosedChapterClosed() {
        var browse = HighlightsBrowse(map: aMap([3: 1, 6: 1]), readingColumn: nil)
        browse.toggle(.chapter(3))
        browse.reconcile(with: aMap([3: 2, 6: 1]))

        #expect(!browse.isOpen(.chapter(3)))
    }
}

@Suite("Highlight filters for select mode")
struct HighlightUnsharedFilterTests {
    @Test("keeps only the highlights no one else can see under Not shared yet")
    func keepsOnlyUnsharedHighlights() {
        var shared = aHighlight(id: 2)
        shared.audience = .everyone
        let list = [aHighlight(id: 1), shared]

        #expect(ids(HighlightList.filtered(list, by: HighlightFilter(unsharedOnly: true))) == [1])
        #expect(ids(HighlightList.filtered(list, by: HighlightFilter())) == [1, 2])
    }
}

@Suite("Highlight selection")
struct HighlightSelectionTests {
    private let chapter = [aHighlight(id: 1), aHighlight(id: 2), aHighlight(id: 3)]

    @Test("ticks and unticks one highlight")
    func ticksAndUnticksOne() {
        var selection = HighlightSelection()
        selection.toggle(chapter[0])
        #expect(selection.isTicked(chapter[0]))
        selection.toggle(chapter[0])
        #expect(selection.count == 0)
    }

    @Test("ticks a chapter's shown highlights, shows it partly ticked, and unticks it once full")
    func ticksAChapter() {
        var selection = HighlightSelection()
        selection.toggle(chapter[1])
        #expect(selection.state(of: chapter) == .some)
        selection.toggle(chapter: chapter)
        #expect(selection.state(of: chapter) == .all)
        selection.toggle(chapter: chapter)
        #expect(selection.state(of: chapter) == .none)
    }

    @Test("unticks a highlight a filter hides")
    func untickAHiddenHighlight() {
        var selection = HighlightSelection()
        selection.toggle(chapter: chapter)
        selection.keep(only: [chapter[0], chapter[2]])

        #expect(selection.count == 2)
        #expect(HighlightSelection.barLine(selection.count) == "2 selected")
        #expect(ids(selection.picked(from: chapter)) == [1, 3])
    }
}

@Suite("Book map words")
struct BookMapWordsTests {
    @Test("counts highlights in its lines, whoever made them")
    func countsHighlightsInItsLines() {
        #expect(BookMapRules.foldLine(chapters: 27, items: 480) == "27 other chapters · 480 highlights")
        #expect(BookMapRules.foldLine(chapters: 1, items: 1) == "1 other chapter · 1 highlight")
        #expect(BookMapRules.foldLine(chapters: 2, items: 0) == "2 other chapters")
        #expect(BookMapRules.emptyChaptersLine(4) == "4 more chapters, no highlights yet")
        #expect(BookMapRules.emptyChaptersLine(1) == "1 more chapter, no highlights yet")
        #expect(BookMapRules.avatarsLabel(1) == "Highlights from 1 club member")
        #expect(BookMapRules.avatarsLabel(5) == "Highlights from 5 club members")
    }
}

@Suite("Search marking")
struct SearchMarkingTests {
    @Test("marks only what the search matches, so an accented word stays unmarked")
    func marksOnlyWhatTheSearchMatches() {
        let list = [aHighlight(id: 1, text: "A café on the corner")]

        let marked = JournalMarkdown.marking(AttributedString("A café on the corner"), query: "cafe")

        #expect(HighlightList.filtered(list, by: HighlightFilter(query: "cafe")).isEmpty)
        #expect(!marked.runs.contains { $0.underlineStyle != nil })
    }

    @Test("keeps a note's inline formatting and links where it marks a match")
    func keepsFormattingAndLinks() {
        let text = JournalMarkdown.marking(
            JournalMarkdown.inline("See **this** [map](https://example.com)"), query: "map"
        )
        let map = text.runs.first { String(text[$0.range].characters) == "map" }
        let bold = text.runs.first { String(text[$0.range].characters) == "this" }

        #expect(map?.link == URL(string: "https://example.com"))
        #expect(map?.underlineStyle != nil)
        #expect(bold?.inlinePresentationIntent == .stronglyEmphasized)
    }
}

@Suite("Highlights controls")
struct HighlightsControlsTests {
    @Test("shares the slack of a stretched pill and never outgrows its width")
    func sharesSlackAndNeverOutgrows() {
        #expect(SharedSlackRow.widths([150, 90, 70], available: 404, spacing: 2) == [180, 120, 100])
        let narrow = SharedSlackRow.widths([150, 90, 70], available: 280, spacing: 2)
        #expect(narrow.reduce(0, +) + 4 <= 280.001)
    }

    @Test("tapReach grows a slim control to 44 tall and leaves a tall one alone", arguments: [
        (30.0, 44.0), (31.0, 44.0), (34.0, 44.0), (50.0, 50.0),
    ])
    func tapReachGrowsASlimControlTo44(_ height: Double, _ reach: Double) {
        let rect = CGRect(x: 0, y: 10, width: 100, height: height)
        let shape = TapReach().path(in: rect).boundingRect

        // A path keeps its points as floats.
        #expect(abs(shape.height - reach) < 0.001)
        #expect(abs(shape.midY - rect.midY) < 0.001)
    }

    @MainActor @Test("fits the search's scope pill on a narrow phone")
    func fitsTheScopePillOnANarrowPhone() {
        let pill = PillSwitch(
            options: HighlightScope.allCases, selection: .both, label: { $0.label }, stretches: true
        ) { _ in }
        let renderer = ImageRenderer(content: pill)
        renderer.proposedSize = ProposedViewSize(width: 240, height: nil)
        let width = renderer.uiImage?.size.width

        #expect(width != nil)
        #expect((width ?? .infinity) <= 240)
    }
}
