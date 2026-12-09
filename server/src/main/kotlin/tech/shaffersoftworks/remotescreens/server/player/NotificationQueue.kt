package tech.shaffersoftworks.remotescreens.server.player

import tech.shaffersoftworks.remotescreens.server.notifications.offlineTtlMs
import tech.shaffersoftworks.remotescreens.shared.NotificationRequest
import java.util.ArrayDeque
import java.util.concurrent.ConcurrentHashMap

private const val MAX_ITEMS_PER_DEVICE = 5
private const val MS_PER_SECOND = 1000L
private const val WAKE_WINDOW_MS = 5L * 60L * MS_PER_SECOND

/** A notification waiting for a paired tablet to reconnect. */
data class QueuedNotification(
    val request: NotificationRequest,
    val enqueuedAtMs: Long,
    /** Its notification log entry, so the delivery on reconnect is logged. */
    val logId: String? = null,
)

/** Why the queue let go of an item without delivering it. */
enum class QueueDrop {
    /** Older than its time to live. */
    EXPIRED,

    /** A newer item took its place: same tag or presentation, or the tablet's queue was full. */
    REPLACED,
}

/**
 * In-memory offline queue for [NotificationService.notify]. One banner and one alert per device (newest wins);
 * optional [NotificationRequest.tag] replaces an earlier item with the same tag. Expired items are
 * dropped on enqueue and flush. Every item dropped without being delivered goes to [onDropped], after the queue's
 * lock is released, so the log can say what became of it.
 */
class NotificationQueue(
    private val onDropped: (deviceId: String, item: QueuedNotification, reason: QueueDrop) -> Unit = { _, _, _ -> },
) {
    private val byDevice = ConcurrentHashMap<String, ArrayDeque<QueuedNotification>>()

    fun enqueue(
        deviceId: String,
        request: NotificationRequest,
        nowMs: Long = System.currentTimeMillis(),
        logId: String? = null,
    ) {
        val queue = byDevice.getOrPut(deviceId) { ArrayDeque() }
        val dropped = mutableListOf<Pair<QueuedNotification, QueueDrop>>()

        synchronized(queue) {
            dropExpiredLocked(queue, nowMs, dropped)
            val tag = request.tag

            if (!tag.isNullOrBlank()) {
                removeLocked(queue, QueueDrop.REPLACED, dropped) { it.request.tag == tag }
            }

            removeLocked(queue, QueueDrop.REPLACED, dropped) { it.request.presentation == request.presentation }

            while (queue.size >= MAX_ITEMS_PER_DEVICE) {
                dropped += queue.removeFirst() to QueueDrop.REPLACED
            }

            queue.addLast(QueuedNotification(request = request, enqueuedAtMs = nowMs, logId = logId))
        }

        report(deviceId, dropped)
    }

    /** Non-expired items for [deviceId], removed from the queue, oldest first. */
    fun drain(
        deviceId: String,
        nowMs: Long = System.currentTimeMillis(),
    ): List<QueuedNotification> {
        val queue = byDevice[deviceId] ?: return emptyList()
        val dropped = mutableListOf<Pair<QueuedNotification, QueueDrop>>()

        val items = synchronized(queue) {
            dropExpiredLocked(queue, nowMs, dropped)
            val items = queue.toList()
            queue.clear()
            byDevice.remove(deviceId, queue)
            items
        }

        report(deviceId, dropped)

        return items
    }

    /**
     * Puts [items] (drained earlier, oldest first) back after a failed delivery, ahead of anything queued since and
     * in their original order. An item a newer one has replaced (same presentation, or same tag) is left out, as is
     * an expired one, and the queue keeps its limit by dropping the oldest.
     */
    fun restore(
        deviceId: String,
        items: List<QueuedNotification>,
        nowMs: Long = System.currentTimeMillis(),
    ) {
        if (items.isEmpty()) return

        val queue = byDevice.getOrPut(deviceId) { ArrayDeque() }
        val dropped = mutableListOf<Pair<QueuedNotification, QueueDrop>>()

        synchronized(queue) {
            dropExpiredLocked(queue, nowMs, dropped)
            val newer = queue.toList()

            val kept = items.filter { item ->
                val reason = when {
                    isExpired(item, nowMs) -> QueueDrop.EXPIRED
                    newer.any { isReplacedBy(older = item.request, newer = it.request) } -> QueueDrop.REPLACED
                    else -> null
                }

                reason?.let { dropped += item to it }
                reason == null
            }

            val all = kept + newer
            val overLimit = all.size - MAX_ITEMS_PER_DEVICE

            if (overLimit > 0) all.take(overLimit).forEach { dropped += it to QueueDrop.REPLACED }

            queue.clear()
            all.takeLast(MAX_ITEMS_PER_DEVICE).forEach(queue::addLast)
        }

        report(deviceId, dropped)
    }

    /** Request to deliver, with wake cleared when the item is older than [WAKE_WINDOW_MS]. */
    fun deliveryRequest(item: QueuedNotification, nowMs: Long = System.currentTimeMillis()): NotificationRequest {
        val keepWake = item.request.wake && nowMs - item.enqueuedAtMs <= WAKE_WINDOW_MS

        return if (keepWake == item.request.wake) item.request else item.request.copy(wake = false)
    }

    fun ttlMs(request: NotificationRequest): Long =
        offlineTtlMs(isAlert = request.isAlert, durationSeconds = request.duration)

    private fun isReplacedBy(older: NotificationRequest, newer: NotificationRequest): Boolean =
        older.presentation == newer.presentation || (!older.tag.isNullOrBlank() && older.tag == newer.tag)

    private fun isExpired(item: QueuedNotification, nowMs: Long): Boolean =
        nowMs - item.enqueuedAtMs > ttlMs(item.request)

    private fun dropExpiredLocked(
        queue: ArrayDeque<QueuedNotification>,
        nowMs: Long,
        dropped: MutableList<Pair<QueuedNotification, QueueDrop>>,
    ) {
        removeLocked(queue, QueueDrop.EXPIRED, dropped) { isExpired(it, nowMs) }
    }

    private fun removeLocked(
        queue: ArrayDeque<QueuedNotification>,
        reason: QueueDrop,
        dropped: MutableList<Pair<QueuedNotification, QueueDrop>>,
        predicate: (QueuedNotification) -> Boolean,
    ) {
        val iterator = queue.iterator()

        while (iterator.hasNext()) {
            val item = iterator.next()

            if (predicate(item)) {
                iterator.remove()
                dropped += item to reason
            }
        }
    }

    private fun report(deviceId: String, dropped: List<Pair<QueuedNotification, QueueDrop>>) {
        dropped.forEach { (item, reason) -> onDropped(deviceId, item, reason) }
    }
}
