package tech.shaffersoftworks.remotescreens.player.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import tech.shaffersoftworks.remotescreens.player.data.device.RootShell
import tech.shaffersoftworks.remotescreens.player.data.device.SuRootShell

@InstallIn(SingletonComponent::class)
@Module
interface RootModule {
    @Binds
    fun bindRootShell(rootShell: SuRootShell): RootShell
}
