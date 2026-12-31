package com.omnibus.omnibus.data.home.local

import android.util.Log
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.omnibus.omnibus.data.home.di.HomePreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import java.io.IOException
import javax.inject.Inject

/** Per-device storage for Home. The layout is configuration, so it is kept here and never queued to the server. */
interface HomePreferencesStore {

    /** The stored layout JSON. Emits null when nothing is stored or the read fails. */
    val layout: Flow<String?>

    /** Stores [json] as the layout, replacing the previous one. Failures are logged and not thrown. */
    suspend fun saveLayout(json: String)
}

/** [HomePreferencesStore] backed by DataStore. The layout is one string key, decoded by the caller. */
class DefaultHomePreferencesStore @Inject constructor(
    @param:HomePreferences private val dataStore: DataStore<Preferences>,
) : HomePreferencesStore {

    override val layout: Flow<String?> = dataStore.data
        .map { prefs -> prefs[LAYOUT_KEY] }
        .catch { error ->
            if (error is IOException) {
                Log.w(TAG, "Unable to read the Home layout", error)
                emit(null)
            } else {
                throw error
            }
        }

    override suspend fun saveLayout(json: String) {
        try {
            dataStore.updateData { prefs -> prefs.toMutablePreferences().apply { this[LAYOUT_KEY] = json } }
        } catch (error: IOException) {
            Log.e(TAG, "Unable to save the Home layout", error)
        }
    }

    companion object {
        /** Holds the layout JSON. The key name is part of the stored format, so keep it stable. */
        val LAYOUT_KEY = stringPreferencesKey("home.layout")

        private const val TAG = "HomePreferencesStore"
    }
}
