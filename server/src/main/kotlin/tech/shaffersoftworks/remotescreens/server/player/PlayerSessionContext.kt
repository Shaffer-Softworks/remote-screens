package tech.shaffersoftworks.remotescreens.server.player

import kotlinx.coroutines.CoroutineScope
import tech.shaffersoftworks.remotescreens.server.assist.AssistRuns
import tech.shaffersoftworks.remotescreens.server.assist.DemoAssistRuns
import tech.shaffersoftworks.remotescreens.server.config.ServerConfig
import tech.shaffersoftworks.remotescreens.server.data.apk.PlayerApkRepository
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.server.data.layout.LayoutRepository
import tech.shaffersoftworks.remotescreens.server.data.pictures.PictureRepository
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.server.data.screensaver.ScreensaverPhotos
import tech.shaffersoftworks.remotescreens.server.data.ui.PanelUiRegistry
import tech.shaffersoftworks.remotescreens.server.i18n.LanguageRepository
import tech.shaffersoftworks.remotescreens.server.notifications.NotificationLog
import tech.shaffersoftworks.remotescreens.server.player.action.ActionRouter
import tech.shaffersoftworks.remotescreens.server.service.CameraStreamService
import tech.shaffersoftworks.remotescreens.server.service.ScreenService
import tech.shaffersoftworks.remotescreens.shared.Protocol
import tech.shaffersoftworks.remotescreens.shared.TlsEndpoint

/** What every [PlayerSession] shares, handed down by the [PlayerHub]. */
class PlayerSessionContext(
    val serverVersion: String,
    /** This add-on's id from `ServerIdRepository`, sent in every Welcome. Null only in tests. */
    val serverId: String? = null,
    val homeAssistant: HomeAssistant,
    /** The port tablets open for intercom signaling. Only a dev add-on beside the store one moves it. */
    val intercomPort: Int = Protocol.INTERCOM_PORT,
    /** The TLS ports and key pin sent to a player with [Protocol.CAPABILITY_TLS]. Null where TLS is not served. */
    val tls: TlsEndpoint? = null,
    val layoutRepository: LayoutRepository,
    val screenService: ScreenService,
    val renderDataRepository: RenderDataRepository,
    val pictureRepository: PictureRepository,
    val cameraStreamService: CameraStreamService,
    val languageRepository: LanguageRepository,
    val playerApkRepository: PlayerApkRepository,
    val actionRouter: ActionRouter,
    val screenClock: ScreenClock,
    val scope: CoroutineScope,
    /** OpenStreetMap-style tile URL with `{z}`, `{x}` and `{y}`, for interactive map cards. */
    val mapTileUrl: String = ServerConfig.OPENSTREETMAP_TILE_URL,
    val appLogs: PlayerAppLogs = PlayerAppLogs(),
    val assistRuns: AssistRuns = DemoAssistRuns(),
    val screensaverPhotos: ScreensaverPhotos,
    /** The only writer of `layout.players`. */
    val playerRegistry: PlayerRegistry = PlayerRegistry(layoutRepository),
    /** Each tablet's page choices, by device and screen, so they outlive a reconnect but never reach another tablet. */
    val panelUi: PanelUiRegistry = PanelUiRegistry(),
    /** Every notification sent and what each tablet did with it; each tablet's shade reads its own copies. */
    val notificationLog: NotificationLog = NotificationLog(),
)
