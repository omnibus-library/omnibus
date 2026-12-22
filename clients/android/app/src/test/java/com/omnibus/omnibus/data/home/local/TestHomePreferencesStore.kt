package com.omnibus.omnibus.data.home.local

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * In-memory [HomePreferencesStore] for tests. Every [saveLayout] is recorded in [saves].
 *
 * @param initial The layout JSON present before any [saveLayout] call, or null for a device that has none.
 * @param initialStartOnLibrary The Start on Library setting present before any [saveStartOnLibrary] call.
 */
class TestHomePreferencesStore(initial: String? = null, initialStartOnLibrary: Boolean = false) : HomePreferencesStore {

    private val state = MutableStateFlow(initial)

    /** Every JSON passed to [saveLayout], in call order. */
    val saves = mutableListOf<String>()

    private val startState = MutableStateFlow(initialStartOnLibrary)

    /** Every value passed to [saveStartOnLibrary], in call order. */
    val startOnLibrarySaves = mutableListOf<Boolean>()

    override val layout: Flow<String?> = state

    override val startOnLibrary: Flow<Boolean> = startState

    override suspend fun saveStartOnLibrary(enabled: Boolean) {
        startOnLibrarySaves += enabled
        startState.value = enabled
    }

    override suspend fun saveLayout(json: String) {
        saves += json
        state.value = json
    }
}
