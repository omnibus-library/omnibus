//  HighlightsBrowser.swift
//  A Book Map tab's body, shared by the book page's Highlights and a club's Notes: a map of the book
//  above its kept lines, grouped into the chapters they sit in, searchable by passage and note, with a
//  count of the notes still ahead at the foot. What a tab lists comes in as `BookMapItems` and each
//  card is the tab's own; the rules live in `BookMap`, `HighlightList` and `HighlightsBrowse`, and this
//  draws what they decide. Where a tab offers select mode, its ticks follow `HighlightSelection`.

import SwiftUI

/// What a Book Map tab lists.
struct BookMapItems {
    /// What the tab counts: the map's marks, the rows' counts, the open rule and the All view.
    var counted: [Highlight]
    /// Other readers' notes listed in their chapters and searches beside `counted`, never counted.
    var beside: [Highlight] = []
    /// What the sorts and the search read off both lists.
    var index: HighlightIndex
    /// Who wrote the notes that are not the reader's own, wherever they are listed.
    var shared: SharedNoteIndex = .none
}

/// The words a tab says about what it lists.
struct BookMapWords {
    var title: String
    /// What the tab lists, singular.
    var noun: String
    /// While the map waits for the book's structure.
    var placing: String
    var search: String
    /// Leads the tab's accessibility identifiers.
    var idPrefix: String

    static let highlights = BookMapWords(
        title: "Highlights", noun: "highlight", placing: "Placing your highlights",
        search: "Search highlights", idPrefix: "highlights"
    )
    static let clubNotes = BookMapWords(
        title: "Notes", noun: "note", placing: "Placing the notes", search: "Search notes",
        idPrefix: "club-notes"
    )
}

/// What a card is told about how it is drawn.
struct CardContext {
    /// Its chapter's name, from the map's own chapters when there is one.
    let chapter: String?
    /// The search to mark in it.
    let marking: String?
    /// Ticked or not, in select mode; `nil` outside it.
    let tick: Bool?
}

struct HighlightsBrowser<Actions: View, SelectHeader: View, Card: View>: View {
    var words = BookMapWords.highlights
    let structure: HighlightsStructure
    /// The book's table of contents, which names a card's chapter before there is a map.
    var chapters: [AlignmentEbookChapter] = []
    let mark: ReaderMark?
    let items: BookMapItems
    /// A line under the heading, such as the empty tab's.
    var notice: String?
    /// "13 club notes ahead": once, after the last chapter or at the foot of the list.
    var lockedLine: String?
    /// How far above a row a jump has to aim, for the row to land below the pinned tabs rather than under them.
    var jumpClearance: CGFloat = 0
    /// Whether select mode offers "Not shared yet".
    var offersUnshared = false
    /// The ticks while selecting; `nil` outside select mode.
    @Binding var selection: HighlightSelection?
    /// The tab's own buttons, in the heading before search.
    @ViewBuilder var actions: () -> Actions
    /// What stands for the heading in select mode, given the highlights its writes may act on.
    @ViewBuilder var selectHeader: ([Highlight]) -> SelectHeader
    @ViewBuilder var card: (Highlight, CardContext) -> Card

    @Environment(\.palette) private var palette
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    /// Held from the first draw of the map, so the open rule is taken once.
    @State private var browse: HighlightsBrowse?
    /// Whether the search field has taken the heading's place.
    @State private var searchOpen = false
    @FocusState private var searchFocused: Bool

    private var selecting: Bool { selection != nil }
    /// Other readers' notes, which select mode hides: they can't be picked.
    private var beside: [Highlight] { selecting ? [] : items.beside }

    var body: some View {
        ScrollViewReader { proxy in
            VStack(alignment: .leading, spacing: 0) {
                content(proxy)
            }
        }
        .onChange(of: items.counted.map(\.id) + items.beside.map(\.id)) {
            guard case .ready(let built) = structure, browse != nil else { return }
            browse?.reconcile(with: fullMap(built))
        }
        // "Not shared yet" is select mode's own filter, so it goes with it.
        .onChange(of: selecting) {
            if !selecting { browse?.filter.unsharedOnly = false }
        }
    }

    // MARK: - States

    @ViewBuilder
    private func content(_ proxy: ScrollViewProxy) -> some View {
        if items.counted.isEmpty && beside.isEmpty {
            heading(searches: false, shown: [])
            noticeLine
            locked
        } else {
            switch structure {
            case .waiting:
                heading(searches: false, shown: items.counted)
                noticeLine
                HStack(spacing: 10) {
                    ProgressView().controlSize(.small).tint(palette.ink1Color)
                    Text(words.placing)
                        .font(.ui(15))
                        .foregroundStyle(palette.ink1Color)
                }
                .padding(.top, 12)
            case .failed:
                heading(searches: false, shown: items.counted)
                noticeLine
                Text("The chapters couldn\u{2019}t load.")
                    .font(.ui(15))
                    .foregroundStyle(palette.ink1Color)
                    .padding(.top, 8)
                bookOrderList(structure)
                locked
            case .unmapped:
                heading(searches: false, shown: items.counted)
                noticeLine
                bookOrderList(structure)
                locked
            case .ready(let built):
                ready(built, proxy)
            }
        }
    }

    @ViewBuilder
    private var noticeLine: some View {
        if let notice {
            Text(notice)
                .font(.ui(16))
                .foregroundStyle(palette.ink1Color)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.top, 8)
        }
    }

    @ViewBuilder
    private var locked: some View {
        if let lockedLine {
            LockedNotesLine(text: lockedLine).padding(.top, 16)
        }
    }

    // MARK: - Without a map

    private func bookOrderList(_ state: HighlightsStructure) -> some View {
        let chapters = state.footerChapters(alignment: self.chapters)
        // Lazy: a heavily-annotated book's list has no upper bound.
        return LazyVStack(alignment: .leading, spacing: 0) {
            ForEach(HighlightList.sorted(items.counted + beside, by: .book, index: items.index)) { highlight in
                cardView(highlight, chapters: chapters)
            }
        }
        .onChange(of: items.counted.map(\.id)) { selection?.keep(only: items.counted) }
    }

    // MARK: - With a map

    private func fullMap(_ built: BookStructure) -> BookMap {
        BookMapRules.build(items.counted, others: items.beside, structure: built, index: items.index)
    }

    @ViewBuilder
    private func ready(_ built: BookStructure, _ proxy: ScrollViewProxy) -> some View {
        let index = items.index
        let current = browse ?? HighlightsBrowse(map: fullMap(built), readingColumn: mark?.column)
        // The filters narrow the list before the map is built, so the map, rows and counts all follow them.
        let listed = HighlightList.filtered(items.counted, by: current.filter, index: index)
        let listedBeside = HighlightList.filtered(beside, by: current.filter, index: index)
        let map = BookMapRules.build(listed, others: listedBeside, structure: built, index: index)
        // A search is read as rows, whichever view the reader left off in.
        let asRows = searchOpen || current.view == .chapters
        let chapters = HighlightsStructure.ready(built).footerChapters(alignment: self.chapters)
        let placed = map.placedColumns

        heading(searches: true, shown: listed, current: current)

        if searchOpen {
            PillSwitch(
                options: HighlightScope.allCases, selection: current.filter.scope,
                label: { $0.label }, stretches: true,
                identifier: { "\(words.idPrefix)-scope-\($0)" }
            ) { scope in
                update(current) { $0.filter.scope = scope }
            }
            .padding(.top, 10)
        }

        BookMapView(
            map: map, mark: mark,
            summary: current.isSearching && !(listed.isEmpty && listedBeside.isEmpty)
                ? HighlightList.searchSummary(map) : nil,
            searching: current.isSearching, jumps: !searchOpen, authors: items.shared,
            noun: words.noun, idPrefix: words.idPrefix
        ) { column in
            if selecting {
                selection?.toggle(chapter: map.columns[column].highlights)
            } else {
                jump(to: column, in: map, current: current, proxy: proxy)
            }
        }
        .padding(.top, 12)
        .onAppear { if browse == nil { browse = current } }

        ColorChips(selection: current.filter.color, idPrefix: words.idPrefix) { color in
            update(current) { $0.filter.color = color }
        }
        .padding(.top, 8)

        if !searchOpen {
            HStack(spacing: 12) {
                PillSwitch(
                    options: HighlightsView.allCases, selection: current.view, label: { $0.label },
                    identifier: { "\(words.idPrefix)-view-\($0)" }
                ) { view in
                    update(current) { $0.view = view }
                }
                Spacer(minLength: 0)
                if current.view == .all {
                    SortMenu(selection: current.sort) { sort in
                        update(current) { $0.sort = sort }
                    }
                    .accessibilityIdentifier("\(words.idPrefix)-sort")
                }
            }
            .padding(.top, 8)
        }

        if selecting && offersUnshared {
            unsharedToggle(current)
        }

        Group {
            if current.isSearching && listed.isEmpty && listedBeside.isEmpty {
                noMatches(current)
            } else if let color = current.filter.color, listed.isEmpty && listedBeside.isEmpty {
                noneOfColor(color, current)
            } else if asRows {
                ChapterRowsView(
                    map: map, readingColumn: mark?.column, browse: current, index: index,
                    authors: items.shared, noun: words.noun, idPrefix: words.idPrefix,
                    jumpClearance: jumpClearance,
                    tick: selection.map { ticks in { ticks.state(of: $0) } },
                    onTick: { selection?.toggle(chapter: $0) },
                    onToggle: { key in update(current) { $0.toggle(key) } },
                    onFold: { update(current) { $0.toggleFold() } },
                    card: { highlight in
                        cardView(
                            highlight, chapters: chapters, placed: placed,
                            marking: current.isSearching ? current.filter.query : nil
                        )
                    }
                )
                .padding(.top, 8)
            } else {
                // Lazy: a heavily-annotated book's list has no upper bound.
                LazyVStack(alignment: .leading, spacing: 0) {
                    ForEach(HighlightList.sorted(listed, by: current.sort, index: index)) { highlight in
                        cardView(highlight, chapters: chapters, placed: placed)
                            .jumpAnchor(JumpTarget.highlight(highlight.id), clearance: jumpClearance)
                    }
                }
                .padding(.top, 8)
            }
        }
        // A highlight a filter hides can't stay ticked.
        .onChange(of: listed.map(\.id)) { selection?.keep(only: listed) }

        locked
    }

    /// A card, naming its chapter from `chapters` — the map's own when there is one. A note with no
    /// anchor (another reader's) is named for the column the map filed it in, `placed`, else for the
    /// title the server gave it.
    private func cardView(
        _ highlight: Highlight, chapters: [AlignmentEbookChapter], placed: [Int64: Int] = [:],
        marking: String? = nil
    ) -> some View {
        let context = CardContext(
            chapter: ChapterLocator.label(chapters: chapters, cfi: highlight.epubCFIRange)
                ?? (highlight.epubCFIRange == nil ? placed[highlight.id].map { "Chapter \($0 + 1)" } : nil)
                ?? highlight.chapterTitle?.nilIfBlank,
            marking: marking,
            tick: selection.map { $0.isTicked(highlight) }
        )
        return Group {
            if selecting {
                Button {
                    Haptics.select()
                    selection?.toggle(highlight)
                } label: {
                    card(highlight, context)
                }
                .buttonStyle(.plain)
                .accessibilityAddTraits(context.tick == true ? .isSelected : [])
                .accessibilityIdentifier("\(words.idPrefix)-pick-\(highlight.id)")
            } else {
                card(highlight, context)
            }
        }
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

    // MARK: - Heading and search

    /// The heading with the tab's buttons and the way into search, the field that has taken its place,
    /// or in select mode the tab's select header. `shown` is what select mode may act on.
    @ViewBuilder
    private func heading(
        searches: Bool, shown: [Highlight], current: HighlightsBrowse? = nil
    ) -> some View {
        if selecting {
            selectHeader(shown)
        } else if searchOpen, let current {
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
                .accessibilityIdentifier("\(words.idPrefix)-search-cancel")
            }
        } else {
            HStack(alignment: .center, spacing: 12) {
                SectionHeading(title: words.title, count: items.counted.count)
                Spacer(minLength: 0)
                actions()
                if searches {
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
                    .accessibilityLabel(words.search)
                    .accessibilityIdentifier("\(words.idPrefix)-search")
                }
            }
        }
    }

    private func searchField(_ current: HighlightsBrowse) -> some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass")
                .font(.system(size: 15, weight: .medium))
                .foregroundStyle(palette.ink2Color)
            TextField(words.search, text: queryBinding(current))
                .font(.ui(16))
                .foregroundStyle(palette.ink0Color)
                .focused($searchFocused)
                .submitLabel(.search)
                .onSubmit { searchFocused = false }
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .accessibilityIdentifier("\(words.idPrefix)-search-field")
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
                .accessibilityIdentifier("\(words.idPrefix)-search-clear")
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

    // MARK: - Filters

    /// Select mode's "Not shared yet": only the highlights no one else can see.
    private func unsharedToggle(_ current: HighlightsBrowse) -> some View {
        let on = current.filter.unsharedOnly
        return Button {
            Haptics.select()
            update(current) { $0.filter.unsharedOnly.toggle() }
        } label: {
            HStack(spacing: 6) {
                Image(systemName: on ? "checkmark.circle.fill" : "circle")
                    .font(.system(size: 15))
                    .foregroundStyle(on ? palette.accentColor : palette.ink2Color)
                Text("Not shared yet")
                    .font(.ui(15, weight: .medium))
                    .foregroundStyle(palette.ink0Color)
            }
            .frame(minHeight: 44)
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(on ? .isSelected : [])
        .accessibilityIdentifier("\(words.idPrefix)-unshared")
    }

    /// A colour with nothing in it, in either view, and the way back to every colour.
    private func noneOfColor(_ color: HighlightColor, _ current: HighlightsBrowse) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("No \(color.label.lowercased()) \(words.noun)s.")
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
            Text("No \(words.noun)s match \u{201C}\(current.filter.query.nilIfBlank ?? "")\u{201D}.")
                .font(.ui(16))
                .foregroundStyle(palette.ink1Color)
                .fixedSize(horizontal: false, vertical: true)
            Button("Clear") {
                update(current, animated: false) { $0.clearSearch() }
            }
            .font(.ui(16, weight: .semibold))
            .foregroundStyle(palette.bookText)
            .frame(minHeight: 44)
            .accessibilityIdentifier("\(words.idPrefix)-search-clear-all")
        }
        .padding(.top, 16)
    }
}

extension HighlightsBrowser where SelectHeader == EmptyView {
    /// A tab with no select mode.
    init(
        words: BookMapWords, structure: HighlightsStructure, chapters: [AlignmentEbookChapter] = [],
        mark: ReaderMark?, items: BookMapItems, notice: String? = nil, lockedLine: String? = nil,
        jumpClearance: CGFloat = 0,
        @ViewBuilder actions: @escaping () -> Actions,
        @ViewBuilder card: @escaping (Highlight, CardContext) -> Card
    ) {
        self.init(
            words: words, structure: structure, chapters: chapters, mark: mark, items: items, notice: notice,
            lockedLine: lockedLine, jumpClearance: jumpClearance, selection: .constant(nil),
            actions: actions, selectHeader: { _ in EmptyView() }, card: card
        )
    }
}

/// `🔒 13 club notes ahead`: the notes still ahead, only ever counted.
struct LockedNotesLine: View {
    let text: String

    @Environment(\.palette) private var palette

    var body: some View {
        HStack(spacing: 6) {
            Image(systemName: "lock.fill")
                .font(.system(size: 12, weight: .medium))
            Text(text).font(.ui(15))
        }
        .foregroundStyle(palette.ink1Color)
        .frame(minHeight: 44)
        .accessibilityElement(children: .combine)
        .accessibilityIdentifier("notes-locked")
    }
}
