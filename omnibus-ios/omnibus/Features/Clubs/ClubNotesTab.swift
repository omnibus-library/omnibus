//  ClubNotesTab.swift
//  The club page's Notes: the club's notes on its book — other members' that
//  you've read past, and yours shared with the club — through the book page's
//  Book Map, every note counted, with how many are still ahead of you at the
//  foot and Share highlights in the heading. Cards carry no audience tag (every
//  note here is the club's) and the tab has no select mode (Share highlights
//  does the sharing); each opens in the book, and only your own change.

import SwiftUI

struct ClubNotesTab: View {
    let notes: ClubNotesModel
    /// The club's book's chapters, which the map is drawn from.
    let model: ClubDetailModel
    let club: Club
    let viewer: UserSummary?
    /// Your clubs, for "Who can see it"; this club is always among the choices.
    let myClubs: [ClubSummary]
    /// How far above a row a jump has to aim, for the row to land below the pinned tabs rather than under them.
    var jumpClearance: CGFloat = 0
    /// Told when the search field gains or loses focus.
    var onSearchFocus: (Bool) -> Void = { _ in }
    var onShare: () -> Void
    var onOpenInBook: (Highlight) -> Void

    @Environment(\.palette) private var palette
    @State private var quote: ClubQuoteRequest?

    private var book: Book? { club.summary.currentBook?.book }

    private var mine: ClubMemberProgress? {
        guard let viewer else { return nil }
        return club.summary.progress.first { $0.userId == viewer.id }
    }

    /// Your place in the club's book is known: the server sent a reading or finished state.
    private var tracked: Bool {
        mine.map { $0.state != .notTracked } ?? false
    }

    private var state: ClubNotesState { notes.state(hasBook: book != nil, tracked: tracked) }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            content
        }
        .task(id: book?.uuid) { await notes.load(bookUUID: book?.uuid) }
        .sheet(item: $quote) { request in
            if let book { QuoteCardSheet(quote: request.text, book: book) }
        }
    }

    @ViewBuilder
    private var content: some View {
        switch state {
        case .loading:
            heading
            LoadingView().frame(maxWidth: .infinity, minHeight: 200)
        case .offline:
            heading
            message("You\u{2019}re offline. Club highlights need a connection.")
        case let .failed(text):
            heading
            message(text)
            Button("Try again") { Task { await notes.reload() } }
                .font(.ui(15, weight: .semibold))
                .foregroundStyle(palette.bookText)
                .frame(minHeight: 44)
                .accessibilityIdentifier("club-notes-retry")
        case .empty, .notTracked, .notes:
            if let book {
                browser(book)
            } else {
                heading
                message("Highlights shared with the club show here.")
            }
        }
    }

    /// The heading while there is no map to search.
    private var heading: some View {
        HStack(alignment: .center, spacing: 12) {
            SectionHeading(title: BookMapWords.clubNotes.title, count: 0)
            Spacer(minLength: 0)
            if let book { shareButton(book) }
        }
    }

    private func message(_ text: String) -> some View {
        Text(text)
            .font(.ui(16))
            .foregroundStyle(palette.ink1Color)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.top, 8)
    }

    // MARK: - The map

    private func browser(_ book: Book) -> some View {
        let structure = BookMapRules.tabStructure(
            hasText: book.hasEbook, hasEpub: book.hasEpub, chapters: model.chapters,
            chaptersAnswer: model.chaptersAnswer, list: model.chapterList,
            listAnswer: model.chapterListAnswer, progress: .known
        )
        return HighlightsBrowser(
            words: .clubNotes, structure: structure, chapters: model.chapters,
            mark: readerMark(structure),
            items: BookMapItems(counted: notes.notes, index: notes.index, shared: notes.sharedIndex),
            notice: notice,
            lockedLine: tracked ? NoteAudienceChoice.lockedLine(notes.shared.lockedCount) : nil,
            jumpClearance: jumpClearance, onSearchFocus: onSearchFocus,
            actions: { shareButton(book) },
            card: { highlight, context in card(highlight, context, book: book) }
        )
    }

    private var notice: String? {
        switch state {
        case .empty: "Highlights shared with the club show here."
        case .notTracked: "Your place in this book isn\u{2019}t tracked, so shared highlights stay closed."
        default: nil
        }
    }

    /// The marker sits at your place in the club's book: by your reading position, as a highlight is
    /// placed by its own, so a passage you just highlighted sits in your column.
    private func readerMark(_ structure: HighlightsStructure) -> ReaderMark? {
        guard case .ready(let built) = structure, let mine else { return nil }
        let position = BookMapRules.clubMarkerPosition(
            clubPercent: mine.percent.map(Double.init), finished: mine.state == .finished,
            progress: notes.readingPosition
        )
        return BookMapRules.readerMark(built, percent: position.percent, readingCFI: position.readingCFI)
    }

    @ViewBuilder
    private func shareButton(_ book: Book) -> some View {
        if book.hasEpub {
            Button {
                Haptics.tap()
                onShare()
            } label: {
                Label("Share highlights", systemImage: "plus")
                    .font(.ui(15, weight: .semibold))
                    .foregroundStyle(palette.bookText)
                    .frame(minHeight: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityIdentifier("club-notes-share")
        }
    }

    // MARK: - Cards

    @ViewBuilder
    private func card(_ highlight: Highlight, _ context: CardContext, book: Book) -> some View {
        if let note = notes.sharedIndex.note(highlight) {
            KeptLineRow(
                highlight: highlight, chapter: context.chapter,
                opensInBook: DetailRead.opensInBook(hasEpub: book.hasEpub, anchor: highlight.epubCFIRange),
                onQuote: { quote(highlight) }, onOpenInBook: { onOpenInBook(highlight) },
                marking: context.marking, byline: .of(note.author), isOwn: false
            )
        } else {
            KeptLineRow(
                highlight: highlight, chapter: context.chapter,
                opensInBook: DetailRead.opensInBook(hasEpub: book.hasEpub, anchor: highlight.epubCFIRange),
                onQuote: { quote(highlight) },
                onOpenInBook: { onOpenInBook(highlight) },
                onChange: { Task { await notes.reload() } },
                marking: context.marking,
                byline: you,
                audienceOptions: NoteAudienceChoice.options(
                    reading: book.uuid, in: clubs, keeping: highlight.audienceClubs
                ),
                onAudience: { target in Task { await notes.setAudience(highlight, to: target, clubs: clubs) } }
            )
        }
    }

    /// Your own notes are named as yours among everyone's.
    private var you: NoteByline? {
        guard let viewer else { return nil }
        let name = viewer.displayName ?? viewer.username
        return NoteByline(userId: viewer.id, name: "You", fullName: name, hasAvatar: viewer.hasAvatar)
    }

    /// Your clubs, this one always among them.
    private var clubs: [ClubSummary] {
        myClubs.contains { $0.id == club.id } ? myClubs : myClubs + [club.summary]
    }

    private func quote(_ highlight: Highlight) {
        guard let text = KeptLineRow.quotable(highlight) else { return }
        quote = ClubQuoteRequest(text: text)
    }
}

/// A passage the quote card sheet opens on.
private struct ClubQuoteRequest: Identifiable {
    let id = UUID()
    let text: String
}
