package com.omnibus.omnibus.feature.libraries.manage

import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.testing.TestLifecycleOwner
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.auth.AuthDeleteAccountResult
import com.omnibus.omnibus.data.auth.AuthNewLibraryResult
import com.omnibus.omnibus.data.auth.AuthRegisterResult
import com.omnibus.omnibus.data.auth.AuthRepository
import com.omnibus.omnibus.data.auth.AuthSessionResult
import com.omnibus.omnibus.data.auth.AuthSignInResult
import com.omnibus.omnibus.data.auth.AuthSignOutResult
import com.omnibus.omnibus.data.auth.CurrentUser
import com.omnibus.omnibus.data.auth.SignOutHold
import com.omnibus.omnibus.data.libraries.Library
import com.omnibus.omnibus.data.libraries.LibrariesRepository
import com.omnibus.omnibus.data.libraries.LibraryRemoval
import com.omnibus.omnibus.data.libraries.LibrarySyncResult
import com.omnibus.omnibus.data.libraries.local.LibraryTokenStore
import com.omnibus.omnibus.feature.libraries.deleteaccount.DeleteAccountTestTags
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class LibraryDetailScreenTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val home = Library(
        id = "home",
        address = "https://books.home.lan",
        name = "Home",
        username = "hoon",
        addedAt = 1,
        lastUsedAt = 1,
        isActive = true,
    )

    private fun showDetail(
        state: LibraryDetailUIState = LibraryDetailUIState(library = home, name = "Home"),
        onNameChange: (String) -> Unit = {},
        onLeave: () -> Unit = {},
        onBack: () -> Unit = {},
    ) {
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                LibraryDetailScreenContent(
                    uiState = state,
                    onNameChange = onNameChange,
                    onLeave = onLeave,
                    onBack = onBack,
                )
            }
        }
    }

    private val nameIsEditable = SemanticsMatcher.keyIsDefined(SemanticsActions.SetText)
    private val noSetText = SemanticsMatcher.keyNotDefined(SemanticsActions.SetText)
    private val noEditableText = SemanticsMatcher.keyNotDefined(SemanticsProperties.EditableText)

    // TC-26 (R5, R13)
    @Test
    fun issue368_tc26_showsTheNameAddressAndUsernameLabelsAndTheHint() {
        showDetail()

        rule.onNodeWithText("Name").assertIsDisplayed()
        rule.onNodeWithText("Address").assertIsDisplayed()
        rule.onNodeWithText("Username").assertIsDisplayed()
        rule.onNodeWithText("Shown in your list of libraries. Leave it blank to use the address.").assertIsDisplayed()
    }

    @Test
    fun issue368_tc26_titleFollowsTheNameAndIsAHeading() {
        showDetail()

        rule.onNodeWithTag(LibraryDetailTestTags.TITLE).assertTextEquals("Home").assert(isHeading())
    }

    @Test
    fun issue368_tc26_theNameFieldIsEditable() {
        showDetail()

        rule.onNodeWithTag(LibraryDetailTestTags.NAME_FIELD).assert(nameIsEditable)
    }

    @Test
    fun issue368_tc26_theNameFieldReportsWhatIsTyped() {
        // The field is controlled, so the test holds the name the way the view model does: a fixed value would be
        // written back into the field and reported again.
        var name by mutableStateOf("Home")
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                LibraryDetailScreenContent(
                    uiState = LibraryDetailUIState(library = home, name = name),
                    onNameChange = { name = it },
                    onLeave = {},
                    onBack = {},
                )
            }
        }

        rule.onNodeWithTag(LibraryDetailTestTags.NAME_FIELD).performTextReplacement("Den")

        rule.runOnIdle { assertEquals("Den", name) }
    }

    @Test
    fun issue368_tc26_addressIsOneReadOnlyNode() {
        showDetail()

        rule.onNodeWithTag(LibraryDetailTestTags.ADDRESS)
            .assertTextEquals("Address", "https://books.home.lan")
            .assert(noSetText)
            .assert(noEditableText)
    }

    @Test
    fun issue368_tc26_usernameIsOneReadOnlyNode() {
        showDetail()

        rule.onNodeWithTag(LibraryDetailTestTags.USERNAME)
            .assertTextEquals("Username", "hoon")
            .assert(noSetText)
            .assert(noEditableText)
    }

    // TC-27 (R5)
    @Test
    fun issue368_tc27_hidesTheUsernameWhileItIsUnknown() {
        showDetail(state = LibraryDetailUIState(library = home.copy(username = null), name = "Home"))

        rule.onNodeWithTag(LibraryDetailTestTags.USERNAME).assertDoesNotExist()
        rule.onNodeWithText("Username").assertDoesNotExist()
    }

    // TC-30 (R8)
    @Test
    fun issue368_tc30_theBackArrowLeavesAfterSavingAndNotBefore() {
        val calls = mutableListOf<String>()
        showDetail(onLeave = { calls += "leave" }, onBack = { calls += "back" })

        rule.onNodeWithContentDescription(rule.activity.getString(R.string.navigation_back)).performClick()

        rule.runOnIdle { assertEquals(listOf("leave", "back"), calls) }
    }

    // TC-32 (R8)
    @Test
    fun issue368_tc32_savesWhenTheAppStops() {
        val leaves = mutableListOf<String>()
        // The screen stops with whichever lifecycle owner it is given. Stopping the activity itself would wait out
        // ActivityScenario's 45-second lifecycle timeout.
        val lifecycle = TestLifecycleOwner(Lifecycle.State.RESUMED)
        rule.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides lifecycle) {
                OmnibusTheme(darkTheme = true) {
                    LibraryDetailScreenContent(
                        uiState = LibraryDetailUIState(library = home, name = "Home"),
                        onNameChange = {},
                        onLeave = { leaves += "leave" },
                        onBack = {},
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.runOnIdle { lifecycle.currentState = Lifecycle.State.CREATED }

        rule.runOnIdle { assertEquals(listOf("leave"), leaves) }
    }

    @Test
    fun issue368_tc32_savesWhenTheContentLeavesComposition() {
        val leaves = mutableListOf<String>()
        val showing = mutableStateOf(true)
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                if (showing.value) {
                    LibraryDetailScreenContent(
                        uiState = LibraryDetailUIState(library = home, name = "Home"),
                        onNameChange = {},
                        onLeave = { leaves += "leave" },
                        onBack = {},
                    )
                }
            }
        }
        rule.waitForIdle()

        rule.runOnIdle { showing.value = false }

        rule.runOnIdle { assertEquals(listOf("leave"), leaves) }
    }

    // TC-34 (R12)
    @Test
    fun issue368_tc34_aMissingLibraryPopsOnce() {
        var backs = 0
        var leaves = 0
        showDetail(
            state = LibraryDetailUIState(isMissing = true),
            onLeave = { leaves++ },
            onBack = { backs++ },
        )

        rule.runOnIdle {
            assertEquals("The screen should leave once", 1, backs)
            assertEquals("A missing library saves nothing", 0, leaves)
        }
    }

    // #374 RA-TC-45 (R1, R2)
    @Test
    fun issue374_raTc45_confirmingTheActiveLibraryAsksForTheSwitchingScreen() {
        val calls = mutableListOf<String>()
        // Built outside the composition, as the screen's own factory would build it.
        val viewModel = LibraryDetailViewModel(
            libraryId = home.id,
            libraries = libraryListOf(home),
            persistScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
            removal = unusedRemoval(),
            auth = authAnswering(AuthDeleteAccountResult.ServerError),
            tokens = tokenStore(hasToken = true),
            signOutHold = SignOutHold(),
        )
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                LibraryDetailScreen(
                    libraryId = home.id,
                    onBack = {},
                    onRemoveActiveLibrary = { calls += it },
                    viewModel = viewModel,
                )
            }
        }

        // The library arrives from the view model's flow, so wait for the button it enables before tapping it.
        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodesWithText(rule.activity.getString(R.string.libraries_remove_button)).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText(rule.activity.getString(R.string.libraries_remove_button)).performClick()
        rule.onNodeWithText(rule.activity.getString(R.string.libraries_remove_confirm)).performClick()

        rule.runOnIdle { assertEquals(listOf(home.id), calls) }
        rule.onNodeWithText("Remove Home?").assertDoesNotExist()
    }

    /** Shows the real screen for [library], with the server answering [result] to a delete. */
    private fun showScreen(
        library: Library = home,
        result: AuthDeleteAccountResult = AuthDeleteAccountResult.ServerError,
        hasToken: Boolean = true,
        onDeleteActiveAccount: (String) -> Unit = {},
    ) {
        // Built outside the composition, as the screen's own factory would build it.
        val viewModel = LibraryDetailViewModel(
            libraryId = library.id,
            libraries = libraryListOf(library),
            persistScope = CoroutineScope(SupervisorJob() + Dispatchers.Main),
            removal = unusedRemoval(),
            auth = authAnswering(result),
            tokens = tokenStore(hasToken),
            signOutHold = SignOutHold(),
        )
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                LibraryDetailScreen(
                    libraryId = library.id,
                    onBack = {},
                    onDeleteActiveAccount = onDeleteActiveAccount,
                    viewModel = viewModel,
                )
            }
        }
    }

    // Scenario: account-deletion › Reader finds the option
    @Test
    fun offersDeleteAccountWithTheServersHostAndWhatItDeletes() {
        showScreen(home.copy(isActive = false))

        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodesWithTag(DeleteAccountTestTags.BUTTON).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag(DeleteAccountTestTags.BUTTON).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Delete account…").assertIsDisplayed()
        rule.onNode(hasText("Deletes your account on books.home.lan", substring = true)).assertIsDisplayed()
    }

    @Test
    fun saysUnderRemoveLibraryThatTheAccountStays() {
        showScreen()

        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodesWithText(rule.activity.getString(R.string.libraries_remove_button)).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNode(hasText("Your account stays.", substring = true)).performScrollTo().assertIsDisplayed()
    }

    // Scenario: account-deletion › Reader finds the option
    @Test
    fun offersDeleteAccountOnTheActiveLibraryToo() {
        showScreen(home.copy(isActive = true))

        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodesWithTag(DeleteAccountTestTags.BUTTON).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag(DeleteAccountTestTags.BUTTON).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun hidesDeleteAccountWhileTheLibraryHoldsNoToken() {
        showScreen(hasToken = false)

        // The library arrives from the view model's flow, and Remove library is the sign that it has.
        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodesWithText(rule.activity.getString(R.string.libraries_remove_button)).fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitForIdle()
        rule.onNodeWithTag(DeleteAccountTestTags.BUTTON).assertDoesNotExist()
    }

    @Test
    fun deletingTheActiveLibrarysAccountAsksForTheSwitchingScreenOnce() {
        val calls = mutableListOf<String>()
        showScreen(home.copy(isActive = true), AuthDeleteAccountResult.Deleted) { calls += it }

        rule.waitUntil(timeoutMillis = 5_000) {
            rule.onAllNodesWithTag(DeleteAccountTestTags.BUTTON).fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithTag(DeleteAccountTestTags.BUTTON).performScrollTo().performClick()
        rule.onNodeWithTag(DeleteAccountTestTags.PASSWORD).performTextInput("hunter2")
        rule.onNodeWithTag(DeleteAccountTestTags.CONFIRM).performClick()

        rule.waitUntil(timeoutMillis = 5_000) { calls.isNotEmpty() }
        rule.runOnIdle { assertEquals(listOf(home.id), calls) }
        rule.onNodeWithTag(DeleteAccountTestTags.CONFIRM).assertDoesNotExist()
    }

    /** A library list that holds [library] alone. The calls this screen never makes throw, so a stray one fails loudly. */
    private fun libraryListOf(library: Library): LibrariesRepository = object : LibrariesRepository {
        override fun getLibrariesFlow(): Flow<List<Library>> = flowOf(listOf(library))
        override fun getActiveLibraryFlow(): Flow<Library?> = error("unused")
        override suspend fun add(address: String, activate: Boolean): Library? = error("unused")
        override suspend fun remove(libraryId: String) = error("unused")
        override suspend fun setUsername(libraryId: String, username: String) = error("unused")
        override suspend fun rename(libraryId: String, name: String) = error("unused")
        override suspend fun setActive(libraryId: String) = error("unused")
        override suspend fun findByAddress(address: String): Library? = error("unused")
        override suspend fun deactivateAll() = error("unused")
    }

    /** A removal that throws on any call: the active library must not reach it from this screen. */
    private fun unusedRemoval(): LibraryRemoval = object : LibraryRemoval {
        override suspend fun sync(libraryId: String): LibrarySyncResult = error("unused")
        override suspend fun remove(libraryId: String) = error("unused")
    }

    /** A token store whose every library holds a token, or none does. Writes throw: this screen makes none for these tests. */
    private fun tokenStore(hasToken: Boolean): LibraryTokenStore = object : LibraryTokenStore {
        override fun getTokenFlow(libraryId: String): Flow<String?> = flowOf("token".takeIf { hasToken })
        override suspend fun save(libraryId: String, token: String) = error("unused")
        override suspend fun clear(libraryId: String) = error("unused")
    }

    /** An auth repository that answers [result] to a delete. Every other call throws: this screen makes none. */
    private fun authAnswering(result: AuthDeleteAccountResult): AuthRepository = object : AuthRepository {
        override val isSignedIn: Flow<Boolean> get() = error("unused")
        override val currentUser: Flow<CurrentUser?> get() = error("unused")
        override suspend fun signIn(username: String, password: String): AuthSignInResult = error("unused")
        override suspend fun register(username: String, password: String): AuthRegisterResult = error("unused")
        override suspend fun signOut(): AuthSignOutResult = error("unused")
        override suspend fun verifySession(): AuthSessionResult = error("unused")
        override suspend fun signInToNewLibrary(
            address: String,
            username: String,
            password: String,
            createAccount: Boolean,
        ): AuthNewLibraryResult = error("unused")
        override suspend fun deleteAccount(libraryId: String, password: String): AuthDeleteAccountResult = result
    }
}
