package com.omnibus.omnibus.feature.shell.ui

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import com.omnibus.omnibus.R
import com.omnibus.omnibus.feature.audiobook.mini.MiniPlayerActions
import com.omnibus.omnibus.feature.audiobook.mini.MiniPlayerViewModel
import com.omnibus.omnibus.feature.audiobook.mini.shellHidesMiniPlayer
import com.omnibus.omnibus.feature.bookdetail.BookDetailDestination
import com.omnibus.omnibus.feature.bookdetail.PlaceholderTitles
import com.omnibus.omnibus.feature.bookdetail.dispatch
import com.omnibus.omnibus.feature.bookdetail.reviews.all.HouseholdReviewsRoute
import com.omnibus.omnibus.feature.bookdetail.reviews.all.HouseholdReviewsScreen
import com.omnibus.omnibus.feature.bookdetail.stub.BookDetailPlaceholderRoute
import com.omnibus.omnibus.feature.bookdetail.stub.BookDetailPlaceholderScreen
import com.omnibus.omnibus.feature.bookdetail.transition.ProvideBookCoverTransition
import com.omnibus.omnibus.feature.bookdetail.ui.BookDetailRoute
import com.omnibus.omnibus.feature.bookdetail.ui.BookDetailScreen
import com.omnibus.omnibus.data.library.LibrarySortPreference
import com.omnibus.omnibus.feature.home.HomeIntents
import com.omnibus.omnibus.feature.home.HomeScreen
import com.omnibus.omnibus.feature.libraries.manage.LibraryDetailRoute
import com.omnibus.omnibus.feature.libraries.manage.LibraryDetailScreen
import com.omnibus.omnibus.feature.libraries.manage.ManageLibrariesRoute
import com.omnibus.omnibus.feature.libraries.manage.ManageLibrariesScreen
import com.omnibus.omnibus.feature.library.ui.LibraryScreen
import com.omnibus.omnibus.feature.requests.BookRequestRoute
import com.omnibus.omnibus.feature.requests.RequestsRoute
import com.omnibus.omnibus.feature.requests.list.RequestsScreen
import com.omnibus.omnibus.feature.requests.page.BookRequestScreen
import com.omnibus.omnibus.feature.search.SearchOpen
import com.omnibus.omnibus.feature.search.facet.FacetBooksRoute
import com.omnibus.omnibus.feature.search.facet.FacetBooksScreen
import com.omnibus.omnibus.feature.search.seeall.SearchSeeAllRoute
import com.omnibus.omnibus.feature.search.seeall.SearchSeeAllScreen
import com.omnibus.omnibus.feature.search.SearchScreen
import com.omnibus.omnibus.feature.series.SeriesDetailsRoute
import com.omnibus.omnibus.feature.series.ui.SeriesDetailsScreen
import com.omnibus.omnibus.feature.shelves.detail.ShelfDetailRoute
import com.omnibus.omnibus.feature.shelves.detail.ui.ShelfDetailScreen
import com.omnibus.omnibus.feature.shelves.ui.ShelvesRoute
import com.omnibus.omnibus.feature.shelves.ui.ShelvesScreen
import com.omnibus.omnibus.feature.shell.HomeRoot
import com.omnibus.omnibus.feature.shell.LibraryRoot
import com.omnibus.omnibus.feature.shell.SearchRoot
import com.omnibus.omnibus.feature.shell.ShellNavigationLayout
import com.omnibus.omnibus.feature.shell.ShellNavigator
import com.omnibus.omnibus.feature.shell.ShellTab
import com.omnibus.omnibus.feature.shell.ShellViewModel
import com.omnibus.omnibus.feature.shell.StatsRoot
import com.omnibus.omnibus.feature.shell.YouRoot
import com.omnibus.omnibus.feature.stats.ui.StatsScreen
import com.omnibus.omnibus.feature.you.YouScreen
import com.omnibus.omnibus.feature.you.YouSection
import com.omnibus.omnibus.ui.components.OmnibusTabBarItem
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import kotlinx.serialization.Serializable

@Serializable
data object SignedInShellRoute : NavKey

/**
 * The signed-in shell: a navigation stack for the selected tab. Below 600dp it is laid out under a bottom overlay of the
 * docked mini player strip and the tab bar; from 600dp wide it sits beside a navigation rail instead.
 *
 * The shell doesn't inset itself for the keyboard, so the keyboard covers the tab bar rather than
 * lifting it. Screens that hold a text field handle the keyboard themselves.
 *
 * @param onOpenReader opens the reader for a book over the shell, at the given start CFI or the saved position when it
 *   is null. The Book Detail page reaches it through `BookDetailDestination.Reader`; the Continue card calls it too.
 * @param onOpenPlayer opens the player on the root stack, over the shell and its tab bar, at the given file and position
 *   (or the saved ones when they are null). Book Detail reaches it through `BookDetailDestination.Player`; the Continue
 *   card through the Library.
 * @param notice a finished sentence the tab the shell opens on tells the reader once, such as that an account was deleted.
 *   That is Home, or the Library tab while Start on Library is on.
 * @param onNoticeShown called once that tab has shown [notice], so the caller clears it.
 */
@Composable
fun SignedInShellScreen(
    onOpenReader: (bookUuid: String, startCfi: String?) -> Unit,
    modifier: Modifier = Modifier,
    onOpenPlayer: (bookUuid: String, bookFileId: Long?, positionSeconds: Double?) -> Unit = { _, _, _ -> },
    onOpenScanner: () -> Unit = {},
    pendingScannedBook: String? = null,
    onPendingScannedBookOpened: () -> Unit = {},
    onSwitchLibrary: (libraryId: String) -> Unit = {},
    onAddLibrary: () -> Unit = {},
    onRemoveActiveLibrary: (libraryId: String) -> Unit = {}, // #374
    onDeleteActiveAccount: (libraryId: String) -> Unit = {},
    notice: String? = null,
    onNoticeShown: () -> Unit = {},
) {
    // Nothing shows until the device says which tabs to open with, so the shell never opens on the wrong one.
    val bar by hiltViewModel<ShellViewModel>().bar.collectAsState()
    bar?.let { tabs ->
        SignedInShell(
            tabs = tabs,
            onOpenReader = onOpenReader,
            onOpenPlayer = onOpenPlayer,
            onOpenScanner = onOpenScanner,
            pendingScannedBook = pendingScannedBook,
            onPendingScannedBookOpened = onPendingScannedBookOpened,
            onSwitchLibrary = onSwitchLibrary,
            onAddLibrary = onAddLibrary,
            onRemoveActiveLibrary = onRemoveActiveLibrary,
            onDeleteActiveAccount = onDeleteActiveAccount,
            notice = notice,
            onNoticeShown = onNoticeShown,
            modifier = modifier,
        )
    }
}

@Composable
private fun SignedInShell(
    tabs: List<ShellTab>,
    onOpenReader: (bookUuid: String, startCfi: String?) -> Unit,
    onOpenPlayer: (bookUuid: String, bookFileId: Long?, positionSeconds: Double?) -> Unit,
    onOpenScanner: () -> Unit,
    pendingScannedBook: String?,
    onPendingScannedBookOpened: () -> Unit,
    onSwitchLibrary: (libraryId: String) -> Unit,
    onAddLibrary: () -> Unit,
    onRemoveActiveLibrary: (libraryId: String) -> Unit, // #374
    onDeleteActiveAccount: (libraryId: String) -> Unit,
    notice: String?,
    onNoticeShown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val navigator = rememberShellNavigator(tabs)
    val activity = LocalActivity.current

    SignedInShellContent(
        navigator = navigator,
        // Back from the first tab's root leaves the app, as it would without the shell.
        onBack = { if (!navigator.back()) activity?.finish() },
        onOpenReader = onOpenReader,
        onOpenPlayer = onOpenPlayer,
        onOpenScanner = onOpenScanner,
        pendingScannedBook = pendingScannedBook,
        onPendingScannedBookOpened = onPendingScannedBookOpened,
        onSwitchLibrary = onSwitchLibrary,
        onAddLibrary = onAddLibrary,
        onRemoveActiveLibrary = onRemoveActiveLibrary, // #374
        onDeleteActiveAccount = onDeleteActiveAccount,
        notice = notice,
        onNoticeShown = onNoticeShown,
        modifier = modifier,
    )
}

/** Creates a [ShellNavigator] for [bar] whose stacks and selection survive rotation and process death. */
@Composable
internal fun rememberShellNavigator(bar: List<ShellTab> = ShellTab.Bar): ShellNavigator {
    val stacks = ShellTab.entries.associateWith { rememberNavBackStack(it.root) }
    val selectedTab = rememberSaveable { mutableStateOf(bar.first()) }
    return remember(stacks, bar) { ShellNavigator(stacks, selectedTab, bar) }
}

@Composable
private fun SignedInShellContent(
    navigator: ShellNavigator,
    onBack: () -> Unit,
    onOpenReader: (bookUuid: String, startCfi: String?) -> Unit,
    onOpenPlayer: (bookUuid: String, bookFileId: Long?, positionSeconds: Double?) -> Unit,
    onOpenScanner: () -> Unit,
    pendingScannedBook: String?,
    onPendingScannedBookOpened: () -> Unit,
    onSwitchLibrary: (libraryId: String) -> Unit,
    onAddLibrary: () -> Unit,
    onRemoveActiveLibrary: (libraryId: String) -> Unit, // #374
    onDeleteActiveAccount: (libraryId: String) -> Unit,
    notice: String?,
    onNoticeShown: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val tabBarItems = navigator.bar.map {
        OmnibusTabBarItem(stringResource(it.label), it.icon, it.selectedIcon)
    }
    val uriHandler = LocalUriHandler.current
    val titles = PlaceholderTitles(
        checkIn = stringResource(R.string.book_detail_placeholder_check_in),
        settings = stringResource(R.string.book_detail_placeholder_settings),
    )
    val addBooksTitle = stringResource(R.string.shelf_detail_add_books)
    // Clubs, Wishlist and Series have no list screen here yet, so Home's links to them open the stand-in the other unbuilt destinations use.
    val clubsTitle = stringResource(R.string.home_widget_clubs)
    val wishlistTitle = stringResource(R.string.home_widget_wishlist)
    val seriesTitle = stringResource(R.string.home_widget_series)
    // The sort a Library widget asked the Library tab to open in, held until the Library applies it once.
    var requestedSort by remember { mutableStateOf<LibrarySortPreference?>(null) }
    // Home's Search shortcut asks the Search tab to focus its field, once.
    var focusSearch by remember { mutableStateOf(false) }
    // [asking] is the entry's own key: the tab is resolved when the link is tapped, not when the entry composed.
    val openDestination: (BookDetailDestination, NavKey) -> Unit = { destination, asking ->
        destination.dispatch(
            titles = titles,
            push = { navigator.navigateTo(it, navigator.ownerOf(asking)) },
            openReader = onOpenReader,
            openPlayer = onOpenPlayer,
            openUri = { uriHandler.openUri(it) },
        )
    }
    // Every page opened from Search lands on the stack of the entry that asked (C8).
    val openFromSearch: (SearchOpen, NavKey) -> Unit = { open, asking ->
        when (open) {
            is SearchOpen.Destination -> openDestination(open.destination, asking)
            is SearchOpen.Route -> navigator.navigateTo(open.route, navigator.ownerOf(asking))
        }
    }

    val navigationLayout = rememberShellNavigationLayout()
    val selectedIndex = navigator.bar.indexOf(navigator.selected)
    val onSelect: (Int) -> Unit = { navigator.select(navigator.bar[it]) }
    // The mini player is hidden on Book Detail (P-MINI-1).
    val showsMiniPlayer = !shellHidesMiniPlayer(navigator.backStack.lastOrNull())
    // The shell owns the mini player's state above the layout switch, so the bar and the rail share one instance (#286 R17).
    val miniPlayerViewModel: MiniPlayerViewModel = hiltViewModel()
    val miniPlayerState by miniPlayerViewModel.uiState.collectAsState()
    val miniPlayerActions = remember(miniPlayerViewModel, onOpenPlayer) {
        MiniPlayerActions(
            onExpand = { uuid -> onOpenPlayer(uuid, null, null) },
            onSkipBack = miniPlayerViewModel::onSkipBack,
            onPlayPauseToggled = miniPlayerViewModel::onPlayPauseToggled,
            onStop = miniPlayerViewModel::onStop,
        )
    }

    // "View book" on the scanner: open the book on the Library tab, once.
    LaunchedEffect(pendingScannedBook) {
        val uuid = pendingScannedBook ?: return@LaunchedEffect
        navigator.openScannedBook(uuid)
        onPendingScannedBookOpened()
    }

    // With no bar over the navigation bar the system's own scrim should stay, so only the bar layout turns it off.
    if (navigationLayout == ShellNavigationLayout.Bar) DisableNavigationBarScrim()
    ShellScaffold(
        navigationLayout = navigationLayout,
        tabs = tabBarItems,
        selectedIndex = selectedIndex,
        onSelect = onSelect,
        miniPlayer = miniPlayerState,
        miniPlayerActions = miniPlayerActions,
        showsMiniPlayer = showsMiniPlayer,
        // A new tab or a new top entry expands the strip again (#286 R7).
        collapseResetKey = navigator.selected to navigator.backStack.lastOrNull(),
        modifier = modifier.fillMaxSize(),
    ) {
        SharedTransitionLayout(Modifier.fillMaxSize()) {
            ProvideBookCoverTransition(this) {
                NavDisplay(
                    modifier = Modifier.fillMaxSize(),
                    backStack = navigator.backStack,
                    onBack = onBack,
                    // Switching tabs moves between stacks, which a slide would read as a push or pop.
                    transitionSpec = { fadeIn() togetherWith fadeOut() },
                    popTransitionSpec = { fadeIn() togetherWith fadeOut() },
                    predictivePopTransitionSpec = { fadeIn() togetherWith fadeOut() },
                    entryDecorators = listOf(
                        rememberSaveableStateHolderNavEntryDecorator(),
                        rememberViewModelStoreNavEntryDecorator(),
                    ),
                    entryProvider = entryProvider {
                        entry<HomeRoot> {
                            ShellPaddedEntry {
                                HomeScreen(
                                    HomeIntents(
                                        onOpenReader = { onOpenReader(it, null) },
                                        onOpenPlayer = { uuid, fileId -> onOpenPlayer(uuid, fileId, null) },
                                        onOpenBook = { navigator.navigateTo(BookDetailRoute(it), ShellTab.Home) },
                                        onOpenLibrary = { navigator.openAtRoot(ShellTab.Library) },
                                        onOpenLibrarySorted = {
                                            requestedSort = it
                                            navigator.openAtRoot(ShellTab.Library)
                                        },
                                        onOpenRequests = { navigator.navigateTo(RequestsRoute, ShellTab.Home) },
                                        onOpenRequest = { navigator.navigateTo(BookRequestRoute(it), ShellTab.Home) },
                                        onOpenClubs = { navigator.navigateTo(BookDetailPlaceholderRoute(clubsTitle), ShellTab.Home) },
                                        onOpenStats = { navigator.navigateTo(StatsRoot, ShellTab.Home) },
                                        onOpenShelves = { navigator.navigateTo(ShelvesRoute, ShellTab.Home) },
                                        onOpenShelf = { navigator.navigateTo(ShelfDetailRoute(it), ShellTab.Home) },
                                        onOpenWishlist = { navigator.navigateTo(BookDetailPlaceholderRoute(wishlistTitle), ShellTab.Home) },
                                        onOpenSeriesList = { navigator.navigateTo(BookDetailPlaceholderRoute(seriesTitle), ShellTab.Home) },
                                        onOpenSeries = { id, name -> navigator.navigateTo(SeriesDetailsRoute(id, name), ShellTab.Home) },
                                        onOpenSearch = {
                                            focusSearch = true
                                            navigator.openAtRoot(ShellTab.Search)
                                        },
                                        onOpenScanner = onOpenScanner,
                                    ),
                                    notice = notice,
                                    onNoticeShown = onNoticeShown,
                                )
                            }
                        }
                        // The Library fills the window and reads the insets itself, so it takes no wrapper.
                        entry<LibraryRoot> {
                            LibraryScreen(
                                onOpenBook = { navigator.navigateTo(BookDetailRoute(it), ShellTab.Library) },
                                onOpenReader = { onOpenReader(it, null) },
                                onOpenPlayer = { uuid, fileId -> onOpenPlayer(uuid, fileId, null) },
                                onOpenSeries = { id, name -> navigator.navigateTo(SeriesDetailsRoute(id, name), ShellTab.Library) },
                                onOpenShelves = { navigator.navigateTo(ShelvesRoute, ShellTab.Library) },
                                onOpenShelf = { navigator.navigateTo(ShelfDetailRoute(it), ShellTab.Library) },
                                onOpenScanner = onOpenScanner,
                                notice = notice,
                                onNoticeShown = onNoticeShown,
                                requestedSort = requestedSort,
                                onRequestedSortApplied = { requestedSort = null },
                            )
                        }
                        entry<BookDetailRoute> { key ->
                            ShellUnderStatusBarEntry {
                                BookDetailScreen(
                                    uuid = key.uuid,
                                    onNavigate = { openDestination(it, key) },
                                    onClose = { navigator.back(navigator.ownerOf(key)) },
                                )
                            }
                        }
                        entry<BookDetailPlaceholderRoute> { key ->
                            ShellPaddedEntry { BookDetailPlaceholderScreen(title = key.title) }
                        }
                        entry<ShelvesRoute> {
                            ShellUnderStatusBarEntry {
                                ShelvesScreen(
                                    onBack = { navigator.back() },
                                    onOpenShelf = { navigator.navigateTo(ShelfDetailRoute(it), navigator.ownerOf(ShelvesRoute)) },
                                )
                            }
                        }
                        entry<ShelfDetailRoute> { key ->
                            ShellUnderStatusBarEntry {
                                ShelfDetailScreen(
                                    shelfId = key.shelfId,
                                    onBack = { navigator.back(navigator.ownerOf(key)) },
                                    onOpenBook = { navigator.navigateTo(BookDetailRoute(it), navigator.ownerOf(key)) },
                                    onOpenSeries = { id, name ->
                                        navigator.navigateTo(SeriesDetailsRoute(id, name), navigator.ownerOf(key))
                                    },
                                    onAddBooks = {
                                        navigator.navigateTo(BookDetailPlaceholderRoute(addBooksTitle), navigator.ownerOf(key))
                                    },
                                )
                            }
                        }
                        entry<SeriesDetailsRoute>(clazzContentKey = { it.contentKey }) { key ->
                            ShellUnderStatusBarEntry {
                                SeriesDetailsScreen(
                                    seriesId = key.seriesId,
                                    name = key.name,
                                    onBack = { navigator.back(navigator.ownerOf(key)) },
                                    onOpenBook = { navigator.navigateTo(BookDetailRoute(it), navigator.ownerOf(key)) },
                                )
                            }
                        }
                        entry<BookRequestRoute> { key ->
                            ShellUnderStatusBarEntry {
                                BookRequestScreen(
                                    uuid = key.uuid,
                                    onBack = { navigator.back(navigator.ownerOf(key)) },
                                    onOpenBook = { navigator.openOrPop(BookDetailRoute(key.uuid), navigator.ownerOf(key)) },
                                )
                            }
                        }
                        entry<HouseholdReviewsRoute> { key ->
                            ShellUnderStatusBarEntry {
                                HouseholdReviewsScreen(
                                    uuid = key.uuid,
                                    onBack = { navigator.back(navigator.ownerOf(key)) },
                                )
                            }
                        }
                        entry<SearchRoot> {
                            ShellPaddedEntry {
                                SearchScreen(
                                    resetKey = navigator.reselections(ShellTab.Search),
                                    onOpen = { openFromSearch(it, SearchRoot) },
                                    focusField = focusSearch,
                                    onFieldFocused = { focusSearch = false },
                                )
                            }
                        }
                        entry<SearchSeeAllRoute> { key ->
                            ShellPaddedEntry {
                                SearchSeeAllScreen(
                                    route = key,
                                    onBack = { navigator.back(navigator.ownerOf(key)) },
                                    onOpen = { openFromSearch(it, key) },
                                )
                            }
                        }
                        entry<FacetBooksRoute> { key ->
                            ShellPaddedEntry {
                                FacetBooksScreen(
                                    route = key,
                                    onBack = { navigator.back(navigator.ownerOf(key)) },
                                    onOpen = { openFromSearch(it, key) },
                                )
                            }
                        }
                        entry<StatsRoot> {
                            ShellPaddedEntry {
                                StatsScreen(
                                    onOpenBook = { navigator.navigateTo(BookDetailRoute(it), navigator.ownerOf(StatsRoot)) },
                                )
                            }
                        }
                        entry<YouRoot> {
                            ShellPaddedEntry {
                                YouScreen(
                                    onOpenSection = { section ->
                                        when (section) {
                                            YouSection.Library -> navigator.select(ShellTab.Library)
                                            YouSection.Shelves -> navigator.navigateTo(ShelvesRoute, ShellTab.You)
                                            YouSection.Stats -> navigator.navigateTo(StatsRoot, ShellTab.You)
                                            YouSection.Requests -> navigator.navigateTo(RequestsRoute, ShellTab.You)
                                            YouSection.Series -> navigator.navigateTo(BookDetailPlaceholderRoute(seriesTitle), ShellTab.You)
                                            YouSection.Clubs -> navigator.navigateTo(BookDetailPlaceholderRoute(clubsTitle), ShellTab.You)
                                            YouSection.Wishlist -> navigator.navigateTo(BookDetailPlaceholderRoute(wishlistTitle), ShellTab.You)
                                        }
                                    },
                                    onOpenManageLibraries = { navigator.navigateTo(ManageLibrariesRoute, ShellTab.You) },
                                    onSwitchTo = onSwitchLibrary,
                                    onAddLibrary = onAddLibrary,
                                )
                            }
                        }
                        entry<RequestsRoute> {
                            ShellUnderStatusBarEntry {
                                RequestsScreen(
                                    onBack = { navigator.back(navigator.ownerOf(RequestsRoute)) },
                                    onOpenRequest = { navigator.navigateTo(BookRequestRoute(it), navigator.ownerOf(RequestsRoute)) },
                                )
                            }
                        }
                        entry<ManageLibrariesRoute> {
                            ShellUnderStatusBarEntry {
                                ManageLibrariesScreen(
                                    onBack = { navigator.back(navigator.ownerOf(ManageLibrariesRoute)) },
                                    onOpenLibrary = {
                                        navigator.navigateTo(LibraryDetailRoute(it), navigator.ownerOf(ManageLibrariesRoute))
                                    },
                                    onAddLibrary = onAddLibrary,
                                )
                            }
                        }
                        entry<LibraryDetailRoute> { key ->
                            ShellUnderStatusBarEntry {
                                LibraryDetailScreen(
                                    libraryId = key.libraryId,
                                    onBack = { navigator.back(navigator.ownerOf(key)) },
                                    onRemoveActiveLibrary = onRemoveActiveLibrary, // #374
                                    onDeleteActiveAccount = onDeleteActiveAccount,
                                )
                            }
                        }
                    },
                )
            }
        }
    }
}

@Composable
@PreviewLightDark
private fun SignedInShellScreenPreview() {
    OmnibusTheme {
        SignedInShellScreen(onOpenReader = { _, _ -> })
    }
}
