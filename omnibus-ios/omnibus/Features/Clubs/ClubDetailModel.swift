//  ClubDetailModel.swift
//  One club page's state — the club as the server last answered, the current
//  book's chapters for the lanes — and every write a member, an owner or a
//  reader looking in can make from it. Each write re-reads the club, so the
//  page always shows the server's answer rather than a local guess.
//
//  Online-only, like the index: no cache, and an offline read shows the
//  offline state at once.

import Foundation
import Observation

/// What the club page draws.
enum ClubPagePhase: Equatable {
    case loading
    case offline
    /// Gone, or private to someone else; the server can't tell you which.
    case notFound
    case failed(String)
    case loaded
}

/// What follows finishing the current book.
enum FinishNext: Equatable, Hashable {
    /// Start this up-next book straight away.
    case start(String)
    /// Open the picker on the library.
    case pick
    /// Leave the club between books.
    case later
}

/// What finishing the current book came to.
enum FinishOutcome: Equatable {
    /// The finish failed, and `writeError` says why.
    case notFinished
    /// The book is finished; `startError` says why the next one didn't start.
    case finished(opensPicker: Bool, startError: String?)
}

/// One member's lane on Overview.
struct ClubLane: Identifiable, Equatable {
    let member: ClubMember
    let isYou: Bool
    /// Nil between books, and for a member the server sent no progress for.
    let progress: ClubMemberProgress?

    var id: Int64 { member.id }

    /// `You` for yourself, else their name.
    var name: String { isYou ? "You" : member.person.name }

    /// The lane's right-hand word: `Finished`, `62%`, `Not tracked`. Nil between books.
    var stateLabel: String? {
        guard let progress else { return nil }
        switch progress.state {
        case .finished: return "Finished"
        case .reading: return "\(progress.percent ?? 0)%"
        case .notTracked: return "Not tracked"
        }
    }

    /// How much of the bar is filled, 0...1.
    var fraction: Double {
        guard let progress else { return 0 }
        switch progress.state {
        case .finished: return 1
        case .reading: return min(1, max(0, Double(progress.percent ?? 0) / 100))
        case .notTracked: return 0
        }
    }

    /// Under the bar: `Ch. 5 · last read today`, `Last read 1 Dec`, or nothing.
    func detail(chapterStarts: [Double], now: Date = Date(), calendar: Calendar = .current) -> String? {
        guard let progress, progress.state != .notTracked, let last = progress.lastReadAt else { return nil }
        let day = ClubsFlow.day(last, now: now, calendar: calendar)
        if progress.state == .reading,
           let chapter = ClubsFlow.chapter(at: Double(progress.percent ?? 0), starts: chapterStarts) {
            return "Ch. \(chapter) \u{b7} last read \(day)"
        }
        return "Last read \(day)"
    }
}

@Observable @MainActor
final class ClubDetailModel {
    let id: Int64

    private(set) var phase: ClubPagePhase = .loading
    private(set) var club: Club?
    /// The current book's chapters; empty until read, or without an EPUB.
    private(set) var chapters: [AlignmentEbookChapter] = []
    /// Whether `chapters` being empty means anything yet.
    private(set) var chaptersAnswer = ReadAnswer.waiting
    /// The current book's own table of contents, for a Notes map whose `chapters` are too few.
    private(set) var chapterList: ChapterList?
    private(set) var chapterListAnswer = ReadAnswer.waiting
    /// Where each chapter starts, in percent.
    var chapterStarts: [Double] { chapters.map(\.percent) }
    /// Who invited you, for an invitee's preview: the club read carries no invitations for them.
    private(set) var inviter: ClubPerson?
    /// Whether a write is running, so the page doesn't start a second.
    private(set) var isBusy = false
    /// Readers invited from the sheet while it is up, whose rows say Invited.
    private(set) var invitedNow: Set<Int64> = []
    /// What the last write's failure said, for an alert.
    var writeError: String?
    /// A short note for the toast, such as "Joined."
    var toast: String?
    /// The picker a pushed full list has up, so the page's alerts hold off under it.
    var listPicker: ClubBookPurpose?

    private let api: ClubsAPI
    private let availability: ClubsAvailability
    private var chaptersFor: String?
    /// Whether `writeError` is a search's, which the next search may clear; a write's stays.
    private var searchFailed = false

    init(id: Int64, api: ClubsAPI = .live, availability: ClubsAvailability? = nil) {
        self.id = id
        self.api = api
        self.availability = availability ?? .shared
    }

    /// The page runs on its book's tone; between books, on the theme's own.
    func palette(over base: Palette) -> Palette {
        guard let book = currentBook?.book ?? club?.upNext.first?.book else { return base }
        return base.accented(byCoverOf: book)
    }

    // MARK: - Reading

    func load() async {
        do {
            let fresh = try await api.club(id)
            club = fresh
            phase = .loaded
            availability.noteSuccess()
            if fresh.summary.yourRole == .invitee {
                inviter = (try? await api.invitations())?.first { $0.id == id }?.invitedBy
            }
            await loadChapters(for: fresh.summary.currentBook?.book)
        } catch {
            guard !(error is CancellationError) else { return }
            let failure = ClubFailure(error)
            availability.noteFailure(failure)
            switch failure {
            case .offline: phase = .offline
            case .notFound: phase = .notFound
            case .disabled, .other: phase = .failed(failure.message)
            }
        }
    }

    /// Chapters are a nicety for the lanes, where without them a lane is one undivided bar, and the
    /// columns of the Notes map, which waits for them. A failed read is asked again on the next load.
    private func loadChapters(for book: Book?) async {
        guard let book, book.hasEpub else {
            chapters = []
            chapterList = nil
            chaptersFor = nil
            chaptersAnswer = .known
            chapterListAnswer = .known
            return
        }
        guard chaptersFor != book.uuid else { return }
        chaptersAnswer = .waiting
        chapterListAnswer = .waiting
        async let alignment = api.chapters(book.uuid)
        async let list = api.chapterList(book.uuid)
        let readChapters = try? await alignment
        let readList = try? await list
        chapters = readChapters ?? []
        chapterList = readList
        chaptersAnswer = readChapters == nil ? .failed : .known
        chapterListAnswer = readList == nil ? .failed : .known
        chaptersFor = readChapters != nil && readList != nil ? book.uuid : nil
    }

    // MARK: - Who you are here

    var role: ClubRole { club?.summary.yourRole ?? .outsider }
    /// Owner powers: the owner's, and a server admin's.
    var canRun: Bool { role == .owner || role == .admin }
    var isMember: Bool { role == .owner || role == .member }
    /// Looking in from outside: invited, or an open club you haven't joined.
    var isPreview: Bool { role == .invitee || role == .outsider }

    var currentBook: ClubBook? { club?.summary.currentBook }

    /// Whether the club's book has no file here to open. Read from `formats`: the
    /// club routes send a book's list projection, whose `book_files` is always empty.
    var currentBookHasNoFile: Bool {
        currentBook.map { !$0.book.hasEbook && !$0.book.hasAudiobook } ?? false
    }

    /// Each member's lane, in the club's own member order.
    func lanes(viewerId: Int64?) -> [ClubLane] {
        guard let club else { return [] }
        let progress = Dictionary(club.summary.progress.map { ($0.userId, $0) }, uniquingKeysWith: { a, _ in a })
        let reading = club.summary.currentBook != nil
        return club.members.map { member in
            ClubLane(
                member: member,
                isYou: member.id == viewerId,
                progress: reading
                    ? progress[member.id]
                        ?? ClubMemberProgress(userId: member.id, state: .notTracked, percent: nil, lastReadAt: nil)
                    : nil
            )
        }
    }

    /// Your own progress in the current book, when you're a member.
    func yourProgress(viewerId: Int64?) -> ClubMemberProgress? {
        club?.summary.progress.first { $0.userId == viewerId }
    }

    /// Whether you may withdraw this invitation: its inviter, the owner, or an admin.
    func canCancel(_ invitation: ClubPendingInvitation, viewerId: Int64?) -> Bool {
        canRun || (invitation.invitedBy != nil && invitation.invitedBy == viewerId)
    }

    /// Whether you may take this suggestion off up next: yours, or any as the owner.
    func canRemove(_ suggestion: ClubSuggestion, viewerId: Int64?) -> Bool {
        canRun || (suggestion.suggestedBy != nil && suggestion.suggestedBy?.userId == viewerId)
    }

    /// The members ownership could go to: everyone but the owner.
    var handOverCandidates: [ClubMember] {
        club?.members.filter { !$0.isOwner } ?? []
    }

    /// Up next's uuids, and the past books', for the picker's notes.
    var upNextUUIDs: Set<String> { Set(club?.upNext.map(\.id) ?? []) }
    var pastUUIDs: Set<String> { Set(club?.pastBooks.map(\.book.uuid) ?? []) }

    // MARK: - Joining and leaving

    func join() async {
        if await write({ try await $0.join(self.id) }) { toast = "Joined." }
    }

    func accept() async {
        if await write({ try await $0.answer(self.id, true) }) { toast = "Joined." }
    }

    /// Answers whether the page should close: a declined club is no longer yours to see.
    func decline() async -> Bool {
        await write({ try await $0.answer(self.id, false) }, reload: false)
    }

    /// Answers whether the page should close.
    func leave() async -> Bool {
        await write({ try await $0.leave(self.id) }, reload: false)
    }

    /// Answers whether the page should close.
    func delete() async -> Bool {
        await write({ try await $0.delete(self.id) }, reload: false)
    }

    // MARK: - Running the club

    /// Sends the edit; throws so the sheet keeps its form and shows why.
    func update(_ form: ClubForm) async throws {
        guard let club, let request = form.updateRequest(from: ClubForm(club.summary)) else { return }
        do {
            self.club = try await api.update(id, request)
        } catch {
            availability.noteFailure(ClubFailure(error))
            throw error
        }
    }

    func handOver(to userId: Int64) async {
        await write { try await $0.handOver(self.id, userId) }
    }

    func remove(_ userId: Int64) async {
        await write { try await $0.removeMember(self.id, userId) }
    }

    /// Invites from the sheet; the row turns to Invited in place on success.
    func invite(_ userId: Int64) async {
        if await write({ try await $0.invite(self.id, userId) }) { invitedNow.insert(userId) }
    }

    func cancelInvitation(_ userId: Int64) async {
        if await write({ try await $0.cancelInvitation(self.id, userId) }) { invitedNow.remove(userId) }
    }

    /// Readers who could be invited; a failure is an empty list beside the message.
    func invitable(_ query: String) async -> [ClubPerson] {
        if searchFailed {
            writeError = nil
            searchFailed = false
        }
        do {
            return try await api.invitable(id, query)
        } catch {
            guard !(error is CancellationError) else { return [] }
            writeError = ClubFailure(error).message
            searchFailed = true
            return []
        }
    }

    /// The sheet closed: forget what it invited, the club's own list now holds them.
    func endInviting() { invitedNow = [] }

    // MARK: - Books

    func start(_ uuid: String) async {
        await write { try await $0.startBook(self.id, uuid) }
    }

    /// Finish the current book, then do what was picked.
    func finish(then next: FinishNext) async -> FinishOutcome {
        guard case let .start(uuid) = next else {
            guard await write({ try await $0.finishBook(self.id) }) else { return .notFinished }
            return .finished(opensPicker: next == .pick, startError: nil)
        }
        // Starting re-reads the club itself, so finishing needn't first.
        guard await write({ try await $0.finishBook(self.id) }, reload: false) else { return .notFinished }
        // Not through `writeError`: the Finish sheet would show it while offering to finish again.
        let startError = await attempt { try await $0.startBook(self.id, uuid) }
        return .finished(opensPicker: false, startError: startError)
    }

    func suggest(_ uuid: String) async {
        await write { try await $0.suggest(self.id, uuid) }
    }

    func removeSuggestion(_ uuid: String) async {
        await write { try await $0.removeSuggestion(self.id, uuid) }
    }

    /// Reorders up next to `uuids`, showing the new order at once and the server's after.
    func reorder(_ uuids: [String]) async {
        if var club {
            let byId = Dictionary(club.upNext.map { ($0.id, $0) }, uniquingKeysWith: { a, _ in a })
            club.upNext = uuids.compactMap { byId[$0] }
            self.club = club
        }
        await write { try await $0.reorder(self.id, uuids) }
    }

    // MARK: - Writes

    /// Runs one write and re-reads the club, saying any failure in `writeError`. Answers whether it succeeded.
    @discardableResult
    private func write(
        _ call: @escaping (ClubsAPI) async throws -> Void, reload: Bool = true
    ) async -> Bool {
        // A sheet closes once its write leaves no error, so the last one's mustn't linger.
        writeError = nil
        searchFailed = false
        writeError = await attempt(call, reload: reload)
        return writeError == nil
    }

    /// Runs one write and re-reads the club. Answers the failure's message, nil when it went through.
    private func attempt(
        _ call: @escaping (ClubsAPI) async throws -> Void, reload: Bool = true
    ) async -> String? {
        isBusy = true
        defer { isBusy = false }
        var failed: String?
        do {
            try await call(api)
        } catch {
            let failure = ClubFailure(error)
            availability.noteFailure(failure)
            failed = failure.message
        }
        if reload { await load() }
        return failed
    }
}
