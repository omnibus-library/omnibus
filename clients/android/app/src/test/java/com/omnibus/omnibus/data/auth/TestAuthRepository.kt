package com.omnibus.omnibus.data.auth

import com.omnibus.omnibus.testing.unscripted
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow

/** In-memory [AuthRepository] for tests. */
class TestAuthRepository : AuthRepository {

    /** Backs [isSignedIn]. Set it to simulate a token being saved or cleared. */
    val signedIn = MutableStateFlow(false)

    /** When set, [isSignedIn] emits nothing until this completes, to observe the unread state. */
    var isSignedInGate: CompletableDeferred<Unit>? = null

    /** Backs [currentUser]. Set it to simulate a signed-in user. */
    val currentUserState = MutableStateFlow<CurrentUser?>(null)

    /** Returned by [signIn]. */
    var signInResult: AuthSignInResult? = null

    /** When set, [signIn] suspends until this completes, to observe pending state. */
    var signInGate: CompletableDeferred<Unit>? = null

    /** Every (username, password) pair passed to [signIn], in order. */
    val signInAttempts = mutableListOf<Pair<String, String>>()

    /** Returned by [register]. */
    var registerResult: AuthRegisterResult? = null

    /** When set, [register] suspends until this completes, to observe pending state. */
    var registerGate: CompletableDeferred<Unit>? = null

    /** Every (username, password) pair passed to [register], in order. */
    val registerAttempts = mutableListOf<Pair<String, String>>()

    /** Returned by [signOut]. */
    var signOutResult: AuthSignOutResult? = null

    /** Returned by [verifySession]. */
    var verifySessionResult: AuthSessionResult? = null

    /** How many times [verifySession] has been called. */
    var verifySessionCalls = 0
        private set

    override val isSignedIn: Flow<Boolean> = flow {
        isSignedInGate?.await()
        signedIn.collect { emit(it) }
    }

    override val currentUser: Flow<CurrentUser?> = currentUserState

    override suspend fun signIn(username: String, password: String): AuthSignInResult {
        signInAttempts += username to password
        signInGate?.await()
        return signInResult ?: unscripted("signIn")
    }

    override suspend fun register(username: String, password: String): AuthRegisterResult {
        registerAttempts += username to password
        registerGate?.await()
        return registerResult ?: unscripted("register")
    }

    override suspend fun signOut(): AuthSignOutResult = signOutResult ?: unscripted("signOut")

    override suspend fun verifySession(): AuthSessionResult {
        verifySessionCalls++
        return verifySessionResult ?: awaitCancellation()
    }

    // #371
    /** The arguments of one [signInToNewLibrary] call. */
    data class NewLibraryAttempt(
        val address: String,
        val username: String,
        val password: String,
        val createAccount: Boolean,
    )

    /** Returned by [signInToNewLibrary]. */
    var newLibraryResult: AuthNewLibraryResult? = null

    /** When set, [signInToNewLibrary] suspends until this completes, to observe pending state. */
    var newLibraryGate: CompletableDeferred<Unit>? = null

    /** Every [signInToNewLibrary] call, in order. */
    val newLibraryAttempts = mutableListOf<NewLibraryAttempt>()

    override suspend fun signInToNewLibrary(
        address: String,
        username: String,
        password: String,
        createAccount: Boolean,
    ): AuthNewLibraryResult {
        newLibraryAttempts += NewLibraryAttempt(address, username, password, createAccount)
        newLibraryGate?.await()
        return newLibraryResult ?: unscripted("signInToNewLibrary")
    }

    // #3296
    /** Returned by [deleteAccount]. */
    var deleteAccountResult: AuthDeleteAccountResult? = null

    /** When set, [deleteAccount] suspends until this completes, to observe pending state. */
    var deleteAccountGate: CompletableDeferred<Unit>? = null

    /** Every (libraryId, password) pair passed to [deleteAccount], in order. */
    val deleteAccountAttempts = mutableListOf<Pair<String, String>>()

    override suspend fun deleteAccount(libraryId: String, password: String): AuthDeleteAccountResult {
        deleteAccountAttempts += libraryId to password
        deleteAccountGate?.await()
        return deleteAccountResult ?: unscripted("deleteAccount")
    }
}
