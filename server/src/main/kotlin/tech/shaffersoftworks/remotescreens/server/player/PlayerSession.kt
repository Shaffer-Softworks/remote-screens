package tech.shaffersoftworks.remotescreens.server.player

import tech.shaffersoftworks.remotescreens.server.data.alarm.AlarmNotice
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.player.action.ActionRouter
import tech.shaffersoftworks.remotescreens.server.player.action.AgendaMutation
import tech.shaffersoftworks.remotescreens.server.player.action.CalendarMutations
import tech.shaffersoftworks.remotescreens.server.player.action.TapMemory
import tech.shaffersoftworks.remotescreens.server.player.action.TapOutcome
import tech.shaffersoftworks.remotescreens.server.player.session.SessionDocument
import tech.shaffersoftworks.remotescreens.server.player.session.SessionHost
import tech.shaffersoftworks.remotescreens.server.player.session.SessionLifecycle
import tech.shaffersoftworks.remotescreens.server.player.session.SessionMedia
import tech.shaffersoftworks.remotescreens.server.player.session.ShownDocument
import tech.shaffersoftworks.remotescreens.server.render.Alert
import tech.shaffersoftworks.remotescreens.server.render.AlertButton
import tech.shaffersoftworks.remotescreens.server.render.Device
import tech.shaffersoftworks.remotescreens.server.render.panels.intercom.IntercomVars
import tech.shaffersoftworks.remotescreens.server.render.panels.intercom.IntercomView
import tech.shaffersoftworks.remotescreens.server.render.theme.Palette
import tech.shaffersoftworks.remotescreens.server.render.Rc
import tech.shaffersoftworks.remotescreens.server.render.theme.Themes
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.DeliveryStatus
import tech.shaffersoftworks.remotescreens.shared.CalendarChoice
import tech.shaffersoftworks.remotescreens.shared.CalendarDeleteTarget
import tech.shaffersoftworks.remotescreens.shared.CalendarDialogMode
import tech.shaffersoftworks.remotescreens.shared.DeviceTelemetry
import tech.shaffersoftworks.remotescreens.shared.PlayerMessage
import tech.shaffersoftworks.remotescreens.shared.Protocol
import tech.shaffersoftworks.remotescreens.shared.NotificationRequest
import tech.shaffersoftworks.remotescreens.shared.Grid
import tech.shaffersoftworks.remotescreens.server.render.widgets.Icons
import java.util.UUID
import kotlin.time.Duration.Companion.seconds
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.Slot
import tech.shaffersoftworks.remotescreens.shared.VarValue
import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.close
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.slf4j.LoggerFactory
import tech.shaffersoftworks.remotescreens.server.player.session.ScreensaverFeed
import tech.shaffersoftworks.remotescreens.server.player.session.SessionDiagnostics
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.milliseconds
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.ServiceRef
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.ServiceData
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.FireEvent
import tech.shaffersoftworks.remotescreens.shared.Verb
/**
 * One connected player: the documents it shows in each [Slot], kept up to date by sending only the values that
 * changed, and its taps turned into actions.
 *
 * Part of both flows. A state change arrives from [PlayerHub] through [applyStateChange] and goes on to
 * [SessionDocument]. A tap arrives as a [PlayerMessage] through [handlePlayerMessage], is routed to an action,
 * and its [TapOutcome] is applied by [applyTapOutcome].
 *
 * See docs/SERVER.md for both flows and the document model.
 */
@Suppress("TooManyFunctions")
class PlayerSession(
    private val socket: WebSocketSession,
    val hello: PlayerMessage.Hello,
    private val context: PlayerSessionContext,
    /** A pairing code no other connected player shows. */
    private val newPairingCode: () -> String,
    /** Awake, page, kiosk or charging changed. Battery and Wi-Fi level do not count. */
    private val onStatusChanged: () -> Unit = {},
) {
    private val logger = LoggerFactory.getLogger(PlayerSession::class.java)
    private val homeAssistant = context.homeAssistant
    private val layoutRepository = context.layoutRepository
    private val sendMutex = Mutex()
    private val buildMutex = Mutex()
    private val device = Device(widthDp = hello.widthDp, heightDp = hello.heightDp, density = hello.density)
    private val supportsDeflate = Rc.DEFLATE in hello.capabilities
    private val supportsVideo = Protocol.CAPABILITY_VIDEO in hello.capabilities
    private val supportsMap = Protocol.CAPABILITY_MAP in hello.capabilities
    private val supportsMusicSearch = Protocol.CAPABILITY_MUSIC_SEARCH in hello.capabilities
    private val supportsCalendarDialogs = Protocol.CAPABILITY_CALENDAR_DIALOGS in hello.capabilities
    private val supportsEnergyDashboard = Protocol.CAPABILITY_ENERGY_DASHBOARD in hello.capabilities
    private val supportsAssist = Protocol.CAPABILITY_ASSIST in hello.capabilities
    private val supportsIntercom = Protocol.CAPABILITY_INTERCOM in hello.capabilities
    private val tapMemory = TapMemory()

    var pairingCode: String? = null
        private set
    var screenId: String? = null
        private set
    var isAwake = true
        private set
    var page = 0
        private set
    var battery: Int? = null
        private set
    var charging: Boolean? = null
        private set
    /** Wi‑Fi signal level 0–4, or null when unknown. */
    var wifi: Int? = null
        private set
    var kiosk: String? = null
        private set
    /** The sensors and diagnostics last reported, for Home Assistant; null until the player sends any. */
    var telemetry: DeviceTelemetry? = null
        private set
    /** Epoch milliseconds when [telemetry] arrived. */
    var telemetryAt: Long? = null
        private set
    /** The intercom snapshot last reported by this tablet. */
    var intercomReport: PlayerMessage.IntercomReport? = null
        private set

    private var themeId = Themes.DEFAULT
    private var palette: Palette = Themes.RPI
    private var previewScreen: Screen? = null
    private var previewJob: Job? = null

    private val shownDocuments = ConcurrentHashMap<Slot, ShownDocument>()
    private var lastRevision = 0
    private val jobs = mutableListOf<Job>()
    private var currentAlert: Alert? = null
    private var currentBanner: Pair<String, Alert>? = null
    private var bannerExpiresAt = 0L
    private val notificationMutex = Mutex()
    private val sendFailures = AtomicLong()

    private val host = Host()
    private val media = SessionMedia(host)
    private val documents = SessionDocument(host, media)
    private val lifecycle = SessionLifecycle(host, documents)
    private val diagnostics = SessionDiagnostics(::send)
    private val screensaverFeed = ScreensaverFeed(
        photos = context.screensaverPhotos,
        screen = { screen() },
        widthPx = (hello.widthDp * hello.density).toInt().coerceAtLeast(1),
        heightPx = (hello.heightDp * hello.density).toInt().coerceAtLeast(1),
        send = { message -> send(message) },
        states = homeAssistant.states,
    )

    init {
        if (Protocol.CAPABILITY_SCREENSAVER in hello.capabilities) {
            jobs += context.scope.launch { screensaverFeed.collect() }
        }
    }

    /** Asks the tablet to send a test event to Sentry. */
    suspend fun testSentry() = diagnostics.test()

    private fun screen(): Screen? =
        previewScreen ?: layoutRepository.layout.value.screens.firstOrNull { it.id == screenId }

    /** Writes one protocol message to this tablet. A closed socket is counted and swallowed. */
    suspend fun send(message: ServerMessage) {
        val text = Protocol.encode(message)

        sendMutex.withLock {
            try {
                socket.send(Frame.Text(text))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                sendFailures.incrementAndGet()
            }
        }
    }

    /** Closes the tablet's WebSocket. */
    suspend fun close() {
        runCatching { socket.close() }
    }

    /** Cancels session jobs, including the screensaver feed and diagnostics. */
    fun stop() {
        diagnostics.stop()
        jobs.forEach { it.cancel() }
    }

    /** Greets the tablet: its screen when the stored token matches, otherwise a pairing code. */
    suspend fun greetPlayer() = lifecycle.greetPlayer()

    /**
     * Sends a Welcome for the screen just assigned to this tablet, including [token] when a new one
     * was issued.
     */
    suspend fun completePairing(token: String?) = lifecycle.completePairing(token)

    private fun connectionVar(): VarValue =
        VarValue.int(Vars.CONNECTED, if (homeAssistant.isConnected.value) 1 else 0)

    /** Tablet battery and Wi‑Fi for the top bar; updated whenever the player sends [PlayerMessage.DeviceState]. */
    private fun deviceStatusVars(): List<VarValue> {
        val i18n = context.languageRepository.current()
        val isCharging = charging == true

        return listOf(
            VarValue.string(Vars.BATTERY, battery?.let { i18n.percent(it) }.orEmpty()),
            VarValue.int(Vars.BATTERY_CHARGING, if (isCharging) Vars.VISIBLE else Vars.GONE),
            VarValue.int(Vars.BATTERY_IDLE, if (isCharging) Vars.GONE else Vars.VISIBLE),
            VarValue.string(Vars.WIFI, wifi?.toString().orEmpty()),
        )
    }

    /**
     * The state Home Assistant is expected to report after [ref], or null when that next state
     * cannot be told. Pending setpoint overlays are included so the next step does not start
     * from a lagging Home Assistant value.
     */
    private fun predictState(ref: ActionRef, entity: EntityState): EntityState? =
        context.actionRouter.predictState(
            ref = ref,
            target = context.actionRouter.resolveTapTarget(ref, screen()),
            entity = tapMemory.apply(entity),
        )

    /** Live Home Assistant states with this session's pending relative-step overlays merged in. */
    private fun statesWithOptimistic(
        states: Map<String, EntityState> = homeAssistant.states.value,
    ): Map<String, EntityState> {
        if (!tapMemory.hasOptimistic) return states

        return states.mapValues { (_, state) -> tapMemory.apply(state) }
    }

    /** Sends what changed in [states]; a document whose structure depends on a changed entity is built again. */
    suspend fun applyStateChange(states: Map<String, EntityState>) {
        tapMemory.clearCaughtUp(states)
        documents.applyStateChange(statesWithOptimistic(states))
    }

    /** Sends [vars] when this tablet has a screen. An empty list is skipped. */
    suspend fun sendVars(vars: List<VarValue>) {
        if (screenId != null && vars.isNotEmpty()) send(ServerMessage.Vars(vars))
    }

    /** Pushes the Home Assistant connection indicator. */
    suspend fun sendConnected() = sendVars(listOf(connectionVar()))

    private suspend fun applyIntercom(report: PlayerMessage.IntercomReport) {
        val previousIds = intercomReport?.stations?.map { it.clientId }
        intercomReport = report
        val main = shownDocuments[Slot.MAIN] ?: return

        if (previousIds != report.stations.map { it.clientId }) {
            documents.rebuild(main)
        } else {
            sendVars(IntercomVars.values(intercomView(), context.languageRepository.current()))
        }
    }

    private fun intercomView() = IntercomView.from(
        report = intercomReport,
        supportsCalls = supportsIntercom,
        i18n = context.languageRepository.current(),
    )

    /** Once a second: rebuilds timed documents, sends pictures that are due, and pushes current music vars. */
    suspend fun advanceTimedContent(states: Map<String, EntityState>) {
        if (!isAwake) return

        // Drop expired optimistic setpoints even when Home Assistant stays quiet.
        tapMemory.clearCaughtUp(states)

        for (shown in shownDocuments.values.toList()) {
            val docContext = shown.renderedDoc.docContext

            if (docContext.refreshSeconds > 0 && shown.renderedDoc.needsRebuild(states)) {
                documents.rebuild(shown)
            } else if (docContext.pictures.any { it.refreshSeconds > 0 }) {
                media.sendPictures(shown = shown, states = states)
            }
        }

        // Vars must see the overlay — raw Home Assistant would snap the dial back while still catching up.
        documents.sendTimeDrivenVars(statesWithOptimistic(states))
    }

    /** Rebuilds every document when night switches the screen to or from its dark theme. */
    suspend fun applyNightTheme() = lifecycle.applyNightTheme()

    /** Rebuilds the main document after this tablet's saved layout changes. A missing screen returns it to pairing. */
    suspend fun layoutChanged(screen: Screen?) = lifecycle.layoutChanged(screen)

    /** Shows [screen] for a few minutes, then returns to the tablet's own screen. */
    suspend fun showPreview(screen: Screen) = lifecycle.showPreview(screen)

    /** Exhaustive protocol dispatch, split so each branch stays under the complexity budget. */
    suspend fun handlePlayerMessage(message: PlayerMessage) {
        when (message) {
            is PlayerMessage.Hello -> Unit
            is PlayerMessage.AppLog,
            is PlayerMessage.SentryTestResult,
            is PlayerMessage.Ping,
            -> receiveControl(message)
            is PlayerMessage.PageShown,
            is PlayerMessage.DeviceState,
            is PlayerMessage.Telemetry,
            is PlayerMessage.SettingsChanged,
            is PlayerMessage.Screensaver,
            -> receiveStatus(message)
            is PlayerMessage.Action,
            is PlayerMessage.VideoFailed,
            is PlayerMessage.SearchQuery,
            is PlayerMessage.CalendarCreate,
            is PlayerMessage.CalendarDelete,
            is PlayerMessage.IntercomReport,
            is PlayerMessage.NotificationAction,
            -> receiveInteraction(message)
        }
    }

    private suspend fun receiveControl(message: PlayerMessage) {
        when (message) {
            is PlayerMessage.AppLog -> logPlayerEntries(message)
            is PlayerMessage.SentryTestResult -> diagnostics.receive(message)
            is PlayerMessage.Ping -> send(ServerMessage.Pong)
            else -> error("Unexpected control message: ${message::class.simpleName}")
        }
    }

    private suspend fun receiveStatus(message: PlayerMessage) {
        when (message) {
            is PlayerMessage.PageShown -> page = message.index
            is PlayerMessage.DeviceState -> applyDeviceState(message)
            is PlayerMessage.Telemetry -> {
                telemetry = message.telemetry
                telemetryAt = System.currentTimeMillis()
            }
            is PlayerMessage.SettingsChanged -> applySettings(message)
            is PlayerMessage.Screensaver -> screensaverFeed.setShowing(message.showing)
            else -> error("Unexpected status message: ${message::class.simpleName}")
        }
    }

    private suspend fun receiveInteraction(message: PlayerMessage) {
        when (message) {
            is PlayerMessage.Action -> handleAction(message)
            is PlayerMessage.VideoFailed -> media.restartVideo(message)
            is PlayerMessage.SearchQuery -> media.runSearchQuery(message.tileId, message.query)
            is PlayerMessage.CalendarCreate -> createCalendarEvent(message)
            is PlayerMessage.CalendarDelete -> deleteCalendarEvent(message)
            is PlayerMessage.IntercomReport -> applyIntercom(message)
            is PlayerMessage.NotificationAction -> handleNotificationAction(message)
            else -> error("Unexpected interaction message: ${message::class.simpleName}")
        }
    }

    private suspend fun applyDeviceState(message: PlayerMessage.DeviceState) {
        val hasStatusChanged = isAwake != message.awake || page != message.page || kiosk != message.kiosk ||
            charging != message.charging

        isAwake = message.awake
        page = message.page
        battery = message.battery
        charging = message.charging
        wifi = message.wifi
        kiosk = message.kiosk

        if (hasStatusChanged) onStatusChanged()

        sendVars(deviceStatusVars())
    }

    private fun applySettings(message: PlayerMessage.SettingsChanged) {
        val id = screenId ?: return
        context.screenService.updateSettings(id) { current -> current.keepingSecrets(message.settings) }
    }

    private suspend fun logPlayerEntries(batch: PlayerMessage.AppLog) {
        if (screenId == null) return

        val acknowledged = context.appLogs.write(hello.deviceId, batch.entries)

        if (acknowledged.isNotEmpty()) send(ServerMessage.AppLogAck(acknowledged))
    }

    private suspend fun handleAction(message: PlayerMessage.Action) {
        val ref = ActionRef.decode(message.metadata) ?: return
        val shown = shownDocuments[message.slot]

        if (shown == null || shown.revision != message.rev) {
            logger.debug("Tap on an old document ({} rev {}), ignored", message.slot, message.rev)

            return
        }

        // Prefer the page from the tap: PageShown can lag, and rebuilds bake this into StateLayout.
        message.page?.let { page = it }

        when {
            ref.tile == "alert" -> handleAlertAction(ref)
            ref.local -> if (ref.verb == "close" && message.slot != Slot.MAIN) {
                shownDocuments.remove(message.slot)

                if (message.slot == Slot.ALERT) currentAlert = null
            }
            else -> {
                val outcome = context.actionRouter.dispatch(ref = ref, screen = screen(), memory = tapMemory)

                // Start HLS while the cameras page rebuilds, as openCard does for the camera dialog.
                if (outcome == TapOutcome.Rebuild && ref.routedVerb == Verb.CAMERAS_SELECT) {
                    media.warmCameraStream(entityId = ref.arg)
                }

                applyTapOutcome(outcome)
                rebuildTappedOverlay(outcome = outcome, slot = message.slot)
            }
        }
    }

    /** A card's own state (vacuum rooms dialog) lives in the overlay, which a MAIN rebuild leaves alone. */
    private suspend fun rebuildTappedOverlay(outcome: TapOutcome, slot: Slot) {
        if (outcome == TapOutcome.Rebuild && slot != Slot.MAIN) {
            shownDocuments[slot]?.let { documents.rebuild(it) }
        }
    }

    /** Applies what a tap led to: feedback on the tapped key, a document change, or a feature of its own. */
    private suspend fun applyTapOutcome(outcome: TapOutcome) {
        when (outcome) {
            TapOutcome.Ignored -> Unit
            is TapOutcome.Confirm,
            is TapOutcome.Code,
            is TapOutcome.Failed,
            -> showTapFeedback(outcome)
            is TapOutcome.Card,
            TapOutcome.Done,
            TapOutcome.Rebuild,
            -> applyDocumentOutcome(outcome)
            is TapOutcome.OpenCalendar,
            is TapOutcome.AgendaNotice,
            is TapOutcome.AlarmNotice,
            is TapOutcome.Intercom,
            -> applyFeatureOutcome(outcome)
        }

        jobs.removeAll { !it.isActive }
    }

    /**
     * Shows a tap's feedback: a confirmation that clears itself, the code typed so far, or a failure toast
     * followed by a resend of every var so the pre-tap value comes back.
     */
    private suspend fun showTapFeedback(outcome: TapOutcome) {
        when (outcome) {
            is TapOutcome.Confirm -> {
                send(ServerMessage.Vars(listOf(VarValue.string(outcome.varName, outcome.text))))

                jobs += context.scope.launch {
                    delay(ActionRouter.CONFIRM_MS.milliseconds)
                    send(ServerMessage.Vars(listOf(VarValue.string(outcome.varName, ""))))
                }
            }
            is TapOutcome.Code -> send(
                ServerMessage.Vars(listOf(VarValue.string(outcome.varName, outcome.shown)) + outcome.extra),
            )
            is TapOutcome.Failed -> {
                send(ServerMessage.Toast(outcome.message))
                // Keep other entities' pending setpoints. The player ignores the pre-tap value during
                // its stale guard, so send again after that window when this tap itself left no overlay.
                documents.resendAllVars(states = statesWithOptimistic())

                jobs += context.scope.launch {
                    delay(FAIL_RESYNC_MS.milliseconds)
                    documents.resendAllVars(states = statesWithOptimistic())
                }
            }
            else -> error("Unexpected feedback outcome: ${outcome::class.simpleName}")
        }
    }

    /** Opens a card, resends vars after a finished action, or rebuilds the main document. */
    private suspend fun applyDocumentOutcome(outcome: TapOutcome) {
        when (outcome) {
            is TapOutcome.Card -> documents.openCard(
                entityId = outcome.entityId,
                kind = outcome.kind,
                accent = outcome.accent,
            )
            TapOutcome.Done -> {
                // Vars only — never rebuild here (session-document-rebuild / DocumentFlash).
                if (tapMemory.hasOptimistic) {
                    documents.applyStateChange(states = statesWithOptimistic(), allowRebuild = false)
                }

                jobs += context.scope.launch {
                    delay(RESYNC_MS.milliseconds)
                    // Keep the overlay while Home Assistant lags so this cannot undo a pending step.
                    documents.resendAllVars(states = statesWithOptimistic())
                }
            }
            TapOutcome.Rebuild -> shownDocuments[Slot.MAIN]?.let { documents.rebuild(it) }
            else -> error("Unexpected document outcome: ${outcome::class.simpleName}")
        }
    }

    /** Opens a calendar dialog, shows an agenda or alarm notice, or passes an intercom command to the player. */
    private suspend fun applyFeatureOutcome(outcome: TapOutcome) {
        when (outcome) {
            is TapOutcome.OpenCalendar -> send(calendarDialog(outcome))
            is TapOutcome.AgendaNotice -> publishAgendaNotice(outcome.tileId, outcome.message)
            is TapOutcome.AlarmNotice -> {
                context.renderDataRepository.alarmUi.showNotice(
                    outcome.tileId,
                    AlarmNotice(outcome.title, outcome.message),
                )

                shownDocuments[Slot.MAIN]?.let { documents.rebuild(it) }
            }
            is TapOutcome.Intercom -> if (supportsIntercom) {
                send(ServerMessage.IntercomCommand(outcome.verb, outcome.clientId))
            }
            else -> error("Unexpected feature outcome: ${outcome::class.simpleName}")
        }
    }

    /** Opens [alert] in the alert slot and wakes the tablet when the alert asks for it. */
    suspend fun showAlert(alert: Alert) = documents.showAlert(alert)

    /**
     * Shows [request] as an alert or a banner. [DeliveryStatus.UNSUPPORTED] when this tablet cannot show it,
     * otherwise [DeliveryStatus.SENT]. Throws when sending fails.
     */
    suspend fun deliverNotification(request: NotificationRequest): DeliveryStatus {
        val supportsNotifications = Protocol.CAPABILITY_NOTIFICATIONS in hello.capabilities

        if (!supportsNotifications && (!request.isAlert || !request.wake)) {
            return DeliveryStatus.UNSUPPORTED
        }

        val alert = alertFromNotification(request)
        notificationMutex.lock()

        try {
            val failuresBefore = sendFailures.get()

            if (request.isAlert) {
                documents.showAlert(alert)
            } else {
                sendNotificationBanner(alert = alert, wake = request.wake, durationSeconds = request.duration)
            }

            check(sendFailures.get() == failuresBefore) { "Notification dispatch failed" }
        } finally {
            notificationMutex.unlock()
        }

        return DeliveryStatus.SENT
    }

    private fun alertFromNotification(request: NotificationRequest): Alert {
        val buttons = request.buttons.map {
            AlertButton(
                title = it.title,
                service = it.service,
                data = it.data,
                action = it.action,
            )
        }.ifEmpty {
            if (request.isAlert && request.duration == 0) {
                listOf(AlertButton("Acknowledge", action = "acknowledge"))
            } else {
                emptyList()
            }
        }

        return Alert(
            title = request.title,
            message = request.message,
            icon = request.icon,
            level = request.level,
            camera = request.camera,
            timeout = request.duration,
            tag = request.tag,
            wake = request.wake,
            buttons = buttons,
        )
    }

    private suspend fun sendNotificationBanner(
        alert: Alert,
        wake: Boolean,
        durationSeconds: Int,
    ) {
        val id = UUID.randomUUID().toString()
        currentBanner = id to alert
        bannerExpiresAt = System.nanoTime() + durationSeconds.seconds.inWholeNanoseconds

        if (wake) send(ServerMessage.Wake(true))

        send(
            ServerMessage.NotificationBanner(
                id = id,
                title = alert.title,
                message = alert.message,
                level = alert.level,
                icon = alert.icon,
                buttons = alert.buttons.map { it.title },
                timeout = alert.timeout,
                iconPath = Icons.path(
                    alert.icon ?: if (alert.level == "info") "bell-ring" else "alert",
                ),
                topInsetDp = screen()?.let { Grid.topBarHeight(it.topBar) } ?: 0f,
            ),
        )
    }

    private suspend fun handleNotificationAction(message: PlayerMessage.NotificationAction) {
        notificationMutex.lock()

        try {
            val current = currentBanner
            val alert = current?.second
            val isCurrent = screenId != null && current?.first == message.id && System.nanoTime() < bannerExpiresAt
            val isValidButton = message.button == null || message.button in (alert?.buttons?.indices ?: IntRange.EMPTY)

            if (isCurrent && alert != null && isValidButton) {
                currentBanner = null
                message.button?.let { pressAlertButton(alert, alert.buttons[it]) }
            }
        } finally {
            notificationMutex.unlock()
        }
    }

    private fun calendarDialog(outcome: TapOutcome.OpenCalendar): ServerMessage.CalendarDialog {
        val event = outcome.event

        return if (outcome.mode == CalendarDialogMode.DELETE && event?.uid != null) {
            ServerMessage.CalendarDialog(
                mode = CalendarDialogMode.DELETE,
                tileId = outcome.tileId,
                event = CalendarDeleteTarget(
                    entityId = event.entityId,
                    uid = event.uid,
                    recurrenceId = event.recurrenceId,
                    summary = event.summary,
                ),
            )
        } else {
            ServerMessage.CalendarDialog(
                mode = CalendarDialogMode.CREATE,
                tileId = outcome.tileId,
                calendars = outcome.calendars.map { calendar ->
                    CalendarChoice(calendar.entityId, calendar.name)
                },
            )
        }
    }

    /** An adopted session whose screen still lists [tileId]; unpaired Hello must not mutate calendars. */
    private fun canMutateCalendar(tileId: String): Boolean =
        screenId != null && screen()?.pages?.any { page ->
            page.allTiles().any { tile -> tile.id == tileId }
        } == true

    private suspend fun createCalendarEvent(message: PlayerMessage.CalendarCreate) {
        if (!canMutateCalendar(message.tileId)) return

        when (val result = calendarMutations.create(message)) {
            is AgendaMutation.Accepted -> {
                send(ServerMessage.CalendarDialog(
                    mode = CalendarDialogMode.CLOSE,
                    tileId = message.tileId,
                ))

                publishAgendaNotice(message.tileId, result.message)
            }
            is AgendaMutation.Rejected -> send(
                ServerMessage.CalendarDialog(
                    mode = CalendarDialogMode.ERROR,
                    tileId = message.tileId,
                    error = result.message,
                ),
            )
        }
    }

    private suspend fun deleteCalendarEvent(message: PlayerMessage.CalendarDelete) {
        if (!canMutateCalendar(message.tileId)) return

        send(ServerMessage.CalendarDialog(CalendarDialogMode.CLOSE, message.tileId))

        when (val result = calendarMutations.delete(message)) {
            is AgendaMutation.Accepted -> publishAgendaNotice(message.tileId, result.message)
            is AgendaMutation.Rejected -> publishAgendaNotice(message.tileId, result.message)
        }
    }

    private suspend fun publishAgendaNotice(tileId: String, message: String) {
        val agendas = context.renderDataRepository.calendarAgenda
        agendas.setNotice(tileId, message)
        val main = shownDocuments[Slot.MAIN]

        if (main != null) documents.rebuild(main)

        jobs += context.scope.launch {
            delay(AGENDA_NOTICE_MS.milliseconds)

            if (agendas.notice(tileId) == message) {
                agendas.setNotice(tileId, null)
                val shown = shownDocuments[Slot.MAIN]

                if (shown != null) documents.rebuild(shown)
            }
        }
    }

    private val calendarMutations = CalendarMutations(homeAssistant, context.renderDataRepository.calendarAgenda)

    /** Closes the alert; for one of its buttons, also calls the button's service and tells Home Assistant. */
    private suspend fun handleAlertAction(ref: ActionRef) {
        val alert = currentAlert ?: return
        currentAlert = null
        shownDocuments.remove(Slot.ALERT)
        send(ServerMessage.Close(Slot.ALERT))

        if (ref.routedVerb == Verb.ALERT_BUTTON) {
            alert.buttons.getOrNull(
                ref.arg.toIntOrNull() ?: -1,
            )?.let { button ->
                pressAlertButton(alert, button)
            }
        }
    }

    private suspend fun pressAlertButton(alert: Alert, button: AlertButton) {
        button.service?.let(ServiceRef::parse)?.let { service ->
            runCatching { homeAssistant.callService(
                service,
                data = ServiceData(button.data ?: JsonObject(emptyMap())),
            ) }
                .onFailure { send(ServerMessage.Toast(it.message ?: "Failed")) }
        }

        runCatching {
            val eventData = buildJsonObject {
                put("action", button.action ?: button.title)
                alert.tag?.let { put("tag", it) }
                put("screen", screenId)
                put("device", hello.deviceId)
            }

            homeAssistant.send(FireEvent(FollowedEvent.ALERT_ACTION, eventData))
        }
    }

    /**
     * Wakes the tablet and opens the page whose id, title, or 1-based index is [pageId].
     * Does nothing when that page is missing.
     */
    suspend fun openPage(pageId: String) {
        val screen = screen() ?: return

        val pageIndex = screen.pages
            .indexOfFirst { it.id == pageId || it.title.equals(pageId, ignoreCase = true) }
            .takeIf { it >= 0 }
            ?: pageId.toIntOrNull()?.minus(1)
            ?: return

        send(ServerMessage.Wake(true))
        send(ServerMessage.OpenPage(pageIndex))
    }

    /** Clears the banner and closes the overlay and alert slots. */
    suspend fun closeOverlaysAndBanner() {
        notificationMutex.lock()

        try {
            currentBanner = null

            if (Protocol.CAPABILITY_NOTIFICATIONS in hello.capabilities) send(ServerMessage.NotificationClear)

            lifecycle.closeAll()
        } finally {
            notificationMutex.unlock()
        }
    }

    /** Bridges private session state to collaborators without exposing [SessionHost] on the public type. */
    private inner class Host : SessionHost {
        override val context get() = this@PlayerSession.context
        override val hello get() = this@PlayerSession.hello
        override val device get() = this@PlayerSession.device
        override val supportsDeflate get() = this@PlayerSession.supportsDeflate
        override val supportsVideo get() = this@PlayerSession.supportsVideo
        override val supportsMap get() = this@PlayerSession.supportsMap
        override val supportsMusicSearch get() = this@PlayerSession.supportsMusicSearch
        override val supportsCalendarDialogs get() = this@PlayerSession.supportsCalendarDialogs
        override val supportsEnergyDashboard get() = this@PlayerSession.supportsEnergyDashboard
        override val supportsAssist get() = this@PlayerSession.supportsAssist
        override val supportsIntercom get() = this@PlayerSession.supportsIntercom
        override val intercomView get() = this@PlayerSession.intercomView()
        override val buildMutex get() = this@PlayerSession.buildMutex
        override val shownDocuments get() = this@PlayerSession.shownDocuments
        override val jobs get() = this@PlayerSession.jobs
        override val newPairingCode get() = this@PlayerSession.newPairingCode
        override val features get() = FEATURES

        override var lastRevision
            get() = this@PlayerSession.lastRevision
            set(value) { this@PlayerSession.lastRevision = value }
        override var themeId
            get() = this@PlayerSession.themeId
            set(value) { this@PlayerSession.themeId = value }
        override var palette
            get() = this@PlayerSession.palette
            set(value) { this@PlayerSession.palette = value }
        override var pairingCode
            get() = this@PlayerSession.pairingCode
            set(value) { this@PlayerSession.pairingCode = value }
        override var screenId
            get() = this@PlayerSession.screenId
            set(value) { this@PlayerSession.screenId = value }
        override var previewScreen
            get() = this@PlayerSession.previewScreen
            set(value) { this@PlayerSession.previewScreen = value }
        override var previewJob
            get() = this@PlayerSession.previewJob
            set(value) { this@PlayerSession.previewJob = value }
        override var currentAlert
            get() = this@PlayerSession.currentAlert
            set(value) { this@PlayerSession.currentAlert = value }
        override val page get() = this@PlayerSession.page

        override fun screen(): Screen? = this@PlayerSession.screen()
        override suspend fun send(message: ServerMessage) = this@PlayerSession.send(message)
        override fun connectionVar(): VarValue = this@PlayerSession.connectionVar()
        override fun deviceStatusVars(): List<VarValue> = this@PlayerSession.deviceStatusVars()
        override fun predictState(ref: ActionRef, entity: EntityState): EntityState? =
            this@PlayerSession.predictState(ref, entity)
        override fun displayStates(): Map<String, EntityState> = this@PlayerSession.statesWithOptimistic()
    }

    companion object {
        val FEATURES = listOf(
            "predictions",
            "bitmaps",
            "alerts",
            "cards",
            "settings",
            Protocol.CAPABILITY_VIDEO,
            Protocol.CAPABILITY_MAP,
            Protocol.CAPABILITY_MUSIC_SEARCH,
            Protocol.CAPABILITY_CALENDAR_DIALOGS,
            Protocol.CAPABILITY_ENERGY_DASHBOARD,
            Protocol.CAPABILITY_ASSIST,
            Protocol.CAPABILITY_TELEMETRY,
            Protocol.CAPABILITY_APP_LOG,
            Protocol.CAPABILITY_INTERCOM,
            Protocol.CAPABILITY_NOTIFICATIONS,
            Protocol.CAPABILITY_SCREENSAVER,
        )
        const val RESYNC_MS = 3000L
        /** Past the player's sticky stale-guard so a failed-tap resync is not ignored forever. */
        const val FAIL_RESYNC_MS = 2_000L
        const val AGENDA_NOTICE_MS = 4_000L
    }
}
