package com.omnibus.omnibus.feature.auth.ui

import android.content.res.Configuration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.navigation3.runtime.NavKey
import com.omnibus.omnibus.R
import com.omnibus.omnibus.data.libraries.Library
import com.omnibus.omnibus.feature.auth.LoginStatus
import com.omnibus.omnibus.feature.auth.LoginUIState
import com.omnibus.omnibus.feature.auth.LoginViewModel
import com.omnibus.omnibus.feature.auth.isFailure
import com.omnibus.omnibus.feature.libraries.displayName
import com.omnibus.omnibus.ui.components.AdaptiveFormLayout
import com.omnibus.omnibus.ui.components.FilledButton
import com.omnibus.omnibus.ui.components.InlineError
import com.omnibus.omnibus.ui.components.OmnibusTextField
import com.omnibus.omnibus.ui.components.ScreenHeader
import com.omnibus.omnibus.ui.components.TextLinkButton
import com.omnibus.omnibus.ui.theme.Motion
import com.omnibus.omnibus.ui.theme.OmnibusTheme
import com.omnibus.omnibus.ui.theme.Radius
import com.omnibus.omnibus.ui.theme.Spacing
import com.omnibus.omnibus.ui.theme.monoTextStyle
import com.omnibus.omnibus.ui.theme.uiTextStyle
import kotlinx.serialization.Serializable

@Serializable
data object LoginScreenRoute : NavKey

// #372
/**
 * The re-sign-in screen for a library whose session has ended. It always signs in to the active library; [libraryId]
 * only keys the entry, so a restored stack keeps it (#372).
 */
@Serializable
data class ReSignInRoute(val libraryId: String) : NavKey

internal enum class LoginMode { LOGIN, REGISTER }

/** Test tags for the re-sign-in screen (#372). */
internal object ReSignInTestTags {
    const val USERNAME = "re-sign-in-username"
    const val SWITCH_LIBRARY = "re-sign-in-switch-library"
}


abstract class LoginScreenAction {
    data object Login : LoginScreenAction()
    data object ChangeServer : LoginScreenAction()

    // #371
    /** Adding a library: the sign-in saved [libraryId], which switching now switches to. */
    data class LibraryAdded(val libraryId: String) : LoginScreenAction()

    // #372
    /** "Switch library" was tapped on re-sign-in, so the switcher sheet should open. */
    data object SwitchLibrary : LoginScreenAction()
}

/**
 * Which sign-in this is (C14). [SignIn] signs in to the saved server. [Adding] signs in to [address], a library that
 * isn't saved yet (#371), and adds it. [ReSignIn] signs in again to the active library, whose session has ended and
 * whose username is locked (#372). Sealed, so every `when` over it has to decide what a new mode does.
 */
sealed interface LoginScreenMode {
    /** Signs in to the saved server. */
    data object SignIn : LoginScreenMode

    /** Signs in to [address], which isn't a saved library, and adds it as one. */
    data class Adding(val address: String) : LoginScreenMode

    // #372
    /** Signs in again to the library [libraryId] (the active one), whose session has ended. */
    data class ReSignIn(val libraryId: String) : LoginScreenMode
}

/**
 * The sign-in screen. [notice] is a finished sentence shown above the form until the caller stops passing it, such as
 * that the account on this server was deleted.
 */
@Composable
fun LoginScreen(
    onAction: (LoginScreenAction) -> Unit,
    mode: LoginScreenMode = LoginScreenMode.SignIn,
    modifier: Modifier = Modifier,
    notice: String? = null,
    viewModel: LoginViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsState()
    val currentAction by rememberUpdatedState(onAction)

    // The ViewModel can outlive this entry, so only act on LOGGED_IN results from a sign-in made during this visit.
    var awaitingLogin by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(uiState.loginStatus, awaitingLogin, mode) {
        when (mode) {
            LoginScreenMode.SignIn -> when (uiState.loginStatus) {
                LoginStatus.LOGGED_IN -> if (awaitingLogin) {
                    awaitingLogin = false
                    currentAction(LoginScreenAction.Login)
                }

                LoginStatus.MISSING_SERVER_CONFIG -> currentAction(LoginScreenAction.ChangeServer)
                else -> {
                    /* do nothing specific */
                }
            }

            // #371 An added library's address is set, so the missing-server state can't occur here.
            is LoginScreenMode.Adding -> {
                val added = uiState.addedLibraryId
                if (uiState.loginStatus == LoginStatus.LOGGED_IN && awaitingLogin && added != null) {
                    awaitingLogin = false
                    currentAction(LoginScreenAction.LibraryAdded(added))
                }
            }

            // #372 Re-sign-in ignores a missing server: the active library has an address, and there is no Connect here.
            is LoginScreenMode.ReSignIn -> if (uiState.loginStatus == LoginStatus.LOGGED_IN && awaitingLogin) {
                awaitingLogin = false
                currentAction(LoginScreenAction.Login)
            }
        }
    }

    // #371 Adding shows the address being added, not the saved one. #372 re-sign-in shows the active library's.
    val shown = when (mode) {
        LoginScreenMode.SignIn -> uiState
        is LoginScreenMode.Adding -> uiState.copy(serverAddress = mode.address)
        is LoginScreenMode.ReSignIn -> uiState.copy(serverAddress = uiState.activeLibrary?.address ?: uiState.serverAddress)
    }

    if (mode is LoginScreenMode.ReSignIn) {
        ReSignInContent(
            modifier = modifier,
            uiState = shown,
            library = uiState.activeLibrary,
            onSignIn = { username, password ->
                awaitingLogin = true
                viewModel.attemptLogin(username, password)
            },
            onSwitchLibrary = if (uiState.hasOtherLibraries) {
                { currentAction(LoginScreenAction.SwitchLibrary) }
            } else {
                null
            },
        )
        return
    }

    LoginContent(
        modifier = modifier, uiState = shown,
        notice = notice,
        onSignIn = { username, password ->
            awaitingLogin = true
            when (mode) {
                LoginScreenMode.SignIn, is LoginScreenMode.ReSignIn -> viewModel.attemptLogin(username, password)
                is LoginScreenMode.Adding -> viewModel.attemptAddLibrary(mode.address, username, password)
            }
        },
        onRegister = { username, password ->
            awaitingLogin = true
            when (mode) {
                LoginScreenMode.SignIn -> viewModel.attemptRegister(username, password)
                is LoginScreenMode.Adding -> viewModel.attemptRegisterNewLibrary(mode.address, username, password)
                // Unreachable: re-sign-in shows no register row (#372).
                is LoginScreenMode.ReSignIn -> Unit
            }
        },
        onChangeServer = {
            currentAction(LoginScreenAction.ChangeServer)
        }
    )
}

/**
 * The re-sign-in screen (#372): the sign-in form with the library's username locked, the body line that says the
 * session has ended, and "Switch library" in place of "Use a different server" and "Register". It signs in with the
 * locked username through [onSignIn].
 *
 * @param uiState The sign-in state, with the active library's address as its server address.
 * @param library The active library, whose username is locked and whose name is in the body line. Null shows no name.
 * @param onSignIn Called with the locked username and the typed password.
 * @param onSwitchLibrary Called when "Switch library" is tapped. Null hides the link, when no other library is saved.
 */
@Composable
internal fun ReSignInContent(
    modifier: Modifier = Modifier,
    uiState: LoginUIState,
    library: Library?,
    onSignIn: (username: String, password: String) -> Unit,
    onSwitchLibrary: (() -> Unit)?,
) {
    LoginContent(
        modifier = modifier,
        uiState = uiState,
        onSignIn = onSignIn,
        onRegister = { _, _ -> },
        onChangeServer = {},
        lockedUsername = library?.username.orEmpty(),
        sessionEndedName = library?.displayName(),
        onSwitchLibrary = onSwitchLibrary,
    )
}

/** The sign-in form. Internal so the instrumented tests can render it with hand-built state. */
@Composable
internal fun LoginContent(
    modifier: Modifier,
    uiState: LoginUIState,
    initialMode: LoginMode = LoginMode.LOGIN,
    onSignIn: (username: String, password: String) -> Unit,
    onRegister: (username: String, password: String) -> Unit,
    onChangeServer: () -> Unit,
    lockedUsername: String? = null, // #372: re-sign-in signs in as this account, and the username can't be edited
    sessionEndedName: String? = null, // #372: the body line under the address, naming the library
    onSwitchLibrary: (() -> Unit)? = null, // #372: re-sign-in's "Switch library", in the change-server slot
    notice: String? = null, // a finished sentence above the header, such as that the account was deleted
) {
    val palette = OmnibusTheme.palette
    val haptics = LocalHapticFeedback.current
    val usernameFocusRequester = remember { FocusRequester() }
    val passwordFocusRequester = remember { FocusRequester() }

    var mode by rememberSaveable { mutableStateOf(initialMode) }
    var username by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    var showError by rememberSaveable {
        mutableStateOf(uiState.loginStatus.isFailure)
    }

    val isBusy = uiState.loginStatus == LoginStatus.AUTH_PENDING
    val signInName = lockedUsername ?: username // #372
    val canSubmit = signInName.isNotBlank() && password.isNotEmpty() && !isBusy
    val errorMessage = when (uiState.loginStatus) {
        LoginStatus.INVALID_CREDENTIALS -> stringResource(R.string.login_error_invalid_credentials)
        LoginStatus.TOO_MANY_ATTEMPTS -> when (mode) {
            LoginMode.LOGIN -> stringResource(R.string.login_error_too_many_attempts)
            LoginMode.REGISTER -> stringResource(R.string.login_error_too_many_register_attempts)
        }
        LoginStatus.SERVER_UNREACHABLE -> stringResource(
            R.string.login_error_unreachable,
            uiState.serverAddress.removePrefix("http://"),
        )
        LoginStatus.SERVER_ERROR -> stringResource(R.string.login_error_server)
        LoginStatus.USERNAME_TAKEN -> stringResource(R.string.login_error_username_taken)
        LoginStatus.REGISTRATION_DISABLED -> stringResource(R.string.login_error_registration_disabled)
        LoginStatus.INVALID_DETAILS -> stringResource(R.string.login_error_invalid_details)

        else -> null
    }.takeIf { showError && uiState.loginStatus.isFailure }

    val submit = {
        if (canSubmit) {
            when (mode) {
                LoginMode.LOGIN -> onSignIn(signInName, password)
                LoginMode.REGISTER -> onRegister(username, password)
            }
        }
    }

    // #372 A locked username leaves the password as the field to type in.
    LaunchedEffect(Unit) {
        if (lockedUsername == null) usernameFocusRequester.requestFocus() else passwordFocusRequester.requestFocus()
    }

    LaunchedEffect(uiState.loginStatus) {
        when {
            uiState.loginStatus == LoginStatus.AUTH_PENDING -> showError = false
            uiState.loginStatus == LoginStatus.LOGGED_IN ->
                haptics.performHapticFeedback(HapticFeedbackType.Confirm)

            uiState.loginStatus.isFailure -> {
                showError = true
                haptics.performHapticFeedback(HapticFeedbackType.Reject)
            }
        }
    }

    AdaptiveFormLayout(modifier = modifier) {
        if (notice != null) Notice(notice)
        Header(mode = mode, serverAddress = uiState.serverAddress, sessionEndedName = sessionEndedName)

        Column(verticalArrangement = Arrangement.spacedBy(Spacing.md)) {
            if (lockedUsername != null) {
                LockedUsernameField(lockedUsername)
            } else {
                OmnibusTextField(
                    value = username,
                    onValueChange = { username = it },
                    placeholder = stringResource(R.string.login_username_placeholder),
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.None,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Next,
                    ),
                    keyboardActions = KeyboardActions(
                        onNext = { passwordFocusRequester.requestFocus() }
                    ),
                    modifier = Modifier
                        .focusRequester(usernameFocusRequester)
                        .semantics {
                            contentType = when (mode) {
                                LoginMode.LOGIN -> ContentType.Username
                                LoginMode.REGISTER -> ContentType.NewUsername
                            }
                        },
                )
            }

            OmnibusTextField(
                value = password,
                onValueChange = { password = it },
                placeholder = stringResource(R.string.login_password_placeholder),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Go,
                ),
                keyboardActions = KeyboardActions(onGo = { submit() }),
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier
                    .focusRequester(passwordFocusRequester)
                    .semantics {
                        contentType = when (mode) {
                            LoginMode.LOGIN -> ContentType.Password
                            LoginMode.REGISTER -> ContentType.NewPassword
                        }
                    },
            )
        }

        InlineError(message = errorMessage)

        AnimatedVisibility(
            visible = mode == LoginMode.REGISTER,
            enter = fadeIn(Motion.settle()),
            exit = fadeOut(Motion.settle()),
        ) {
            Text(
                text = stringResource(R.string.login_password_requirement),
                style = uiTextStyle(12, FontWeight.Normal, palette.ink3),
            )
        }

        FilledButton(
            text = when (mode) {
                LoginMode.LOGIN -> stringResource(R.string.login_sign_in)
                LoginMode.REGISTER -> stringResource(R.string.login_create_account)
            },
            onClick = submit,
            enabled = canSubmit,
            isLoading = isBusy,
            loadingDescription = stringResource(
                when (mode) {
                    LoginMode.REGISTER -> R.string.login_creating_account
                    LoginMode.LOGIN -> R.string.login_signing_in
                },
            ),
        )

        if (lockedUsername == null) {
            Row(
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = when (mode) {
                        LoginMode.LOGIN -> stringResource(R.string.login_no_account)
                        LoginMode.REGISTER -> stringResource(R.string.login_have_account)
                    },
                    style = uiTextStyle(14, FontWeight.Normal, palette.ink2),
                )
                TextLinkButton(
                    text = when (mode) {
                        LoginMode.LOGIN -> stringResource(R.string.login_register)
                        LoginMode.REGISTER -> stringResource(R.string.login_sign_in)
                    },
                    color = palette.accent,
                    size = 14,
                    onClick = {
                        mode = when (mode) {
                            LoginMode.LOGIN -> LoginMode.REGISTER
                            LoginMode.REGISTER -> LoginMode.LOGIN
                        }
                        showError = false
                    },
                )
            }

            TextLinkButton(
                text = stringResource(R.string.login_change_server),
                color = palette.ink3,
                size = 13,
                onClick = onChangeServer,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            )
        } else if (onSwitchLibrary != null) {
            // #372: a 40dp text button, so it is raised to the 48dp touch target.
            TextLinkButton(
                text = stringResource(R.string.libraries_signed_out_switch),
                color = palette.accent,
                size = 14,
                onClick = onSwitchLibrary,
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .heightIn(min = 48.dp)
                    .testTag(ReSignInTestTags.SWITCH_LIBRARY),
            )
        }
    }
    }

/** The notice card's dot and outline. */
private object NoticeDefaults {
    val DotSize = 8.dp
    val Border = 0.5.dp
}

/** A card above the sign-in form that tells the reader something that already happened: an ok-coloured dot and a line. */
@Composable
private fun Notice(text: String) {
    val palette = OmnibusTheme.palette
    val shape = RoundedCornerShape(Radius.md)
    Row(
        Modifier
            .fillMaxWidth()
            .background(palette.bg2, shape)
            .border(NoticeDefaults.Border, palette.line, shape)
            .padding(horizontal = Spacing.lg, vertical = Spacing.md)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(NoticeDefaults.DotSize).background(palette.ok, CircleShape))
        Text(text = text, style = uiTextStyle(16, FontWeight.Normal, palette.ink0))
    }
}

@Composable
private fun Header(mode: LoginMode, serverAddress: String, sessionEndedName: String?) {
    val palette = OmnibusTheme.palette
    // #372 The re-sign-in body names the library under its address.
    val sessionEnded = sessionEndedName?.let { stringResource(R.string.libraries_signed_out_body, it) }

    ScreenHeader(
        title = when (mode) {
            LoginMode.LOGIN -> stringResource(R.string.login_title)
            LoginMode.REGISTER -> stringResource(R.string.login_title_register)
        },
        subtitle = when {
            sessionEnded != null -> {
                {
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                        if (serverAddress.isNotEmpty()) {
                            Text(
                                text = serverAddress.removePrefix("http://"),
                                style = monoTextStyle(13, palette.ink3),
                            )
                        }
                        Text(
                            text = sessionEnded,
                            style = uiTextStyle(15, FontWeight.Normal, palette.ink2),
                        )
                    }
                }
            }

            serverAddress.isNotEmpty() -> {
                {
                    Text(
                        text = serverAddress.removePrefix("http://"),
                        style = monoTextStyle(13, palette.ink3),
                    )
                }
            }

            else -> null
        },
    )
}

/**
 * The re-sign-in username: the library's username, shown filled and not editable (#372). It has no keyboard, focus or
 * click, and TalkBack reads it once as "Username, ‹name›".
 */
@Composable
private fun LockedUsernameField(username: String) {
    val palette = OmnibusTheme.palette
    val description = stringResource(R.string.libraries_signed_out_username_description, username)
    Box(
        Modifier
            .fillMaxWidth()
            .background(palette.bg2, RoundedCornerShape(Radius.md))
            .padding(horizontal = 14.dp, vertical = 13.dp)
            // The tag goes before clearAndSetSemantics, which would otherwise clear it.
            .testTag(ReSignInTestTags.USERNAME)
            .clearAndSetSemantics { contentDescription = description },
    ) {
        Text(
            text = username,
            style = uiTextStyle(16, FontWeight.Normal, palette.ink1),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
@PreviewLightDark
fun LoginContentRoutePreviewBasic() {
    OmnibusTheme {
        LoginContent(
            modifier = Modifier,
            uiState = LoginUIState(serverAddress = "192.168.1.10:3000"),
            onSignIn = { _, _ -> },
            onRegister = { _, _ -> },
            onChangeServer = {}
        )
    }
}

@Composable
@Preview(name = "Light", widthDp = 840, heightDp = 900)
@Preview(name = "Dark", widthDp = 840, heightDp = 900, uiMode = Configuration.UI_MODE_NIGHT_YES)
fun LoginContentRoutePreviewWide() {
    OmnibusTheme {
        LoginContent(
            modifier = Modifier,
            uiState = LoginUIState(serverAddress = "192.168.1.10:3000"),
            onSignIn = { _, _ -> },
            onRegister = { _, _ -> },
            onChangeServer = {}
        )
    }
}

@Composable
@PreviewLightDark
fun LoginContentRoutePreviewPending() {
    OmnibusTheme {
        LoginContent(
            modifier = Modifier,
            uiState = LoginUIState(
                loginStatus = LoginStatus.AUTH_PENDING,
                serverAddress = "192.168.1.10:3000",
            ),
            onSignIn = { _, _ -> },
            onRegister = { _, _ -> },
            onChangeServer = {}
        )
    }
}

@Composable
@PreviewLightDark
fun LoginContentRoutePreviewFailed() {
    OmnibusTheme {
        LoginContent(
            modifier = Modifier,
            uiState = LoginUIState(
                loginStatus = LoginStatus.INVALID_CREDENTIALS,
                serverAddress = "192.168.1.10:3000",
            ),
            onSignIn = { _, _ -> },
            onRegister = { _, _ -> },
            onChangeServer = {}
        )
    }
}

@Composable
@PreviewLightDark
fun LoginContentRoutePreviewUsernameTaken() {
    OmnibusTheme {
        LoginContent(
            modifier = Modifier,
            uiState = LoginUIState(
                loginStatus = LoginStatus.USERNAME_TAKEN,
                serverAddress = "192.168.1.10:3000",
            ),
            initialMode = LoginMode.REGISTER,
            onSignIn = { _, _ -> },
            onRegister = { _, _ -> },
            onChangeServer = {}
        )
    }
}

@Composable
@PreviewLightDark
fun LoginContentRoutePreviewUnreachable() {
    OmnibusTheme {
        LoginContent(
            modifier = Modifier,
            uiState = LoginUIState(
                loginStatus = LoginStatus.SERVER_UNREACHABLE,
                serverAddress = "192.168.1.10:3000",
            ),
            onSignIn = { _, _ -> },
            onRegister = { _, _ -> },
            onChangeServer = {}
        )
    }
}

@Composable
@PreviewLightDark
fun LoginContentRoutePreviewRegister() {
    OmnibusTheme {
        LoginContent(
            modifier = Modifier,
            uiState = LoginUIState(serverAddress = "192.168.1.10:3000"),
            initialMode = LoginMode.REGISTER,
            onSignIn = { _, _ -> },
            onRegister = { _, _ -> },
            onChangeServer = {}
        )
    }
}
