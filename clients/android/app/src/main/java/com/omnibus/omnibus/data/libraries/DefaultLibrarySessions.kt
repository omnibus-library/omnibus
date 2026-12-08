package com.omnibus.omnibus.data.libraries

import com.omnibus.omnibus.data.libraries.local.LibraryTokenStore
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

// #372
/** [LibrarySessions] over the libraries and their tokens (C15). */
@Singleton
class DefaultLibrarySessions @Inject constructor(
    private val libraries: LibrariesRepository,
    private val tokens: LibraryTokenStore,
) : LibrarySessions {

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun getSignedOutLibraryIdsFlow(): Flow<Set<String>> = libraries.getLibrariesFlow()
        .flatMapLatest { list ->
            val named = list.filter { !it.username.isNullOrBlank() }
            // combine() of an empty list never emits, so no named library must emit the empty set itself.
            if (named.isEmpty()) {
                flowOf(emptySet())
            } else {
                combine(
                    named.map { library ->
                        tokens.getTokenFlow(library.id).map { token -> library.id.takeIf { token.isNullOrBlank() } }
                    },
                ) { ids -> ids.filterNotNull().toSet() }
            }
        }
        .distinctUntilChanged()
        // An unreadable store must not paint every library "Signed out".
        .catch { emit(emptySet()) }
}
