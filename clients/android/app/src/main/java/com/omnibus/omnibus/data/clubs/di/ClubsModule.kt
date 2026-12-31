package com.omnibus.omnibus.data.clubs.di

import com.omnibus.omnibus.data.clubs.ClubsRepository
import com.omnibus.omnibus.data.clubs.DefaultClubsRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class ClubsModule {

    @Binds
    @Singleton
    abstract fun bindClubsRepository(repository: DefaultClubsRepository): ClubsRepository
}
