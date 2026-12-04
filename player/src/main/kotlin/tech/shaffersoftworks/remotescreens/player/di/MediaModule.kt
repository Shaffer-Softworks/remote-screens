package tech.shaffersoftworks.remotescreens.player.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import tech.shaffersoftworks.remotescreens.player.data.device.media.Media3TabletSpeaker
import tech.shaffersoftworks.remotescreens.player.data.device.media.TabletSpeaker

@InstallIn(SingletonComponent::class)
@Module
interface MediaModule {
    @Binds
    fun bindTabletSpeaker(speaker: Media3TabletSpeaker): TabletSpeaker
}
