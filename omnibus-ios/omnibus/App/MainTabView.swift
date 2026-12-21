//  MainTabView.swift
//  The signed-in shell: native tabs, one NavigationStack each (so every
//  push gets interactive swipe-back for free). On a compact iPhone the system
//  tab bar is hidden and replaced by `OmnibusTabBar` in a bottom safe-area
//  inset, with the audiobook mini player stacked directly above it; where the
//  system draws its own bar regardless (iPad, iPhone Duo) that bar stays.

import SwiftUI

/// Type-safe navigation targets. One enum shared by every stack so a link from
/// the search tab and one from the library tab push the same screen.
enum Destination: Hashable {
    case book(uuid: String)
    case author(id: Int64)
    case series(id: Int64)
    case seriesIndex
    /// Stats as a pushed page, for when it is off the tab bar.
    case stats
    case shelves
    case shelf(id: Int64)
    case wishlists
    case requests
    case bookRequest(uuid: String)
    case tags
    case tag(name: String)
    case genres
    case genre(name: String)
    case settings
    case notifications
    case publicServerURL
    case reviewLinks
    case readingGoals
    case statsExclusions
    case downloads
    case authorsIndex
    /// An index narrowed to the names containing `query`, where a search
    /// section's "All N" leads.
    case authorsMatching(query: String)
    case seriesMatching(query: String)
    /// The palette's own `total` matches for `query`, fetched whole.
    case taxonomyMatching(SearchFacet, query: String, total: UInt32)
    case searchResults(query: String)
    /// Every household review of one book, full width: the row's "See all".
    case householdReviews(uuid: String)
    /// Your clubs, invitations and open clubs, pushed from You while clubs are in beta.
    case clubs
    case club(id: Int64)
    /// One of a club's full lists, pushed from its page.
    case clubList(ClubListRoute)

    /// Whether this screen draws its own bottom-edge chrome, so the tab bar
    /// and mini player must step aside for it.
    var hidesTabBar: Bool {
        switch self {
        case .book, .club: true
        default: false
        }
    }

    /// A clubs screen, which goes away when an admin turns clubs off.
    var isClubScreen: Bool {
        switch self {
        case .clubs, .club, .clubList: true
        default: false
        }
    }
}

extension EnvironmentValues {
    /// Pushes a screen onto the stack the caller lives in, for sheets that can't hold a `NavigationLink`.
    @Entry var openDestination: (Destination) -> Void = { _ in }
}

extension [Destination] {
    /// Whether anything in this stack is holding the bottom edge.
    ///
    /// The whole stack, not just its top: a book detail with the metadata
    /// editor pushed over it still owns that edge, and the bar stays away
    /// until the detail itself pops.
    var hidesTabBar: Bool {
        contains { $0.hidesTabBar }
    }
}

/// The tabs' navigation stacks, held together so the tab → stack mapping
/// is one nameable thing rather than a `switch` buried in a view.
///
/// Worth a type of its own because a transposed case in the subscript type
/// checks perfectly and would simply answer for the wrong tab — the bar would
/// go missing on one and linger on another. `tabPathsSubscriptReadsEachTabsOwnStack`
/// is what actually pins it.
struct TabPaths: Equatable {
    var home: [Destination] = []
    var library: [Destination] = []
    var search: [Destination] = []
    var stats: [Destination] = []
    var you: [Destination] = []

    subscript(tab: AppTab) -> [Destination] {
        get {
            switch tab {
            case .home: home
            case .library: library
            case .search: search
            case .stats: stats
            case .you: you
            }
        }
        set {
            switch tab {
            case .home: home = newValue
            case .library: library = newValue
            case .search: search = newValue
            case .stats: stats = newValue
            case .you: you = newValue
            }
        }
    }
}

struct MainTabView: View {
    @Environment(AppState.self) private var app
    @Environment(AudioPlayer.self) private var player
    @Environment(\.palette) private var palette

    @AppStorage(HomeLayoutStore.startOnLibraryKey) private var startOnLibrary = false
    @State private var selection: AppTab =
        UserDefaults.standard.bool(forKey: HomeLayoutStore.startOnLibraryKey) ? .library : .home
    private var clubs = ClubsAvailability.shared
    private var connectivity = Connectivity.shared
    @State private var addSheetPresented = false
    @State private var reselect = TabReselect()
    // One navigation path per tab, owned here rather than by each tab root:
    // whether the bottom bar is up is a question about the *selected* stack,
    // and this is the only view that knows which stack that is.
    @State private var paths = TabPaths()

    /// Whether an immersive detail screen is up.
    ///
    /// Derived from the navigation path rather than that screen's own
    /// `onAppear` / `onDisappear`, because a `NavigationStack` fires the
    /// latter only once the pop has *finished*: the bar used to sit out the
    /// whole transition and only then spring back, which read as a lag on
    /// every exit. A bound path moves the instant the pop is committed, so
    /// the bar now returns alongside the screen sliding away.
    private var isImmersiveDetail: Bool {
        paths[selection].hidesTabBar
    }

    /// The tabs the bar holds, which the temporary "Start on Library" toggle changes.
    private var bar: [AppTab] { AppTab.bar(startOnLibrary: startOnLibrary) }

    @Environment(\.sideBarEdge) private var sideBarEdge
    /// Where the system puts its tab bar, as a tab's content reports it.
    @State private var systemBarPlacement: TabBarPlacement?

    /// Whether the system's tab bar is shown instead of `OmnibusTabBar`:
    /// wherever the system draws its own regardless of `.hidden` — down the
    /// side (iPhone Duo) or across the top (iPad) — rather than stacking ours
    /// on it. Only a bottom bar hides, which is the compact iPhone's.
    private var usesSystemBar: Bool {
        sideBarEdge != nil || (systemBarPlacement.map { $0 != .bottomBar } ?? false)
    }

    /// A tab's root, with the probe for where the bar sits and the push into its own stack.
    private func tabRoot(_ tab: AppTab, _ root: some View) -> some View {
        root
            .background { TabBarPlacementProbe { systemBarPlacement = $0 } }
            // Bound to `tab`, so an answer that lands after a tab switch goes to the stack of the tab that
            // asked, not necessarily the screen that did; a page already on top isn't pushed again.
            .environment(\.openDestination) { if paths[tab].last != $0 { paths[tab].append($0) } }
    }

    @ViewBuilder
    private func content(of tab: AppTab) -> some View {
        switch tab {
        case .home:
            tabRoot(.home, HomeView(path: $paths.home, isSelected: selection == .home))
        case .library:
            tabRoot(.library, LibraryView(addSheetPresented: $addSheetPresented, path: $paths.library, isSelected: selection == .library))
        case .search:
            tabRoot(.search, SearchTab(path: $paths.search))
        case .stats:
            tabRoot(.stats, StatsView(path: $paths.stats))
        case .you:
            tabRoot(.you, AccountView(path: $paths.you))
        }
    }

    /// The selection the system bar drives, which reports a tap on the open tab as a reselect.
    private var tabSelection: Binding<AppTab> {
        Binding(
            get: { selection },
            set: { tab in
                if tab == selection { reselect.fire(tab) } else { selection = tab }
            }
        )
    }

    var body: some View {
        // Titled and iconed for the system's own bar, for where it takes over.
        TabView(selection: tabSelection) {
            ForEach(bar, id: \.self) { tab in
                Tab(tab.label, systemImage: tab.icon, value: tab) {
                    content(of: tab)
                }
            }
        }
        // `TabView` keeps tab state and lazy loading; only its chrome is
        // replaced. Hiding the bar and insetting our own is what lets the mini
        // player sit directly above the tabs as one block. A side or top bar
        // stays the system's: that is where every app's tabs live there.
        .toolbar(usesSystemBar ? .automatic : .hidden, for: .tabBar)
        .tint(usesSystemBar ? palette.accentColor : nil)
        // Beside the system's bar the mini player takes the system's slot for
        // it, a glass capsule placed for that bar's shape: a full-width dock
        // took a fifth of a folded phone held sideways.
        .tabViewBottomAccessory(isEnabled: usesSystemBar && player.isActive && !isImmersiveDetail) {
            MiniPlayerBar(inAccessory: true)
        }
        .safeAreaInset(edge: .bottom, spacing: 0) {
            // An immersive detail screen owns the bottom edge — its action
            // bar sits where the tabs do — so the whole block steps aside
            // while one is up. Audio keeps playing; the mini player returns
            // with the bar on pop.
            if !isImmersiveDetail && !usesSystemBar {
                VStack(spacing: 0) {
                    if player.isActive {
                        MiniPlayerBar()
                            .transition(.move(edge: .bottom).combined(with: .opacity))
                    }
                    OmnibusTabBar(tabs: bar, selection: $selection) { tab in
                        reselect.fire(tab)
                    }
                }
                .animation(Motion.glide, value: player.isActive)
                .transition(.move(edge: .bottom).combined(with: .opacity))
            }
        }
        .animation(Motion.glide, value: isImmersiveDetail)
        // The keyboard belongs over the tab bar, not under it. Has to sit on
        // the modified view — on the inset's content it is a no-op (#2102).
        .ignoresSafeArea(.keyboard, edges: .bottom)
        .environment(reselect)
        .sheet(isPresented: $addSheetPresented) {
            AddBooksSheet()
        }
        .fullScreenCover(item: readerBinding) { session in
            // The shared EPUB > CBZ > PDF ladder: a comic-only book gets the
            // native pager, a PDF-only book the PDFKit reader, everything
            // else the epub.js host. A book carrying an EPUB keeps it as its
            // primary read, matching the web and the server's `/file`
            // resolution.
            if session.book.opensAsComic {
                ComicReaderView(book: session.book)
            } else if session.book.opensAsPDF {
                PDFReaderView(book: session.book)
            } else {
                ReaderView(book: session.book)
            }
        }
        .fullScreenCover(item: playerBinding) { session in
            PlayerView(book: session.book, fileID: session.fileID)
        }
        // Presented here rather than at each Read/Listen button: the surfaces
        // being refused live above the tabs, and every entry point into them
        // goes through `Presentation`.
        .alert(item: unavailableBinding) { unavailable in
            Alert(
                title: Text(unavailable.heading),
                message: Text(unavailable.message),
                dismissButton: .default(Text("OK"))
            )
        }
        // Whether clubs are on is the server's to say; asked on launch and whenever it comes back.
        // You's Clubs row follows the answer, and a club screen left open is closed.
        .task { await clubs.probe() }
        .onChange(of: connectivity.isOnline) { _, online in
            if online { Task { await clubs.probe() } }
        }
        .onChange(of: clubs.isAvailable) { _, available in
            guard !available else { return }
            for tab in AppTab.allCases {
                if let first = paths[tab].firstIndex(where: \.isClubScreen) { paths[tab].removeSubrange(first...) }
            }
        }
        .onChange(of: startOnLibrary) { _, _ in
            if !bar.contains(selection) { selection = bar.first ?? .library }
        }
        .onChange(of: Presentation.shared.requestedTab) { _, tab in
            guard let tab else { return }
            Presentation.shared.requestedTab = nil
            paths[tab] = []
            selection = tab
        }
        #if DEBUG
        // `initial`: a link that arrived during launch is waiting when this mounts.
        .onChange(of: DebugScreenLink.shared.pending, initial: true) { _, route in
            guard let route else { return }
            DebugScreenLink.shared.pending = nil
            let placed = route.placed(onBar: bar)
            selection = placed.tab
            paths[placed.tab] = placed.path
        }
        #endif
    }

    private var unavailableBinding: Binding<UnavailableBook?> {
        Binding(
            get: { Presentation.shared.unavailable },
            set: { Presentation.shared.unavailable = $0 }
        )
    }

    // The reader and the full-screen player are app-global presentations —
    // they can be launched from any tab, so they live above the TabView.
    private var readerBinding: Binding<ReaderSession?> {
        Binding(
            get: { Presentation.shared.reader },
            set: { Presentation.shared.reader = $0 }
        )
    }

    private var playerBinding: Binding<ReaderSession?> {
        Binding(
            get: { Presentation.shared.player },
            set: { Presentation.shared.player = $0 }
        )
    }
}

/// Reads `tabBarPlacement`, which is only set inside a tab's content.
private struct TabBarPlacementProbe: View {
    let report: (TabBarPlacement?) -> Void

    @Environment(\.tabBarPlacement) private var placement

    var body: some View {
        Color.clear.onChange(of: placement, initial: true) { _, placement in
            report(placement)
        }
    }
}

/// Broadcasts "the tab you're already on was tapped again".
///
/// Tapping the current tab is the standard iOS gesture for returning to that
/// tab's root; the bar previously swallowed it, stranding you in a pushed
/// screen with no way back but the back button.
@Observable
@MainActor
final class TabReselect {
    private(set) var token = 0
    private(set) var tab: AppTab?

    func fire(_ tab: AppTab) {
        self.tab = tab
        token &+= 1
    }
}

/// A book opened into an immersive surface.
struct ReaderSession: Identifiable, Equatable {
    let book: Book
    /// The audiobook file to open, when a specific one was chosen or
    /// resumed. `nil` lets the player resolve it (saved position, then the
    /// server default). Reader sessions never set it.
    var fileID: Int64?
    var id: String { book.uuid }
}

/// Global presentation state for the two full-screen surfaces. Kept out of
/// `AppState` so a reader open doesn't invalidate every view observing auth.
@Observable
@MainActor
final class Presentation {
    static let shared = Presentation()

    var reader: ReaderSession?
    var player: ReaderSession?

    /// Bumped once a reading or listening session has *persisted* its final
    /// position. Surfaces that show resume state observe this instead of
    /// reacting to dismissal — the reader writes its last position from an
    /// `onDisappear` task, so anything keyed on the dismissal itself refreshes
    /// before the write lands and reads back the previous book.
    private(set) var progressToken = 0

    func noteProgressPersisted() {
        progressToken &+= 1
    }

    /// A tab something behind a sheet needs the reader on. Taken and cleared by
    /// the tab view, the only thing that knows which tab is up.
    var requestedTab: AppTab?

    /// A sort the Library should open in, set by Home's Library widget; taken and cleared by the Library.
    var requestedLibrarySort: LibrarySortPreference?

    /// Whether Search should come up with its field ready to type in, set by Home's Search widget; taken by Search.
    var searchFocusRequested = false

    /// Whether Requests should come up with the Request a book sheet, set by Home's Requests widget; taken by Requests.
    var requestSheetRequested = false

    /// Opens Requests with the sheet asked for first, so Requests finds the ask when it appears.
    func openRequests(withSheet open: () -> Void) {
        requestSheetRequested = true
        open()
    }

    /// Whether Requests should put the sheet up now; the ask is cleared either way, so it never waits for a later visit.
    func takeRequestSheet(canAdd: Bool) -> Bool {
        defer { requestSheetRequested = false }
        return requestSheetRequested && canAdd
    }

    /// A book the reader or player was asked for and can't have. Presented as
    /// an alert rather than opened, so the answer arrives on the tap instead of
    /// as a spinner that never resolves.
    var unavailable: UnavailableBook?

    func openReader(_ book: Book) {
        guard DownloadManager.shared.canOpen(book, kind: .ebook) else {
            unavailable = UnavailableBook(title: book.displayTitle, kind: .ebook)
            // A place asked for in this book must not wait for the next one opened.
            ReaderBridge.shared.pendingCFI = nil
            return
        }
        player = nil
        reader = ReaderSession(book: book)
    }

    func openPlayer(_ book: Book, fileID: Int64? = nil) {
        guard DownloadManager.shared.canOpen(book, kind: .audio) else {
            unavailable = UnavailableBook(title: book.displayTitle, kind: .audio)
            return
        }
        reader = nil
        player = ReaderSession(book: book, fileID: fileID)
    }
}

/// A book that can't be opened, and why.
struct UnavailableBook: Identifiable, Equatable {
    let title: String
    let kind: DownloadKind

    var id: String { "\(title):\(kind.rawValue)" }

    var heading: String {
        kind == .audio ? "Can't play offline" : "Can't read offline"
    }

    var message: String {
        let noun = kind == .audio ? "audiobook" : "book"
        return """
            “\(title)” isn't downloaded to this device, and the server can't be \
            reached. Connect to the internet to stream it, or download the \
            \(noun) while you're online to read it anywhere.
            """
    }
}

/// Routes a `Destination` to its screen. Attached once per NavigationStack.
struct DestinationRouter: ViewModifier {
    func body(content: Content) -> some View {
        content.navigationDestination(for: Destination.self) { destination in
            switch destination {
            case let .book(uuid):
                // A link can replace the book at this place in the stack; the
                // page's state belongs to the book it was opened on.
                BookDetailView(uuid: uuid)
                    .id(uuid)
            case let .author(id):
                AuthorDetailView(id: id)
            case let .series(id):
                SeriesDetailView(id: id)
            case .seriesIndex:
                SeriesIndexView()
            case .stats:
                StatsView(path: .constant([]), stacked: false)
            case .shelves:
                ShelvesView()
            case let .shelf(id):
                ShelfDetailView(id: id)
            case .wishlists:
                WishlistsView()
            case .requests:
                RequestsView()
            case let .bookRequest(uuid):
                BookRequestView(uuid: uuid)
                    .id(uuid)
            case .tags:
                TaxonomyCloudView(facet: .tag)
            case let .tag(name):
                SearchResultsView(facet: .tag, name: name)
            case .genres:
                TaxonomyCloudView(facet: .genre)
            case let .genre(name):
                SearchResultsView(facet: .genre, name: name)
            case .settings:
                SettingsView()
            case .notifications:
                NotificationsView()
            case .publicServerURL:
                PublicServerURLView()
            case .reviewLinks:
                ReviewLinksView()
            case .readingGoals:
                ReadingGoalsView()
            case .statsExclusions:
                StatsExclusionsView()
            case .downloads:
                DownloadsView()
            case .authorsIndex:
                AuthorsView()
            case let .authorsMatching(query):
                AuthorsView(filter: query)
            case let .seriesMatching(query):
                SeriesIndexView(filter: query)
            case let .taxonomyMatching(facet, query, total):
                TaxonomyMatchesView(facet: facet, query: query, total: total)
            case let .searchResults(query):
                SearchResultsView(query: query, title: "“\(query)”")
            case let .householdReviews(uuid):
                HouseholdReviewsView(uuid: uuid)
            case .clubs:
                ClubsView()
            case let .club(id):
                ClubDetailView(id: id)
                    .id(id)
            case let .clubList(route):
                ClubListScreen(route: route)
            }
        }
    }
}

extension View {
    func withDestinations() -> some View {
        modifier(DestinationRouter())
    }
}
