package com.omnibus.omnibus.data.libraries

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

// #372
/** In-memory [LibrarySessions] for tests. Set [signedOut] to change the set. */
class TestLibrarySessions(initial: Set<String> = emptySet()) : LibrarySessions {

    /** The ids of the signed-out libraries, as the flow emits them. */
    val signedOut = MutableStateFlow(initial)

    override fun getSignedOutLibraryIdsFlow(): Flow<Set<String>> = signedOut
}
