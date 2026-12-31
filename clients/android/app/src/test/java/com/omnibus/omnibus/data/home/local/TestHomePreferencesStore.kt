package com.omnibus.omnibus.data.home.local

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * In-memory [HomePreferencesStore] for tests. Every [saveLayout] is recorded in [saves].
 *
 * @param initial The layout JSON present before any [saveLayout] call, or null for a device that has none.
 */
class TestHomePreferencesStore(initial: String? = null) : HomePreferencesStore {

    private val state = MutableStateFlow(initial)

    /** Every JSON passed to [saveLayout], in call order. */
    val saves = mutableListOf<String>()

    override val layout: Flow<String?> = state

    override suspend fun saveLayout(json: String) {
        saves += json
        state.value = json
    }
}
