package tech.shaffersoftworks.remotescreens.server.player

import kotlinx.coroutines.CancellationException
import org.slf4j.LoggerFactory
import tech.shaffersoftworks.remotescreens.server.notifications.NotificationLog
import tech.shaffersoftworks.remotescreens.server.notifications.NotificationSource
import tech.shaffersoftworks.remotescreens.server.notifications.Recipient
import tech.shaffersoftworks.remotescreens.server.notifications.TabletStatus
import tech.shaffersoftworks.remotescreens.server.notifications.toLogEntry
import tech.shaffersoftworks.remotescreens.server.render.Alert
import tech.shaffersoftworks.remotescreens.server.render.AlertButton
import tech.shaffersoftworks.remotescreens.shared.DeliveryStatus
import tech.shaffersoftworks.remotescreens.shared.LayoutData
import tech.shaffersoftworks.remotescreens.shared.NotificationDelivery
import tech.shaffersoftworks.remotescreens.shared.NotificationRequest
import tech.shaffersoftworks.remotescreens.shared.NotificationResult
import java.util.concurrent.ConcurrentHashMap

/** A connected tablet a notification can go to. [PlayerSession] is one. */
interface NotificationTarget {
    val deviceId: String

    /** The screen this tablet shows, or null while it is not paired. */
    val screenId: String?

    /**
     * Shows [request] as an alert or a banner. [logId] is its [NotificationLog] entry, so what the tablet does with it
     * is logged. See [PlayerSession.deliverNotification].
     */
    suspend fun deliverNotification(request: NotificationRequest, logId: String? = null): DeliveryStatus
}

/**
 * Where a notification goes: which paired tablets it targets, delivery to those connected, and the offline
 * [NotificationQueue] for the rest, delivered when they reconnect. How one tablet shows it (alert or banner)
 * is the session's. Each notification and what every tablet did with it goes in the [log].
 *
 * See docs/SERVER.md.
 */
class NotificationService(
    private val layout: () -> LayoutData,
    val log: NotificationLog = NotificationLog(),
) {
    private val logger = LoggerFactory.getLogger(NotificationService::class.java)

    /** The panels whose board is out of reach. Their bridges, which are the players here, stay connected. */
    private val boardsAway: MutableSet<String> = ConcurrentHashMap.newKeySet()

    /** A queued copy dropped without being delivered is logged as expired or replaced, never left "queued". */
    private val queue = NotificationQueue(
        onDropped = { deviceId, item, reason ->
            val status = when (reason) {
                QueueDrop.EXPIRED -> TabletStatus.EXPIRED
                QueueDrop.REPLACED -> TabletStatus.REPLACED
            }

            item.logId?.let { id -> log.settleQueued(id = id, deviceId = deviceId, status = status) }
        },
    )

    fun isBoardAway(deviceId: String): Boolean = deviceId in boardsAway

    /** Notes whether the board of the panel [deviceId] is out of reach. Returns whether that is new. */
    fun markBoard(deviceId: String, isAway: Boolean): Boolean =
        if (isAway) boardsAway.add(deviceId) else boardsAway.remove(deviceId)

    /**
     * Sends [request] to every paired tablet it targets. A tablet that is connected ([connected] finds it) gets it
     * now; any other is queued. Throws when [request] is invalid or names an unknown screen or tablet. [source] is
     * who sent it, for the log.
     */
    suspend fun notify(
        request: NotificationRequest,
        source: NotificationSource = NotificationSource.AUTOMATION,
        connected: (String) -> NotificationTarget?,
    ): NotificationResult {
        request.validate()
        val current = layout()
        val paired = current.players.filter { it.screenId != null }
        val knownIds = current.screens.map { it.id } + paired.map { it.deviceId }
        require(request.targets.all { it in knownIds }) { "Unknown notification target" }

        val recipients = paired.filter { player ->
            request.all || player.deviceId in request.targets || player.screenId in request.targets
        }

        val logId = log.record(
            entry = request.toLogEntry(source),
            recipients = recipients.map { Recipient(deviceId = it.deviceId, name = it.name) },
        )

        val deliveries = recipients.map { player ->
            val target = connected(player.deviceId)
                ?.takeIf { it.screenId == player.screenId && !isBoardAway(it.deviceId) }

            val status = if (target == null) {
                queue.enqueue(deviceId = player.deviceId, request = request, logId = logId)
                DeliveryStatus.QUEUED
            } else {
                runCatching { target.deliverNotification(request, logId) }.getOrElse { exception ->
                    if (exception is CancellationException) throw exception

                    logger.warn("Notification to {} failed: {}", player.deviceId, exception.message)
                    DeliveryStatus.FAILED
                }
            }

            log.update(id = logId, deviceId = player.deviceId, status = status.toTabletStatus(), name = player.name)
            NotificationDelivery(deviceId = player.deviceId, name = player.name, status = status)
        }

        return NotificationResult(deliveries)
    }

    /**
     * Delivers what was queued for [target] while it was away, oldest first. Nothing while it is not paired, or while
     * the board of a panel is away. When one fails, it and those after it go back on the queue for the next connect.
     */
    suspend fun deliverQueued(target: NotificationTarget) {
        if (target.screenId == null || isBoardAway(target.deviceId)) return

        val items = queue.drain(target.deviceId)

        for ([index, item] in items.withIndex()) {
            val delivery = runCatching { target.deliverNotification(queue.deliveryRequest(item), item.logId) }
            val failure = delivery.exceptionOrNull()

            if (failure == null) {
                val status = delivery.getOrThrow().toTabletStatus()

                item.logId?.let { id ->
                    log.update(
                        id = id,
                        deviceId = target.deviceId,
                        status = status,
                        detail = if (status == TabletStatus.SENT) "reconnected" else null,
                    )
                }

                continue
            }

            val undelivered = items.drop(index)
            queue.restore(target.deviceId, undelivered)

            if (failure is CancellationException) throw failure

            logger.warn(
                "Queued notification to {} failed, keeping {} queued: {}",
                target.deviceId,
                undelivered.size,
                failure.message,
            )

            return
        }
    }
}

private fun DeliveryStatus.toTabletStatus(): TabletStatus = when (this) {
    DeliveryStatus.SENT -> TabletStatus.SENT
    DeliveryStatus.QUEUED -> TabletStatus.QUEUED
    DeliveryStatus.UNSUPPORTED -> TabletStatus.UNSUPPORTED
    DeliveryStatus.FAILED -> TabletStatus.FAILED
}

/** The [Alert] that shows this notification, in the alert slot or as a banner. */
internal fun NotificationRequest.toAlert(): Alert {
    val alertButtons = buttons.map {
        AlertButton(
            title = it.title,
            service = it.service,
            data = it.data,
            action = it.action,
        )
    }.ifEmpty {
        if (isAlert && duration == 0) {
            listOf(AlertButton("Acknowledge", action = "acknowledge"))
        } else {
            emptyList()
        }
    }

    return Alert(
        title = title,
        message = message,
        icon = icon,
        level = level,
        camera = camera,
        timeout = duration,
        tag = tag,
        wake = wake,
        buttons = alertButtons,
    )
}
