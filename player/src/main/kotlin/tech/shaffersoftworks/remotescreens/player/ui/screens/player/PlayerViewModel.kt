package tech.shaffersoftworks.remotescreens.player.ui.screens.player

import android.graphics.Bitmap
import androidx.annotation.StringRes
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil3.ImageLoader
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import tech.shaffersoftworks.remotescreens.player.R
import tech.shaffersoftworks.remotescreens.player.data.connection.ConnectionRepository
import tech.shaffersoftworks.remotescreens.player.data.connection.ConnectionStatus
import tech.shaffersoftworks.remotescreens.player.data.device.DeviceRepository
import tech.shaffersoftworks.remotescreens.player.data.device.DisplayInfo
import tech.shaffersoftworks.remotescreens.player.data.device.FaceWakeMonitor
import tech.shaffersoftworks.remotescreens.player.data.device.NetworkDebuggingRepository
import tech.shaffersoftworks.remotescreens.player.data.device.NetworkDebuggingResult
import tech.shaffersoftworks.remotescreens.player.data.device.ProximityWakeMonitor
import tech.shaffersoftworks.remotescreens.player.data.device.ScreenPowerRepository
import tech.shaffersoftworks.remotescreens.player.data.device.assist.AssistCoordinator
import tech.shaffersoftworks.remotescreens.player.data.device.assist.AssistSessionConfig
import tech.shaffersoftworks.remotescreens.player.data.device.assist.AssistUiState
import tech.shaffersoftworks.remotescreens.player.data.device.intercom.IntercomCoordinator
import tech.shaffersoftworks.remotescreens.player.data.device.intercom.intercomClientId
import tech.shaffersoftworks.remotescreens.player.data.device.intercom.intercomSignalingUrl
import tech.shaffersoftworks.remotescreens.player.data.device.media.TabletSpeaker
import tech.shaffersoftworks.remotescreens.player.data.device.telemetry.LocationAccuracy
import tech.shaffersoftworks.remotescreens.player.data.device.telemetry.TelemetryReporter
import tech.shaffersoftworks.remotescreens.player.data.diagnostics.AppLog
import tech.shaffersoftworks.remotescreens.player.data.diagnostics.CrashReporter
import tech.shaffersoftworks.remotescreens.player.data.discovery.DiscoveryRepository
import tech.shaffersoftworks.remotescreens.player.data.image.ImageDecoder
import tech.shaffersoftworks.remotescreens.player.data.kiosk.KioskManager
import tech.shaffersoftworks.remotescreens.player.data.kiosk.KioskState
import tech.shaffersoftworks.remotescreens.player.data.preferences.PlayerPreferencesRepository
import tech.shaffersoftworks.remotescreens.player.data.screen.LastScreen
import tech.shaffersoftworks.remotescreens.player.data.screen.LastScreenRepository
import tech.shaffersoftworks.remotescreens.player.data.update.UpdateRepository
import tech.shaffersoftworks.remotescreens.player.di.HaImageLoaderQualifier
import tech.shaffersoftworks.remotescreens.player.ui.screens.player.remote.CalendarCreateForm
import tech.shaffersoftworks.remotescreens.player.ui.screens.player.remote.RemoteScreenState
import tech.shaffersoftworks.remotescreens.player.ui.screens.player.remote.SlotAssistPage
import tech.shaffersoftworks.remotescreens.player.ui.screens.player.remote.SlotEnergyDashboard
import tech.shaffersoftworks.remotescreens.player.ui.screens.player.remote.SlotMap
import tech.shaffersoftworks.remotescreens.player.ui.screens.player.remote.SlotSearch
import tech.shaffersoftworks.remotescreens.player.ui.screens.player.remote.SlotVideo
import tech.shaffersoftworks.remotescreens.player.ui.screens.player.remote.homePageAt
import tech.shaffersoftworks.remotescreens.player.utils.decodeBase64OrNull
import tech.shaffersoftworks.remotescreens.player.utils.normalizeServerAddress
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.AssistPhases
import tech.shaffersoftworks.remotescreens.shared.NOTIFICATION_MAX_DURATION
import tech.shaffersoftworks.remotescreens.shared.PlayerMessage
import tech.shaffersoftworks.remotescreens.shared.Protocol
import tech.shaffersoftworks.remotescreens.shared.ScreenSettings
import tech.shaffersoftworks.remotescreens.shared.SentrySettings
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.Slot
import tech.shaffersoftworks.remotescreens.shared.isNightAt
import tech.shaffersoftworks.remotescreens.shared.minuteOfDay
import timber.log.Timber
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import javax.inject.Inject
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

private val CLOSE_METADATA = ActionRef("_", "close").encode()
private const val NIGHT_CHECK_INTERVAL_MS = 60_000L
private const val MIN_IDENTIFY_SECONDS = 1
private const val MAX_IDENTIFY_SECONDS = 60
private const val PAIRING_CODE_GROUP_SIZE = 3

/** How soon a new main screen's values and page are saved for the next start; see [LastScreenRepository]. */
private val NEW_SCREEN_SAVE_DELAY = 10.seconds

/** How often, at most, the screen's changing values are saved again. Each save rewrites a small file. */
private val SCREEN_STATE_SAVE_DELAY = 5.minutes
/** After this many failed reconnects, look for the add-on over mDNS again (stale saved IP). */
private const val REDISCOVER_AFTER_FAILURES = 5
/** What this player sends in its hello. Each one is read by `PlayerCapabilities` on the add-on. */
internal val PLAYER_CAPABILITIES =
    listOf(
        Protocol.CAPABILITY_DEFLATE,
        Protocol.CAPABILITY_VIDEO,
        Protocol.CAPABILITY_MAP,
        Protocol.CAPABILITY_MUSIC_SEARCH,
        Protocol.CAPABILITY_CALENDAR_DIALOGS,
        Protocol.CAPABILITY_ENERGY_DASHBOARD,
        Protocol.CAPABILITY_INTERCOM,
        Protocol.CAPABILITY_ASSIST,
        Protocol.CAPABILITY_NOTIFICATIONS,
        Protocol.CAPABILITY_SENTRY_TEST,
        Protocol.CAPABILITY_SCREENSAVER,
        Protocol.CAPABILITY_MEDIA_PLAYER,
        Protocol.CAPABILITY_RESTART,
        Protocol.CAPABILITY_NOTIFICATION_SHADE,
        Protocol.CAPABILITY_NOTIFICATION_BAR,
        Protocol.CAPABILITY_TEXT_INPUT_CLIP_PATH,
    )

/**
 * Runs a wall screen: finds and talks to the add-on, keeps the documents it sends, and does what a wall screen does
 * by itself (dim after a while without a touch, follow a night schedule, go back to the home page).
 */
@Suppress("TooManyFunctions", "LargeClass")
@HiltViewModel
class PlayerViewModel @Inject constructor(
    private val savedStateHandle: SavedStateHandle,
    private val preferencesRepository: PlayerPreferencesRepository,
    private val connectionRepository: ConnectionRepository,
    private val discoveryRepository: DiscoveryRepository,
    private val updateRepository: UpdateRepository,
    private val deviceRepository: DeviceRepository,
    private val screenPowerRepository: ScreenPowerRepository,
    private val proximityWakeMonitor: ProximityWakeMonitor,
    private val faceWakeMonitor: FaceWakeMonitor,
    private val kioskManager: KioskManager,
    private val imageDecoder: ImageDecoder,
    private val telemetryReporter: TelemetryReporter,
    private val crashReporter: CrashReporter,
    private val appLog: AppLog,
    private val locationAccuracy: LocationAccuracy,
    private val intercomCoordinator: IntercomCoordinator,
    private val assistCoordinator: AssistCoordinator,
    private val lastScreenRepository: LastScreenRepository,
    private val tabletSpeaker: TabletSpeaker,
    private val networkDebuggingRepository: NetworkDebuggingRepository,
    @HaImageLoaderQualifier val haImageLoaderQualifier: ImageLoader,
) : ViewModel() {

    data class ViewState(
        val infoPanel: InfoPanelState? = null,
        val remoteScreen: RemoteScreenState = RemoteScreenState(),
        val screenSettings: ScreenSettings = ScreenSettings(),
        val isAwake: Boolean = true,
        val isNight: Boolean = false,
        /** The brightness being tried in the settings dialog, until it closes. */
        val previewBrightnessPercent: Int? = null,
        /** The name shown big over everything while the add-on asks the screen to identify itself. */
        val identifyScreenName: String? = null,
        val availableUpdate: ServerMessage.UpdateAvailable? = null,
        val settingsDialog: SettingsDialogState? = null,
        val addressDialog: AddressDialogState? = null,
        /** The screen's Kiosk lock setting as last saved; null until it is read, so a restart does not unlock. */
        val isKioskEnabled: Boolean? = null,
        /** Unlocked on the tablet with the PIN, until "Lock again" or Home Assistant turns the kiosk on again. */
        val isLocallyUnlocked: Boolean = false,
        val isKioskPinDialogVisible: Boolean = false,
        /** Battery optimization may cut the connection while the screen is off; checked again on every resume. */
        val isBatteryRestricted: Boolean = false,
        /** A call is up, so this tablet's camera video and music stay quiet until it ends. */
        val isIntercomCall: Boolean = false,
        val assist: AssistUiState = AssistUiState(),
        val notificationBanner: ServerMessage.NotificationBanner? = null,
        /** The notification pull tab, as the add-on last sent it; null until it does. */
        val notificationTab: ServerMessage.NotificationTab? = null,
        val isScreensaver: Boolean = false,
        val screensaverPhotoId: String? = null,
        val screensaverPhoto: Bitmap? = null,
        val screensaverNextId: String? = null,
        val screensaverNextPhoto: Bitmap? = null,
        val screensaverCondition: String? = null,
        val screensaverTemperature: String? = null,
        val screensaverIcon: Bitmap? = null,
    ) {
        private val scheduledBrightnessPercent: Int
            get() = when {
                !isAwake -> screenSettings.standbyBrightness
                isNight -> screenSettings.nightBrightness
                else -> screenSettings.brightness
            }

        val brightnessPercent: Int get() = previewBrightnessPercent ?: scheduledBrightnessPercent

        /** Standby at brightness 0 covers the screen in black, as the backlight cannot go fully dark. */
        val isBlackout: Boolean get() = !isAwake && scheduledBrightnessPercent == 0

        val isAnyDialogVisible: Boolean
            get() = settingsDialog != null ||
                addressDialog != null ||
                availableUpdate != null ||
                isKioskPinDialogVisible

        /** Whether the player should be locked in front; null while the saved setting is still being read. */
        val isKioskWanted: Boolean?
            get() = isKioskEnabled?.let { isEnabled -> isEnabled && !isLocallyUnlocked }
    }

    private val _viewState = MutableStateFlow(ViewState())
    val viewState: StateFlow<ViewState> = _viewState.asStateFlow()

    private val _events = Channel<PlayerEvent>(Channel.BUFFERED)
    val events: Flow<PlayerEvent> = _events.receiveAsFlow()

    private var displayInfo: DisplayInfo? = null
    private var isPaired = false

    /** The add-on accepts [PlayerMessage.Telemetry] and this tablet is paired to one of its screens. */
    private var isTelemetryAccepted = false

    /** Location accuracy is offered once per launch, after the location permission is in hand. */
    private var hasOfferedLocationAccuracy = false
    private var discoveryJob: Job? = null
    private var standbyJob: Job? = null
    private var slideJob: Job? = null
    private var backToHomeJob: Job? = null
    private var alertTimeoutJob: Job? = null
    private var bannerTimeoutJob: Job? = null
    private var identifyJob: Job? = null
    private var screenStateSaveJob: Job? = null

    /** The scheduled home page when the clock last looked, so a change of home is seen once. */
    private var scheduledHome: Int? = null

    /** The time of day the home schedule follows; tests set their own. */
    @VisibleForTesting
    internal var timeOfDay: () -> LocalTime = LocalTime::now

    private val imageJobs = mutableMapOf<String, Job>()

    init {
        restoreLastScreen()
        observeConnectionStatus()
        observeConnectionFailures()
        observeServerMessages()
        observeNightSchedule()
        observeKiosk()
        observeAssist()
        observeSpeaker()
        onUserInteraction()
    }

    /** Tells Home Assistant what the speaker is doing, once the tablet is paired. */
    private fun observeSpeaker() {
        viewModelScope.launch {
            tabletSpeaker.status.collect { status ->
                if (isPaired) send(PlayerMessage.MediaStatus(status))
            }
        }
    }

    private fun observeAssist() {
        viewModelScope.launch {
            assistCoordinator.state.collect { assist ->
                val wasScreensaver = _viewState.value.isScreensaver

                _viewState.update { state ->
                    val isMuted = assist.isMuted || assist.phase == AssistPhases.MUTED

                    state.copy(
                        assist = assist,
                        remoteScreen = state.remoteScreen.withAssistMic(isMuted),
                    )
                }

                val isTurn = assist.phase == AssistPhases.HEARING ||
                    assist.phase == AssistPhases.THINKING ||
                    assist.phase == AssistPhases.SPEAKING

                if (wasScreensaver && isTurn) onUserInteraction()
            }
        }
    }

    override fun onCleared() {
        proximityWakeMonitor.stop()
        faceWakeMonitor.stop()
        telemetryReporter.stop()
        appLog.forwardOn(null)
        assistCoordinator.stop()
        connectionRepository.disconnect(this)
    }

    // region Display and connection

    /** The window was measured. The first time starts the connection; a new size asks for new documents. */
    fun onDisplayMeasured(measuredDisplay: DisplayInfo, forceReload: Boolean = false) {
        if (measuredDisplay.widthDp <= 0 || measuredDisplay.heightDp <= 0) return

        val previousDisplay = displayInfo
        displayInfo = measuredDisplay

        when {
            previousDisplay == null -> start()
            forceReload || !previousDisplay.hasSameSizeAs(measuredDisplay) -> connectionRepository.reconnect()
        }
    }

    private fun start() {
        viewModelScope.launch {
            savedStateHandle.get<String>(
                EXTRA_SERVER,
            )?.let { server -> preferencesRepository.setServer(server) }

            val server = preferencesRepository.server.first()

            if (server != null) connect(server) else searchForServer()
        }
    }

    private fun searchForServer() {
        _viewState.update { it.copy(infoPanel = InfoPanelState.Searching) }
        discoveryJob?.cancel()

        discoveryJob = viewModelScope.launch {
            val server = discoveryRepository.discoverServers().first()
            preferencesRepository.setServer(server)
            connect(server)
        }
    }

    /**
     * Kept reconnecting to a saved address that never answers — often a changed HA IP. Ask mDNS again without
     * dropping the saved server until a different one is found.
     */
    private fun observeConnectionFailures() {
        viewModelScope.launch {
            connectionRepository.consecutiveFailures.collect { failures ->
                if (failures > 0 && failures % REDISCOVER_AFTER_FAILURES == 0) tryRediscover()
            }
        }
    }

    private fun tryRediscover() {
        if (discoveryJob?.isActive == true) return

        discoveryJob = viewModelScope.launch {
            Timber.i("Connection keeps failing; looking for the add-on again")
            val discoveredServer = discoveryRepository.discoverServers().first()
            val savedServer = preferencesRepository.server.first()

            if (discoveredServer != savedServer) {
                preferencesRepository.setServer(discoveredServer)
                connect(discoveredServer)
            }
        }
    }

    private fun connect(server: String) {
        discoveryJob?.cancel()
        connectionRepository.connect(server, this, ::buildHello)
    }

    private suspend fun buildHello(): PlayerMessage.Hello {
        val display = displayInfo ?: DisplayInfo()

        return PlayerMessage.Hello(
            deviceId = preferencesRepository.deviceId(),
            deviceName = deviceRepository.deviceName,
            token = preferencesRepository.token.first(),
            widthDp = display.widthDp,
            heightDp = display.heightDp,
            density = display.density,
            appVersion = deviceRepository.appVersionCode,
            capabilities = PLAYER_CAPABILITIES,
            darkSystem = display.isSystemDark,
        )
    }

    private fun observeConnectionStatus() {
        viewModelScope.launch {
            connectionRepository.connectionState.map { it.status }.distinctUntilChanged().collect { status ->
                if (status != ConnectionStatus.CONNECTED) appLog.forwardOn(null)

                val hasMainDocument = _viewState.value.remoteScreen.hasMainDocument

                when (status) {
                    ConnectionStatus.CONNECTING -> if (!hasMainDocument && !isPaired) {
                        val server = connectionRepository.server.value.orEmpty()
                        _viewState.update { it.copy(infoPanel = InfoPanelState.Connecting(server)) }
                    }
                    ConnectionStatus.DISCONNECTED ->
                        _viewState.update { it.copy(infoPanel = InfoPanelState.Disconnected) }
                    ConnectionStatus.IDLE, ConnectionStatus.CONNECTED ->
                        _viewState.update { state ->
                            if (state.infoPanel is InfoPanelState.Disconnected) {
                                state.copy(infoPanel = null)
                            } else {
                                state
                            }
                        }
                }
            }
        }
    }

    /** Forces another hello while the snackbar is up; the connection loop already retries on its own. */
    fun onReconnectRequested() {
        connectionRepository.reconnect()
    }

    private fun send(message: PlayerMessage) {
        viewModelScope.launch { connectionRepository.send(message) }
    }

    private fun sendDeviceState() {
        val currentState = _viewState.value
        val batteryStatus = deviceRepository.batteryStatus()

        send(
            PlayerMessage.DeviceState(
                awake = currentState.isAwake,
                page = currentState.remoteScreen.page,
                battery = batteryStatus.levelPercent,
                charging = batteryStatus.isCharging,
                wifi = deviceRepository.wifiLevel(),
                kiosk = kioskManager.lockTaskState().name.lowercase(),
            ),
        )
    }

    private fun updateTelemetry() {
        val settings = _viewState.value.screenSettings

        telemetryReporter.update(
            scope = viewModelScope,
            isEnabled = isTelemetryAccepted && settings.reportTelemetry,
            wantsLocation = settings.shareLocation,
        ) { message -> connectionRepository.send(message) }
    }

    // endregion

    // region Messages from the add-on

    private fun observeServerMessages() {
        viewModelScope.launch {
            connectionRepository.receivedMessages.collect { received ->
                handleServerMessage(received.message)
                (received.message as? ServerMessage.Welcome)?.let { updateLogForwarding(it, received.connectionId) }
            }
        }
    }

    /** A Welcome from a replaced socket can arrive late; only the current connection decides forwarding. */
    private fun updateLogForwarding(welcome: ServerMessage.Welcome, connectionId: Long) {
        if (connectionId != connectionRepository.connectionState.value.connectionId) return

        appLog.forwardOn(connectionId.takeIf { isPaired && Protocol.CAPABILITY_APP_LOG in welcome.features })
    }

    @Suppress("CyclomaticComplexMethod")
    private suspend fun handleServerMessage(message: ServerMessage) {
        Timber.d("Message %s", message::class.simpleName)

        when (message) {
            is ServerMessage.Welcome -> onWelcome(message)
            is ServerMessage.Document -> onDocument(message)
            is ServerMessage.Vars -> {
                updateRemoteScreen { it.withVars(message) }
                saveScreenState()
            }
            is ServerMessage.Bitmap -> onBitmap(message)
            is ServerMessage.Settings -> {
                crashReporter.configure(message.sentry)
                onServerSettings(message.settings)
            }
            is ServerMessage.OpenPage -> {
                closeTopOverlay()
                showPage(message.index)
                onUserInteraction()
            }
            is ServerMessage.Close -> closeSlot(message.slot)
            is ServerMessage.Identify -> identify(message.seconds)
            is ServerMessage.Wake -> wake(message.awake)
            is ServerMessage.UpdateAvailable -> onUpdateAvailable(message)
            is ServerMessage.Toast -> _events.send(PlayerEvent.ShowMessage(message.text))
            is ServerMessage.Video -> onVideo(message)
            is ServerMessage.LiveMap -> onMap(message)
            is ServerMessage.LiveSearch -> onLiveSearch(message)
            is ServerMessage.SearchResults -> onSearchResults(message)
            is ServerMessage.CalendarDialog -> updateRemoteScreen { it.withCalendarDialog(message) }
            is ServerMessage.EnergyDashboard -> onEnergyDashboard(message)
            is ServerMessage.AssistPage -> onAssistPage(message)
            is ServerMessage.IntercomConfig -> onIntercomConfig(message)
            is ServerMessage.IntercomCommand -> intercomCoordinator.command(message.verb, message.clientId)
            is ServerMessage.NotificationBanner -> showNotificationBanner(message)
            ServerMessage.NotificationClear -> dismissNotificationBanner()
            is ServerMessage.NotificationTab -> _viewState.update { it.copy(notificationTab = message) }
            is ServerMessage.SentryTest -> viewModelScope.launch {
                send(PlayerMessage.SentryTestResult(message.requestId, crashReporter.test()))
            }
            is ServerMessage.AppLogAck -> Unit // AppLog handles delivery acknowledgements.
            is ServerMessage.ScreensaverPhoto -> onScreensaverPhoto(message)
            is ServerMessage.ScreensaverWeather -> onScreensaverWeather(message)
            is ServerMessage.Media -> tabletSpeaker.handle(message)
            ServerMessage.Restart -> _events.send(PlayerEvent.RestartApp)
            ServerMessage.Pong -> Unit
        }
    }

    private fun showNotificationBanner(message: ServerMessage.NotificationBanner) {
        bannerTimeoutJob?.cancel()
        _viewState.update { it.copy(notificationBanner = message) }

        bannerTimeoutJob = viewModelScope.launch {
            delay(message.timeout.coerceIn(1, NOTIFICATION_MAX_DURATION).seconds)
            dismissNotificationBanner()
        }
    }

    /** The pull tab was tapped or dragged down: the add-on opens the shade as an overlay document. */
    fun openNotificationShade() {
        if (_viewState.value.notificationTab?.visible != true) return

        dismissNotificationBanner()
        send(PlayerMessage.NotificationShade)
    }

    fun dismissNotificationBanner(button: Int? = null) {
        val banner = _viewState.value.notificationBanner ?: return
        bannerTimeoutJob?.cancel()
        _viewState.update { it.copy(notificationBanner = null) }
        send(PlayerMessage.NotificationAction(banner.id, button))
    }

    private suspend fun onWelcome(welcome: ServerMessage.Welcome) {
        if (welcome.pairingCode != null) crashReporter.configure(SentrySettings())

        dismissNotificationBanner()
        _viewState.update { it.copy(notificationTab = null) }
        closeSlot(Slot.OVERLAY)
        closeSlot(Slot.ALERT)

        welcome.token?.let { token ->
            preferencesRepository.setPairing(
                token = token,
                screenName = welcome.screenName,
                serverId = welcome.serverId,
            )
        }

        val pairingCode = welcome.pairingCode
        isPaired = pairingCode == null
        isTelemetryAccepted = isPaired && Protocol.CAPABILITY_TELEMETRY in welcome.features
        updateTelemetry()

        if (isPaired) welcome.serverId?.let { serverId -> preferencesRepository.setPairedServerId(serverId) }

        if (pairingCode != null) {
            val isPairedElsewhere = keepsPairingFrom(welcome)

            if (isPairedElsewhere) {
                Timber.i("Pairing code from another server (%s); keeping this tablet's token", welcome.serverId)
            } else {
                preferencesRepository.forget()
                forgetLastScreen()
            }

            val groupedCode = pairingCode.chunked(PAIRING_CODE_GROUP_SIZE).joinToString(" ")

            _viewState.update {
                it.copy(
                    remoteScreen = it.remoteScreen.cleared().withTimeZone(welcome.timeZone),
                    infoPanel = InfoPanelState.Pairing(groupedCode, isPairedElsewhere),
                )
            }
        } else {
            _viewState.update {
                it.copy(
                    remoteScreen = it.remoteScreen.withTimeZone(welcome.timeZone),
                    infoPanel = if (it.remoteScreen.hasMainDocument) null else it.infoPanel,
                )
            }
        }

        sendDeviceState()

        if (isPaired) send(PlayerMessage.MediaStatus(tabletSpeaker.status.value))
    }

    /**
     * A pairing code unpairs this tablet only when it comes from the add-on that holds its token. Any other server,
     * such as a test add-on found over mDNS, or an add-on too old to send its id, leaves the token and the saved
     * screen alone, so pointing the tablet back at its own add-on needs no new pairing.
     */
    private suspend fun keepsPairingFrom(welcome: ServerMessage.Welcome): Boolean {
        if (welcome.token != null || preferencesRepository.token.first() == null) return false

        val pairedServerId = preferencesRepository.pairedServerId.first()

        return pairedServerId == null || pairedServerId != welcome.serverId
    }

    private fun onDocument(document: ServerMessage.Document) {
        val bytes = decodeBase64OrNull(document.data)

        if (bytes == null) {
            Timber.w("Bad document data for %s", document.slot)

            return
        }

        updateRemoteScreen { it.withDocument(document, bytes) }

        when (document.slot) {
            Slot.MAIN -> {
                _viewState.update { it.copy(infoPanel = null) }
                showPage(_viewState.value.remoteScreen.pageAfterNewDocument)
                scheduledHome = currentHome().takeIf { _viewState.value.remoteScreen.homeSchedule.isNotEmpty() }
                viewModelScope.launch { lastScreenRepository.saveDocument(document) }
                saveScreenState(after = NEW_SCREEN_SAVE_DELAY, isReplacing = true)
            }
            Slot.ALERT -> {
                if (document.restartTimeout) scheduleAlertTimeout(document.timeout)

                if (_viewState.value.isScreensaver && !document.wakeOnShow) {
                    hideScreensaver()
                    restartClocks()
                }

                if (document.wakeOnShow) onUserInteraction()
            }
            Slot.OVERLAY -> onUserInteraction()
        }
    }

    private fun onBitmap(message: ServerMessage.Bitmap) {
        imageJobs[message.name]?.cancel()
        viewModelScope.launch { lastScreenRepository.saveBitmap(name = message.name, data = message.data) }

        imageJobs[message.name] = viewModelScope.launch {
            val bitmap = imageDecoder.decodeBitmap(message.data)
                ?: return@launch

            ensureActive()

            updateRemoteScreen {
                it.withBitmap(message.name, bitmap)
            }
        }
    }

    private suspend fun onVideo(message: ServerMessage.Video) {
        val server = connectionRepository.server.value ?: return
        val token = preferencesRepository.token.first() ?: return

        val video = SlotVideo(
            revision = message.rev,
            componentId = message.componentId,
            url = "http://$server${message.path}",
            token = token,
            crop = message.crop,
            page = message.page,
        )

        updateRemoteScreen { it.withVideo(message.slot, video) }
    }

    private fun onMap(message: ServerMessage.LiveMap) {
        val map = SlotMap(
            revision = message.rev,
            componentId = message.componentId,
            tileUrl = message.tileUrl,
            dark = message.dark,
            markers = message.markers,
        )

        updateRemoteScreen { it.withMap(message.slot, map) }
    }

    private fun onLiveSearch(message: ServerMessage.LiveSearch) {
        val search = SlotSearch(
            revision = message.rev,
            componentId = message.componentId,
            tileId = message.tileId,
            playerEntityId = message.playerEntityId,
            x = message.x,
            y = message.y,
            width = message.width,
            height = message.height,
            page = message.page,
        )

        updateRemoteScreen { it.withSearch(message.slot, search) }
    }

    private fun onSearchResults(message: ServerMessage.SearchResults) {
        updateRemoteScreen { it.withSearchResults(message.tileId, message.rows) }
    }

    private fun onEnergyDashboard(message: ServerMessage.EnergyDashboard) {
        updateRemoteScreen {
            it.withEnergyDashboard(
                message.slot,
                SlotEnergyDashboard(
                    revision = message.rev,
                    page = message.page,
                    tileId = message.tileId,
                    message = message,
                ),
            )
        }
    }

    private fun onAssistPage(message: ServerMessage.AssistPage) {
        updateRemoteScreen {
            it.withAssistPage(
                slot = message.slot,
                assist = SlotAssistPage(
                    revision = message.rev,
                    page = message.page,
                    tileId = message.tileId,
                    message = message,
                ),
            )
        }
    }

    fun toggleAssistMute() = assistCoordinator.toggleMute()

    fun onEnergyDashboardAction(tileId: String, verb: String) {
        val revision = _viewState.value.remoteScreen.documents[Slot.MAIN]?.revision ?: return
        sendAction(Slot.MAIN, revision, ActionRef(tileId, verb).encode())
    }

    fun dismissCalendarDialog() {
        val dialog = _viewState.value.remoteScreen.calendarDialog ?: return

        if (dialog.isMutating) return

        updateRemoteScreen { it.copy(calendarDialog = null) }
    }

    fun submitCalendarCreate(form: CalendarCreateForm) {
        val dialog = _viewState.value.remoteScreen.calendarDialog ?: return

        if (dialog.isMutating) return

        updateRemoteScreen { it.withCalendarMutating(true) }

        send(
            PlayerMessage.CalendarCreate(
                tileId = dialog.tileId,
                entityId = form.entityId,
                summary = form.summary,
                location = form.location,
                allDay = form.isAllDay,
                startDate = form.startDate.format(DateTimeFormatter.ISO_LOCAL_DATE),
                startTime = if (form.isAllDay) null else form.startTime.format(DateTimeFormatter.ISO_LOCAL_TIME),
                endDate = form.endDate.format(DateTimeFormatter.ISO_LOCAL_DATE),
                endTime = if (form.isAllDay) null else form.endTime.format(DateTimeFormatter.ISO_LOCAL_TIME),
            ),
        )
    }

    fun submitCalendarDelete() {
        val dialog = _viewState.value.remoteScreen.calendarDialog
        val event = dialog?.event

        if (dialog == null || event == null || dialog.isMutating) return

        updateRemoteScreen { it.withCalendarMutating(true) }

        send(
            PlayerMessage.CalendarDelete(
                tileId = dialog.tileId,
                entityId = event.entityId,
                uid = event.uid,
                recurrenceId = event.recurrenceId,
            ),
        )
    }

    fun onSearchQuery(tileId: String, query: String) {
        send(PlayerMessage.SearchQuery(tileId, query))
    }

    fun onSearchPlay(tileId: String, uri: String) {
        val metadata = ActionRef(tileId, "play_uri", uri).encode()
        val slot = _viewState.value.remoteScreen.playingSearch?.first ?: Slot.MAIN
        val revision = _viewState.value.remoteScreen.documents[slot]?.revision ?: return
        sendAction(slot, revision, metadata)
    }

    fun onSearchEnqueue(tileId: String, uri: String) {
        val metadata = ActionRef(tileId, "enqueue_uri", uri).encode()
        val slot = _viewState.value.remoteScreen.playingSearch?.first ?: Slot.MAIN
        val revision = _viewState.value.remoteScreen.documents[slot]?.revision ?: return
        sendAction(slot, revision, metadata)
    }

    private fun sendAction(slot: Slot, revision: Int, metadata: String) {
        send(
            PlayerMessage.Action(
                slot = slot,
                rev = revision,
                metadata = metadata,
                page = _viewState.value.remoteScreen.page,
            ),
        )
    }

    /** The add-on starts the camera's stream again, as Home Assistant ends one nobody watched for a while. */
    fun onVideoFailed(slot: Slot, video: SlotVideo, httpCode: Int?) {
        updateRemoteScreen { it.withoutVideo(slot, video) }

        send(
            PlayerMessage.VideoFailed(
                slot = slot,
                rev = video.revision,
                componentId = video.componentId,
                httpCode = httpCode,
            ),
        )
    }

    private suspend fun onUpdateAvailable(update: ServerMessage.UpdateAvailable) {
        if (connectionRepository.server.value == null || preferencesRepository.token.first() == null) return

        // Enrolled kiosks install on their own; other tablets still get the confirm dialog.
        if (kioskManager.isDeviceOwner()) {
            viewModelScope.launch { installUpdate(update, silent = true) }

            return
        }

        _viewState.update { it.copy(availableUpdate = update) }
    }

    private fun scheduleAlertTimeout(timeoutSeconds: Int) {
        alertTimeoutJob?.cancel()

        if (timeoutSeconds <= 0) return

        alertTimeoutJob = viewModelScope.launch {
            delay(timeoutSeconds.seconds)
            closeSlot(Slot.ALERT)
        }
    }

    private fun identify(seconds: Int) {
        identifyJob?.cancel()

        identifyJob = viewModelScope.launch {
            val screenName = preferencesRepository.screenName.first() ?: deviceRepository.model
            _viewState.update { it.copy(identifyScreenName = screenName) }
            wake(true)
            delay(seconds.coerceIn(MIN_IDENTIFY_SECONDS, MAX_IDENTIFY_SECONDS).seconds)
            _viewState.update { it.copy(identifyScreenName = null) }
        }
    }

    // endregion

    // region Documents and pages

    /** A tap in a document. Local verbs are handled here; the rest go to the add-on, shown at once if predicted. */
    fun onDocumentAction(slot: Slot, revision: Int, metadata: String) {
        onUserInteraction()
        val actionRef = ActionRef.decode(metadata) ?: return

        if (tech.shaffersoftworks.remotescreens.player.BuildConfig.DEBUG) {
            Timber.tag("InputDiagnostics").d(
                "documentAction slot=%s revision=%d verb=%s local=%b",
                slot,
                revision,
                actionRef.verb,
                actionRef.local,
            )
        }

        if (actionRef.local) {
            handleLocalAction(slot, actionRef)

            return
        }

        _viewState.value.remoteScreen.withPrediction(slot, metadata)?.let { predicted ->
            _viewState.update { it.copy(remoteScreen = predicted) }
        }

        sendAction(slot, revision, metadata)
    }

    /** The keyboard closed on a text field of document [revision] in [slot]: the add-on runs [metadata] with [text]. */
    fun onDocumentTextInput(slot: Slot, revision: Int, metadata: String, text: String) {
        onUserInteraction()

        send(
            PlayerMessage.TextInput(
                slot = slot,
                rev = revision,
                metadata = metadata,
                text = text,
                page = _viewState.value.remoteScreen.page,
            ),
        )
    }

    private fun handleLocalAction(slot: Slot, actionRef: ActionRef) {
        val remoteScreen = _viewState.value.remoteScreen

        when (actionRef.verb) {
            "page" -> actionRef.arg.toIntOrNull()?.let(::showPage)
            "next" -> remoteScreen.nextSwipePage?.let(::showPage)
            "prev" -> remoteScreen.previousSwipePage?.let(::showPage)
            "back" -> showPage(actionRef.arg.toIntOrNull() ?: currentHome())
            "close" -> closeSlot(slot)
            "settings" -> {
                updateRemoteScreen { it.withDrawerClosed() }
                openSettings()
            }
            "set" -> {
                val parts = actionRef.arg.split('|', limit = 2)

                if (parts.size == 2) {
                    parts[1].toIntOrNull()?.let { value ->
                        updateRemoteScreen { it.withLocalInt(parts[0], value) }
                    }
                }
            }
            "url" -> actionRef.arg.takeIf { it.isNotBlank() }?.let { url ->
                viewModelScope.launch { _events.send(PlayerEvent.OpenUrl(url)) }
            }
            "assist" -> toggleAssistMute()
        }
    }

    /** Back closes a card first, then the navigation drawer, then goes home. */
    fun onBack() {
        val remoteScreen = _viewState.value.remoteScreen

        when {
            closeTopOverlay() -> Unit
            remoteScreen.isDrawerOpen -> updateRemoteScreen { it.withDrawerClosed() }
            _viewState.value.notificationBanner != null -> dismissNotificationBanner()
            remoteScreen.page != currentHome() -> showPage(currentHome())
        }
    }

    private fun showPage(index: Int) {
        updateRemoteScreen { it.withPage(index).withDrawerClosed() }
        send(PlayerMessage.PageShown(_viewState.value.remoteScreen.page))
        sendDeviceState()
        saveScreenState()

        if (isIntercomPage(index)) {
            viewModelScope.launch { requestMicrophoneIfNeeded() }
        }
    }

    /** Closes [slot], and tells the add-on so it stops rebuilding the document and sending it again. */
    private fun closeSlot(slot: Slot) {
        if (slot == Slot.ALERT) alertTimeoutJob?.cancel()

        if (slot == Slot.MAIN) return

        val document = _viewState.value.remoteScreen.documents[slot] ?: return
        updateRemoteScreen { it.closed(slot) }
        sendAction(slot, document.revision, CLOSE_METADATA)
    }

    private fun closeTopOverlay(): Boolean {
        val topOverlay = _viewState.value.remoteScreen.topOverlay ?: return false
        closeSlot(topOverlay)

        return true
    }

    // region Last screen

    /**
     * Shows the main screen saved on the last run, so a tablet that starts while the add-on is out of reach shows its
     * screen (with the disconnected notice) instead of the Connecting panel. A document from the add-on that arrives
     * first wins, and the add-on's next document replaces this one.
     */
    private fun restoreLastScreen() {
        viewModelScope.launch {
            val saved = lastScreenRepository.load() ?: return@launch
            val bytes = decodeBase64OrNull(saved.document.data) ?: return@launch

            val current = _viewState.value

            if (current.remoteScreen.hasMainDocument || current.infoPanel is InfoPanelState.Pairing) return@launch

            showSavedScreen(saved = saved, bytes = bytes)

            for ((name, data) in saved.bitmaps) {
                val bitmap = imageDecoder.decodeBitmap(data) ?: continue

                updateRemoteScreen { it.withBitmap(name, bitmap) }
            }
        }
    }

    private fun showSavedScreen(saved: LastScreen, bytes: ByteArray) {
        val document = if (saved.values.isEmpty()) saved.document else saved.document.copy(vars = saved.values)

        _viewState.update { state ->
            state.copy(
                remoteScreen = state.remoteScreen.withDocument(document, bytes).withPage(saved.page),
                infoPanel = state.infoPanel.takeIf { panel -> panel is InfoPanelState.Disconnected },
            )
        }
    }

    /**
     * Saves the main screen's values and page after [after], unless a save is already waiting. With [isReplacing], a
     * waiting save is dropped and this one takes its place.
     */
    private fun saveScreenState(after: Duration = SCREEN_STATE_SAVE_DELAY, isReplacing: Boolean = false) {
        if (screenStateSaveJob?.isActive == true && !isReplacing) return

        screenStateSaveJob?.cancel()

        screenStateSaveJob = viewModelScope.launch {
            delay(after)
            val screen = _viewState.value.remoteScreen

            if (screen.hasMainDocument) {
                lastScreenRepository.saveState(values = screen.values.values.toList(), page = screen.page)
            }
        }
    }

    private fun forgetLastScreen() {
        screenStateSaveJob?.cancel()
        viewModelScope.launch { lastScreenRepository.clear() }
    }

    // endregion

    private inline fun updateRemoteScreen(transform: (RemoteScreenState) -> RemoteScreenState) {
        _viewState.update { it.copy(remoteScreen = transform(it.remoteScreen)) }
    }

    // endregion

    // region Standby, night and back to home

    /** Any touch: wake up, and start the standby and back-to-home clocks again. */
    fun onUserInteraction() {
        val isWaking = !_viewState.value.isAwake || _viewState.value.isScreensaver
        hideScreensaver()

        if (isWaking) openWakePage()

        if (!_viewState.value.isAwake) {
            setAwake(true)
        } else {
            // The panel can stay dark after a wake lock that did not take. A later near or touch tries again.
            screenPowerRepository.turnScreenOn()
        }

        restartClocks()
    }

    private fun restartClocks() {
        standbyJob?.cancel()
        backToHomeJob?.cancel()
        val settings = _viewState.value.screenSettings
        Timber.d("Standby clock restarted: %d min", settings.standbyMinutes)

        if (settings.screensaver.enabled && settings.standbyMinutes > 0) {
            standbyJob = viewModelScope.launch {
                delay(settings.standbyMinutes.minutes)
                showScreensaver()

                if (settings.screensaver.minutes > 0) {
                    delay(settings.screensaver.minutes.minutes)
                    setAwake(isAwake = false)
                }
            }
        } else if (settings.standbyMinutes > 0) {
            standbyJob = viewModelScope.launch {
                delay(settings.standbyMinutes.minutes)
                setAwake(isAwake = false)
            }
        }

        if (settings.backToHomeSeconds > 0) {
            backToHomeJob = viewModelScope.launch {
                delay(settings.backToHomeSeconds.seconds)

                if (_viewState.value.remoteScreen.topOverlay == Slot.ALERT) return@launch

                closeTopOverlay()
                showPage(currentHome())
            }
        }
    }

    /** The screen's page on wake, if it has one: shown under any open card or alert. */
    private fun openWakePage() {
        val remoteScreen = _viewState.value.remoteScreen
        val wakePage = remoteScreen.wakePage ?: return

        if (remoteScreen.hasMainDocument && wakePage != remoteScreen.page) showPage(wakePage)
    }

    /** The home page now: the screen's schedule by time of day, or its one home page. */
    private fun currentHome(): Int = _viewState.value.remoteScreen.homePageAt(minuteOfDay(timeOfDay()))

    /**
     * When the schedule's home page changes, a tablet that is asleep, in the screensaver, or still on the old home
     * page goes to the new one. One that someone is using stays put; back to home takes it there later.
     */
    private fun followHomeSchedule() {
        val state = _viewState.value
        val remoteScreen = state.remoteScreen
        val home = currentHome().takeIf { remoteScreen.hasMainDocument && remoteScreen.homeSchedule.isNotEmpty() }
        val previous = scheduledHome
        scheduledHome = home

        if (home == null || previous == null || previous == home) return

        val isIdle = !state.isAwake || state.isScreensaver || remoteScreen.page == previous

        if (isIdle && remoteScreen.topOverlay == null) showPage(home)
    }

    private fun wake(isAwake: Boolean) {
        if (isAwake) onUserInteraction() else setAwake(false)
    }

    private fun setAwake(isAwake: Boolean) {
        if (!isAwake) hideScreensaver()

        if (_viewState.value.isAwake == isAwake) return

        Timber.d("Awake: %b", isAwake)
        _viewState.update { it.copy(isAwake = isAwake) }
        // Listen before the panel locks, so a near edge during the transition is not dropped.
        updateWakeMonitors()
        updateScreenPower()
        sendDeviceState()
    }

    private fun showScreensaver() {
        if (_viewState.value.isScreensaver || !_viewState.value.isAwake) return

        _viewState.update { it.copy(isScreensaver = true) }
        send(PlayerMessage.Screensaver(showing = true))
        restartSlideClock()
        updateWakeMonitors()
    }

    private fun hideScreensaver() {
        slideJob?.cancel()

        if (!_viewState.value.isScreensaver) return

        _viewState.update { it.copy(isScreensaver = false) }
        send(PlayerMessage.Screensaver(showing = false))
        updateWakeMonitors()
    }

    private fun restartSlideClock() {
        slideJob?.cancel()
        val seconds = _viewState.value.screenSettings.screensaver.seconds

        slideJob = viewModelScope.launch {
            while (isActive) {
                delay(seconds.seconds)

                if (!_viewState.value.isScreensaver) return@launch

                promoteScreensaverPhoto()
            }
        }
    }

    private fun promoteScreensaverPhoto() {
        val state = _viewState.value
        val nextPhoto = state.screensaverNextPhoto ?: return
        val nextId = state.screensaverNextId ?: return

        _viewState.update {
            it.copy(
                screensaverPhotoId = nextId,
                screensaverPhoto = nextPhoto,
                screensaverNextId = null,
                screensaverNextPhoto = null,
            )
        }
    }

    private fun onScreensaverPhoto(message: ServerMessage.ScreensaverPhoto) {
        viewModelScope.launch {
            val bitmap = imageDecoder.decodeBitmap(message.data) ?: return@launch

            ensureActive()

            _viewState.update { state ->
                val isCurrent = state.screensaverPhotoId == null || !state.isScreensaver

                if (isCurrent) {
                    state.copy(
                        screensaverPhotoId = message.id,
                        screensaverPhoto = bitmap,
                        screensaverNextId = null,
                        screensaverNextPhoto = null,
                    )
                } else if (message.id != state.screensaverPhotoId) {
                    state.copy(screensaverNextId = message.id, screensaverNextPhoto = bitmap)
                } else {
                    state
                }
            }
        }
    }

    private fun onScreensaverWeather(message: ServerMessage.ScreensaverWeather) {
        viewModelScope.launch {
            val icon = message.icon.takeIf { it.isNotEmpty() }?.let { imageDecoder.decodeBitmap(it) }

            ensureActive()

            _viewState.update {
                it.copy(
                    screensaverCondition = message.condition,
                    screensaverTemperature = message.temperature,
                    screensaverIcon = icon ?: it.screensaverIcon,
                )
            }
        }
    }

    private fun updateScreenPower() {
        val state = _viewState.value

        // Face wake needs the panel on (blackout); lockNow often stops the camera.
        if (!state.isAwake && state.screenSettings.wantsScreenOff() && !isFaceWakeActive()) {
            screenPowerRepository.turnScreenOff()
        } else {
            screenPowerRepository.turnScreenOn()
        }

        syncAssist()
    }

    /**
     * Face listens while the screen is asleep or the screensaver is showing (the camera needs the panel).
     * Proximity stays registered whenever it is turned on, including while the screen is on: a near sample then
     * restarts the standby clock, and a short pulse is not missed between locking and listening.
     */
    private fun updateWakeMonitors() {
        val state = _viewState.value
        val settings = state.screenSettings

        if (settings.wakeOnProximity && proximityWakeMonitor.isUsable()) {
            proximityWakeMonitor.start { onUserInteraction() }
        } else {
            proximityWakeMonitor.stop()
        }

        faceWakeMonitor.stop()

        if (shouldListenForFace(state)) {
            faceWakeMonitor.start { onUserInteraction() }
        }
    }

    private fun shouldListenForFace(state: ViewState): Boolean {
        if (state.isAwake && !state.isScreensaver) return false

        return state.screenSettings.wakeOnFace && faceWakeMonitor.isUsable()
    }

    /** Face path would run: setting on and a usable front camera (independent of proximity). */
    private fun isFaceWakeActive(): Boolean {
        val settings = _viewState.value.screenSettings

        return settings.wakeOnFace && faceWakeMonitor.isUsable()
    }

    fun onCameraPermissionResult(granted: Boolean) {
        if (!granted) {
            _events.trySend(PlayerEvent.ShowMessageResource(R.string.camera_permission_denied))
        }

        updateScreenPower()
        updateWakeMonitors()
    }

    fun onLocationPermissionResult(granted: Boolean) {
        if (!granted) {
            _events.trySend(PlayerEvent.ShowMessageResource(R.string.location_permission_denied))
        }

        updateTelemetry()

        if (granted) offerLocationAccuracy()
    }

    fun onMicrophonePermissionResult(granted: Boolean) {
        isMicrophonePromptOpen = false

        if (!granted) {
            _events.trySend(PlayerEvent.ShowMessageResource(R.string.microphone_permission_denied))

            return
        }

        viewModelScope.launch { startIntercom() }
    }

    private var intercomConfig: ServerMessage.IntercomConfig? = null
    private var isMicrophonePromptOpen = false

    private fun onIntercomConfig(config: ServerMessage.IntercomConfig) {
        intercomConfig = config
        viewModelScope.launch { startIntercom() }
    }

    private fun isIntercomPage(index: Int): Boolean {
        val config = intercomConfig ?: return false

        return config.enabled && index in config.pageIndexes
    }

    /**
     * A device-owner kiosk already granted the microphone. Everyone else is asked at connect and again on the
     * intercom page, but only while Android has not granted it.
     */
    private suspend fun requestMicrophoneIfNeeded() {
        if (kioskManager.isDeviceOwner() ||
            intercomCoordinator.hasMicrophone() ||
            isMicrophonePromptOpen
        ) {
            return
        }

        isMicrophonePromptOpen = true
        _events.send(PlayerEvent.RequestMicrophonePermission)
    }

    private suspend fun startIntercom() {
        val config = intercomConfig
        val server = connectionRepository.server.value

        when {
            config == null || server == null -> Unit
            !config.enabled -> {
                intercomCoordinator.stop()
                _viewState.update { it.copy(isIntercomCall = false) }
            }
            !intercomCoordinator.hasMicrophone() -> requestMicrophoneIfNeeded()
            else -> intercomCoordinator.start(
                scope = viewModelScope,
                url = intercomSignalingUrl(playerServer = server, port = config.port),
                clientId = intercomClientId(preferencesRepository.deviceId()),
                displayName = config.displayName,
                onReport = { report ->
                    _viewState.update { it.copy(isIntercomCall = report.busy) }
                    syncAssist()
                    viewModelScope.launch { connectionRepository.send(report) }
                },
                onWake = { onUserInteraction() },
            )
        }
    }

    /** The location-accuracy prompt closed. Put the kiosk allow-list back, then take a fix if it was turned on. */
    fun onLocationAccuracyResult(isEnabled: Boolean) {
        kioskManager.setLocationAccuracyDialogAllowed(false)

        if (!isEnabled) {
            _events.trySend(PlayerEvent.ShowMessageResource(R.string.location_accuracy_denied))
        }

        updateTelemetry()
    }

    /** The window is shown again. After standby turned the screen off, that means the power button was pressed. */
    fun onResumed() {
        _viewState.update { it.copy(
            isBatteryRestricted = !deviceRepository.isIgnoringBatteryOptimizations(),
        ) }

        if (screenPowerRepository.isScreenOff) onUserInteraction()
    }

    private fun applyScreenSettings(settings: ScreenSettings) {
        _viewState.update { it.copy(
            screenSettings = settings,
            isNight = settings.isNightAt(LocalTime.now()),
        ) }

        onUserInteraction()
    }

    /**
     * The add-on sends the settings again on every reconnect and layout save, so they are not a touch: they never wake
     * the screen, and the clocks only start again when their own times change.
     */
    private fun onServerSettings(settings: ScreenSettings) {
        val previous = _viewState.value
        val previousSettings = previous.screenSettings

        val screensaverChanged = screensaverTimersChanged(previous = previousSettings, settings = settings)

        _viewState.update {
            it.copy(
                screenSettings = settings,
                isNight = settings.isNightAt(LocalTime.now()),
            )
        }

        if (shouldHideScreensaver(previous = previous, settings = settings)) {
            hideScreensaver()
        }

        when {
            !_viewState.value.isAwake && settings.standbyMinutes == 0 -> onUserInteraction()
            standbyClockChanged(
                previous = previousSettings,
                settings = settings,
                screensaverChanged = screensaverChanged,
            ) -> restartClocks()
        }

        if (powerSettingsChanged(
                previous = previousSettings,
                settings = settings,
                screensaverChanged = screensaverChanged,
            )
        ) {
            updateScreenPower()
            updateWakeMonitors()
        }

        if (settings.wakeOnFace && !previousSettings.wakeOnFace && !faceWakeMonitor.hasCameraPermission()) {
            viewModelScope.launch { _events.send(PlayerEvent.RequestCameraPermission) }
        }

        onTelemetrySettings(settings, previousSettings)

        if (settings.kiosk != _viewState.value.isKioskEnabled) {
            viewModelScope.launch { preferencesRepository.setKioskEnabled(settings.kiosk) }
        }

        requestAssistMicrophone(settings = settings, previousSettings = previousSettings)
        syncAssist()
    }

    private fun screensaverTimersChanged(previous: ScreenSettings, settings: ScreenSettings): Boolean =
        previous.screensaver.enabled != settings.screensaver.enabled ||
            previous.screensaver.minutes != settings.screensaver.minutes

    private fun shouldHideScreensaver(previous: ViewState, settings: ScreenSettings): Boolean =
        previous.isScreensaver && (!settings.screensaver.enabled || settings.standbyMinutes == 0)

    private fun standbyClockChanged(
        previous: ScreenSettings,
        settings: ScreenSettings,
        screensaverChanged: Boolean,
    ): Boolean = settings.standbyMinutes != previous.standbyMinutes ||
        settings.backToHomeSeconds != previous.backToHomeSeconds ||
        screensaverChanged

    private fun powerSettingsChanged(
        previous: ScreenSettings,
        settings: ScreenSettings,
        screensaverChanged: Boolean,
    ): Boolean {
        val wakeChanged = settings.wakeOnFace != previous.wakeOnFace ||
            settings.wakeOnProximity != previous.wakeOnProximity

        return settings.standbyScreenOff != previous.standbyScreenOff || wakeChanged || screensaverChanged
    }

    private fun requestAssistMicrophone(settings: ScreenSettings, previousSettings: ScreenSettings) {
        if (!settings.assist || previousSettings.assist || intercomCoordinator.hasMicrophone()) {
            return
        }

        viewModelScope.launch { requestMicrophoneIfNeeded() }
    }

    private fun syncAssist() {
        val state = _viewState.value

        viewModelScope.launch {
            assistCoordinator.apply(
                config = AssistSessionConfig(
                    isEnabled = state.screenSettings.assist,
                    wakeWordId = state.screenSettings.assistWakeWord,
                    pipelineId = state.screenSettings.assistPipeline,
                    isPaused = state.isIntercomCall,
                    isScreenOff = screenPowerRepository.isScreenOff,
                    server = connectionRepository.server.value,
                    token = preferencesRepository.token.first(),
                ),
                onWake = { onUserInteraction() },
            )
        }
    }

    private fun onTelemetrySettings(settings: ScreenSettings, previousSettings: ScreenSettings) {
        val hasTelemetryChanged = settings.reportTelemetry != previousSettings.reportTelemetry ||
            settings.shareLocation != previousSettings.shareLocation

        if (hasTelemetryChanged) updateTelemetry()

        if (isLocationWanted(settings) && !isLocationWanted(previousSettings)) {
            locationAccuracy.enableLocationServices()

            if (telemetryReporter.hasLocationPermission()) {
                offerLocationAccuracy()
            } else {
                viewModelScope.launch { _events.send(PlayerEvent.RequestLocationPermission) }
            }
        }
    }

    /** Asks once per launch. Android shows its own confirm button; a locked kiosk lets that screen through. */
    private fun offerLocationAccuracy() {
        if (hasOfferedLocationAccuracy || !isLocationWanted(_viewState.value.screenSettings)) return

        if (!telemetryReporter.hasLocationPermission()) return

        hasOfferedLocationAccuracy = true

        viewModelScope.launch {
            val sender = locationAccuracy.findAccuracyPrompt() ?: return@launch
            kioskManager.setLocationAccuracyDialogAllowed(true)
            _events.send(PlayerEvent.RequestLocationAccuracy(sender))
        }
    }

    private fun isLocationWanted(settings: ScreenSettings): Boolean = settings.reportTelemetry && settings.shareLocation

    private fun observeNightSchedule() {
        viewModelScope.launch {
            while (true) {
                _viewState.update { it.copy(
                    isNight = it.screenSettings.isNightAt(LocalTime.now()),
                ) }

                followHomeSchedule()
                delay(NIGHT_CHECK_INTERVAL_MS.milliseconds)
            }
        }
    }

    // endregion

    // region Kiosk

    private fun observeKiosk() {
        viewModelScope.launch {
            combine(
                preferencesRepository.isKioskEnabled,
                preferencesRepository.isKioskSuppressed,
            ) { isEnabled, isSuppressed -> isEnabled to isSuppressed }
                .collect { (isEnabled, isSuppressed) ->
                    _viewState.update {
                        it.copy(
                            isKioskEnabled = isEnabled,
                            isLocallyUnlocked = isEnabled && isSuppressed,
                        )
                    }
                }
        }
    }

    /** The activity locked or unlocked itself; the add-on shows how. */
    fun onKioskStateChanged() {
        sendDeviceState()
    }

    fun onKioskPinEntered(pin: String) {
        val kioskPin = _viewState.value.screenSettings.kioskPin
        _viewState.update { it.copy(isKioskPinDialogVisible = false) }

        if (kioskPin != null && pin == kioskPin) {
            openSettingsDialog(isPinVerified = true)
        } else {
            viewModelScope.launch { _events.send(
                PlayerEvent.ShowMessageResource(R.string.kiosk_pin_wrong),
            ) }
        }

        onUserInteraction()
    }

    fun onKioskPinDismissed() {
        _viewState.update { it.copy(isKioskPinDialogVisible = false) }
        onUserInteraction()
    }

    fun onUnlockKioskRequested() {
        onSettingsDismissed()
        viewModelScope.launch { preferencesRepository.setKioskSuppressed(true) }
    }

    fun onLockKioskAgainRequested() {
        onSettingsDismissed()
        viewModelScope.launch { preferencesRepository.setKioskSuppressed(false) }
    }

    fun onRemoveDeviceOwnerRequested() {
        onSettingsDismissed()
        kioskManager.removeDeviceOwner()
    }

    // endregion

    // region Settings dialog

    /** While the kiosk is locked and has a PIN, the PIN comes first. */
    private fun openSettings() {
        val currentState = _viewState.value

        if (currentState.isKioskWanted == true && currentState.screenSettings.kioskPin != null) {
            _viewState.update { it.copy(isKioskPinDialogVisible = true) }
        } else {
            openSettingsDialog(isPinVerified = false)
        }
    }

    private fun openSettingsDialog(isPinVerified: Boolean) {
        _viewState.update { currentState ->
            val isKioskLocked = currentState.isKioskWanted == true

            val kioskAction = when {
                currentState.isKioskEnabled != true -> null
                currentState.isLocallyUnlocked -> KioskAction.LOCK_AGAIN
                isPinVerified -> KioskAction.UNLOCK
                else -> null
            }

            currentState.copy(
                settingsDialog = SettingsDialogState(
                    server = connectionRepository.server.value,
                    // Lock task blocks the system screens these buttons open.
                    canOfferSelfStart = !isKioskLocked && !deviceRepository.canSelfStart(),
                    canOfferScreenOff = !isKioskLocked &&
                        currentState.screenSettings.wantsScreenOff() &&
                        !screenPowerRepository.canTurnScreenOff(),
                    canOfferUnrestrictedBattery = !isKioskLocked &&
                        currentState.screenSettings.standbyScreenOff &&
                        !deviceRepository.isIgnoringBatteryOptimizations(),
                    canOfferCameraPermission = !isKioskLocked &&
                        currentState.screenSettings.wakeOnFace &&
                        !faceWakeMonitor.hasCameraPermission(),
                    canOfferMicrophonePermission = canOfferAssistMicrophone(
                        isKioskLocked = isKioskLocked,
                        settings = currentState.screenSettings,
                    ),
                    canOfferLocationPermission = !isKioskLocked && canOfferLocationPermission(),
                    wakeOnFaceUnavailableNote = wakeOnFaceUnavailableNote(
                        currentState.screenSettings.wakeOnFace,
                    ),
                    kioskAction = kioskAction,
                    canRemoveDeviceOwner = !isKioskLocked && kioskManager.isDeviceOwner(),
                ),
            )
        }

        offerNetworkDebugging()
    }

    /** Lock task would hide the root manager's prompt and ADB's own, so a locked kiosk is not offered it. */
    private fun offerNetworkDebugging() {
        if (_viewState.value.isKioskWanted == true) return

        viewModelScope.launch {
            if (!networkDebuggingRepository.isRooted()) return@launch

            updateNetworkDebugging(
                NetworkDebuggingState(
                    isEnabled = networkDebuggingRepository.isEnabled(),
                    address = networkDebuggingRepository.address(),
                ),
            )
        }
    }

    fun onNetworkDebuggingChangeRequested(isEnabled: Boolean) {
        val current = _viewState.value.settingsDialog?.networkDebugging ?: return

        if (current.isBusy) return

        updateNetworkDebugging(current.copy(isBusy = true, errorRes = null))

        viewModelScope.launch {
            val result = networkDebuggingRepository.setEnabled(isEnabled)

            updateNetworkDebugging(
                NetworkDebuggingState(
                    isEnabled = if (result == NetworkDebuggingResult.DONE) isEnabled else current.isEnabled,
                    address = networkDebuggingRepository.address(),
                    errorRes = when (result) {
                        NetworkDebuggingResult.DONE -> null
                        NetworkDebuggingResult.NO_ROOT -> R.string.network_debugging_no_root
                        NetworkDebuggingResult.FAILED -> R.string.network_debugging_failed
                    },
                ),
            )
        }
    }

    private fun updateNetworkDebugging(state: NetworkDebuggingState) {
        _viewState.update { it.copy(settingsDialog = it.settingsDialog?.copy(networkDebugging = state)) }
    }

    private fun canOfferAssistMicrophone(isKioskLocked: Boolean, settings: ScreenSettings): Boolean =
        !isKioskLocked && settings.assist && !intercomCoordinator.hasMicrophone()

    fun onSettingsBrightnessPreview(brightnessPercent: Int) {
        _viewState.update { it.copy(previewBrightnessPercent = brightnessPercent) }
    }

    fun onSettingsConfirmed(brightnessPercent: Int, isDarkMode: Boolean, standbyMinutes: Int) {
        val currentSettings = _viewState.value.screenSettings

        val changedSettings = currentSettings.copy(
            brightness = brightnessPercent,
            darkMode = isDarkMode,
            standbyMinutes = standbyMinutes,
        )

        if (changedSettings != currentSettings) {
            applyScreenSettings(changedSettings)
            send(PlayerMessage.SettingsChanged(changedSettings))
        }

        onSettingsDismissed()
    }

    fun onSettingsDismissed() {
        _viewState.update { it.copy(settingsDialog = null, previewBrightnessPercent = null) }
        onUserInteraction()
    }

    fun onChangeServerRequested() {
        onSettingsDismissed()
        openAddressDialog()
    }

    fun onForgetRequested() {
        _viewState.update { state ->
            state.copy(
                settingsDialog = state.settingsDialog?.copy(isForgetConfirmationVisible = true),
            )
        }
    }

    fun onForgetCancelled() {
        _viewState.update { state ->
            state.copy(
                settingsDialog = state.settingsDialog?.copy(isForgetConfirmationVisible = false),
            )
        }
    }

    fun onForgetConfirmed() {
        onSettingsDismissed()

        viewModelScope.launch {
            crashReporter.configure(SentrySettings())
            preferencesRepository.forget(resetDeviceId = true)
            forgetLastScreen()
            updateRemoteScreen { it.cleared() }
            connectionRepository.reconnect()
        }
    }

    fun onAllowScreenOffRequested() {
        onSettingsDismissed()
        viewModelScope.launch { _events.send(PlayerEvent.OpenScreenOffAdminSettings) }
    }

    fun onAllowUnrestrictedBatteryRequested() {
        onSettingsDismissed()
        viewModelScope.launch { _events.send(PlayerEvent.RequestUnrestrictedBattery) }
    }

    fun onAllowCameraPermissionRequested() {
        onSettingsDismissed()
        viewModelScope.launch { _events.send(PlayerEvent.RequestCameraPermission) }
    }

    fun onAllowMicrophonePermissionRequested() {
        onSettingsDismissed()
        viewModelScope.launch { _events.send(PlayerEvent.RequestMicrophonePermission) }
    }

    private fun canOfferLocationPermission(): Boolean =
        isLocationWanted(_viewState.value.screenSettings) && !telemetryReporter.hasLocationPermission()

    fun onAllowLocationPermissionRequested() {
        onSettingsDismissed()
        viewModelScope.launch { _events.send(PlayerEvent.RequestLocationPermission) }
    }

    @StringRes
    private fun wakeOnFaceUnavailableNote(wakeOnFace: Boolean): Int? = when {
        !wakeOnFace -> null
        faceWakeMonitor.isLowRamDevice() -> R.string.face_wake_low_ram
        !faceWakeMonitor.hasFrontCamera() -> R.string.face_wake_no_camera
        else -> null
    }

    fun onAllowSelfStartRequested() {
        onSettingsDismissed()
        viewModelScope.launch { _events.send(PlayerEvent.OpenOverlayPermissionSettings) }
    }

    // endregion

    // region Address dialog

    fun openAddressDialog() {
        viewModelScope.launch {
            val savedServer = preferencesRepository.server.first().orEmpty()

            _viewState.update { it.copy(
                addressDialog = AddressDialogState(initialAddress = savedServer),
            ) }
        }
    }

    fun onAddressConfirmed(input: String) {
        onAddressDismissed()
        val server = normalizeServerAddress(input) ?: return

        viewModelScope.launch {
            preferencesRepository.setServer(server)
            updateRemoteScreen { it.cleared() }
            connect(server)
        }
    }

    fun onAddressDismissed() {
        _viewState.update { it.copy(addressDialog = null) }
    }

    // endregion

    // region Updates

    fun onCheckForUpdatesRequested() {
        if (_viewState.value.settingsDialog?.isCheckingForUpdates == true) return

        viewModelScope.launch {
            val server = connectionRepository.server.value
            val token = preferencesRepository.token.first()

            if (server == null || token == null) {
                _events.send(PlayerEvent.ShowMessageResource(R.string.update_check_failed))

                return@launch
            }

            _viewState.update { it.copy(settingsDialog = it.settingsDialog?.copy(isCheckingForUpdates = true)) }

            try {
                val update = updateRepository.check(server, token)

                if (update != null && update.versionCode > deviceRepository.appVersionCode) {
                    onSettingsDismissed()
                    // A manual check always asks, including on enrolled kiosks.
                    _viewState.update { it.copy(availableUpdate = update) }
                } else {
                    _events.send(PlayerEvent.ShowMessageResource(R.string.update_current))
                }
            } catch (cancellation: kotlinx.coroutines.CancellationException) {
                throw cancellation
            } catch (@Suppress("TooGenericExceptionCaught") error: Exception) {
                Timber.w(error, "Could not check for player updates")
                _events.send(PlayerEvent.ShowMessageResource(R.string.update_check_failed))
            } finally {
                _viewState.update {
                    it.copy(settingsDialog = it.settingsDialog?.copy(isCheckingForUpdates = false))
                }
            }
        }
    }

    fun onInstallUpdateConfirmed() {
        val update = _viewState.value.availableUpdate ?: return
        onUpdateDismissed()
        viewModelScope.launch { installUpdate(update, silent = kioskManager.isDeviceOwner()) }
    }

    fun onUpdateDismissed() {
        _viewState.update { it.copy(availableUpdate = null) }
    }

    private suspend fun installUpdate(update: ServerMessage.UpdateAvailable, silent: Boolean) {
        val server = connectionRepository.server.value
        val token = preferencesRepository.token.first()

        if (server == null || token == null) return

        // Device owner may install packages without REQUEST_INSTALL_PACKAGES; others still need it.
        if (!silent && !deviceRepository.canInstallPackages()) {
            _events.send(PlayerEvent.ShowMessageResource(R.string.update_permission))
            _events.send(PlayerEvent.OpenInstallPermissionSettings)

            return
        }

        // Screen pinning would hide a confirm sheet on older Android; stop it before committing.
        if (kioskManager.lockTaskState() == KioskState.PINNED) {
            _events.send(
                PlayerEvent.StopScreenPinning,
            )
        }

        val installed = updateRepository.install(server = server, path = update.path, token = token, silent = silent)

        if (!installed) {
            _events.send(PlayerEvent.ShowMessageResource(R.string.update_failed))
            _events.send(PlayerEvent.ReapplyKiosk)
        }
    }

    // endregion

    companion object {
        /** `host:port` of the add-on, for setting a screen up over adb: `am start -n … --es server 10.0.0.5:8100`. */
        const val EXTRA_SERVER = "server"
    }
}
