package com.omnibus.omnibus.data.stats.di

import com.omnibus.omnibus.data.stats.DefaultStatsRepository
import com.omnibus.omnibus.data.stats.StatsRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** Binds the stats repository for the whole app. */
@Module
@InstallIn(SingletonComponent::class)
abstract class StatsModule {

    @Binds
    @Singleton
    abstract fun bindStatsRepository(repository: DefaultStatsRepository): StatsRepository
}
