package com.omnibus.omnibus.data.audiobook

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow

/** A DataStore whose reads and writes both fail, as a lost disk does. */
internal fun unreadableDataStore(): DataStore<Preferences> = UnreadableDataStore()

private class UnreadableDataStore : DataStore<Preferences> {
    override val data: Flow<Preferences> = flow { throw IOException("disk gone") }

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        throw IOException("disk gone")
}
