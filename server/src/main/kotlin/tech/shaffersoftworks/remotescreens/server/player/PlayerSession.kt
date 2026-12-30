package tech.shaffersoftworks.remotescreens.server.player

import io.ktor.websocket.Frame
import io.ktor.websocket.WebSocketSession
import io.ktor.websocket.close
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.slf4j.LoggerFactory
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.FireEvent
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.ServiceData
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.ServiceRef
import tech.shaffersoftworks.remotescreens.server.feature.calendar.AgendaMutation
import tech.shaffersoftworks.remotescreens.server.notifications.TabletStatus
import tech.shaffersoftworks.remotescreens.server.player.action.ActionRouter
import tech.shaffersoftworks.remotescreens.server.player.action.TapMemory
import tech.shaffersoftworks.remotescreens.server.player.action.TapOutcome
import tech.shaffersoftworks.remotescreens.server.player.session.AlertState
import tech.shaffersoftworks.remotescreens.server.player.session.DocumentServices
import tech.shaffersoftworks.remotescreens.server.player.session.LifecycleServices
import tech.shaffersoftworks.remotescreens.server.player.session.LiveValues
import tech.shaffersoftworks.remotescreens.server.player.session.MediaServices
import tech.shaffersoftworks.remotescreens.server.player.session.ScreensaverFeed
import tech.shaffersoftworks.remotescreens.server.player.session.SessionBanner
import tech.shaffersoftworks.remotescreens.server.player.session.SessionDiagnostics
import tech.shaffersoftworks.remotescreens.server.player.session.SessionDocument
import tech.shaffersoftworks.remotescreens.server.player.session.SessionJobs
import tech.shaffersoftworks.remotescreens.server.player.session.SessionLifecycle
import tech.shaffersoftworks.remotescreens.server.player.session.SessionMedia
import tech.shaffersoftworks.remotescreens.server.player.session.SessionScreen
import tech.shaffersoftworks.remotescreens.server.player.session.SessionShade
import tech.shaffersoftworks.remotescreens.server.player.session.SlotDocuments
import tech.shaffersoftworks.remotescreens.server.player.session.TabletLink
import tech.shaffersoftworks.remotescreens.server.player.session.textInputAction
import tech.shaffersoftworks.remotescreens.server.render.Alert
import tech.shaffersoftworks.remotescreens.server.render.AlertButton
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.server.render.notifications.NotificationShadeRenderer
import tech.shaffersoftworks.remotescreens.server.render.panels.intercom.IntercomVars
import tech.shaffersoftworks.remotescreens.server.render.panels.intercom.IntercomView
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.CalendarChoice
import tech.shaffersoftworks.remotescreens.shared.CalendarDeleteTarget
import tech.shaffersoftworks.remotescreens.shared.CalendarDialogMode
import tech.shaffersoftworks.remotescreens.shared.DeliveryStatus
import tech.shaffersoftworks.remotescreens.shared.DeviceTelemetry
import tech.shaffersoftworks.remotescreens.shared.NotificationRequest
import tech.shaffersoftworks.remotescreens.shared.PlayerCapabilities
import tech.shaffersoftworks.remotescreens.shared.PlayerMessage
import tech.shaffersoftworks.remotescreens.shared.Protocol
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.Slot
import tech.shaffersoftworks.remotescreens.shared.TabletMedia
import tech.shaffersoftworks.remotescreens.shared.VarValue
import tech.shaffersoftworks.remotescreens.shared.Verb
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Duration.Companion.milliseconds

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
    newPairingCode: () -> String,
    /** Awake, page, kiosk or charging changed. Battery and Wi-Fi level do not count. */
    private val onStatusChanged: () -> Unit = {},
) : NotificationTarget, TickedScreen {
    private val logger = LoggerFactory.getLogger(PlayerSession::class.java)
    private val homeAssistant = context.homeAssistant
    private val layoutRepository = context.layoutRepository
    private val sendMutex = Mutex()
    /** What this tablet's app can do, read once from [hello]. */
    val capabilities = PlayerCapabilities.from(hello.capabilities)
    override val deviceId: String get() = hello.deviceId
    private val tapMemory = TapMemory(panelsFor = { screenId -> context.panelUi.forTablet(deviceId, screenId) })

    /** The pairing code this tablet shows, or null once it is paired. */
    val pairingCode: String? get() = screenState.pairingCode

    /** The screen this tablet is paired with, or null while it shows a pairing code. */
    override val screenId: String? get() = screenState.screenId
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
    /** The tablet's speaker as it last reported it; null until it does, or from a player without a media player. */
    var speaker: TabletMedia? = null
        private set
    /** The intercom snapshot last reported by this tablet. */
    var intercomReport: PlayerMessage.IntercomReport? = null
        private set


    private val slots = SlotDocuments()
    private val screenState = SessionScreen(layout = { layoutRepository.layout.value }, newPairingCode = newPairingCode)
    private val alerts = AlertState()
    private val jobs = SessionJobs()
    private val sendFailures = AtomicLong()

    /** Where this tablet's media fetches run: a child of the hub's scope that [stop] cancels. */
    private val mediaScope = CoroutineScope(
        context.scope.coroutineContext + SupervisorJob(parent = context.scope.coroutineContext[Job]),
    )

    private val link = TabletLink(hello = hello, capabilities = capabilities, currentPage = { page }, sender = ::send)
    private val values = LiveValues(
        states = { statesWithOptimistic() },
        predict = ::predictState,
        connection = ::connectionVar,
        deviceStatus = ::deviceStatusVars,
        intercom = ::intercomView,
        currentPage = { page },
        alarmNotices = { tapMemory.alarmNotices },
        panelsFor = tapMemory::panels,
        notifications = { shade.barVars() },
    )
    private val media = SessionMedia(
        link = link,
        slots = slots,
        shownScreen = screenState,
        services = MediaServices.from(context = context, scope = mediaScope),
    )
    private val documents = SessionDocument(
        link = link,
        values = values,
        shownScreen = screenState,
        slots = slots,
        alerts = alerts,
        media = media,
        services = DocumentServices.from(context),
    )
    private val lifecycle = SessionLifecycle(
        link = link,
        screenState = screenState,
        slots = slots,
        alerts = alerts,
        documents = documents,
        services = LifecycleServices.from(context),
    )
    private val notificationLog = context.notificationLog
    private val banner = SessionBanner(
        link = link,
        shownScreen = screenState,
        alerts = alerts,
        showAlert = { alert -> documents.showAlert(alert) },
        pressAlertButton = ::pressAlertButton,
        sendFailures = sendFailures::get,
        record = { logId, status, detail -> notificationLog.update(logId, hello.deviceId, status, detail) },
        showLoggedAlert = { alert, logId -> documents.showAlert(alert, logId) },
        drawBanner = { alert -> documents.drawBanner(alert) },
    )
    private val shade: SessionShade = SessionShade(
        link = link,
        shownScreen = screenState,
        slots = slots,
        alerts = alerts,
        documents = documents,
        services = DocumentServices.from(context),
        log = notificationLog,
        pressButton = ::pressAlertButton,
        clearBanner = { banner.clear {} },
    )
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
        if (capabilities.screensaver) {
            jobs += context.scope.launch { screensaverFeed.collect() }
        }
    }

    /** Asks the tablet to send a test event to Sentry. */
    suspend fun testSentry() = diagnostics.test()

    private fun screen(): Screen? = screenState.screen()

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

    /**
     * Cancels session jobs, including the screensaver feed, diagnostics, an editor preview's timer, and any picture,
     * camera, map or Assist fetch still running.
     */
    fun stop() {
        diagnostics.stop()
        screenState.cancelPreview()
        jobs.cancelAll()
        mediaScope.cancel()
    }

    /** Greets the tablet: its screen when the stored token matches, otherwise a pairing code. */
    suspend fun greetPlayer() {
        lifecycle.greetPlayer()
        shade.sendTab()
    }

    /**
     * Sends a Welcome for the screen just assigned to this tablet, including [token] when a new one
     * was issued.
     */
    suspend fun completePairing(token: String?) {
        lifecycle.completePairing(token)
        shade.sendTab()
    }

    /** The notification log changed: the pull tab follows, and an open shade is built again. */
    suspend fun notificationsChanged() = shade.refresh()

    /** Closes the alert or banner on screen when it shows the logged notification [logId]. */
    suspend fun closeLoggedNotification(logId: String) = shade.closeOnTablet(logId)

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
    override suspend fun sendVars(vars: List<VarValue>) {
        if (screenId != null && vars.isNotEmpty()) send(ServerMessage.Vars(vars))
    }

    /** Pushes the Home Assistant connection indicator. */
    suspend fun sendConnected() = sendVars(listOf(connectionVar()))

    private suspend fun applyIntercom(report: PlayerMessage.IntercomReport) {
        val previousIds = intercomReport?.stations?.map { it.clientId }
        intercomReport = report
        val main = slots[Slot.MAIN] ?: return

        if (previousIds != report.stations.map { it.clientId }) {
            documents.rebuild(main)
        } else {
            sendVars(IntercomVars.values(intercomView(), context.languageRepository.current()))
        }
    }

    private fun intercomView() = IntercomView.from(
        report = intercomReport,
        supportsCalls = capabilities.intercom,
        i18n = context.languageRepository.current(),
    )

    /** Once a second: rebuilds timed documents, sends pictures that are due, and pushes current music vars. */
    override suspend fun advanceTimedContent(states: Map<String, EntityState>) {
        if (!isAwake) return

        // Drop expired optimistic setpoints even when Home Assistant stays quiet.
        tapMemory.clearCaughtUp(states)

        for (shown in slots.all()) {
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

    /** Changes the theme, and a panel's brightness, when night begins or ends. */
    override suspend fun applyNightSchedule() = lifecycle.applyNightSchedule()

    /** Rebuilds the main document after this tablet's saved layout changes. A missing screen returns it to pairing. */
    suspend fun layoutChanged(screen: Screen?) {
        lifecycle.layoutChanged(screen)
        shade.sendTab()
    }

    /** Shows [screen] for a few minutes, then returns to the tablet's own screen. */
    suspend fun showPreview(screen: Screen) {
        lifecycle.showPreview(screen)
        shade.sendTab()
    }

    /** Sends the tablet its own screen again, document and pictures included, as if it had just connected. */
    suspend fun reload() = lifecycle.reload()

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
            is PlayerMessage.MediaStatus,
            -> receiveStatus(message)
            is PlayerMessage.Action,
            is PlayerMessage.VideoFailed,
            is PlayerMessage.SearchQuery,
            is PlayerMessage.CalendarCreate,
            is PlayerMessage.CalendarDelete,
            is PlayerMessage.IntercomReport,
            is PlayerMessage.NotificationAction,
            is PlayerMessage.NotificationShade,
            -> receiveInteraction(message)
            is PlayerMessage.TextInput -> slots.textInputAction(message)?.let { handleAction(it) }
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
            is PlayerMessage.Telemetry -> applyTelemetry(message.telemetry)
            is PlayerMessage.SettingsChanged -> applySettings(message)
            is PlayerMessage.Screensaver -> screensaverFeed.setShowing(message.showing)
            is PlayerMessage.MediaStatus -> {
                val wasAnnouncing = speaker?.isAnnouncing == true
                speaker = message.status

                if (message.status.isAnnouncing && !wasAnnouncing) {
                    notificationLog.markAnnouncementPlayed(hello.deviceId)
                }

                onStatusChanged()
            }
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
            is PlayerMessage.NotificationAction -> banner.handleAction(message)
            is PlayerMessage.NotificationShade -> shade.open()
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

    /** Keeps the report. Motion and proximity reach Home Assistant at once, not on its next 30-second poll. */
    private fun applyTelemetry(report: DeviceTelemetry) {
        val previous = telemetry
        telemetry = report
        telemetryAt = System.currentTimeMillis()

        val hasPresenceChanged = previous?.motion?.isMoving != report.motion?.isMoving ||
            previous?.motion?.lastMotionAt != report.motion?.lastMotionAt ||
            previous?.environment?.isNear != report.environment?.isNear

        if (hasPresenceChanged) onStatusChanged()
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
        val shown = slots[message.slot]

        if (shown == null || shown.revision != message.rev) {
            logger.debug("Tap on an old document ({} rev {}), ignored", message.slot, message.rev)

            return
        }

        // Prefer the page from the tap: PageShown can lag, and rebuilds bake this into StateLayout.
        message.page?.let { page = it }

        when {
            ref.tile == "alert" -> handleAlertAction(ref)
            ref.tile == NotificationShadeRenderer.TILE -> shade.handleAction(ref)
            ref.local -> if (ref.verb == "close") closeLocally(message.slot)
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

    /** The tablet already closed [slot] by itself (`_|close`); an alert closed that way is logged. */
    private fun closeLocally(slot: Slot) {
        if (slot == Slot.MAIN) return

        slots.remove(slot)

        if (slot == Slot.ALERT) {
            alerts.alertLogId?.let { recordOnThisTablet(it, TabletStatus.CLOSED) }
            alerts.closeAlert()
        }
    }

    /** A card's own state (vacuum rooms dialog) lives in the overlay, which a MAIN rebuild leaves alone. */
    private suspend fun rebuildTappedOverlay(outcome: TapOutcome, slot: Slot) {
        if (outcome == TapOutcome.Rebuild && slot != Slot.MAIN) {
            slots[slot]?.let { documents.rebuild(it) }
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

        jobs.prune()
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
            TapOutcome.Rebuild -> slots[Slot.MAIN]?.let { documents.rebuild(it) }
            else -> error("Unexpected document outcome: ${outcome::class.simpleName}")
        }
    }

    /** Opens a calendar dialog, shows an agenda or alarm notice, or passes an intercom command to the player. */
    private suspend fun applyFeatureOutcome(outcome: TapOutcome) {
        when (outcome) {
            is TapOutcome.OpenCalendar -> send(calendarDialog(outcome))
            is TapOutcome.AgendaNotice -> publishAgendaNotice(outcome.tileId, outcome.message)
            // AlarmActions put the notice in this tablet's TapMemory; only this tablet's page is rebuilt to show it.
            is TapOutcome.AlarmNotice -> slots[Slot.MAIN]?.let { documents.rebuild(it) }
            is TapOutcome.Intercom -> if (capabilities.intercom) {
                send(ServerMessage.IntercomCommand(outcome.verb, outcome.clientId))
            }
            else -> error("Unexpected feature outcome: ${outcome::class.simpleName}")
        }
    }

    /**
     * Opens [alert] in the alert slot and wakes the tablet when the alert asks for it. [logId] is its notification
     * log entry.
     */
    suspend fun showAlert(alert: Alert, logId: String? = null) = documents.showAlert(alert, logId)

    /**
     * Shows [request] as an alert or a banner. [DeliveryStatus.UNSUPPORTED] when this tablet cannot show it,
     * otherwise [DeliveryStatus.SENT]. Throws when sending fails.
     */
    override suspend fun deliverNotification(request: NotificationRequest, logId: String?): DeliveryStatus =
        banner.deliver(request, logId)

    private fun recordOnThisTablet(logId: String, status: TabletStatus, detail: String? = null) {
        notificationLog.update(id = logId, deviceId = hello.deviceId, status = status, detail = detail)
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

    /** Shows [message] under the calendar page's title on this tablet only, and takes it away after a while. */
    private suspend fun publishAgendaNotice(tileId: String, message: String) {
        val notices = tapMemory.panels(screen()?.id).calendarNotices
        notices[tileId] = message
        val main = slots[Slot.MAIN]

        if (main != null) documents.rebuild(main)

        jobs += context.scope.launch {
            delay(AGENDA_NOTICE_MS.milliseconds)

            if (notices.remove(tileId, message)) {
                val shown = slots[Slot.MAIN]

                if (shown != null) documents.rebuild(shown)
            }
        }
    }

    private val calendarMutations get() = context.renderDataRepository.calendar.mutations

    /** Closes the alert; for one of its buttons, also calls the button's service and tells Home Assistant. */
    private suspend fun handleAlertAction(ref: ActionRef) {
        val logId = alerts.alertLogId
        val alert = alerts.closeAlert() ?: return
        slots.remove(Slot.ALERT)
        send(ServerMessage.Close(Slot.ALERT))

        val button = if (ref.routedVerb == Verb.ALERT_BUTTON) {
            alert.buttons.getOrNull(ref.arg.toIntOrNull() ?: -1)
        } else {
            null
        }

        logId?.let { id ->
            when {
                button == null -> recordOnThisTablet(id, TabletStatus.CLOSED)
                button.action == ACKNOWLEDGE_ACTION -> recordOnThisTablet(id, TabletStatus.ACKNOWLEDGED)
                else -> recordOnThisTablet(id, TabletStatus.PRESSED, button.title)
            }
        }

        button?.let { pressAlertButton(alert, it) }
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
    suspend fun closeOverlaysAndBanner() = banner.clear { lifecycle.closeAll() }

    companion object {
        const val RESYNC_MS = 3000L
        /** Past the player's sticky stale-guard so a failed-tap resync is not ignored forever. */
        const val FAIL_RESYNC_MS = 2_000L
        const val AGENDA_NOTICE_MS = 4_000L

        /** The action of the Acknowledge button an alert that waits for one is given. */
        private const val ACKNOWLEDGE_ACTION = "acknowledge"
    }
}
