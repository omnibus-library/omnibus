package com.omnibus.omnibus.feature.auth

import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.platform.app.InstrumentationRegistry
import com.omnibus.omnibus.R
import com.omnibus.omnibus.feature.auth.ui.LoginContent
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class LoginScreenNoticeTest {

    @get:Rule
    val rule = createComposeRule()

    private val notice = "Your account on Home Library was deleted."

    private fun title(): String = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.login_title)

    private fun showWithNotice() {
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
    fun showsTheNotice() {
        showWithNotice()

        rule.onNodeWithText(notice).assertIsDisplayed()
    }

    // Scenario: account-deletion › Deleting from the only library
    @Test
    fun placesTheNoticeAboveTheSignInTitle() {
        showWithNotice()

        val noticeBottom = rule.onNodeWithText(notice).getBoundsInRoot().bottom
        val titleTop = rule.onNodeWithText(title()).getBoundsInRoot().top

        assertTrue("The notice should end above the title: $noticeBottom, $titleTop", noticeBottom <= titleTop)
    }
}
