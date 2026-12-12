package com.omnibus.omnibus.feature.libraries.deleteaccount

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.omnibus.omnibus.R
import com.omnibus.omnibus.ui.components.InlineError
import com.omnibus.omnibus.ui.components.OmnibusTextField
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.displayTextStyle
import com.omnibus.omnibus.ui.theme.monoTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle

/**
 * The dialog that deletes the reader's account on one library's server: what is removed and what stays, and the
 * password that confirms it. A refusal shows under the field. While [DeleteAccountState.Deleting], Delete account shows
 * Deleting with a spinner, Cancel is disabled, and Back and taps outside do nothing.
 *
 * @param name The library's display name, shown in the title.
 * @param host The server's host, shown in the body and in the unreachable error.
 * @param onPasswordChange Called with the new password as the reader types.
 * @param onCancel Called by Cancel, Back or a tap outside, unless the request is running.
 * @param onConfirm Called by Delete account, and by the keyboard's Go, once a password is typed.
 */
@Composable
internal fun DeleteAccountDialog(
    state: DeleteAccountState,
    name: String,
    host: String,
    onPasswordChange: (String) -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (state == DeleteAccountState.Hidden) return
    val palette = OmnibusTheme.palette
    val isDeleting = state.isDeleting
    val password = when (state) {
        is DeleteAccountState.Confirming -> state.password
        is DeleteAccountState.Deleting -> state.password
        DeleteAccountState.Hidden -> ""
    }
    val error = (state as? DeleteAccountState.Confirming)?.error
    val passwordLabel = stringResource(R.string.libraries_delete_account_password)
    AlertDialog(
        onDismissRequest = { if (!isDeleting) onCancel() },
        properties = DialogProperties(dismissOnBackPress = !isDeleting, dismissOnClickOutside = !isDeleting),
        modifier = modifier,
        title = {
            Text(
                stringResource(R.string.libraries_delete_account_title, name),
                style = displayTextStyle(24, palette.ink0),
                modifier = Modifier
                    .testTag(DeleteAccountTestTags.TITLE)
                    .semantics { heading() },
            )
        },
        text = {
            // Scrolls, so a large font or a short window never clips the password field or the buttons' reach.
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                Text(
                    stringResource(R.string.libraries_delete_account_body, host),
                    style = uiTextStyle(16, FontWeight.Normal, palette.ink1),
                )
                ConsequenceList(R.string.libraries_delete_account_removed_label, R.string.libraries_delete_account_removed)
                ConsequenceList(R.string.libraries_delete_account_stays_label, R.string.libraries_delete_account_stays)
                OmnibusTextField(
                    value = password,
                    onValueChange = onPasswordChange,
                    placeholder = passwordLabel,
                    modifier = Modifier
                        .testTag(DeleteAccountTestTags.PASSWORD)
                        .semantics {
                            contentDescription = passwordLabel
                            contentType = ContentType.Password
                        },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Go,
                    ),
                    keyboardActions = KeyboardActions(onGo = { if (state.canDelete) onConfirm() }),
                    visualTransformation = PasswordVisualTransformation(),
                )
                // A live region, so TalkBack reads a refusal when it appears.
                InlineError(
                    message = error?.text(host)?.resolve(),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                enabled = state.canDelete,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag(DeleteAccountTestTags.CONFIRM),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = palette.badText,
                    // Full strength while Deleting, so the spinner and label stay readable; dim for an empty password.
                    disabledContentColor = if (isDeleting) palette.badText else palette.badText.copy(alpha = 0.38f),
                ),
            ) {
                if (isDeleting) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            color = palette.badText,
                            strokeWidth = 2.dp,
                        )
                        Spacer(Modifier.width(Spacing.sm))
                        Text(stringResource(R.string.libraries_delete_account_deleting))
                    }
                } else {
                    Text(stringResource(R.string.libraries_delete_account_confirm))
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onCancel,
                enabled = !isDeleting,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag(DeleteAccountTestTags.CANCEL),
                colors = ButtonDefaults.textButtonColors(
                    contentColor = palette.accentText,
                    disabledContentColor = palette.accentText.copy(alpha = 0.38f),
                ),
            ) {
                Text(stringResource(R.string.libraries_delete_account_cancel))
            }
        },
        containerColor = palette.bg2,
        titleContentColor = palette.ink0,
        textContentColor = palette.ink1,
    )
}

/** One of the two lists of what the deletion removes or keeps: a small mono label over its items. */
@Composable
private fun ConsequenceList(@StringRes label: Int, @StringRes items: Int) {
    val palette = OmnibusTheme.palette
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        Text(
            stringResource(label).uppercase(),
            style = monoTextStyle(11.sp, palette.ink3).copy(letterSpacing = 1.sp),
        )
        Text(stringResource(items), style = uiTextStyle(15, FontWeight.Normal, palette.ink1))
    }
}

/** Resolves a line of the dialog's copy, which the model has already chosen. */
@Composable
private fun DeleteAccountText.resolve(): String = when (this) {
    is DeleteAccountText.Plain -> if (arg == null) stringResource(res) else stringResource(res, arg)
    is DeleteAccountText.Count -> pluralStringResource(res, count, count)
}
