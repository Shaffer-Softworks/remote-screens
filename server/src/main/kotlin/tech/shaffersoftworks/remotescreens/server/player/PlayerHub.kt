package tech.shaffersoftworks.remotescreens.server.player

import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.close
import io.ktor.websocket.readText
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.HomeAssistant
import tech.shaffersoftworks.remotescreens.server.data.layout.LayoutRepository
import tech.shaffersoftworks.remotescreens.server.notifications.NotificationLog
import tech.shaffersoftworks.remotescreens.server.notifications.NotificationSource
import tech.shaffersoftworks.remotescreens.server.render.Alert
import tech.shaffersoftworks.remotescreens.shared.CrashTestResult
import tech.shaffersoftworks.remotescreens.shared.NotificationRequest
import tech.shaffersoftworks.remotescreens.shared.NotificationResult
import tech.shaffersoftworks.remotescreens.shared.PlayerCapabilities
import tech.shaffersoftworks.remotescreens.shared.PlayerMessage
import tech.shaffersoftworks.remotescreens.shared.Protocol
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.TabletMedia
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration.Companion.milliseconds

private const val STATE_DEBOUNCE_MS = 80L
private const val IDENTIFY_SECONDS = 5

/**
 * Who is connected, and fanning a call out to them. Each connected player has one [PlayerSession], which owns
 * what that tablet shows.
 *
 * The start of the state-change flow: [start] debounces Home Assistant states and hands them to each session.
 * It also starts the tap flow, by passing each player's messages to its session in [serve].
 *
 * The rest is delegated: [PlayerRegistry] writes the saved players, [NotificationService] routes notifications and
 * queues them for players that are away, and [ScreenTicker] runs the minute clock, the night theme and the
 * one-second tick.
 *
 * See docs/SERVER.md for both flows and the document model.
 */
class PlayerHub(
    private val sessionContext: PlayerSessionContext,
    private val playerTokens: PlayerTokens = PlayerTokens(),
    private val notificationService: NotificationService = NotificationService(
        layout = { sessionContext.layoutRepository.layout.value },
        log = sessionContext.notificationLog,
    ),
    private val screenTicker: ScreenTicker = ScreenTicker(
        screenClock = sessionContext.screenClock,
        states = { sessionContext.homeAssistant.states.value },
    ),
) {
    private val logger = LoggerFactory.getLogger(PlayerHub::class.java)
    private val homeAssistant: HomeAssistant = sessionContext.homeAssistant
    private val layoutRepository: LayoutRepository = sessionContext.layoutRepository
    private val registry: PlayerRegistry = sessionContext.playerRegistry
    private val scope: CoroutineScope = sessionContext.scope
    private val sessions = ConcurrentHashMap<String, PlayerSession>()

    /** Sessions connected on the TLS port. */
    private val tlsSessions: MutableSet<PlayerSession> = ConcurrentHashMap.newKeySet()
    private val playersChanged = PlayersChangedEvent(homeAssistant, scope)

    /** The notification log, announcements, and sending or clearing a logged notification. */
    val notifications = NotificationCenter(
        log = sessionContext.notificationLog,
        layout = { layoutRepository.layout.value },
        adoptedSessions = ::sessionsFor,
        allSessions = { sessions.values },
        notify = ::notify,
    )

    /** Every notification sent and what each tablet did with it. */
    val notificationLog: NotificationLog get() = sessionContext.notificationLog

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

        screenTicker.start(scope) { sessions.values }

        scope.launch {
            homeAssistant.events.collect { event -> FollowedEvent.of(event)?.let { onFollowedEvent(it) } }
        }

        scope.launch {
            notificationLog.revision.collect {
                for (session in sessions.values) {
                    session.notificationsChanged()
                }
            }
        }
    }

    /** Serves one player's WebSocket until it closes. The first message must be its [PlayerMessage.Hello]. */
    suspend fun serve(socket: WebSocketSession, remoteAddress: String, isEncrypted: Boolean = false) {
        val hello = socket.receiveHello() ?: return

        if (!registry.mayConnect(hello)) {
            logger.warn("Player {} presented invalid credentials", hello.deviceId)
            runCatching { socket.close() }

            return
        }

        val session = PlayerSession(
            socket = socket,
            hello = hello,
            context = sessionContext,
            newPairingCode = {
                playerTokens.newPairingCode(taken = sessions.values.mapNotNull { it.pairingCode }.toSet())
            },
            onStatusChanged = playersChanged::notifyChanged,
        )

        if (isEncrypted) tlsSessions.add(session)

        sessions.put(hello.deviceId, session)?.close()
        playersChanged.notifyChanged()

        logger.info(
            "Player {} ({}) connected from {}{}",
            hello.deviceName,
            hello.deviceId,
            remoteAddress,
            if (isEncrypted) " over TLS" else "",
        )

        try {
            session.greetPlayer()
            notificationService.deliverQueued(session)

            for (frame in socket.incoming) {
                (frame as? Frame.Text)?.let { Protocol.decodePlayer(
                    it.readText(),
                ) }?.let { session.handlePlayerMessage(it) }
            }
        } finally {
            sessions.remove(hello.deviceId, session)
            tlsSessions.remove(session)
            session.stop()

            registry.markSeen(hello.deviceId)

            logger.info("Player {} disconnected", hello.deviceName)
            playersChanged.notifyDisconnected { sessions.containsKey(hello.deviceId) }
        }
    }

    /** Every saved player, online or not, with what its session last reported when it is connected. */
    fun playerStatuses(): List<PlayerStatus> = registry.players().map { record ->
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
            media = session?.takeIf { it.capabilities.mediaPlayer }?.let { it.speaker ?: TabletMedia() },
            canRestart = session?.capabilities?.restart == true,
            isEncrypted = session?.let { it in tlsSessions },
        )
    }

    /** Gives the player with [codeOrDeviceId] (its pairing code, or its device id) the screen [screenId]. */
    suspend fun assignScreen(
        codeOrDeviceId: String,
        screenId: String,
        name: String? = null,
    ): Boolean {
        val session = sessions.values.firstOrNull { it.pairingCode == codeOrDeviceId } ?: sessions[codeOrDeviceId]
        val deviceId = session?.hello?.deviceId ?: registry.player(codeOrDeviceId)?.deviceId ?: return false
        val token = if (session != null) playerTokens.newToken() else null

        val isAssigned = registry.assignScreen(
            deviceId = deviceId,
            screenId = screenId,
            name = name,
            tokenHash = token?.let(PlayerTokens::hash),
        )

        if (isAssigned) {
            session?.completePairing(token)
            playersChanged.notifyChanged()
        }

        return isAssigned
    }

    /** Removes the saved player [deviceId]. A connected player is greeted again and shows a pairing code. */
    suspend fun removePlayer(deviceId: String) {
        registry.remove(deviceId)
        sessions[deviceId]?.greetPlayer()
        playersChanged.notifyChanged()
    }

    /** Renames the saved player [deviceId] to [name]. */
    fun rename(deviceId: String, name: String) {
        registry.rename(deviceId, name)
        playersChanged.notifyChanged()
    }

    /** Asks player [deviceId] to send a Sentry test event: `offline` or `unsupported` when it cannot. */
    suspend fun testSentry(deviceId: String): CrashTestResult {
        val session = sessions[deviceId]?.takeIf { it.screenId != null }
            ?: return CrashTestResult("offline")

        return if (session.capabilities.sentryTest) {
            session.testSentry()
        } else {
            CrashTestResult("unsupported")
        }
    }

    /** Asks player [deviceId] to identify itself on screen for a few seconds. */
    suspend fun identify(deviceId: String) {
        sessions[deviceId]?.send(ServerMessage.Identify(IDENTIFY_SECONDS))
    }

    /** Asks the adopted players in [targets] to identify themselves on screen for a few seconds. */
    suspend fun identify(targets: List<String>) {
        for (session in sessionsFor(targets)) {
            session.send(ServerMessage.Identify(IDENTIFY_SECONDS))
        }
    }

    /** Sends the adopted players in [targets] their screen again from scratch. See [PlayerSession.reload]. */
    suspend fun reload(targets: List<String>) {
        for (session in sessionsFor(targets)) {
            session.reload()
        }
    }

    /** Shows [screen] (not saved) on one player, until its own layout is sent again. */
    suspend fun preview(deviceId: String, screen: Screen): Boolean {
        val session = sessions[deviceId] ?: return false
        session.showPreview(screen)

        return true
    }

    /**
     * Sends [request] to the paired players it targets, now to those connected and later to the rest. See
     * [NotificationService.notify].
     */
    suspend fun notify(
        request: NotificationRequest,
        source: NotificationSource = NotificationSource.AUTOMATION,
    ): NotificationResult = notificationService.notify(request, source) { deviceId -> sessions[deviceId] }

    /**
     * Shows [alert] on every adopted player it targets, and logs it: shown on those connected, not sent to the
     * paired ones that are away (an alert from `show_alert` does not wait for them).
     */
    suspend fun showAlert(alert: Alert, source: NotificationSource = NotificationSource.AUTOMATION) {
        val shownOn = sessionsFor(alert.targets)
        val logId = notifications.logAlert(alert = alert, source = source, shownOn = shownOn)

        for (session in shownOn) {
            session.showAlert(alert, logId)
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

    /**
     * Sends [message] to the adopted players in [targets] whose capabilities [canTake] it, such as a
     * [ServerMessage.Media] to those that can play media or a [ServerMessage.Restart] to those that can restart.
     */
    suspend fun sendTo(
        targets: List<String>,
        message: ServerMessage,
        canTake: (PlayerCapabilities) -> Boolean = { true },
    ) {
        for (session in sessionsFor(targets).filter { canTake(it.capabilities) }) {
            session.send(message)
        }
    }

    /** Closes the card, the alert and the banner on the adopted players in [targets]. */
    suspend fun closeOverlays(targets: List<String>) {
        for (session in sessionsFor(targets)) {
            session.closeOverlaysAndBanner()
        }
    }

    /** Whether [token] belongs to an adopted player; used for the APK download. */
    fun isTrustedToken(token: String?): Boolean = registry.isTrustedToken(token)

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
}
