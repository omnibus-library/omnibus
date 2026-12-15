package com.omnibus.omnibus.data.audiobook.di

import com.omnibus.omnibus.data.audiobook.formatlink.DefaultFormatLinkRepository
import com.omnibus.omnibus.data.audiobook.formatlink.FormatLinkRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Binds [DefaultFormatLinkRepository] as the app-wide [FormatLinkRepository] for the Position sync sheet. */
@Module
@InstallIn(SingletonComponent::class)
abstract class FormatLinkModule {

    @Binds
    @Singleton
    abstract fun bindFormatLinkRepository(repository: DefaultFormatLinkRepository): FormatLinkRepository
}
