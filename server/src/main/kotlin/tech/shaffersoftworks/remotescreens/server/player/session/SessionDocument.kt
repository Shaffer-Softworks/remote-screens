package tech.shaffersoftworks.remotescreens.server.player.session

import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.Domain
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderData
import tech.shaffersoftworks.remotescreens.server.render.Alert
import tech.shaffersoftworks.remotescreens.server.render.AlertRenderer
import tech.shaffersoftworks.remotescreens.server.render.Rc
import tech.shaffersoftworks.remotescreens.server.render.RenderInput
import tech.shaffersoftworks.remotescreens.server.render.RenderedDoc
import tech.shaffersoftworks.remotescreens.server.render.ScreenRenderer
import tech.shaffersoftworks.remotescreens.server.render.cards.CardRenderer
import tech.shaffersoftworks.remotescreens.server.render.cards.PanelCardRenderer
import tech.shaffersoftworks.remotescreens.server.render.notifications.PanelNotificationRenderer
import tech.shaffersoftworks.remotescreens.server.render.overlay.LiveAssist
import tech.shaffersoftworks.remotescreens.server.render.overlay.LiveEnergyDashboard
import tech.shaffersoftworks.remotescreens.server.render.overlay.LiveMap
import tech.shaffersoftworks.remotescreens.server.render.overlay.LiveOverlay
import tech.shaffersoftworks.remotescreens.server.render.overlay.LiveSearch
import tech.shaffersoftworks.remotescreens.server.render.overlay.LiveVideo
import tech.shaffersoftworks.remotescreens.server.render.overlaysOf
import tech.shaffersoftworks.remotescreens.server.render.panelProfile
import tech.shaffersoftworks.remotescreens.server.render.panels.intercom.IntercomVars
import tech.shaffersoftworks.remotescreens.server.render.panels.intercom.hasIntercomTile
import tech.shaffersoftworks.remotescreens.shared.Grid
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.Slot
import tech.shaffersoftworks.remotescreens.shared.TextInputField
import tech.shaffersoftworks.remotescreens.shared.VarValue
import java.util.Base64

/**
 * Builds and publishes documents for each [Slot] on one tablet.
 *
 * The end of both flows. A state change reaches [applyStateChange], which sends the vars that changed or rebuilds a
 * document whose drawing depends on a changed entity. A tap's outcome reaches [openCard], [rebuild] or
 * [resendAllVars].
 *
 * See docs/SERVER.md for both flows and the document model.
 */
internal class SessionDocument(
    private val link: TabletLink,
    private val values: LiveValues,
    private val shownScreen: ShownScreen,
    private val slots: SlotDocuments,
    private val alerts: AlertState,
    private val media: SessionMedia,
    private val services: DocumentServices,
) {
    private val logger = LoggerFactory.getLogger(SessionDocument::class.java)

    /** States, language, theme, and capabilities used to build a document for this tablet. */
    fun renderInput(renderData: RenderData) = RenderInput(
        states = values.displayStates(),
        i18n = services.languageRepository.current(),
        homeAssistantConfig = services.homeAssistant.config.value,
        data = values.forThisTablet(renderData),
        palette = shownScreen.palette,
        capabilities = link.capabilities,
        intercom = values.intercomView,
    )

    /**
     * Builds the main document for [screen], opening on the page the tablet last reported. A small panel gets the
     * screen cut down to what it can draw.
     */
    suspend fun renderScreen(screen: Screen): RenderedDoc {
        val shown = if (link.capabilities.panel) {
            screen.panelProfile(
                canScroll = link.capabilities.panelScroll,
                hasSignal = link.capabilities.panelSignal,
            )
        } else {
            screen
        }

        return ScreenRenderer.render(
            screen = shown,
            device = link.device,
            input = renderInput(
                services.renderDataRepository.loadForScreen(screen = shown, panels = values.panels(shown.id)),
            ),
            initialPage = values.page,
        )
    }

    /**
     * Builds [screen] and publishes it in the main slot. With [force], the document and its pictures are sent even
     * when the same bytes are already showing.
     */
    suspend fun showMain(screen: Screen, force: Boolean = false) {
        val builder: suspend () -> RenderedDoc? = { shownScreen.screen()?.let { renderScreen(it) } }
        val renderedDoc = slots.build { renderScreen(screen) }
        publishDocument(slot = Slot.MAIN, renderedDoc = renderedDoc, builder = builder, force = force)
    }

    /**
     * Publishes [renderedDoc] in [slot]. When the bytes match what is already showing, only changed
     * vars and pictures are sent. A rebuilt alert keeps the open alert's wake, so a silent alert stays silent;
     * every other slot wakes as usual.
     */
    suspend fun publishDocument(
        slot: Slot,
        renderedDoc: RenderedDoc,
        builder: suspend () -> RenderedDoc?,
        timeoutSeconds: Int = 0,
        wakeOnShow: Boolean = slot != Slot.ALERT || alerts.alert?.wake != false,
        force: Boolean = false,
    ) {
        val states = values.displayStates()
        val previous = slots[slot]

        if (!force && previous != null && previous.renderedDoc.hasSameContent(renderedDoc)) {
            reuseShownDocument(
                shown = previous,
                renderedDoc = renderedDoc,
                builder = builder,
                states = states,
            )

            return
        }

        val shown = slots.inOrder {
            installShownDocument(
                slot = slot,
                renderedDoc = renderedDoc,
                builder = builder,
                states = states,
                keepsSentPictures = !force,
            ).also { installed ->
                sendDocumentMessage(
                    shown = installed,
                    states = states,
                    timeoutSeconds = timeoutSeconds,
                    wakeOnShow = wakeOnShow,
                    restartTimeout = force,
                )
            }
        }

        sendLiveAttachments(
            shown = shown,
            states = states,
            isForced = true,
        )
    }

    /** Bytes match the document already on screen: keep the revision, push only changed vars and media. */
    private suspend fun reuseShownDocument(
        shown: ShownDocument,
        renderedDoc: RenderedDoc,
        builder: suspend () -> RenderedDoc?,
        states: Map<String, EntityState>,
    ) {
        shown.renderedDoc = renderedDoc
        shown.builder = builder
        sendChangedVars(shown = shown, renderedDoc = renderedDoc, states = states)
        sendLiveAttachments(shown = shown, states = states, isForced = false)
    }

    /**
     * Installs a new [ShownDocument] for [slot] with the next revision. Unless [keepsSentPictures] is false (a forced
     * send), pictures the replaced document already sent are not sent again.
     */
    private fun installShownDocument(
        slot: Slot,
        renderedDoc: RenderedDoc,
        builder: suspend () -> RenderedDoc?,
        states: Map<String, EntityState>,
        keepsSentPictures: Boolean,
    ): ShownDocument = slots.install(
        slot = slot,
        renderedDoc = renderedDoc,
        builder = builder,
        sentVars = renderedDoc.vars(states),
        keepsSentPictures = keepsSentPictures,
    )

    private suspend fun sendDocumentMessage(
        shown: ShownDocument,
        states: Map<String, EntityState>,
        timeoutSeconds: Int,
        wakeOnShow: Boolean,
        restartTimeout: Boolean,
    ) {
        val renderedDoc = shown.renderedDoc

        val bytes = if (link.capabilities.deflate) {
            Rc.compress(renderedDoc.bytes)
        } else {
            renderedDoc.bytes
        }

        link.send(
            ServerMessage.Document(
                slot = shown.slot,
                rev = shown.revision,
                data = Base64.getEncoder().encodeToString(bytes),
                vars = documentVars(slot = shown.slot, renderedDoc = renderedDoc, states = states),
                predictions = renderedDoc.predictions(states, values::predictState),
                homePage = renderedDoc.homePage,
                pageCount = renderedDoc.pageIds.size.coerceAtLeast(1),
                swipePages = renderedDoc.swipePages,
                timeout = timeoutSeconds,
                wakeOnShow = wakeOnShow,
                restartTimeout = restartTimeout,
                navigationDrawer = renderedDoc.navigationDrawer,
                energyPages = if (shown.slot == Slot.MAIN) {
                    renderedDoc.docContext.overlaysOf<LiveEnergyDashboard>().map { it.page }.distinct()
                } else {
                    null
                },
                assistPages = if (shown.slot == Slot.MAIN) {
                    renderedDoc.docContext.overlaysOf<LiveAssist>().map { it.page }.distinct()
                } else {
                    null
                },
                wakePage = renderedDoc.wakePage,
                homeSchedule = renderedDoc.homeSchedule,
                textInputs = renderedDoc.docContext.outputs.textInputs.map { (name, ref) ->
                    TextInputField(name = name, metadata = ref.encode())
                },
            ),
        )
    }

    private fun documentVars(
        slot: Slot,
        renderedDoc: RenderedDoc,
        states: Map<String, EntityState>,
    ): List<VarValue> {
        val intercomVars = if (slot == Slot.MAIN && shownScreen.screen()?.hasIntercomTile() == true) {
            IntercomVars.values(values.intercomView, services.languageRepository.current())
        } else {
            emptyList()
        }

        val notificationVars = if (slot == Slot.MAIN) {
            values.notificationVars()
        } else {
            emptyList()
        }

        return renderedDoc.vars(states).values +
            services.screenClock.clockVars() +
            values.connectionVar() +
            values.deviceStatusVars() +
            intercomVars +
            notificationVars
    }

    private suspend fun sendChangedVars(
        shown: ShownDocument,
        renderedDoc: RenderedDoc,
        states: Map<String, EntityState>,
    ) {
        val vars = renderedDoc.vars(states)
        val changed = vars.values.filter { shown.sentVars[it.name] != it }
        shown.sentVars = vars

        if (changed.isNotEmpty()) {
            link.send(
                ServerMessage.Vars(
                    changed,
                    renderedDoc.predictions(states, values::predictState),
                ),
            )
        }
    }

    /**
     * Pictures, maps, energy, and assist follow the document. A picture already on the player is not fetched
     * again; its refresh timer still sends a new frame. When [isForced], also warms videos and search
     * (new document path). Same-content updates skip video/search so a rebuild flash is avoided.
     *
     * Overlays go out by kind (maps, Energy, Assist, then videos and searches), each kind in the order it was drawn.
     * Every camera stream is warmed before the first video is sent.
     */
    private suspend fun sendLiveAttachments(
        shown: ShownDocument,
        states: Map<String, EntityState>,
        isForced: Boolean,
    ) {
        media.sendPictures(shown = shown, states = states)

        val overlays = shown.renderedDoc.docContext.overlays.sortedBy { it.sendOrder }
        var isWarmed = false

        for (overlay in overlays) {
            when (overlay) {
                is LiveMap -> media.sendMap(shown = shown, map = overlay, states = states)
                is LiveEnergyDashboard -> media.sendEnergyDashboard(shown, overlay)
                is LiveAssist -> media.sendAssist(shown, overlay)
                is LiveVideo -> if (isForced) {
                    isWarmed = isWarmed || warmCameraStreams(overlays)
                    media.sendVideo(shown, overlay)
                }
                is LiveSearch -> if (isForced) media.sendSearch(shown, overlay)
            }
        }
    }

    /** Starts every camera stream among [overlays] before the first video is sent. Returns true. */
    private fun warmCameraStreams(overlays: List<LiveOverlay>): Boolean {
        for (video in overlays.filterIsInstance<LiveVideo>()) {
            media.warmCameraStream(entityId = video.entityId)
        }

        return true
    }

    /**
     * Sends what changed in [states]. When [allowRebuild] is true, a document whose structure depends
     * on a changed entity is built again. Optimistic setpoint pushes pass false so they never flash.
     */
    suspend fun applyStateChange(states: Map<String, EntityState>, allowRebuild: Boolean = true) {
        for (shown in slots.all()) {
            if (allowRebuild && shown.renderedDoc.needsRebuild(states)) {
                if (calendarStructureChanged(shown.renderedDoc, states)) {
                    services.renderDataRepository.calendar.agenda.invalidate()
                }

                rebuild(shown)
                continue
            }

            sendChangedVars(shown = shown, renderedDoc = shown.renderedDoc, states = states)

            if (allowRebuild) {
                sendLiveAttachments(shown = shown, states = states, isForced = false)
            }
        }
    }

    /**
     * Recomputes `pos` / `progress` from the last `media_position` snapshot plus elapsed
     * time since `media_position_updated_at` (RPI `NowPlayingTrackTime`). A var update,
     * not a rebuild — Home Assistant does not publish that attribute on a timer.
     */
    suspend fun sendTimeDrivenVars(states: Map<String, EntityState>) {
        for (shown in slots.all()) {
            val vars = shown.renderedDoc.vars(states)
            val changed = vars.values.filter { shown.sentVars[it.name] != it }

            if (changed.isEmpty()) continue

            shown.sentVars = vars

            link.send(
                ServerMessage.Vars(
                    changed,
                    shown.renderedDoc.predictions(states, values::predictState),
                ),
            )
        }
    }

    /** Builds [shown] again and publishes it when that slot still holds the same document. */
    suspend fun rebuild(shown: ShownDocument) {
        val renderedDoc = slots.build {
            runCatching { shown.builder() }
                .onFailure { error ->
                    if (error is CancellationException) throw error

                    logger.warn("Build failed: {}", error.message, error)
                }
                .getOrNull()
        } ?: return

        if (slots.isShowing(shown)) {
            publishDocument(slot = shown.slot, renderedDoc = renderedDoc, builder = shown.builder)
        }
    }

    /**
     * Sends every value again: after a tap whose prediction Home Assistant did not confirm.
     * The default keeps pending setpoint and fan overlays so a lagging snapshot cannot snap the dial back.
     */
    suspend fun resendAllVars(states: Map<String, EntityState> = values.displayStates()) {
        for (shown in slots.all()) {
            val vars = shown.renderedDoc.vars(states)
            shown.sentVars = vars

            link.send(
                ServerMessage.Vars(
                    vars.values.toList(),
                    shown.renderedDoc.predictions(states, values::predictState),
                ),
            )
        }
    }

    /** Opens an entity card in the overlay slot. A camera stream is warmed while the card builds. */
    suspend fun openCard(entityId: String?, kind: String?, accent: String? = null) {
        // Start the HLS stream while the card builds so the first frame is not waiting on camera/stream.
        media.warmCameraStream(entityId = entityId, kind = kind)

        val build: suspend () -> RenderedDoc? = {
            val screen = shownScreen.screen()

            val renderData = services.renderDataRepository.loadForCard(
                entityId = entityId,
                kind = kind,
                panels = values.panels(screen?.id),
            )

            if (link.capabilities.panel) {
                PanelCardRenderer.render(
                    entityId = entityId ?: "card.$kind",
                    kind = kind,
                    device = link.device,
                    input = renderInput(renderData),
                    colorKey = accent,
                )
            } else {
                // The page area: the card sits between the bars like the page's own dialogs do.
                CardRenderer.render(
                    entityId = entityId ?: "card.$kind",
                    kind = kind,
                    device = link.device,
                    input = renderInput(renderData),
                    topInsetDp = screen?.let { Grid.topBarHeight(it.topBar) } ?: 0f,
                    bottomInsetDp = screen?.let { Grid.navBarHeight(it.navBar, link.device.widthDp.toFloat()) } ?: 0f,
                    colorKey = accent,
                )
            }
        }

        val renderedDoc = slots.build { build() } ?: return

        publishDocument(
            slot = Slot.OVERLAY,
            renderedDoc = renderedDoc,
            builder = build,
        )
    }

    /**
     * Opens [alert] in the alert slot, waking the tablet when the alert asks for it. [logId] is its notification log
     * entry.
     */
    suspend fun showAlert(alert: Alert, logId: String? = null) {
        alerts.openAlert(alert, logId)

        // A panel draws no camera.
        if (!link.capabilities.panel) media.warmCameraStream(camera = alert.camera)

        val build: suspend () -> RenderedDoc? = {
            alerts.alert?.let { opened ->
                val input = renderInput(RenderData())

                if (link.capabilities.panel) {
                    PanelNotificationRenderer.alert(alert = opened, device = link.device, input = input)
                } else {
                    AlertRenderer.render(alert = opened, device = link.device, input = input)
                }
            }
        }

        val renderedDoc = slots.build { build() } ?: return

        if (alert.wake) link.send(ServerMessage.Wake(true))

        publishDocument(
            slot = Slot.ALERT,
            renderedDoc = renderedDoc,
            builder = build,
            timeoutSeconds = alert.timeout,
            wakeOnShow = alert.wake,
            force = true,
        )
    }

    /** [alert] drawn as a banner, base64, for a panel; null for a tablet, which draws its own. */
    fun drawBanner(alert: Alert): String? {
        if (!link.capabilities.panel) return null

        val drawn = PanelNotificationRenderer.banner(
            alert = alert,
            device = link.device,
            input = renderInput(RenderData()),
        )

        return Base64.getEncoder().encodeToString(drawn.bytes)
    }
}

private fun calendarStructureChanged(rendered: RenderedDoc, states: Map<String, EntityState>): Boolean =
    rendered.docContext.drawnDependencies.any { [entityId, what, was] ->
        Domain.CALENDAR.owns(entityId) && what(states[entityId]) != was
    }

/** Where each kind of overlay goes in [SessionDocument.sendLiveAttachments]: the order the tablet has always seen. */
private val LiveOverlay.sendOrder: Int
    get() = when (this) {
        is LiveMap -> 0
        is LiveEnergyDashboard -> 1
        is LiveAssist -> 2
        is LiveVideo -> 3
        is LiveSearch -> 4
    }
