package com.omnibus.omnibus.data.home.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.dataStoreFile
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.omnibus.omnibus.data.home.DefaultDeviceCamera
import com.omnibus.omnibus.data.home.DefaultHomeWidgetsRepository
import com.omnibus.omnibus.data.home.DeviceCamera
import com.omnibus.omnibus.data.home.HomeWidgetsRepository
import com.omnibus.omnibus.data.home.local.DefaultHomePreferencesStore
import com.omnibus.omnibus.data.home.local.HomePreferencesStore
import com.omnibus.omnibus.di.IoDispatcher
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import javax.inject.Qualifier
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class HomeModule {

    @Binds
    @Singleton
    abstract fun bindHomePreferencesStore(store: DefaultHomePreferencesStore): HomePreferencesStore

    @Binds
    @Singleton
    abstract fun bindDeviceCamera(camera: DefaultDeviceCamera): DeviceCamera

    // Unscoped on purpose: the cache it holds lives and dies with the Home view model.
    @Binds
    abstract fun bindHomeWidgetsRepository(repository: DefaultHomeWidgetsRepository): HomeWidgetsRepository

    companion object {
        // A file of its own: two DataStores must never share one file.
        private const val DATASTORE_FILE_NAME = "home_preferences.preferences_pb"

        @Provides
        @Singleton
        @HomePreferences
        fun provideHomePreferences(
            @ApplicationContext context: Context,
            @IoDispatcher ioDispatcher: CoroutineDispatcher,
        ): DataStore<Preferences> =
            PreferenceDataStoreFactory.create(
                // A damaged file reads as empty, so Home starts from its Starting Set instead of failing on every read.
                corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                scope = CoroutineScope(SupervisorJob() + ioDispatcher),
                produceFile = { context.dataStoreFile(DATASTORE_FILE_NAME) },
            )
    }
}

/** Marks Home's DataStore, to keep it apart from other DataStores. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class HomePreferences
