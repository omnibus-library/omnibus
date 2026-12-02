package com.omnibus.omnibus.data.libraries.di

import com.omnibus.omnibus.data.libraries.DefaultLibrarySessions
import com.omnibus.omnibus.data.libraries.LibrarySessions
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent

// #372
@Module
@InstallIn(SingletonComponent::class)
abstract class LibrarySessionsModule {

    @Binds
    abstract fun bindLibrarySessions(sessions: DefaultLibrarySessions): LibrarySessions
}
