//  BookHighlightsTab.swift
//  The book page's Highlights tab: the Book Map over the reader's own highlights, with the notes other
//  readers shared that the reader has read past listed in their chapters, and how many are still ahead
//  counted once at the foot. Outside the quiet state — no club, nothing shared, no note from anyone —
//  each highlight says who can see it and its menu changes that, and select mode shares, recolours or
//  deletes several at once. The map, rows and search are `HighlightsBrowser`'s; this supplies the lists.

import SwiftUI

struct BookHighlightsTab: View {
    let book: Book
    let model: BookDetailModel
    var onQuote: (Highlight) -> Void
    var onOpenInBook: (Highlight) -> Void
    /// How far above a row a jump has to aim, for the row to land below the pinned tabs rather than under them.
    var jumpClearance: CGFloat = 0

    @Environment(\.palette) private var palette
    @State private var selection: HighlightSelection?
    @State private var writeError: String?
    @State private var confirmingDelete = false
    /// Audiences chosen but not yet read back, so an open menu ticks as you go.
    @State private var audienceDrafts: [Int64: SetAudience] = [:]
    /// The last audience change sent, so the next waits for it.
    @State private var audienceWrite: Task<Void, Never>?

    private var myClubs: MyClubs { .shared }
    private var connectivity: Connectivity { .shared }

    private var structure: HighlightsStructure {
        BookMapRules.tabStructure(
            hasText: book.hasEbook, hasEpub: book.hasEpub, chapters: model.chapters,
            chaptersAnswer: model.chaptersAnswer, list: model.chapterList,
            listAnswer: model.chapterListAnswer, progress: model.progressAnswer
        )
    }

    /// Others' notes: EPUB-only, and nothing until the shared-notes read answers.
    private var shared: SharedNoteIndex {
        book.hasEpub ? model.sharedNoteIndex : .none
    }

    private var quiet: Bool {
        NoteAudienceChoice.isQuiet(
            clubs: myClubs.clubs, highlights: model.highlights,
            shared: book.hasEpub ? model.sharedNotes : nil
        )
    }

    /// Sharing asks the server, and only an EPUB's highlights can be shared.
    private var canShare: Bool {
        !quiet && book.hasEpub && connectivity.isOnline
    }

    private var items: BookMapItems {
        BookMapItems(
            counted: model.highlights, beside: shared.items,
            index: shared.isEmpty ? model.highlightIndex : model.highlightIndex.merging(shared.index),
            shared: shared
        )
    }

    var body: some View {
        HighlightsBrowser(
            words: .highlights, structure: structure, chapters: model.chapters, mark: readerMark,
            items: items,
            notice: model.highlights.isEmpty ? "Highlight while you read to keep passages here." : nil,
            lockedLine: quiet ? nil : NoteAudienceChoice.clubNotesAhead(model.sharedNotes?.lockedCount ?? 0),
            jumpClearance: jumpClearance, offersUnshared: !quiet, selection: $selection,
            actions: { selectButton },
            selectHeader: { shown in selectHeader(shown) },
            card: { highlight, context in card(highlight, context) }
        )
        // The table of contents is read when the tab first opens, and only for a book with text.
        .task {
            guard book.hasEbook else { return }
            await model.loadChapterList(uuid: book.uuid)
        }
        .task { await myClubs.refresh() }
        .alert(
            "Couldn\u{2019}t change who can see it",
            isPresented: Binding(get: { writeError != nil }, set: { if !$0 { writeError = nil } })
        ) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(writeError ?? "")
        }
    }

    /// The marker is drawn from the percent the stage states, so the two agree.
    private var readerMark: ReaderMark? {
        guard case .ready(let built) = structure else { return nil }
        return BookMapRules.readerMark(
            built,
            percent: model.fraction.map { $0 * 100 },
            readingCFI: BookMapRules.readingCFI(
                listening: model.fractionIsAudio, cfi: model.epubProgress?.epubCFI,
                derived: model.epubProgress?.derivedEpubCFI
            )
        )
    }

    // MARK: - Cards

    @ViewBuilder
    private func card(_ highlight: Highlight, _ context: CardContext) -> some View {
        if let note = shared.note(highlight) {
            KeptLineRow(
                highlight: highlight, chapter: context.chapter, onQuote: { onQuote(highlight) },
                marking: context.marking, byline: .of(note.author), isOwn: false,
                audienceTag: NoteAudienceChoice.audienceWord(note)
            )
        } else {
            let shown = drafted(highlight)
            KeptLineRow(
                highlight: shown, chapter: context.chapter,
                opensInBook: DetailRead.opensInBook(hasEpub: book.hasEpub, anchor: highlight.epubCFIRange),
                onQuote: { onQuote(highlight) },
                onOpenInBook: { onOpenInBook(highlight) },
                onChange: { Task { await model.load(uuid: book.uuid) } },
                marking: context.marking,
                audienceTag: quiet ? nil : NoteAudienceChoice.fullLabel(
                    shown.audienceTarget, known: shown.audienceClubs, clubs: myClubs.clubs, showing: 2
                ),
                audienceOptions: canShare && !AnnotationID.isPending(highlight.id)
                    ? NoteAudienceChoice.options(
                        reading: book.uuid, in: myClubs.clubs, keeping: shown.audienceClubs
                    )
                    : nil,
                onAudience: { target in setAudience([highlight], to: target) },
                tick: context.tick
            )
        }
    }

    // MARK: - Select mode

    @ViewBuilder
    private var selectButton: some View {
        if !model.highlights.isEmpty {
            Button("Select") {
                Haptics.tap()
                selection = HighlightSelection()
            }
            .font(.ui(16, weight: .semibold))
            .foregroundStyle(palette.bookText)
            .frame(minHeight: 44)
            .accessibilityIdentifier("highlights-select")
        }
    }

    /// "3 selected" and Done, then what can be done with them.
    private func selectHeader(_ shown: [Highlight]) -> some View {
        let picked = selection?.picked(from: shown) ?? []
        return VStack(alignment: .leading, spacing: 4) {
            HStack(alignment: .center, spacing: 12) {
                Text(HighlightSelection.barLine(picked.count))
                    .font(.display(26, weight: .semibold))
                    .foregroundStyle(palette.ink0Color)
                    .accessibilityAddTraits(.isHeader)
                    .accessibilityIdentifier("highlights-selected-count")
                Spacer(minLength: 0)
                Button("Done") {
                    Haptics.tap()
                    selection = nil
                }
                .font(.ui(16, weight: .semibold))
                .foregroundStyle(palette.bookText)
                .frame(minHeight: 44)
                .accessibilityIdentifier("highlights-select-done")
            }
            HStack(spacing: 8) {
                if canShare { shareMenu(picked) }
                recolourMenu(picked)
                Button {
                    confirmingDelete = true
                } label: {
                    BarActionLabel(title: "Delete", systemImage: "trash", destructive: true)
                }
                .buttonStyle(.plain)
                .accessibilityIdentifier("highlights-delete-selected")
                .confirmationDialog(
                    picked.count == 1 ? "Delete this highlight?" : "Delete \(picked.count) highlights?",
                    isPresented: $confirmingDelete, titleVisibility: .visible
                ) {
                    Button("Delete", role: .destructive) { Task { await delete(picked) } }
                }
            }
            .disabled(picked.isEmpty)
            .opacity(picked.isEmpty ? 0.45 : 1)
        }
    }

    /// Ticks what every picked highlight shares, or nothing when they differ; each tick
    /// applies to them all. Clubs keep the menu open; Only me and Everyone finish the selection.
    private func shareMenu(_ picked: [Highlight]) -> some View {
        let shown = picked.map(drafted)
        let audiences = Set(shown.map(\.audienceTarget))
        let kept = shown.flatMap(\.audienceClubs).reduce(into: [NoteClub]()) { list, club in
            if !list.contains(where: { $0.id == club.id }) { list.append(club) }
        }
        return Menu {
            AudienceMenuItems(
                options: NoteAudienceChoice.options(reading: book.uuid, in: myClubs.clubs, keeping: kept),
                current: audiences.count == 1 ? audiences.first : nil
            ) { target in
                setAudience(picked, to: target, finishing: target.audience != .club)
            }
        } label: {
            BarActionLabel(title: "Share", systemImage: "person.2")
        }
        .accessibilityIdentifier("highlights-share-selected")
    }

    private func recolourMenu(_ picked: [Highlight]) -> some View {
        Menu {
            ForEach(HighlightColor.allCases, id: \.self) { color in
                Button(color.label) { Task { await recolour(picked, to: color) } }
            }
        } label: {
            BarActionLabel(title: "Color", systemImage: "paintpalette")
        }
        .accessibilityIdentifier("highlights-recolour-selected")
    }

    // MARK: - Writes

    /// A highlight as last chosen, before the server's answer is read back.
    private func drafted(_ highlight: Highlight) -> Highlight {
        guard let draft = audienceDrafts[highlight.id] else { return highlight }
        var shown = highlight
        shown.setAudience(draft, clubs: myClubs.clubs)
        return shown
    }

    /// One request for every highlight, all or nothing: a refusal leaves them ticked and says why.
    /// Shown at once; the writes run one after another so quick ticks land in order, and the
    /// list is read back once the last has answered. `finishing` leaves select mode on success.
    private func setAudience(_ highlights: [Highlight], to target: SetAudience, finishing: Bool = false) {
        let changing = highlights.filter { drafted($0).audienceTarget != target }
        guard !changing.isEmpty else { return }
        for highlight in changing { audienceDrafts[highlight.id] = target }
        let previous = audienceWrite
        let write = Task {
            await previous?.value
            do {
                if changing.count == 1, let one = changing.first {
                    try await UserDataService.setHighlightAudience(one, to: target)
                } else {
                    try await UserDataService.setHighlightsAudience(changing, to: target)
                }
                Haptics.success()
                if finishing, selection != nil { selection = nil }
            } catch {
                writeError = ClubFailure(error).message
            }
        }
        audienceWrite = write
        Task {
            await write.value
            guard audienceWrite == write else { return }
            await model.load(uuid: book.uuid)
            audienceDrafts = [:]
        }
    }

    /// Queued one by one, as any highlight edit is: each lands now, or once the connection is back.
    private func recolour(_ highlights: [Highlight], to color: HighlightColor) async {
        for highlight in highlights where highlight.color != color {
            await UserDataService.setHighlightColor(highlight, color: color)
        }
        Haptics.success()
        await model.load(uuid: book.uuid)
    }

    private func delete(_ highlights: [Highlight]) async {
        for highlight in highlights {
            await UserDataService.deleteHighlight(highlight)
        }
        Haptics.success()
        selection = HighlightSelection()
        await model.load(uuid: book.uuid)
    }
}

/// One of the select bar's actions: a word and its symbol on a pill.
private struct BarActionLabel: View {
    let title: String
    let systemImage: String
    var destructive = false

    @Environment(\.palette) private var palette

    var body: some View {
        Label(title, systemImage: systemImage)
            .font(.ui(15, weight: .semibold))
            .foregroundStyle(destructive ? palette.badColor : palette.ink0Color)
            .padding(.horizontal, 14)
            .frame(height: 36)
            .background(Capsule().fill(palette.bg2Color))
            .frame(minHeight: 44)
            .contentShape(Rectangle())
    }
}
