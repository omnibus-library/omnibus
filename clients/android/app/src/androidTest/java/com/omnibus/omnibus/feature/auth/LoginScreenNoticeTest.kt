package com.omnibus.omnibus.feature.auth

import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.omnibus.omnibus.R
import com.omnibus.omnibus.feature.auth.ui.LoginContent
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Rule
import org.junit.Test

class LoginScreenNoticeTest {

    @get:Rule
    val rule = createComposeRule()

    private fun string(id: Int): String = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private fun show(notice: String?) {
        rule.setContent {
            OmnibusTheme(darkTheme = true) {
                LoginContent(
                    modifier = Modifier,
                    uiState = LoginUIState(serverAddress = "https://books.example.org"),
                    onSignIn = { _, _ -> },
                    onRegister = { _, _ -> },
                    onChangeServer = {},
                    notice = notice,
                )
            }
        }
    }

    // Scenario: account-deletion › Deleting from the only library
    // Scenario: account-deletion › Successful deletion on a phone
    @Test
    fun showsTheNoticeAboveTheSignInForm() {
        show(notice = "Your account on Home Library was deleted.")

        rule.onNodeWithText("Your account on Home Library was deleted.").assertIsDisplayed()
        rule.onNodeWithText(string(R.string.login_title)).assertIsDisplayed()
    }

    @Test
    fun showsNoNoticeWhenThereIsNone() {
        show(notice = null)

        rule.onNodeWithText(string(R.string.login_title)).assertIsDisplayed()
        rule.onAllNodesWithText("was deleted", substring = true).assertCountEquals(0)
    }
}
