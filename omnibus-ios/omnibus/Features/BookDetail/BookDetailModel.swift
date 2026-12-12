//  BookDetailModel.swift
//  Everything the book page reads and writes. Each section is its own live
//  read, so it paints from the replica at once and updates independently if
//  the server disagrees — a slow endpoint can never hold the page.

import SwiftUI

@Observable
@MainActor
final class BookDetailModel {
    var book: Book?
    /// Yours, everyone else's, and the household summary; `nil` until the
    /// first read answers — unknown, which is not the same as "no review".
    var reviews: BookReviews?
    /// Why the last reviews read settled with nothing to show, if it did —
    /// so the card says so instead of loading on. Cleared when a read starts.
    var reviewsFailure: ReviewsReadFailure?
    var readStatus: ReadingStatus = .unread
    /// Whether `readStatus` is an answer rather than the unread it starts on.
    var readStatusKnown = false
    /// The whole status record: the reads line's count and dates, and whether
    /// a read ever finished. `nil` until the first read answers.
    var readRecord: ReadStatusRecord?
    /// When the book became finished. `nil` for a status set before the server
    /// kept the date, which the page says nothing about rather than guessing.
    var finishedAt: Int64?
    /// Your reads of the book, newest first; `nil` until the first read answers.
    var reads: [ReadingAttempt]?
    /// Whether `reads` being `nil` means anything yet.
    var readsAnswer = ReadAnswer.waiting
    var journals: [JournalEntry] = []
    /// Whether `journals` being empty means anything yet.
    var journalsAnswer = ReadAnswer.waiting
    var highlights: [Highlight] = []
    /// Notes other readers shared on this book that you may see. Online-only:
    /// nil until the server answers, and while it can't be reached.
    var sharedNotes: SharedNotes?
    /// `sharedNotes` as the Highlights tab's map holds them, worked out when they arrive.
    var sharedNoteIndex = SharedNoteIndex.none
    /// What the tab's sorts and searches read off each of `highlights`, worked out when they arrive.
    var highlightIndex = HighlightIndex([])
    var bookmarks: [Bookmark] = []
    var wishlistEntry: WishlistEntry?
    /// Cross-format sync state for the Files tab; `nil` while unknown
    /// (offline, or the fetch hasn't landed). Network-only read.
    var syncState: CrossFormatResumeState?
    /// Saved positions, one per format. What the progress bar and the primary
    /// action are drawn from.
    var epubProgress: ProgressRecord?
    var audioProgress: ProgressRecord?
    /// Whether each saved position has been read, which is an answer even when there is none.
    var epubProgressSettled = false
    var audioProgressSettled = false
    /// Whole-book audio length from the manifest, for turning an audio
    /// position into a fraction. `nil` until fetched, and for HLS manifests.
    var audioDuration: Double?
    /// The audiobook's chapter marks, which divide the bar for a book with no
    /// ebook to take its chapters from.
    var audioChapters: [ChapterInfo] = []
    /// Whether the read for `audioDuration` has run its course, which is an answer even when it failed.
    var audioDurationSettled = false
    /// The ebook's chapters, with where each starts in the book — the bar's
    /// divisions, and how a kept line finds its chapter.
    var chapters: [AlignmentEbookChapter] = []
    /// Whether `chapters` being empty means anything yet.
    var chaptersAnswer = ReadAnswer.waiting
    /// The chapters route's table of contents, which places highlights in a book
    /// the alignment has no chapters for; `nil` until the first read answers. Read
    /// when the Highlights tab first opens, since nothing else on the page wants it.
    var chapterList: ChapterList?
    /// Whether `chapterList` being `nil` means anything yet.
    var chapterListAnswer = ReadAnswer.waiting
    /// This reader's sittings of this book, newest first.
    var sessions: [SessionLogEntry] = []
    /// Whether `sessions` being empty means anything yet.
    var sessionsAnswer = ReadAnswer.waiting
    /// The rest of the series, in reading order, when the book belongs to one.
    var seriesBooks: [Book] = []
    /// Other books by the same first author.
    var authorBooks: [Book] = []
    /// `nil` until the first read answers, and when it can't be asked at all.
    var suggestions: BookSuggestions?
    /// Other readers who share their stats and have spent time in this book.
    var household: [BookHouseholdReader] = []
    /// Where the rest of the series stands, read once the book is finished: the
    /// finish card skips what's already read.
    var seriesStatuses: [String: ReadingStatus] = [:]
    /// The Reread prompt, while it is up, and what opened it.
    var rereadPrompt: RereadEntry?
    /// Bumped when the book becomes finished with the page up, which is what
    /// the burst around the cover goes off for.
    var celebrations = 0
    /// Bumped when the review sheet saves, for the stage's stars to answer.
    var reviewSaves = 0
    var isLoading = true
    var error: String?

    /// Counts review writes, so only the newest one's answer is painted — an
    /// earlier write finishing late would otherwise put back what a later
    /// tap had already replaced.
    private var reviewWrites = 0

    /// Guards the related fetches (series, author, manifest) against running
    /// concurrently; a fetch that came back empty is retried on the next book
    /// emission or refresh rather than skipped forever.
    private var relatedInFlight = false
    /// What the related lists were last fetched for.
    private var relatedSeriesId: Int64?
    private var relatedAuthorId: Int64?
    private var relatedAudioFile: Int64?

    /// Asks again while the server is still fetching suggestions in the
    /// background. Outside `load`, so a pull's spinner never waits on it.
    private var suggestionsRetry: Task<Void, Never>?

    private var seriesStatusesInFlight = false

    /// Set once the first read of the status has run its course, cache then
    /// server. Until then a change is the page catching up, not a finish.
    private var readStatusSettled = false

    func load(uuid: String) async {
        isLoading = book == nil

        await withTaskGroup(of: Void.self) { group in
            group.addTask { @MainActor in
                do {
                    for try await read in LibraryService.book(uuid: uuid) {
                        self.book = read.value
                        self.error = nil
                        self.isLoading = false
                        self.loadRelated(read.value)
                    }
                } catch {
                    if self.book == nil {
                        self.error = (error as? APIError)?.errorDescription
                            ?? error.localizedDescription
                    }
                }
                self.isLoading = false
            }
            group.addTask { @MainActor in
                self.syncState =
                    (try? await UserDataService.crossFormatResume(uuid: uuid, target: .audio))?
                        .state
            }
            group.addTask { @MainActor in
                for await record in UserDataService.progress(uuid: uuid, format: .epub).values() {
                    self.epubProgress = record
                }
                if !Task.isCancelled { self.epubProgressSettled = true }
            }
            group.addTask { @MainActor in
                for await record in UserDataService.progress(uuid: uuid, format: .audio).values() {
                    self.audioProgress = record
                    if let book = self.book { self.loadRelated(book) }
                }
                if !Task.isCancelled { self.audioProgressSettled = true }
            }
            group.addTask { @MainActor in
                await self.loadSessions(uuid: uuid)
            }
            group.addTask { @MainActor in
                await self.loadReviews(uuid: uuid)
            }
            group.addTask { @MainActor in
                for await record in UserDataService.readStatus(uuid: uuid).values() {
                    // Closing the reader on its last page lands here.
                    if FinishCopy.celebrates(
                        settled: self.readStatusSettled, was: self.readStatus, now: record.effective
                    ) {
                        self.celebrations += 1
                    }
                    self.adopt(record)
                }
                self.readStatusSettled = true
            }
            group.addTask { @MainActor in
                await self.loadReads(uuid: uuid)
            }
            group.addTask { @MainActor in
                if self.journalsAnswer == .failed { self.journalsAnswer = .waiting }
                for await entries in UserDataService.journals(uuid: uuid).values() {
                    self.journals = entries
                    self.journalsAnswer = .known
                }
                if self.journalsAnswer != .known, !Task.isCancelled { self.journalsAnswer = .failed }
            }
            group.addTask { @MainActor in
                for await items in UserDataService.highlights(uuid: uuid).values() {
                    // Sorted once at ingestion: the tab redraws with the page,
                    // so a per-render sort is a cost a long list pays constantly.
                    // The index carries the same for the tab's own sorts and searches.
                    self.highlights = items.sorted { $0.createdAt > $1.createdAt }
                    self.highlightIndex = HighlightIndex(items)
                }
            }
            group.addTask { @MainActor in
                await self.loadSharedNotes(uuid: uuid)
            }
            group.addTask { @MainActor in
                for await items in UserDataService.bookmarks(uuid: uuid).values() {
                    self.bookmarks = items
                }
            }
            group.addTask { @MainActor in
                for await entry in UserDataService.wishlistEntry(uuid: uuid).values() {
                    self.wishlistEntry = entry
                }
            }
            group.addTask { @MainActor in
                await self.loadSuggestions(uuid: uuid)
            }
            group.addTask { @MainActor in
                for await readers in LibraryService.household(uuid: uuid).values() {
                    self.household = readers
                }
            }
            group.addTask { @MainActor in
                if self.chaptersAnswer == .failed { self.chaptersAnswer = .waiting }
                for await marks in LibraryService.chapters(uuid: uuid).values() {
                    // The cache holds the bare array, so one written before the server sorted stays unsorted.
                    self.chapters = AlignmentEbook.readingOrder(marks)
                    self.chaptersAnswer = .known
                }
                if self.chaptersAnswer != .known, !Task.isCancelled { self.chaptersAnswer = .failed }
            }
        }
    }

    /// Others' notes on the book; a failed read keeps the last answer rather than claiming none.
    func loadSharedNotes(uuid: String, api: ClubsAPI = .live) async {
        guard let fresh = try? await api.bookNotes(uuid) else { return }
        sharedNotes = fresh
        sharedNoteIndex = SharedNoteIndex(fresh.notes)
    }

    /// Read the chapters route's table of contents, replica first. Not part of `load`: only the
    /// Highlights tab wants it, so it is asked for when that tab opens and not again once answered.
    func loadChapterList(uuid: String) async {
        guard chapterListAnswer != .known else { return }
        chapterListAnswer = .waiting
        for await list in LibraryService.chapterList(uuid: uuid).values() {
            chapterList = list
            chapterListAnswer = .known
        }
        if chapterListAnswer != .known, !Task.isCancelled { chapterListAnswer = .failed }
    }

    /// Read the suggestions, and keep asking while the server says it is still
    /// fetching them: the answer is otherwise only seen on the next visit.
    private func loadSuggestions(uuid: String) async {
        suggestionsRetry?.cancel()
        for await answer in LibraryService.suggestions(uuid: uuid).values() {
            suggestions = answer
        }
        guard suggestions == .pending else { return }
        suggestionsRetry = Task { @MainActor in
            for _ in 0..<5 {
                try? await Task.sleep(for: .seconds(4))
                guard !Task.isCancelled else { return }
                for await answer in LibraryService.suggestions(uuid: uuid).values() {
                    suggestions = answer
                }
                guard suggestions == .pending else { return }
            }
            // Still fetching after that long reads the same as a failed
            // lookup: nothing is coming while this page is up.
            suggestions = .unavailable
        }
    }

    /// Read the book's reviews, replica first. A read that ends with nothing
    /// says why — offline or failed — unless it was only cancelled, which says
    /// nothing about the server.
    func loadReviews(uuid: String) async {
        reviewsFailure = nil
        var answered = false
        var failure: Error?
        do {
            for try await read in UserDataService.reviews(uuid: uuid) {
                reviews = read.value
                answered = true
            }
        } catch {
            failure = error
        }
        guard reviews == nil else { return }
        reviewsFailure = ReviewsReadFailure.classify(
            failure, answered: answered, cancelled: Task.isCancelled
        )
    }

    /// Fetches keyed on facts only the book record carries — the series, the
    /// first author, whether there is audio to measure. Each leg runs only
    /// while its answer is still missing, so a transient failure is retried
    /// on the next book emission or pull-to-refresh instead of being skipped
    /// for the life of the model.
    private func loadRelated(_ book: Book) {
        // The editor lives on this page, so any of these can change under it,
        // and a saved position can name a narration other than the first.
        let firstAuthor = book.creators.first?.id
        let audioFile = audioProgress?.bookFileID
        if book.seriesId != relatedSeriesId {
            relatedSeriesId = book.seriesId
            seriesBooks = []
            seriesStatuses = [:]
            relatedInFlight = false
        }
        if firstAuthor != relatedAuthorId {
            relatedAuthorId = firstAuthor
            authorBooks = []
            relatedInFlight = false
        }
        if audioFile != relatedAudioFile {
            relatedAudioFile = audioFile
            audioDuration = nil
            audioChapters = []
            audioDurationSettled = false
            relatedInFlight = false
        }
        // Nothing to measure against, or already measured: there is no read to wait for.
        if !book.hasAudiobook || audioDuration != nil { audioDurationSettled = true }
        guard !relatedInFlight else { return }

        let seriesId = seriesBooks.isEmpty ? book.seriesId : nil
        let authorId = authorBooks.isEmpty ? firstAuthor : nil
        let wantsDuration = book.hasAudiobook && audioDuration == nil
        guard seriesId != nil || authorId != nil || wantsDuration else { return }

        relatedInFlight = true
        Task { @MainActor in
            defer { relatedInFlight = false }
            await withTaskGroup(of: Void.self) { group in
                if let seriesId {
                    group.addTask { @MainActor in
                        for await detail in LibraryService.series(id: seriesId).values() {
                            guard self.relatedSeriesId == seriesId else { return }
                            self.seriesBooks = detail.books
                        }
                        self.loadSeriesStatuses()
                    }
                }
                if let authorId {
                    group.addTask { @MainActor in
                        for await detail in LibraryService.author(id: authorId).values() {
                            guard self.relatedAuthorId == authorId else { return }
                            self.authorBooks = detail.books.filter { $0.id != book.id }
                        }
                    }
                }
                if wantsDuration {
                    group.addTask { @MainActor in
                        let manifest = try? await LibraryService.audiobookManifest(
                            uuid: book.uuid, fileID: audioFile
                        )
                        guard self.relatedAudioFile == audioFile else { return }
                        self.audioDuration = manifest?.totalDuration
                        self.audioChapters = manifest?.chapters ?? []
                        self.audioDurationSettled = true
                    }
                }
            }
        }
    }

    /// Read which of the rest of the series are finished. Only for a finished
    /// book, the one case that asks: a read per member, and a series is a small
    /// number of books.
    private func loadSeriesStatuses() {
        guard readStatus == .finished, let current = book, seriesBooks.count > 1,
              !seriesStatusesInFlight
        else { return }
        seriesStatusesInFlight = true
        let others = seriesBooks.filter { $0.id != current.id }
        Task { @MainActor in
            // Committed whole: answers landing one at a time could walk the card
            // along the series.
            var answers: [String: ReadingStatus] = [:]
            await withTaskGroup(of: (String, ReadingStatus?).self) { group in
                for member in others {
                    group.addTask { @MainActor in
                        var status: ReadingStatus?
                        for await record in UserDataService.readStatus(uuid: member.uuid).values() {
                            status = record.effective
                        }
                        return (member.uuid, status)
                    }
                }
                for await (uuid, status) in group { answers[uuid] = status }
            }
            seriesStatusesInFlight = false
            // The series changed under the read, so its answers are for another.
            guard book?.seriesId == current.seriesId else {
                loadSeriesStatuses()
                return
            }
            seriesStatuses = answers
        }
    }

    /// Read the whole per-book session log, replica first.
    private func loadSessions(uuid: String) async {
        if sessionsAnswer == .failed { sessionsAnswer = .waiting }
        for await entries in UserDataService.bookSessions(uuid: uuid).values() {
            sessions = entries
            sessionsAnswer = .known
        }
        if sessionsAnswer != .known, !Task.isCancelled { sessionsAnswer = .failed }
    }

    /// Patch your review: on screen at once, then whatever the replica holds
    /// once the write is made — the server's rendering when it landed, what it
    /// kept when it refused, the optimistic row while it is queued.
    func patchReview(_ patch: ReviewPatch, uuid: String) async {
        // Against an unknown review a patch would be computed from nothing,
        // and its text would replace whatever the server holds.
        guard !patch.isEmpty, reviews != nil else { return }
        let now = Int64(Date().timeIntervalSince1970)
        reviews = reviews?.applying(patch, uuid: uuid, now: now)
        await settleReviewWrite { await UserDataService.patchReview(uuid: uuid, patch) }
    }

    /// Delete your stars, text and notes, with the same settle as a patch.
    func deleteReview(uuid: String) async {
        guard let known = reviews else { return }
        reviews = known.deletingMine()
        await settleReviewWrite { await UserDataService.deleteReview(uuid: uuid) }
    }

    private func settleReviewWrite(_ write: () async -> BookReviews?) async {
        reviewWrites += 1
        let ticket = reviewWrites
        let settled = await write()
        guard ticket == reviewWrites, let settled else { return }
        reviews = settled
    }

    /// Whether any read of the book finished — what unlocks spoilers and lists
    /// Rereading in the status menu.
    var hasFinishedRead: Bool { readRecord?.finishedBefore ?? (readStatus == .finished) }

    /// Read your reads of the book, replica first. Also the log's Retry.
    func loadReads(uuid: String) async {
        if readsAnswer == .failed { readsAnswer = .waiting }
        for await list in UserDataService.reads(uuid: uuid).values() {
            reads = list
            readsAnswer = .known
        }
        if readsAnswer != .known, !Task.isCancelled { readsAnswer = .failed }
    }

    /// Show a status record: the derived status and what the card says about it.
    func adopt(_ record: ReadStatusRecord) {
        readRecord = record
        readStatus = record.effective
        finishedAt = record.finishedAt
        readStatusKnown = true
        loadSeriesStatuses()
    }

    /// Pick a status from the menu. Reading or Rereading on a finished book asks first.
    func pick(_ status: ReadingStatus, uuid: String) async {
        guard status != readStatus else { return }
        if Self.picksAskFirst(status, current: readStatus) {
            rereadPrompt = .menu
            return
        }
        await setStatus(status, uuid: uuid)
    }

    /// Whether picking `status` opens the Reread prompt rather than writing.
    nonisolated static func picksAskFirst(_ status: ReadingStatus, current: ReadingStatus) -> Bool {
        current == .finished && status.isOpen
    }

    /// The statuses the menu lists, in order: Rereading only once a read finished.
    nonisolated static func menuStatuses(hasFinishedRead: Bool) -> [ReadingStatus] {
        ReadingStatus.allCases.filter { $0 != .rereading || hasFinishedRead }
    }

    /// Choose a status. The predicted result shows at once — it may differ from
    /// the choice — and the server's answer once the write lands.
    func setStatus(_ status: ReadingStatus, uuid: String) async {
        let was = readStatus
        let choice = await UserDataService.chooseLocally(uuid: uuid, status: status)
        if was != .finished, choice.record.effective == .finished { celebrations += 1 }
        adopt(choice.record)
        await reloadReads(uuid)
        await UserDataService.sendReadStatus(choice.body)
        await reloadReads(uuid)
    }

    /// Start a reread, from the beginning or keeping the place. Shows Rereading
    /// at once, offline included; `queued` runs once the writes are in the
    /// replica — the moment a reader opened next starts where the reread does.
    func reread(fromBeginning: Bool, uuid: String, queued: () -> Void = {}) async {
        let (epub, audio) = (epubProgress, audioProgress)
        let choice = await UserDataService.chooseLocally(uuid: uuid, status: .rereading)
        adopt(choice.record)
        await UserDataService.queueReread(
            choice.body, fromBeginning: fromBeginning, epub: epub, audio: audio,
            firstAudioFileID: book?.audioFiles.first?.id
        )
        if fromBeginning {
            epubProgress = await UserDataService.localProgress(uuid: uuid, format: .epub)
            audioProgress = await UserDataService.localProgress(uuid: uuid, format: .audio)
            // A player still holding the book would otherwise go on from where it was.
            await AudioPlayer.shared.restartForReread(uuid: uuid)
        }
        await reloadReads(uuid)
        queued()
        await UserDataService.pushReread(uuid)
        await reloadReads(uuid)
    }

    /// Delete one read; it leaves the list at once.
    func deleteRead(_ read: ReadingAttempt, uuid: String) async {
        guard let delete = await UserDataService.deleteReadLocally(read, uuid: uuid) else { return }
        adopt(delete.record)
        await reloadReads(uuid)
        await UserDataService.sendDelete(path: delete.path, uuid: uuid)
        await reloadReads(uuid)
    }

    /// The reads the replica holds now, after a write predicted or refreshed them.
    func reloadReads(_ uuid: String) async {
        if let held: [ReadingAttempt] = await Cache.cachedOnly(CacheKey.reads(uuid)) {
            reads = held
            readsAnswer = .known
        }
        if let held: ReadStatusRecord = await Cache.cachedOnly(CacheKey.readStatus(uuid)) {
            adopt(held)
        }
    }

    /// Whether this reader has a saved position in either format.
    var hasPosition: Bool {
        epubProgress != nil || audioProgress != nil
    }

    /// Whether the library holds anything this book can be opened in.
    var hasFile: Bool {
        guard let book else { return false }
        return book.hasEbook || book.hasAudiobook
    }

    /// A wishlisted book the library holds no files for. The bar and the
    /// reading actions drop out; the page offers Find a copy · Check in.
    var isWishlistOnly: Bool {
        book != nil && wishlistEntry != nil && !hasFile
    }

    /// The whole-book fraction the bar draws, when an honest one exists.
    var fraction: Double? {
        DetailRead.fraction(
            epubStarted: epubProgress != nil,
            epubPercent: epubProgress?.progressPercent,
            audioSeconds: audioProgress?.audioPositionSeconds,
            audioDuration: audioProgress?.totalDurationSeconds ?? audioDuration
        )
    }

    /// Whether the reader's place in the book can be stated yet: both saved positions read, and the
    /// audio length a listening position is measured against.
    var progressAnswer: ReadAnswer {
        DetailRead.positionAnswer(
            epubSettled: epubProgressSettled, audioSettled: audioProgressSettled,
            epubStarted: epubProgress != nil, audioSeconds: audioProgress?.audioPositionSeconds,
            lengthKnown: (audioProgress?.totalDurationSeconds ?? audioDuration) != nil,
            lengthSettled: audioDurationSettled
        )
    }

    /// Whether the bar is reading the listening position rather than a percent.
    var fractionIsAudio: Bool {
        epubProgress?.progressPercent == nil && audioProgress?.audioPositionSeconds != nil
    }

    /// The chapter the reader is in, 1-based, once the server has placed it.
    var currentChapter: Int64? {
        // The same precedence as `fraction`: an EPUB record speaks for the book
        // even with no percent, because that's what the primary action opens.
        (epubProgress ?? audioProgress)?.resolved?.chapterOrdinal
    }
}
