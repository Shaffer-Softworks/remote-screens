package tech.shaffersoftworks.remotescreens.server.player.session

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tech.shaffersoftworks.remotescreens.server.notifications.TabletStatus
import tech.shaffersoftworks.remotescreens.server.player.toAlert
import tech.shaffersoftworks.remotescreens.server.render.Alert
import tech.shaffersoftworks.remotescreens.server.render.AlertButton
import tech.shaffersoftworks.remotescreens.server.render.widgets.Icons
import tech.shaffersoftworks.remotescreens.shared.DeliveryStatus
import tech.shaffersoftworks.remotescreens.shared.Grid
import tech.shaffersoftworks.remotescreens.shared.NotificationRequest
import tech.shaffersoftworks.remotescreens.shared.PlayerMessage
import tech.shaffersoftworks.remotescreens.shared.ServerMessage

/**
 * How one tablet shows a notification, and the banner it shows now. Which tablets get a notification, and the
 * queue for those offline, are [tech.shaffersoftworks.remotescreens.server.player.NotificationService]'s.
 *
 * Every change to the banner holds one lock, so a tap on a banner cannot race the notification that replaces it.
 */
internal class SessionBanner(
    private val link: TabletLink,
    private val shownScreen: ShownScreen,
    private val alerts: AlertState,
    private val showAlert: suspend (Alert) -> Unit,
    private val pressAlertButton: suspend (Alert, AlertButton) -> Unit,
    /** How many sends have failed on this socket so far. */
    private val sendFailures: () -> Long,
    /** Records what this tablet did with a logged notification: its log id, the status, and a detail. */
    private val record: (String, TabletStatus, String?) -> Unit = { _, _, _ -> },
    /** Opens [Alert] in the alert slot under its notification log id. */
    private val showLoggedAlert: suspend (Alert, String?) -> Unit = { alert, _ -> showAlert(alert) },
    /** The banner as a picture for a panel, or null for a tablet. See [ServerMessage.NotificationBanner.document]. */
    private val drawBanner: (Alert) -> String? = { null },
) {
    private val mutex = Mutex()

    /**
     * Shows [request] as an alert or a banner. [DeliveryStatus.UNSUPPORTED] when this tablet cannot show it,
     * otherwise [DeliveryStatus.SENT]. Throws when sending fails.
     */
    suspend fun deliver(request: NotificationRequest, logId: String? = null): DeliveryStatus {
        val capabilities = link.capabilities
        val isWakingAlert = request.isAlert && request.wake

        if (!capabilities.showsAlerts || (!capabilities.notifications && !isWakingAlert)) {
            return DeliveryStatus.UNSUPPORTED
        }

        val alert = request.toAlert()

        mutex.withLock {
            val failuresBefore = sendFailures()

            if (request.isAlert) {
                showLoggedAlert(alert, logId)
            } else {
                sendBanner(alert = alert, wake = request.wake, durationSeconds = request.duration, logId = logId)
            }

            check(sendFailures() == failuresBefore) { "Notification dispatch failed" }
        }

        return DeliveryStatus.SENT
    }

    /** A tap on the banner or one of its buttons. Ignored when that banner is gone or has timed out. */
    suspend fun handleAction(message: PlayerMessage.NotificationAction) {
        mutex.withLock {
            val alert = alerts.banner(message.id)?.takeIf { shownScreen.screenId != null }
            val isValidButton = message.button == null || message.button in (alert?.buttons?.indices ?: IntRange.EMPTY)

            if (alert != null && isValidButton) {
                val logId = alerts.bannerLogId
                alerts.clearBanner()
                val button = message.button?.let { alert.buttons[it] }

                logId?.let { id ->
                    if (button == null) {
                        record(id, TabletStatus.CLOSED, null)
                    } else {
                        record(id, TabletStatus.PRESSED, button.title)
                    }
                }

                button?.let { pressAlertButton(alert, it) }
            }
        }
    }

    /** Clears the banner on the tablet, then runs [closeOthers] under the same lock. */
    suspend fun clear(closeOthers: suspend () -> Unit) {
        mutex.withLock {
            alerts.clearBanner()

            if (link.capabilities.notifications) link.send(ServerMessage.NotificationClear)

            closeOthers()
        }
    }

    private suspend fun sendBanner(
        alert: Alert,
        wake: Boolean,
        durationSeconds: Int,
        logId: String?,
    ) {
        val document = drawBanner(alert)
        val id = alerts.showBanner(shown = alert, durationSeconds = durationSeconds, logId = logId)

        if (wake) link.send(ServerMessage.Wake(true))

        link.send(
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
                topInsetDp = shownScreen.screen()?.let { Grid.topBarHeight(it.topBar) } ?: 0f,
                document = document,
            ),
        )
    }
}
