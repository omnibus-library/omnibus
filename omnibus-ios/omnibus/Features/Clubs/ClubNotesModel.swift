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
