package com.omnibus.omnibus.data.auth

import kotlinx.coroutines.flow.Flow

interface AuthRepository {

    /** Whether a session token is stored. A storage read failure counts as signed out. */
    val isSignedIn: Flow<Boolean>

    /**
     * The profile the server last reported at sign-in, registration or session check. Null when
     * unknown or signed out.
     */
    val currentUser: Flow<CurrentUser?>

    suspend fun signIn(username: String, password: String): AuthSignInResult

    /** Creates an account on the saved server and saves the bearer token on success. */
    suspend fun register(username: String, password: String): AuthRegisterResult

    suspend fun signOut(): AuthSignOutResult

    /** Confirms the stored session with the server. */
    suspend fun verifySession(): AuthSessionResult

    // #371
    /**
     * Signs in to (or, with [createAccount], registers on) the server at [address], which isn't a saved library. On
     * success, adds it as an inactive library with its own token and username. The active library, its token and the
     * current user are never changed. Nothing is saved on failure.
     */
    suspend fun signInToNewLibrary(
        address: String,
        username: String,
        password: String,
        createAccount: Boolean = false,
    ): AuthNewLibraryResult

    /**
     * Deletes the reader's account on [libraryId]'s server (`DELETE api/auth/account`), confirming with [password].
     * It uses that library's address and token, so it works for an inactive library too, and a 401 clears only that
     * library's token, as does a 204. The caller removes the library after [AuthDeleteAccountResult.Deleted].
     */
    suspend fun deleteAccount(libraryId: String, password: String): AuthDeleteAccountResult
}

/** The outcome of deleting an account. Only [Deleted] and [SessionEnded] change anything here: they clear the library's token. */
sealed interface AuthDeleteAccountResult {
    /** The server deleted the account (204), and that library's token has been cleared. */
    data object Deleted : AuthDeleteAccountResult

    /** The password was wrong (403). */
    data object IncorrectPassword : AuthDeleteAccountResult

    /** The account is locked for [retryAfterSeconds] (429 with a numeric `Retry-After`). */
    data class Locked(val retryAfterSeconds: Long) : AuthDeleteAccountResult

    /** Rate limited with no wait to report (429 without a numeric `Retry-After`, as the per-IP limiter answers). */
    data object TooManyAttempts : AuthDeleteAccountResult

    /** The account is the server's only administrator (409). */
    data object LastAdmin : AuthDeleteAccountResult

    /** The session is gone: the server answered 401 and the library's token is cleared, or it had no token and nothing was sent. */
    data object SessionEnded : AuthDeleteAccountResult

    /** The request failed before the server responded. The account may or may not be deleted. */
    data object Unreachable : AuthDeleteAccountResult

    /** Any other status, including a 2xx that isn't 204 or follows a redirect, or no library or usable address. */
    data object ServerError : AuthDeleteAccountResult
}

// #371
/** The outcome of signing in to a library that isn't saved yet. */
sealed interface AuthNewLibraryResult {
    /** The library was added with its token saved; [libraryId] is its id. */
    data class Success(val libraryId: String) : AuthNewLibraryResult

    /** The address became a saved library, so nothing was requested. */
    data object AlreadySaved : AuthNewLibraryResult

    /** Sign-in was rejected (401 or 403). Nothing saved. */
    data object InvalidCredentials : AuthNewLibraryResult

    /** Rate limited (429). Nothing saved. */
    data object TooManyAttempts : AuthNewLibraryResult

    /** Registration name is taken (409). Nothing saved. */
    data object UsernameTaken : AuthNewLibraryResult

    /** Registration is closed (403). Nothing saved. */
    data object RegistrationDisabled : AuthNewLibraryResult

    /** Username or password rejected on registration (400). Nothing saved. */
    data object InvalidDetails : AuthNewLibraryResult

    /** The request failed before the server responded. Nothing saved. */
    data object Unreachable : AuthNewLibraryResult

    /** Any other failure: a status, an unusable body, a blank token, storage, or a bad address. Nothing saved. */
    data object ServerError : AuthNewLibraryResult
}

sealed interface AuthSignInResult {

    /** The server accepted the credentials and the returned [authToken] has been saved. */
    data class Success(val authToken: String) : AuthSignInResult

    /** The server rejected the username or password (401 or 403). */
    data object InvalidCredentials : AuthSignInResult

    /** The server is rate limiting sign-in attempts (429). */
    data object TooManyAttempts : AuthSignInResult

    /** The request failed before the server responded. */
    data object Unreachable : AuthSignInResult

    /** The server answered with an error, an unusable body, no token, or the token couldn't be saved. */
    data object ServerError : AuthSignInResult

    /** No valid server is saved, so there is nowhere to sign in. */
    data object NoServer : AuthSignInResult
}

/** The outcome of creating an account. */
sealed interface AuthRegisterResult {
    /** Account created and [authToken] saved. */
    data class Success(val authToken: String) : AuthRegisterResult

    /** 409. Nothing saved. */
    data object UsernameTaken : AuthRegisterResult

    /** 403. Registration is closed. Nothing saved. */
    data object RegistrationDisabled : AuthRegisterResult

    /** 400. Username or password rejected. Nothing saved. */
    data object InvalidDetails : AuthRegisterResult

    /** 429. Nothing saved. */
    data object TooManyAttempts : AuthRegisterResult

    /** Transport failure before a response. Nothing saved. */
    data object Unreachable : AuthRegisterResult

    /** Other non-2xx, unusable body, blank token, or token save failed. */
    data object ServerError : AuthRegisterResult

    /** No saved server. No request. */
    data object NoServer : AuthRegisterResult
}

sealed interface AuthSignOutResult {

    data object Success : AuthSignOutResult
    data object Failure : AuthSignOutResult

}

/** The outcome of confirming the stored session with the server. */
sealed interface AuthSessionResult {

    /** The server accepted the session (2xx). */
    data object Valid : AuthSessionResult

    /** The server rejected the session (401), and the stored token has been cleared. */
    data object Rejected : AuthSessionResult

    /** The request failed before the server responded. */
    data object Unreachable : AuthSessionResult

    /** The server answered with any other non-2xx status. */
    data object ServerError : AuthSessionResult

    /** No valid server is saved, so there is nothing to verify against. */
    data object NoServer : AuthSessionResult

    /** No token is stored, so no request was made. */
    data object NoSession : AuthSessionResult
}
