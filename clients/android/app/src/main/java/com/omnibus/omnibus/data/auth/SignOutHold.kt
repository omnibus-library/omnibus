package com.omnibus.omnibus.data.auth

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Holds a session end back from the redirect to sign-in, for the process. The detail screen holds it while it deletes
 * the active library's account, so a request that gets a 401 between the server's deletion and the switching screen
 * opening can't take the reader to sign-in and strand the library that still has to be removed.
 */
@Singleton
class SignOutHold @Inject constructor() {

    private val _held = MutableStateFlow(false)

    /** Whether a session end is being held back. */
    val held: StateFlow<Boolean> = _held.asStateFlow()

    /** Holds session ends back until [release]. */
    fun hold() {
        _held.value = true
    }

    /** Lets session ends redirect to sign-in again. */
    fun release() {
        _held.value = false
    }
}
