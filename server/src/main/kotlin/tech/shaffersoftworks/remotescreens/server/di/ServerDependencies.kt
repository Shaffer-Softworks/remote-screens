package tech.shaffersoftworks.remotescreens.server.di

import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import tech.shaffersoftworks.remotescreens.server.assist.AssistRuns
import tech.shaffersoftworks.remotescreens.server.assist.DemoAssistRuns
import tech.shaffersoftworks.remotescreens.server.assist.HomeAssistRuns
import tech.shaffersoftworks.remotescreens.server.assist.KtorAssistSockets
import tech.shaffersoftworks.remotescreens.server.config.ServerConfig
import tech.shaffersoftworks.remotescreens.server.data.apk.PlayerApkRepository
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistantClient
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoHome
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.demo.DemoLayout
import tech.shaffersoftworks.remotescreens.server.data.layout.LayoutRepository
import tech.shaffersoftworks.remotescreens.server.data.pictures.BackgroundStore
import tech.shaffersoftworks.remotescreens.server.data.pictures.PictureRepository
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderDataRepository
import tech.shaffersoftworks.remotescreens.server.data.screensaver.ScreensaverPhotos
import tech.shaffersoftworks.remotescreens.server.data.security.ApiKeyRepository
import tech.shaffersoftworks.remotescreens.server.data.security.ServerIdRepository
import tech.shaffersoftworks.remotescreens.server.esp32.Esp32PanelFinder
import tech.shaffersoftworks.remotescreens.server.esp32.Esp32PanelRepository
import tech.shaffersoftworks.remotescreens.server.esp32.Esp32PanelService
import tech.shaffersoftworks.remotescreens.server.esp32.HubEsp32Players
import tech.shaffersoftworks.remotescreens.server.esp32.MdnsEsp32PanelFinder
import tech.shaffersoftworks.remotescreens.server.esp32.findEsp32Bridge
import tech.shaffersoftworks.remotescreens.server.i18n.LanguageRepository
import tech.shaffersoftworks.remotescreens.server.intercom.SignalingService
import tech.shaffersoftworks.remotescreens.server.network.siteLocalAddress
import tech.shaffersoftworks.remotescreens.server.notifications.NotificationLog
import tech.shaffersoftworks.remotescreens.server.player.NotificationService
import tech.shaffersoftworks.remotescreens.server.player.PlayerAppLogs
import tech.shaffersoftworks.remotescreens.server.player.PlayerHub
import tech.shaffersoftworks.remotescreens.server.player.PlayerRegistry
import tech.shaffersoftworks.remotescreens.server.player.PlayerSessionContext
import tech.shaffersoftworks.remotescreens.server.player.ScreenClock
import tech.shaffersoftworks.remotescreens.server.player.ScreenTicker
import tech.shaffersoftworks.remotescreens.server.player.TabletStackRetracer
import tech.shaffersoftworks.remotescreens.server.player.action.ActionRouter
import tech.shaffersoftworks.remotescreens.server.render.freeform.liveTemplates
import tech.shaffersoftworks.remotescreens.server.service.AdbService
import tech.shaffersoftworks.remotescreens.server.service.CameraStreamService
import tech.shaffersoftworks.remotescreens.server.service.EnrollmentService
import tech.shaffersoftworks.remotescreens.server.service.HomeAssistantCatalogService
import tech.shaffersoftworks.remotescreens.server.service.ScreenService
import tech.shaffersoftworks.remotescreens.server.service.SentryMappingService
import tech.shaffersoftworks.remotescreens.server.service.ThemeService

/** The composition root: every long-lived object of the server, built once and wired by hand. */
class ServerDependencies(
    val config: ServerConfig,
    httpClient: HttpClient,
    private val scope: CoroutineScope,
) {
    private val homeAssistantClient: HomeAssistantClient? = if (config.isDemo) {
        null
    } else {
        HomeAssistantClient(
            webSocketUrl = config.homeAssistantWebSocketUrl,
            restBaseUrl = config.homeAssistantRestUrl,
            accessToken = config.accessToken,
            scope = scope,
        )
    }
    val homeAssistant: HomeAssistant = homeAssistantClient ?: DemoHome()
    val assistRuns: AssistRuns = if (config.isDemo) {
        DemoAssistRuns()
    } else {
        HomeAssistRuns(
            homeAssistant = homeAssistant,
            sockets = KtorAssistSockets(
                webSocketUrl = config.homeAssistantWebSocketUrl,
                accessToken = config.accessToken,
            ),
        )
    }

    val layoutRepository = LayoutRepository(config.dataDir)
    val backgroundStore = BackgroundStore(config.dataDir)
    val playerApkRepository = PlayerApkRepository(config.apkDir)
    val apiKeyRepository = ApiKeyRepository(config.dataDir)
    private val serverIdRepository = ServerIdRepository(config.dataDir)

    private val renderDataRepository = RenderDataRepository(homeAssistant)
    private val pictureRepository = PictureRepository(
        homeAssistant = homeAssistant,
        httpClient = httpClient,
        tileUrl = config.mapTileUrl,
        backgroundStore = backgroundStore,
    )

    private val languageRepository = LanguageRepository(homeAssistant, layoutRepository)
    private val actionRouter = ActionRouter(
        homeAssistant = homeAssistant,
        i18n = { languageRepository.current() },
        features = ServerFeatures.actions(
            homeAssistant = homeAssistant,
            renderData = renderDataRepository,
            i18n = { languageRepository.current() },
        ),
    )

    val sentryMappings = SentryMappingService(
        dataDir = config.dataDir,
        apks = playerApkRepository,
        settings = { layoutRepository.layout.value.preferences.sentry },
    )
    val screenService = ScreenService(layoutRepository, backgroundStore)
    val themeService = ThemeService(layoutRepository)
    val homeAssistantCatalogService = HomeAssistantCatalogService(homeAssistant)
    val cameraStreamService = CameraStreamService(homeAssistant)
    val enrollmentService = EnrollmentService(
        playerApkRepository = playerApkRepository,
        playerPort = config.playerPort,
        defaultHost = { siteLocalAddress()?.hostAddress },
    )
    val adbService = AdbService(config.dataDir, playerApkRepository)
    val signaling = SignalingService(scope)

    private val screenClock = ScreenClock(homeAssistant, languageRepository)
    private val playerRegistry = PlayerRegistry(layoutRepository)
    private val notificationLog = NotificationLog(config.dataDir)

    val playerHub = PlayerHub(
        sessionContext = PlayerSessionContext(
            serverVersion = config.version,
            serverId = serverIdRepository.serverId,
            homeAssistant = homeAssistant,
            intercomPort = config.intercomPort,
            layoutRepository = layoutRepository,
            screenService = screenService,
            renderDataRepository = renderDataRepository,
            pictureRepository = pictureRepository,
            cameraStreamService = cameraStreamService,
            languageRepository = languageRepository,
            playerApkRepository = playerApkRepository,
            actionRouter = actionRouter,
            screenClock = screenClock,
            scope = scope,
            mapTileUrl = config.mapTileUrl,
            appLogs = PlayerAppLogs(retracer = TabletStackRetracer(sentryMappings.mappingDirectory), scope = scope),
            assistRuns = assistRuns,
            screensaverPhotos = ScreensaverPhotos(homeAssistant = homeAssistant, httpClient = httpClient),
            playerRegistry = playerRegistry,
            notificationLog = notificationLog,
        ),
        notificationService = NotificationService(layout = { layoutRepository.layout.value }, log = notificationLog),
        screenTicker = ScreenTicker(screenClock = screenClock, states = { homeAssistant.states.value }),
    )

    val esp32Panels = Esp32PanelService(
        repository = Esp32PanelRepository(config.dataDir),
        launcher = findEsp32Bridge(config.esp32BridgeDir),
        players = HubEsp32Players(playerHub, layoutRepository),
        playerPort = config.playerPort,
        // The demo home has no panels of its own, and must not show those of the home it runs in.
        finder = if (config.isDemo) Esp32PanelFinder { emptyList() } else MdnsEsp32PanelFinder(scope),
        scope = scope,
    )

    fun start() {
        homeAssistantClient?.start()

        if (config.isDemo && layoutRepository.layout.value.screens.isEmpty()) {
            layoutRepository.update { it.copy(screens = listOf(DemoLayout.screen())) }
        }

        sentryMappings.start(scope)
        playerHub.start()
        esp32Panels.start()
        signaling.start()

        scope.launch {
            layoutRepository.layout
                .map { layout -> layout.liveTemplates() }
                .distinctUntilChanged()
                .collect { templates -> homeAssistant.followTemplates(templates) }
        }

        scope.launch {
            homeAssistant.isConnected.collect { isConnected ->
                if (isConnected) {
                    languageRepository.loadHomeAssistantWords()
                }
            }
        }
    }
}
