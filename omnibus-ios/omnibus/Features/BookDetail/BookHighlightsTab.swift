//  BookHighlightsTab.swift
//  The Highlights tab: a map of the book above its kept lines, grouped into the chapters they sit in,
//  each with its color hung off it as a ribbon. The rules live in `BookMap`, `HighlightList` and
//  `HighlightsBrowse`; this draws what they decide.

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

    /// What the tab can say about the book's structure yet.
    private enum Structure {
        case waiting
        case failed
        /// A book with no text, or only one document: no map, a plain list.
        case unmapped
        case ready(BookStructure)
    }

    private var structure: Structure {
        guard book.hasEbook else { return .unmapped }
        if model.chaptersAnswer == .waiting || model.chapterListAnswer == .waiting { return .waiting }
        if model.chaptersAnswer == .failed || model.chapterListAnswer == .failed { return .failed }
        guard let list = model.chapterList,
              let built = BookMapRules.structure(
                  toc: model.chapters, list: list, hasEpub: book.hasEpub
              )
        else { return .unmapped }
        return .ready(built)
    }

    var body: some View {
        ScrollViewReader { proxy in
            VStack(alignment: .leading, spacing: 0) {
                SectionHeading(title: "Highlights", count: model.highlights.count)
                content(proxy)
            }
        }
    }

    @ViewBuilder
    private func content(_ proxy: ScrollViewProxy) -> some View {
        if model.highlights.isEmpty {
            Text("Highlight while you read to keep passages here.")
                .font(.ui(16))
                .foregroundStyle(palette.ink1Color)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 8)
        } else {
            switch structure {
            case .waiting:
                HStack(spacing: 10) {
                    ProgressView().controlSize(.small).tint(palette.ink1Color)
                    Text("Placing your highlights")
                        .font(.ui(15))
                        .foregroundStyle(palette.ink1Color)
                }
                .padding(.top, 12)
            case .failed:
                Text("The chapters couldn\u{2019}t load.")
                    .font(.ui(15))
                    .foregroundStyle(palette.ink1Color)
                    .padding(.top, 8)
                bookOrderList
            case .unmapped:
                bookOrderList
            case .ready(let built):
                ready(built, proxy)
            }
        }
    }

    // MARK: - Without a map

    private var bookOrderList: some View {
        // Lazy: a heavily-annotated book's list has no upper bound.
        LazyVStack(alignment: .leading, spacing: 0) {
            ForEach(HighlightList.sorted(model.highlights, by: .book)) { highlight in
                keptLine(highlight)
            }
        }
    }

    // MARK: - With a map

    @ViewBuilder
    private func ready(_ built: BookStructure, _ proxy: ScrollViewProxy) -> some View {
        let everything = BookMapRules.build(model.highlights, structure: built)
        let mark = readerMark(built)
        let current = browse ?? HighlightsBrowse(map: everything, readingColumn: mark?.column)
        // The colour narrows the list before the map is built, so the map, rows and counts all follow it.
        let listed = HighlightList.filtered(model.highlights, by: current.filter)
        let map = current.filter == HighlightFilter()
            ? everything : BookMapRules.build(listed, structure: built)

        BookMapView(map: map, mark: mark) { column in
            jump(to: column, in: map, current: current, proxy: proxy)
        }
        .padding(.top, 12)
        .onAppear { if browse == nil { browse = current } }

        ColorChips(selection: current.filter.color) { color in
            update(current) { $0.filter.color = color }
        }
        .padding(.top, 8)

        HStack(spacing: 12) {
            ViewSwitch(selection: current.view) { view in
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

        switch current.view {
        case .chapters:
            ChapterRowsView(
                map: map, rows: current.rows(in: map), readingColumn: mark?.column, browse: current,
                jumpClearance: jumpClearance,
                onToggle: { key in update(current) { $0.toggle(key) } },
                onFold: { update(current) { $0.toggleFold() } },
                card: { highlight in keptLine(highlight) }
            )
            .padding(.top, 8)
        case .all:
            // Lazy: a heavily-annotated book's list has no upper bound.
            LazyVStack(alignment: .leading, spacing: 0) {
                ForEach(HighlightList.sorted(listed, by: current.sort)) { highlight in
                    keptLine(highlight)
                        .background(alignment: .top) {
                            Color.clear
                                .frame(height: jumpClearance)
                                .alignmentGuide(.top) { $0[.bottom] }
                                .id(JumpTarget.highlight(highlight.id))
                        }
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
            readingCFI: model.fractionIsAudio
                ? nil : (model.epubProgress?.epubCFI ?? model.epubProgress?.derivedEpubCFI)
        )
    }

    private func update(_ current: HighlightsBrowse, _ edit: (inout HighlightsBrowse) -> Void) {
        var next = browse ?? current
        withAnimation(reduceMotion ? nil : Motion.settle) {
            edit(&next)
            browse = next
        }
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

    private func keptLine(_ highlight: Highlight) -> some View {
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
            onChange: { Task { await model.load(uuid: book.uuid) } }
        )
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
                    Circle()
                        .fill(color.tint)
                        .frame(width: 26, height: 26)
                        .overlay(
                            Circle()
                                .strokeBorder(palette.ink0Color, lineWidth: selection == color ? 2 : 0)
                                .padding(-4)
                        )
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

/// By chapter or All, as a pill with the chosen side raised.
private struct ViewSwitch: View {
    let selection: HighlightsView
    var onSelect: (HighlightsView) -> Void

    @Environment(\.palette) private var palette

    var body: some View {
        HStack(spacing: 4) {
            ForEach(HighlightsView.allCases, id: \.self) { option in
                Button {
                    Haptics.select()
                    onSelect(option)
                } label: {
                    Text(option.label)
                        .font(.ui(15, weight: selection == option ? .semibold : .medium))
                        .foregroundStyle(selection == option ? palette.ink0Color : palette.ink2Color)
                        .padding(.horizontal, 18)
                        .frame(height: 36)
                        .background(
                            Capsule().fill(selection == option ? palette.bg3Color : Color.clear)
                        )
                        .contentShape(Capsule())
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(selection == option ? .isSelected : [])
            }
        }
        .padding(4)
        .background(Capsule().fill(palette.bg2Color))
    }
}

/// The sort, named for the one in force with no heading restating it, over a menu of the five.
private struct SortMenu: View {
    let selection: HighlightSort
    var onSelect: (HighlightSort) -> Void

    @Environment(\.palette) private var palette

    var body: some View {
        Menu {
            ForEach(HighlightSort.allCases, id: \.self) { sort in
                Button {
                    Haptics.select()
                    onSelect(sort)
                } label: {
                    if sort == selection {
                        Label(sort.label, systemImage: "checkmark")
                    } else {
                        Text(sort.label)
                    }
                }
            }
        } label: {
            HStack(spacing: 4) {
                Text(selection.label)
                Image(systemName: "chevron.up.chevron.down")
                    .font(.system(size: 11, weight: .semibold))
            }
            .font(.ui(15, weight: .medium))
            .foregroundStyle(palette.bookText)
            .frame(minHeight: 44)
            .contentShape(Rectangle())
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
