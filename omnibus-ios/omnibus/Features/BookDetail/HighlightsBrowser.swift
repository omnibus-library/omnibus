//  HighlightsBrowser.swift
//  A Book Map tab's body, shared by the book page's Highlights and a club's Notes: a map of the book
//  above its kept lines, grouped into the chapters they sit in, searchable by passage and note, with a
//  count of the notes still ahead at the foot. A book with no map lists its notes flat in book order,
//  with the same search and colour filter. What a tab lists comes in as `BookMapItems` and each
//  card is the tab's own; the rules live in `BookMap`, `HighlightList` and `HighlightsBrowse`, and this
//  draws what they decide. Where a tab offers select mode, its ticks follow `HighlightSelection`.
//  The open search row pins under the page's tabs by a sticky `visualEffect` offset, as the tabs do,
//  not a pinned lazy header, and opening search scrolls it there. By chapter / All swaps unanimated:
//  animating the lazy list's swap scrolled the page to its top. Cancel puts back the controls search
//  hid, which are not the search's height, so it scrolls the results back to where they stood.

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

/// The scroll target of the pinned search row.
private let searchRowID = "highlights-search-row"
/// The scroll target that keeps the results in place when search closes.
private let resultsAnchorID = "highlights-results-anchor"

/// Where the results start on screen, kept outside SwiftUI's state so scrolling doesn't redraw the tab.
private final class ResultsTop {
    struct Reading: Equatable {
        /// The results' top, down from the page's top.
        var y: CGFloat = 0
        /// The visible page's height.
        var height: CGFloat = 0
    }

    var reading = Reading()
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
    /// Told when the search field gains or loses focus, so the page can keep its action bar under the keyboard.
    var onSearchFocus: (Bool) -> Void = { _ in }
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
    /// The filter of a tab with no map, which has no `HighlightsBrowse` to hold it.
    @State private var flatFilter = HighlightFilter()
    /// Whether the search row has met the pinned tabs and is riding under them.
    @State private var searchPinned = false
    @State private var resultsTop = ResultsTop()

    /// Where the pinned tab strip ends, which the search row pins to.
    private var pinOffset: CGFloat { max(jumpClearance - 16, 0) }

    private var selecting: Bool { selection != nil }
    /// Other readers' notes, which select mode hides: they can't be picked.
    private var beside: [Highlight] { selecting ? [] : items.beside }

    /// Which list a search would be of, as `content` draws it.
    private enum SearchHome { case unsearchable, flat, mapped }

    private var searchHome: SearchHome {
        if items.counted.isEmpty && beside.isEmpty { return .unsearchable }
        return switch structure {
        case .waiting: .unsearchable
        case .failed, .unmapped: .flat
        case .ready: .mapped
        }
    }

    var body: some View {
        ScrollViewReader { proxy in
            VStack(alignment: .leading, spacing: 0) {
                content(proxy)
            }
            // Only the search row's marker gives this room back.
            .padding(.top, searchOpen && searchHome != .unsearchable && !selecting ? -pinOffset : 0)
        }
        .onChange(of: items.counted.map(\.id) + items.beside.map(\.id)) {
            guard case .ready(let built) = structure, browse != nil else { return }
            browse?.reconcile(with: fullMap(built))
        }
        .onChange(of: searchFocused) { onSearchFocus(searchFocused) }
        // A search belongs to the list it was typed over: when that list goes, so does the search.
        .onChange(of: searchHome) { closeSearch() }
        // A tab change drops the field without its focus ever changing.
        .onDisappear { onSearchFocus(false) }
        // "Not shared yet" is select mode's own filter, so it goes with it.
        .onChange(of: selecting) {
            if !selecting {
                browse?.filter.unsharedOnly = false
                flatFilter.unsharedOnly = false
            }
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
            case .failed, .unmapped:
                flat(structure, proxy)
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

    /// A book with no map (or whose chapters couldn't load): its notes in one list in book order, with
    /// the colour filter and the same search.
    @ViewBuilder
    private func flat(_ state: HighlightsStructure, _ proxy: ScrollViewProxy) -> some View {
        let filter = flatFilter
        let listed = HighlightList.filtered(items.counted, by: filter, index: items.index)
        let listedBeside = HighlightList.filtered(beside, by: filter, index: items.index)
        let chapters = state.footerChapters(alignment: self.chapters)
        let searching = filter.query.nilIfBlank != nil
        let access = SearchAccess(
            query: filter.query,
            setQuery: { flatFilter.query = $0 },
            cancel: { flatFilter.query = "" },
            holds: !(searching && listed.isEmpty && listedBeside.isEmpty)
        )

        heading(searches: true, shown: listed, search: access, proxy: proxy)
        noticeLine
        if case .failed = state {
            Text("The chapters couldn\u{2019}t load.")
                .font(.ui(15))
                .foregroundStyle(palette.ink1Color)
                .padding(.top, 8)
        }

        if searchOpen { scopeSwitch(filter.scope) { flatFilter.scope = $0 } }

        if !(listed.isEmpty && listedBeside.isEmpty) || searching || filter.color != nil {
            ColorChips(selection: filter.color, idPrefix: words.idPrefix) { color in
                flatFilter.color = color
            }
            .padding(.top, 14)
        }

        if searching, !(listed.isEmpty && listedBeside.isEmpty) {
            Text(HighlightList.flatSearchSummary(listed.count + listedBeside.count))
                .font(.ui(13))
                .foregroundStyle(palette.ink1Color)
                .padding(.top, 12)
        }

        resultsMarker
        Group {
            if searching && listed.isEmpty && listedBeside.isEmpty {
                noMatches(filter) { flatFilter.query = "" }
            } else if let color = filter.color, listed.isEmpty && listedBeside.isEmpty {
                noneOfColor(color) { flatFilter.color = nil }
            } else {
                // Lazy: a heavily-annotated book's list has no upper bound.
                LazyVStack(alignment: .leading, spacing: 0) {
                    ForEach(HighlightList.sorted(listed + listedBeside, by: .book, index: items.index)) { highlight in
                        cardView(
                            highlight, chapters: chapters, marking: searching ? filter.query : nil
                        )
                    }
                }
            }
        }
        .onChange(of: listed.map(\.id)) { selection?.keep(only: listed) }
        .onChange(of: items.counted.map(\.id)) { selection?.keep(only: items.counted) }

        locked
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

        let empty = listed.isEmpty && listedBeside.isEmpty
        let access = SearchAccess(
            query: current.filter.query,
            setQuery: { text in
                update(current, animated: false) { next in
                    let wasSearching = next.isSearching
                    next.filter.query = text
                    if wasSearching && text.nilIfBlank == nil { next.clearSearch() }
                }
            },
            cancel: { update(current, animated: false) { $0.clearSearch() } },
            holds: !(current.isSearching && empty)
        )

        heading(searches: true, shown: listed, search: access, proxy: proxy)

        if searchOpen {
            scopeSwitch(current.filter.scope) { scope in
                update(current) { $0.filter.scope = scope }
            }
        }

        // With nothing matching, the message stands in for a map that would have nothing to show.
        if !(current.isSearching && empty) {
            BookMapView(
                map: map, mark: mark,
                summary: current.isSearching ? HighlightList.searchSummary(map) : nil,
                searching: current.isSearching,
                ghost: current.filter.narrows ? fullMap(built) : nil,
                jumps: !searchOpen, authors: items.shared,
                noun: words.noun, idPrefix: words.idPrefix
            ) { column in
                if selecting {
                    selection?.toggle(chapter: map.columns[column].highlights)
                } else {
                    jump(to: column, in: map, current: current, proxy: proxy)
                }
            }
            .padding(.top, 12)
        }
        Color.clear.frame(height: 0).onAppear { if browse == nil { browse = current } }

        // The comp's search has no colour row: it stays for a colour already chosen, so it can be undone.
        if !current.isSearching || current.filter.color != nil {
            ColorChips(selection: current.filter.color, idPrefix: words.idPrefix) { color in
                update(current) { $0.filter.color = color }
            }
            .padding(.top, 14)
        }

        if !searchOpen {
            HStack(spacing: 12) {
                PillSwitch(
                    options: HighlightsView.allCases, selection: current.view, label: { $0.label },
                    identifier: { "\(words.idPrefix)-view-\($0)" }
                ) { view in
                    update(current, animated: false) { $0.view = view }
                }
                Spacer(minLength: 0)
                if current.view == .all {
                    SortMenu(selection: current.sort) { sort in
                        update(current) { $0.sort = sort }
                    }
                    .accessibilityIdentifier("\(words.idPrefix)-sort")
                }
            }
            .padding(.top, 14)
        }

        if selecting && offersUnshared {
            unsharedToggle(current)
        }

        resultsMarker
        Group {
            if current.isSearching && empty {
                noMatches(current.filter) { update(current, animated: false) { $0.clearSearch() } }
            } else if let color = current.filter.color, empty {
                noneOfColor(color) { update(current) { $0.filter.color = nil } }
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
            } else {
                // Lazy: a heavily-annotated book's list has no upper bound.
                LazyVStack(alignment: .leading, spacing: 0) {
                    ForEach(HighlightList.sorted(listed, by: current.sort, index: index)) { highlight in
                        cardView(highlight, chapters: chapters, placed: placed)
                            .jumpAnchor(JumpTarget.highlight(highlight.id), clearance: jumpClearance)
                    }
                }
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
            chapter: ChapterLocator.title(chapters: chapters, cfi: highlight.epubCFIRange)
                ?? (highlight.epubCFIRange == nil
                    ? placed[highlight.id].flatMap { chapters.indices.contains($0) ? chapters[$0].title.nilIfBlank : nil }
                    : nil)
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

    /// How the heading reads and writes the search a tab's state holds, mapped or flat.
    struct SearchAccess {
        var query: String
        var setQuery: (String) -> Void
        var cancel: () -> Void
        /// False while nothing matches: there are no results to hold, and the map returns above them.
        var holds: Bool
    }

    /// The heading with the tab's buttons and the way into search, the field that has taken its place,
    /// or in select mode the tab's select header. `shown` is what select mode may act on.
    @ViewBuilder
    private func heading(
        searches: Bool, shown: [Highlight], search: SearchAccess? = nil, proxy: ScrollViewProxy? = nil
    ) -> some View {
        if selecting {
            selectHeader(shown)
        } else if searchOpen, let search {
            // The scroll aims at a marker standing where the pinned tabs end, above the row: a scroll to
            // the row itself, which pinning shifts, overshoots. The body takes its room back.
            Color.clear.frame(height: pinOffset).id(searchRowID)
            searchRow(search, proxy: proxy)
        } else {
            HStack(alignment: .center, spacing: 12) {
                SectionHeading(title: words.title, count: items.counted.count)
                Spacer(minLength: 0)
                actions()
                if searches, let proxy {
                    Button {
                        Haptics.tap()
                        searchOpen = true
                        revealSearch(proxy)
                    } label: {
                        Image(systemName: "magnifyingglass")
                            .font(.system(size: 16, weight: .semibold))
                            .foregroundStyle(palette.ink0Color)
                            .frame(width: 40, height: 40)
                            .background(Circle().fill(palette.ink0Color.opacity(0.10)))
                            .overlay(Circle().strokeBorder(palette.ink0Color.opacity(0.14), lineWidth: 1))
                            .frame(width: 44, height: 44)
                            .contentShape(Circle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel(words.search)
                    .accessibilityIdentifier("\(words.idPrefix)-search")
                }
            }
            .padding(.top, 8)
        }
    }

    /// Puts the heading back and drops the search, in either list.
    private func closeSearch() {
        searchFocused = false
        searchOpen = false
        flatFilter.query = ""
        if browse?.isSearching == true { browse?.clearSearch() }
    }

    /// Scrolls the page to put the search row just under the pinned tabs, once the row has replaced the
    /// heading.
    private func revealSearch(_ proxy: ScrollViewProxy) {
        // Again once the keyboard has settled, which moves the page under the first aim.
        Task { @MainActor in
            for wait in [80, 500] {
                try? await Task.sleep(for: .milliseconds(wait))
                withAnimation(reduceMotion ? nil : Motion.settle) {
                    proxy.scrollTo(searchRowID, anchor: .top)
                }
            }
        }
    }

    /// The field and Cancel, which stay pinned under the tabs while the results scroll beneath.
    private func searchRow(_ search: SearchAccess, proxy: ScrollViewProxy?) -> some View {
        HStack(spacing: 12) {
            searchField(search)
            Button("Cancel") {
                searchFocused = false
                let reading = resultsTop.reading
                search.cancel()
                searchOpen = false
                if search.holds, let proxy { holdResults(proxy, at: reading) }
            }
            .font(.ui(16))
            .foregroundStyle(palette.bookText)
            .frame(minHeight: 44)
            .accessibilityIdentifier("\(words.idPrefix)-search-cancel")
        }
        .padding(.vertical, 8)
        .padding(.horizontal, 16)
        .background {
            if searchPinned {
                ZStack {
                    Rectangle().fill(.ultraThinMaterial)
                    palette.bg0Color.opacity(0.78)
                }
                .overlay(alignment: .bottom) { Hairline() }
            }
        }
        .padding(.horizontal, -16)
        .visualEffect { [pinOffset] content, row in
            let top = row.frame(in: .scrollView(axis: .vertical)).minY
            return content.offset(y: max(0, pinOffset - top))
        }
        // Layout ignores the offset above, so minY reads the unpinned position.
        .onGeometryChange(for: Bool.self) { [pinOffset] row in
            row.frame(in: .scrollView(axis: .vertical)).minY <= pinOffset + 1
        } action: { searchPinned = $0 }
        .zIndex(1)
    }

    /// The gap above the results, which reports where they start on screen and is what
    /// `holdResults` scrolls back into place.
    private var resultsMarker: some View {
        Color.clear.frame(height: 14)
            .background(alignment: .bottom) {
                Color.clear.frame(height: 1).id(resultsAnchorID)
            }
            .onGeometryChange(for: ResultsTop.Reading.self) {
                ResultsTop.Reading(
                    y: $0.frame(in: .scrollView(axis: .vertical)).maxY,
                    height: $0.bounds(of: .scrollView(axis: .vertical))?.height ?? 0
                )
            } action: { [resultsTop] in resultsTop.reading = $0 }
    }

    /// Scrolls the results back to where they stood before search's controls gave way to the tab's.
    private func holdResults(_ proxy: ScrollViewProxy, at reading: ResultsTop.Reading) {
        guard reading.height > 1 else { return }
        // Once the tab's controls are drawn, which is what moved the results.
        Task { @MainActor in
            await Task.yield()
            // A unit point of the 1pt anchor meets the same point of the visible page, so this
            // lands the anchor's top 1pt above `y`, where the results start.
            proxy.scrollTo(resultsAnchorID, anchor: UnitPoint(x: 0, y: (reading.y - 1) / (reading.height - 1)))
        }
    }

    private func scopeSwitch(_ scope: HighlightScope, onSelect: @escaping (HighlightScope) -> Void) -> some View {
        PillSwitch(
            options: HighlightScope.allCases, selection: scope,
            label: { $0.label }, stretches: true,
            identifier: { "\(words.idPrefix)-scope-\($0)" },
            onSelect: onSelect
        )
        // Room enough for the pinned row's few points of drift past where the scroll aimed it.
        .padding(.top, 12)
    }

    private func searchField(_ search: SearchAccess) -> some View {
        HStack(spacing: 8) {
            Image(systemName: "magnifyingglass")
                .font(.system(size: 15, weight: .medium))
                .foregroundStyle(palette.ink2Color)
            TextField(words.search, text: Binding(get: { search.query }, set: search.setQuery))
                .font(.ui(16))
                .foregroundStyle(palette.ink0Color)
                .focused($searchFocused)
                .submitLabel(.search)
                .onSubmit { searchFocused = false }
                .textInputAutocapitalization(.never)
                .autocorrectionDisabled()
                .accessibilityIdentifier("\(words.idPrefix)-search-field")
            if !search.query.isEmpty {
                Button {
                    search.setQuery("")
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
    private func noneOfColor(_ color: HighlightColor, showAll: @escaping () -> Void) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("No \(color.label.lowercased()) \(words.noun)s.")
                .font(.ui(16))
                .foregroundStyle(palette.ink1Color)
                .fixedSize(horizontal: false, vertical: true)
            Button("Show all colours", action: showAll)
                .font(.ui(16, weight: .semibold))
                .foregroundStyle(palette.bookText)
                .frame(minHeight: 44)
        }
        .padding(.top, 16)
    }

    private func noMatches(_ filter: HighlightFilter, clear: @escaping () -> Void) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            Text("No \(words.noun)s match \u{201C}\(filter.query.nilIfBlank ?? "")\u{201D}.")
                .font(.ui(16))
                .foregroundStyle(palette.ink1Color)
                .fixedSize(horizontal: false, vertical: true)
            Button("Clear", action: clear)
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
        jumpClearance: CGFloat = 0, onSearchFocus: @escaping (Bool) -> Void = { _ in },
        @ViewBuilder actions: @escaping () -> Actions,
        @ViewBuilder card: @escaping (Highlight, CardContext) -> Card
    ) {
        self.init(
            words: words, structure: structure, chapters: chapters, mark: mark, items: items, notice: notice,
            lockedLine: lockedLine, jumpClearance: jumpClearance, selection: .constant(nil),
            onSearchFocus: onSearchFocus, actions: actions, selectHeader: { _ in EmptyView() }, card: card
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
