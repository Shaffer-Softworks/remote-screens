package tech.shaffersoftworks.remotescreens.server.player.session

import kotlinx.coroutines.CoroutineScope
import tech.shaffersoftworks.remotescreens.server.assist.AssistRuns
import tech.shaffersoftworks.remotescreens.server.data.apk.PlayerApkRepository
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.server.data.layout.LayoutRepository
import tech.shaffersoftworks.remotescreens.server.data.pictures.PictureRepository
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.server.feature.music.MusicAssistantClient
import tech.shaffersoftworks.remotescreens.server.i18n.LanguageRepository
import tech.shaffersoftworks.remotescreens.server.player.PlayerRegistry
import tech.shaffersoftworks.remotescreens.server.player.PlayerSessionContext
import tech.shaffersoftworks.remotescreens.server.player.ScreenClock
import tech.shaffersoftworks.remotescreens.server.service.CameraStreamService

/** The shared services [SessionDocument] builds documents with. */
internal class DocumentServices(
    val homeAssistant: HomeAssistant,
    val languageRepository: LanguageRepository,
    val renderDataRepository: RenderDataRepository,
    val screenClock: ScreenClock,
) {
    companion object {
        fun from(context: PlayerSessionContext) = DocumentServices(
            homeAssistant = context.homeAssistant,
            languageRepository = context.languageRepository,
            renderDataRepository = context.renderDataRepository,
            screenClock = context.screenClock,
        )
    }
}

/** The shared services [SessionMedia] sends video, maps, Assist, music search and pictures with. */
internal class MediaServices(
    /**
     * Where video, map, Assist, search and picture fetches run: the session's own scope, so a fetch still running
     * when the tablet leaves is cancelled with it.
     */
    val scope: CoroutineScope,
    val cameraStreamService: CameraStreamService,
    val pictureRepository: PictureRepository,
    val music: MusicAssistantClient,
    val assistRuns: AssistRuns,
    /** OpenStreetMap-style tile URL with `{z}`, `{x}` and `{y}`, for interactive map cards. */
    val mapTileUrl: String,
    /** Tells when a picture's refresh is due. */
    val screenClock: ScreenClock,
) {
    companion object {
        /** The media services in [context], with fetches running in [scope], the session's own. */
        fun from(context: PlayerSessionContext, scope: CoroutineScope) = MediaServices(
            scope = scope,
            cameraStreamService = context.cameraStreamService,
            pictureRepository = context.pictureRepository,
            music = context.renderDataRepository.music.client,
            assistRuns = context.assistRuns,
            mapTileUrl = context.mapTileUrl,
            screenClock = context.screenClock,
        )
    }
}

/** The shared services [SessionLifecycle] greets, pairs and previews with. */
internal class LifecycleServices(
    val serverVersion: String,
    val serverId: String?,
    val intercomPort: Int,
    val layoutRepository: LayoutRepository,
    /** The only writer of `layout.players`. */
    val playerRegistry: PlayerRegistry,
    val screenClock: ScreenClock,
    val playerApkRepository: PlayerApkRepository,
    /** Where the preview timer runs. */
    val scope: CoroutineScope,
) {
    companion object {
        fun from(context: PlayerSessionContext) = LifecycleServices(
            serverVersion = context.serverVersion,
            serverId = context.serverId,
            intercomPort = context.intercomPort,
            layoutRepository = context.layoutRepository,
            playerRegistry = context.playerRegistry,
            screenClock = context.screenClock,
            playerApkRepository = context.playerApkRepository,
            scope = context.scope,
        )
    }
}
