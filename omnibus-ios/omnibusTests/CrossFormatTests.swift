//  CrossFormatTests.swift
//  Codecs for the cross-format sync wire types plus the pure prompt rules
//  (re-arm clock, file-match gate).

import Foundation
import Testing
@testable import omnibus

@Suite("Cross-format codecs")
struct CrossFormatCodecTests {
    @Test("resume candidate decodes the wire shape")
    func candidateDecodes() throws {
        let json = """
        {"state":"candidate","candidate":{"target":"audio","source_format":"epub",
         "source_client_updated_at":1755000000,"confidence":"chapter_anchored",
         "book_file_id":7,"audio_position_seconds":312.5,"total_duration_seconds":600.0}}
        """
        let resume = try JSONDecoder().decode(CrossFormatResume.self, from: Data(json.utf8))
        #expect(resume.state == .candidate)
        let c = try #require(resume.candidate)
        #expect(c.target == .audio)
        #expect(c.sourceFormat == .epub)
        #expect(c.confidence == .chapterAnchored)
        #expect(c.bookFileID == 7)
        #expect(c.audioPositionSeconds == 312.5)
        #expect(c.percent == nil)
        #expect(c.fraction == nil)
    }

    @Test("epub-target candidate carries the full-precision fraction")
    func fractionDecodes() throws {
        let json = """
        {"state":"candidate","candidate":{"target":"epub","source_format":"audio",
         "source_client_updated_at":1755000000,"confidence":"linear",
         "percent":12,"fraction":0.12752}}
        """
        let resume = try JSONDecoder().decode(CrossFormatResume.self, from: Data(json.utf8))
        let c = try #require(resume.candidate)
        #expect(c.percent == 12)
        #expect(c.fraction == 0.12752)
    }

    @Test("follow mode and link anchors decode from the wire")
    func followDecodes() throws {
        let json = """
        {"state":"candidate","follow":true,"candidate":{"target":"epub",
         "source_format":"audio","source_client_updated_at":1,"confidence":"user_anchored",
         "percent":40,"fraction":0.405}}
        """
        let resume = try JSONDecoder().decode(CrossFormatResume.self, from: Data(json.utf8))
        #expect(resume.follow == true)
        #expect(resume.candidate?.confidence == .userAnchored)

        let linkJSON = """
        {"mode":"sequence","stale":false,"confirmed_at":9,"follow":true,"user_anchors":2}
        """
        let link = try JSONDecoder().decode(AlignmentLink.self, from: Data(linkJSON.utf8))
        #expect(link.follow == true)
        #expect(link.userAnchors == 2)
    }

    @Test("sync point declaration encodes snake_case keys")
    func declarationEncodes() throws {
        let decl = DeclareSyncPoint(
            bookUUID: "u-1",
            format: .audio,
            ebookFraction: nil,
            audioBookFileID: 7,
            audioSeconds: 123.5
        )
        let data = try JSONEncoder().encode(decl)
        let obj = try #require(
            try JSONSerialization.jsonObject(with: data) as? [String: Any]
        )
        #expect(obj["book_uuid"] as? String == "u-1")
        #expect(obj["audio_book_file_id"] as? Int == 7)
        #expect(obj["audio_seconds"] as? Double == 123.5)
    }

    @Test("candidate-less states decode without a candidate")
    func statesDecode() throws {
        for (raw, state) in [
            ("not_linked", CrossFormatResumeState.notLinked),
            ("link_stale", .linkStale),
            ("nothing_newer", .nothingNewer),
        ] {
            let resume = try JSONDecoder().decode(
                CrossFormatResume.self,
                from: Data("{\"state\":\"\(raw)\"}".utf8)
            )
            #expect(resume.state == state)
            #expect(resume.candidate == nil)
        }
    }

    @Test("alignment ebook decodes its chapters by spine document, keeping listed order inside one")
    func alignmentEbookDecodesChaptersInReadingOrder() throws {
        let json = """
        {"total_chars":1000,"chapters":[
         {"title":"Contents","percent":99.5,"spine_index":68},
         {"title":"Book One","percent":1.0,"spine_index":6},
         {"title":"Book One, Part Two","percent":1.0,"spine_index":6,"anchor_path":"/4/2"},
         {"title":"Book Two","percent":36.5,"spine_index":29}]}
        """

        let ebook = try JSONDecoder().decode(AlignmentEbook.self, from: Data(json.utf8))

        #expect(ebook.chapters.map(\.title) == ["Book One", "Book One, Part Two", "Book Two", "Contents"])
    }

    @Test("alignment ebook keeps the sent order when a chapter has no spine index")
    func alignmentEbookKeepsSentOrderWithoutSpineIndexes() throws {
        let json = """
        {"total_chars":1000,"chapters":[
         {"title":"Late","percent":90.0,"spine_index":9},{"title":"Early","percent":10.0}]}
        """

        let ebook = try JSONDecoder().decode(AlignmentEbook.self, from: Data(json.utf8))

        #expect(ebook.chapters.map(\.title) == ["Late", "Early"])
    }

    @Test("alignment view decodes lanes, link, and match")
    func alignmentDecodes() throws {
        let json = """
        {"link":{"mode":"narrations","primary_book_file_id":3,"stale":false,"confirmed_at":1},
         "anchor_match":{"matched":12,"ebook_chapters":14,"confidence":"chapter_anchored"},
         "ebook":{"total_chars":1000,"chapters":[{"title":"One","percent":0.0}]},
         "audio_files":[{"book_file_id":3,"label":"a.m4b","duration_seconds":600.0,
                         "chapter_starts":[0.0,300.0]}],
         "reading":{"percent":40,"client_updated_at":5},
         "listening":{"seconds":120.0,"client_updated_at":4}}
        """
        let view = try JSONDecoder().decode(AlignmentView.self, from: Data(json.utf8))
        #expect(view.link?.mode == .narrations)
        #expect(view.anchorMatch?.matched == 12)
        #expect(view.ebook?.chapters.first?.title == "One")
        #expect(view.audioFiles.first?.chapterStarts.count == 2)
        #expect(view.reading?.percent == 40)
        #expect(view.listening?.bookFileID == nil)
    }
}

@Suite("Sync prompt rules")
struct SyncPromptRuleTests {
    @Test("a declined clock stays quiet until the source advances")
    func rearmRule() {
        #expect(SyncPromptStore.shouldOffer(sourceClock: 10, dismissed: nil))
        #expect(!SyncPromptStore.shouldOffer(sourceClock: 10, dismissed: 10))
        #expect(!SyncPromptStore.shouldOffer(sourceClock: 9, dismissed: 10))
        #expect(SyncPromptStore.shouldOffer(sourceClock: 11, dismissed: 10))
    }

    @Test("the file gate refuses ambiguity, never guesses")
    func fileGate() {
        // Explicit selection must match exactly.
        #expect(SyncPromptStore.fileMatches(selected: 7, defaultID: 1, candidate: 7))
        #expect(!SyncPromptStore.fileMatches(selected: 7, defaultID: 1, candidate: 8))
        // No selection: the default (first-by-ordinal) file is loaded.
        #expect(SyncPromptStore.fileMatches(selected: nil, defaultID: 7, candidate: 7))
        #expect(!SyncPromptStore.fileMatches(selected: nil, defaultID: 1, candidate: 7))
        // A candidate with no file is never seekable here.
        #expect(!SyncPromptStore.fileMatches(selected: nil, defaultID: nil, candidate: nil))
    }
}

@Suite("Follow switch rules")
struct FollowSwitchRuleTests {
    @Test("only a real movement writes, so a server echo cannot loop")
    func writeGate() {
        // A movement away from the stored value is the reader's own change.
        #expect(AlignmentSheet.followWriteNeeded(current: false, next: true))
        #expect(AlignmentSheet.followWriteNeeded(current: true, next: false))
        // Re-stating the stored value writes nothing — this is what stops the
        // switch echoing a value the server just handed back.
        #expect(!AlignmentSheet.followWriteNeeded(current: true, next: true))
        #expect(!AlignmentSheet.followWriteNeeded(current: false, next: false))
        // A link that carries no follow field reads as off, so turning it on
        // is a write and leaving it alone is not.
        #expect(AlignmentSheet.followWriteNeeded(current: nil, next: true))
        #expect(!AlignmentSheet.followWriteNeeded(current: nil, next: false))
    }
}

private let hour = 3600.0

private func audioFile(
    _ id: Int64, hours: Double, starts: [Double] = [], label: String? = nil
) -> AlignmentAudioFile {
    AlignmentAudioFile(
        bookFileID: id, label: label ?? "file-\(id).m4b", durationSeconds: hours * hour, chapterStarts: starts
    )
}

private func savedLink(
    _ mode: CrossFormatLinkMode = .sequence, primary: Int64? = nil, stale: Bool = false
) -> AlignmentLink {
    AlignmentLink(mode: mode, primaryBookFileID: primary, stale: stale, confirmedAt: 1, follow: true)
}

/// The cases every client's preview is held to, from the link-formats design's table.
@Suite("Link preview")
struct LinkPreviewTests {
    let three = [audioFile(1, hours: 2, starts: [0, hour]), audioFile(2, hours: 3, starts: [0]), audioFile(3, hours: 5, starts: [0])]
    let anchors = [[0.2, 0.3], [0.6, 0.7]]
    let match = AlignmentMatch(matched: 22, ebookChapters: 24, confidence: .chapterAnchored)

    /// Linked in sequence over three files, read to 38%, with 22 chapters matched.
    private var linked: AlignmentView {
        AlignmentView(
            link: savedLink(), anchorMatch: match, audioFiles: three,
            reading: AlignmentPosition(percent: 38, clientUpdatedAt: 1), anchorPairs: anchors
        )
    }

    /// Where the marker of `kind` stands, in tenths of a percent of the audio lane.
    private func audioAt(_ preview: LinkPreview, _ kind: LinkPreview.MarkerKind) -> Int? {
        preview.audio.markers.first { $0.kind == kind }.map { Int(($0.at * 1000).rounded()) }
    }

    private func value(_ preview: LinkPreview, _ kind: LinkPreview.MarkerKind) -> String? {
        preview.legend.first { $0.kind == kind }?.value
    }

    @Test("the saved choice maps through the anchors and counts the matched chapters")
    func savedChoiceUsesAnchors() {
        let preview = LinkPreview.make(linked, choice: .sequence)
        #expect(preview.ebook.markers == [.init(kind: .reading, at: 0.38)])
        #expect(audioAt(preview, .mapped) == 480)
        #expect(value(preview, .reading) == "38%")
        #expect(value(preview, .mapped) == "\u{2248} 4h 48m")
        #expect(preview.note == .matched(22, of: 24))
        #expect(preview.note.text == "22 of 24 chapters matched — jumps land chapter-accurately.")
    }

    @Test("an unsaved choice maps percent for percent and says it is an estimate")
    func unsavedChoiceIsAnEstimate() {
        let preview = LinkPreview.make(linked, choice: .narration(2))
        #expect(audioAt(preview, .mapped) == 380)
        #expect(preview.note == .unsavedChoice)
        #expect(preview.note.mark == "\u{2248}")
    }

    @Test("another narration than the saved one is unsaved, and so is any without a link")
    func anotherNarrationIsUnsaved() {
        var book = linked
        book.link = savedLink(.narrations, primary: 1)
        #expect(LinkPreview.make(book, choice: .narration(1)).note == .matched(22, of: 24))
        #expect(LinkPreview.make(book, choice: .narration(2)).note == .unsavedChoice)
        #expect(LinkPreview.make(book, choice: .sequence).note == .unsavedChoice)
        book.link = nil
        #expect(LinkPreview.make(book, choice: .sequence).note == .matched(22, of: 24))
        #expect(LinkPreview.make(book, choice: .narration(1)).note == .unsavedChoice)
    }

    @Test("without anchors the mapped place is the reading place")
    func noAnchors() {
        var book = linked
        book.anchorPairs = []
        #expect(audioAt(LinkPreview.make(book, choice: .sequence), .mapped) == 380)
    }

    @Test("past the last anchor it heads for the end of the audio")
    func pastTheLastAnchor() {
        var book = linked
        book.reading?.percent = 80
        #expect(audioAt(LinkPreview.make(book, choice: .sequence), .mapped) == 850)
    }

    @Test("a stale link maps percent for percent and says so before anything else")
    func staleLink() {
        var book = linked
        book.link = savedLink(stale: true)
        let preview = LinkPreview.make(book, choice: .sequence)
        #expect(audioAt(preview, .mapped) == 380)
        #expect(preview.note == .filesChanged)
        #expect(LinkPreview.make(book, choice: .narration(1)).note == .filesChanged)
    }

    @Test("the reader's own sync points are named, never 0 chapters matched")
    func syncPointsNote() {
        var book = linked
        book.anchorMatch = AlignmentMatch(matched: 0, ebookChapters: 24, confidence: .userAnchored)
        let note = LinkPreview.make(book, choice: .sequence).note
        #expect(note == .syncPoints)
        #expect(note.text.hasPrefix("Using your sync points"))
    }

    @Test("marks that don't align are told from no marks at all")
    func estimateNotes() {
        var book = linked
        book.anchorMatch = nil
        #expect(LinkPreview.make(book, choice: .sequence).note == .noMarks)
        book.audioChapterMarks = 12
        #expect(LinkPreview.make(book, choice: .sequence).note == .marksDontAlign)
    }

    @Test("a place in file 2 of 3 counts the file before it")
    func listenedInSequence() {
        var book = linked
        book.listening = AlignmentAudioPosition(bookFileID: 2, seconds: hour, clientUpdatedAt: 1)
        let preview = LinkPreview.make(book, choice: .sequence)
        #expect(audioAt(preview, .listened) == 300)
        #expect(value(preview, .listened) == "3h")
    }

    @Test("a place shows in the narration it was heard in and in no other")
    func listenedInANarration() {
        var book = linked
        book.listening = AlignmentAudioPosition(bookFileID: 2, seconds: hour, clientUpdatedAt: 1)
        #expect(value(LinkPreview.make(book, choice: .narration(2)), .listened) == "1h")
        let other = LinkPreview.make(book, choice: .narration(1))
        #expect(audioAt(other, .listened) == nil)
        #expect(value(other, .listened) == nil)
    }

    @Test("a place naming no file is known only when the book has one")
    func listenedWithoutAFile() {
        var book = linked
        book.listening = AlignmentAudioPosition(seconds: hour, clientUpdatedAt: 1)
        #expect(audioAt(LinkPreview.make(book, choice: .sequence), .listened) == nil)
        // Picking a narration can't tell which file it was either.
        #expect(audioAt(LinkPreview.make(book, choice: .narration(1)), .listened) == nil)
        book.audioFiles = [three[0]]
        #expect(audioAt(LinkPreview.make(book, choice: .sequence), .listened) == 500)
    }

    @Test("the sheet opens on the saved choice, or the first file for a narration that is gone")
    func openingChoice() {
        var book = linked
        #expect(LinkPreview.savedChoice(book) == .sequence)
        book.link = savedLink(.narrations, primary: 3)
        #expect(LinkPreview.savedChoice(book) == .narration(3))
        book.audioFiles.removeLast()
        #expect(LinkPreview.savedChoice(book) == .narration(1))
        book.link = nil
        #expect(LinkPreview.savedChoice(book) == .sequence)
    }

    @Test("one file is always a sequence, and never reads as unsaved")
    func oneFile() {
        var book = linked
        book.audioFiles = [three[0]]
        book.link = savedLink(.narrations, primary: 1)
        #expect(LinkPreview.savedChoice(book) == .sequence)
        #expect(LinkPreview.make(book, choice: .sequence).note == .matched(22, of: 24))
    }

    @Test("a book opened in neither format has no markers and nothing to name")
    func noPlaces() {
        let preview = LinkPreview.make(AlignmentView(audioFiles: three), choice: .sequence)
        #expect(preview.ebook.markers.isEmpty)
        #expect(preview.audio.markers.isEmpty)
        #expect(preview.legend.isEmpty)
    }

    @Test("audio of no known length draws an empty lane")
    func noLength() {
        var book = linked
        book.audioFiles = [audioFile(1, hours: 0, starts: [0])]
        let preview = LinkPreview.make(book, choice: .sequence)
        #expect(preview.audio.ticks.isEmpty)
        #expect(preview.audio.markers.isEmpty)
        #expect(preview.legend.map(\.kind) == [.reading])
    }

    @Test("the audio lane marks where chapters and files start for the choice on screen")
    func audioLane() {
        let sequence = LinkPreview.make(linked, choice: .sequence).audio
        #expect(sequence.ticks == [0, 0.1, 0.2, 0.5])
        #expect(sequence.boundaries == [0.2, 0.5])
        #expect(sequence.label == "Audiobook · 3 files · 10h")
        let one = LinkPreview.make(linked, choice: .narration(1)).audio
        #expect(one.ticks == [0, 0.5])
        #expect(one.boundaries.isEmpty)
    }

    @Test("a narration is named by its file, not its folders")
    func fileNames() {
        var book = linked
        let label = "Frank Herbert/Dune/Dune (Full Cast).m4b"
        book.audioFiles = [audioFile(1, hours: 21, label: label), three[1]]
        #expect(LinkPreview.fileName(book.audioFiles[0]) == "Dune (Full Cast).m4b")
        #expect(
            LinkPreview.make(book, choice: .narration(1)).audio.label == "Audiobook · Dune (Full Cast).m4b · 21h"
        )
    }

    @Test("the ebook lane counts its chapters, or says it has none to count")
    func ebookLane() {
        var book = linked
        #expect(LinkPreview.make(book, choice: .sequence).ebook.label == "Ebook · percent of text")
        let chapters = (0..<200).map { AlignmentEbookChapter(title: "\($0)", percent: Double($0) / 2) }
        book.ebook = AlignmentEbook(totalChars: 1, chapters: chapters)
        let many = LinkPreview.make(book, choice: .sequence).ebook
        #expect(many.label == "Ebook · 200 chapters")
        #expect(many.ticks.count <= 48)
        book.ebook?.chapters = Array(chapters.prefix(1))
        #expect(LinkPreview.make(book, choice: .sequence).ebook.label == "Ebook · 1 chapter")
    }

    @Test("the lanes read aloud name the same places as the legend")
    func spokenLanes() {
        var book = linked
        book.audioFiles = [audioFile(1, hours: 10)]
        book.listening = AlignmentAudioPosition(bookFileID: 1, seconds: 3 * hour + 17 * 60, clientUpdatedAt: 1)
        #expect(
            LinkPreview.make(book, choice: .sequence).spoken
                == "Ebook · percent of text. Audiobook · 10h. You're reading: 38%. "
                + "Maps to the audio: \u{2248} 4h 48m. Last listened: 3h 17m"
        )
    }
}

@Suite("Link sheet copy")
struct LinkSheetCopyTests {
    @Test("the introduction says sync is off only when nothing syncs")
    func intro() {
        #expect(LinkSheetCopy.intro(nil).contains("Sync stays off until you do"))
        #expect(LinkSheetCopy.intro(savedLink(stale: true)).contains("Sync stays off until you do"))
        #expect(!LinkSheetCopy.intro(savedLink()).contains("Sync stays off"))
    }

    @Test("unlinking says how many sync points go", arguments: [
        (0, "Your ebook and audiobook will keep separate places again."),
        (1, "Your ebook and audiobook will keep separate places again. The sync point you set is discarded."),
        (3, "Your ebook and audiobook will keep separate places again. The 3 sync points you set are discarded."),
    ] as [(Int64, String)])
    func unlinkQuestion(syncPoints: Int64, expected: String) {
        #expect(LinkSheetCopy.unlinkQuestion(syncPoints: syncPoints) == expected)
    }

    @Test("a write with no answer says what didn't happen; a refusal says why")
    func writeFailures() {
        #expect(LinkWrite.confirm.failure(APIError.offline) == "No answer from the server. The link wasn't saved.")
        #expect(
            LinkWrite.unlink.failure(APIError.transport("The connection was lost."))
                == "No answer from the server. They're still linked."
        )
        #expect(LinkWrite.follow.failure(APIError.http(status: 409, message: "Not linked")) == "Not linked")
    }
}
