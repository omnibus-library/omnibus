package com.omnibus.omnibus.feature.auth

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.omnibus.omnibus.data.libraries.Library
import com.omnibus.omnibus.feature.auth.ui.ReSignInContent
import com.omnibus.omnibus.screenshot.Shot

// A fixed library, not random: the screenshots must be stable.
private val mum = Library(
    id = "mum",
    address = "http://10.0.0.12:3000",
    name = "Mum's library",
    username = "hoon",
    addedAt = 3,
    lastUsedAt = 3,
    isActive = true,
)

/** Re-sign-in on a phone: the locked username, the session-ended line and "Switch library" under "Sign in". */
@PreviewTest
@Preview(name = "Light", widthDp = 360, heightDp = 780)
@Preview(name = "Dark", widthDp = 360, heightDp = 780, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun ReSignInPhone() {
    Shot {
        ReSignInContent(
            uiState = LoginUIState(serverAddress = mum.address),
            library = mum,
            onSignIn = { _, _ -> },
            onSwitchLibrary = {},
        )
    }
}

/** Re-sign-in on a wide window: the same form in the existing centred card, with "Switch library" inside it. */
@PreviewTest
@Preview(name = "Light", widthDp = 840, heightDp = 900)
@Preview(name = "Dark", widthDp = 840, heightDp = 900, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun ReSignInWide() {
    Shot {
        ReSignInContent(
            uiState = LoginUIState(serverAddress = mum.address),
            library = mum,
            onSignIn = { _, _ -> },
            onSwitchLibrary = {},
        )
    }
}
