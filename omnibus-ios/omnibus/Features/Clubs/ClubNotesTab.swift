//  ClubNotesTab.swift
//  The club page's Notes: the club's notes on its book laid out like the Book
//  Map — a map of the book, the colour filter, By chapter / All, chapter rows
//  that fold under the open-chapter rule, search over passages and notes, and
//  each card's actions — with how many notes are still ahead of you at the
//  foot, and Share highlights, the picker over your own highlights in the book.
//  Cards carry no audience tag (every note here is the club's) and the tab has
//  no select mode (Share highlights does the sharing). Notes have no replies.

import SwiftUI

struct ClubNotesTab: View {
    let notes: ClubNotesModel
    let club: Club
    let viewer: UserSummary?
    /// The book's chapters, which the notes are filed under and the map is drawn from.
    let chapters: [AlignmentEbookChapter]
    /// Your clubs, for "Who can see it"; this club is always among the choices.
    let myClubs: [ClubSummary]
    var onShare: () -> Void
    var onOpenInBook: (Highlight) -> Void
    /// Scroll the page to a chapter row, by its scroll id.
    var onJump: (String) -> Void = { _ in }

    @Environment(\.palette) private var palette
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    @State private var filter = NoteFilter()
    @State private var searchOpen = false
    @State private var layout: NotesLayout = .chapters
    @State private var sort: NoteSort = .bookOrder
    /// The chapters open by hand or by the rule, by group id; set once the notes arrive, and again once the chapters do.
    @State private var open: Set<String>?
    @State private var othersExpanded = false
    @State private var quote: ClubQuoteRequest?
    @State private var deleting: Highlight?

    private var book: Book? { club.summary.currentBook?.book }
    private var groups: [ClubNoteGroup] { ClubNotesModel.grouped(notes.items, chapters: chapters) }
    private var columns: [MapColumn] { ClubNotesMap.columns(chapters) }
    private var shown: [ClubNoteGroup] { ClubNotesMap.filtered(groups, filter) }

    private var readerPercent: Double? {
        guard let viewer, let mine = club.summary.progress.first(where: { $0.userId == viewer.id }) else { return nil }
        if mine.state == .finished { return 100 }
        return mine.percent.map(Double.init)
    }

    private var readerColumn: Int? { ClubNotesMap.column(at: readerPercent, in: columns) }
    private var readingNowID: String? { readerColumn.map { "c\($0 + 1)" } }

    /// Your place in the club's book is known: the server sent a reading or finished state.
    private var tracked: Bool {
        guard let viewer else { return false }
        let mine = club.summary.progress.first { $0.userId == viewer.id }
        return mine.map { $0.state != .notTracked } ?? false
    }

    private var state: ClubNotesState { notes.state(hasBook: book != nil, tracked: tracked) }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if searchOpen {
                NoteSearchBar(query: $filter.query, scope: $filter.scope) { closeSearch() }
            } else {
                heading
            }
            content
        }
        .task(id: book?.uuid) { await notes.load(bookUUID: book?.uuid) }
        .onChange(of: FoldKey(chapters: chapters, groups: groups.map(\.id)), initial: true) { was, now in
            open = ClubNotesMap.reopened(
                open, was: was.groups, groups: groups, readerColumn: readerColumn, rekeyed: was.chapters != now.chapters
            )
        }
        .onChange(of: filter.isSearching) { _, searching in
            if !searching { open = ClubNotesMap.initialOpen(groups, readerColumn: readerColumn) }
        }
        .sheet(item: $quote) { request in
            if let book { QuoteCardSheet(quote: request.text, book: book) }
        }
        .confirmationDialog(
            "Delete this passage?",
            isPresented: Binding(get: { deleting != nil }, set: { if !$0 { deleting = nil } }),
            titleVisibility: .visible
        ) {
            Button("Delete", role: .destructive) {
                if let target = deleting { Task { await notes.delete(target) } }
                deleting = nil
            }
        }
    }

    private var heading: some View {
        NotesHeading(title: "Notes", count: state == .notes || state == .notTracked ? notes.items.count : 0) {
            HStack(spacing: 8) {
                if let book, book.hasEpub {
                    Button {
                        Haptics.tap()
                        onShare()
                    } label: {
                        HStack(spacing: 6) {
                            Image(systemName: "plus").font(.system(size: 12, weight: .bold))
                            Text("Share highlights").font(.ui(15, weight: .semibold))
                        }
                        .foregroundStyle(palette.ink1Color)
                        .frame(minHeight: 44)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityIdentifier("club-notes-share")
                }
                if !notes.items.isEmpty {
                    Button {
                        Haptics.tap()
                        searchOpen = true
                    } label: {
                        Image(systemName: "magnifyingglass")
                            .font(.system(size: 15, weight: .medium))
                            .foregroundStyle(palette.ink0Color)
                            .frame(width: 36, height: 36)
                            .background(Circle().fill(palette.bg1Color))
                            .overlay(Circle().strokeBorder(palette.line.color, lineWidth: 0.5))
                            .frame(width: 44, height: 44)
                            .contentShape(Circle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Search notes")
                    .accessibilityIdentifier("club-notes-search")
                }
            }
        }
    }

    @ViewBuilder
    private var content: some View {
        switch state {
        case .loading:
            LoadingView().frame(maxWidth: .infinity, minHeight: 200)
        case .offline:
            message("You\u{2019}re offline. Notes need a connection.")
        case let .failed(text):
            message(text)
            Button("Try again") { Task { await notes.reload() } }
                .font(.ui(15, weight: .semibold))
                .foregroundStyle(palette.bookText)
                .frame(minHeight: 44)
                .accessibilityIdentifier("club-notes-retry")
        case .empty:
            message("Highlights shared with the club show here.")
                .accessibilityIdentifier("club-notes-empty")
        case .notTracked:
            message("Your place in this book isn\u{2019}t tracked, so shared notes stay closed.")
                .accessibilityIdentifier("club-notes-not-tracked")
            if !groups.isEmpty { book(lockedLine: nil) }
        case .notes:
            book(lockedLine: NoteAudienceChoice.lockedLine(notes.shared.lockedCount))
        }
    }

    private func message(_ text: String) -> some View {
        Text(text)
            .font(.ui(16))
            .foregroundStyle(palette.ink1Color)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.top, 2)
    }

    // MARK: - The map, the controls and the list

    private func book(lockedLine: String?) -> some View {
        let shown = shown
        return VStack(alignment: .leading, spacing: 10) {
            if !columns.isEmpty, !groups.isEmpty {
                ClubNotesMapView(
                    columns: columns,
                    byColumn: ClubNotesMap.notesByColumn(shown),
                    searching: filter.isSearching,
                    readerPercent: readerPercent,
                    summary: shown.isEmpty ? nil : ClubNotesMap.summary(
                        matches: shown.reduce(0) { $0 + $1.items.count }, chapters: shown.count
                    )
                )
            }
            if !groups.isEmpty {
                // Stays up while searching: a colour still narrows the matches, so it must stay in sight.
                NoteColourFilter(colour: $filter.colour)
            }
            if !filter.isSearching, !groups.isEmpty {
                NotesLayoutRow(layout: $layout, sort: $sort, jumpTargets: shown.filter { $0.number != nil }) { jump(to: $0) }
            }
            if !groups.isEmpty, shown.isEmpty {
                noMatches
            }
            if layout == .all, !filter.isSearching {
                allList(shown, lockedLine: lockedLine)
            } else {
                chapterList(shown, lockedLine: lockedLine)
            }
        }
        .padding(.top, 8)
    }

    private var noMatches: some View {
        HStack(spacing: 12) {
            Text(filter.isSearching ? "No notes match." : "No notes in this colour.")
                .font(.ui(15))
                .foregroundStyle(palette.ink1Color)
            Button(filter.isSearching ? "Clear search" : "Show all") {
                if filter.isSearching { closeSearch() } else { filter.colour = nil }
            }
            .font(.ui(15, weight: .semibold))
            .foregroundStyle(palette.accentColor)
            .frame(minHeight: 44)
            .accessibilityIdentifier("club-notes-clear")
        }
        .accessibilityIdentifier("club-notes-no-match")
    }

    private func chapterList(_ shown: [ClubNoteGroup], lockedLine: String?) -> some View {
        let searching = filter.isSearching
        // The rule reads every note; a colour that leaves the lead chapter empty lists the rest unfolded.
        let lead = searching ? nil : ClubNotesMap.lead(groups, readerColumn: readerColumn)
        let placed = shown.filter { $0.number != nil }.count
        return ClubNotesList(
            rows: ClubNotesMap.rows(shown, lead: lead, othersExpanded: othersExpanded),
            isOpen: { searching || (open ?? []).contains($0.id) },
            toggle: { toggle($0) },
            onOthers: { withAnimation(reduceMotion ? nil : .easeOut(duration: 0.18)) { othersExpanded = true } },
            readingNow: readingNowID,
            searching: searching,
            trailingLine: searching || filter.colour != nil || columns.isEmpty
                ? nil : ClubNotesMap.trailingLine(chapters: columns.count, withNotes: placed),
            lockedLine: lockedLine,
            authors: authors
        ) { item, group in
            card(item, chapter: group.number)
        }
    }

    private func allList(_ shown: [ClubNoteGroup], lockedLine: String?) -> some View {
        let chapterOf = Dictionary(shown.flatMap { group in group.items.map { ($0.id, group.number) } }) { first, _ in first }
        let items = ClubNotesMap.sorted(shown.flatMap(\.items), by: sort)
        return VStack(spacing: 8) {
            ForEach(items) { item in card(item, chapter: chapterOf[item.id] ?? nil) }
            if let lockedLine {
                LockedFoot(text: lockedLine)
                    .background(palette.bg1Color)
                    .clipShape(RoundedRectangle(cornerRadius: 12))
                    .overlay(RoundedRectangle(cornerRadius: 12).strokeBorder(palette.line.color, lineWidth: 0.5))
            }
        }
    }

    // MARK: - Actions

    private func toggle(_ group: ClubNoteGroup) {
        Haptics.select()
        withAnimation(reduceMotion ? nil : .easeOut(duration: 0.18)) {
            var now = open ?? []
            if now.contains(group.id) { now.remove(group.id) } else { now.insert(group.id) }
            open = now
        }
    }

    /// Open the chapter, bring it into the list if the rule folded it away, and scroll to it.
    private func jump(to group: ClubNoteGroup) {
        Haptics.select()
        var now = open ?? []
        now.insert(group.id)
        open = now
        othersExpanded = true
        layout = .chapters
        let id = ClubNotesList<EmptyView>.scrollID(group)
        Task { @MainActor in onJump(id) }
    }

    private func closeSearch() {
        filter.query = ""
        filter.scope = .both
        searchOpen = false
    }

    // MARK: - Cards

    private var you: ClubNoteAuthor {
        ClubNoteAuthor(
            id: viewer?.id ?? 0, name: viewer.map { $0.displayName ?? $0.username } ?? "You",
            hasAvatar: viewer?.hasAvatar ?? false
        )
    }

    /// Whose notes a chapter holds, each person once, in the order their notes come.
    private func authors(_ group: ClubNoteGroup) -> [ClubNoteAuthor] {
        var seen: [ClubNoteAuthor] = []
        for item in group.items {
            let author: ClubNoteAuthor = switch item {
            case let .theirs(note):
                ClubNoteAuthor(id: note.author.userId, name: note.author.name, hasAvatar: note.author.hasAvatar)
            case .mine: you
            }
            if !seen.contains(where: { $0.id == author.id }) { seen.append(author) }
        }
        return seen
    }

    @ViewBuilder
    private func card(_ item: ClubNoteItem, chapter: Int?) -> some View {
        switch item {
        case let .theirs(note): theirs(note, chapter: chapter)
        case let .mine(highlight): mine(highlight, chapter: chapter)
        }
    }

    private func theirs(_ note: SharedNote, chapter: Int?) -> some View {
        ClubNoteCard(
            text: note.text, note: note.note, color: note.color,
            author: ClubNoteAuthor(id: note.author.userId, name: note.author.name, hasAvatar: note.author.hasAvatar),
            byline: ClubsFlow.firstName(note.author.name), byAssistant: note.byAssistant,
            footer: ClubNoteLine.footer(chapter: chapter, createdAt: note.createdAt),
            query: filter.isSearching ? filter.trimmedQuery : "",
            identifier: "club-note-\(note.id)"
        ) {
            passageActions(note.text)
        }
    }

    private func mine(_ highlight: Highlight, chapter: Int?) -> some View {
        ClubNoteCard(
            text: highlight.text, note: highlight.note, color: highlight.color,
            author: you, byline: "You", byAssistant: highlight.byAssistant,
            footer: ClubNoteLine.footer(chapter: chapter, createdAt: highlight.createdAt),
            query: filter.isSearching ? filter.trimmedQuery : "",
            identifier: "club-note-mine-\(highlight.id)"
        ) {
            if highlight.epubCFIRange != nil {
                Button { onOpenInBook(highlight) } label: { Label("Open in book", systemImage: "book") }
            }
            passageActions(highlight.text)
            Divider()
            Menu {
                ForEach(ClubNotesMap.colours, id: \.self) { colour in
                    Button {
                        Task { await notes.recolour(highlight, to: colour) }
                    } label: {
                        if colour == highlight.color { Label(colour.label, systemImage: "checkmark") } else { Text(colour.label) }
                    }
                }
            } label: {
                Label("Colour", systemImage: "paintpalette")
            }
            AudienceMenu(options: options(for: highlight), current: highlight.audienceTarget) { target in
                Task { await notes.setAudience(highlight, to: target) }
            }
            Divider()
            Button(role: .destructive) { deleting = highlight } label: { Label("Delete", systemImage: "trash") }
        }
    }

    /// Quote card and Copy, on every note; off without a passage.
    @ViewBuilder
    private func passageActions(_ text: String?) -> some View {
        let passage = text?.nilIfBlank
        Button { if let passage { quote = ClubQuoteRequest(text: passage) } } label: {
            Label("Quote card", systemImage: "quote.opening")
        }
        .disabled(passage == nil || book == nil)
        Button { UIPasteboard.general.string = passage } label: {
            Label("Copy", systemImage: "doc.on.doc")
        }
        .disabled(passage == nil)
    }

    private func options(for highlight: Highlight) -> [AudienceOption] {
        let clubs = myClubs.contains { $0.id == club.id } ? myClubs : myClubs + [club.summary]
        return NoteAudienceChoice.options(
            reading: book?.uuid ?? "", in: clubs, keeping: highlight.audienceTarget
        )
    }
}

/// What the open chapters follow: the chapters the notes are filed under, and the groups they make.
private struct FoldKey: Equatable {
    let chapters: [AlignmentEbookChapter]
    let groups: [String]
}

/// A passage the quote card sheet opens on.
private struct ClubQuoteRequest: Identifiable {
    let id = UUID()
    let text: String
}

// MARK: - Share highlights

/// Your highlights in the club's book, to pick and share with the club in one go.
struct ShareHighlightsSheet: View {
    let notes: ClubNotesModel

    @Environment(\.palette) private var palette
    @Environment(\.dismiss) private var dismiss
    @State private var chosen: Set<Int64> = []

    private var candidates: [Highlight] { notes.shareable }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .center) {
                Text("Share highlights")
                    .font(.display(30, weight: .semibold))
                    .foregroundStyle(palette.ink0Color)
                    .accessibilityAddTraits(.isHeader)
                Spacer(minLength: 0)
                Button { dismiss() } label: {
                    Image(systemName: "xmark")
                        .font(.system(size: 13, weight: .bold))
                        .foregroundStyle(palette.ink1Color)
                        .frame(width: 30, height: 30)
                        .background(Circle().fill(palette.quietFill))
                        .frame(width: 44, height: 44)
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Close")
            }
            .padding(.bottom, 4)

            if candidates.isEmpty {
                Text("No highlights in this book to share yet.")
                    .font(.ui(15))
                    .foregroundStyle(palette.ink1Color)
                    .padding(.vertical, 20)
                    .accessibilityIdentifier("club-share-empty")
                Spacer(minLength: 0)
            } else {
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 0) {
                        ForEach(candidates) { highlight in
                            Hairline()
                            row(highlight)
                        }
                        Hairline()
                    }
                }
                .scrollIndicators(.hidden)
            }

            if let error = notes.writeError {
                Text(error)
                    .font(.ui(13.5))
                    .foregroundStyle(palette.badColor)
                    .padding(.top, Spacing.sm)
                    .accessibilityIdentifier("club-sheet-error")
            }

            Text("Members see each one once they\u{2019}ve read that far.")
                .font(.ui(14))
                .foregroundStyle(palette.ink1Color)
                .padding(.top, 14)

            Button(chosen.isEmpty ? "Share" : "Share \(chosen.count)") {
                let picked = candidates.filter { chosen.contains($0.id) }
                Task { if await notes.share(picked) { dismiss() } }
            }
            .buttonStyle(FilledButtonStyle())
            .disabled(chosen.isEmpty || notes.isBusy)
            .opacity(chosen.isEmpty ? 0.5 : 1)
            .padding(.top, 14)
            .accessibilityIdentifier("club-share-confirm")
        }
        .padding(.horizontal, Spacing.screen)
        .padding(.top, 24)
        .padding(.bottom, 12)
        .background(ScreenBackground())
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
        .onDisappear { notes.writeError = nil }
    }

    private func row(_ highlight: Highlight) -> some View {
        HighlightPickRow(highlight: highlight, isOn: chosen.contains(highlight.id)) {
            if chosen.contains(highlight.id) { chosen.remove(highlight.id) } else { chosen.insert(highlight.id) }
        }
        .accessibilityIdentifier("club-share-row-\(highlight.id)")
    }
}
