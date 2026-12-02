package tech.shaffersoftworks.remotescreens.server.player

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.server.data.layout.LayoutRepository
import tech.shaffersoftworks.remotescreens.server.render.Alert
import tech.shaffersoftworks.remotescreens.shared.NotificationRequest
import tech.shaffersoftworks.remotescreens.shared.DeliveryStatus
import tech.shaffersoftworks.remotescreens.shared.NotificationResult
import tech.shaffersoftworks.remotescreens.shared.NotificationDelivery
import kotlinx.coroutines.CancellationException
import tech.shaffersoftworks.remotescreens.shared.PlayerMessage
import tech.shaffersoftworks.remotescreens.shared.Protocol
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import tech.shaffersoftworks.remotescreens.shared.CrashTestResult
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.milliseconds

private const val STATE_DEBOUNCE_MS = 80L
private const val TICK_INTERVAL_MS = 1000L
private const val MIN_CLOCK_DELAY_MS = 200L
private const val SECONDS_PER_MINUTE = 60
private const val MS_PER_SECOND = 1000L
private const val NANOS_PER_MS = 1_000_000
private const val IDENTIFY_SECONDS = 5

/**
 * Every connected player, and what each shows: the pages of its screen in the main slot, a card in the overlay
 * slot, an alert above both. Documents are built once and then kept up to date by sending only the values that
 * changed; a document is built again when something drawn into it changes.
 *
 * The start of the state-change flow: [start] debounces Home Assistant states and hands them to each
 * [PlayerSession]. It also starts the tap flow, by passing each player's messages to its session in [serve].
 *
 * See docs/SERVER.md for both flows and the document model.
 */
class PlayerHub(
    private val sessionContext: PlayerSessionContext,
    private val playerTokens: PlayerTokens = PlayerTokens(),
) {
    private val logger = LoggerFactory.getLogger(PlayerHub::class.java)
    private val homeAssistant: HomeAssistant = sessionContext.homeAssistant
    private val layoutRepository: LayoutRepository = sessionContext.layoutRepository
    private val screenClock: ScreenClock = sessionContext.screenClock
    private val scope: CoroutineScope = sessionContext.scope
    private val sessions = ConcurrentHashMap<String, PlayerSession>()
    private val notificationQueue = NotificationQueue()
    private val playersChanged = PlayersChangedEvent(homeAssistant, scope)

    /**
     * Starts the hub's loops: Home Assistant states, layout changes and the connection indicator go to every
     * session, plus the clock, the once-a-second tick, and followed Home Assistant events.
     */
    @OptIn(FlowPreview::class)
    fun start() {
        playersChanged.start()

        scope.launch {
            homeAssistant.states
                .debounce(STATE_DEBOUNCE_MS.milliseconds)
                .conflate()
                .collect { states ->
                    for (session in sessions.values) {
                        session.applyStateChange(states)
                    }
                }
        }

        scope.launch {
            layoutRepository.layout.collectLatest { layout ->
                for (session in sessions.values) {
                    session.layoutChanged(layout.screens.firstOrNull { it.id == session.screenId })
                }
            }
        }

        scope.launch {
            homeAssistant.isConnected.collectLatest {
                for (session in sessions.values) {
                    session.sendConnected()
                }
            }
        }

        scope.launch { runClock() }
        scope.launch { runTicks() }

        scope.launch {
            homeAssistant.events.collect { event -> FollowedEvent.of(event)?.let { onFollowedEvent(it) } }
        }
    }

    /** Serves one player's WebSocket until it closes. The first message must be its [PlayerMessage.Hello]. */
    suspend fun serve(socket: WebSocketSession, remoteAddress: String) {
        val hello = socket.receiveHello() ?: return
        val record = layoutRepository.layout.value.players.firstOrNull { it.deviceId == hello.deviceId }

        if (!PlayerAuth.mayConnect(hello, record)) {
            logger.warn("Player {} presented invalid credentials", hello.deviceId)
            runCatching { socket.close() }

            return
        }

        val session = PlayerSession(
            socket = socket,
            hello = hello,
            context = sessionContext,
            newPairingCode = ::newPairingCode,
            onStatusChanged = playersChanged::notifyChanged,
        )

        sessions.put(hello.deviceId, session)?.close()
        playersChanged.notifyChanged()
        logger.info("Player {} ({}) connected from {}", hello.deviceName, hello.deviceId, remoteAddress)

        try {
            session.greetPlayer()

            if (session.screenId != null) {
                for (item in notificationQueue.drain(session.hello.deviceId)) {
                    val request = notificationQueue.deliveryRequest(item)

                    runCatching { session.deliverNotification(request) }.onFailure { exception ->
                        if (exception is CancellationException) throw exception

                        logger.warn(
                            "Queued notification to {} failed: {}",
                            session.hello.deviceId,
                            exception.message,
                        )
                    }
                }
            }

            for (frame in socket.incoming) {
                (frame as? Frame.Text)?.let { Protocol.decodePlayer(
                    it.readText(),
                ) }?.let { session.handlePlayerMessage(it) }
            }
        } finally {
            sessions.remove(hello.deviceId, session)
            session.stop()

            layoutRepository.update { layout ->
                layout.copy(
                    players = layout.players.map { player ->
                        if (player.deviceId == hello.deviceId) {
                            player.copy(lastSeen = System.currentTimeMillis())
                        } else {
                            player
                        }
                    },
                )
            }

            logger.info("Player {} disconnected", hello.deviceName)
            playersChanged.notifyDisconnected { sessions.containsKey(hello.deviceId) }
        }
    }

    /** Every saved player, online or not, with what its session last reported when it is connected. */
    fun playerStatuses(): List<PlayerStatus> = layoutRepository.layout.value.players.map { record ->
        val session = sessions[record.deviceId]

        PlayerStatus(
            deviceId = record.deviceId,
            name = record.name,
            screenId = record.screenId,
            isOnline = session != null,
            pairingCode = session?.pairingCode,
            widthDp = record.widthDp,
            heightDp = record.heightDp,
            appVersion = record.appVersion,
            lastSeen = record.lastSeen,
            isAwake = session?.isAwake ?: false,
            page = session?.page ?: 0,
            battery = session?.battery,
            kiosk = session?.kiosk,
            isCharging = session?.charging,
            wifi = session?.wifi,
            telemetry = session?.telemetry,
            telemetryAt = session?.telemetryAt,
        )
    }

    /** Gives the player with [codeOrDeviceId] (its pairing code, or its device id) the screen [screenId]. */
    suspend fun assignScreen(
        codeOrDeviceId: String,
        screenId: String,
        name: String? = null,
    ): Boolean {
        val layout = layoutRepository.layout.value
        val session = sessions.values.firstOrNull { it.pairingCode == codeOrDeviceId } ?: sessions[codeOrDeviceId]

        val deviceId = session?.hello?.deviceId
            ?: layout.players.firstOrNull { it.deviceId == codeOrDeviceId }?.deviceId

        if (deviceId == null || layout.screens.none { it.id == screenId }) return false

        val token = if (session != null) playerTokens.newToken() else null

        layoutRepository.update { current ->
            current.copy(
                players = current.players.map { player ->
                    if (player.deviceId != deviceId) {
                        player
                    } else {
                        player.copy(
                            screenId = screenId,
                            name = name ?: player.name,
                            tokenHash = token?.let(PlayerTokens::hash) ?: player.tokenHash,
                        )
                    }
                },
            )
        }

        session?.completePairing(token)
        playersChanged.notifyChanged()

        return true
    }

    /** Removes the saved player [deviceId]. A connected player is greeted again and shows a pairing code. */
    suspend fun removePlayer(deviceId: String) {
        layoutRepository.update { layout ->
            layout.copy(players = layout.players.filterNot { it.deviceId == deviceId })
        }

        sessions[deviceId]?.greetPlayer()
        playersChanged.notifyChanged()
    }

    /** Renames the saved player [deviceId] to [name]. */
    fun rename(deviceId: String, name: String) {
        layoutRepository.update { layout ->
            layout.copy(
                players = layout.players.map { if (it.deviceId == deviceId) {
                    it.copy(
                        name = name,
                    )
                } else {
                    it
                } },
            )
        }

        playersChanged.notifyChanged()
    }

    /** Asks player [deviceId] to send a Sentry test event: `offline` or `unsupported` when it cannot. */
    suspend fun testSentry(deviceId: String): CrashTestResult {
        val session = sessions[deviceId]?.takeIf { it.screenId != null }
            ?: return CrashTestResult("offline")

        return if (Protocol.CAPABILITY_SENTRY_TEST in session.hello.capabilities) {
            session.testSentry()
        } else {
            CrashTestResult("unsupported")
        }
    }

    /** Asks player [deviceId] to identify itself on screen for a few seconds. */
    suspend fun identify(deviceId: String) {
        sessions[deviceId]?.send(ServerMessage.Identify(IDENTIFY_SECONDS))
    }

    /** Shows [screen] (not saved) on one player, until its own layout is sent again. */
    suspend fun preview(deviceId: String, screen: Screen): Boolean {
        val session = sessions[deviceId] ?: return false
        session.showPreview(screen)

        return true
    }

    suspend fun notify(request: NotificationRequest): NotificationResult {
        request.validate()
        val layout = layoutRepository.layout.value
        val knownIds = layout.screens.map { it.id } + layout.players.filter { it.screenId != null }.map { it.deviceId }
        require(request.targets.all { it in knownIds }) { "Unknown notification target" }

        val recipients = layout.players.filter { player ->
            player.screenId != null &&
                (request.all || player.deviceId in request.targets || player.screenId in request.targets)
        }

        val deliveries = recipients.map { player ->
            val session = sessions[player.deviceId]?.takeIf { it.screenId == player.screenId }

            val status = if (session == null) {
                notificationQueue.enqueue(player.deviceId, request)
                DeliveryStatus.QUEUED
            } else {
                runCatching { session.deliverNotification(request) }.getOrElse { exception ->
                    if (exception is CancellationException) throw exception

                    logger.warn("Notification to {} failed: {}", player.deviceId, exception.message)
                    DeliveryStatus.FAILED
                }
            }

            NotificationDelivery(deviceId = player.deviceId, name = player.name, status = status)
        }

        return NotificationResult(deliveries)
    }

    /** Shows [alert] on every adopted player it targets. */
    suspend fun showAlert(alert: Alert) {
        for (session in sessionsFor(alert.targets)) {
            session.showAlert(alert)
        }
    }

    /** Opens [page] (an id, a title, or a 1-based number) on the adopted players in [targets]. */
    suspend fun openPage(targets: List<String>, page: String) {
        for (session in sessionsFor(targets)) {
            session.openPage(page)
        }
    }

    /** Wakes, or with [isAwake] false sends to standby, the adopted players in [targets]. */
    suspend fun wake(targets: List<String>, isAwake: Boolean = true) {
        for (session in sessionsFor(targets)) {
            session.send(ServerMessage.Wake(isAwake))
        }
    }

    /** Closes the card, the alert and the banner on the adopted players in [targets]. */
    suspend fun closeOverlays(targets: List<String>) {
        for (session in sessionsFor(targets)) {
            session.closeOverlaysAndBanner()
        }
    }

    /** Whether [token] belongs to an adopted player; used for the APK download. */
    fun isTrustedToken(token: String?): Boolean {
        if (token == null) return false

        val tokenHash = PlayerTokens.hash(token)

        return layoutRepository.layout.value.players.any { it.tokenHash == tokenHash && it.screenId != null }
    }

    /** The adopted sessions among [targets] (screen or device ids); every adopted session when it is empty. */
    private fun sessionsFor(targets: List<String>): List<PlayerSession> = sessions.values.filter { session ->
        session.screenId != null &&
            (targets.isEmpty() || session.screenId in targets || session.hello.deviceId in targets)
    }

    private suspend fun onFollowedEvent(event: FollowedEvent) {
        when (event) {
            is FollowedEvent.ShowAlert -> showAlert(event.alert)
            is FollowedEvent.OpenPage -> openPage(event.targets, event.page)
            is FollowedEvent.Wake -> wake(event.targets)
            is FollowedEvent.Close -> closeOverlays(event.targets)
            is FollowedEvent.Unreadable -> logger.warn("Bad {} event: {}", event.type, event.reason)
        }
    }

    private fun newPairingCode(): String =
        playerTokens.newPairingCode(taken = sessions.values.mapNotNull { it.pairingCode }.toSet())

    /** Sends the time at the start of every minute, and switches themes as night begins or ends. */
    private suspend fun runClock() {
        while (scope.isActive) {
            val now = screenClock.now()
            val untilNextMinuteMs = (SECONDS_PER_MINUTE - now.second) * MS_PER_SECOND - now.nano / NANOS_PER_MS
            delay(untilNextMinuteMs.coerceAtLeast(MIN_CLOCK_DELAY_MS).milliseconds)

            val clockVars = screenClock.clockVars()

            for (session in sessions.values) {
                session.sendVars(clockVars)
                session.applyNightTheme()
            }
        }
    }

    private suspend fun runTicks() {
        while (scope.isActive) {
            delay(TICK_INTERVAL_MS.milliseconds)
            val states = homeAssistant.states.value

            for (session in sessions.values) {
                runCatching { session.advanceTimedContent(
                    states,
                ) }.onFailure { logger.debug("Timed update failed: {}", it.message) }
            }
        }
    }
}
