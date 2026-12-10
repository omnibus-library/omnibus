//  ClubNotesTab.swift
//  The club page's Notes: the notes members shared with the club on its book,
//  filed under their chapters on the Book Map's cards, with how many are still
//  ahead of you at the foot, and Share highlights — the picker over your own
//  highlights in the book. The map itself is web only, so the phone keeps this
//  picker. Notes have no replies.

import SwiftUI

struct ClubNotesTab: View {
    let notes: ClubNotesModel
    let club: Club
    let viewer: UserSummary?
    /// The book's chapters, which the notes are filed under.
    let chapters: [AlignmentEbookChapter]
    /// Your clubs, for "Who can see it"; this club is always among the choices.
    let myClubs: [ClubSummary]
    var onShare: () -> Void
    var onOpenInBook: (Highlight) -> Void

    @Environment(\.palette) private var palette
    /// The chapters folded shut, by group id; every chapter starts open.
    @State private var folded: Set<String> = []

    private var book: Book? { club.summary.currentBook?.book }
    private var groups: [ClubNoteGroup] { ClubNotesModel.grouped(notes.items, chapters: chapters) }

    /// Your place in the club's book is known: the server sent a reading or finished state.
    private var tracked: Bool {
        guard let viewer else { return false }
        let mine = club.summary.progress.first { $0.userId == viewer.id }
        return mine.map { $0.state != .notTracked } ?? false
    }

    private var state: ClubNotesState { notes.state(hasBook: book != nil, tracked: tracked) }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            NotesHeading(title: "Notes", count: state == .notes || state == .notTracked ? notes.items.count : 0) {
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
            }
            content
        }
        .task(id: book?.uuid) { await notes.load(bookUUID: book?.uuid) }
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
            if !groups.isEmpty { list(lockedLine: nil) }
        case .notes:
            list(lockedLine: NoteAudienceChoice.lockedLine(notes.shared.lockedCount))
        }
    }

    private func message(_ text: String) -> some View {
        Text(text)
            .font(.ui(16))
            .foregroundStyle(palette.ink1Color)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.top, 2)
    }

    private func list(lockedLine: String?) -> some View {
        ClubNotesList(groups: groups, lockedLine: lockedLine, folded: $folded, authors: authors) { item, group in
            switch item {
            case let .theirs(note): theirs(note, in: group)
            case let .mine(highlight): mine(highlight, in: group)
            }
        }
        .padding(.top, 8)
    }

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

    private func theirs(_ note: SharedNote, in group: ClubNoteGroup) -> some View {
        ClubNoteCard(
            text: note.text, note: note.note, color: note.color,
            author: ClubNoteAuthor(id: note.author.userId, name: note.author.name, hasAvatar: note.author.hasAvatar),
            byline: ClubsFlow.firstName(note.author.name), byAssistant: note.byAssistant,
            footer: ClubNoteLine.footer(chapter: group.number, createdAt: note.createdAt),
            identifier: "club-note-\(note.id)"
        ) {
            if let text = note.text?.nilIfBlank {
                Button { UIPasteboard.general.string = text } label: {
                    Label("Copy", systemImage: "doc.on.doc")
                }
            }
        }
    }

    private func mine(_ highlight: Highlight, in group: ClubNoteGroup) -> some View {
        ClubNoteCard(
            text: highlight.text, note: highlight.note, color: highlight.color,
            author: you, byline: "You", byAssistant: highlight.byAssistant,
            footer: ClubNoteLine.footer(chapter: group.number, createdAt: highlight.createdAt),
            identifier: "club-note-mine-\(highlight.id)"
        ) {
            if highlight.epubCFIRange != nil {
                Button { onOpenInBook(highlight) } label: { Label("Open in book", systemImage: "book") }
            }
            AudienceMenu(options: options(for: highlight), current: highlight.audienceTarget) { target in
                Task { await notes.setAudience(highlight, to: target, clubs: clubsWithThis) }
            }
        }
    }

    /// Your clubs, this one among them even before the list has caught up.
    private var clubsWithThis: [ClubSummary] {
        myClubs.contains { $0.id == club.id } ? myClubs : myClubs + [club.summary]
    }

    private func options(for highlight: Highlight) -> [AudienceOption] {
        NoteAudienceChoice.options(reading: book?.uuid ?? "", in: clubsWithThis, keeping: highlight.audienceClubs)
    }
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
