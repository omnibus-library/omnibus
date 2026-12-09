//  ClubNotesModel.swift
//  The club page's Notes tab: other members' notes on the current book that
//  you've read past, your own notes shared with the club, the count still
//  ahead of you, and the sharing done from the tab — the picker over your
//  highlights, its Undo, and "Who can see it" on a note of yours.
//
//  Online-only like the rest of the club page. The server does the gating:
//  a note ahead of you never reaches this model, only its count.

import Foundation
import Observation

/// One note in the tab's list: another member's, or one of yours.
enum ClubNoteItem: Identifiable, Equatable {
    case theirs(SharedNote)
    case mine(Highlight)

    var id: String {
        switch self {
        case let .theirs(note): "n-\(note.id)"
        case let .mine(highlight): "h-\(highlight.id)"
        }
    }
}

extension ClubNoteItem {
    /// The spine document the note sits in; nil when the server couldn't place it.
    var spineIndex: Int64? {
        switch self {
        case let .theirs(note): note.spineIndex
        case let .mine(highlight): highlight.spineIndex
        }
    }

    /// The chapter the server named for the note.
    var chapterTitle: String? {
        switch self {
        case let .theirs(note): note.chapterTitle
        case let .mine(highlight): highlight.chapterTitle
        }
    }
}

/// The notes of one chapter, as the tab folds them under its row.
struct ClubNoteGroup: Identifiable, Equatable {
    /// `c3` for the book's third chapter, `t-<title>` or `none` without the book's chapters.
    let id: String
    /// The chapter's place in the book, from 1. Nil when the book's chapters aren't known.
    let number: Int?
    let title: String?
    let items: [ClubNoteItem]
}

/// What the tab shows under its heading.
enum ClubNotesState: Equatable {
    case loading
    case offline
    case failed(String)
    /// Nothing shared yet, or the club is between books.
    case empty
    /// Your place isn't tracked, so others' notes stay closed.
    case notTracked
    case notes
}

/// A share the toast can take back.
struct NotesUndo: Equatable {
    let text: String
    /// Each highlight with the audience it had before.
    let previous: [Highlight]
}

@Observable @MainActor
final class ClubNotesModel {
    let clubId: Int64

    private(set) var phase: ClubPagePhase = .loading
    private(set) var shared: SharedNotes = .none
    /// Every highlight of yours in the current book.
    private(set) var mine: [Highlight] = []
    private(set) var isBusy = false
    /// The last share, while its toast can still undo it.
    var undo: NotesUndo?
    var writeError: String?

    private let api: ClubsAPI
    private(set) var bookUUID: String?

    init(clubId: Int64, api: ClubsAPI = .live) {
        self.clubId = clubId
        self.api = api
    }

    /// Read the notes and your highlights for the club's current book; nil between books.
    func load(bookUUID: String?) async {
        self.bookUUID = bookUUID
        guard let bookUUID else {
            shared = .none
            mine = []
            phase = .loaded
            return
        }
        do {
            async let notes = api.clubNotes(clubId)
            async let highlights = api.myHighlights(bookUUID)
            let answered = try await (notes, highlights)
            shared = answered.0
            mine = answered.1
            phase = .loaded
        } catch {
            guard !(error is CancellationError) else { return }
            switch ClubFailure(error) {
            case .offline: phase = .offline
            case .notFound: phase = .notFound
            case let failure: phase = .failed(failure.message)
            }
        }
    }

    func reload() async { await load(bookUUID: bookUUID) }

    // MARK: - What the tab draws

    /// Yours shared with this club.
    var mineShared: [Highlight] {
        mine.filter { $0.audience == .club && $0.audienceClubId == clubId }
    }

    /// Others' notes and yours, in book order.
    var items: [ClubNoteItem] { Self.ordered(theirs: shared.notes, mine: mineShared) }

    /// Your highlights the picker offers: those not already with this club, in book order.
    var shareable: [Highlight] {
        mine.filter { !($0.audience == .club && $0.audienceClubId == clubId) && !AnnotationID.isPending($0.id) }
            .sorted { Self.bookOrder($0) < Self.bookOrder($1) }
    }

    /// The tab's state, given whether the club has a book and whether your place in it is tracked.
    func state(hasBook: Bool, tracked: Bool) -> ClubNotesState {
        switch phase {
        case .loading: return .loading
        case .offline: return .offline
        case let .failed(message): return .failed(message)
        case .notFound: return .failed(ClubFailure.notFound.message)
        case .loaded: break
        }
        if !hasBook { return .empty }
        if !tracked, shared.notes.isEmpty { return .notTracked }
        return items.isEmpty && shared.lockedCount == 0 ? .empty : .notes
    }

    /// Notes in book order. Others' notes carry their place; yours carry their
    /// spine document, so within one document yours follow, oldest first.
    static func ordered(theirs: [SharedNote], mine: [Highlight]) -> [ClubNoteItem] {
        let keyed: [((Int64, Int, Int64, Int64), ClubNoteItem)] =
            theirs.map { (($0.spineIndex ?? .max, 0, $0.bookPositionBp, $0.id), .theirs($0)) }
            + mine.map { ((($0.spineIndex ?? .max), 1, $0.createdAt, $0.id), .mine($0)) }
        return keyed.sorted { $0.0 < $1.0 }.map(\.1)
    }

    /// Notes filed under their chapters, chapters in book order. Without the
    /// book's chapters, notes fall back to the title the server gave them.
    static func grouped(_ items: [ClubNoteItem], chapters: [AlignmentEbookChapter]) -> [ClubNoteGroup] {
        var groups: [(id: String, number: Int?, title: String?, items: [ClubNoteItem])] = []
        for item in items {
            let key = chapterKey(item, chapters: chapters)
            // Not only the last group: within one spine document your notes follow everyone else's.
            if let index = groups.firstIndex(where: { $0.id == key.id }) {
                groups[index].items.append(item)
            } else {
                groups.append((key.id, key.number, key.title, [item]))
            }
        }
        return groups.enumerated()
            .sorted { ($0.element.number ?? .max, $0.offset) < ($1.element.number ?? .max, $1.offset) }
            .map { ClubNoteGroup(id: $0.element.id, number: $0.element.number, title: $0.element.title, items: $0.element.items) }
    }

    private static func chapterKey(
        _ item: ClubNoteItem, chapters: [AlignmentEbookChapter]
    ) -> (id: String, number: Int?, title: String?) {
        // Your own notes carry their anchor, which places them exactly when the chapters sharing its document have anchors too.
        if case let .mine(highlight) = item, let cfi = highlight.epubCFIRange,
           let spine = ChapterLocator.spineIndex(cfi: cfi),
           chapters.filter({ $0.spineIndex == spine }).allSatisfy({ $0.anchorPath != nil }),
           let index = ChapterLocator.chapterIndex(chapters: chapters, cfi: cfi) {
            return ("c\(index + 1)", index + 1, chapters[index].title.nilIfBlank)
        }
        let title = item.chapterTitle?.nilIfBlank
        if let index = chapterIndex(spine: item.spineIndex, title: title, chapters: chapters) {
            return ("c\(index + 1)", index + 1, chapters[index].title.nilIfBlank)
        }
        if let title { return ("t-\(title)", nil, title) }
        return ("none", nil, nil)
    }

    /// The chapter a note sits in. Several chapters can share one spine document,
    /// and there the title the server gave the note picks among them.
    private static func chapterIndex(spine: Int64?, title: String?, chapters: [AlignmentEbookChapter]) -> Int? {
        guard let spine else { return nil }
        let sharing = chapters.indices.filter { chapters[$0].spineIndex == spine }
        if let title, let named = sharing.first(where: { chapters[$0].title == title }) { return named }
        return sharing.first ?? chapters.lastIndex { ($0.spineIndex ?? .max) < spine }
    }

    private static func bookOrder(_ highlight: Highlight) -> (Int64, Int64, Int64) {
        (highlight.spineIndex ?? .max, highlight.createdAt, highlight.id)
    }

    // MARK: - Sharing

    /// Share these with the club. Answers whether it worked; the toast offers Undo.
    @discardableResult
    func share(_ highlights: [Highlight]) async -> Bool {
        guard !highlights.isEmpty else { return false }
        let ok = await write { try await $0.setAudiences(highlights, .club(self.clubId)) }
        if ok {
            undo = NotesUndo(text: NoteAudienceChoice.sharedToast(highlights.count), previous: highlights)
        }
        return ok
    }

    /// Put each highlight of the last share back where it was.
    func undoShare() async {
        guard let undo else { return }
        self.undo = nil
        let groups = Dictionary(grouping: undo.previous, by: \.audienceTarget)
        await write {
            for (target, group) in groups { try await $0.setAudiences(group, target) }
        }
    }

    /// Recolour one of your notes. Queued, so the tab shows the new colour at once.
    func recolour(_ highlight: Highlight, to color: HighlightColor) async {
        guard color != highlight.color, let index = mine.firstIndex(where: { $0.id == highlight.id }) else { return }
        mine[index].color = color
        await api.setColor(highlight, color)
    }

    /// Delete one of your notes. Queued, so it leaves the tab at once.
    func delete(_ highlight: Highlight) async {
        mine.removeAll { $0.id == highlight.id }
        await api.deleteHighlight(highlight)
    }

    /// Who can see one of your notes.
    func setAudience(_ highlight: Highlight, to target: SetAudience) async {
        guard target != highlight.audienceTarget else { return }
        await write { try await $0.setAudience(highlight, target) }
    }

    @discardableResult
    private func write(_ call: @escaping (ClubsAPI) async throws -> Void) async -> Bool {
        isBusy = true
        defer { isBusy = false }
        do {
            try await call(api)
        } catch {
            writeError = ClubFailure(error).message
            await reload()
            return false
        }
        await reload()
        return true
    }
}
