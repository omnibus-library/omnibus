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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.omnibus.omnibus.R
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Radius
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.uiTextStyle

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
                .heightIn(min = DeleteAccountDefaults.MinButtonHeight),
            border = BorderStroke(DeleteAccountDefaults.ButtonBorder, palette.badText),
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = DeleteAccountDefaults.tint(palette),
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
            style = uiTextStyle(DeleteAccountDefaults.HintSize, FontWeight.Normal, palette.ink2),
        )
    }
}
