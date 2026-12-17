package tech.shaffersoftworks.remotescreens.player.di

import javax.inject.Qualifier

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class HaImageLoaderQualifier

/** The OkHttp client for add-on media, pinned like the add-on's Ktor client. */
@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class AddOnOkHttp
