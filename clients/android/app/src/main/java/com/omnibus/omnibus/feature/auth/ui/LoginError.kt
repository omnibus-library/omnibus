package com.omnibus.omnibus.feature.auth.ui

import com.omnibus.omnibus.feature.auth.LoginStatus

/** The inline error under the sign-in form, chosen from the status before it is resolved to copy. */
internal sealed interface LoginError {
    data object InvalidCredentials : LoginError
    data object TooManySignInAttempts : LoginError
    data object TooManyRegisterAttempts : LoginError

    /** The server at [address], shown without its `http://`, could not be reached. */
    data class Unreachable(val address: String) : LoginError
    data object ServerError : LoginError
    data object UsernameTaken : LoginError
    data object RegistrationDisabled : LoginError
    data object InvalidDetails : LoginError
}

/** The error [status] shows on the form in [mode] against [serverAddress], or null when it shows none. */
internal fun loginError(status: LoginStatus, mode: LoginMode, serverAddress: String): LoginError? = when (status) {
    LoginStatus.INVALID_CREDENTIALS -> LoginError.InvalidCredentials
    LoginStatus.TOO_MANY_ATTEMPTS -> when (mode) {
        LoginMode.LOGIN -> LoginError.TooManySignInAttempts
        LoginMode.REGISTER -> LoginError.TooManyRegisterAttempts
    }
    LoginStatus.SERVER_UNREACHABLE -> LoginError.Unreachable(serverAddress.removePrefix("http://"))
    LoginStatus.SERVER_ERROR -> LoginError.ServerError
    LoginStatus.USERNAME_TAKEN -> LoginError.UsernameTaken
    LoginStatus.REGISTRATION_DISABLED -> LoginError.RegistrationDisabled
    LoginStatus.INVALID_DETAILS -> LoginError.InvalidDetails
    LoginStatus.NOT_LOGGED_IN,
    LoginStatus.AUTH_PENDING,
    LoginStatus.LOGGED_IN,
    LoginStatus.MISSING_SERVER_CONFIG,
    -> null
}
