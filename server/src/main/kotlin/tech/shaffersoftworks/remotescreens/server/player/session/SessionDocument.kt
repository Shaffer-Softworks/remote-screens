package tech.shaffersoftworks.remotescreens.server.player.session

import tech.shaffersoftworks.remotescreens.server.data.homeassistant.EntityState
import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderData
import tech.shaffersoftworks.remotescreens.server.render.Alert
import tech.shaffersoftworks.remotescreens.server.render.AlertRenderer
import tech.shaffersoftworks.remotescreens.server.render.cards.CardRenderer
import tech.shaffersoftworks.remotescreens.server.render.panels.intercom.IntercomVars
import tech.shaffersoftworks.remotescreens.server.render.panels.intercom.hasIntercomTile
import tech.shaffersoftworks.remotescreens.server.render.Rc
import tech.shaffersoftworks.remotescreens.server.render.RenderInput
import tech.shaffersoftworks.remotescreens.server.render.RenderedDoc
import tech.shaffersoftworks.remotescreens.server.render.ScreenRenderer
import tech.shaffersoftworks.remotescreens.shared.Grid
import tech.shaffersoftworks.remotescreens.shared.Screen
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.Slot
import tech.shaffersoftworks.remotescreens.shared.VarValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.withLock
import org.slf4j.LoggerFactory
import java.util.Base64
import tech.shaffersoftworks.remotescreens.server.data.homeassistant.Domain

/**
 * Builds and publishes documents for each [Slot] on a [SessionHost].
 *
 * The end of both flows. A state change reaches [applyStateChange], which sends the vars that changed or rebuilds a
 * document whose drawing depends on a changed entity. A tap's outcome reaches [openCard], [rebuild] or
 * [resendAllVars].
 *
 * See docs/SERVER.md for both flows and the document model.
 */
internal class SessionDocument(
    private val host: SessionHost,
    private val media: SessionMedia,
) {
    private val logger = LoggerFactory.getLogger(SessionDocument::class.java)
    private val context get() = host.context
    private val homeAssistant get() = context.homeAssistant
    private val shownDocuments get() = host.shownDocuments
    private val buildMutex get() = host.buildMutex

    /** States, language, theme, and capabilities used to build a document for this tablet. */
    fun renderInput(renderData: RenderData) = RenderInput(
        states = host.displayStates(),
        i18n = context.languageRepository.current(),
        homeAssistantConfig = homeAssistant.config.value,
        data = renderData,
        palette = host.palette,
        supportsCalendarDialogs = host.supportsCalendarDialogs,
        supportsEnergyDashboard = host.supportsEnergyDashboard,
        supportsAssist = host.supportsAssist,
        intercom = host.intercomView,
    )

    /** Builds the main document for [screen], opening on the page the tablet last reported. */
    suspend fun renderScreen(screen: Screen): RenderedDoc =
        ScreenRenderer.render(
            screen = screen,
            device = host.device,
            input = renderInput(context.renderDataRepository.loadForScreen(screen)),
            initialPage = host.page,
        )

    /** Builds [screen] and publishes it in the main slot. */
    suspend fun showMain(screen: Screen) {
        val builder: suspend () -> RenderedDoc? = { host.screen()?.let { renderScreen(it) } }
        val renderedDoc = buildMutex.withLock { renderScreen(screen) }
        publishDocument(slot = Slot.MAIN, renderedDoc = renderedDoc, builder = builder)
    }

    /**
     * Publishes [renderedDoc] in [slot]. When the bytes match what is already showing, only changed
     * vars and pictures are sent.
     */
    suspend fun publishDocument(
        slot: Slot,
        renderedDoc: RenderedDoc,
        builder: suspend () -> RenderedDoc?,
        timeoutSeconds: Int = 0,
        wakeOnShow: Boolean = host.currentAlert?.wake ?: true,
        force: Boolean = false,
    ) {
        val states = host.displayStates()
        val previous = shownDocuments[slot]

        if (!force && previous != null && previous.renderedDoc.hasSameContent(renderedDoc)) {
            reuseShownDocument(
                shown = previous,
                renderedDoc = renderedDoc,
                builder = builder,
                states = states,
            )

            return
        }

        val shown = installShownDocument(
            slot = slot,
            renderedDoc = renderedDoc,
            builder = builder,
            states = states,
        )

        sendDocumentMessage(
            shown = shown,
            states = states,
            timeoutSeconds = timeoutSeconds,
            wakeOnShow = wakeOnShow,
            restartTimeout = force,
        )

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

    /** Installs a new [ShownDocument] for [slot] and bumps the session revision. */
    private fun installShownDocument(
        slot: Slot,
        renderedDoc: RenderedDoc,
        builder: suspend () -> RenderedDoc?,
        states: Map<String, EntityState>,
    ): ShownDocument {
        val shown = ShownDocument(
            slot = slot,
            renderedDoc = renderedDoc,
            builder = builder,
        ).also { document -> document.revision = ++host.lastRevision }

        shown.sentVars = renderedDoc.vars(states)
        shownDocuments[slot] = shown

        return shown
    }

    private suspend fun sendDocumentMessage(
        shown: ShownDocument,
        states: Map<String, EntityState>,
        timeoutSeconds: Int,
        wakeOnShow: Boolean,
        restartTimeout: Boolean,
    ) {
        val renderedDoc = shown.renderedDoc

        val bytes = if (host.supportsDeflate) {
            Rc.compress(renderedDoc.bytes)
        } else {
            renderedDoc.bytes
        }

        host.send(
            ServerMessage.Document(
                slot = shown.slot,
                rev = shown.revision,
                data = Base64.getEncoder().encodeToString(bytes),
                vars = documentVars(slot = shown.slot, renderedDoc = renderedDoc, states = states),
                predictions = renderedDoc.predictions(states, host::predictState),
                homePage = renderedDoc.homePage,
                pageCount = renderedDoc.pageIds.size.coerceAtLeast(1),
                swipePages = renderedDoc.swipePages,
                timeout = timeoutSeconds,
                wakeOnShow = wakeOnShow,
                restartTimeout = restartTimeout,
                navigationDrawer = renderedDoc.navigationDrawer,
                energyPages = if (shown.slot == Slot.MAIN) {
                    renderedDoc.docContext.energyDashboards.map { it.page }.distinct()
                } else {
                    null
                },
                assistPages = if (shown.slot == Slot.MAIN) {
                    renderedDoc.docContext.assistPages.map { it.page }.distinct()
                } else {
                    null
                },
            ),
        )
    }

    private fun documentVars(
        slot: Slot,
        renderedDoc: RenderedDoc,
        states: Map<String, EntityState>,
    ): List<VarValue> {
        val intercomVars = if (slot == Slot.MAIN && host.screen()?.hasIntercomTile() == true) {
            IntercomVars.values(host.intercomView, context.languageRepository.current())
        } else {
            emptyList()
        }

        return renderedDoc.vars(states).values +
            context.screenClock.clockVars() +
            host.connectionVar() +
            host.deviceStatusVars() +
            intercomVars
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
            host.send(
                ServerMessage.Vars(
                    changed,
                    renderedDoc.predictions(states, host::predictState),
                ),
            )
        }
    }

    /**
     * Pictures, maps, energy, and assist follow the document. A picture already on the player is not fetched
     * again; its refresh timer still sends a new frame. When [isForced], also warms videos and search
     * (new document path). Same-content updates skip video/search so a rebuild flash is avoided.
     */
    private suspend fun sendLiveAttachments(
        shown: ShownDocument,
        states: Map<String, EntityState>,
        isForced: Boolean,
    ) {
        media.sendPictures(shown = shown, states = states)

        for (map in shown.renderedDoc.docContext.maps) {
            media.sendMap(shown = shown, map = map, states = states)
        }

        for (dashboard in shown.renderedDoc.docContext.energyDashboards) {
            media.sendEnergyDashboard(shown, dashboard)
        }

        for (assist in shown.renderedDoc.docContext.assistPages) {
            media.sendAssist(shown, assist)
        }

        if (!isForced) return

        for ((entityId) in shown.renderedDoc.docContext.videos) {
            media.warmCameraStream(entityId = entityId)
        }

        for (video in shown.renderedDoc.docContext.videos) {
            media.sendVideo(shown, video)
        }

        for (search in shown.renderedDoc.docContext.searches) {
            media.sendSearch(shown, search)
        }
    }

    /**
     * Sends what changed in [states]. When [allowRebuild] is true, a document whose structure depends
     * on a changed entity is built again. Optimistic setpoint pushes pass false so they never flash.
     */
    suspend fun applyStateChange(states: Map<String, EntityState>, allowRebuild: Boolean = true) {
        for (shown in shownDocuments.values.toList()) {
            if (allowRebuild && shown.renderedDoc.needsRebuild(states)) {
                if (calendarStructureChanged(shown.renderedDoc, states)) {
                    context.renderDataRepository.calendarAgenda.invalidate()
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
        for (shown in shownDocuments.values.toList()) {
            val vars = shown.renderedDoc.vars(states)
            val changed = vars.values.filter { shown.sentVars[it.name] != it }

            if (changed.isEmpty()) continue

            shown.sentVars = vars

            host.send(
                ServerMessage.Vars(
                    changed,
                    shown.renderedDoc.predictions(states, host::predictState),
                ),
            )
        }
    }

    /** Builds [shown] again and publishes it when that slot still holds the same document. */
    suspend fun rebuild(shown: ShownDocument) {
        val renderedDoc = buildMutex.withLock {
            runCatching { shown.builder() }
                .onFailure { error ->
                    if (error is CancellationException) throw error

                    logger.warn("Build failed: {}", error.message, error)
                }
                .getOrNull()
        } ?: return

        if (shownDocuments[shown.slot] === shown) {
            publishDocument(slot = shown.slot, renderedDoc = renderedDoc, builder = shown.builder)
        }
    }

    /**
     * Sends every value again: after a tap whose prediction Home Assistant did not confirm.
     * The default keeps pending setpoint and fan overlays so a lagging snapshot cannot snap the dial back.
     */
    suspend fun resendAllVars(states: Map<String, EntityState> = host.displayStates()) {
        for (shown in shownDocuments.values) {
            val vars = shown.renderedDoc.vars(states)
            shown.sentVars = vars

            host.send(
                ServerMessage.Vars(
                    vars.values.toList(),
                    shown.renderedDoc.predictions(states, host::predictState),
                ),
            )
        }
    }

    /** Opens an entity card in the overlay slot. A camera stream is warmed while the card builds. */
    suspend fun openCard(entityId: String?, kind: String?, accent: String? = null) {
        // Start the HLS stream while the card builds so the first frame is not waiting on camera/stream.
        media.warmCameraStream(entityId = entityId, kind = kind)

        val build: suspend () -> RenderedDoc? = {
            val renderData = context.renderDataRepository.loadForCard(entityId, kind)
            val screen = host.screen()

            // The page area: the card sits between the bars like the page's own dialogs do.
            CardRenderer.render(
                entityId = entityId ?: "card.$kind",
                kind = kind,
                device = host.device,
                input = renderInput(renderData),
                topInsetDp = screen?.let { Grid.topBarHeight(it.topBar) } ?: 0f,
                bottomInsetDp = screen?.let { Grid.navBarHeight(it.navBar, host.device.widthDp.toFloat()) } ?: 0f,
                colorKey = accent,
            )
        }

        val renderedDoc = buildMutex.withLock { build() } ?: return

        publishDocument(
            slot = Slot.OVERLAY,
            renderedDoc = renderedDoc,
            builder = build,
        )
    }

    /** Opens [alert] in the alert slot, waking the tablet when the alert asks for it. */
    suspend fun showAlert(alert: Alert) {
        host.currentAlert = alert
        media.warmCameraStream(camera = alert.camera)

        val build: suspend () -> RenderedDoc? = {
            host.currentAlert?.let { AlertRenderer.render(
                alert = it,
                device = host.device,
                input = renderInput(RenderData()),
            ) }
        }

        val renderedDoc = buildMutex.withLock { build() } ?: return

        if (alert.wake) host.send(ServerMessage.Wake(true))

        publishDocument(
            slot = Slot.ALERT,
            renderedDoc = renderedDoc,
            builder = build,
            timeoutSeconds = alert.timeout,
            wakeOnShow = alert.wake,
            force = true,
        )
    }
}

private fun calendarStructureChanged(rendered: RenderedDoc, states: Map<String, EntityState>): Boolean =
    rendered.docContext.drawnDependencies.any { (entityId, what, was) ->
        Domain.CALENDAR.owns(entityId) && what(states[entityId]) != was
    }
