package com.omnibus.omnibus.feature.auth

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.omnibus.omnibus.feature.auth.ui.LoginContent
import com.omnibus.omnibus.screenshot.Shot

/** Sign-in after the reader's account was deleted: the notice card above the form, on a phone. */
@PreviewTest
@Preview(name = "Light", widthDp = 360, heightDp = 780)
@Preview(name = "Dark", widthDp = 360, heightDp = 780, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun LoginDeletedAccountNotice() {
    Shot {
        LoginContent(
            modifier = Modifier,
            uiState = LoginUIState(serverAddress = "https://books.example.org"),
            onSignIn = { _, _ -> },
            onRegister = { _, _ -> },
            onChangeServer = {},
            notice = "Your account on Home Library was deleted.",
        )
    }
}
