package tech.shaffersoftworks.remotescreens.server.player.session

import tech.shaffersoftworks.remotescreens.server.data.renderdata.RenderData
import tech.shaffersoftworks.remotescreens.server.notifications.LoggedNotification
import tech.shaffersoftworks.remotescreens.server.notifications.NotificationLog
import tech.shaffersoftworks.remotescreens.server.notifications.ShadeView
import tech.shaffersoftworks.remotescreens.server.notifications.TabletStatus
import tech.shaffersoftworks.remotescreens.server.render.Alert
import tech.shaffersoftworks.remotescreens.server.render.AlertButton
import tech.shaffersoftworks.remotescreens.server.render.RenderedDoc
import tech.shaffersoftworks.remotescreens.server.render.Vars
import tech.shaffersoftworks.remotescreens.server.render.notifications.NotificationShadeRenderer
import tech.shaffersoftworks.remotescreens.shared.ActionRef
import tech.shaffersoftworks.remotescreens.shared.ServerMessage
import tech.shaffersoftworks.remotescreens.shared.Slot
import tech.shaffersoftworks.remotescreens.shared.VarValue
import tech.shaffersoftworks.remotescreens.shared.Verb

private const val ACKNOWLEDGE_ARG = "ack"
private const val ACKNOWLEDGE_ACTION = "acknowledge"

/**
 * One tablet's notification shade and pull tab. The tab is native (the player draws it from
 * [ServerMessage.NotificationTab]); the shade is a document in [Slot.OVERLAY], built from this tablet's copies in the
 * [NotificationLog] and built again whenever the log changes while it is open.
 *
 * Only for a player with the shade capability, paired, and allowed by the log's settings.
 */
internal class SessionShade(
    private val link: TabletLink,
    private val shownScreen: ShownScreen,
    private val slots: SlotDocuments,
    private val alerts: AlertState,
    private val documents: SessionDocument,
    private val services: DocumentServices,
    private val log: NotificationLog,
    /** Calls a pressed button's service and tells Home Assistant, as a tap on the alert itself would. */
    private val pressButton: suspend (Alert, AlertButton) -> Unit,
    /** Clears the banner on the tablet. */
    private val clearBanner: suspend () -> Unit,
) {
    private val deviceId: String get() = link.hello.deviceId
    private var expandedId: String? = null
    private var showOlder = false
    private var shown: ShownDocument? = null

    private val isAllowed: Boolean
        get() = link.capabilities.notificationShade && shownScreen.screenId != null && log.settings.hasShade(deviceId)

    /** Whether the shade is the document in the overlay slot now. */
    val isOpen: Boolean get() = shown?.let(slots::isShowing) == true

    /** Whether this tablet's top bar shows the bell, so the pull tab is not needed. */
    private val isInBar: Boolean
        get() = link.capabilities.notificationBar &&
            shownScreen.screen()?.topBar?.let { it.show && it.notifications } == true

    /** Whether this screen turned notifications off: no bell and no pull tab, with or without the top bar. */
    private val isTabTurnedOff: Boolean
        get() = shownScreen.screen()?.topBar?.let { !it.notifications || !it.tabWhenHidden } == true

    /** The top bar bell's values: hidden without a shade, the unread count (empty at 0), and the red bell. */
    fun barVars(): List<VarValue> {
        val entries = if (isAllowed) log.shade(deviceId) else emptyList()
        val unread = entries.count { it.delivery(deviceId)?.isUnread == true }
        val needsYou = entries.any { it.needsYou(deviceId) }

        return listOf(
            VarValue.int(Vars.NOTIFICATION_BELL, if (isAllowed) Vars.VISIBLE else Vars.GONE),
            VarValue.string(Vars.NOTIFICATION_UNREAD, if (unread > 0) unread.toString() else ""),
            VarValue.int(Vars.NOTIFICATION_QUIET, if (needsYou) Vars.GONE else Vars.VISIBLE),
            VarValue.int(Vars.NOTIFICATION_NEEDS_YOU, if (needsYou) Vars.VISIBLE else Vars.GONE),
        )
    }

    /**
     * Sends the pull tab as it stands: hidden when this tablet has no shade, or when the screen turned it off. A player
     * without the bar capability does not know `showTab`, so there a turned-off tab takes the swipe with it.
     */
    suspend fun sendTab() {
        if (!link.capabilities.notificationShade) return

        if (!isAllowed) {
            link.send(ServerMessage.NotificationTab(visible = false))

            if (isInBar) link.send(ServerMessage.Vars(barVars()))

            return
        }

        val entries = log.shade(deviceId)

        link.send(
            ServerMessage.NotificationTab(
                visible = link.capabilities.notificationBar || !isTabTurnedOff,
                unread = entries.count { it.delivery(deviceId)?.isUnread == true },
                needsYou = entries.any { it.needsYou(deviceId) },
                showTab = !isInBar && !isTabTurnedOff,
            ),
        )

        if (isInBar) link.send(ServerMessage.Vars(barVars()))
    }

    /** Opens the shade, folded, in the overlay slot. Ignored when this tablet has no shade. */
    suspend fun open() {
        if (!isAllowed) return

        expandedId = null
        showOlder = false
        publish()
    }

    /** The log changed: the tab follows, and an open shade is built again. */
    suspend fun refresh() {
        sendTab()

        if (isOpen) {
            if (isAllowed) publish() else close()
        }
    }

    /** A tap in the shade, `shade|<verb>|<arg>`. */
    suspend fun handleAction(ref: ActionRef) {
        if (!isAllowed) return

        when (ref.routedVerb) {
            Verb.SHADE_EXPAND -> expand(ref.arg)
            Verb.SHADE_DISMISS -> dismiss(ref.arg)
            Verb.SHADE_BUTTON -> press(ref.arg)
            Verb.SHADE_CLEAR_ALL -> log.dismiss(deviceId)
            Verb.SHADE_MARK_READ -> log.markRead(deviceId)
            Verb.SHADE_OLDER -> {
                showOlder = !showOlder
                publish()
            }
            Verb.SHADE_OPEN -> open()
            else -> Unit
        }
    }

    private suspend fun expand(id: String) {
        expandedId = if (expandedId == id) null else id

        // Reading it changes the log, which builds the shade again; otherwise build it here.
        if (log.markRead(deviceId, listOf(id)) == 0) publish()
    }

    private suspend fun dismiss(id: String) {
        val entry = log.entry(id) ?: return

        if (entry.needsYou(deviceId)) acknowledge(entry)

        log.dismiss(deviceId, listOf(id))
    }

    /** `<id>:<index>` presses that button; `<id>:ack` acknowledges an alert that waits for it. */
    private suspend fun press(arg: String) {
        val id = arg.substringBeforeLast(':')
        val which = arg.substringAfterLast(':')
        val entry = log.entry(id) ?: return

        if (which == ACKNOWLEDGE_ARG) acknowledge(entry) else pressNumbered(entry, which.toIntOrNull() ?: -1)
    }

    private suspend fun pressNumbered(entry: LoggedNotification, index: Int) {
        val button = entry.buttons.getOrNull(index) ?: return
        closeOnTablet(entry.id)
        log.update(id = entry.id, deviceId = deviceId, status = TabletStatus.PRESSED, detail = button.title)

        pressButton(
            entry.toAlert(),
            AlertButton(title = button.title, service = button.service, data = button.data, action = button.action),
        )
    }

    private suspend fun acknowledge(entry: LoggedNotification) {
        closeOnTablet(entry.id)
        log.update(id = entry.id, deviceId = deviceId, status = TabletStatus.ACKNOWLEDGED, detail = "shade")
        pressButton(entry.toAlert(), AlertButton(title = "Acknowledge", action = ACKNOWLEDGE_ACTION))
    }

    /** Closes the alert or banner on screen when it is notification [id]. */
    suspend fun closeOnTablet(id: String) {
        if (alerts.alertLogId == id) {
            alerts.closeAlert()

            if (slots.remove(Slot.ALERT) != null) link.send(ServerMessage.Close(Slot.ALERT))
        }

        if (alerts.bannerLogId == id) clearBanner()
    }

    private suspend fun close() {
        val document = shown ?: return
        shown = null

        val isClosed = slots.isShowing(document) && slots.remove(Slot.OVERLAY) != null

        if (isClosed) link.send(ServerMessage.Close(Slot.OVERLAY))
    }

    private suspend fun publish() {
        val build: suspend () -> RenderedDoc? = { render() }
        val renderedDoc = slots.build { build() } ?: return

        documents.publishDocument(slot = Slot.OVERLAY, renderedDoc = renderedDoc, builder = build)
        shown = slots[Slot.OVERLAY]
    }

    private fun render(): RenderedDoc {
        val clock = services.screenClock

        val view = ShadeView.build(
            deviceId = deviceId,
            entries = log.shade(deviceId),
            i18n = services.languageRepository.current(),
            zone = clock.zone(),
            now = clock.now(),
            expandedId = expandedId,
            showOlder = showOlder,
        )

        return NotificationShadeRenderer.render(
            view = view,
            device = link.device,
            input = documents.renderInput(RenderData()),
        )
    }
}

/** The alert [pressButton] reports a shade tap for: the same title and tag the tablet showed. */
private fun LoggedNotification.toAlert(): Alert = Alert(
    title = title,
    message = message,
    icon = icon,
    level = level,
    camera = camera,
    timeout = timeout,
    tag = tag,
    wake = false,
)
