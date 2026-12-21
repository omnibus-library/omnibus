//  LibraryView.swift
//  The landing surface: a Continue-reading rail over a paginated cover grid.

import SwiftUI

@Observable
@MainActor
final class LibraryModel {
    var books: [Book] = [] {
        didSet {
            let has = !books.isEmpty
            if has != hasBooks { hasBooks = has }
            bookIndex = Dictionary(books.enumerated().map { ($1.uuid, $0) }, uniquingKeysWith: { first, _ in first })
        }
    }
    /// Each loaded book's row in `books`, for finding a cell's neighbours.
    @ObservationIgnored private var bookIndex: [String: Int] = [:]
    /// Whether `books` holds any rows. The tab's state reads this rather than
    /// `books`, so a page landing redraws the grid without the rails above it.
    private(set) var hasBooks = false
    var resume: [ResumePoint] = []
    var shelves: [ShelfPreview] = []
    var isLoading = false
    var isLoadingMore = false
    var error: String?
    /// Whether a first-page read has answered yet; until one has, nothing on
    /// screen may say the library, or a filter, has no books.
    var hasAnswered = false
    /// Rows were cleared for a filter or shelf change and nothing has answered
    /// since, so the tab keeps its content up rather than swapping to a loader.
    var isApplyingFilters = false

    /// Restored from `defaults` at init and written back on every change, so
    /// the menu's checkmark and the grid order survive a relaunch (#2347).
    /// Each is saved on its own, so Home's widget sort on screen never overwrites the other.
    var sort: SortKey {
        didSet {
            guard sort != oldValue, !isSwappingSort else { return }
            defaults.set(sort.rawValue, forKey: LibrarySortPreference.sortKey)
            Task { await reload() }
        }
    }
    var direction: SortDirection {
        didSet {
            guard direction != oldValue, !isSwappingSort else { return }
            defaults.set(direction.rawValue, forKey: LibrarySortPreference.directionKey)
            Task { await reload() }
        }
    }
    @ObservationIgnored private var isSwappingSort = false
    /// Whether Home's Library widget sort is on screen in place of the reader's saved one.
    @ObservationIgnored private var isShowingRequestedSort = false
    private let defaults: UserDefaults
    /// The library filter, one list shared with every shelf page.
    let filterStore: LibraryFilterStore

    init(defaults: UserDefaults = .standard, filters: LibraryFilterStore? = nil) {
        self.defaults = defaults
        filterStore = filters ?? .shared
        let pref = LibrarySortPreference.load(from: defaults)
        sort = pref.sort
        direction = pref.direction
        watchClauses()
    }

    /// Shows Home's Library widget sort for this visit, reloading once, without saving it as the reader's own.
    func applyRequestedSort(_ requested: LibrarySortPreference) {
        isShowingRequestedSort = true
        swapSort(to: requested)
    }

    /// The widget's sort lasts one visit: leaving the tab brings the reader's saved sort back.
    func endRequestedSortVisit() {
        guard isShowingRequestedSort else { return }
        isShowingRequestedSort = false
        swapSort(to: LibrarySortPreference.load(from: defaults))
    }

    private func swapSort(to pref: LibrarySortPreference) {
        guard pref.sort != sort || pref.direction != direction else { return }
        isSwappingSort = true
        sort = pref.sort
        direction = pref.direction
        isSwappingSort = false
        Task { await reload() }
    }

    var formatFilter: Set<String> = [] {
        didSet { if formatFilter != oldValue { Task { await reload() } } }
    }
    /// The signed-in user's hidden-formats preference, seeded from
    /// `app.user` by the view. A change reshapes the grid like any filter.
    var hiddenFormats: [String] = [] {
        didSet { if hiddenFormats != oldValue { Task { await reload() } } }
    }
    /// First-page "N hidden" receipt for the section heading; `nil` when the
    /// viewer hides nothing.
    var hiddenCount: Int64?

    /// Whether the grid folds each series into one tile; seeded from `app.user`.
    var stackSeries = false {
        didSet {
            guard stackSeries != oldValue else { return }
            openSeries = nil
            Task { await reload() }
        }
    }
    /// The loaded pages' series stacks, keyed by lead uuid.
    var stacks: [String: SeriesStack] = [:]
    /// The lead uuid of the stack dealt out in place, if any.
    var openSeries: String?

    /// Header category strip. Format buckets are pushed to the server as a
    /// `formats` filter; `downloaded` is answered from the local library mirror,
    /// which is what lets it mean the whole library rather than whichever page
    /// happens to be loaded.
    var category: LibraryCategory = .all {
        didSet {
            guard category != oldValue else { return }
            Task { await reload() }
        }
    }

    /// What the grid renders. Every bucket is now resolved by the read itself,
    /// so this is the loaded page as-is.
    var visibleBooks: [Book] { books }

    /// The category's filter plus the viewer's hidden-formats and Stack series prefs.
    var activeFilter: LibraryFilter {
        var filter = category.filter
        filter.hiddenFormats = hiddenFormats
        filter.stackSeries = stackSeries
        filter.clauses = filterStore.clauses
        return filter
    }

    /// Background poll cadence, mirroring the web client's 60 s sync tick.
    static let pollInterval: Duration = .seconds(60)

    private var cursor: String?
    private var reachedEnd = false
    private var loadToken = UUID()
    /// Once the user has paged past the first screen, a background refresh
    /// would truncate the grid back to page one — so it stands down.
    private var hasPaginated = false

    func loadIfNeeded() async {
        guard books.isEmpty, !isLoading else { return }
        await reload()
    }

    /// `clearingGrid` drops rows read under a filter that no longer applies.
    func reload(clearingGrid: Bool = false) async {
        // New data can lead a series with another volume, so the open run folds.
        openSeries = nil
        let token = UUID()
        loadToken = token
        if clearingGrid {
            books = []
            isApplyingFilters = true
        }
        isLoading = true
        error = nil
        cursor = nil
        reachedEnd = false
        hasPaginated = false

        let sort = sort
        let direction = direction
        let filter = activeFilter

        await withTaskGroup(of: Void.self) { group in
            group.addTask { @MainActor in
                do {
                    for try await read in LibraryService.page(
                        sort: sort, direction: direction, filter: filter, cursor: nil
                    ) {
                        guard self.loadToken == token else { return }
                        self.books = read.value.books
                        self.cursor = read.value.nextCursor
                        self.reachedEnd = read.value.nextCursor == nil
                        self.hiddenCount = read.value.hiddenCount
                        self.stacks = Self.stackIndex(read.value.stacks)
                        self.error = nil
                        self.noteAnswered()
                    }
                } catch {
                    guard self.loadToken == token, self.books.isEmpty else { return }
                    self.error = (error as? APIError)?.errorDescription ?? error.localizedDescription
                }
                if self.loadToken == token { self.noteAnswered() }
            }
            group.addTask { @MainActor in
                for await points in UserDataService.recentProgress().values() {
                    guard self.loadToken == token else { return }
                    self.resume = points
                }
            }
            group.addTask { @MainActor in
                for await previews in UserDataService.shelfPreviews().values() {
                    guard self.loadToken == token else { return }
                    // Held unfiltered: which of these belong on the rail depends
                    // on who is signed in, and the identity can confirm after
                    // this read lands. `railShelves` decides at render.
                    self.shelves = previews
                }
            }
        }
    }

    /// The current read answered, with rows or without.
    private func noteAnswered() {
        isLoading = false
        isApplyingFilters = false
        hasAnswered = true
    }

    /// Resume points only. Re-running the whole `reload` would refetch the
    /// grid and the shelves to update one card. `freshOnly` skips the replica
    /// yield so a background poll doesn't republish an unchanged rail.
    func refreshResume(freshOnly: Bool = false) async {
        do {
            for try await read in UserDataService.recentProgress() {
                guard read.isFresh || !freshOnly else { continue }
                resume = read.value
            }
        } catch {}
    }

    /// Shelves only, for the rail after one of its cards is edited or deleted.
    /// Same shape as `refreshResume`: the grid is left where the reader
    /// scrolled it.
    func refreshShelves() async {
        do {
            for try await read in UserDataService.shelfPreviews() {
                shelves = read.value
            }
        } catch {}
    }

    /// One background poll tick: pick up server-side changes (a finished
    /// import, progress from another device) without requiring a pull.
    /// Mirrors the web client's sync tick — the mirror sync self-throttles to
    /// one full pass per five minutes, and the first-page revalidation only
    /// repaints when the server's answer actually differs.
    func backgroundRefresh() async {
        guard Self.shouldPoll(
            isOnline: Connectivity.shared.isOnline,
            isLoading: isLoading,
            isLoadingMore: isLoadingMore,
            hasPaginated: hasPaginated
        ) else { return }

        async let mirror = LibraryIndex.shared.sync()
        await refreshResume(freshOnly: true)
        await revalidateFirstPage()
        _ = await mirror
    }

    /// Pure poll gate, split out so the guard is testable without a server:
    /// offline ticks are wasted requests, loading ticks would race the user,
    /// and a paginated grid must not be truncated back to page one.
    nonisolated static func shouldPoll(
        isOnline: Bool, isLoading: Bool, isLoadingMore: Bool, hasPaginated: Bool
    ) -> Bool {
        isOnline && !isLoading && !isLoadingMore && !hasPaginated
    }

    /// What the landing rail shows: the shelves the reader favorited, in the
    /// server's order, empty ones included.
    ///
    /// The server flags each shelf for whoever asked and checks visibility as
    /// it reads, so the flag alone decides. A server older than favorites
    /// sends no flag on any shelf, and reading that as "none" would empty
    /// every reader's rail, so `legacyRailShelves` keeps the old rule there.
    nonisolated static func railShelves(
        _ previews: [ShelfPreview], userId: Int64?
    ) -> [ShelfPreview] {
        guard previews.contains(where: { $0.shelf.favorite != nil }) else {
            return legacyRailShelves(previews, userId: userId)
        }
        return previews.filter { $0.shelf.favorite == true }
    }

    /// The rail before favorites: your own shelves, plus the ones other
    /// readers deliberately made public.
    ///
    /// `GET /api/shelves` answers with every shelf you are *allowed* to see,
    /// which for an admin includes every account's private ones, so someone
    /// else's private shelf is dropped. A nil id means the identity hasn't
    /// confirmed yet, and for that moment nothing counts as yours: the public
    /// shelves show alone rather than flashing another account's private one.
    nonisolated static func legacyRailShelves(
        _ previews: [ShelfPreview], userId: Int64?
    ) -> [ShelfPreview] {
        previews.filter { preview in
            let shelf = preview.shelf
            let isOwn = userId.map { shelf.ownerUserId == $0 } ?? false
            return isOwn || shelf.visibility == .public
        }
    }

    /// Re-reads the first page through the replica cache. `Cache.live` yields
    /// a fresh value only when the payload changed, so a quiet library never
    /// re-renders; a failed poll is invisible and the next tick retries.
    private func revalidateFirstPage() async {
        let token = loadToken
        do {
            for try await read in LibraryService.page(
                sort: sort, direction: direction, filter: activeFilter, cursor: nil
            ) {
                guard loadToken == token, !hasPaginated else { return }
                guard read.isFresh else { continue }
                books = read.value.books
                cursor = read.value.nextCursor
                reachedEnd = read.value.nextCursor == nil
                hiddenCount = read.value.hiddenCount
                stacks = Self.stackIndex(read.value.stacks)
            }
        } catch {}
    }

    /// Rows either side of an appearing cell whose covers are pulled into memory.
    static let warmBehind = 30
    static let warmAhead = 40

    /// Warms the covers around `book`, so the cells a scroll reveals next draw
    /// their art on their first frame. Either direction: rows above for a
    /// scroll back up, more below for the usual way down.
    func warmCovers(around book: Book) {
        guard let index = bookIndex[book.uuid] else { return }
        let window = max(0, index - Self.warmBehind)..<min(books.count, index + Self.warmAhead)
        let keys = books[window].compactMap { neighbour -> String? in
            guard neighbour.coverURL != nil else { return nil }
            let key = BookCover.thumbPath(uuid: neighbour.uuid, size: .md)
            return ImageCache.shared.memoryImage(for: key) == nil ? key : nil
        }
        guard !keys.isEmpty else { return }
        Task { await ImageCache.shared.warm(keys) }
    }

    func loadMoreIfNeeded(currentItem: Book) async {
        guard !reachedEnd, !isLoadingMore, !isLoading, let cursor else { return }
        // Prefetch a page ahead of the end so the grid never shows a gap.
        guard books.suffix(12).contains(where: { $0.id == currentItem.id }) else { return }

        isLoadingMore = true
        defer { isLoadingMore = false }
        let token = loadToken
        do {
            // Pages past the first aren't cached, so this yields exactly once.
            for try await read in LibraryService.page(
                sort: sort, direction: direction, filter: activeFilter, cursor: cursor
            ) {
                // A reload (a sort or Stack series change) replaced the grid mid-read.
                guard loadToken == token else { return }
                let page = read.value
                hasPaginated = true
                (books, stacks) = Self.appending(page, to: books, stacks: stacks)
                self.cursor = page.nextCursor
                reachedEnd = page.nextCursor == nil || page.books.isEmpty
            }
        } catch {
            if loadToken == token { reachedEnd = true }
        }
    }
}

struct LibraryView: View {
    @Binding var addSheetPresented: Bool
    /// Owned by `MainTabView` — see `isImmersiveDetail` there.
    @Binding var path: [Destination]
    /// Whether the Library tab is the one showing, so a visit ends on the tab change, not when a book is pushed.
    var isSelected: Bool

    init(addSheetPresented: Binding<Bool>, path: Binding<[Destination]>, isSelected: Bool) {
        _addSheetPresented = addSheetPresented
        _path = path
        self.isSelected = isSelected
    }

    @Environment(\.palette) private var palette
    @Environment(AppState.self) private var app
    @State private var model = LibraryModel()
    @Namespace private var bookZoom
    @Environment(\.accessibilityReduceMotion) private var reduceMotion
    private var presentation = Presentation.shared
    private var invalidations = ReplicaInvalidations.shared

    /// Named so a test can prove it resolves. A misspelt SF Symbol doesn't fail
    /// to compile or warn — `Image(systemName:)` just draws nothing, so the
    /// button would ship as an empty circle.
    static let addGlyph = "plus.viewfinder"

    /// The library wears the colour of whatever you're currently reading.
    private var ambientTone: OKLCH? {
        model.resume.first.map { CoverIdentity($0.book).tone }
    }

    var body: some View {
        NavigationStack(path: $path) {
            Group {
                switch model.tabState {
                case .loading:
                    LoadingView(label: "Loading your library")
                case .failed(let error):
                    ErrorStateView(message: error) { Task { await model.reload() } }
                case .empty:
                    EmptyStateView(
                        icon: "books.vertical",
                        title: "No books yet",
                        message: "Point the server at a library folder, or add a book from the You tab.",
                        kicker: "Your library",
                        fanned: true
                    )
                case .content:
                    content
                }
            }
            .background {
                ZStack(alignment: .top) {
                    ScreenBackground()
                    if let ambientTone {
                        AmbientWash(tone: ambientTone)
                            .frame(height: 420)
                            .frame(maxHeight: .infinity, alignment: .top)
                            .fullBleed(.top)
                            // Cross-fades when the book you're reading changes.
                            .animation(Motion.page, value: ambientTone.h)
                    }
                }
            }
            // The masthead replaces the large title, so the bar would otherwise
            // reserve a second, empty header band above it.
            .toolbar(.hidden, for: .navigationBar)
            .topEdgeScrim()
            // An explicit pull is the one place the whole-library mirror is
            // worth re-pulling on demand rather than on its own schedule.
            .refreshTask {
                async let mirror = LibraryIndex.shared.sync(force: true)
                await model.reload()
                _ = await mirror
            }
            .withDestinations()
        }
        .environment(\.bookZoomNamespace, bookZoom)
        .task {
            // Seed the prefs before the first read; `onChange` below re-seeds on an identity refresh.
            model.hiddenFormats = app.user?.hiddenFormats ?? []
            model.stackSeries = app.user?.stackSeries ?? false
            await model.loadIfNeeded()
        }
        // An Account-screen save (or a login as someone else) reshapes the
        // already-mounted library tab.
        .onChange(of: app.user?.hiddenFormats) { _, formats in
            model.hiddenFormats = formats ?? []
        }
        .onChange(of: app.user?.stackSeries) { _, on in
            model.stackSeries = on ?? false
        }
        // Home's Library widget opens the Library in the sort it shows.
        .onChange(of: presentation.requestedLibrarySort, initial: true) { _, requested in
            guard let requested else { return }
            presentation.requestedLibrarySort = nil
            model.applyRequestedSort(requested)
        }
        .onChange(of: isSelected) { _, selected in
            if !selected { model.endRequestedSortVisit() }
        }
        // Background poll, mirroring the web client's sync tick. Tied to the
        // view's lifetime, so it pauses whenever the library isn't on screen.
        .task {
            // `Task.sleep` throws on cancellation — bail out then, rather
            // than letting a cancelled loop run one last refresh.
            while (try? await Task.sleep(for: LibraryModel.pollInterval)) != nil {
                await model.backgroundRefresh()
            }
        }
        // The reader and player are full-screen covers over the tab view, so
        // closing one neither re-runs `task` nor re-appears this view.
        .onChange(of: presentation.progressToken) { _, _ in
            Task { await model.refreshResume() }
        }
        // A write made on another screen — a book marked finished, a shelf
        // deleted or refilled — moves what the rails already painted.
        .onChange(of: invalidations.generation(of: CacheKey.recentProgress)) { _, _ in
            Task { await model.refreshResume() }
        }
        .onChange(of: invalidations.generation(of: CacheKey.shelfPreviews)) { _, _ in
            Task { await model.shelvesMoved() }
        }
        .onChange(of: invalidations.generation(of: ReplicaInvalidations.shelfFavorites)) { _, _ in
            Task { await model.favoritesMoved() }
        }
    }

    /// Continue, then shelves, then the collection. Everything else that used
    /// to sit here — a search pill, a category strip, a browse row — moved to
    /// the tab that owns it, so the landing is mostly books.
    private var content: some View {
        ScrollView {
            // Deliberately not a `LazyVStack`: it releases subviews that scroll
            // out of the viewport, and rebuilding one restores it with fresh
            // `@State`. The Continue carousel paid for that twice — it came back
            // reset to the first card, and every progress bar on it replayed its
            // draw-in animation. Laziness is only worth anything for the grid,
            // which is a `LazyVGrid` and manages its own.
            VStack(alignment: .leading, spacing: 30) {
                Masthead(title: "Library") {
                    HStack(spacing: Spacing.sm) {
                        OfflinePill()
                        addButton
                    }
                }

                if !model.resume.isEmpty {
                    ContinueHero(
                        points: Array(model.resume.prefix(5)),
                        // Only the rail is redrawn: an edit from here can't
                        // change which books are in progress, and a full reload
                        // would truncate the grid back to its first page.
                        onEdited: { Task { await model.refreshResume() } },
                        onOpenDetail: { path.append(Destination.book(uuid: $0.uuid)) }
                    )
                }

                // Unconditional: the rail's heading carries New shelf, and
                // hiding the section when it is empty takes that away from the
                // one reader who has never made a shelf.
                ShelvesRail(
                    previews: Array(railShelves.prefix(8)),
                    viewerId: app.user?.id,
                    // Only the rail is re-read: a rename can't change which
                    // books are on the grid, and a full reload would truncate
                    // it back to its first page.
                    onChanged: { Task { await model.refreshShelves() } }
                ) {
                    path.append(Destination.shelves)
                }

                LibraryCollection(model: model, viewerId: app.user?.id, bookZoom: bookZoom)
            }
            .padding(.bottom, 40)
        }
        .scrollIndicators(.hidden)
    }

    /// The rail is "your shelves", so it answers to who is signed in as well as
    /// to what the server returned — and `app.user` can arrive after the read.
    private var railShelves: [ShelfPreview] {
        LibraryModel.railShelves(model.shelves, userId: app.user?.id)
    }

    /// Upload or scan, from the screen the new book will land on. The You tab
    /// keeps its own row into the same sheet — `MainTabView` owns the
    /// presentation, so both entrances are the one sheet rather than two.
    ///
    /// The glyph names both of the sheet's actions: viewfinder brackets are the
    /// camera affordance the barcode scanner needs to advertise, and the plus
    /// inside them keeps the upload. A bare plus hid the scanner behind a sheet
    /// nobody had a reason to open.
    ///
    /// The glyph carries the accent while the circle stays neutral: an
    /// accent-*filled* circle is how `filterMenu` says "a filter is on", and
    /// two filled circles side by side would read as one state.
    private var addButton: some View {
        Button {
            Haptics.tap()
            addSheetPresented = true
        } label: {
            Image(systemName: Self.addGlyph)
                .font(.system(size: 17, weight: .regular))
                .foregroundStyle(palette.accentColor)
                .frame(width: 32, height: 32)
                .background(Circle().fill(palette.bg2Color))
                .overlay(Circle().strokeBorder(palette.line2.color, lineWidth: 0.5))
        }
        .buttonStyle(PressableStyle())
        // Says what the sheet offers, since the glyph now implies a camera and
        // VoiceOver would otherwise announce only half of it.
        .accessibilityLabel("Add books by upload or barcode scan")
    }
}

/// The collection under the rails: its heading, the filter bar and the grid.
///
/// Its own view so that a page of books landing, or the more-books spinner,
/// redraws only this section and not the Continue and Shelves rails above it.
private struct LibraryCollection: View {
    let model: LibraryModel
    let viewerId: Int64?
    let bookZoom: Namespace.ID

    @Environment(\.palette) private var palette
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    var body: some View {
        VStack(alignment: .leading, spacing: Spacing.md) {
            sectionHeading
            LibraryFilterBar(store: model.filterStore, viewerId: viewerId)
            if model.books.isEmpty {
                FilteredResultsState(phase: model.filteredPhase) { model.filterStore.clear() }
            } else {
                grid
            }
        }
    }

    private var grid: some View {
        CoverGrid(model.gridItems) { item in
            StackedGridCell(item: item, setOpen: setOpenSeries, link: bookLink)
                .task {
                    model.warmCovers(around: item.anchor)
                    await model.loadMoreIfNeeded(currentItem: item.anchor)
                }
        }
        .screenPadding()
        .overlay(alignment: .bottom) { LoadingMoreIndicator(model: model) }
    }

    private func bookLink(_ book: Book, _ cell: BookGridCell) -> some View {
        NavigationLink(value: Destination.book(uuid: book.uuid)) { cell }
            .buttonStyle(BookPressStyle())
            .bookContextMenu(book, onEdited: { Task { await model.reload() } })
            .bookZoomSource(book.uuid, in: bookZoom)
    }

    /// Opens a stack in place, or folds it with nil; one is open at a time.
    private func setOpenSeries(_ lead: String?) {
        Haptics.select()
        withAnimation(reduceMotion ? nil : Motion.glide) { model.openSeries = lead }
    }

    /// The control sits here rather than in the masthead because this is the
    /// heading it acts on: sort, direction and category all reshape the grid
    /// directly below, and the label restates the category it's set to.
    private var sectionHeading: some View {
        HStack(spacing: Spacing.sm) {
            Text(model.category == .all ? "All books" : model.category.label)
                .font(.display(27))
                .foregroundStyle(palette.ink0Color)

            // The hidden-formats receipt: excluded books must never look
            // like data loss.
            if let hidden = model.hiddenCount, hidden > 0 {
                Text("\(hidden) hidden")
                    .font(.ui(12))
                    .foregroundStyle(palette.ink3Color)
            }

            Spacer(minLength: 0)

            filterMenu
        }
        .screenPadding()
    }

    /// One control for everything that shapes the grid. Sort and format used to
    /// be a menu plus a pinned strip; both fit here without costing a band of
    /// the screen.
    private var filterMenu: some View {
        Menu {
            Picker("Show", selection: Binding(
                get: { model.category }, set: { model.category = $0 }
            )) {
                ForEach(LibraryCategory.allCases, id: \.self) { option in
                    Label(option.label, systemImage: option.icon).tag(option)
                }
            }

            Divider()

            Picker("Sort", selection: Binding(
                get: { model.sort }, set: { model.sort = $0 }
            )) {
                ForEach(SortKey.allCases, id: \.self) { Text($0.label).tag($0) }
            }

            Divider()

            Button {
                model.direction = model.direction.toggled
            } label: {
                Label(
                    model.direction == .asc ? "Ascending" : "Descending",
                    systemImage: model.direction == .asc ? "arrow.up" : "arrow.down"
                )
            }
        } label: {
            Image(systemName: "line.3.horizontal.decrease")
                .font(.system(size: 14, weight: .semibold))
                .foregroundStyle(isFiltered ? palette.accentInk.color : palette.ink1Color)
                .frame(width: 32, height: 32)
                .background(
                    Circle().fill(isFiltered ? palette.accentColor : palette.bg2Color)
                )
                .overlay(
                    Circle().strokeBorder(palette.line2.color, lineWidth: 0.5)
                )
        }
        .animation(Motion.snap, value: isFiltered)
        .accessibilityLabel("Filter and sort")
    }

    /// Tints the control when it's actually doing something, so a filtered grid
    /// can't be mistaken for the whole library.
    private var isFiltered: Bool {
        model.category != .all || model.sort != .newestAdded || model.direction != .desc
    }
}

/// The spinner under the grid while the next page loads, observed on its own.
private struct LoadingMoreIndicator: View {
    let model: LibraryModel

    @Environment(\.palette) private var palette

    var body: some View {
        if model.isLoadingMore {
            ProgressView()
                .tint(palette.ink3Color)
                .padding(.vertical, Spacing.lg)
                .offset(y: 40)
        }
    }
}

/// One cover in the grid.
///
/// Captions are free to be one or two lines: every cover renders into the same
/// 2:3 box, so cells in a row already share a baseline and a shorter caption
/// only shortens that cell rather than knocking the grid out of alignment.
struct BookGridCell: View {
    let book: Book
    /// Replaces the title and author lines.
    var caption: (title: String, subtitle: String)?
    /// A started volume's progress fraction and tint, drawn under the cover.
    var progress: (fraction: Double, tint: Color)?

    init(
        book: Book,
        caption: (title: String, subtitle: String)? = nil,
        progress: (fraction: Double, tint: Color)? = nil
    ) {
        self.book = book
        self.caption = caption
        self.progress = progress
    }

    @Environment(\.palette) private var palette
    private var downloads = DownloadManager.shared

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            BookCover(identity: CoverIdentity(book))
                .coverShadow()
                .overlay(alignment: .bottomLeading) { badges }
                .overlay(alignment: .bottom) { progressBar }

            VStack(alignment: .leading, spacing: 1) {
                Text(caption?.title ?? book.displayTitle)
                    .font(.ui(12.5, weight: .medium))
                    .lineSpacing(0)
                    .foregroundStyle(palette.ink0Color)
                    .lineLimit(2)
                    .multilineTextAlignment(.leading)

                Text(caption?.subtitle ?? book.authorDisplay)
                    .font(.ui(11))
                    .foregroundStyle(palette.ink3Color)
                    .lineLimit(1)
            }
            .frame(maxWidth: .infinity, alignment: .leading)
        }
        // Without an explicit content shape the tappable region is only the
        // union of the subviews' own shapes — the gap under the cover and the
        // strip beside a short caption are dead to taps.
        .contentShape(Rectangle())
    }

    @ViewBuilder
    private var progressBar: some View {
        if let progress {
            // Static, not `ProgressBar`: a lazy grid's rebuilds would replay its draw-in.
            Capsule()
                .fill(palette.bg3Color)
                .overlay(alignment: .leading) {
                    Capsule().fill(progress.tint)
                        .scaleEffect(x: progress.fraction, y: 1, anchor: .leading)
                }
                .frame(height: 2)
                .offset(y: 5)
        }
    }

    /// Offline state rides on the art rather than the caption, which keeps the
    /// text block to a predictable height.
    private var badges: some View {
        HStack(spacing: 4) {
            if downloads.isAnyDownloaded(book.uuid) {
                badge("arrow.down")
            }
        }
        .padding(6)
    }

    private func badge(_ icon: String) -> some View {
        Image(systemName: icon)
            .font(.system(size: 9, weight: .bold))
            .foregroundStyle(.white)
            .frame(width: 19, height: 19)
            .background(Circle().fill(.black.opacity(0.55)))
            .background(Circle().fill(.ultraThinMaterial))
    }
}
