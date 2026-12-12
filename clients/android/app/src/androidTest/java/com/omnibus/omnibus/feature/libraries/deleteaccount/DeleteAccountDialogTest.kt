package com.omnibus.omnibus.feature.libraries.deleteaccount

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isHeading
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.omnibus.omnibus.R
import com.omnibus.omnibus.testing.pressBack
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DeleteAccountDialogTest {

    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val name = "Home Library"
    private val host = "books.example.org"

    private fun string(res: Int, vararg args: Any): String = rule.activity.getString(res, *args)

    private fun show(
        state: DeleteAccountState,
        onPasswordChange: (String) -> Unit = {},
        onCancel: () -> Unit = {},
        onConfirm: () -> Unit = {},
    ) {
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                DeleteAccountDialog(
                    state = state,
                    name = name,
                    host = host,
                    onPasswordChange = onPasswordChange,
                    onCancel = onCancel,
                    onConfirm = onConfirm,
                )
            }
        }
    }

    // Scenario: account-deletion › Confirmation content
    @Test
    fun titleNamesTheLibraryAndIsAHeading() {
        show(DeleteAccountState.Confirming())

        rule.onNodeWithTag(DeleteAccountTestTags.TITLE).assertIsDisplayed().assert(isHeading())
        rule.onNodeWithText("Delete your account on Home Library?").assertIsDisplayed()
    }

    // Scenario: account-deletion › Confirmation content
    @Test
    fun bodyNamesTheHostAndSaysItCannotBeUndone() {
        show(DeleteAccountState.Confirming())

        rule.onNode(hasText("Your account on books.example.org is deleted", substring = true)).assertIsDisplayed()
        rule.onNode(hasText("This cannot be undone.", substring = true)).assertIsDisplayed()
    }

    // Scenario: account-deletion › Confirmation content
    @Test
    fun listsWhatIsRemovedAndWhatStays() {
        show(DeleteAccountState.Confirming())

        // The dialog scrolls, so a list below the fold on a small window is scrolled to before it is checked.
        listOf(
            "REMOVED",
            "journal and reviews",
            "clubs you own pass to the next member",
            "STAYS",
            "metadata edits and merges",
        ).forEach { text ->
            rule.onNode(hasText(text, substring = true)).performScrollTo().assertIsDisplayed()
        }
    }

    @Test
    fun passwordFieldIsMasked() {
        show(DeleteAccountState.Confirming(password = "secret"))

        rule.onNodeWithTag(DeleteAccountTestTags.PASSWORD)
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Password))
    }

    @Test
    fun typingReportsThePassword() {
        // The field is controlled, so the test holds the password the way the view model does.
        var state by mutableStateOf<DeleteAccountState>(DeleteAccountState.Confirming())
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                DeleteAccountDialog(
                    state = state,
                    name = name,
                    host = host,
                    onPasswordChange = { state = DeleteAccountState.Confirming(it) },
                    onCancel = {},
                    onConfirm = {},
                )
            }
        }

        rule.onNodeWithTag(DeleteAccountTestTags.PASSWORD).performScrollTo().performTextReplacement("hunter2")

        rule.runOnIdle { assertEquals(DeleteAccountState.Confirming("hunter2"), state) }
    }

    @Test
    fun deleteIsDisabledUntilAPasswordIsTyped() {
        show(DeleteAccountState.Confirming(password = ""))

        rule.onNodeWithTag(DeleteAccountTestTags.CONFIRM).assertIsNotEnabled()
    }

    @Test
    fun deleteFiresOnConfirmOnceWhenAPasswordIsTyped() {
        var confirms = 0
        show(DeleteAccountState.Confirming(password = "secret"), onConfirm = { confirms++ })

        rule.onNodeWithTag(DeleteAccountTestTags.CONFIRM).assertIsEnabled().performClick()
        rule.waitForIdle()

        assertEquals(1, confirms)
    }

    // Scenario: account-deletion › Reader cancels
    @Test
    fun cancelFiresOnCancelOnce() {
        var cancels = 0
        show(DeleteAccountState.Confirming(password = "secret"), onCancel = { cancels++ })

        rule.onNodeWithTag(DeleteAccountTestTags.CANCEL).performClick()
        rule.waitForIdle()

        assertEquals(1, cancels)
    }

    // Scenario: account-deletion › Reader cancels
    @Test
    fun backFiresOnCancel() {
        var cancels = 0
        var confirms = 0
        show(DeleteAccountState.Confirming(password = "secret"), onCancel = { cancels++ }, onConfirm = { confirms++ })

        rule.pressBack()
        rule.waitForIdle()

        assertEquals(1, cancels)
        assertEquals(0, confirms)
    }

    @Test
    fun aRefusalShowsUnderThePasswordField() {
        show(DeleteAccountState.Confirming("secret", DeleteAccountError.IncorrectPassword))

        rule.onNodeWithText(string(R.string.libraries_delete_account_incorrect_password))
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun aLockShowsTheWaitInMinutes() {
        show(DeleteAccountState.Confirming("secret", DeleteAccountError.Locked(minutes = 10)))

        rule.onNodeWithText(rule.activity.resources.getQuantityString(R.plurals.libraries_delete_account_locked, 10, 10))
            .performScrollTo()
            .assertIsDisplayed()
    }

    @Test
    fun anUnreachableServerNamesTheHost() {
        show(DeleteAccountState.Confirming("secret", DeleteAccountError.Unreachable))

        rule.onNodeWithText(string(R.string.login_error_unreachable, host)).performScrollTo().assertIsDisplayed()
    }

    @Test
    fun noRefusalShowsWhileNoneIsHeld() {
        show(DeleteAccountState.Confirming("secret"))

        rule.onNodeWithText(string(R.string.libraries_delete_account_incorrect_password)).assertDoesNotExist()
    }

    @Test
    fun deletingShowsDeletingAndDisablesBothButtons() {
        show(DeleteAccountState.Deleting(password = "secret"))

        rule.onNodeWithText(string(R.string.libraries_delete_account_deleting)).assertIsDisplayed()
        rule.onNodeWithTag(DeleteAccountTestTags.CONFIRM).assertIsNotEnabled()
        rule.onNodeWithTag(DeleteAccountTestTags.CANCEL).assertIsNotEnabled()
    }

    @Test
    fun deletingIgnoresEveryWayOfLeaving() {
        var cancels = 0
        var confirms = 0
        show(DeleteAccountState.Deleting(password = "secret"), onCancel = { cancels++ }, onConfirm = { confirms++ })

        rule.onNodeWithTag(DeleteAccountTestTags.CANCEL).performClick()
        rule.onNodeWithTag(DeleteAccountTestTags.CONFIRM).performClick()
        rule.pressBack()
        rule.waitForIdle()

        assertEquals(0, cancels)
        assertEquals(0, confirms)
    }
}
