//  BookHighlightsTab.swift
//  The Highlights tab: every kept line, with its color hung off it as a ribbon
//  — select several to share them at once, or set one's audience from its menu
//  — then the notes other readers shared that you've read past. Shared notes
//  open in place, never in the reader.

import SwiftUI

struct BookHighlightsTab: View {
    let book: Book
    let model: BookDetailModel
    var onQuote: (Highlight) -> Void
    var onOpenInBook: (Highlight) -> Void

    @Environment(\.palette) private var palette
    @State private var selecting = false
    @State private var chosen: Set<Int64> = []
    @State private var audienceError: String?
    private var myClubs = MyClubs.shared
    private var connectivity = Connectivity.shared

    init(
        book: Book, model: BookDetailModel,
        onQuote: @escaping (Highlight) -> Void, onOpenInBook: @escaping (Highlight) -> Void
    ) {
        self.book = book
        self.model = model
        self.onQuote = onQuote
        self.onOpenInBook = onOpenInBook
    }

    /// Only an EPUB's highlights can be shared, and only while the server can answer.
    private var canShare: Bool { book.hasEpub && connectivity.isOnline }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            HStack(alignment: .firstTextBaseline, spacing: 16) {
                SectionHeading(title: "Highlights", count: model.highlights.count)
                Spacer(minLength: 0)
                if canShare, !model.highlights.isEmpty {
                    Button(selecting ? "Done" : "Select") {
                        Haptics.tap()
                        selecting.toggle()
                        chosen = []
                    }
                    .font(.ui(15, weight: .semibold))
                    .foregroundStyle(palette.ink0Color)
                    .frame(minHeight: 44)
                    .accessibilityIdentifier("highlights-select")
                }
            }
            .task { await myClubs.refresh() }
            .onChange(of: canShare) { _, can in if !can { selecting = false } }
            .alert(
                "Couldn\u{2019}t change who can see it",
                isPresented: Binding(get: { audienceError != nil }, set: { if !$0 { audienceError = nil } })
            ) {
                Button("OK", role: .cancel) {}
            } message: {
                Text(audienceError ?? "")
            }

            if selecting {
                selectionBar
                LazyVStack(alignment: .leading, spacing: 0) {
                    ForEach(model.highlights.filter { !AnnotationID.isPending($0.id) }) { highlight in
                        HighlightPickRow(highlight: highlight, isOn: chosen.contains(highlight.id)) {
                            if chosen.contains(highlight.id) {
                                chosen.remove(highlight.id)
                            } else {
                                chosen.insert(highlight.id)
                            }
                        }
                        .accessibilityIdentifier("highlights-pick-\(highlight.id)")
                        Hairline()
                    }
                }
            } else if model.highlights.isEmpty {
                Text("Highlight while you read to keep passages here.")
                    .font(.ui(16))
                    .foregroundStyle(palette.ink1Color)
                    .fixedSize(horizontal: false, vertical: true)
                    .padding(.top, 8)
            } else {
                // Lazy: a heavily-annotated book's list has no upper bound.
                LazyVStack(alignment: .leading, spacing: 0) {
                    ForEach(model.highlights) { highlight in
                        KeptLineRow(
                            highlight: highlight,
                            chapter: ChapterLocator.label(
                                chapters: model.chapters, cfi: highlight.epubCFIRange
                            ),
                            opensInBook: DetailRead.opensInBook(
                                hasEpub: book.hasEpub, anchor: highlight.epubCFIRange
                            ),
                            onQuote: { onQuote(highlight) },
                            onOpenInBook: { onOpenInBook(highlight) },
                            onChange: { Task { await model.load(uuid: book.uuid) } },
                            audienceLabel: audienceLabel(highlight),
                            audienceOptions: canShare && !AnnotationID.isPending(highlight.id)
                                ? NoteAudienceChoice.options(
                                    reading: book.uuid, in: myClubs.clubs, keeping: highlight.audienceTarget
                                )
                                : nil,
                            onAudience: { target in Task { await setAudience([highlight], to: target) } }
                        )
                    }
                }
            }

            sharedNotes
        }
    }

    /// `2 selected`, and the menu that shares them.
    private var selectionBar: some View {
        HStack(spacing: Spacing.md) {
            Text(chosen.isEmpty ? "Select highlights to share" : "\(chosen.count) selected")
                .font(.ui(15))
                .foregroundStyle(palette.ink1Color)
            Spacer(minLength: 0)
            Menu {
                ForEach(NoteAudienceChoice.options(reading: book.uuid, in: myClubs.clubs)) { option in
                    Button {
                        let picked = model.highlights.filter { chosen.contains($0.id) }
                        Task {
                            if await setAudience(picked, to: option.target) {
                                selecting = false
                                chosen = []
                            }
                        }
                    } label: {
                        Label(option.label, systemImage: option.icon)
                    }
                }
            } label: {
                Text("Share")
                    .font(.ui(15, weight: .semibold))
                    .foregroundStyle(palette.bookText)
                    .frame(minHeight: 44)
            }
            .disabled(chosen.isEmpty)
            .opacity(chosen.isEmpty ? 0.4 : 1)
            .accessibilityIdentifier("highlights-share-selected")
        }
        .padding(.top, 4)
    }

    /// Notes others shared that you have read past, and how many are still ahead.
    @ViewBuilder
    private var sharedNotes: some View {
        if book.hasEpub, let shared = model.sharedNotes, !shared.notes.isEmpty || shared.lockedCount > 0 {
            NotesHeading(title: "Shared notes", count: shared.notes.count)
                .padding(.top, 32)
                .accessibilityIdentifier("book-shared-notes")
            LockedNotesLine(count: shared.lockedCount)
            LazyVStack(alignment: .leading, spacing: 0) {
                ForEach(shared.notes) { note in
                    SharedNoteRow(
                        text: note.text, note: note.note, color: note.color,
                        authorId: note.author.userId, authorName: note.author.name,
                        authorHasAvatar: note.author.hasAvatar,
                        byline: SharedNoteLine.byline(
                            name: ClubsFlow.firstName(note.author.name), byAssistant: note.byAssistant,
                            middle: SharedNoteLine.audienceWord(note), createdAt: note.createdAt
                        ),
                        identifier: "book-shared-note-\(note.id)"
                    ) {
                        if let text = note.text?.nilIfBlank {
                            Button { UIPasteboard.general.string = text } label: {
                                Label("Copy", systemImage: "doc.on.doc")
                            }
                        }
                    }
                }
            }
            .padding(.top, 6)
        }
    }

    /// Where a highlight of yours is shared, for its footer; nothing when it's yours alone.
    private func audienceLabel(_ highlight: Highlight) -> String? {
        guard highlight.audience != .private else { return nil }
        return NoteAudienceChoice.label(highlight.audienceTarget, clubs: myClubs.clubs)
    }

    /// Answers whether the server took it.
    @discardableResult
    private func setAudience(_ highlights: [Highlight], to target: SetAudience) async -> Bool {
        do {
            if highlights.count == 1, let one = highlights.first {
                guard one.audienceTarget != target else { return true }
                try await UserDataService.setHighlightAudience(one, to: target)
            } else {
                try await UserDataService.setHighlightsAudience(highlights, to: target)
            }
            Haptics.success()
            await model.load(uuid: book.uuid)
            return true
        } catch {
            audienceError = ClubFailure(error).message
            return false
        }
    }
}

/// A tab's heading, with how many it holds beside it once there are any.
struct SectionHeading: View {
    let title: String
    let count: Int

    @Environment(\.palette) private var palette

    var body: some View {
        HStack(alignment: .firstTextBaseline, spacing: 8) {
            Text(title)
                .font(.display(30, weight: .semibold))
                .foregroundStyle(palette.ink0Color)
                .accessibilityAddTraits(.isHeader)
            if count > 0 {
                Text("\(count)")
                    .font(.ui(17, weight: .medium))
                    .foregroundStyle(palette.ink2Color)
            }
        }
    }
}

/// One kept line: the passage in the reading face, its color hung off the edge
/// as a ribbon, where it was and when, and what can be done with it.
struct KeptLineRow: View {
    let highlight: Highlight
    var chapter: String?
    /// Whether the line can be opened at: a CFI in a book that has an EPUB. A
    /// PDF's kept line anchors differently, and a Kobo's has no anchor at all.
    var opensInBook = false
    var onQuote: () -> Void
    var onOpenInBook: () -> Void
    /// Run after a write, for the page to read the list again.
    var onChange: () -> Void
    /// Where it's shared (`Sunday Readers`, `Everyone`); nil when it's yours alone.
    var audienceLabel: String?
    /// The audiences its menu offers; nil leaves "Who can see it" out.
    var audienceOptions: [AudienceOption]?
    var onAudience: (SetAudience) -> Void = { _ in }

    @Environment(\.palette) private var palette
    @State private var editingNote = false
    @State private var noteDraft = ""

    /// The passage a card can be made from, or `nil` when the row carries
    /// none — Kobo-origin rows can arrive without text, and a card of nothing
    /// is not worth a sheet.
    static func quotable(_ highlight: Highlight) -> String? {
        highlight.text?.nilIfBlank
    }

    /// Where the footer places it: its chapter when known, then the day, then
    /// who it's shared with and whether your assistant wrote it.
    static func footer(
        chapter: String?, createdAt: Int64, audience: String? = nil, byAssistant: Bool = false,
        now: Date = Date()
    ) -> String {
        [chapter, DetailFormat.shortDay(unix: createdAt, now: now), audience, byAssistant ? "via assistant" : nil]
            .compactMap { $0 }
            .joined(separator: " · ")
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if let text = highlight.text?.nilIfBlank {
                Text(text)
                    .font(.display(22, weight: .medium))
                    .foregroundStyle(palette.ink0Color)
                    .fixedSize(horizontal: false, vertical: true)
            } else {
                Text("A passage kept on another device, with no text to show here.")
                    .font(.ui(15))
                    .foregroundStyle(palette.ink1Color)
                    .fixedSize(horizontal: false, vertical: true)
            }

            if let note = highlight.note?.nilIfBlank {
                JournalBody(md: note, face: .interface)
                    .padding(.top, 8)
            }

            HStack(spacing: Spacing.md) {
                Text(Self.footer(
                    chapter: chapter, createdAt: highlight.createdAt,
                    audience: audienceLabel, byAssistant: highlight.byAssistant
                ))
                    .font(.ui(14))
                    .foregroundStyle(palette.ink1Color)
                Spacer(minLength: 0)
                actions
            }
        }
        .padding(.top, 18)
        .padding(.bottom, 6)
        .padding(.trailing, 30)
        .frame(maxWidth: .infinity, alignment: .leading)
        .overlay(alignment: .topTrailing) {
            RibbonShape()
                .fill(highlight.color.tint)
                .frame(width: 13, height: 32)
                .shadow(color: .black.opacity(0.45), radius: 1, x: 1, y: 2)
                .offset(x: -2, y: -1)
                .accessibilityLabel("\(highlight.color.label) highlight")
        }
        .overlay(alignment: .bottom) {
            Rectangle().fill(palette.line.color).frame(height: 0.5)
        }
        .alert(
            highlight.note?.nilIfBlank == nil ? "Add a note" : "Edit note",
            isPresented: $editingNote
        ) {
            TextField("Note", text: $noteDraft, axis: .vertical)
            Button("Save") {
                Task {
                    await UserDataService.setHighlightNote(highlight, note: noteDraft.nilIfBlank)
                    onChange()
                }
            }
            Button("Cancel", role: .cancel) {}
        }
    }

    private var actions: some View {
        Menu {
            if Self.quotable(highlight) != nil {
                Button {
                    onQuote()
                } label: {
                    Label("Make a quote card", systemImage: "quote.bubble")
                }
            }
            if opensInBook {
                Button {
                    onOpenInBook()
                } label: {
                    Label("Open in book", systemImage: "book")
                }
            }
            Button {
                noteDraft = highlight.note ?? ""
                editingNote = true
            } label: {
                Label(
                    highlight.note?.nilIfBlank == nil ? "Add a note" : "Edit note",
                    systemImage: "square.and.pencil"
                )
            }
            if let audienceOptions {
                AudienceMenu(options: audienceOptions, current: highlight.audienceTarget, onPick: onAudience)
            }
            Menu {
                ForEach(HighlightColor.allCases, id: \.self) { color in
                    Button {
                        Haptics.select()
                        Task {
                            await UserDataService.setHighlightColor(highlight, color: color)
                            onChange()
                        }
                    } label: {
                        if color == highlight.color {
                            Label(color.label, systemImage: "checkmark")
                        } else {
                            Text(color.label)
                        }
                    }
                }
            } label: {
                Label("Color", systemImage: "paintpalette")
            }
            Divider()
            Button(role: .destructive) {
                Task {
                    await UserDataService.deleteHighlight(highlight)
                    onChange()
                }
            } label: {
                Label("Delete", systemImage: "trash")
            }
        } label: {
            Image(systemName: "ellipsis")
                .font(.system(size: 17, weight: .semibold))
                .foregroundStyle(palette.ink1Color)
                .frame(width: 44, height: 44)
                .contentShape(Rectangle())
        }
        .padding(.trailing, -42)
        .accessibilityLabel("Highlight actions")
    }
}
