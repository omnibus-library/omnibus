//  ClubNotesModel.swift
//  The club page's Notes tab: other members' notes on the current book that
//  you've read past, your own notes shared with the club, the count still
//  ahead of you, and the sharing done from the tab — the picker over your
//  highlights, its Undo, and "Who can see it" on a note of yours. The tab
//  lays them out with the Book Map, so this keeps them in the shape it reads.
//
//  Online-only like the rest of the club page. The server does the gating:
//  a note ahead of you never reaches this model, only its count.

import Foundation
import Observation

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
    /// `shared` as the map holds it, worked out when it arrives.
    private(set) var sharedIndex = SharedNoteIndex.none
    /// Every highlight of yours in the current book, with the audiences ticked but not yet read back.
    var mine: [Highlight] { fetched.map(audienceDrafts.shown) }
    /// Your highlights as the server last answered.
    private var fetched: [Highlight] = []
    /// Your saved progress in the current book, which places the map's marker; nil when unknown.
    private(set) var readingPosition: BookProgress?
    /// What the sorts and the search read off every note on the tab, worked out when they arrive.
    private(set) var index = HighlightIndex([])
    private(set) var isBusy = false
    /// The last share, while its toast can still undo it.
    var undo: NotesUndo?
    var writeError: String?

    private let api: ClubsAPI
    private(set) var bookUUID: String?
    /// Audience changes in flight, shown over `fetched` until a reload settles them.
    @ObservationIgnored private let audienceDrafts = AudienceDrafts()

    init(clubId: Int64, api: ClubsAPI = .live) {
        self.clubId = clubId
        self.api = api
    }

    /// Read the notes and your highlights for the club's current book; nil between books.
    func load(bookUUID: String?) async {
        // Another book's position would put this book's marker at that book's place until the answer lands.
        if bookUUID != self.bookUUID { readingPosition = nil }
        self.bookUUID = bookUUID
        guard let bookUUID else {
            adopt(.none, mine: [])
            readingPosition = nil
            phase = .loaded
            return
        }
        do {
            async let notes = api.clubNotes(clubId)
            async let highlights = api.myHighlights(bookUUID)
            async let position = api.readingPosition(bookUUID)
            let answered = try await (notes, highlights)
            // Without it the marker falls back on the club's percent, so a failed read never fails the tab.
            let progress = try? await position
            adopt(answered.0, mine: answered.1)
            readingPosition = progress
            phase = .loaded
        } catch {
            guard !(error is CancellationError) else { return }
            readingPosition = nil
            switch ClubFailure(error) {
            case .offline: phase = .offline
            case .notFound: phase = .notFound
            case let failure: phase = .failed(failure.message)
            }
        }
    }

    func reload() async { await load(bookUUID: bookUUID) }

    private func adopt(_ notes: SharedNotes, mine highlights: [Highlight]) {
        shared = notes
        sharedIndex = SharedNoteIndex(notes.notes)
        fetched = highlights
        index = HighlightIndex(highlights).merging(sharedIndex.index)
    }

    // MARK: - What the tab draws

    /// Yours shared with this club.
    var mineShared: [Highlight] {
        mine.filter { $0.audienceTarget.includes(.club(clubId)) }
    }

    /// Every note on the tab: yours shared with the club, then others'. The map puts them in book order.
    var notes: [Highlight] { mineShared + sharedIndex.items }

    /// Your highlights the picker offers: those not already with this club, in book order.
    var shareable: [Highlight] {
        let open = mine.filter {
            !$0.audienceTarget.includes(.club(clubId)) && !AnnotationID.isPending($0.id)
        }
        return HighlightList.sorted(open, by: .book, index: index)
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
        return notes.isEmpty && shared.lockedCount == 0 ? .empty : .notes
    }

    // MARK: - Sharing

    /// Share these with the club, keeping any other clubs each is shared with.
    /// Answers whether it worked; the toast offers Undo.
    @discardableResult
    func share(_ highlights: [Highlight]) async -> Bool {
        guard !highlights.isEmpty else { return false }
        let groups = Dictionary(grouping: highlights) { $0.audienceTarget.adding(club: self.clubId) }
        let ok = await write {
            for (target, group) in groups { try await $0.setAudiences(group, target) }
        }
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

    /// Who can see one of your notes. Shown at once so an open menu ticks as you go;
    /// the writes run one after another so quick ticks land in order.
    func setAudience(_ highlight: Highlight, to target: SetAudience, clubs: [ClubSummary] = []) async {
        guard let shown = mine.first(where: { $0.id == highlight.id }), target != shown.audienceTarget else {
            return
        }
        await audienceDrafts.change(
            [shown], to: target, clubs: clubs,
            send: { [api] in
                do {
                    try await api.setAudience(highlight, target)
                } catch {
                    self.writeError = ClubFailure(error).message
                }
            },
            // The last of a burst reloads once.
            reload: { await self.reload() }
        ).value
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
