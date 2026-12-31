package com.omnibus.omnibus.feature.libraries.deleteaccount

import android.content.res.Configuration
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import com.android.tools.screenshot.PreviewTest
import com.omnibus.omnibus.data.libraries.Library
import com.omnibus.omnibus.feature.libraries.manage.LibraryDetailScreenContent
import com.omnibus.omnibus.feature.libraries.manage.LibraryDetailUIState
import com.omnibus.omnibus.feature.libraries.remove.RemoveLibrarySection
import com.omnibus.omnibus.screenshot.Shot

// A fixed library, not random: the screenshots must be stable.
private val home = Library(
    id = "home",
    address = "https://books.example.org",
    name = "Home Library",
    username = "sloan",
    addedAt = 1,
    lastUsedAt = 1,
    isActive = false,
)

/** The dialog in a state, for a library named Home Library on books.example.org. */
@Composable
private fun Dialog(state: DeleteAccountState) {
    Shot {
        DeleteAccountDialog(
            state = state,
            name = "Home Library",
            host = "books.example.org",
            onPasswordChange = {},
            onCancel = {},
            onConfirm = {},
        )
    }
}

/** The dialog as it opens: what is removed and what stays, an empty password, and Delete account disabled. */
@PreviewTest
@Preview(name = "Light", widthDp = 411, heightDp = 891)
@Preview(name = "Dark", widthDp = 411, heightDp = 891, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun DeleteAccountDialogEmpty() {
    Dialog(DeleteAccountState.Confirming())
}

/** The dialog with a password typed, masked, and Delete account enabled. */
@PreviewTest
@Preview(name = "Light", widthDp = 411, heightDp = 891)
@Preview(name = "Dark", widthDp = 411, heightDp = 891, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun DeleteAccountDialogPassword() {
    Dialog(DeleteAccountState.Confirming(password = "hunter2hunter"))
}

/** The dialog after the server refused the password: the error under the field, the dialog still open. */
@PreviewTest
@Preview(name = "Light", widthDp = 411, heightDp = 891)
@Preview(name = "Dark", widthDp = 411, heightDp = 891, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun DeleteAccountDialogWrongPassword() {
    Dialog(DeleteAccountState.Confirming(password = "hunter2hunter", error = DeleteAccountError.IncorrectPassword))
}

/** The dialog while the request runs: Deleting with a progress indicator, and Cancel disabled. */
@PreviewTest
@Preview(name = "Light", widthDp = 411, heightDp = 891)
@Preview(name = "Dark", widthDp = 411, heightDp = 891, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun DeleteAccountDialogDeleting() {
    Dialog(DeleteAccountState.Deleting(password = "hunter2hunter"))
}

/** The largest font on a narrow window, where the dialog scrolls instead of clipping its lists or the field. */
@PreviewTest
@Preview(name = "LargeFontNarrow", widthDp = 320, heightDp = 640, fontScale = 2f)
@Composable
fun DeleteAccountDialogLargeFont() {
    Dialog(DeleteAccountState.Confirming(password = "hunter2hunter", error = DeleteAccountError.IncorrectPassword))
}

/** The detail with both danger sections under the address and username rows: Remove library, then Delete account. */
@PreviewTest
@Preview(name = "Light", widthDp = 411, heightDp = 891)
@Preview(name = "Dark", widthDp = 411, heightDp = 891, uiMode = Configuration.UI_MODE_NIGHT_YES)
@Composable
fun LibraryDetailDeleteAccount() {
    Shot {
        LibraryDetailScreenContent(
            uiState = LibraryDetailUIState(library = home, name = "Home Library"),
            onNameChange = {},
            onLeave = {},
            onBack = {},
            actions = {
                RemoveLibrarySection(onClick = {})
                DeleteAccountSection(host = "books.example.org", onClick = {})
            },
        )
    }
}
