package com.omnibus.omnibus.feature.libraries.deleteaccount

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.omnibus.omnibus.R
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Radius
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.uiTextStyle

/** Test tags for deleting an account. */
internal object DeleteAccountTestTags {
    const val BUTTON = "delete-account-button"
    const val TITLE = "delete-account-title"
    const val PASSWORD = "delete-account-password"
    const val CONFIRM = "delete-account-confirm"
    const val CANCEL = "delete-account-cancel"
}

/** The values the "Delete account…" button derives from the palette. */
private object DeleteAccountButtonDefaults {
    /** The danger colour as a faint tint behind the button, so it reads as more serious than Remove library. */
    val container: Color
        @Composable get() = OmnibusTheme.palette.badText.copy(alpha = 0.12f)
}

/**
 * The "Delete account…" button on the detail screen, tinted in the danger colour, with the line under it that says
 * what it deletes.
 *
 * @param host The host of the library's server, named in the line.
 */
@Composable
internal fun DeleteAccountSection(host: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val palette = OmnibusTheme.palette
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
        OutlinedButton(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag(DeleteAccountTestTags.BUTTON),
            border = BorderStroke(1.dp, palette.badText),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = DeleteAccountButtonDefaults.container,
                contentColor = palette.badText,
            ),
            shape = RoundedCornerShape(Radius.lg),
        ) {
            Text(
                stringResource(R.string.libraries_delete_account_button),
                style = uiTextStyle(16, FontWeight.Medium, palette.badText),
            )
        }
        Text(
            stringResource(R.string.libraries_delete_account_hint, host),
            style = uiTextStyle(14, FontWeight.Normal, palette.ink2),
        )
    }
}
