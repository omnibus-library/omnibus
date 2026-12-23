package com.omnibus.omnibus.feature.libraries.deleteaccount

import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import com.omnibus.omnibus.R

/** Where deleting an account, from a library's detail screen, has got to. */
sealed interface DeleteAccountState {

    /** The confirm dialog is closed. */
    data object Hidden : DeleteAccountState

    /** The dialog is open. [error] is the last refusal, which stays until the next Delete tap. */
    data class Confirming(val password: String = "", val error: DeleteAccountError? = null) : DeleteAccountState

    /** The request is running: the dialog shows Deleting, and Cancel, Back and taps outside do nothing. */
    data class Deleting(val password: String) : DeleteAccountState

    /** Whether Delete account can be tapped: a password is typed and no request is running. */
    val canDelete: Boolean get() = this is Confirming && password.isNotEmpty()

    /** Whether the request is running. */
    val isDeleting: Boolean get() = this is Deleting
}

/** Why the server refused the deletion, shown under the password field. */
sealed interface DeleteAccountError {
    /** The password doesn't match the account's. */
    data object IncorrectPassword : DeleteAccountError

    /** The account is locked for [minutes] more. */
    data class Locked(val minutes: Int) : DeleteAccountError

    /** Too many attempts, with no wait to name. */
    data object TooManyAttempts : DeleteAccountError

    /** The account is the server's only administrator. */
    data object LastAdmin : DeleteAccountError

    /** The server couldn't be reached, so the account may or may not be deleted. */
    data object Unreachable : DeleteAccountError

    /** The server answered with something else, or the library has no token to send. */
    data object ServerError : DeleteAccountError

    /** The copy for this refusal. [host] is the server's, for when it can't be reached. */
    fun text(host: String): DeleteAccountText = when (this) {
        IncorrectPassword -> DeleteAccountText.Plain(R.string.libraries_delete_account_incorrect_password)
        is Locked -> DeleteAccountText.Count(R.plurals.libraries_delete_account_locked, minutes)
        TooManyAttempts -> DeleteAccountText.Plain(R.string.login_error_too_many_register_attempts)
        LastAdmin -> DeleteAccountText.Plain(R.string.libraries_delete_account_last_admin)
        Unreachable -> DeleteAccountText.Plain(R.string.login_error_unreachable, host)
        ServerError -> DeleteAccountText.Plain(R.string.login_error_server)
    }
}

/** A line of the dialog's copy: the model picks the resource and what fills it, and the screen only resolves it. */
sealed interface DeleteAccountText {

    /** A string resource, formatted with [arg] when it takes one. */
    data class Plain(@StringRes val res: Int, val arg: String? = null) : DeleteAccountText

    /** A plural resource, chosen and formatted by [count]. */
    data class Count(@PluralsRes val res: Int, val count: Int) : DeleteAccountText
}

/** The whole minutes to wait for [retryAfterSeconds], rounded up and never fewer than one. */
fun lockedMinutes(retryAfterSeconds: Long): Int {
    val minutes = retryAfterSeconds / SECONDS_PER_MINUTE + if (retryAfterSeconds % SECONDS_PER_MINUTE > 0) 1 else 0
    return minutes.coerceIn(1L, Int.MAX_VALUE.toLong()).toInt()
}

private const val SECONDS_PER_MINUTE = 60L
