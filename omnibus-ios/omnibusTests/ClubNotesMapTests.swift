//  ClubNotesMapTests.swift
//  The club Notes tab's Book Map rules: columns and the reader's place, dots or
//  bars, which chapters open first and in what order, the filters, the sorts,
//  and the words the tab says.

import Foundation
import SwiftUI
import Testing

@testable import omnibus

private func chapter(_ title: String, _ percent: Double, spine: Int64? = nil) -> AlignmentEbookChapter {
    AlignmentEbookChapter(title: title, percent: percent, spineIndex: spine)
}

private func theirs(
    _ id: Int64, author: Int64 = 2, color: HighlightColor = .amber, text: String? = "passage",
    note: String? = nil, made: Int64 = 1
) -> ClubNoteItem {
    .theirs(SharedNote(
        id: id, bookUUID: "u", author: person(author, "Reader \(author)"), byAssistant: false,
        audience: .club, club: NoteClub(id: 1, name: "Club"), color: color, text: text, note: note,
        noteHtml: nil, spineIndex: 1, chapterTitle: nil, bookPositionBp: id, createdAt: made
    ))
}

private func group(_ number: Int?, _ count: Int, id: String? = nil) -> ClubNoteGroup {
    ClubNoteGroup(
        id: id ?? number.map { "c\($0)" } ?? "none", number: number, title: nil,
        items: (0..<count).map { theirs(Int64((number ?? 0) * 1000 + $0)) }
    )
}

struct ClubNotesMapTests {
    // MARK: - Columns

    @Test func columnsStartAtZeroAndSpanTheBookByShare() {
        let columns = ClubNotesMap.columns([chapter("One", 4), chapter("Two", 40), chapter("Three", 70)])
        #expect(columns.map(\.start) == [0, 40, 70])
        #expect(columns.map(\.end) == [40, 70, 100])
        #expect(columns.map(\.title) == ["One", "Two", "Three"])
    }

    @Test func entriesOpeningAtOnePlaceSplitThatStretchEvenly() {
        let columns = ClubNotesMap.columns([chapter("I", 0), chapter("II", 20), chapter("III", 20), chapter("IV", 60)])
        #expect(columns.map(\.start) == [0, 20, 40, 60])
        #expect(columns.map(\.weight) == [20, 20, 20, 40])
    }

    @Test func theReadersColumnIsTheLastOneStartingAtOrBeforeTheirPlace() {
        let columns = ClubNotesMap.columns([chapter("One", 0), chapter("Two", 40), chapter("Three", 70)])
        #expect(ClubNotesMap.column(at: 39, in: columns) == 0)
        #expect(ClubNotesMap.column(at: 40, in: columns) == 1)
        #expect(ClubNotesMap.column(at: 100, in: columns) == 2)
        #expect(ClubNotesMap.column(at: nil, in: columns) == nil)
    }

    @Test func theMapDrawsDotsUpToTheLimitAndBarsOnePastIt() {
        let atLimit = ClubNotesMap.notesByColumn([group(1, ClubNotesMap.dotLimit), group(2, 1)])
        let past = ClubNotesMap.notesByColumn([group(1, ClubNotesMap.dotLimit + 1)])
        let wide: [CGFloat] = [120, 120]
        #expect(ClubNotesMap.drawsDots(atLimit, widths: wide, boxHeight: 44))
        #expect(!ClubNotesMap.drawsDots(past, widths: wide, boxHeight: 44))
    }

    @Test func everyDotStaysInsideItsBoxOnATwentyChapterBookAtPhoneWidth() {
        let columns = ClubNotesMap.columns((0..<20).map { chapter("\($0)", Double($0) * 5) })
        let frames = ClubNotesMap.frames(columns, width: 402 - 2 * Spacing.screen - 24)
        for count in 1...ClubNotesMap.dotLimit {
            let byColumn = ClubNotesMap.notesByColumn([group(1, count)])
            guard ClubNotesMap.drawsDots(byColumn, widths: frames.map(\.w), boxHeight: 44) else { continue }
            for index in 0..<count {
                let at = ClubNotesMap.dotOffset(index, width: frames[0].w, boxHeight: 44)
                #expect(at.y >= 0, "dot \(index + 1) of \(count) sits \(-at.y)pt above its box")
                #expect(at.x + ClubNotesMap.dotSize <= frames[0].w, "dot \(index + 1) of \(count) spills sideways")
            }
        }
    }

    // MARK: - Which chapters open

    @Test func underThirtyNotesEveryChapterStartsOpen() {
        let groups = [group(1, 20), group(3, 9)]
        #expect(ClubNotesMap.initialOpen(groups, readerColumn: 0) == ["c1", "c3"])
        #expect(ClubNotesMap.lead(groups, readerColumn: 0) == nil)
    }

    @Test func atThirtyNotesOnlyTheNearestChapterAtOrBeforeTheReaderOpens() {
        let groups = [group(1, 10), group(27, 10), group(29, 10)]
        // The reader is in chapter 28, which has no notes: 27 is the nearest before it.
        #expect(ClubNotesMap.initialOpen(groups, readerColumn: 27) == ["c27"])
        #expect(ClubNotesMap.initialOpen([group(1, 16), group(2, 15)], readerColumn: 1) == ["c2"])
    }

    @Test func withNoChapterBeforeTheReaderTheFirstOpens() {
        let groups = [group(5, 20), group(9, 11)]
        #expect(ClubNotesMap.initialOpen(groups, readerColumn: 1) == ["c5"])
        #expect(ClubNotesMap.initialOpen(groups, readerColumn: nil) == ["c5"])
    }

    @Test func chaptersArrivingAfterTheNotesReapplyTheRule() {
        // Notes that land before the chapters are grouped by title, then rekeyed by chapter.
        let early = [group(nil, 3, id: "t-Letter 1"), group(nil, 2, id: "none")]
        let seeded = ClubNotesMap.reopened(nil, was: [], groups: early, readerColumn: nil, rekeyed: false)
        let late = [group(4, 3), group(6, 2)]
        #expect(ClubNotesMap.reopened(seeded, was: early.map(\.id), groups: late, readerColumn: 5, rekeyed: true) == ["c4", "c6"])
    }

    @Test func aChapterThatNewlyAppearsOpensOnlyWhileTheRuleOpensEveryChapter() {
        let before = [group(1, 3), group(2, 3)]
        // Chapter 2 folded by hand stays folded; the new chapter 5 opens.
        let after = before + [group(5, 1)]
        #expect(ClubNotesMap.reopened(["c1"], was: before.map(\.id), groups: after, readerColumn: 4, rekeyed: false) == ["c1", "c5"])
        let busy = [group(1, 20), group(2, 15)]
        #expect(ClubNotesMap.reopened(["c2"], was: busy.map(\.id), groups: busy + [group(3, 1)], readerColumn: 1, rekeyed: false) == ["c2"])
    }

    @Test func rowsPutTheLeadFirstAndFoldTheRestUntilExpanded() {
        let groups = [group(1, 10), group(2, 10), group(3, 10)]
        #expect(ClubNotesMap.rows(groups, lead: "c3", othersExpanded: false).map(\.id) == ["c3", "others"])
        #expect(ClubNotesMap.rows(groups, lead: "c3", othersExpanded: true).map(\.id) == ["c3", "c1", "c2"])
        #expect(ClubNotesMap.rows(groups, lead: nil, othersExpanded: false).map(\.id) == ["c1", "c2", "c3"])
    }

    // MARK: - Filters

    @Test func colourKeepsOnlyThatColour() {
        let rose = theirs(1, color: .rose), amber = theirs(2, color: .amber)
        let filter = NoteFilter(colour: .rose)
        #expect(ClubNotesMap.matches(rose, filter))
        #expect(!ClubNotesMap.matches(amber, filter))
    }

    @Test func searchMatchesPassageOrNoteAsTheScopeSays() {
        let inPassage = theirs(1, text: "The fire burned")
        let inNote = theirs(2, text: "Cold", note: "fire imagery again")
        #expect(ClubNotesMap.matches(inPassage, NoteFilter(query: "FIRE")))
        #expect(ClubNotesMap.matches(inNote, NoteFilter(query: "fire")))
        #expect(!ClubNotesMap.matches(inPassage, NoteFilter(scope: .notes, query: "fire")))
        #expect(!ClubNotesMap.matches(inNote, NoteFilter(scope: .passages, query: "fire")))
    }

    @Test func searchMatchesYourOwnNoteWithANoteByItsPassage() {
        var mine = Highlight(
            id: 11, bookUUID: "u", epubCFIRange: "epubcfi(/6/8!/4/2/6,/1:329,/1:400)", color: .rose,
            note: "He waits on the lawn the way he waits on the dock.",
            text: "As my taxi groaned away I saw Gatsby walking toward me across his lawn.",
            clientID: nil, createdAt: 1, spineIndex: 3
        )
        mine.audience = .club
        mine.audienceClubId = 1
        #expect(ClubNotesMap.matches(.mine(mine), NoteFilter(query: "gatsby")))
        let groups = [ClubNoteGroup(id: "c7", number: 7, title: "V", items: [.mine(mine)])]
        #expect(ClubNotesMap.filtered(groups, NoteFilter(query: "gatsby")).count == 1)
    }

    @Test func searchNeverMatchesALinkAddressOrSpoilerText() {
        let link = theirs(1, text: "Cold", note: "See [this](https://fire.example)")
        let spoiler = theirs(2, text: "Cold", note: "It ends in ||fire||.")
        #expect(!ClubNotesMap.matches(link, NoteFilter(query: "fire")))
        #expect(!ClubNotesMap.matches(spoiler, NoteFilter(query: "fire")))
        #expect(ClubNotesMap.matches(link, NoteFilter(query: "this")))
    }

    @Test func filteredDropsGroupsLeftEmpty() {
        let groups = [
            ClubNoteGroup(id: "c1", number: 1, title: nil, items: [theirs(1, color: .rose)]),
            ClubNoteGroup(id: "c2", number: 2, title: nil, items: [theirs(2, color: .blue)]),
        ]
        #expect(ClubNotesMap.filtered(groups, NoteFilter(colour: .blue)).map(\.id) == ["c2"])
    }

    // MARK: - Sorts

    @Test func sortsOrderByTimeColourOrNotesAndKeepBookOrderOtherwise() {
        let first = theirs(1, color: .violet, made: 30)
        let second = theirs(2, color: .amber, note: "a note", made: 10)
        let third = theirs(3, color: .rose, made: 20)
        let items = [first, second, third]
        #expect(ClubNotesMap.sorted(items, by: .bookOrder).map(\.id) == ["n-1", "n-2", "n-3"])
        #expect(ClubNotesMap.sorted(items, by: .newest).map(\.id) == ["n-1", "n-3", "n-2"])
        #expect(ClubNotesMap.sorted(items, by: .oldest).map(\.id) == ["n-2", "n-3", "n-1"])
        #expect(ClubNotesMap.sorted(items, by: .colour).map(\.id) == ["n-2", "n-3", "n-1"])
        #expect(ClubNotesMap.sorted(items, by: .notesFirst).map(\.id) == ["n-2", "n-1", "n-3"])
    }

    // MARK: - Words

    @Test func linesCountInWords() {
        #expect(ClubNotesMap.summary(matches: 14, chapters: 7) == "14 matches in 7 chapters")
        #expect(ClubNotesMap.summary(matches: 1, chapters: 1) == "1 match in 1 chapter")
        #expect(ClubNotesMap.othersLine(27) == "27 other chapters")
        #expect(ClubNotesMap.trailingLine(chapters: 7, withNotes: 3) == "4 more chapters, no notes yet")
        #expect(ClubNotesMap.trailingLine(chapters: 3, withNotes: 3) == nil)
        #expect(ClubNotesMap.avatarsLabel(5) == "Notes from 5 club members")
    }

    @Test func markedUnderlinesEveryMatchIgnoringCase() {
        let marked = ClubNotesMap.marked("House of the house", query: "house", colour: .orange)
        let underlined = marked.runs.filter { $0.underlineStyle != nil }.map { String(marked[$0.range].characters) }
        #expect(underlined == ["House", "house"])
    }

    @Test func markedUnderlinesOnlyWhatTheSearchMatches() {
        #expect(!ClubNotesMap.matches(theirs(1, text: "A café on the corner"), NoteFilter(query: "cafe")))
        let marked = ClubNotesMap.marked("A café on the corner", query: "cafe", colour: .orange)
        #expect(!marked.runs.contains { $0.underlineStyle != nil })
    }

    @Test func aSearchedNoteKeepsItsInlineFormattingAndLinks() {
        let lines = ClubNotesMap.markedNote("See **this** [map](https://example.com)", query: "map", colour: .orange)
        let text = lines.reduce(into: AttributedString()) { $0 += $1 }
        let map = text.runs.first { String(text[$0.range].characters) == "map" }
        let bold = text.runs.first { String(text[$0.range].characters) == "this" }
        #expect(map?.link == URL(string: "https://example.com"))
        #expect(map?.underlineStyle != nil)
        #expect(bold?.inlinePresentationIntent == .stronglyEmphasized)
    }

    @Test func theScopeRowSharesSlackAndNeverOutgrowsItsWidth() {
        #expect(SharedSlackRow.widths([150, 90, 70], available: 404, spacing: 2) == [180, 120, 100])
        let narrow = SharedSlackRow.widths([150, 90, 70], available: 280, spacing: 2)
        #expect(narrow.reduce(0, +) + 4 <= 280.001)
    }

    @MainActor @Test func theScopePillsFitANarrowPhone() {
        let renderer = ImageRenderer(content: NoteScopePills(scope: .constant(.both)))
        renderer.proposedSize = ProposedViewSize(width: 240, height: nil)
        let width = renderer.uiImage?.size.width
        #expect(width != nil)
        #expect((width ?? .infinity) <= 240)
    }

    @Test func aSearchedNoteKeepsTheTypeOfTheNoteUnsearched() {
        #expect(ClubNoteCard<EmptyView>.searchedFont == JournalBody.Face.interface.font)
        #expect(ClubNoteCard<EmptyView>.searchedLineSpacing == JournalBody.Face.interface.lineSpacing)
        #expect(ClubNoteCard<EmptyView>.searchedParagraphSpacing == 13)
    }

    @Test func aPlainNoteIsParagraphsWithoutSpoilers() {
        #expect(ClubNoteCard<EmptyView>.isPlain("Just **words** here."))
        #expect(!ClubNoteCard<EmptyView>.isPlain("It ends in ||fire||."))
        #expect(!ClubNoteCard<EmptyView>.isPlain("- a list"))
    }
}
