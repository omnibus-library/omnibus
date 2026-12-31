//  BookMapTests.swift
//  The Highlights tab's book map as rules: the structure a book gives, the column
//  each highlight sits in, dots or bars, which chapters start open, and where the
//  reader's marker goes. Ported from the web client's `bookMap.test.ts`.

import Foundation
import Testing

@testable import omnibus

/// An outline as the server may list it: the Index first, though it is the last page range.
private let unorderedOutline = chapterList(
    spineCount: 300, [("Index", 290), ("Chapter I", 10), ("Chapter II", 100)]
)

@Suite("Book structure")
struct BookStructureTests {
    @Test("uses the alignment's table of contents in a book with a PDF too")
    func usesTheAlignmentTocInABookWithAPdfToo() {
        let chapters = toc(("One", 0, 0), ("Two", 4, 50))

        let structure = BookMapRules.structure(
            toc: chapters, list: chapterList(spineCount: 300), hasEpub: true
        )

        #expect(structure == BookStructure(format: .epub, chapters: chapters))
    }

    @Test("uses the chapters route's table of contents for an EPUB the alignment has none for")
    func usesTheChaptersRouteTocWhenTheAlignmentHasNone() {
        let list = chapterList(spineCount: 10, [("One", 0), ("Two", 5)])

        let structure = BookMapRules.structure(toc: [], list: list, hasEpub: true)

        #expect(structure?.format == .epub)
        #expect(structure?.chapters.map { $0.title } == ["One", "Two"])
        #expect(structure?.chaptered == true)
    }

    @Test("falls back to sections for an EPUB table of contents with one entry")
    func fallsBackToSectionsForAOneEntryEpubToc() {
        let structure = BookMapRules.structure(
            toc: toc(("Book", 0, 0)), list: chapterList(spineCount: 8), hasEpub: true
        )

        #expect(structure?.format == .epub)
        #expect(structure?.chapters.count == 8)
        #expect(structure?.chapters.first?.title == "Section 1")
        #expect(structure?.chaptered == false)
    }

    @Test("falls back to page ranges for a PDF outline with one entry")
    func fallsBackToPageRangesForAOneEntryPdfOutline() {
        let list = chapterList(spineCount: 300, [("Book", 0)])

        let structure = BookMapRules.structure(toc: [], list: list, hasEpub: false)

        #expect(structure?.format == .pdf)
        #expect(structure?.chapters.count == 12)
        #expect(structure?.chapters.first?.title == "Pages 1\u{2013}25")
        #expect(structure?.chaptered == false)
    }

    @Test("orders a PDF outline by page")
    func ordersAPdfOutlineByPage() {
        let structure = BookMapRules.structure(toc: [], list: unorderedOutline, hasEpub: false)

        #expect(structure?.chapters.map { $0.title } == ["Chapter I", "Chapter II", "Index"])
    }

    @Test("falls back to one equal section per spine document")
    func fallsBackToOneEqualSectionPerSpineDocument() throws {
        let structure = try #require(
            BookMapRules.structure(toc: [], list: chapterList(spineCount: 12), hasEpub: true)
        )

        #expect(structure.format == .epub)
        #expect(structure.chapters.map { $0.title } == (1...12).map { "Section \($0)" })
        #expect(structure.chapters.compactMap { $0.spineIndex } == (0..<12).map { Int64($0) })
        #expect(structure.chapters[6].percent == 50)
        #expect(abs(structure.chapters[11].percent - 91.67) < 0.01)
    }

    @Test("uses a PDF's outline")
    func usesAPdfOutline() {
        let list = chapterList(
            spineCount: 200, [("Cover", 0), ("Chapter I", 50), ("Chapter II", 150)]
        )

        let structure = BookMapRules.structure(toc: [], list: list, hasEpub: false)

        #expect(structure == pdfStructure(("Cover", 0, 0), ("Chapter I", 50, 25), ("Chapter II", 150, 75)))
    }

    @Test("falls back to 25-page ranges for a PDF without an outline, the last one partial")
    func fallsBackTo25PageRangesForAPdfWithoutAnOutline() throws {
        let structure = try #require(
            BookMapRules.structure(toc: [], list: chapterList(spineCount: 210), hasEpub: false)
        )

        #expect(structure.format == .pdf)
        #expect(structure.chapters.count == 9)
        #expect(structure.chapters[0].title == "Pages 1\u{2013}25")
        #expect(structure.chapters[0].spineIndex == 0)
        #expect(structure.chapters[1].title == "Pages 26\u{2013}50")
        #expect(structure.chapters[8].title == "Pages 201\u{2013}210")
        #expect(structure.chapters[8].spineIndex == 200)
    }

    @Test("has no structure for a book without text")
    func hasNoStructureForABookWithoutText() {
        let list = chapterList(spineCount: 0, hasText: false)

        #expect(BookMapRules.structure(toc: [], list: list, hasEpub: false) == nil)
    }

    @Test("has no structure for a book of a single document", arguments: [
        (1, true), (20, false),
    ])
    func hasNoStructureForASingleDocument(_ spineCount: Int, _ hasEpub: Bool) {
        let list = chapterList(spineCount: Int64(spineCount))

        #expect(BookMapRules.structure(toc: [], list: list, hasEpub: hasEpub) == nil)
    }
}

@Suite("Book map placement")
struct BookMapPlacementTests {
    @Test("places a highlight before the first entry in the first column")
    func placesAHighlightBeforeTheFirstEntryInTheFirstColumn() {
        let structure = epubStructure(("A", 4, 0), ("B", 8, 50))

        let map = BookMapRules.build([onSpine(1, 0)], structure: structure)

        #expect(ids(map.columns[0].highlights) == [1])
        #expect(map.unplaced.isEmpty)
    }

    @Test("splits one spine document evenly between its entries")
    func splitsOneSpineDocumentEvenlyBetweenItsEntries() {
        let structure = epubStructure(("A", 1, 0), ("B", 2, 40), ("C", 2, 40), ("D", 3, 80))

        let map = BookMapRules.build([], structure: structure)

        #expect(map.columns.map { $0.weight } == [40, 20, 20, 20])
    }

    @Test("titles an untitled entry by its section")
    func titlesAnUntitledEntryByItsSection() {
        let structure = epubStructure(("A", 0, 0), ("   ", 6, 50))

        let map = BookMapRules.build([], structure: structure)

        #expect(map.columns.map { $0.title } == ["A", "Section 7"])
    }

    @Test("keeps each column's highlights in book order")
    func keepsEachColumnsHighlightsInBookOrder() {
        let structure = epubStructure(("A", 2, 0), ("B", 6, 50))

        let map = BookMapRules.build(
            [onSpine(1, 2, at: 10), onSpine(2, 2, at: 2)], structure: structure
        )

        #expect(ids(map.columns[0].highlights) == [2, 1])
    }

    @Test("lists a PDF highlight in an EPUB book under PDF pages")
    func listsAPdfHighlightInAnEpubBookUnderPdfPages() {
        let structure = epubStructure(("A", 0, 0), ("B", 4, 50))

        let map = BookMapRules.build([onPage(1, 3)], structure: structure)

        #expect(ids(map.pdfPages) == [1])
        #expect(map.columns.allSatisfy { $0.highlights.isEmpty })
    }

    @Test("lists a highlight with no readable place under unplaced", arguments: [
        aHighlight(id: 1),
        aHighlight(id: 1, anchor: "chapter 4, paragraph 2"),
    ])
    func listsAHighlightWithNoReadablePlaceUnderUnplaced(_ highlight: Highlight) {
        let structure = epubStructure(("A", 0, 0), ("B", 4, 50))

        let map = BookMapRules.build([highlight], structure: structure)

        #expect(ids(map.unplaced) == [1])
        #expect(map.columns.allSatisfy { $0.highlights.isEmpty })
    }

    @Test("places a PDF highlight in the outline entry covering its page")
    func placesAPdfHighlightInTheOutlineEntryCoveringItsPage() {
        let structure = pdfStructure(("Cover", 0, 0), ("Chapter I", 5, 25), ("Chapter II", 9, 50))

        let map = BookMapRules.build([onPage(1, 7), onPage(2, 9)], structure: structure)

        #expect(ids(map.columns[1].highlights) == [1])
        #expect(ids(map.columns[2].highlights) == [2])
    }

    @Test("places a PDF highlight before the first outline entry in the first column")
    func placesAPdfHighlightBeforeTheFirstOutlineEntryInTheFirstColumn() {
        let structure = pdfStructure(("Chapter I", 5, 25), ("Chapter II", 9, 50))

        let map = BookMapRules.build([onPage(1, 2)], structure: structure)

        #expect(ids(map.columns[0].highlights) == [1])
    }

    @Test("lists an EPUB anchor under unplaced in a PDF's map")
    func listsAnEpubAnchorUnderUnplacedInAPdfsMap() {
        let structure = pdfStructure(("Chapter I", 0, 0), ("Chapter II", 9, 50))

        let map = BookMapRules.build([onSpine(1, 3)], structure: structure)

        #expect(ids(map.unplaced) == [1])
    }
}

@Suite("Book map marks")
struct BookMapMarksTests {
    private let structure = epubStructure(("A", 0, 0), ("B", 4, 50))

    private func crowd(_ count: Int) -> [Highlight] {
        (0..<count).map { onSpine(Int64($0 + 1), 0) }
    }

    @Test("draws dots at the limit")
    func drawsDotsAtTheLimit() {
        let map = BookMapRules.build(crowd(BookMapRules.dotLimit), structure: structure)

        #expect(map.marks == .dots)
    }

    @Test("draws bars one past the limit")
    func drawsBarsOnePastTheLimit() {
        let map = BookMapRules.build(crowd(BookMapRules.dotLimit + 1), structure: structure)

        #expect(map.marks == .bars)
    }

    @Test("does not count unplaced highlights toward the limit")
    func doesNotCountUnplacedHighlightsTowardTheLimit() {
        let unplaced = (0..<(BookMapRules.dotLimit + 5)).map { aHighlight(id: Int64($0 + 1)) }

        let map = BookMapRules.build(unplaced, structure: structure)

        #expect(map.marks == .dots)
    }
}

@Suite("Which chapters start open")
struct InitialOpenTests {
    /// The reader is in chapter 28, column 27; highlights sit in chapters 27 and 29.
    private let reader = 27

    @Test("opens every chapter with highlights at 29")
    func opensEveryChapterWithHighlightsAt29() {
        let map = aMap([26: 15, 28: 14])

        #expect(BookMapRules.initialOpen(map, position: reader) == [26, 28])
    }

    @Test("opens only the nearest highlighted chapter before the reader", arguments: [30])
    func opensOnlyTheNearestHighlightedChapterBeforeTheReader(_ total: Int) {
        let map = aMap([26: 15, 28: total - 15])

        #expect(BookMapRules.initialOpen(map, position: reader) == [26])
    }

    @Test("opens the first highlighted chapter when every highlight is after the reader")
    func opensTheFirstHighlightedChapterWhenEveryHighlightIsAfterTheReader() {
        let map = aMap([30: 20, 35: 15])

        #expect(BookMapRules.initialOpen(map, position: reader) == [30])
    }

    @Test("opens the first highlighted chapter when the position is unknown")
    func opensTheFirstHighlightedChapterWhenThePositionIsUnknown() {
        let map = aMap([26: 15, 28: 15])

        #expect(BookMapRules.initialOpen(map, position: nil) == [26])
    }

    @Test("counts unplaced highlights toward the threshold")
    func countsUnplacedHighlightsTowardTheThreshold() {
        let map = aMap([26: 10, 28: 10], unplaced: 10)

        #expect(BookMapRules.initialOpen(map, position: reader) == [26])
    }

    @Test("counts PDF-page highlights toward the threshold")
    func countsPdfPageHighlightsTowardTheThreshold() {
        var map = aMap([26: 10, 28: 10])
        map.pdfPages = (0..<10).map { aHighlight(id: 90_000 + Int64($0)) }

        #expect(BookMapRules.initialOpen(map, position: reader) == [26])
    }

    @Test("opens nothing when no chapter has highlights")
    func opensNothingWhenNoChapterHasHighlights() {
        #expect(BookMapRules.initialOpen(aMap([:], unplaced: 40), position: reader).isEmpty)
    }
}

@Suite("Chapter rows")
struct ChapterRowsTests {
    @Test("leads with the open chapter and folds the rest in book order")
    func leadsWithTheOpenChapterAndFoldsTheRestInBookOrder() {
        let map = aMap(Dictionary(uniqueKeysWithValues: (0..<28).map { ($0, 2) }))

        let rows = BookMapRules.rows(map, open: [27])

        #expect(rows.lead.map { $0.index } == [27])
        #expect(rows.folded.map { $0.index } == Array(0..<27))
    }

    @Test("lists every chapter in book order when all are open")
    func listsEveryChapterInBookOrderWhenAllAreOpen() {
        let map = aMap([2: 3, 5: 3, 9: 3])

        let rows = BookMapRules.rows(map, open: [2, 5, 9])

        #expect(rows.lead.map { $0.index } == [2, 5, 9])
        #expect(rows.folded.isEmpty)
    }
}

@Suite("Reader marker")
struct ReaderMarkTests {
    private let spread = epubStructure(
        ("One", 0, 0), ("Two", 1, 25), ("Three", 2, 50), ("Four", 3, 75)
    )

    @Test("puts the marker in the chapter the reading position's CFI is in")
    func putsTheMarkerInTheChapterTheReadingCFIIsIn() {
        let mark = BookMapRules.readerMark(spread, percent: 62.5, readingCFI: "epubcfi(/6/6!/4/2)")

        #expect(mark?.column == 2)
        #expect(abs((mark?.fill ?? -1) - 50) < 0.001)
        #expect(mark?.percent == 63)
    }

    @Test("gives no marker without a percent")
    func givesNoMarkerWithoutAPercent() {
        #expect(BookMapRules.readerMark(spread, percent: nil, readingCFI: "epubcfi(/6/6!/4/2)") == nil)
    }

    @Test("places the marker by a percent with no CFI to go by", arguments: [
        (90.0, 3, 60.0), (10.0, 0, 40.0),
    ])
    func placesTheMarkerByAPercentWithNoCFI(_ percent: Double, _ column: Int, _ fill: Double) {
        let mark = BookMapRules.readerMark(spread, percent: percent, readingCFI: nil)

        #expect(mark?.column == column)
        #expect(abs((mark?.fill ?? -1) - fill) < 0.001)
    }

    @Test("keeps the fill within 0 to 100 for a CFI chapter off the percent", arguments: [
        ("epubcfi(/6/8!/4/2)", 3, 0.0), ("epubcfi(/6/4!/4/2)", 1, 100.0),
    ])
    func keepsTheFillWithinZeroToOneHundredForACFIChapterOffThePercent(
        _ cfi: String, _ column: Int, _ fill: Double
    ) {
        let mark = BookMapRules.readerMark(spread, percent: 60, readingCFI: cfi)

        #expect(mark?.column == column)
        #expect(mark?.fill == fill)
    }

    @Test("fills a finished book's last column")
    func fillsAFinishedBooksLastColumn() {
        let mark = BookMapRules.readerMark(spread, percent: 100, readingCFI: nil)

        #expect(mark?.column == 3)
        #expect(mark?.fill == 100)
    }
}

@Suite("Map numbering")
struct NumberedColumnsTests {
    @Test("numbers every column of a map of up to 12")
    func numbersEveryColumnOfAMapOfUpTo12() {
        #expect(BookMapRules.numberedColumns(weights: [30, 12, 15, 11, 14, 9, 9]) == [0, 1, 2, 3, 4, 5, 6])
    }

    @Test("leaves a column without a number when it is too narrow to hold one")
    func leavesAColumnWithoutANumberWhenItIsTooNarrowToHoldOne() {
        #expect(BookMapRules.numberedColumns(weights: [40, 2, 30, 28]) == [0, 2, 3])
    }

    @Test("always numbers the first and last columns, however narrow")
    func alwaysNumbersTheFirstAndLastColumnsHoweverNarrow() {
        #expect(BookMapRules.numberedColumns(weights: [1, 2, 96, 1]) == [0, 2, 3])
    }

    @Test("gives a two-digit number twice the room")
    func givesATwoDigitNumberTwiceTheRoom() {
        let narrow = [Double](repeating: 6, count: 12)
        var roomy = narrow
        roomy[9] = 8

        #expect(!BookMapRules.numberedColumns(weights: narrow).contains(9))
        #expect(BookMapRules.numberedColumns(weights: roomy).contains(9))
    }

    @Test("numbers only the first and last columns of a map of more than 12")
    func numbersOnlyTheFirstAndLastColumnsOfAMapOfMoreThan12() {
        let weights = [Double](repeating: 100.0 / 13, count: 13)

        #expect(BookMapRules.numberedColumns(weights: weights) == [0, 12])
    }
}

@Suite("Colour mix and labels")
struct ColorMixTests {
    @Test("counts each colour in the palette's order and leaves out the unused ones")
    func countsEachColourInThePalettesOrderAndLeavesOutTheUnusedOnes() {
        let colors: [HighlightColor] = [.blue, .amber, .blue, .violet, .amber, .blue]

        let mix = BookMapRules.colorMix(colors.enumerated().map { aHighlight(id: Int64($0.offset), color: $0.element) })

        #expect(mix.map { $0.color } == [.amber, .blue, .violet])
        #expect(mix.map { $0.count } == [2, 3, 1])
    }

    @Test("names a chapter by its title and how many highlights it holds", arguments: [
        ("Chapter 17", 41, "Chapter 17, 41 highlights"),
        ("Chapter 2", 1, "Chapter 2, 1 highlight"),
    ])
    func namesAChapterByItsTitleAndCount(_ title: String, _ count: Int, _ label: String) {
        #expect(BookMapRules.chapterLabel(title, highlights: count) == label)
    }
}

@Suite("Highlights structure state")
struct HighlightsStructureTests {
    private let twoEntries = toc(("One", 0, 0), ("Two", 4, 50))

    private func state(
        hasText: Bool = true, chapters: [AlignmentEbookChapter]? = nil,
        chaptersAnswer: ReadAnswer = .known, list: ChapterList? = nil,
        listAnswer: ReadAnswer = .known, progress: ReadAnswer = .known
    ) -> HighlightsStructure {
        BookMapRules.tabStructure(
            hasText: hasText, hasEpub: true, chapters: chapters ?? twoEntries,
            chaptersAnswer: chaptersAnswer, list: list ?? chapterList(spineCount: 300),
            listAnswer: listAnswer, progress: progress
        )
    }

    @Test("is a plain list for a book with no text, without waiting on any read")
    func isAPlainListForABookWithNoTextWithoutWaiting() {
        let result = state(hasText: false, chaptersAnswer: .waiting, listAnswer: .waiting, progress: .waiting)

        #expect(result == .unmapped)
    }

    @Test("waits while either chapter read is unanswered", arguments: [
        (ReadAnswer.waiting, ReadAnswer.known), (ReadAnswer.known, ReadAnswer.waiting),
    ])
    func waitsWhileEitherChapterReadIsUnanswered(_ chapters: ReadAnswer, _ list: ReadAnswer) {
        #expect(state(chaptersAnswer: chapters, listAnswer: list) == .waiting)
    }

    @Test("fails when either chapter read failed", arguments: [
        (ReadAnswer.failed, ReadAnswer.known), (ReadAnswer.known, ReadAnswer.failed),
    ])
    func failsWhenEitherChapterReadFailed(_ chapters: ReadAnswer, _ list: ReadAnswer) {
        #expect(state(chaptersAnswer: chapters, listAnswer: list) == .failed)
    }

    @Test("keeps waiting rather than failing while the other read is still out")
    func keepsWaitingRatherThanFailingWhileTheOtherReadIsStillOut() {
        #expect(state(chaptersAnswer: .waiting, listAnswer: .failed) == .waiting)
    }

    @Test("is a plain list for a single-document book, without waiting for the position")
    func isAPlainListForASingleDocumentBookWithoutWaitingForThePosition() {
        let result = state(chapters: [], list: chapterList(spineCount: 1), progress: .waiting)

        #expect(result == .unmapped)
    }

    @Test("is a plain list when the chapter list never arrived")
    func isAPlainListWhenTheChapterListNeverArrived() {
        let result = BookMapRules.tabStructure(
            hasText: true, hasEpub: true, chapters: [], chaptersAnswer: .known, list: nil,
            listAnswer: .known, progress: .known
        )

        #expect(result == .unmapped)
    }

    @Test("waits for the reader's position before it draws a map")
    func waitsForTheReadersPositionBeforeItDrawsAMap() {
        #expect(state(progress: .waiting) == .waiting)
    }

    @Test("is ready once the chapters and the position are known")
    func isReadyOnceTheChaptersAndThePositionAreKnown() {
        #expect(state() == .ready(BookStructure(format: .epub, chapters: twoEntries)))
    }
}

@Suite("Card chapters")
struct FooterChaptersTests {
    private let alignment = toc(("Alignment One", 0, 0), ("Alignment Two", 1, 50))

    @Test("names a card by the map's own chapters, so the card and its column agree")
    func namesACardByTheMapsOwnChapters() throws {
        let structure = try #require(
            BookMapRules.structure(toc: [], list: chapterList(spineCount: 12), hasEpub: true)
        )

        let chapters = HighlightsStructure.ready(structure).footerChapters(alignment: [])

        #expect(ChapterLocator.label(chapters: chapters, cfi: "epubcfi(/6/8!/4/2)") == "Chapter 4")
    }

    @Test("falls back to the alignment's chapters while there is no map", arguments: [
        HighlightsStructure.waiting,
    ])
    func fallsBackToTheAlignmentsChaptersWhileThereIsNoMap(_ state: HighlightsStructure) {
        #expect(state.footerChapters(alignment: alignment) == alignment)
    }
}

@Suite("Reading position")
struct ReadingCFITests {
    @Test("is nothing while the percent is a listening one")
    func isNothingWhileThePercentIsAListeningOne() {
        #expect(BookMapRules.readingCFI(listening: true, cfi: "epubcfi(/6/4!/4/2)", derived: nil) == nil)
    }

    @Test("is the saved CFI while reading")
    func isTheSavedCFIWhileReading() {
        let cfi = BookMapRules.readingCFI(listening: false, cfi: "epubcfi(/6/4!/4/2)", derived: "epubcfi(/6/8!/4/2)")

        #expect(cfi == "epubcfi(/6/4!/4/2)")
    }

    @Test("is the server's derived CFI for a percent-only save")
    func isTheServersDerivedCFIForAPercentOnlySave() {
        #expect(BookMapRules.readingCFI(listening: false, cfi: nil, derived: "epubcfi(/6/8!/4/2)") == "epubcfi(/6/8!/4/2)")
    }
}

@Suite("Club marker position")
struct ClubMarkerPositionTests {
    private func epub(cfi: String? = nil, percent: Int64?, derived: String? = nil) -> ProgressRecord {
        ProgressRecord(
            bookUUID: "book", format: .epub, epubCFI: cfi, progressPercent: percent, updatedAt: 1,
            derivedEpubCFI: derived
        )
    }

    private func progress(_ records: [ProgressRecord], furthest: ProgressFormat?) -> BookProgress {
        BookProgress(bookUUID: "book", records: records, furthest: furthest)
    }

    @Test("is the EPUB percent and position while reading is the format furthest through")
    func isTheEPUBPercentAndPositionWhileReadingIsTheFormatFurthestThrough() {
        let position = BookMapRules.clubMarkerPosition(
            clubPercent: 10, finished: false,
            progress: progress([epub(cfi: "epubcfi(/6/58!/4/2)", percent: 20)], furthest: .epub)
        )

        #expect(position.percent == 20)
        #expect(position.readingCFI == "epubcfi(/6/58!/4/2)")
    }

    @Test("is the server's derived CFI for a percent-only save")
    func isTheServersDerivedCFIForAPercentOnlySave() {
        let position = BookMapRules.clubMarkerPosition(
            clubPercent: 20, finished: false,
            progress: progress([epub(percent: 20, derived: "epubcfi(/6/58!/4/2)")], furthest: .epub)
        )

        #expect(position.readingCFI == "epubcfi(/6/58!/4/2)")
    }

    @Test("is the resolved whole-book percent for a CFI-only save")
    func isTheResolvedWholeBookPercentForACFIOnlySave() {
        var record = epub(cfi: "epubcfi(/6/58!/4/2)", percent: nil)
        record.resolved = ResolvedPosition(percentThroughBook: 22, confidence: .high)
        let position = BookMapRules.clubMarkerPosition(
            clubPercent: 60, finished: false, progress: progress([record], furthest: .epub)
        )

        #expect(position.percent == 22)
        #expect(position.readingCFI == "epubcfi(/6/58!/4/2)")
    }

    @Test("takes the percent from the same answer as the position when the club's percent is stale")
    func takesThePercentFromTheSameAnswerAsThePositionWhenTheClubsPercentIsStale() throws {
        // The club summary still says 20 while the notes reload already sees the reader at 25.
        let structure = try #require(
            BookMapRules.structure(toc: [], list: chapterList(spineCount: 101), hasEpub: true)
        )
        let position = BookMapRules.clubMarkerPosition(
            clubPercent: 20, finished: false,
            progress: progress([epub(cfi: "epubcfi(/6/70!/4/2/1:0)", percent: 25)], furthest: .epub)
        )

        let mark = BookMapRules.readerMark(structure, percent: position.percent, readingCFI: position.readingCFI)

        #expect(position.percent == 25)
        #expect(mark?.column == 34)
        #expect(mark?.percent == 25)
        #expect(mark == BookMapRules.readerMark(structure, percent: 25, readingCFI: "epubcfi(/6/70!/4/2/1:0)"))
    }

    @Test("is the listening percent with no position while listening is further than reading")
    func isTheListeningPercentWithNoPositionWhileListeningIsFurtherThanReading() {
        let audio = ProgressRecord(bookUUID: "book", format: .audio, progressPercent: 60, updatedAt: 1)
        let position = BookMapRules.clubMarkerPosition(
            clubPercent: 55, finished: false,
            progress: progress([audio, epub(cfi: "epubcfi(/6/58!/4/2)", percent: 20)], furthest: .audio)
        )

        #expect(position.percent == 60)
        #expect(position.readingCFI == nil)
    }

    @Test("is the club's percent with no position when the furthest record has no percent")
    func isTheClubsPercentWithNoPositionWhenTheFurthestRecordHasNoPercent() {
        // Listened to 60, then a CFI-only save at 20 the server could not place became furthest by recency.
        let audio = ProgressRecord(bookUUID: "book", format: .audio, progressPercent: 60, updatedAt: 1)
        let position = BookMapRules.clubMarkerPosition(
            clubPercent: 60, finished: false,
            progress: progress([audio, epub(cfi: "epubcfi(/6/58!/4/2)", percent: nil)], furthest: .epub)
        )

        #expect(position.percent == 60)
        #expect(position.readingCFI == nil)
    }

    @Test("is the club's percent with no position when there is no progress answer")
    func isTheClubsPercentWithNoPositionWhenThereIsNoProgressAnswer() {
        let position = BookMapRules.clubMarkerPosition(clubPercent: 40, finished: false, progress: nil)

        #expect(position.percent == 40)
        #expect(position.readingCFI == nil)
    }

    @Test("is no percent and no position while the club doesn't track your place")
    func isNoPercentAndNoPositionWhileTheClubDoesntTrackYourPlace() {
        // An EPUB write landed without a percent; the server resolved one the club summary hasn't caught.
        var record = epub(cfi: "epubcfi(/6/58!/4/2)", percent: nil)
        record.resolved = ResolvedPosition(percentThroughBook: 22, confidence: .high)
        let position = BookMapRules.clubMarkerPosition(
            clubPercent: nil, finished: false, progress: progress([record], furthest: .epub)
        )

        #expect(position.percent == nil)
        #expect(position.readingCFI == nil)
    }

    @Test("is the end of the book with no position once finished")
    func isTheEndOfTheBookWithNoPositionOnceFinished() {
        let position = BookMapRules.clubMarkerPosition(
            clubPercent: 90, finished: true,
            progress: progress([epub(cfi: "epubcfi(/6/200!/4/2)", percent: 90)], furthest: .epub)
        )

        #expect(position.percent == 100)
        #expect(position.readingCFI == nil)
    }

    @Test("puts the marker in the column of a passage highlighted at the reading position")
    func putsTheMarkerInTheColumnOfAPassageHighlightedAtTheReadingPosition() throws {
        // An illustrated book with no table of contents: its early documents are short, so 20% of the
        // text lies well past 20% of its 101 sections.
        let structure = try #require(
            BookMapRules.structure(toc: [], list: chapterList(spineCount: 101), hasEpub: true)
        )
        let passage = aHighlight(anchor: "epubcfi(/6/58!/4/2/98,/1:440,/1:674)", spine: 28)
        let map = BookMapRules.build([passage], structure: structure)
        let position = BookMapRules.clubMarkerPosition(
            clubPercent: 20, finished: false,
            progress: progress([epub(cfi: "epubcfi(/6/58!/4/2/96/1:0)", percent: 20)], furthest: .epub)
        )

        let mark = BookMapRules.readerMark(structure, percent: position.percent, readingCFI: position.readingCFI)

        #expect(map.columns[28].highlights.map(\.id) == [passage.id])
        #expect(mark?.column == 28)
        #expect(mark?.percent == 20)
    }
}

@Suite("Dot sizing")
struct DotLayoutTests {
    private let plate = 64.0

    @Test("fits the most dots the map draws on the plate at every column width", arguments: [
        1.5, 3.0, 5.0, 6.0, 12.0, 30.0, 100.0,
    ])
    func fitsTheMostDotsTheMapDrawsOnThePlateAtEveryColumnWidth(_ width: Double) {
        let layout = BookMapRules.dotLayout(count: BookMapRules.dotLimit, width: width, height: plate)

        #expect(layout.height(for: BookMapRules.dotLimit) <= plate)
    }

    @Test("keeps a full-size dot where there is room for it")
    func keepsAFullSizeDotWhereThereIsRoomForIt() {
        let layout = BookMapRules.dotLayout(count: 12, width: 100, height: plate)

        #expect(layout.size == 6)
        #expect(layout.perRow == 11)
    }

    @Test("shrinks the dots in a narrow column, but never below the smallest")
    func shrinksTheDotsInANarrowColumnButNeverBelowTheSmallest() {
        let narrow = BookMapRules.dotLayout(count: 12, width: 6, height: plate)
        let sliver = BookMapRules.dotLayout(count: 12, width: 1.5, height: plate)

        #expect(narrow.size < 6)
        #expect(narrow.size >= 2)
        #expect(sliver.size >= 2)
    }

    @Test("stands at least one dot in a row, however narrow the column")
    func standsAtLeastOneDotInARowHoweverNarrowTheColumn() {
        #expect(BookMapRules.dotLayout(count: 3, width: 0, height: plate).perRow == 1)
    }

    @Test("draws a lone dot at full size")
    func drawsALoneDotAtFullSize() {
        #expect(BookMapRules.dotLayout(count: 1, width: 6, height: plate).size == 6)
    }
}

@Suite("Chapter labels")
struct ChapterLabelTests {
    @Test("says which row the reader is in")
    func saysWhichRowTheReaderIsIn() {
        #expect(
            BookMapRules.chapterLabel("The Burning", highlights: 9, reading: true)
                == "Reading now, The Burning, 9 highlights"
        )
    }
}


@Test func matchBarGrowsAFixedStepPerMatchAndStopsAtThePlot() {
    #expect(BookMapRules.matchBarHeight(matches: 1, plot: 54) == 14)
    #expect(BookMapRules.matchBarHeight(matches: 3, plot: 54) == 26)
    #expect(BookMapRules.matchBarHeight(matches: 40, plot: 54) == 54)
}

@Suite("Bar labels and scale")
struct BarLabelAndScaleTests {
    @Test("firstColumnLabel says Ch. 1 over chapters and a bare 1 over sections or page ranges")
    func firstColumnLabelSaysChapterOnlyOverChapters() throws {
        let chapters = BookMapRules.build([], structure: epubStructure(("One", 0, 0), ("Two", 4, 50)))
        let sections = BookMapRules.build([], structure: try #require(
            BookMapRules.structure(toc: [], list: chapterList(spineCount: 6), hasEpub: true)
        ))
        let pages = BookMapRules.build([], structure: try #require(
            BookMapRules.structure(toc: [], list: chapterList(spineCount: 60), hasEpub: false)
        ))

        #expect(BookMapRules.firstColumnLabel(chapters) == "Ch. 1")
        #expect(BookMapRules.firstColumnLabel(sections) == "1")
        #expect(BookMapRules.firstColumnLabel(pages) == "1")
    }

    @Test("busiest is the fullest column's count, and 1 for a map with none")
    func busiestIsTheFullestColumnsCount() {
        #expect(BookMapRules.busiest(aMap([0: 30, 1: 5, 2: 3])) == 30)
        #expect(BookMapRules.busiest(aMap([:])) == 1)
    }
}
