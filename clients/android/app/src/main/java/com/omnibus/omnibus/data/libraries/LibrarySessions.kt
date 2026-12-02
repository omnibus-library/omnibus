package com.omnibus.omnibus.data.libraries

import kotlinx.coroutines.flow.Flow

// #372
/** Which saved libraries have lost their session (C15). */
interface LibrarySessions {

    /**
     * The ids of the saved libraries that are signed out: they have a username but no token. A library with no username
     * is never in the set. Derived on every read, never stored. It emits again when a token is saved or cleared, or a
     * library is added, changed or removed. An unreadable store gives an empty set, so no library is painted signed out.
     */
    fun getSignedOutLibraryIdsFlow(): Flow<Set<String>>
}
