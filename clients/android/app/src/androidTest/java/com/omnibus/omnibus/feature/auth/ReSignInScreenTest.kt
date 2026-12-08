package com.omnibus.omnibus.feature.auth

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.libraries.Library
import com.omnibus.omnibus.feature.auth.ui.ReSignInContent
import com.omnibus.omnibus.feature.auth.ui.ReSignInTestTags
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ReSignInScreenTest {

    @get:Rule
    val rule = createComposeRule()

    private val mum = Library(
        id = "mum",
        address = "http://10.0.0.12:3000",
        name = "Mum's library",
        username = "hoon",
        addedAt = 1,
        lastUsedAt = 1,
        isActive = true,
    )

    private val address = "http://10.0.0.12:3000"

    private fun string(id: Int, vararg args: Any): String =
        InstrumentationRegistry.getInstrumentation().targetContext.getString(id, *args)

    private fun show(
        onSignIn: (username: String, password: String) -> Unit = { _, _ -> },
        onSwitchLibrary: (() -> Unit)? = null,
    ) {
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                ReSignInContent(
                    uiState = LoginUIState(serverAddress = address),
                    library = mum,
                    onSignIn = onSignIn,
                    onSwitchLibrary = onSwitchLibrary,
                )
            }
        }
    }

    // #372 TC-16 (AC1, AC8)
    @Test
    fun issue372_tc16_showsTheSessionEndedCopyForTheLibrary() {
        show()

        rule.onNodeWithText(string(R.string.login_title)).assertIsDisplayed()
        rule.onNodeWithText("10.0.0.12:3000").assertIsDisplayed()
        rule.onNodeWithText(string(R.string.libraries_signed_out_body, "Mum's library")).assertIsDisplayed()
    }

    // #372 TC-17 (AC2, AC6)
    @Test
    fun issue372_tc17_theUsernameIsLockedAndThereIsNoOtherWayIn() {
        show()

        rule.onNodeWithTag(ReSignInTestTags.USERNAME)
            .assertContentDescriptionContains("hoon", substring = true)
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.SetText))
            .assertHasNoClickAction()
        rule.onAllNodesWithText(string(R.string.login_register)).assertCountEquals(0)
        rule.onAllNodesWithText(string(R.string.login_change_server)).assertCountEquals(0)
    }

    // #372 TC-18 (AC2)
    @Test
    fun issue372_tc18_signInSendsTheLockedUsernameAndPassword() {
        val attempts = mutableListOf<Pair<String, String>>()
        show(onSignIn = { username, password -> attempts += username to password })

        rule.onNodeWithText(string(R.string.login_sign_in)).assertIsNotEnabled()

        rule.onNode(SemanticsMatcher.keyIsDefined(SemanticsActions.SetText)).performTextInput("secret")
        rule.onNodeWithText(string(R.string.login_sign_in)).assertIsEnabled().performClick()

        rule.runOnIdle { assertEquals(listOf("hoon" to "secret"), attempts) }
    }

    // #372 TC-19 (R8)
    @Test
    fun issue372_tc19_failuresShowTheNormalSignInMessages() {
        val uiState = mutableStateOf(LoginUIState(serverAddress = address))
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                ReSignInContent(
                    uiState = uiState.value,
                    library = mum,
                    onSignIn = { _, _ -> },
                    onSwitchLibrary = null,
                )
            }
        }

        val failures = listOf(
            LoginStatus.INVALID_CREDENTIALS to string(R.string.login_error_invalid_credentials),
            LoginStatus.TOO_MANY_ATTEMPTS to string(R.string.login_error_too_many_attempts),
            LoginStatus.SERVER_UNREACHABLE to string(R.string.login_error_unreachable, "10.0.0.12:3000"),
            LoginStatus.SERVER_ERROR to string(R.string.login_error_server),
        )
        failures.forEach { (status, message) ->
            rule.runOnIdle { uiState.value = LoginUIState(loginStatus = status, serverAddress = address) }

            rule.onNodeWithText(message).assertIsDisplayed()
        }
    }

    // #372 TC-20 (AC5, AC8)
    @Test
    fun issue372_tc20_switchLibraryShowsOnlyWithOtherLibraries() {
        var switches = 0
        val onSwitch = mutableStateOf<(() -> Unit)?>({ switches++ })
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                ReSignInContent(
                    uiState = LoginUIState(serverAddress = address),
                    library = mum,
                    onSignIn = { _, _ -> },
                    onSwitchLibrary = onSwitch.value,
                )
            }
        }

        rule.onNodeWithTag(ReSignInTestTags.SWITCH_LIBRARY)
            .assertTextEquals(string(R.string.libraries_signed_out_switch))
            .assertHasClickAction()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        rule.runOnIdle { assertEquals(1, switches) }

        rule.runOnIdle { onSwitch.value = null }
        rule.onAllNodesWithTag(ReSignInTestTags.SWITCH_LIBRARY).assertCountEquals(0)
    }
}
