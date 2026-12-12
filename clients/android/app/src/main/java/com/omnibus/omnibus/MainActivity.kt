package com.omnibus.omnibus

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import com.omnibus.omnibus.feature.audiobook.player.PlayerRoute
import com.omnibus.omnibus.feature.audiobook.player.PlayerScreen
import com.omnibus.omnibus.feature.auth.ui.LoginScreen
import com.omnibus.omnibus.feature.auth.ui.LoginScreenAction
import com.omnibus.omnibus.feature.auth.ui.LoginScreenMode
import com.omnibus.omnibus.feature.auth.ui.LoginScreenRoute
import com.omnibus.omnibus.feature.auth.ui.ReSignInRoute
import com.omnibus.omnibus.feature.configuration.ui.ServerConfigurationScreen
import com.omnibus.omnibus.feature.configuration.ui.ServerConfigurationScreenAction
import com.omnibus.omnibus.feature.configuration.ui.ServerConfigurationScreenRoute
import com.omnibus.omnibus.feature.libraries.add.AddLibraryConnectRoute
import com.omnibus.omnibus.feature.libraries.add.AddLibrarySignInRoute
import com.omnibus.omnibus.feature.libraries.add.closeAddLibrary
import com.omnibus.omnibus.feature.libraries.add.closeAddLibrarySignIn
import com.omnibus.omnibus.feature.libraries.add.finishAddingLibrary
import com.omnibus.omnibus.feature.libraries.add.openAddLibrary
import com.omnibus.omnibus.feature.libraries.add.openAddLibrarySignIn
import com.omnibus.omnibus.feature.libraries.add.switchFromAddLibrary
import com.omnibus.omnibus.feature.libraries.switcher.LibrarySwitcherSheet
import com.omnibus.omnibus.feature.libraries.switching.SwitchingRoute
import com.omnibus.omnibus.feature.libraries.switching.SwitchingScreen
import com.omnibus.omnibus.feature.libraries.switching.openRemoveActive // #374
import com.omnibus.omnibus.feature.reader.ui.ReaderRoute
import com.omnibus.omnibus.feature.reader.ui.ReaderScreen
import com.omnibus.omnibus.feature.scan.ScanRoute
import com.omnibus.omnibus.feature.scan.ScanScreen
import com.omnibus.omnibus.feature.shell.ui.SignedInShellRoute
import com.omnibus.omnibus.feature.shell.ui.SignedInShellScreen
import com.omnibus.omnibus.ui.components.LaunchScreen
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        // Must run before super.onCreate. The system splash is only the launch ground; LaunchScreen
        // takes over from it (see LaunchScreen), so it is not held while loading.
        installSplashScreen()
        super.onCreate(savedInstanceState)

        enableEdgeToEdge()
        setContent {
            val startDestination by viewModel.startDestination.collectAsState()
            val isSignedIn by viewModel.isSignedIn.collectAsState()
            val reSignInLibraryId by viewModel.reSignInLibraryId.collectAsState() // #372
            val signOutHeld by viewModel.signOutHeld.collectAsState()
            // The finished sentence for the account a removal deleted, or null. The Library tab and sign-in show it.
            val notice = viewModel.deletedAccountNotice.collectAsState().value
                ?.let { stringResource(R.string.libraries_delete_account_notice, it) }

            val destination = startDestination
            val startRoute: NavKey? = when (destination) {
                StartDestination.Loading -> null
                StartDestination.ServerConfiguration -> ServerConfigurationScreenRoute
                StartDestination.Login -> LoginScreenRoute
                StartDestination.SignedIn -> SignedInShellRoute
                is StartDestination.ReSignIn -> ReSignInRoute(destination.libraryId) // #372
                is StartDestination.SwitchOpening -> SwitchingRoute(
                    toLibraryId = destination.pending.libraryId,
                    kind = destination.pending.kind,
                    atOpening = true,
                )
            }

            OmnibusTheme {
                if (startRoute == null) {
                    LaunchScreen()
                } else {
                    OmnibusNavigation(
                        startRoute = startRoute,
                        isSignedIn = isSignedIn,
                        reSignInLibraryId = reSignInLibraryId,
                        signOutHeld = signOutHeld,
                        notice = notice,
                        onNoticeShown = viewModel::deletedAccountNoticeShown,
                    )
                }
            }
        }
    }
}

@Composable
private fun OmnibusNavigation(
    startRoute: NavKey,
    isSignedIn: Boolean?,
    reSignInLibraryId: String?,
    signOutHeld: Boolean,
    notice: String?,
    onNoticeShown: () -> Unit,
) {
    // Saveable, so after rotation or process death the restored stack wins over startRoute.
    val backstack = rememberNavBackStack(startRoute)
    // A book the scanner's "View book" chose, for the shell to open on its Library tab.
    var pendingScannedBook by rememberSaveable { mutableStateOf<String?>(null) }

    RootNavDisplay(
        backstack = backstack,
        isSignedIn = isSignedIn,
        reSignInLibraryId = reSignInLibraryId,
        signOutHeld = signOutHeld,
        entryProvider = entryProvider {
            entry<ServerConfigurationScreenRoute> {
                ServerConfigurationScreen(onAction = { action ->
                    when (action) {
                        is ServerConfigurationScreenAction.ServerConfigurationSaved -> {
                            backstack.removeLastOrNull()
                            backstack.add(LoginScreenRoute)
                        }
                    }
                })
            }
            entry<LoginScreenRoute> {
                // The notice is for this sign-in only: signing in or choosing another server ends it, so the shell
                // never shows it a second time.
                LoginScreen(notice = notice, onAction = { action ->
                    when (action) {
                        is LoginScreenAction.Login -> {
                            onNoticeShown()
                            // Add before removing so the back stack is never empty.
                            backstack.add(SignedInShellRoute)
                            backstack.removeAll { it != SignedInShellRoute }
                        }

                        is LoginScreenAction.ChangeServer -> {
                            onNoticeShown()
                            backstack.removeLastOrNull()
                            backstack.add(ServerConfigurationScreenRoute)
                        }
                    }
                })
            }
            entry<SignedInShellRoute> {
                SignedInShellScreen(
                    onOpenReader = { uuid, cfi -> backstack.openReader(uuid, cfi) },
                    onOpenPlayer = { uuid, fileId, seconds -> backstack.openPlayer(uuid, fileId, seconds) },
                    onOpenScanner = { backstack.openScanner() },
                    pendingScannedBook = pendingScannedBook,
                    onPendingScannedBookOpened = { pendingScannedBook = null },
                    onSwitchLibrary = { backstack.openSwitching(it) },
                    onAddLibrary = { backstack.openAddLibrary() },
                    onRemoveActiveLibrary = { backstack.openRemoveActive(it) }, // #374
                    onDeleteActiveAccount = { backstack.openRemoveActive(it, accountDeleted = true) },
                    notice = notice,
                    onNoticeShown = onNoticeShown,
                )
            }
            entry<SwitchingRoute> { key ->
                SwitchingScreen(
                    route = key,
                    onLeave = { backstack.closeSwitching(key) },
                    // #372: a switch to a signed-out library ends on its re-sign-in screen, not the shell.
                    onOpened = { backstack.finishOpening(reSignInLibraryId.takeIf { isSignedIn == false }) },
                )
            }
            // #372 Re-sign-in for the active, signed-out library, with the switcher hosted above it.
            entry<ReSignInRoute> { key ->
                var showSwitcher by rememberSaveable { mutableStateOf(false) }
                LoginScreen(mode = LoginScreenMode.ReSignIn(key.libraryId), onAction = { action ->
                    when (action) {
                        // Leaves exactly the shell, as a sign-in from the Login screen does (R7).
                        is LoginScreenAction.Login -> backstack.finishOpening()
                        is LoginScreenAction.SwitchLibrary -> showSwitcher = true
                    }
                })
                if (showSwitcher) {
                    LibrarySwitcherSheet(
                        onDismiss = { showSwitcher = false },
                        onSwitchTo = { backstack.openSwitching(it) },
                        onAddLibrary = { backstack.openAddLibrary() },
                        showManageLibraries = false, // #372: Manage libraries opens in the shell, not from here
                    )
                }
            }
            // #371 Connect in adding mode, over the shell. Back and Close both leave it.
            entry<AddLibraryConnectRoute> {
                ServerConfigurationScreen(isAdding = true, onAction = { action ->
                    when (action) {
                        is ServerConfigurationScreenAction.Close -> backstack.closeAddLibrary()
                        is ServerConfigurationScreenAction.Connected -> backstack.openAddLibrarySignIn(action.address)
                        is ServerConfigurationScreenAction.SwitchTo -> backstack.switchFromAddLibrary(action.library)
                        is ServerConfigurationScreenAction.ServerConfigurationSaved -> Unit
                    }
                })
            }
            // #371 Sign-in in adding mode: the address being added, with Connect under it.
            entry<AddLibrarySignInRoute> { key ->
                LoginScreen(mode = LoginScreenMode.Adding(key.address), onAction = { action ->
                    when (action) {
                        is LoginScreenAction.LibraryAdded -> backstack.finishAddingLibrary(action.libraryId)
                        is LoginScreenAction.ChangeServer -> backstack.closeAddLibrarySignIn(key)
                        is LoginScreenAction.Login -> Unit
                    }
                })
            }
            entry<ScanRoute> {
                ScanScreen(
                    onClose = { backstack.closeScanner() },
                    onViewBook = { uuid ->
                        // Set before popping: the shell recomposes when the scanner leaves, and consumes the uuid once.
                        pendingScannedBook = uuid
                        backstack.closeScanner()
                    },
                )
            }
            entry<ReaderRoute> { key ->
                ReaderScreen(
                    bookUuid = key.bookUuid,
                    startCfi = key.startCfi,
                    onClose = { backstack.closeReader(key) },
                    onOpenPlayer = { uuid -> backstack.openPlayer(uuid, null) },
                )
            }
            entry<PlayerRoute> { key ->
                PlayerScreen(
                    bookUuid = key.bookUuid,
                    bookFileId = key.bookFileId,
                    positionSeconds = key.positionSeconds,
                    onClose = { backstack.closePlayer(key) },
                    onOpenReader = { uuid, cfi ->
                        backstack.closePlayer(key)
                        backstack.openReader(uuid, cfi)
                    },
                )
            }
        },
    )
}
