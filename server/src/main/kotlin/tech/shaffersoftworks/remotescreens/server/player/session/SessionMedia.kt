package tech.shaffersoftworks.remotescreens.server.player.session

import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.Domain
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.server.render.overlay.LiveAssist
import tech.shaffersoftworks.remotescreens.server.render.overlay.LiveEnergyDashboard
import tech.shaffersoftworks.remotescreens.server.render.overlay.LiveMap
import tech.shaffersoftworks.remotescreens.server.render.overlay.LiveSearch
import tech.shaffersoftworks.remotescreens.server.render.overlay.LiveVideo
import tech.shaffersoftworks.remotescreens.server.render.overlaysOf
import tech.shaffersoftworks.remotescreens.server.render.theme.Palette
import tech.shaffersoftworks.remotescreens.server.render.theme.Role
import tech.shaffersoftworks.remotescreens.shared.AssistTheme
import tech.shaffersoftworks.remotescreens.shared.AssistWakeWords
import tech.shaffersoftworks.remotescreens.shared.EnergyDashboardTheme
import tech.shaffersoftworks.remotescreens.shared.MapMarker
import tech.shaffersoftworks.remotescreens.shared.MusicSearchRow
import tech.shaffersoftworks.remotescreens.shared.PlayerMessage
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.TileKind
import tech.shaffersoftworks.remotescreens.shared.VarValue
import java.util.Base64

private const val MAP_CARD_PICTURE = "map.card"
private const val ARGB_MASK = 0xFFFFFFFFL

/** Camera video streams, interactive maps, music search, and picture bitmaps for one tablet. */
internal class SessionMedia(
    private val link: TabletLink,
    private val slots: SlotDocuments,
    private val shownScreen: ShownScreen,
    private val services: MediaServices,
) {
    private val logger = LoggerFactory.getLogger(SessionMedia::class.java)

    /**
     * Starts [video]'s stream and tells the player where it is. A camera card without a stream falls back to its
     * still; an alert keeps its still under the overlay as before.
     */
    fun sendVideo(shown: ShownDocument, video: LiveVideo) {
        services.scope.launch {
            if (!link.capabilities.video) {
                showCameraStillFallback(shown, video)

                return@launch
            }

            val path = services.cameraStreamService.hlsPath(video.entityId)

            if (!slots.isShowing(shown)) return@launch

            if (path == null) {
                showCameraStillFallback(shown, video)

                return@launch
            }

            link.send(
                ServerMessage.Video(
                    slot = shown.slot,
                    rev = shown.revision,
                    componentId = video.componentId,
                    path = path,
                    crop = video.crop,
                    page = video.page,
                ),
            )
        }
    }

    /** Tells a map-capable player the pins and tile URL for [map]; no-op for older players (they get the still). */
    fun sendMap(
        shown: ShownDocument,
        map: LiveMap,
        states: Map<String, EntityState>,
    ) {
        if (!link.capabilities.map) return

        services.scope.launch {
            if (!slots.isShowing(shown)) return@launch

            val markers = map.entityIds.mapNotNull { entityId ->
                val entityState = states[entityId] ?: return@mapNotNull null
                val latitude = entityState.common.latitude ?: return@mapNotNull null
                val longitude = entityState.common.longitude ?: return@mapNotNull null

                val pictureName = "${Vars.MAP_PIC_PREFIX}$entityId"
                    .takeIf { name -> shown.renderedDoc.docContext.pictures.any { it.name == name } }

                MapMarker(
                    latitude = latitude,
                    longitude = longitude,
                    label = entityState.name,
                    picture = pictureName,
                )
            }

            link.send(
                ServerMessage.LiveMap(
                    slot = shown.slot,
                    rev = shown.revision,
                    componentId = map.componentId,
                    tileUrl = services.mapTileUrl,
                    dark = map.dark,
                    markers = markers,
                ),
            )
        }
    }

    /** Sends the native Energy dashboard payload; older players keep the RC update stub. */
    fun sendEnergyDashboard(shown: ShownDocument, dashboard: LiveEnergyDashboard) {
        if (!link.capabilities.energyDashboard) return

        services.scope.launch {
            if (!slots.isShowing(shown)) return@launch

            val snapshot = shown.renderedDoc.docContext.data.energyDashboards[dashboard.tileId] ?: return@launch

            link.send(
                ServerMessage.EnergyDashboard(
                    slot = shown.slot,
                    rev = shown.revision,
                    page = dashboard.page,
                    tileId = dashboard.tileId,
                    componentId = dashboard.componentId,
                    periodLabel = snapshot.periodLabel,
                    isNow = snapshot.isNow,
                    electricity = snapshot.electricity,
                    totals = snapshot.totals,
                    devicesDetail = snapshot.devicesDetail,
                    devicesRank = snapshot.devicesRank,
                    distribution = snapshot.distribution,
                    // The wire has no "not worked out"; the gauge shows 0 then, as it always has.
                    lowCarbonPercent = snapshot.lowCarbonPercent ?: 0.0,
                    sankey = snapshot.sankey,
                    supportsNative = true,
                    theme = shown.renderedDoc.docContext.palette.toEnergyTheme(),
                ),
            )
        }
    }

    /** Sends the native Assist page shell. Live lines stay on the tablet. Older players keep the update stub. */
    fun sendAssist(shown: ShownDocument, assist: LiveAssist) {
        if (!link.capabilities.assist) return

        services.scope.launch {
            if (!slots.isShowing(shown)) return@launch

            val settings = shownScreen.screen()?.settings
            val pipelineId = settings?.assistPipeline

            link.send(
                ServerMessage.AssistPage(
                    slot = shown.slot,
                    rev = shown.revision,
                    page = assist.page,
                    tileId = assist.tileId,
                    componentId = assist.componentId,
                    wakeWord = AssistWakeWords.phrase(settings?.assistWakeWord ?: AssistWakeWords.OKAY_NABU),
                    pipelineLabel = pipelineLabel(pipelineId),
                    theme = shown.renderedDoc.docContext.palette.toAssistTheme(),
                ),
            )
        }
    }

    private suspend fun pipelineLabel(pipelineId: String?): String {
        if (pipelineId.isNullOrBlank()) return PREFERRED_PIPELINE

        val name = runCatching { services.assistRuns.listPipelines() }.getOrNull()
            ?.pipelines
            ?.firstOrNull { it.id == pipelineId }
            ?.name

        return name?.takeIf { it.isNotBlank() } ?: PREFERRED_PIPELINE
    }

    /** Opens the native Music Assistant search overlay; no-op for older players. */
    suspend fun sendSearch(shown: ShownDocument, search: LiveSearch) {
        if (!link.capabilities.musicSearch) return

        if (!slots.isShowing(shown)) return

        link.send(
            ServerMessage.LiveSearch(
                slot = shown.slot,
                rev = shown.revision,
                componentId = search.componentId,
                tileId = search.tileId,
                playerEntityId = search.playerEntityId,
                x = search.xPx,
                y = search.yPx,
                width = search.widthPx,
                height = search.heightPx,
                page = search.page,
            ),
        )
    }

    /** Runs Music Assistant search and pushes [ServerMessage.SearchResults] to the player. */
    fun runSearchQuery(tileId: String, query: String) {
        services.scope.launch {
            val fromDoc = slots.all()
                .asSequence()
                .mapNotNull { it.renderedDoc.docContext.data.musicConfigEntry[tileId] }
                .firstOrNull()

            val configEntryId = fromDoc ?: run {
                val screen = shownScreen.screen() ?: return@launch

                val tile = screen.pages.flatMap { it.allTiles() }.firstOrNull { it.id == tileId }
                    ?: return@launch

                val entityId = tile.entityId ?: return@launch

                tile.options["config_entry_id"]
                    ?: services.music.configEntryIdForEntity(entityId)
            } ?: return@launch

            val rows = services.music.search(configEntryId, query)
                .map { row ->
                    MusicSearchRow(
                        title = row.title,
                        subtitle = row.subtitle,
                        uri = row.uri,
                        imagePathOrUrl = row.imagePathOrUrl,
                    )
                }

            link.send(ServerMessage.SearchResults(tileId = tileId, rows = rows))
        }
    }

    /**
     * Starts a camera's video again after the player reports it stopped, up to a few times. After that the camera
     * card falls back to its still picture.
     */
    fun restartVideo(message: PlayerMessage.VideoFailed) {
        val shown = slots[message.slot]?.takeIf { it.revision == message.rev } ?: return
        val videos = shown.renderedDoc.docContext.overlaysOf<LiveVideo>()
        val video = videos.firstOrNull { it.componentId == message.componentId } ?: return
        val restarts = shown.videoRestarts.getOrDefault(video.componentId, 0)

        if (restarts < MAX_VIDEO_RESTARTS) {
            shown.videoRestarts[video.componentId] = restarts + 1
            sendVideo(shown, video)
        } else {
            logger.info(
                "Video of {} keeps stopping (HTTP {}); falling back to still",
                video.entityId,
                message.httpCode,
            )

            services.scope.launch { showCameraStillFallback(shown, video) }
        }
    }

    /** Hides the camera card's spinner and shows its still; no-op for alerts (they never declare these vars). */
    suspend fun showCameraStillFallback(shown: ShownDocument, video: LiveVideo) {
        val waiting = Vars.entity(video.entityId, Vars.KEY_CAM_WAITING)

        if (!shown.renderedDoc.docContext.declares(waiting)) return

        if (!slots.isShowing(shown)) return

        link.send(
            ServerMessage.Vars(
                listOf(
                    VarValue.int(waiting, Vars.GONE),
                    VarValue.int(Vars.entity(video.entityId, Vars.KEY_CAM_STILL), Vars.VISIBLE),
                ),
            ),
        )
    }

    /**
     * Fetches and sends each picture of [shown] that is due: a new source, or a refresh interval that has elapsed.
     * A bitmap the player already has is not sent again. A picture that belongs to one page is only refreshed while the
     * tablet shows that page, so one that went stale meanwhile is due as soon as the page opens.
     */
    fun sendPictures(
        shown: ShownDocument,
        states: Map<String, EntityState>,
    ) {
        val nowMs = services.screenClock.now().toInstant().toEpochMilli()

        // Interactive map players draw OSM themselves; skip the server-drawn map still.
        val pictures = shown.renderedDoc.docContext.pictures
            .filterNot { link.capabilities.map && it.name == MAP_CARD_PICTURE }

        for (picture in pictures) {
            val sourceKey = services.pictureRepository.sourceKey(picture, states)

            if (!shown.beginPictureFetch(
                    name = picture.name,
                    sourceKey = sourceKey,
                    nowMs = nowMs,
                    refreshSeconds = picture.refreshSecondsOn(link.page),
                )
            ) {
                continue
            }

            services.scope.launch {
                var isSuccess = false

                try {
                    val bytes = services.pictureRepository.load(picture, states) ?: return@launch

                    if (!slots.isShowing(shown)) return@launch

                    if (shown.pictureInflightKeys[picture.name] != sourceKey) return@launch

                    link.send(
                        ServerMessage.Bitmap(
                            picture.name,
                            Base64.getEncoder().encodeToString(bytes),
                        ),
                    )

                    isSuccess = true
                } finally {
                    shown.finishPictureFetch(
                        name = picture.name,
                        sourceKey = sourceKey,
                        nowMs = services.screenClock.now().toInstant().toEpochMilli(),
                        isSuccess = isSuccess,
                    )
                }
            }
        }
    }

    /** Asks Home Assistant for an HLS path in the background so [sendVideo] can reuse a warm stream. */
    fun warmCameraStream(
        entityId: String? = null,
        kind: String? = null,
        camera: String? = null,
    ) {
        if (!link.capabilities.video) return

        val id = when {
            !camera.isNullOrBlank() -> camera
            entityId != null && Domain.CAMERA.owns(entityId) -> entityId
            TileKind.fromWire(kind) == TileKind.CAMERA && !entityId.isNullOrBlank() -> entityId
            else -> return
        }

        services.scope.launch {
            runCatching { services.cameraStreamService.hlsPath(id) }
        }
    }

    companion object {
        const val MAX_VIDEO_RESTARTS = 3
        const val PREFERRED_PIPELINE = "Preferred"
    }
}

private fun Palette.toAssistTheme(): AssistTheme = AssistTheme(
    page = argb(Role.PAGE),
    ink = argb(Role.INK),
    inkDim = argb(Role.INK_DIM),
    accent = argb(Role.ACCENT),
)

private fun Palette.toEnergyTheme(): EnergyDashboardTheme = EnergyDashboardTheme(
    page = argb(Role.PAGE),
    card = argb(Role.CARD),
    ink = argb(Role.INK),
    inkDim = argb(Role.INK_DIM),
    accent = argb(Role.ACCENT),
    track = argb(Role.TRACK),
)

private fun Palette.argb(role: Role): Long = this[role].toLong() and ARGB_MASK
