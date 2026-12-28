package tech.shaffersoftworks.remotescreens.server.player

import tech.shaffersoftworks.remotescreens.server.notifications.LoggedNotification
import tech.shaffersoftworks.remotescreens.server.notifications.NotificationKind
import tech.shaffersoftworks.remotescreens.server.notifications.NotificationLog
import tech.shaffersoftworks.remotescreens.server.notifications.NotificationSource
import tech.shaffersoftworks.remotescreens.server.notifications.Recipient
import tech.shaffersoftworks.remotescreens.server.notifications.TabletStatus
import tech.shaffersoftworks.remotescreens.server.notifications.announcementLogEntry
import tech.shaffersoftworks.remotescreens.server.notifications.toLogEntry
import tech.shaffersoftworks.remotescreens.server.render.Alert
import tech.shaffersoftworks.remotescreens.shared.LayoutData
import tech.shaffersoftworks.remotescreens.shared.MediaAction
import tech.shaffersoftworks.remotescreens.shared.NotificationRequest
import tech.shaffersoftworks.remotescreens.shared.NotificationResult
import tech.shaffersoftworks.remotescreens.shared.ServerMessage

/**
 * The hub's side of the notification log: logs what goes out besides [NotificationService.notify] (alerts from
 * `show_alert` and spoken announcements), sends a logged one again, and clears one everywhere.
 */
class NotificationCenter internal constructor(
    val log: NotificationLog,
    private val layout: () -> LayoutData,
    /** The adopted sessions among targets: screen or device ids, every one when empty. */
    private val adoptedSessions: (List<String>) -> List<PlayerSession>,
    private val allSessions: () -> Collection<PlayerSession>,
    private val notify: suspend (NotificationRequest, NotificationSource) -> NotificationResult,
    private val service: NotificationService,
) {
    /**
     * Tells whether the board that the panel [deviceId] shows its page on is out of reach. Meanwhile nobody would see a
     * notification there: it waits in the queue, and is delivered here once the board is back.
     */
    suspend fun setBoardAway(deviceId: String, isAway: Boolean) {
        val isBack = service.markBoard(deviceId, isAway) && !isAway

        if (isBack) allSessions().find { it.deviceId == deviceId }?.let { session -> service.deliverQueued(session) }
    }

    /**
     * Logs [alert] for every paired tablet it targets: shown on those of [online] that can show one, unsupported on the
     * rest of them, and not sent to the others. Returns its log id.
     */
    fun logAlert(alert: Alert, source: NotificationSource, online: List<PlayerSession>): String {
        val (capable, others) = online.partition { it.capabilities.showsAlerts }
        val capableIds = capable.map { it.hello.deviceId }.toSet()
        val otherIds = others.map { it.hello.deviceId }.toSet()

        return record(alert.toLogEntry(source), pairedPlayersFor(alert.targets)) { recipient ->
            when (recipient.deviceId) {
                in capableIds -> TabletStatus.SENT
                in otherIds -> TabletStatus.UNSUPPORTED
                else -> TabletStatus.OFFLINE
            }
        }
    }

    /**
     * Plays [command] on the speakers of the adopted players in [targets] that have one. An announcement is logged
     * when the settings ask for it: sent, offline, or unsupported for each paired tablet.
     */
    suspend fun sendMedia(targets: List<String>, command: ServerMessage.Media) {
        val capable = adoptedSessions(targets).filter { it.capabilities.mediaPlayer }
        val url = command.url

        if (command.action == MediaAction.ANNOUNCE && url != null && log.settings.logAnnouncements) {
            val online = adoptedSessions(targets).map { it.hello.deviceId }.toSet()
            val capableIds = capable.map { it.hello.deviceId }.toSet()

            record(announcementLogEntry(command.title, url), pairedPlayersFor(targets)) { recipient ->
                when (recipient.deviceId) {
                    !in online -> TabletStatus.OFFLINE
                    in capableIds -> TabletStatus.SENT
                    else -> TabletStatus.UNSUPPORTED
                }
            }
        }

        for (session in capable) {
            session.send(command)
        }
    }

    /**
     * Sends logged notification [id] again, as from the editor, to the tablets it first went to that are still
     * paired. An announcement is played again. Null when the log no longer has it or it cannot be sent again.
     */
    suspend fun resend(id: String): NotificationResult? {
        val entry = log.entry(id)
        val targets = entry?.deliveries?.map { it.deviceId }.orEmpty()

        return when {
            entry == null -> null
            entry.kind == NotificationKind.ANNOUNCEMENT -> entry.mediaUrl?.let { url ->
                sendMedia(targets, ServerMessage.Media(action = MediaAction.ANNOUNCE, url = url, title = entry.title))
                NotificationResult(emptyList())
            }
            else -> entry.request?.let { request -> notifyStillPaired(request, targets) }
        }
    }

    /** Removes logged notification [id] from the log and every shade, and closes it on any tablet showing it. */
    suspend fun clear(id: String): Boolean {
        log.remove(id) ?: return false

        for (session in allSessions()) {
            session.closeLoggedNotification(id)
        }

        return true
    }

    private suspend fun notifyStillPaired(request: NotificationRequest, targets: List<String>): NotificationResult {
        val known = layout().players.map { it.deviceId }.toSet()
        val stillPaired = targets.filter { it in known }

        if (stillPaired.isEmpty()) return NotificationResult(emptyList())

        return notify(request.copy(targets = stillPaired, all = false), NotificationSource.EDITOR)
    }

    private fun record(
        entry: LoggedNotification,
        recipients: List<Recipient>,
        statusOf: (Recipient) -> TabletStatus,
    ): String {
        val logId = log.record(entry, recipients)

        for (recipient in recipients) {
            log.update(id = logId, deviceId = recipient.deviceId, status = statusOf(recipient), name = recipient.name)
        }

        return logId
    }

    /** The paired players among [targets] (screen or device ids; every paired player when it is empty). */
    private fun pairedPlayersFor(targets: List<String>): List<Recipient> =
        layout().players
            .filter { player ->
                player.screenId != null &&
                    (targets.isEmpty() || player.screenId in targets || player.deviceId in targets)
            }
            .map { Recipient(deviceId = it.deviceId, name = it.name) }
}
