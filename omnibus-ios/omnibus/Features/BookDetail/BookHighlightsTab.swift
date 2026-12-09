//  BookHighlightsTab.swift
//  The Highlights tab: a map of the book above its kept lines, grouped into the chapters they sit in,
//  each with its color hung off it as a ribbon, and searchable by passage and note. The rules live in
//  `BookMap`, `HighlightList` and `HighlightsBrowse`; this draws what they decide.

import SwiftUI

struct BookHighlightsTab: View {
    let book: Book
    let model: BookDetailModel
    var onQuote: (Highlight) -> Void
    var onOpenInBook: (Highlight) -> Void
    /// How far above a row a jump has to aim, for the row to land below the pinned tabs rather than under them.
    var jumpClearance: CGFloat = 0

    @Environment(\.palette) private var palette
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// Held from the first draw of the map, so the open rule is taken once.
    @State private var browse: HighlightsBrowse?
    /// Whether the search field has taken the heading's place.
    @State private var searchOpen = false
    @FocusState private var searchFocused: Bool

    private var structure: HighlightsStructure {
        BookMapRules.tabStructure(
            hasText: book.hasEbook, hasEpub: book.hasEpub, chapters: model.chapters,
            chaptersAnswer: model.chaptersAnswer, list: model.chapterList,
            listAnswer: model.chapterListAnswer, progress: model.progressAnswer
        )
    }

    var body: some View {
        ScrollViewReader { proxy in
            VStack(alignment: .leading, spacing: 0) {
                content(proxy)
            }
        }
        // The table of contents is read when the tab first opens, and only for a book with text.
        .task {
            guard book.hasEbook else { return }
            await model.loadChapterList(uuid: book.uuid)
        }
    }

    private var heading: some View {
        SectionHeading(title: "Highlights", count: model.highlights.count)
    }

    @ViewBuilder
    private func content(_ proxy: ScrollViewProxy) -> some View {
        if model.highlights.isEmpty {
            heading
            Text("Highlight while you read to keep passages here.")
                .font(.ui(16))
                .foregroundStyle(palette.ink1Color)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 8)
        } else {
            let state = structure
            switch state {
            case .waiting:
                heading
                HStack(spacing: 10) {
                    ProgressView().controlSize(.small).tint(palette.ink1Color)
                    Text("Placing your highlights")
                        .font(.ui(15))
                        .foregroundStyle(palette.ink1Color)
                }
                .padding(.top, 12)
            case .failed:
                heading
                Text("The chapters couldn\u{2019}t load.")
                    .font(.ui(15))
                    .foregroundStyle(palette.ink1Color)
                    .padding(.top, 8)
                bookOrderList(state)
            case .unmapped:
                heading
                bookOrderList(state)
            case .ready(let built):
                ready(built, proxy)
            }
        }
    }

    // MARK: - Without a map

    private func bookOrderList(_ state: HighlightsStructure) -> some View {
        let chapters = state.footerChapters(alignment: model.chapters)
        // Lazy: a heavily-annotated book's list has no upper bound.
        return LazyVStack(alignment: .leading, spacing: 0) {
            ForEach(
                HighlightList.sorted(model.highlights, by: .book, index: model.highlightIndex)
            ) { highlight in
                keptLine(highlight, chapters: chapters)
            }
        }
    }

    // MARK: - With a map

    @ViewBuilder
    private func ready(_ built: BookStructure, _ proxy: ScrollViewProxy) -> some View {
        let index = model.highlightIndex
        let mark = readerMark(built)
        let current = browse ?? HighlightsBrowse(
            map: BookMapRules.build(model.highlights, structure: built, index: index),
            readingColumn: mark?.column
        )
        // The filters narrow the list before the map is built, so the map, rows and counts all follow them.
        let listed = HighlightList.filtered(model.highlights, by: current.filter, index: index)
        let map = BookMapRules.build(listed, structure: built, index: index)
        // A search is read as rows, whichever view the reader left off in.
        let asRows = searchOpen || current.view == .chapters
        let chapters = HighlightsStructure.ready(built).footerChapters(alignment: model.chapters)

        header(current)

        if searchOpen {
            PillSwitch(
                options: HighlightScope.allCases, selection: current.filter.scope,
                label: { $0.label }, stretches: true
            ) { scope in
                update(current) { $0.filter.scope = scope }
            }
            .padding(.top, 10)
        }

        BookMapView(
            map: map, mark: mark,
            summary: current.isSearching && !listed.isEmpty ? HighlightList.searchSummary(map) : nil,
            searching: current.isSearching, jumps: !searchOpen
        ) { column in
            jump(to: column, in: map, current: current, proxy: proxy)
        }
        .padding(.top, 12)
        .onAppear { if browse == nil { browse = current } }

        ColorChips(selection: current.filter.color) { color in
            update(current) { $0.filter.color = color }
        }
        .padding(.top, 8)

        if !searchOpen {
            HStack(spacing: 12) {
                PillSwitch(
                    options: HighlightsView.allCases, selection: current.view, label: { $0.label }
                ) { view in
                    update(current) { $0.view = view }
                }
                Spacer(minLength: 0)
                if current.view == .all {
                    SortMenu(selection: current.sort) { sort in
                        update(current) { $0.sort = sort }
                    }
                }
            }
            .padding(.top, 8)
        }

        if current.isSearching && listed.isEmpty {
            noMatches(current)
        } else if let color = current.filter.color, listed.isEmpty {
            noneOfColor(color, current)
        } else if asRows {
            ChapterRowsView(
                map: map, readingColumn: mark?.column, browse: current, jumpClearance: jumpClearance,
                onToggle: { key in update(current) { $0.toggle(key) } },
                onFold: { update(current) { $0.toggleFold() } },
                card: { highlight in
                    keptLine(
                        highlight, chapters: chapters,
                        marking: current.isSearching ? current.filter.query : nil
                    )
                }
            )
            .padding(.top, 8)
        } else {
            // Lazy: a heavily-annotated book's list has no upper bound.
            LazyVStack(alignment: .leading, spacing: 0) {
                ForEach(HighlightList.sorted(listed, by: current.sort, index: index)) { highlight in
                    keptLine(highlight, chapters: chapters)
                        .jumpAnchor(JumpTarget.highlight(highlight.id), clearance: jumpClearance)
                }
            }
            .padding(.top, 8)
        }
    }

    /// The marker is drawn from the percent the stage states, so the two agree.
    private func readerMark(_ built: BookStructure) -> ReaderMark? {
        BookMapRules.readerMark(
            built,
            percent: model.fraction.map { $0 * 100 },
            readingCFI: BookMapRules.readingCFI(
                listening: model.fractionIsAudio, cfi: model.epubProgress?.epubCFI,
                derived: model.epubProgress?.derivedEpubCFI
            )
        )
    }

    /// Applies `edit` to the browse state, animated unless the reader prefers reduced motion (or is typing).
    private func update(
        _ current: HighlightsBrowse, animated: Bool = true, _ edit: (inout HighlightsBrowse) -> Void
    ) {
        var next = browse ?? current
        edit(&next)
        withAnimation(animated && !reduceMotion ? Motion.settle : nil) { browse = next }
    }

    private func jump(
        to column: Int, in map: BookMap, current: HighlightsBrowse, proxy: ScrollViewProxy
    ) {
        var target: JumpTarget?
        update(current) { target = $0.jump(to: column, in: map) }
        guard let target else { return }
        // The row is only there to scroll to once the open state has been drawn.
        Task { @MainActor in
            try? await Task.sleep(for: .milliseconds(60))
            if case .highlight(let id) = target {
                // A lazy list knows its rows by their own ids until they are drawn: land on the row,
                // then settle it below the pinned tabs.
                proxy.scrollTo(id, anchor: .top)
                try? await Task.sleep(for: .milliseconds(60))
            }
            withAnimation(reduceMotion ? nil : Motion.settle) {
                proxy.scrollTo(target, anchor: .top)
            }
        }
    }

    /// A card, naming its chapter from `chapters`: the map's own when there is one.
    private func keptLine(
        _ highlight: Highlight, chapters: [AlignmentEbookChapter], marking: String? = nil
    ) -> some View {
        KeptLineRow(
            highlight: highlight,
            chapter: ChapterLocator.label(chapters: chapters, cfi: highlight.epubCFIRange),
            opensInBook: DetailRead.opensInBook(
                hasEpub: book.hasEpub, anchor: highlight.epubCFIRange
            ),
            onQuote: { onQuote(highlight) },
            onOpenInBook: { onOpenInBook(highlight) },
            onChange: { Task { await model.load(uuid: book.uuid) } },
            marking: marking
        )
    }

    // MARK: - Search

    /// The heading with the way into search, or the field that has taken its place.
    @ViewBuilder
    private func header(_ current: HighlightsBrowse) -> some View {
        if searchOpen {
            HStack(spacing: 12) {
                searchField(current)
                Button("Cancel") {
                    searchFocused = false
                    update(current, animated: false) { $0.clearSearch() }
                    searchOpen = false
                }
                .font(.ui(16))
                .foregroundStyle(palette.bookText)
                .frame(minHeight: 44)
            }
        } else {
            HStack(alignment: .center, spacing: 12) {
                heading
                Spacer(minLength: 0)
                Button {
                    Haptics.tap()
                    searchOpen = true
                } label: {
                    Image(systemName: "magnifyingglass")
                        .font(.system(size: 16, weight: .semibold))
                        .foregroundStyle(palette.ink0Color)
                        .frame(width: 44, height: 44)
                        .background(Circle().fill(palette.bg2Color))
                        .contentShape(Circle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Search highlights")
            }
        }
    }

    private func searchField(_ current: HighlightsBrowse) -> some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass")
                .font(.system(size: 15, weight: .medium))
                .foregroundStyle(palette.ink2Color)
            TextField("Search highlights", text: queryBinding(current))
                .font(.ui(16))
                .foregroundStyle(palette.ink0Color)
                .focused($searchFocused)
                .submitLabel(.search)
                .onSubmit { searchFocused = false }
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
            if !current.filter.query.isEmpty {
                Button {
                    update(current, animated: false) { $0.clearSearch() }
                } label: {
                    Image(systemName: "xmark.circle.fill")
                        .font(.system(size: 17))
                        .foregroundStyle(palette.ink2Color)
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel("Clear search")
            }
        }
        .padding(.horizontal, 14)
        .frame(height: 44)
        .background(Capsule().fill(palette.bg2Color))
        .onAppear { searchFocused = true }
    }

    /// The field's text, which clears the search outright once it is emptied: the rows return to how the
    /// tab opened them.
    private func queryBinding(_ current: HighlightsBrowse) -> Binding<String> {
        Binding(
            get: { (browse ?? current).filter.query },
            set: { text in
                update(current, animated: false) { next in
                    let wasSearching = next.isSearching
                    next.filter.query = text
                    if wasSearching && text.nilIfBlank == nil { next.clearSearch() }
                }
            }
        )
    }

    /// A colour with no highlights in the book, in either view, and the way back to all of them.
    private func noneOfColor(_ color: HighlightColor, _ current: HighlightsBrowse) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("No \(color.label.lowercased()) highlights.")
                .font(.ui(16))
                .foregroundStyle(palette.ink1Color)
                .fixedSize(horizontal: false, vertical: true)
            Button("Show all colors") {
                update(current) { $0.filter.color = nil }
            }
            .font(.ui(16, weight: .semibold))
            .foregroundStyle(palette.bookText)
            .frame(minHeight: 44)
        }
        .padding(.top, 16)
    }

    private func noMatches(_ current: HighlightsBrowse) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("No highlights match \u{201C}\(current.filter.query.nilIfBlank ?? "")\u{201D}.")
                .font(.ui(16))
                .foregroundStyle(palette.ink1Color)
                .fixedSize(horizontal: false, vertical: true)
            Button("Clear") {
                update(current, animated: false) { $0.clearSearch() }
            }
            .font(.ui(16, weight: .semibold))
            .foregroundStyle(palette.bookText)
            .frame(minHeight: 44)
        }
        .padding(.top, 16)
    }
}

/// All and the five colours, one tap each. The colours are named only here: the map has no legend.
private struct ColorChips: View {
    /// `nil` is All.
    let selection: HighlightColor?
    var onSelect: (HighlightColor?) -> Void

    @Environment(\.palette) private var palette

    var body: some View {
        HStack(spacing: 0) {
            Button {
                Haptics.select()
                onSelect(nil)
            } label: {
                Text("All")
                    .font(.ui(15, weight: .semibold))
                    .foregroundStyle(palette.ink0Color)
                    .padding(.horizontal, 18)
                    .frame(height: 36)
                    .background(
                        Capsule().fill(selection == nil ? palette.bg3Color : Color.clear)
                    )
                    .frame(minHeight: 44)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.plain)
            .accessibilityLabel("All colors")
            .accessibilityAddTraits(selection == nil ? .isSelected : [])

            ForEach(HighlightColor.allCases, id: \.self) { color in
                Spacer(minLength: 0)
                Button {
                    Haptics.select()
                    onSelect(color)
                } label: {
                    HighlightSwatch(color: color, ring: selection == color ? palette.ink0Color : nil)
                        .frame(width: 44, height: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityLabel(color.label)
                .accessibilityAddTraits(selection == color ? .isSelected : [])
            }
        }
    }
}

/// A pill of options with the chosen one raised: By chapter or All, and where a search looks.
private struct PillSwitch<Option: Hashable>: View {
    let options: [Option]
    let selection: Option
    let label: (Option) -> String
    /// Whether the pill fills the width, its options sharing it equally.
    var stretches = false
    var onSelect: (Option) -> Void

    @Environment(\.palette) private var palette

    var body: some View {
        HStack(spacing: 4) {
            ForEach(options, id: \.self) { option in
                Button {
                    Haptics.select()
                    onSelect(option)
                } label: {
                    Text(label(option))
                        .font(.ui(15, weight: selection == option ? .semibold : .medium))
                        .foregroundStyle(selection == option ? palette.ink0Color : palette.ink2Color)
                        .padding(.horizontal, 18)
                        .frame(maxWidth: stretches ? .infinity : nil)
                        .frame(height: 36)
                        .background(
                            Capsule().fill(selection == option ? palette.bg3Color : Color.clear)
                        )
                        .frame(minHeight: 44)
                        .contentShape(Rectangle())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(selection == option ? .isSelected : [])
            }
        }
        .padding(.horizontal, 4)
        .background(Capsule().fill(palette.bg2Color))
    }
}

/// The sort, named for the one in force with no heading restating it, over a menu of the five.
private struct SortMenu: View {
    let selection: HighlightSort
    var onSelect: (HighlightSort) -> Void

    var body: some View {
        Menu {
            Picker("Sort", selection: Binding(
                get: { selection },
                set: { sort in
                    Haptics.select()
                    onSelect(sort)
                }
            )) {
                ForEach(HighlightSort.allCases, id: \.self) { Text($0.label).tag($0) }
            }
        } label: {
            MenuPillLabel(title: selection.label)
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
    /// A search whose matches are marked in the passage and the note.
    var marking: String? = nil

    @Environment(\.palette) private var palette
    @State private var editingNote = false
    @State private var noteDraft = ""

    /// The passage a card can be made from, or `nil` when the row carries
    /// none — Kobo-origin rows can arrive without text, and a card of nothing
    /// is not worth a sheet.
    static func quotable(_ highlight: Highlight) -> String? {
        highlight.text?.nilIfBlank
    }

    /// Where the footer places it: its chapter when known, then the day.
    static func footer(
        chapter: String?, createdAt: Int64, now: Date = Date()
    ) -> String {
        [chapter, DetailFormat.shortDay(unix: createdAt, now: now)]
            .compactMap { $0 }
            .joined(separator: " · ")
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if let text = highlight.text?.nilIfBlank {
                passage(text)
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
                JournalBody(md: note, face: .interface, marking: marking)
                    .padding(.top, 8)
            }

            HStack(spacing: Spacing.md) {
                Text(Self.footer(chapter: chapter, createdAt: highlight.createdAt))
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

    private func passage(_ text: String) -> Text {
        guard let marking else { return Text(text) }
        return Text(JournalMarkdown.marking(AttributedString(text), query: marking))
    }

    private var actions: some View {
        Menu {
            if let text = Self.quotable(highlight) {
                Button {
                    onQuote()
                } label: {
                    Label("Make a quote card", systemImage: "quote.bubble")
                }
                Button {
                    Haptics.select()
                    UIPasteboard.general.string = text
                } label: {
                    Label("Copy", systemImage: "doc.on.doc")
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
